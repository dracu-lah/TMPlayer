package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.tmplayer.player.SpeedMemory
import com.tmplayer.player.SubtitleStyle
import com.tmplayer.player.SyncDelays
import com.tmplayer.player.TouchPrefs
import com.tmplayer.player.TrackPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Path.Companion.toPath
import java.io.File

private val FAVORITES = stringSetPreferencesKey("favorite_chats")
// The retired hidden chats (AddedChats.HIDDEN_KEY): read once to fold them into the added chats, then deleted.
private val HIDDEN_CHATS = stringPreferencesKey("hidden_chats")
private val ADDED_CHATS = stringPreferencesKey("added_chats") // AddedChats.KEY
private val ADDED_CHATS_MODE = stringPreferencesKey("added_chats_mode") // AddedChats.MODE_KEY
private val ADDED_FOLDERS = stringPreferencesKey("added_folders") // AddedFolders.KEY
private val PLAYER_HINT_SEEN = booleanPreferencesKey("player_hint_seen")
private val FIRST_VIDEO_TIP_DISMISSED = booleanPreferencesKey("first_video_tip_dismissed")
private val TV_BROWSE_HINT_SEEN = booleanPreferencesKey("tv_browse_hint_seen")
private val ONLINE_META_NOTICE_DISMISSED = booleanPreferencesKey("online_meta_notice_dismissed")
private val ONLINE_META_INVITE_SEEN = booleanPreferencesKey("online_meta_invite_seen")
private val OPEN_LAST_CHAT = booleanPreferencesKey("open_last_chat")
private val DOWNLOAD_FIRST = booleanPreferencesKey("download_before_playing")
private val AUTOPLAY_NEXT = booleanPreferencesKey("autoplay_next")
private val DETAIL_FIRST = booleanPreferencesKey("detail_first")
private val SERIES_ONLY_MINE = booleanPreferencesKey("series_only_mine")
private val GROUP_EPISODE_VERSIONS = booleanPreferencesKey("group_episode_versions")
private val COMPACT_NAV = booleanPreferencesKey("compact_nav")
private val VIDEO_LAYOUT = stringPreferencesKey("video_layout")
private val RECENT_SORT = stringPreferencesKey("recent_sort")
private val TV_COVER_SIZE = stringPreferencesKey("tv_cover_size")
private val DOWNMIX_STEREO = booleanPreferencesKey("downmix_stereo")
private val VOLUME_BOOST = booleanPreferencesKey("volume_boost")
private val NIGHT_MODE = booleanPreferencesKey("night_mode")
private val EVEN_VOLUME = booleanPreferencesKey("even_volume")
private val VOLUME_WARNING = booleanPreferencesKey("volume_warning")
private val PLAYER_VOLUME = longPreferencesKey("player_volume")

private val RESUME_SYNC = booleanPreferencesKey("resume_sync")
private val RESUME_SYNC_MESSAGE = longPreferencesKey("resume_sync_message")
private val RESUME_SYNC_KEYS = stringPreferencesKey("resume_sync_keys")
// Resume on other devices' file (U7): which message it is, what this device held after its last
// sync, whose account that was, when a new file was last sent, and what the last try came to.
private val RESUME_SYNC_FILE = longPreferencesKey("resume_sync_file")
private val RESUME_SYNC_FAVOURITES = stringPreferencesKey("resume_sync_favourites")
private val RESUME_SYNC_AT = longPreferencesKey("resume_sync_at")
private val RESUME_SYNC_ACCOUNT = longPreferencesKey("resume_sync_account")
private val RESUME_SYNC_SENT_AT = longPreferencesKey("resume_sync_sent_at")
private val RESUME_SYNC_STATUS = stringPreferencesKey("resume_sync_status")
// HX96: the question waiting for the viewer when this device and the sync file disagree ([SyncConflict]).
private val RESUME_SYNC_CONFLICT = stringPreferencesKey("resume_sync_conflict")

// The viewer's answer to that question, kept until the sync that applies it goes through (HX96 review).
private val SYNC_CONFLICT_ANSWER = stringPreferencesKey("sync_conflict_answer")
// HX87, where the sync file and the backups are kept: the private channel the viewer chose (0 is
// Saved Messages), its title, whose account chose it, why it is not used right now, which chat the
// remembered file message and the last new file belong to, and where an older copy was left.
private val SYNC_CHANNEL = longPreferencesKey("sync_channel")
private val SYNC_CHANNEL_TITLE = stringPreferencesKey("sync_channel_title")
private val SYNC_CHANNEL_ACCOUNT = longPreferencesKey("sync_channel_account")
private val SYNC_CHANNEL_BLOCK = stringPreferencesKey("sync_channel_block")
private val SYNC_FILE_CHAT = longPreferencesKey("sync_file_chat")
private val SYNC_SENT_CHAT = longPreferencesKey("sync_sent_chat")
private val SYNC_OLD_COPY = stringPreferencesKey("sync_old_copy")
// "Keep my place on all my devices": the Home card that asks once (answered or left), and when this
// device last wrote the file, so a restart does not start the few minutes' pause over.
private val KEEP_PLACE_CARD_SEEN = booleanPreferencesKey("keep_place_card_seen")
private val KEEP_PLACE_VISITS = intPreferencesKey("keep_place_card_visits")
private val KEEP_PLACE_LOOKED = booleanPreferencesKey("keep_place_looked")
private val KEEP_PLACE_OFFER = stringPreferencesKey("keep_place_offer")

/** How many visits to Home the question about syncing is shown on before it is left to Settings. */
const val KEEP_PLACE_MAX_VISITS = 3
private val KEEP_PLACE_WROTE_AT = longPreferencesKey("keep_place_wrote_at")
private val SKIP_SILENCE = booleanPreferencesKey("skip_silence")
private val BACKGROUND_AUDIO = booleanPreferencesKey("background_audio")
private val PIP_ON_LEAVE = booleanPreferencesKey("pip_on_leave")
/** The phone's in-app mini player switch, retired (T12): never read, removed by [SettingsStore.dropRetiredMiniPlayer]. */
private val MINI_PLAYER = booleanPreferencesKey("mini_player")
// Not "resume_...": that prefix is a resume point's, and the sweeps over resume points (the
// broken-history prune at launch, Clear history) would take this setting with them.
private val RESUME_REWIND = longPreferencesKey("rewind_on_resume_ms")
private val WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
// No longer read (always on, R2): the name stays so a backup that carries it still restores and the coverage test knows it.
@Suppress("unused")
private val PAUSE_DOWNLOADS_WHILE_PLAYING = booleanPreferencesKey("pause_downloads_while_playing")
private val SAVE_MOBILE_DATA = booleanPreferencesKey("save_mobile_data")
// "On mobile data: Ask first, Never, Allow" (R2): one word that replaced the two switches above for
// anyone who has chosen; before that [MobileData.resolve] reads the two booleans.
private val MOBILE_DATA = stringPreferencesKey("mobile_data")
private val REMOVE_AFTER_WATCHING = booleanPreferencesKey("remove_after_watching")
// Smart downloads (WP-83): the shows that keep their next episodes, `chatId|showKey` a line.
private val KEEP_NEXT_SHOWS = stringPreferencesKey("keep_next_shows")
private val LOW_STORAGE_MODE = booleanPreferencesKey("low_storage_mode")
// Android's chosen place for downloads (HX26): an absolute path to a volume's app-specific
// folder, or blank for the default, internal storage. Left out of backups; see
// BackupCoverageTest for why a path to this device's disk cannot travel to another one.
private val DOWNLOAD_ROOT = stringPreferencesKey("download_root")
private val DOWNLOAD_ROOT_PENDING = stringPreferencesKey("download_root_pending")
private val LIGHTER_PICTURES = booleanPreferencesKey("lighter_pictures")
private val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
// The phone's floating bar as frosted glass over the page (user, 2026-12-12); absent until pressed.
private val BLUR = booleanPreferencesKey("blur")
private val HEAVY_EFFECTS = booleanPreferencesKey("heavy_effects")
// "Animations and effects" ([Effects]): absent until pressed, then "full", "subtle" or "off".
private val EFFECTS = stringPreferencesKey("effects")
// An older setup found this device short and chose the lighter pictures for it: read, never written.
private val DEVICE_LIGHT = booleanPreferencesKey("device_light")
/** Fast mode as the viewer chose it ([FastChoice]), and that this device was measured slow. */
private val FAST_MODE = stringPreferencesKey("fast_mode")
/** "Reduce blur" as the viewer chose it ([BlurChoice]). */
private val REDUCE_BLUR = stringPreferencesKey("reduce_blur")
private val FAST_SLOW = booleanPreferencesKey("fast_mode_slow")
/** The stored "full" of "Animations and effects" came with a backup: nobody pressed it on this device. */
/** The frame watch's figures, as [FrameVerdict.encode] writes them. */
private val FAST_FRAMES = stringPreferencesKey("fast_mode_frames")
private val CARRIED_KEY = booleanPreferencesKey("effects_carried")
// 18+ media shown without blur (LG6): per profile, off on every build.
private val SHOW_SENSITIVE = booleanPreferencesKey("show_sensitive")
// T8: the television's focus ring thicker still with a contrasting outer line (HIGH_CONTRAST_FOCUS).
private val HIGH_CONTRAST_FOCUS = booleanPreferencesKey("high_contrast_focus")
private val DEVICE_CARD_DISMISSED = booleanPreferencesKey("device_card_dismissed")
// The ids of the informational cards the viewer closed (see CardIds), one set for every such card.
private val DISMISSED_CARDS = stringSetPreferencesKey("dismissed_cards")
// Up next cards the viewer removed from Continue watching: "time|show key" lines (see UpNext).
private val UP_NEXT_DISMISSED = stringSetPreferencesKey("up_next_dismissed")
private val FINISHED_PLACES_TIDIED = booleanPreferencesKey("finished_places_tidied")
private val DEVICE_HINT_SHOWN = booleanPreferencesKey("device_hint_shown")
private val TRICKPLAY = booleanPreferencesKey("trickplay")
private val WATCH_NEXT = booleanPreferencesKey("watch_next")
private val TV_CHANNELS = booleanPreferencesKey("tv_channels")
private val HOME_CAROUSEL = booleanPreferencesKey("home_carousel")
private val HOME_CONTINUE = booleanPreferencesKey("home_continue")
private val HOME_RECENT = booleanPreferencesKey("home_recent")
private val HOME_RELEASES = booleanPreferencesKey("home_releases") // HomeLayout.releases: not set is read from the order
private val HOME_STARRED_ROWS = booleanPreferencesKey("home_starred_rows")
private val HOME_HIDE_WATCHED = booleanPreferencesKey("home_hide_watched")
private val CARD_LANDSCAPE = booleanPreferencesKey("card_shape_landscape")
private val HOME_ORDER = stringPreferencesKey("home_order") // HomeOrder: row keys, comma separated
private val HOME_OFF = stringPreferencesKey("home_off") // row keys switched off
private val HOME_ADDED = stringPreferencesKey("home_added") // HomeLayout.added: rows that start off
private val HOME_CHANNELS_ORDER = stringPreferencesKey("home_channels_order") // chat keys
private val HOME_CHANNELS_OFF = stringPreferencesKey("home_channels_off") // chat keys
private val HOME_CHANNELS_NAME = stringPreferencesKey("home_channels_name")
private val FOLDER_MARKS = stringPreferencesKey("folder_marks") // FolderMarks.encode
private val HOME_FOLDERS = stringPreferencesKey("home_folders") // folder ids added to Home, comma separated
private val FOLDERS_HIDDEN = stringPreferencesKey("folders_hidden") // folder ids hidden in this app, comma separated
private val OPEN_ON = longPreferencesKey("open_on") // [HomeLayout.OPEN_HOME], [HomeLayout.OPEN_CHATS] or a folder id
private val HOME_ROW_NAMES = stringPreferencesKey("home_row_names") // HomeLayout.rowNames
private val CRASH_REPORTS = booleanPreferencesKey("crash_reports")
private val DETAILED_LOGS = booleanPreferencesKey("detailed_logs")

// Whether the crash report question was put to this install (S1, [CrashAsk]). Not in a backup:
// like the answer, it is per device.
private val CRASH_ASKED = booleanPreferencesKey("crash_ask_done")
private val LAST_CHAT = longPreferencesKey("last_chat")
private val MIN_SIZE = longPreferencesKey("min_size_bytes")
private val MAX_SIZE = longPreferencesKey("max_size_bytes")
// Retired 2026-12-30: the Chats chip lasts one visit. Kept so an old value can be dropped.
private val CHAT_FILTER = stringPreferencesKey("chat_filter")
private val CHAT_SORT = stringPreferencesKey("chat_sort")
/** "Only my folders", retired: read once by [SettingsStore.takeOnlyFolders] and removed. */
private val HIDE_DEFAULT_GROUPS = booleanPreferencesKey("hide_default_groups")

/** The qualities played, counted: see [QualityHabit]. */
private val QUALITY_HABIT = stringPreferencesKey("quality_habit")

/** What this device remembers of pictures it decoded in software: see [DecodeMemory]. */
private val DECODE_MEMORY = stringPreferencesKey("decode_memory")

/** Title reports sent, asked about and waiting for a connection (N1): see [TitleLedger]. Device only, not backed up. */
private val TITLE_LEDGER = stringPreferencesKey("title_ledger")
private val FEEDBACK_DRAFT = stringPreferencesKey("feedback_draft")

/** The kinds of picture ([DecodeMemory.keyOf]) whose "may stutter" question the viewer turned off. */
private val HEAVY_ASK_SKIP = stringPreferencesKey("heavy_ask_skip")

/**
 * The copy the viewer chose for one video, by [MediaItem.id], keyed on the video
 * ([VideoCopies.keyOf]) so it holds whichever copy the video is opened from.
 */
private fun copyPickKey(videoKey: String) = stringPreferencesKey("copy_pick_" + videoKey.take(160))

// The app lock and the kids lock (CP57). See [PinHash], [PinAttempts] and [KidsLock]. All of them
// belong to the account: signing out clears them with everything else, which is the only way
// back from a forgotten PIN.
private val APP_PIN = stringPreferencesKey("app_pin")
private val APP_PIN_ACCOUNT = longPreferencesKey("app_pin_account")
private val PIN_FAILURES = longPreferencesKey("app_pin_failures")
// The wait left after wrong PINs, and the [PinClock] time it was written at: see [PinAttempts].
private val PIN_WAIT_LEFT = longPreferencesKey("app_pin_wait_left_ms")
private val PIN_WAIT_STAMP = longPreferencesKey("app_pin_wait_stamp")
private val LOCK_ON_OPEN = booleanPreferencesKey("app_lock_on_open")
private val LOCK_BIOMETRIC = booleanPreferencesKey("app_lock_biometric")
private val KIDS_LOCK = booleanPreferencesKey("kids_lock")
private val CHATS_TAB = stringPreferencesKey("chats_tab") // [ChatsTab.KEY]
private val KIDS_CHATS = stringSetPreferencesKey("kids_chats")
// The upgrades carried, so none is carried twice: "<target>:<old>><new>" for the account's lists, and
// Home's rows, which are the device's, apart. See [SettingsStore.followUpgrades].
private val CHAT_UPGRADES = stringSetPreferencesKey("chat_upgrades")
private val CHAT_UPGRADE_ROWS = stringSetPreferencesKey("chat_upgrade_rows")

private val SETUP = stringPreferencesKey("setup")
private val TOUR = stringPreferencesKey("tour")
// The first run's optional steps (player, notifications, support) were removed on 2026-12-08: what an
// older version stored under these two keys is read by nothing and deleted on launch ([retireFirstRunSteps]).
private val LEGACY_ONBOARDING_STEPS = stringPreferencesKey("onboarding_steps")
private val LEGACY_ENGINE_STEP_SEEN = stringPreferencesKey("engine_step_seen")
// The TV's "Show Continue watching on the TV home screen?" was answered (Yes or Not now): never asked again. The device's.
private val WATCH_NEXT_ASKED = booleanPreferencesKey("watch_next_asked")
// The two storage popups' memory: see [StorageNudge]. The device's, never carried by a backup.
private val STORAGE_NUDGE = stringPreferencesKey("storage_nudge")
// The one-time hint registry (WP-68): "id=count,id=count", the device's. See HintRegistry.
private val HINTS_SEEN = stringPreferencesKey("hints_seen")
private val HISTORY_TAB = stringPreferencesKey("history_tab")
private val HISTORY_SORT = stringPreferencesKey("history_sort")
private val DOWNLOADS_SORT = stringPreferencesKey("downloads_sort")
private val CHAT_SNAPSHOT = stringPreferencesKey("chat_snapshot")
private val ACCOUNT_SNAPSHOT = stringPreferencesKey("account_snapshot")
private val THEME_CHOICE = stringPreferencesKey("theme_choice")

/** The Pure black switch under the theme: dark on true black, whenever the app is dark. */
private val PURE_BLACK = booleanPreferencesKey("pure_black")

/** The accent colour, an [Accent] by name. About the device's look, so it outlives a sign out. */
private val ACCENT = stringPreferencesKey("accent")

/** The viewer's own accent as ARGB, used while [ACCENT] says Custom. The device's look, like [ACCENT]. */
private val ACCENT_CUSTOM = longPreferencesKey("accent_custom")

/** The typeface, an [AppTypeface] by name. */
private val APP_TYPEFACE = stringPreferencesKey("app_typeface")

/** Second lines and edges brought forward. */
private val HIGH_CONTRAST = booleanPreferencesKey("high_contrast")

private val LANGUAGE = stringPreferencesKey("language")

/** The language the "Now in ..." card last announced. See [com.tmplayer.i18n.LanguageNotice]. */
private val LANGUAGE_ANNOUNCED = stringPreferencesKey("language_announced")

/** The version whose "What's new" has been dealt with. See [WhatsNew]. */
private val LAST_SEEN_VERSION = stringPreferencesKey("last_seen_version")
private val DYNAMIC_COLOUR = booleanPreferencesKey("dynamic_colour")

/** The interface size (CP59), a [UiScale] by name. About the screen, so it outlives a sign out. */
private val UI_SCALE = stringPreferencesKey("ui_scale")
private val UI_SCALE_TENTATIVE = stringPreferencesKey("ui_scale_tentative")
private val VIDEO_SCALE = stringPreferencesKey("video_scale")

/** The last few searches inside a chat, one per line, newest first. See [RecentSearches]. */
private val RECENT_SEARCHES = stringPreferencesKey("recent_searches")

/** "Remember searches" in Settings: on unless switched off, and switching it off forgets them. */
private val REMEMBER_SEARCHES = booleanPreferencesKey("remember_searches")

/** The search page's filter chips, remembered on this device ([SearchFilters.encode], SRCH 2026-12-06). */
private val SEARCH_FILTERS = stringPreferencesKey("search_filters")

// The update check's memory, shared by the phone, the TV and the desktop. See [UpdateScheduler].
private val UPDATE_NOTIFY = booleanPreferencesKey("update_notify")
private val UPDATE_LAST_CHECK = longPreferencesKey("update_last_check")
private val UPDATE_FOUND = stringPreferencesKey("update_found_version")
private val UPDATE_SKIPPED = stringPreferencesKey("update_skipped_version")
private val UPDATE_SNOOZED_UNTIL = longPreferencesKey("update_snoozed_until")
private val UPDATE_POPUP_SHOWN = stringPreferencesKey("update_popup_shown")
private val UPDATE_TEST_VERSIONS = booleanPreferencesKey("update_test_versions")
// The site's feed said the Google Play page is live. See [Release.playListed].
private val PLAY_LISTED = booleanPreferencesKey("play_listed")
// Android's own install of an update (HX5): "Install updates by itself", the version it last tried
// and when, the Android release that refused to update without asking, and the install under way
// for the notice after the restart. See [AutoInstall] and [UpdateRestart].
private val UPDATE_AUTO_INSTALL = booleanPreferencesKey("update_auto_install")
private val UPDATE_AUTO_TRIED = stringPreferencesKey("update_auto_tried")
private val UPDATE_SILENT_REFUSED = longPreferencesKey("update_silent_refused")
private val UPDATE_INSTALLING = stringPreferencesKey("update_installing")

// The support card's memory. See [SupportReminder]. About this device's viewer rather than the
// Telegram account, so signing out keeps them: "I already support" must not come undone.
private val SUPPORT_FIRST_SEEN = longPreferencesKey("support_first_seen")
private val SUPPORT_SNOOZED_UNTIL = longPreferencesKey("support_snoozed_until")
// Written by the window's "Don't show again", as it was by the old "Don't ask again".
private val SUPPORT_NEVER = booleanPreferencesKey("support_never")
private val SUPPORT_WATCHES = longPreferencesKey("support_watches")
private val SUPPORT_WATCH_MS = longPreferencesKey("support_watch_ms")
private val SUPPORT_ASKED = longPreferencesKey("support_asked")
private val SUPPORT_SUPPORTER = booleanPreferencesKey("support_supporter")
private val SUPPORT_RECENT = stringPreferencesKey("support_recent")
// The Buy Me a Coffee window and the notification that replaced the ladder (2026-10-18).
private val SUPPORT_ASKED_AT = longPreferencesKey("support_asked_at")
private val SUPPORT_WINDOWS = longPreferencesKey("support_windows")
private val SUPPORT_NUDGED_AT = longPreferencesKey("support_nudged_at")
// The notification's star rung (CP76): when it asked for a star, and whether Star was pressed.
private val SUPPORT_STAR_ASKED_AT = longPreferencesKey("support_star_asked_at")
private val SUPPORT_STARRED = booleanPreferencesKey("support_starred")
// The one honest support note (2026-12-18): seen once per device, never asked again. Device only.
private val SUPPORT_NOTE_SEEN = booleanPreferencesKey("support_note_seen")
// "New videos in starred chats" (phone and desktop): the switch, whether the offer after a star
// was made, and the newest video message each starred chat had at the last check. The account's,
// so signing out clears them with everything else.
private val NEW_VIDEO_ALERTS = booleanPreferencesKey("new_video_alerts")
private val NEW_VIDEO_OFFERED = booleanPreferencesKey("new_video_offered")
private val NEW_VIDEO_SEEN = stringPreferencesKey("new_video_seen")
private val NEW_VIDEO_WAITING = stringPreferencesKey("new_video_waiting")
// "Sponsor reminders", the notification's switch. The device's, like the counters.
private val SPONSOR_REMINDERS = booleanPreferencesKey("sponsor_reminders")
// The sponsor flow's shared clock (2026-12-07), all the device's: which "Remind me" step the viewer
// is at (7, 14, 30 days, then only Settings), the day the setup step moved the first ask to, when
// the badge was earned, finished downloads, how often each place was shown, tapped and put off (one
// encoded string, see [SponsorPrompt.encodePlaces]), and the clock's version: below 1 the old 14 day
// snooze in SUPPORT_SNOOZED_UNTIL is cleared once.
private val SUPPORT_SNOOZE_STEP = longPreferencesKey("support_snooze_step")
private val SUPPORT_ARMED_AT = longPreferencesKey("support_armed_at")
private val SUPPORT_SUPPORTER_SINCE = longPreferencesKey("support_supporter_since")
private val SUPPORT_DOWNLOADS = longPreferencesKey("support_downloads")
private val SUPPORT_PLACES = stringPreferencesKey("support_places")
private val SUPPORT_CLOCK = longPreferencesKey("support_clock")
private const val SPONSOR_CLOCK_VERSION = 1L
private val SUPPORT_KEYS = listOf(
    SUPPORT_FIRST_SEEN, SUPPORT_SNOOZED_UNTIL, SUPPORT_WATCHES, SUPPORT_WATCH_MS, SUPPORT_ASKED,
    SUPPORT_ASKED_AT, SUPPORT_WINDOWS, SUPPORT_NUDGED_AT, SUPPORT_STAR_ASKED_AT,
    SUPPORT_SNOOZE_STEP, SUPPORT_ARMED_AT, SUPPORT_SUPPORTER_SINCE, SUPPORT_DOWNLOADS, SUPPORT_CLOCK,
)

// The notifications that help (CP76), one switch each beside the two above, and what each one
// remembers so it never says the same thing twice. The account's, so signing out clears them.
private val NOTIFY_DOWNLOADS = booleanPreferencesKey("notify_downloads")
private val NOTIFY_EPISODES = booleanPreferencesKey("notify_episodes")
private val NOTIFY_LOW_STORAGE = booleanPreferencesKey("notify_low_storage")
private val NOTIFY_PIECES = booleanPreferencesKey("notify_pieces")
private val NOTIFY_UPDATE = booleanPreferencesKey("notify_update")
private val EPISODE_SEEN = stringPreferencesKey("episode_alert_seen")
private val EPISODE_WAITING = stringPreferencesKey("episode_alert_waiting")
private val EPISODE_TOLD = stringPreferencesKey("episode_alert_told")
private val LOW_STORAGE_ALERT = stringPreferencesKey("low_storage_alert")
private val PIECE_GAPS = stringPreferencesKey("piece_gaps")
private val UPDATE_ALERTED = stringPreferencesKey("update_alerted_version")

/**
 * The one video the watch cache is holding: which message it came from, and what it is called.
 *
 * Two keys rather than one, because the ids belong to the row and the rest belongs to the record,
 * and [ResumeRecord] already knows how to write the second half. Kept apart from the `dl_` rows on
 * purpose: those are downloads the viewer asked for, this is what pressing Play left behind, and the
 * storage accounting rests on the two never being confused.
 */
private val CACHED_VIDEO_IDS = stringPreferencesKey("cached_video_ids")
private val CACHED_VIDEO = stringPreferencesKey("cached_video")

/**
 * The downloads that have not finished, so a killed process comes back to its queue.
 *
 * One key holding every unfinished request, because it is only ever read whole at launch and
 * rewritten whole as the queue moves. A key per download would leave orphans behind whenever a
 * write was interrupted.
 */
private val DOWNLOAD_QUEUE = stringPreferencesKey("download_queue")

/** The TDLib database the stored queue's file ids belong to ([DatabaseMarker], HX88). */
private val DOWNLOAD_QUEUE_DB = stringPreferencesKey("download_queue_db")
private val DOWNLOAD_QUEUE_BUSY = stringPreferencesKey("download_queue_busy")

/** Set once the downloads recorded before they had a folder of their own have been moved into it. */
private val DOWNLOADS_MIGRATED = booleanPreferencesKey("downloads_migrated")

/** Set on every sign in, wiped by Sign out with the rest ([SettingsStore.wasSignedIn], HX23). */
private val SIGNED_IN = booleanPreferencesKey("signed_in")

/** The intro carousel was finished with Get started (UR-10): the device's, kept by sign out. */
private val INTRO_SEEN = booleanPreferencesKey("intro_seen")

// The phone player's touch settings. See [TouchPrefs].
private val TAP_PLAYS_PAUSES = booleanPreferencesKey("player_tap_plays_pauses")
private val DOUBLE_TAP_MS = longPreferencesKey("double_tap_ms")
private val HOLD_SPEED = floatPreferencesKey("hold_speed")
private val CONTROLS_TIMEOUT_MS = longPreferencesKey("controls_timeout_ms")
private val GESTURE_SEEK = booleanPreferencesKey("gesture_seek")
private val GESTURE_BRIGHTNESS = booleanPreferencesKey("gesture_brightness")
private val REMEMBER_BRIGHTNESS = booleanPreferencesKey("remember_brightness")
private val PLAYER_BRIGHTNESS = longPreferencesKey("player_brightness")
private val GESTURE_VOLUME = booleanPreferencesKey("gesture_volume")
private val PLAYER_HAPTICS = booleanPreferencesKey("player_haptics")
private val SHOW_REMAINING = booleanPreferencesKey("show_remaining_time")

// How subtitles look, on every platform. See [SubtitleStyle].
private val SUBTITLE_SIZE = stringPreferencesKey("subtitle_size")
private val SUBTITLE_SIZE_PERCENT = longPreferencesKey("subtitle_size_percent")
private val SUBTITLE_POSITION_PERCENT = longPreferencesKey("subtitle_position_percent")
private val SUBTITLE_COLOUR_RGB = longPreferencesKey("subtitle_colour_rgb")
private val SUBTITLE_BOX = booleanPreferencesKey("subtitle_box")
private val SUBTITLE_POSITION = stringPreferencesKey("subtitle_position")
private val SUBTITLE_BOX_LEVEL = stringPreferencesKey("subtitle_box_level")
private val SUBTITLE_BOX_PERCENT = longPreferencesKey("subtitle_box_percent")
private val SUBTITLE_EDGE_PERCENT = longPreferencesKey("subtitle_edge_percent")
private val SUBTITLE_COLOUR = stringPreferencesKey("subtitle_colour")
private val SUBTITLE_EDGE = stringPreferencesKey("subtitle_edge")
private val SUBTITLE_FACE = stringPreferencesKey("subtitle_face")
private val SUBTITLE_BOLD = booleanPreferencesKey("subtitle_bold")
private val SUBTITLE_REPLAY = booleanPreferencesKey("subtitle_replay")

// Android's video decoder choice. See [VideoDecoder].
private val VIDEO_DECODER = stringPreferencesKey("video_decoder")

// Which player opens a video (PR4, [com.tmplayer.player.PlayerChoice]) and the engine and
// playback switches of Settings, Playback (PR5). Every value is read back through an OrNull form.
private val DEFAULT_PLAYER = stringPreferencesKey("default_player")
private val EXTERNAL_HINT_SEEN = booleanPreferencesKey("external_hint_seen")
private val PLAYER_ENGINE = stringPreferencesKey("player_engine")
private val ENGINE_SWITCH_ON_ERROR = booleanPreferencesKey("engine_switch_on_error")
private val SUGGEST_VLC = booleanPreferencesKey("suggest_vlc")
// How each engine has done on this device (PR2, [com.tmplayer.player.EngineHistory]): this device's
// decoders, so it stays behind in a backup.
private val ENGINE_HISTORY = stringPreferencesKey("engine_history")
// What the remedy ladder learned per class of video on this device (RL6, [RemedyMemory]): its decoders, so it stays behind.
private val REMEDY_MEMORY = stringPreferencesKey("remedy_memory")
// The player's engine choice (T9): the pick per video, the retired "Use for all videos on this
// device" ([SettingsStore.retireDevicePick]), and the videos whose lag offer was dismissed. This
// device's decoders, so they stay behind.
private val ENGINE_PICKS = stringPreferencesKey("engine_picks")
private val ENGINE_DEVICE_PICK = stringPreferencesKey("engine_device_pick")
private val LAG_QUIET = stringPreferencesKey("lag_quiet")
private val FRAME_RATE_MATCHING = booleanPreferencesKey("frame_rate_matching")
private val SCAN_THEN_JUMP = booleanPreferencesKey("scan_then_jump")

// A television's player row: the Previous and Next buttons, hidden for a viewer who presses them by mistake.
private val TV_EPISODE_BUTTONS = booleanPreferencesKey("tv_episode_buttons")
private val TUNNELED_PLAYBACK = stringPreferencesKey("tunneled_playback")
// HDR tone mapping and Video range (HX114): this device's screen, so never in a backup.
private val PICTURE_TONE_MAPPING = stringPreferencesKey("picture_tone_mapping")
private val PICTURE_RANGE = stringPreferencesKey("picture_range")
// Dolby and DTS to the television or receiver as they are (A2); off decodes them to plain sound here.
private val AUDIO_PASSTHROUGH = booleanPreferencesKey("audio_passthrough")
private val PLAYBACK_STATS = booleanPreferencesKey("playback_stats")

// Settings, Playback: which way up a player starts ([VideosOpen]).
private val VIDEOS_OPEN = stringPreferencesKey("videos_open")

// The one sound delay for every video on this device (a sound bar): never synced, never in a backup.
private val DEVICE_AUDIO_DELAY = longPreferencesKey("device_audio_delay_ms")

// Play the chat in order, and Repeat this video (EG-F30, EG-F52): see [ChatOrder] and [RepeatVideo].
private val PLAY_CHAT_ORDER = booleanPreferencesKey("play_chat_order")
private val PLAY_ALL_SKIP_WATCHED = booleanPreferencesKey("play_all_skip_watched")
private val KEEP_REPEAT = booleanPreferencesKey("keep_repeat")

// The app-wide languages, under the series memory. See [TrackPreferences].
private val PREFERRED_AUDIO = stringPreferencesKey("preferred_audio_language")
private val PREFERRED_SUBTITLE = stringPreferencesKey("preferred_subtitle_language")
private val SUBTITLE_MODE = stringPreferencesKey("subtitle_mode")

/**
 * One series, as a key.
 *
 * Lower-cased and stripped of everything that is not a letter or a digit, so "Kerala Crime Files"
 * and "Kerala_Crime_Files" are the same show. Two shows would have to differ only in punctuation
 * to collide, and the cost of that is subtitles coming on a video early.
 */
private fun seriesKey(series: String): String = StoredKeys.series(series)

private fun audioKey(series: String) = stringPreferencesKey("audio_$series")
private fun textKey(series: String) = stringPreferencesKey("text_$series")
private fun subtitlesKey(series: String) = booleanPreferencesKey("subs_$series")
private fun seriesNameKey(series: String) = stringPreferencesKey("series_name_$series")

private fun kidsChatsOf(prefs: Preferences): Set<Long> =
    prefs[KIDS_CHATS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()

/** The kids lock's allowed chats as stored, or null while it is not in force. */
private fun allowedChatsOf(prefs: Preferences): Set<Long>? =
    if (KidsLock.inForce(prefs[KIDS_LOCK] == true, prefs[APP_PIN] != null)) kidsChatsOf(prefs) else null

private fun attemptsOf(prefs: Preferences, now: Long): PinAttempts = PinAttempts.restored(
    failures = (prefs[PIN_FAILURES] ?: 0L).toInt(),
    waitLeftMs = prefs[PIN_WAIT_LEFT] ?: 0L,
    stampedAt = prefs[PIN_WAIT_STAMP] ?: 0L,
    now = now,
)

/**
 * A speed remembered for a show, a course, a chat or a topic: see [SpeedMemory]. The scope keeps its
 * colons and a group's minus sign, so chat 12 topic 34 and chat 123 topic 4 never share a key.
 */
private fun speedKey(scope: String) = floatPreferencesKey(StoredKeys.speed(scope))

/** Where playback stopped, so the next launch can offer to continue. */
private fun resumeKey(chatId: Long, messageId: Long) =
    longPreferencesKey("resume_${chatId}_$messageId")

private fun durationKey(chatId: Long, messageId: Long) =
    longPreferencesKey("duration_${chatId}_$messageId")

/** Title, chat and file id, so a half-watched video can be reopened without its chat loaded. */
private fun metaKey(chatId: Long, messageId: Long) =
    stringPreferencesKey("meta_${chatId}_$messageId")

/** The forum topic last browsed in one group, so it opens where the viewer left it. 0 is all. */
private fun topicKey(chatId: Long) = longPreferencesKey("topic_$chatId")

private val DEVELOPER_OPTIONS = booleanPreferencesKey("developer_options")

/** The order a chat's videos are listed in, per chat. See [VideoSort]. */
private fun videoSortKey(chatId: Long) = stringPreferencesKey("vsort_$chatId")

/** Which of a chat's videos are listed, per chat. See [VideoFilter]. */
private fun videoFilterKey(chatId: Long) = stringPreferencesKey("vfilter_$chatId")
private fun videoFacetsKey(chatId: Long) = stringPreferencesKey("vfacets_$chatId")

/** The subtitle and audio offsets the viewer set for one file. See [SyncDelays]. */
private fun delayKey(chatId: Long, messageId: Long) =
    stringPreferencesKey("delay_${chatId}_$messageId")

/** One video's own subtitle look ("This video only", WP-29): this device, per video, never in a backup. */
private fun videoSubtitleKey(chatId: Long, messageId: Long) =
    stringPreferencesKey("substyle_${chatId}_$messageId")

/**
 * The same line again, for the Downloads screen.
 *
 * It cannot read the resume history instead: a video is written there only once three minutes of it
 * have been watched (see [ResumeRules]), and a download the viewer started and walked away from is precisely the one taking
 * up the space they are looking for. This is written the moment playback is allowed to begin.
 */
private fun downloadKey(chatId: Long, messageId: Long) =
    stringPreferencesKey("dl_${chatId}_$messageId")

/** The same line again for a video nobody asked to keep, which playing one leaves behind. */
private const val SYNC_TITLE_MAX = 120
private const val CACHED_PREFIX = "wc_"
private const val SETUP_PENDING = "pending"
private const val SETUP_DONE = "done"
private const val SETUP_REPLAY = "replay"
private const val SETUP_CARD = "card"
private const val TOUR_PENDING = "pending"
private const val TOUR_DONE = "done"

private fun cachedKey(chatId: Long, messageId: Long) =
    stringPreferencesKey("$CACHED_PREFIX${chatId}_$messageId")

private fun touchPrefsOf(prefs: Preferences) = TouchPrefs(
    tapPlaysPauses = prefs[TAP_PLAYS_PAUSES] ?: false,
    doubleTapMs = TouchPrefs.sanitiseDoubleTap(prefs[DOUBLE_TAP_MS]),
    holdSpeed = TouchPrefs.sanitiseHold(prefs[HOLD_SPEED]),
    controlsTimeoutMs = TouchPrefs.sanitiseTimeout(prefs[CONTROLS_TIMEOUT_MS]),
    controlsTimeoutStored = prefs[CONTROLS_TIMEOUT_MS] != null,
    seekGesture = prefs[GESTURE_SEEK] ?: true,
    brightnessGesture = prefs[GESTURE_BRIGHTNESS] ?: true,
    volumeGesture = prefs[GESTURE_VOLUME] ?: true,
    haptics = prefs[PLAYER_HAPTICS] ?: true,
    showRemaining = prefs[SHOW_REMAINING] ?: false,
    rememberBrightness = prefs[REMEMBER_BRIGHTNESS] ?: false,
)

private fun subtitleStyleOf(prefs: Preferences) = SubtitleStyle.from(
    size = prefs[SUBTITLE_SIZE],
    box = prefs[SUBTITLE_BOX],
    boxLevel = prefs[SUBTITLE_BOX_LEVEL],
    position = prefs[SUBTITLE_POSITION],
    colour = prefs[SUBTITLE_COLOUR],
    edge = prefs[SUBTITLE_EDGE],
    face = prefs[SUBTITLE_FACE],
    bold = prefs[SUBTITLE_BOLD],
    sizePercent = prefs[SUBTITLE_SIZE_PERCENT],
    positionPercent = prefs[SUBTITLE_POSITION_PERCENT],
    customColour = prefs[SUBTITLE_COLOUR_RGB],
    boxPercent = prefs[SUBTITLE_BOX_PERCENT],
    edgePercent = prefs[SUBTITLE_EDGE_PERCENT],
)

private fun hintStateOf(p: Preferences): HintState {
    val legacy = buildSet {
        if (p[PLAYER_HINT_SEEN] == true) add(HintIds.PLAYER)
        if (p[TV_BROWSE_HINT_SEEN] == true) add(HintIds.TV_BROWSE)
        if (p[EXTERNAL_HINT_SEEN] == true) add(HintIds.EXTERNAL)
    }
    return HintRegistry.parse(p[HINTS_SEEN], legacy)
}

private fun mobileDataOf(prefs: Preferences): MobileData =
    MobileData.resolve(prefs[MOBILE_DATA], prefs[WIFI_ONLY] ?: false, prefs[SAVE_MOBILE_DATA] ?: false)

private fun trackPreferencesOf(prefs: Preferences) =
    TrackPreferences.from(prefs[PREFERRED_AUDIO], prefs[PREFERRED_SUBTITLE], prefs[SUBTITLE_MODE])

private fun overlayRecordOf(
    prefs: Preferences,
    overlay: LiveResumeHeartbeat.LiveOverlay,
): ResumeRecord? {
    val ids = SettingsStore.progressKey(overlay.chatId, overlay.messageId)
    val encoded = overlay.description ?: prefs[stringPreferencesKey("meta_$ids")]
    val durationMs = overlay.durationMs.takeIf { it > 0L } ?: prefs[longPreferencesKey("duration_$ids")] ?: 0L
    val decoded = ResumeRecord.decode(
        key = ids,
        encoded = encoded,
        positionMs = overlay.positionMs,
        durationMs = durationMs,
    ) ?: return null
    return if (overlay.updatedAt > decoded.updatedAt) decoded.copy(updatedAt = overlay.updatedAt) else decoded
}

private fun mergeOverlayIntoContinue(
    prefs: Preferences,
    base: List<ResumeRecord>,
    overlay: LiveResumeHeartbeat.LiveOverlay?,
): List<ResumeRecord> {
    if (overlay == null) return base
    val allowed = allowedChatsOf(prefs)
    if (!KidsLock.allows(allowed, overlay.chatId)) return base
    val liveRecord = overlayRecordOf(prefs, overlay) ?: return base
    val without = base.filterNot { it.chatId == overlay.chatId && it.messageId == overlay.messageId }
    return (without + liveRecord).sortedByDescending { it.updatedAt }
}

private fun continueWatchingOf(
    prefs: Preferences,
    overlay: LiveResumeHeartbeat.LiveOverlay? = null,
): List<ResumeRecord> {
    // The kids lock reads its chats off the same map, so the row can never be drawn for a
    // moment with the lock and the records out of step.
    val allowed = allowedChatsOf(prefs)
    val base = buildList {
        for ((key, value) in prefs.asMap()) {
            val name = key.name
            if (!name.startsWith("resume_")) continue
            val ids = name.removePrefix("resume_")
            val positionMs = value as? Long ?: continue
            val record = ResumeRecord.decode(
                key = ids,
                encoded = prefs[stringPreferencesKey("meta_$ids")],
                positionMs = positionMs,
                durationMs = prefs[longPreferencesKey("duration_$ids")] ?: 0L,
            ) ?: continue
            if (KidsLock.allows(allowed, record.chatId)) add(record)
        }
    }.sortedByDescending { it.updatedAt }
    return openPlaces(prefs, mergeOverlayIntoContinue(prefs, base, overlay))
}

/** Watched marks end places where they are made and in the sync, each with a removal line here. */
private fun openPlaces(prefs: Preferences, records: List<ResumeRecord>): List<ResumeRecord> {
    val removals = buildMap {
        for ((key, value) in prefs.asMap()) {
            if (!key.name.startsWith(SyncDocuments.RESUME_REMOVAL_PREFIX)) continue
            put(key.name.removePrefix(SyncDocuments.RESUME_REMOVAL_PREFIX), value as? Long ?: continue)
        }
    }
    return ContinueRules.open(records, emptyMap(), removals)
}

private fun decodeDownload(prefs: Preferences, ids: String, encoded: String?): ResumeRecord? =
    ResumeRecord.decode(
        key = ids,
        encoded = encoded,
        positionMs = prefs[longPreferencesKey("resume_$ids")] ?: 0L,
        durationMs = prefs[longPreferencesKey("duration_$ids")] ?: 0L,
    )

private fun decodeCachedListOf(prefs: Preferences): List<ResumeRecord> = buildList {
    for ((key, value) in prefs.asMap()) {
        val name = key.name
        if (!name.startsWith(CACHED_PREFIX)) continue
        val ids = name.removePrefix(CACHED_PREFIX)
        val record = ResumeRecord.decode(
            key = ids,
            encoded = value as? String,
            positionMs = prefs[longPreferencesKey("resume_$ids")] ?: 0L,
            durationMs = prefs[longPreferencesKey("duration_$ids")] ?: 0L,
        ) ?: continue
        add(record)
    }
    // The single record older installs wrote, carried across so the first launch after an
    // update knows what it is holding rather than starting from an empty list beside a full disk.
    val legacy = prefs[CACHED_VIDEO_IDS]
    if (legacy != null && none { SettingsStore.progressKey(it.chatId, it.messageId) == legacy }) {
        ResumeRecord.decode(
            key = legacy,
            encoded = prefs[CACHED_VIDEO],
            positionMs = prefs[longPreferencesKey("resume_$legacy")] ?: 0L,
            durationMs = prefs[longPreferencesKey("duration_$legacy")] ?: 0L,
        )?.let(::add)
    }
}.sortedByDescending { it.updatedAt }

/**
 * In-memory snapshot of the preferences a player reads on open, kept warm in [SettingsStore] so
 * opening a video does zero DataStore suspensions once the store has emitted (falling back to a
 * single `prefs.data.first()` read if cold) and rebinds cleanly across multi-account switches.
 */
class PlayerLaunchPrefs internal constructor(
    private val snapshot: Preferences,
    val autoplayNext: Boolean,
    /** Subtitles for a moment after a jump back, off unless switched on. */
    val subtitleReplay: Boolean,
    val keepRepeat: Boolean,
    val downloadBeforePlaying: Boolean,
    val lowStorageMode: Boolean,
    val mobileData: MobileData,
    val saveMobileData: Boolean,
    val resumeRewindMs: Long,
    val trackPreferences: TrackPreferences,
    val downmixChoice: Boolean?,
    val volumeBoost: Boolean,
    val volumeWarning: Boolean,
    val volumeWarningSeen: Boolean,
    val scanThenJump: Boolean,
    val tvEpisodeButtons: Boolean,
    val nightMode: Boolean,
    val evenVolume: Boolean,
    val playerVolume: Int,
    val skipSilence: Boolean,
    val backgroundAudio: Boolean,
    val videoDecoder: VideoDecoder,
    val tunneledMode: com.tmplayer.player.TunneledMode,
    val pictureToneMapping: com.tmplayer.player.ToneMapChoice,
    val pictureRange: com.tmplayer.player.RangeChoice,
    val audioPassthrough: Boolean,
    val playbackStats: Boolean,
    val videosOpen: com.tmplayer.player.VideosOpen,
    val deviceAudioDelayMs: Long,
    val subtitleStyle: SubtitleStyle,
    val touchPrefs: TouchPrefs,
    val switchEngineOnError: Boolean,
    val engineChoice: com.tmplayer.player.EngineChoice,
    val engineHistory: com.tmplayer.player.EngineHistory,
    private val overlayProvider: () -> LiveResumeHeartbeat.LiveOverlay? = { null },
) {
    private val hints: HintState by lazy(LazyThreadSafetyMode.PUBLICATION) { hintStateOf(snapshot) }
    private val enginePicks by lazy(LazyThreadSafetyMode.PUBLICATION) {
        com.tmplayer.player.EnginePicks.decode(snapshot[ENGINE_PICKS])
    }
    private val lagQuietKeys by lazy(LazyThreadSafetyMode.PUBLICATION) {
        com.tmplayer.player.VideoKeySet.decode(snapshot[LAG_QUIET])
    }
    private val baseContinueWatching: List<ResumeRecord> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        continueWatchingOf(snapshot)
    }
    val continueWatching: List<ResumeRecord>
        get() = overlayProvider()?.let { openPlaces(snapshot, mergeOverlayIntoContinue(snapshot, baseContinueWatching, it)) }
            ?: baseContinueWatching

    fun hintSeen(id: String): Boolean = hints.count(id) >= 1
    fun hintCount(id: String): Int = hints.count(id)

    fun trackChoice(series: String): TrackChoice {
        val key = seriesKey(series)
        return TrackChoice(
            audioLanguage = snapshot[audioKey(key)]?.takeIf { it.isNotBlank() },
            textLanguage = snapshot[textKey(key)]?.takeIf { it.isNotBlank() },
            subtitlesOn = snapshot[subtitlesKey(key)] ?: false,
        )
    }

    fun openingSpeed(fileSpeed: Float?, scopes: SpeedMemory.Scopes): Float =
        SpeedMemory.resolve(
            file = fileSpeed,
            series = scopes.series?.let { snapshot[speedKey(it)] },
            chat = scopes.chat?.let { snapshot[speedKey(it)] },
        )

    fun syncDelays(chatId: Long, messageId: Long): SyncDelays =
        SyncDelays.decode(snapshot[delayKey(chatId, messageId)])

    fun videoSubtitleStyle(chatId: Long, messageId: Long): SubtitleStyle? =
        SubtitleStyle.decode(snapshot[videoSubtitleKey(chatId, messageId)])

    internal fun snapshotResumePosition(chatId: Long, messageId: Long): Long =
        snapshot[resumeKey(chatId, messageId)] ?: 0L

    fun resumePosition(chatId: Long, messageId: Long): Long =
        overlayProvider()?.takeIf { it.chatId == chatId && it.messageId == messageId }?.positionMs
            ?: snapshotResumePosition(chatId, messageId)

    fun resumeRecord(chatId: Long, messageId: Long): ResumeRecord? {
        val live = overlayProvider()?.takeIf { it.chatId == chatId && it.messageId == messageId }
        if (live != null) {
            overlayRecordOf(snapshot, live)?.let { return it }
        }
        val positionMs = snapshot[resumeKey(chatId, messageId)] ?: return null
        return ResumeRecord.decode(
            key = SettingsStore.progressKey(chatId, messageId),
            encoded = snapshot[metaKey(chatId, messageId)],
            positionMs = positionMs,
            durationMs = snapshot[durationKey(chatId, messageId)] ?: 0L,
        )
    }

    fun resumeRecordFor(item: MediaItem): ResumeRecord? =
        VideoCopies.resumeOf(item, continueWatching) ?: resumeRecord(item.chatId, item.messageId)

    fun resumeStart(chatId: Long, messageId: Long): Long =
        ResumeRewind.start(resumePosition(chatId, messageId), resumeRewindMs)

    fun resumeStartFor(item: MediaItem): Long {
        val saved = resumeRecordFor(item)?.positionMs ?: resumePosition(item.chatId, item.messageId)
        return ResumeRewind.inside(ResumeRewind.start(saved, resumeRewindMs), item.durationSec * 1000L)
    }

    fun downloadRecord(chatId: Long, messageId: Long): ResumeRecord? {
        val ids = SettingsStore.progressKey(chatId, messageId)
        return decodeDownload(snapshot, ids, snapshot[downloadKey(chatId, messageId)])
    }

    fun isKeptDownload(chatId: Long, messageId: Long): Boolean =
        snapshot[downloadKey(chatId, messageId)] != null

    fun cachedVideos(): List<ResumeRecord> = decodeCachedListOf(snapshot)

    fun enginePick(chatId: Long, messageId: Long): com.tmplayer.player.EnginePick? =
        enginePicks.pickFor(ProgressKeys.of(chatId, messageId))

    fun lagQuiet(chatId: Long, messageId: Long): Boolean =
        ProgressKeys.of(chatId, messageId) in lagQuietKeys

    fun remedyMemory(today: Int): RemedyMemory =
        RemedyMemory.decode(snapshot[REMEDY_MEMORY], today)

    internal companion object {
        fun from(
            prefs: Preferences,
            overlayProvider: () -> LiveResumeHeartbeat.LiveOverlay? = { null },
        ): PlayerLaunchPrefs {
            val hints = hintStateOf(prefs)
            return PlayerLaunchPrefs(
                snapshot = prefs,
                autoplayNext = prefs[AUTOPLAY_NEXT] ?: true,
                subtitleReplay = prefs[SUBTITLE_REPLAY] ?: false,
                keepRepeat = prefs[KEEP_REPEAT] ?: false,
                downloadBeforePlaying = prefs[DOWNLOAD_FIRST] ?: false,
                lowStorageMode = prefs[LOW_STORAGE_MODE] ?: false,
                mobileData = mobileDataOf(prefs),
                saveMobileData = prefs[SAVE_MOBILE_DATA] ?: false,
                resumeRewindMs = ResumeRewind.sanitise(prefs[RESUME_REWIND]),
                trackPreferences = trackPreferencesOf(prefs),
                downmixChoice = prefs[DOWNMIX_STEREO],
                volumeBoost = prefs[VOLUME_BOOST] ?: false,
                volumeWarning = prefs[VOLUME_WARNING] ?: true,
                volumeWarningSeen = hints.count(HintIds.VOLUME_WARNING) >= 1,
                scanThenJump = prefs[SCAN_THEN_JUMP] ?: false,
                tvEpisodeButtons = prefs[TV_EPISODE_BUTTONS] ?: true,
                nightMode = prefs[NIGHT_MODE] ?: false,
                evenVolume = prefs[EVEN_VOLUME] ?: SettingsDefaults.evenVolume,
                playerVolume = com.tmplayer.player.PlayerVolume.sanitise(prefs[PLAYER_VOLUME]),
                skipSilence = prefs[SKIP_SILENCE] ?: false,
                backgroundAudio = prefs[BACKGROUND_AUDIO] ?: false,
                videoDecoder = VideoDecoder.from(prefs[VIDEO_DECODER]),
                tunneledMode = com.tmplayer.player.TunneledMode.from(prefs[TUNNELED_PLAYBACK]),
                pictureToneMapping = com.tmplayer.player.ToneMapChoice.from(prefs[PICTURE_TONE_MAPPING]),
                pictureRange = com.tmplayer.player.RangeChoice.from(prefs[PICTURE_RANGE]),
                audioPassthrough = prefs[AUDIO_PASSTHROUGH] ?: true,
                playbackStats = prefs[PLAYBACK_STATS] ?: false,
                videosOpen = com.tmplayer.player.VideosOpen.from(prefs[VIDEOS_OPEN]),
                deviceAudioDelayMs = SyncDelays.audio(prefs[DEVICE_AUDIO_DELAY]),
                subtitleStyle = subtitleStyleOf(prefs),
                touchPrefs = touchPrefsOf(prefs),
                switchEngineOnError = prefs[ENGINE_SWITCH_ON_ERROR] ?: true,
                engineChoice = com.tmplayer.player.EngineChoice.from(prefs[PLAYER_ENGINE]),
                engineHistory = com.tmplayer.player.EngineHistory.decode(prefs[ENGINE_HISTORY]),
                overlayProvider = overlayProvider,
            )
        }
    }
}

private class WarmLaunchPrefs(val store: DataStore<Preferences>) {
    private class Entry(val stamp: AccountStamp, val raw: Preferences, val launch: PlayerLaunchPrefs)

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val liveTracker = LiveResumeHeartbeat.forStore(store)
    private val overlayLookup: () -> LiveResumeHeartbeat.LiveOverlay? = { liveTracker.overlayFor() }

    @Volatile
    private var entry: Entry? = null

    private val superseded = ArrayList<Preferences>(MAX_SUPERSEDED)
    private var inFlightDirectEdits = 0
    private var nextEpoch = 0L
    private var appliedEpoch = 0L
    private var collector: Job? = null
    private var themeMigration: CompletableDeferred<Unit>? = null

    init {
        startCollector()
    }

    fun current(): PlayerLaunchPrefs? {
        val e = entry ?: return null
        val now = Accounts.stamp
        if (e.stamp != now || Accounts.activeFolder.value != now.folder) return null
        return e.launch
    }

    suspend fun get(): PlayerLaunchPrefs {
        current()?.let { return it }
        val stampBefore = Accounts.stamp
        val p = store.data.first()
        val built = PlayerLaunchPrefs.from(p, overlayLookup)
        synchronized(lock) {
            val now = Accounts.stamp
            if (now == stampBefore && Accounts.activeFolder.value == now.folder && inFlightDirectEdits == 0 && entry == null) {
                entry = Entry(stampBefore, p, built)
            }
        }
        return built
    }

    fun beginDirectEdit() = synchronized(lock) {
        inFlightDirectEdits++
    }

    fun allocateEpoch(): Long = synchronized(lock) {
        ++nextEpoch
    }

    /**
     * Publishes a direct edit. [before] is what the edit started from: the collector may not have
     * handed it over yet (a cold start), and arriving late it must not undo the edit.
     */
    fun onDirectEdited(stamp: AccountStamp, epoch: Long, before: Preferences?, updated: Preferences) {
        val built = PlayerLaunchPrefs.from(updated, overlayLookup)
        synchronized(lock) {
            val now = Accounts.stamp
            if (now != stamp || Accounts.activeFolder.value != stamp.folder) return
            if (epoch < appliedEpoch) {
                rememberSuperseded(updated)
                return
            }
            before?.takeIf { it !== updated }?.let(::rememberSuperseded)
            entry?.raw?.takeIf { it !== updated }?.let(::rememberSuperseded)
            appliedEpoch = epoch
            entry = Entry(stamp, updated, built)
        }
    }

    fun endDirectEdit() = synchronized(lock) {
        inFlightDirectEdits = (inFlightDirectEdits - 1).coerceAtLeast(0)
    }

    fun onProfileSwitch() {
        synchronized(lock) {
            entry = null
            superseded.clear()
        }
        startCollector()
    }

    fun close() {
        synchronized(lock) {
            collector?.cancel()
            collector = null
            themeMigration?.complete(Unit)
            themeMigration = null
            entry = null
            superseded.clear()
        }
    }

    suspend fun awaitThemeMigration() {
        synchronized(lock) { themeMigration }?.await()
    }

    private fun rememberSuperseded(raw: Preferences) {
        if (superseded.any { it === raw }) return
        if (superseded.size >= MAX_SUPERSEDED) superseded.removeAt(0)
        superseded += raw
    }

    private fun startCollector() {
        val migDone = CompletableDeferred<Unit>()
        val boundStamp = synchronized(lock) {
            collector?.cancel()
            themeMigration?.complete(Unit)
            themeMigration = migDone
            Accounts.stamp
        }
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var first = true
            try {
                store.data.collect { p ->
                    val cold = first
                    if (first) {
                        first = false
                        if (p[THEME_CHOICE] == null && p.asMap().isNotEmpty()) {
                            val _ = runCatchingCancellable {
                                store.updateData { cur ->
                                    if (cur[THEME_CHOICE] == null && cur.asMap().isNotEmpty()) {
                                        cur.toMutablePreferences().apply { this[THEME_CHOICE] = ThemeChoice.System.name }.toPreferences()
                                    } else {
                                        cur
                                    }
                                }
                            }.logFailure("SettingsStore", "updateData")
                        }
                        migDone.complete(Unit)
                    }
                    // The first read can be from before a write of ours that has since landed (a slow
                    // reader thread, a cold start): published, it would take that write back out of
                    // the snapshot. Then only what the store still holds goes in.
                    val epoch = synchronized(lock) { appliedEpoch }
                    if (cold && epoch > 0 && store.data.first() != p) return@collect
                    val built = PlayerLaunchPrefs.from(p, overlayLookup)
                    synchronized(lock) {
                        if (cold && appliedEpoch != epoch) return@synchronized
                        val now = Accounts.stamp
                        if (now != boundStamp || Accounts.activeFolder.value != boundStamp.folder) return@synchronized
                        if (entry?.raw === p) return@synchronized
                        if (superseded.any { it === p }) return@synchronized
                        if (inFlightDirectEdits > 0) return@synchronized
                        entry = Entry(boundStamp, p, built)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            } finally {
                migDone.complete(Unit)
            }
        }
        synchronized(lock) {
            collector = job
        }
    }

    private companion object {
        const val MAX_SUPERSEDED = 32
    }
}

private object WarmLaunchRegistry {
    private const val MAX_STORES = 16
    private val lock = Any()
    private val holders = ArrayList<WarmLaunchPrefs>(4)

    init {
        Accounts.onSwitch {
            val active = synchronized(lock) { holders.toList() }
            for (holder in active) holder.onProfileSwitch()
        }
    }

    fun forStore(store: DataStore<Preferences>): WarmLaunchPrefs = synchronized(lock) {
        val index = holders.indexOfFirst { it.store === store }
        if (index >= 0) {
            val found = holders.removeAt(index)
            holders += found
            return@synchronized found
        }
        var evicted: WarmLaunchPrefs? = null
        if (holders.size >= MAX_STORES) evicted = holders.removeAt(0)
        WarmLaunchPrefs(store).also {
            holders += it
            evicted?.close()
        }
    }
}

/**
 * Every setting and every small record the app keeps, over one preferences DataStore.
 *
 * The store is handed in rather than built here, because DataStore allows exactly one live
 * instance per file in a process: each app opens it once, with [openDataStore], and every
 * `SettingsStore` shares that instance.
 */
class SettingsStore(private val prefs: DataStore<Preferences>) : AllowedChatsSource, CorrectionsSource, AddedChatsSource {

    private val warmLaunch: WarmLaunchPrefs = WarmLaunchRegistry.forStore(prefs)
    private val liveResume: LiveResumeHeartbeat.Tracker = LiveResumeHeartbeat.forStore(prefs)

    init {
        liveResume.attachHandlers(
            onFold = ::foldCrashRecord,
            onSwitchFlush = ::flushOverlayForFolder,
        )
    }

    /**
     * The warm [PlayerLaunchPrefs] snapshot for the active profile when already populated in memory,
     * or null before the store's first emission (or immediately across a profile switch before rebind).
     */
    val launchPrefs: PlayerLaunchPrefs?
        get() = warmLaunch.current()

    /**
     * Returns the warm [PlayerLaunchPrefs] snapshot with zero DataStore suspensions when populated,
     * falling back to a single `prefs.data.first()` read if cold before first emission.
     */
    suspend fun playerLaunchPrefs(): PlayerLaunchPrefs {
        liveResume.awaitFolded()
        return warmLaunch.current() ?: warmLaunch.get()
    }

    private suspend fun DataStore<Preferences>.edit(transform: suspend (MutablePreferences) -> Unit): Preferences {
        val ctx = currentCoroutineContext()
        val owner = ctx[AccountOwner]?.stamp
        val address = ctx[AccountAddress]
        // An edit addressed to the profile now open (a crash record folded at start) is direct too:
        // the launch cache has to show it by the time the write returns, or the next read of a
        // video's place can still be the one from before the crash.
        val direct = (address == null || address.folder == Accounts.activeFolder.value) &&
            (owner == null || owner == Accounts.stamp)
        var editedStamp: AccountStamp? = null
        var before: Preferences? = null
        var epoch = 0L
        if (direct) warmLaunch.beginDirectEdit()
        return try {
            val updated = this.updateData { current ->
                before = current
                val wasEmpty = current.asMap().isEmpty()
                val neededImplicitSystem = !wasEmpty && current[THEME_CHOICE] == null
                val next = current.toMutablePreferences().apply {
                    if (neededImplicitSystem) this[THEME_CHOICE] = ThemeChoice.System.name
                    transform(this)
                }
                if (wasEmpty && next[THEME_CHOICE] == null && next.asMap().isNotEmpty()) {
                    next[THEME_CHOICE] = ThemeChoice.Default.name
                }
                val saved = next.toPreferences()
                if (direct) {
                    val now = Accounts.stamp
                    if ((owner == null || owner == now) && Accounts.activeFolder.value == now.folder &&
                        (address == null || address.folder == now.folder)
                    ) {
                        editedStamp = now
                        epoch = warmLaunch.allocateEpoch()
                    }
                }
                saved
            }
            val s = editedStamp
            if (s != null && (owner == null || owner == Accounts.stamp)) {
                warmLaunch.onDirectEdited(s, epoch, before, updated)
            }
            updated
        } finally {
            if (direct) warmLaunch.endDirectEdit()
        }
    }

    /**
     * One preference, read the way every preference here is read.
     *
     * DataStore re-emits the entire preference map to every collector on every write, and a freshly
     * built Set or Map compares by identity under Compose's strong skipping, so [distinctUntilChanged]
     * is what stops a write about one thing from redrawing everything else. The mapping runs off the
     * main thread because some of these walk every key in the store and decode as they go.
     */
    private fun <T> read(transform: (Preferences) -> T): Flow<T> = prefs.data
        .map(transform)
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    /**
     * [block] as the work of [owner]'s profile (HX88): its writes are dropped by the store once
     * another profile is open ([AccountScopedDataStore]). A player or a download passes the stamp it
     * was made under, so a save that starts after a switch never lands in the next profile.
     */
    private suspend fun owned(owner: AccountStamp?, block: suspend () -> Unit) {
        if (owner == null) block() else withContext(AccountOwner(owner)) { block() }
    }

    // ---- added chats ------------------------------------------------------------------------

    private fun storedChoice(prefs: Preferences) = AddedChoice(
        AddedChats.modeOf(prefs[ADDED_CHATS_MODE]),
        AddedChats.decode(prefs[ADDED_CHATS]),
        AddedFolders.decode(prefs[ADDED_FOLDERS]),
    )

    /** The folder book off the disk, then every change to it. */
    override val folderBook: Flow<FolderBook>
        get() = flow {
            FolderBooks.load()
            emitAll(FolderBooks.book)
        }.flowOn(Dispatchers.IO)

    /** When the viewer last chose chats, for the newest choice to win in the sync file ([SyncChats]). */
    private fun stampChoice(prefs: MutablePreferences) {
        prefs[longPreferencesKey(SyncDocuments.CHOICE_AT)] = System.currentTimeMillis()
    }

    /** The chats the viewer added, with the mode beside them. See [AddedChats]. */
    override val addedChats: Flow<AddedChoice> = read { prefs ->
        storedChoice(prefs)
    }

    /**
     * Stores the whole answer the picker came back with, which is the only way the set changes as
     * a whole: Done always writes [AddedMode.Picked], even for an empty choice, because an empty
     * answer is an answer. The key is NOT removed when the list empties, since an absent key
     * means "never asked".
     */
    suspend fun setAddedChats(chats: List<AddedChat>) {
        prefs.edit { prefs ->
            stampChoice(prefs)
            prefs[ADDED_CHATS] = AddedChats.encode(chats)
            prefs[ADDED_CHATS_MODE] = AddedChats.MODE_PICKED
        }
    }

    /**
     * Stores the picker's whole answer in one edit (HX86): under [AddedMode.All], the "All chats"
     * switch is on and the ticked chats are kept beside it, untouched, so switching it off brings
     * them back. The switch flipped on and off before Done writes once, the last state.
     */
    suspend fun setAddedChoice(choice: AddedChoice) {
        prefs.edit { prefs ->
            stampChoice(prefs)
            prefs[ADDED_CHATS] = AddedChats.encode(choice.chats)
            prefs[ADDED_CHATS_MODE] = if (choice.mode == AddedMode.All) AddedChats.MODE_ALL else AddedChats.MODE_PICKED
            writeFolders(prefs, choice.folders)
        }
    }

    private fun writeFolders(prefs: MutablePreferences, folders: List<AddedFolder>) {
        if (folders.isEmpty()) prefs.remove(ADDED_FOLDERS) else prefs[ADDED_FOLDERS] = AddedFolders.encode(folders)
    }

    /**
     * Adds [folder] whole, from the empty folder page, beside the picks, which stay as they are.
     * Only a picked choice changes, as [addChat].
     */
    suspend fun addFolder(folder: AddedFolder) {
        // A follow with no account lets nothing through, for ever.
        if (folder.account == 0L) return
        prefs.edit { prefs ->
            if (AddedChats.modeOf(prefs[ADDED_CHATS_MODE]) != AddedMode.Picked) return@edit
            stampChoice(prefs)
            writeFolders(prefs, AddedFolders.decode(prefs[ADDED_FOLDERS]).filter { it.id != folder.id } + folder.copy(leftOut = emptySet()))
        }
    }

    /** The followed folders once Telegram listed its folders ([AddedFolders.listed]); the picks stay. */
    suspend fun listedFolders(there: Set<Int>, renamed: Map<Int, Pair<String, String>> = emptyMap()) {
        prefs.edit { prefs ->
            val now = AddedFolders.decode(prefs[ADDED_FOLDERS])
            val next = AddedFolders.listed(now, there, renamed)
            if (next != now) writeFolders(prefs, next)
        }
    }

    /** Brings the followed folders up to date with a fresh read of them ([AddedFolders.settled]). */
    suspend fun settleFolders(change: (List<AddedFolder>) -> List<AddedFolder>) {
        prefs.edit { prefs ->
            val now = AddedFolders.decode(prefs[ADDED_FOLDERS])
            val next = change(now)
            if (next != now) writeFolders(prefs, next)
        }
    }

    /**
     * Every chat, as an answer rather than as silence (HX28's "Keep all my chats"). No screen
     * writes this any more, since choosing chats became mandatory; kept so stored [AddedMode.All]
     * answers, older backups and the store parity tests stay valid.
     */
    suspend fun keepAllChats() {
        prefs.edit { prefs ->
            prefs.remove(ADDED_CHATS)
            prefs[ADDED_CHATS_MODE] = AddedChats.MODE_ALL
        }
    }

    /** Adds one chat to the choice, for the star-and-add row outside the picker. */
    suspend fun addChat(chatId: Long, title: String) {
        prefs.edit { prefs ->
            val mode = AddedChats.modeOf(prefs[ADDED_CHATS_MODE])
            // Adding one chat while every chat is shown would narrow the app to that chat alone,
            // which nobody asked for, so the choice is only touched once the viewer has made one.
            if (mode != AddedMode.Picked) return@edit
            stampChoice(prefs)
            prefs[ADDED_CHATS] = AddedChats.encode(AddedChats.with(AddedChats.decode(prefs[ADDED_CHATS]), AddedChat(chatId, title)))
            writeFolders(prefs, AddedFolders.takingBack(AddedFolders.decode(prefs[ADDED_FOLDERS]), chatId))
        }
    }

    /**
     * Takes one chat out of the choice. Nothing in Telegram changes, and downloads and history stay.
     *
     * Under "every chat" (unanswered or Keep all), [everything] is the chat list the viewer sees:
     * the choice becomes those chats but this one ([AddedChats.removing]), which is what the chat
     * menu's "Remove from TMPlayer" does. Without it, only a picked choice changes.
     */
    suspend fun removeChat(chatId: Long, everything: List<AddedChat> = emptyList()) {
        prefs.edit { prefs ->
            val now = storedChoice(prefs)
            val next = AddedChats.removing(now, chatId, everything)
            if (next == now) return@edit
            stampChoice(prefs)
            prefs[ADDED_CHATS] = AddedChats.encode(next.chats)
            prefs[ADDED_CHATS_MODE] = AddedChats.MODE_PICKED
            writeFolders(prefs, next.folders)
        }
    }

    /**
     * Turns "All chats" off from a chat's menu (HX86), where Remove is not offered while it is on:
     * the kept picks come back ([AddedChats.turningOffAll]). Nothing to do when the switch is off, so
     * a second press, or the picker having turned it off meanwhile, writes nothing.
     */
    suspend fun turnOffAllChats(everything: List<ChatSummary>, listComplete: Boolean) {
        prefs.edit { prefs ->
            val now = storedChoice(prefs)
            val next = AddedChats.turningOffAll(now, everything, listComplete)
            if (next == now) return@edit
            stampChoice(prefs)
            prefs[ADDED_CHATS] = AddedChats.encode(next.chats)
            prefs[ADDED_CHATS_MODE] = AddedChats.MODE_PICKED
            writeFolders(prefs, next.folders)
        }
    }

    /**
     * The one-time fold of the retired hidden chats into the added chats ([AddedChats.withoutHidden]),
     * then the old setting is deleted. Waits, with the setting kept, while the fold needs a chat
     * list and [everything] is empty. Text that does not parse counts as nothing hidden.
     */
    override suspend fun migrateHiddenChats(everything: List<AddedChat>) {
        prefs.edit { prefs ->
            val raw = prefs[HIDDEN_CHATS] ?: return@edit
            val now = storedChoice(prefs)
            val next = AddedChats.withoutHidden(now, AddedChats.hiddenIds(raw), everything) ?: return@edit
            if (next != now && next.mode == AddedMode.Picked) {
                prefs[ADDED_CHATS] = AddedChats.encode(next.chats)
                prefs[ADDED_CHATS_MODE] = AddedChats.MODE_PICKED
            }
            prefs.remove(HIDDEN_CHATS)
        }
    }

    // ---- favourites -------------------------------------------------------------------------

    val favorites: Flow<Set<Long>> = read { prefs ->
        prefs[FAVORITES].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    }

    suspend fun toggleFavorite(chatId: Long): Boolean {
        var nowFavorite = false
        prefs.edit { prefs ->
            val current = prefs[FAVORITES].orEmpty().toMutableSet()
            val key = chatId.toString()
            nowFavorite = if (current.remove(key)) false else current.add(key)
            prefs[FAVORITES] = current
            // A star the viewer set on an upgraded group is theirs, not the carried one ([SyncDocuments.collect]).
            val own = "own:$chatId"
            val marks = prefs[CHAT_UPGRADES].orEmpty()
            if (nowFavorite && chatId in upgradesDone(prefs, UpgradeTarget.Favorites).values) prefs[CHAT_UPGRADES] = marks + own
            if (!nowFavorite && own in marks) prefs[CHAT_UPGRADES] = marks - own
            // When it was unstarred, for the sync (HX96 review); starred again, the time is no news.
            if (!nowFavorite) SyncRemovals.favourite(prefs, chatId) else prefs.remove(longPreferencesKey(SyncDocuments.FAVOURITE_REMOVAL_PREFIX + key))
            SyncRemovals.prune(prefs)
        }
        return nowFavorite
    }

    /**
     * Wipes every preference: favourites, watch history, size limits, the lot.
     *
     * Signing out has to leave nothing of the previous account behind. Two things survive, and
     * neither is about the account: the light or dark choice, and whether colours come from the
     * wallpaper. Those describe the phone, not the Telegram account signed into it, and flipping
     * the app to dark halfway through signing out reads as a fault rather than as privacy.
     *
     * With [keepDownloads], the records of downloads in the Downloads folder survive too, with the
     * flag saying the old ones were moved there: those files are the viewer's and outlive the
     * account, and a file with no record is one nothing in the app can play or delete. A download
     * still in TDLib's cache has no path and goes, since signing out empties that cache anyway.
     */
    suspend fun clearEverything(keepDownloads: Boolean = false) {
        val updated = prefs.edit { prefs ->
            val theme = prefs[THEME_CHOICE]
            val pureBlack = prefs[PURE_BLACK]
            val accent = prefs[ACCENT]
            val dynamic = prefs[DYNAMIC_COLOUR]
            val uiScale = prefs[UI_SCALE]
            // How light the device needs the app to be is the device's, not the account's, and so
            // is how sparingly it may use the mobile data it pays for.
            val device = listOf(LIGHTER_PICTURES, REDUCE_MOTION, HEAVY_EFFECTS, DEVICE_LIGHT, DEVICE_CARD_DISMISSED, DEVICE_HINT_SHOWN, SAVE_MOBILE_DATA, WATCH_NEXT_ASKED, INTRO_SEEN, FAST_SLOW, CARRIED_KEY)
                .mapNotNull { key -> prefs[key]?.let { Pair(key, it) } }
            val effects = prefs[EFFECTS]
            val fastMode = prefs[FAST_MODE]
            val frames = prefs[FAST_FRAMES]
            val reduceBlur = prefs[REDUCE_BLUR]
            val keptMobileData = prefs[MOBILE_DATA]
            val closedCards = prefs[DISMISSED_CARDS]
            val customAccent = prefs[ACCENT_CUSTOM]
            val typeface = prefs[APP_TYPEFACE]
            val highContrast = prefs[HIGH_CONTRAST]
            val migrated = prefs[DOWNLOADS_MIGRATED]
            val support = SUPPORT_KEYS.mapNotNull { key -> prefs[key]?.let { Pair(key, it) } }
            val supportNever = prefs[SUPPORT_NEVER]
            val supporter = prefs[SUPPORT_SUPPORTER]
            val starred = prefs[SUPPORT_STARRED]
            val reminders = prefs[SPONSOR_REMINDERS]
            val recent = prefs[SUPPORT_RECENT]
            val supportPlaces = prefs[SUPPORT_PLACES]
            val kept = if (keepDownloads) {
                prefs.asMap().mapNotNull { (key, value) ->
                    val ids = key.name.removePrefixOrNull("dl_") ?: return@mapNotNull null
                    val record = decodeDownload(prefs, ids, value as? String) ?: return@mapNotNull null
                    if (record.localPath == null) null else Pair(stringPreferencesKey(key.name), value as String)
                }
            } else {
                emptyList()
            }
            // How often the tour was skipped is the device's, so a sign out and the tour offered
            // again do not start the count over: two skips on this device silence the hints (WP-68).
            val tourSkips = hintStateOf(prefs).count(HintIds.TOUR_SKIPPED)
            prefs.clear()
            if (tourSkips > 0) prefs[HINTS_SEEN] = HintRegistry.encode(HintRegistry.raise(HintState(), HintIds.TOUR_SKIPPED, tourSkips))
            prefs[THEME_CHOICE] = theme ?: ThemeChoice.Default.name
            pureBlack?.let { prefs[PURE_BLACK] = it }
            accent?.let { prefs[ACCENT] = it }
            dynamic?.let { prefs[DYNAMIC_COLOUR] = it }
            uiScale?.let { prefs[UI_SCALE] = it }
            customAccent?.let { prefs[ACCENT_CUSTOM] = it }
            typeface?.let { prefs[APP_TYPEFACE] = it }
            highContrast?.let { prefs[HIGH_CONTRAST] = it }
            for ((key, value) in device) prefs[key] = value
            effects?.let { prefs[EFFECTS] = it }
            fastMode?.let { prefs[FAST_MODE] = it }
            frames?.let { prefs[FAST_FRAMES] = it }
            reduceBlur?.let { prefs[REDUCE_BLUR] = it }
            keptMobileData?.let { prefs[MOBILE_DATA] = it }
            closedCards?.let { prefs[DISMISSED_CARDS] = it }
            for ((key, value) in support) prefs[key] = value
            supportNever?.let { prefs[SUPPORT_NEVER] = it }
            supporter?.let { prefs[SUPPORT_SUPPORTER] = it }
            starred?.let { prefs[SUPPORT_STARRED] = it }
            reminders?.let { prefs[SPONSOR_REMINDERS] = it }
            recent?.let { prefs[SUPPORT_RECENT] = it }
            supportPlaces?.let { prefs[SUPPORT_PLACES] = it }
            if (keepDownloads) {
                for ((key, value) in kept) prefs[key] = value
                migrated?.let { prefs[DOWNLOADS_MIGRATED] = it }
            }
        }
        liveResume.clearFolder(activeWriteFolder())
        DamagedCopies.forget()
        notifyLaunchFlags(updated)
    }

    /**
     * Signing out of one profile while others stay on the device (HX88): only the account's keys
     * go ([AccountKeys]), so the theme, the player, the app lock and the kids lock switch stay as
     * every profile has them. With [keepDownloads] the records of downloads in the Downloads
     * folder stay, as [clearEverything] keeps them. [clearEverything] is still the sign out of the
     * last profile.
     */
    suspend fun clearAccountData(keepDownloads: Boolean = false) {
        val updated = prefs.edit { prefs ->
            for ((key, value) in prefs.asMap().entries.toList()) {
                val name = key.name
                if (!AccountKeys.isAccount(name)) continue
                if (keepDownloads) {
                    if (name == DOWNLOADS_MIGRATED.name) continue
                    val ids = name.removePrefixOrNull("dl_")
                    if (ids != null && decodeDownload(prefs, ids, value as? String)?.localPath != null) continue
                }
                prefs.remove(key)
            }
        }
        liveResume.clearFolder(activeWriteFolder())
        DamagedCopies.forget()
        notifyLaunchFlags(updated)
    }

    /**
     * Unstars every chat at once, which is the only way back from a tab full of them. Under the
     * kids lock ([allowed] not null) only the favourites it shows go; the hidden ones stay.
     */
    suspend fun clearFavorites(allowed: Set<Long>? = null) {
        prefs.edit { prefs ->
            val before = prefs[FAVORITES].orEmpty()
            val after = if (allowed == null) emptySet() else before.filterTo(HashSet()) { it.toLongOrNull() !in allowed }
            if (allowed == null) prefs.remove(FAVORITES) else prefs[FAVORITES] = after
            val at = System.currentTimeMillis()
            for (gone in before - after) gone.toLongOrNull()?.let { SyncRemovals.favourite(prefs, it, at) }
            SyncRemovals.prune(prefs, at)
        }
    }

    // ---- what opens on launch ---------------------------------------------------------------

    /**
     * Skip the chat list and reopen whichever chat was last watched.
     *
     * Off by default: opening straight into a chat suits somebody who watches one channel every
     * evening and nobody else, since the way back to the listing has to be discovered first.
     */
    val openLastChat: Flow<Boolean> = read { it[OPEN_LAST_CHAT] ?: false }

    suspend fun setOpenLastChat(value: Boolean) {
        val updated = prefs.edit { it[OPEN_LAST_CHAT] = value }
        notifyLaunchFlags(updated)
    }

    /**
     * Whether the next episode starts on its own when one finishes.
     *
     * On by default, because it is what a series is for and what every other player does. The
     * countdown before it starts is the way out for anybody who meant to stop.
     */
    val autoplayNext: Flow<Boolean> = read { it[AUTOPLAY_NEXT] ?: true }

    suspend fun setAutoplayNext(value: Boolean) {
        prefs.edit { it[AUTOPLAY_NEXT] = value }
    }

    /** Read from disk at the end of a video, where a flow's placeholder would be a wrong answer. */
    suspend fun autoplayNextNow(): Boolean = playerLaunchPrefs().autoplayNext

    // ---- play the chat in order, repeat this video (EG-F30, EG-F52) ---------------------------

    /**
     * What follows a video that is not an episode: off stops at its end (today's way), on starts
     * the next video of the chat in the order its grid is sorted in ([ChatOrder]), through the
     * same countdown and "Still watching?" as the next episode.
     */
    val playChatOrder: Flow<Boolean> = read { it[PLAY_CHAT_ORDER] ?: false }

    suspend fun setPlayChatOrder(value: Boolean) {
        prefs.edit { it[PLAY_CHAT_ORDER] = value }
    }

    suspend fun playChatOrderNow(): Boolean = prefs.data.first()[PLAY_CHAT_ORDER] ?: false

    /**
     * Whether Play all and Shuffle go past videos already watched (WP-32): off by default, so a press plays
     * what the grid shows; on, the next video is the next one not yet watched. Only the way forward skips:
     * Previous goes back to what was just played.
     */
    val playAllSkipWatched: Flow<Boolean> = read { it[PLAY_ALL_SKIP_WATCHED] ?: false }

    suspend fun setPlayAllSkipWatched(value: Boolean) {
        prefs.edit { it[PLAY_ALL_SKIP_WATCHED] = value }
    }

    suspend fun playAllSkipWatchedNow(): Boolean = prefs.data.first()[PLAY_ALL_SKIP_WATCHED] ?: false

    /** Whether Repeat this video stays on when the next video starts; off by default (decision D9). */
    val keepRepeat: Flow<Boolean> = read { it[KEEP_REPEAT] ?: false }

    suspend fun setKeepRepeat(value: Boolean) {
        prefs.edit { it[KEEP_REPEAT] = value }
    }

    suspend fun keepRepeatNow(): Boolean = playerLaunchPrefs().keepRepeat

    /**
     * Whether a tap on a video opens its page (poster, cast, Play) before playing. On by default;
     * off plays at once, and the page is still a hold or the info key away.
     */
    val detailFirst: Flow<Boolean> = read { it[DETAIL_FIRST] ?: true }

    suspend fun setDetailFirst(value: Boolean) {
        prefs.edit { it[DETAIL_FIRST] = value }
    }

    /** The order of Recently added's See all page ([VideoSort.onRecent]). Its filters are not kept. */
    val recentSort: Flow<VideoSort> = read { VideoSort.decodeRecent(it[RECENT_SORT]) }

    suspend fun setRecentSort(sort: VideoSort) {
        prefs.edit { prefs -> if (sort == VideoSort.DEFAULT) prefs.remove(RECENT_SORT) else prefs[RECENT_SORT] = sort.name }
    }

    /**
     * How lists of videos are drawn on this device: the poster grid ([VideoLayout.Posters], the
     * default) or one row of details per video ([VideoLayout.Details]). One setting for the chat's
     * list, the search results and the other video lists, switched in their Sort and filter menu.
     */
    val videoLayout: Flow<VideoLayout> = read { VideoLayout.decode(it[VIDEO_LAYOUT]) }

    suspend fun setVideoLayout(layout: VideoLayout) {
        prefs.edit { if (layout == VideoLayout.DEFAULT) it.remove(VIDEO_LAYOUT) else it[VIDEO_LAYOUT] = layout.name }
    }

    /**
     * How large the cover art is on a television ([CoverSize]): Home's rows, a chat's grid and a
     * video's page. This device's, like the interface size; it travels in a backup and a name this
     * build does not know reads as [CoverSize.Normal].
     */
    val coverSize: Flow<CoverSize> = read { CoverSize.decode(it[TV_COVER_SIZE]) }

    suspend fun setCoverSize(size: CoverSize) {
        prefs.edit { if (size == CoverSize.DEFAULT) it.remove(TV_COVER_SIZE) else it[TV_COVER_SIZE] = size.name }
    }

    /**
     * "Only show what I have" on a show's page (T9): on lists just the seasons and episodes the
     * chats hold; off (the default) lists every one the metadata knows, the missing ones quiet.
     */
    val seriesOnlyMine: Flow<Boolean> = read { it[SERIES_ONLY_MINE] ?: false }

    suspend fun setSeriesOnlyMine(value: Boolean) {
        prefs.edit { it[SERIES_ONLY_MINE] = value }
    }

    /**
     * "Group versions of an episode" (issue #43): on (the default), the 1080p and 720p copies of one
     * episode are one row with a versions chip and a picker ([EpisodeVersions]); off, every copy is a
     * row of its own. Kept on this device.
     */
    val groupEpisodeVersions: Flow<Boolean> = read { it[GROUP_EPISODE_VERSIONS] ?: true }

    suspend fun setGroupEpisodeVersions(value: Boolean) {
        prefs.edit { it[GROUP_EPISODE_VERSIONS] = value }
    }

    /**
     * Whether the television's side bar and the desktop's floating bar show their icons alone,
     * without the names. Off by default; a phone's bar is not affected.
     */
    val compactNav: Flow<Boolean> = read { it[COMPACT_NAV] ?: false }

    suspend fun setCompactNav(value: Boolean) {
        prefs.edit { it[COMPACT_NAV] = value }
    }

    /** The chat opened most recently, or zero when there has not been one yet. */
    val lastChatId: Flow<Long> = read { it[LAST_CHAT] ?: 0L }

    suspend fun rememberChatOpened(chatId: Long) {
        prefs.edit { it[LAST_CHAT] = chatId }
    }

    /** The forum topic last picked in [chatId], or 0 for all of them. */
    suspend fun chosenTopic(chatId: Long): Int = (prefs.data.first()[topicKey(chatId)] ?: 0L).toInt()

    suspend fun rememberTopic(chatId: Long, topicId: Int) {
        prefs.edit { if (topicId == 0) it.remove(topicKey(chatId)) else it[topicKey(chatId)] = topicId.toLong() }
    }

    suspend fun forgetLastChat() {
        prefs.edit { it.remove(LAST_CHAT) }
    }

    // ---- a chat's own order, and the viewer's corrections ------------------------------------

    /** How [chatId]'s videos are ordered: [VideoSort.Newest] until the viewer picks another. */
    fun videoSort(chatId: Long): Flow<VideoSort> = read { VideoSort.decode(it[videoSortKey(chatId)]) }

    suspend fun setVideoSort(chatId: Long, sort: VideoSort) {
        prefs.edit { if (sort == VideoSort.DEFAULT) it.remove(videoSortKey(chatId)) else it[videoSortKey(chatId)] = sort.name }
    }

    /** Which of [chatId]'s videos are listed: [VideoFilter.All] until the viewer picks another. */
    fun videoFilter(chatId: Long): Flow<VideoFilter> = read { VideoFilter.decode(it[videoFilterKey(chatId)]) }

    suspend fun setVideoFilter(chatId: Long, filter: VideoFilter) {
        prefs.edit { if (filter == VideoFilter.DEFAULT) it.remove(videoFilterKey(chatId)) else it[videoFilterKey(chatId)] = filter.name }
    }

    /**
     * [chatId]'s filters by what a video is ([VideoFacets], U6): none until the viewer picks one.
     * A stored line from another version reads part by part, an unknown part as that filter off.
     */
    fun videoFacets(chatId: Long): Flow<VideoFacets> = read { VideoFacets.decode(it[videoFacetsKey(chatId)]) }

    suspend fun setVideoFacets(chatId: Long, facets: VideoFacets) {
        prefs.edit { if (facets.isDefault) it.remove(videoFacetsKey(chatId)) else it[videoFacetsKey(chatId)] = facets.encode() }
    }

    /** Show, and every filter by what a video is, back to none for [chatId]: the empty state's Clear filters. */
    suspend fun clearVideoFilters(chatId: Long) {
        prefs.edit {
            it.remove(videoFilterKey(chatId))
            it.remove(videoFacetsKey(chatId))
        }
    }

    /**
     * The hidden developer options (the name check, [NameReport]): off until the viewer turns them
     * on by the hidden gesture each platform has (searching a chat for [DEVELOPER_PHRASE] on a
     * phone or a television, seven clicks on the version on a computer). Device only: not backed up.
     */
    val developerOptions: Flow<Boolean> = read { it[DEVELOPER_OPTIONS] ?: false }

    suspend fun setDeveloperOptions(value: Boolean) {
        prefs.edit { if (value) it[DEVELOPER_OPTIONS] = true else it.remove(DEVELOPER_OPTIONS) }
    }

    /** Every [VideoCorrection], by [MediaItem.id]. See [VideoCorrections]. */
    override val corrections: Flow<Map<String, VideoCorrection>> = read { prefs ->
        prefs.asMap().mapNotNull { (key, value) ->
            val id = VideoCorrections.idOf(key.name) ?: return@mapNotNull null
            val correction = VideoCorrection.decode(value as? String)
            if (correction.isEmpty) null else id to correction
        }.toMap()
    }

    /**
     * Replaces the correction for each of [items] with what [change] makes of it; an empty one is
     * removed. Every copy of a folded tile is passed together, so a rename or a wrong match holds
     * whichever copy the tile is showing.
     */
    suspend fun correct(items: List<MediaItem>, change: (VideoCorrection) -> VideoCorrection) {
        val now = VideoCorrections.current
        val updated = items.distinctBy { it.id }.map { it to change(now[it.id] ?: VideoCorrection()) }
        val at = System.currentTimeMillis()
        prefs.edit { prefs ->
            for ((item, correction) in updated) {
                val key = stringPreferencesKey(VideoCorrections.keyName(item.chatId, item.messageId))
                val name = ProgressKeys.of(item.chatId, item.messageId)
                val stamp = longPreferencesKey(SyncDocuments.CORRECTION_AT_PREFIX + name)
                val gone = longPreferencesKey(SyncDocuments.CORRECTION_REMOVAL_PREFIX + name)
                // When it changed, and when it was cleared, so another device with sync on follows.
                if (correction.isEmpty) {
                    val existed = prefs[key] != null
                    prefs.remove(key)
                    prefs.remove(stamp)
                    if (existed) prefs[gone] = at
                } else {
                    prefs.remove(gone)
                    prefs[key] = correction.encode()
                    prefs[stamp] = at
                }
            }
        }
        updated.forEach { (item, correction) -> VideoCorrections.put(item.id, correction) }
        // A picture of the viewer's own goes with the correction that asked for it ("Remove", or a reset).
        CustomPosters.remove(updated.filter { (_, correction) -> !correction.ownPoster }.map { (item, _) -> item.id })
    }

    /**
     * Corrections made on another device ([ResumeSync]), in one edit, each checked again against
     * what is here now: a correction changed here after it was made there stays, and a clear
     * only clears a correction that was not changed here since. Returns how many changed.
     */
    suspend fun applySyncedCorrections(add: List<SyncCorrection>, remove: Map<String, Long>): Int {
        if (add.isEmpty() && remove.isEmpty()) return 0
        var changed = 0
        // The videos whose "own picture" another device took away: this device's file goes too.
        val withoutPicture = mutableListOf<String>()
        prefs.edit { prefs ->
            for (incoming in add) {
                val name = incoming.key
                val key = stringPreferencesKey(VideoCorrections.PREFIX + name)
                val stamp = longPreferencesKey(SyncDocuments.CORRECTION_AT_PREFIX + name)
                val gone = longPreferencesKey(SyncDocuments.CORRECTION_REMOVAL_PREFIX + name)
                val mineAt = if (prefs[key] != null) (prefs[stamp] ?: 1L) else 0L
                if ((prefs[gone] ?: 0L) > incoming.at || mineAt >= incoming.at) continue
                prefs[key] = incoming.text
                prefs[stamp] = incoming.at
                prefs.remove(gone)
                changed++
                // The flag travels, the picture does not: no file here reads as no picture.
                if (!VideoCorrection.decode(incoming.text).ownPoster) {
                    VideoCorrections.idOf(VideoCorrections.PREFIX + name)?.let { withoutPicture.add(it) }
                }
            }
            for ((name, at) in remove) {
                val key = stringPreferencesKey(VideoCorrections.PREFIX + name)
                val stamp = longPreferencesKey(SyncDocuments.CORRECTION_AT_PREFIX + name)
                val gone = longPreferencesKey(SyncDocuments.CORRECTION_REMOVAL_PREFIX + name)
                if (prefs[key] == null || (prefs[stamp] ?: 1L) >= at) continue
                prefs.remove(key)
                prefs.remove(stamp)
                prefs[gone] = at
                changed++
                VideoCorrections.idOf(VideoCorrections.PREFIX + name)?.let { withoutPicture.add(it) }
            }
        }
        CustomPosters.remove(withoutPicture)
        return changed
    }

    /**
     * The chat to open immediately, or null to show the chat list.
     *
     * Read straight from disk rather than from a collected flow: this runs once, the moment the
     * chats arrive, and a flow that has not emitted yet would still be reporting its placeholder.
     */
    suspend fun autoOpenTarget(): Long? {
        val prefs = prefs.data.first()
        // Must stay the same default as [openLastChat], which is the switch the viewer reads.
        return autoOpenChatId(prefs[LAST_CHAT] ?: 0L, prefs[OPEN_LAST_CHAT] ?: false)
    }

    // ---- playback ---------------------------------------------------------------------------

    /**
     * Wait for the whole video to arrive before starting it.
     *
     * Off by default, because streaming while it downloads is the point of the app. It is here for
     * a connection too slow or too unsteady to keep up with playback, where waiting once beats
     * being stopped every few minutes.
     */
    val downloadBeforePlaying: Flow<Boolean> = read { it[DOWNLOAD_FIRST] ?: false }

    suspend fun setDownloadBeforePlaying(value: Boolean) {
        prefs.edit { it[DOWNLOAD_FIRST] = value }
    }

    /** Read once at the start of playback, where a flow that has not emitted yet would lie. */
    suspend fun downloadBeforePlayingNow(): Boolean =
        playerLaunchPrefs().downloadBeforePlaying

    /**
     * "Low storage mode": a streamed video keeps only a rolling window of itself on the disk, so a
     * film larger than the free space can still be watched. Off by default, because seeking back
     * past the window fetches those bytes again. Never applies to a video the viewer downloaded.
     * Off until chosen, except that a fresh install's first sign in screen turns it on ([armSetup]):
     * an install updated from before keeps off, so an update changes nothing for it.
     */
    val lowStorageMode: Flow<Boolean> = read { it[LOW_STORAGE_MODE] ?: false }

    suspend fun setLowStorageMode(value: Boolean) {
        prefs.edit { it[LOW_STORAGE_MODE] = value }
    }

    /** Read once at the start of playback, where a flow that has not emitted yet would lie. */
    suspend fun lowStorageModeNow(): Boolean = playerLaunchPrefs().lowStorageMode

    /**
     * Whether [lowStorageMode] has never been written: an install updated from before Stream was
     * the default, whose Download while playing is only the missing value. Unlike the flow above this tells
     * unset from an explicit Download while playing, which the migration popup must not ask about ([StorageNudge]).
     */
    suspend fun lowStorageModeUnset(): Boolean = prefs.data.first()[LOW_STORAGE_MODE] == null

    /** What the two storage popups remember. */
    val storageNudge: Flow<StorageNudge.State> = read { StorageNudge.decode(it[STORAGE_NUDGE]) }

    suspend fun storageNudgeNow(): StorageNudge.State = StorageNudge.decode(prefs.data.first()[STORAGE_NUDGE])

    /** Reads the stored state, lets [change] move it and writes the result, in one edit. */
    suspend fun updateStorageNudge(change: (StorageNudge.State) -> StorageNudge.State) {
        prefs.edit {
            val next = change(StorageNudge.decode(it[STORAGE_NUDGE]))
            val text = StorageNudge.encode(next)
            if (text == null) it.remove(STORAGE_NUDGE) else it[STORAGE_NUDGE] = text
        }
    }

    /**
     * Where Android moves a finished download to, blank for the default (the app's own internal
     * storage, as it always was). An SD card or USB drive chosen in Storage settings (HX26,
     * [com.tmplayer.data.AndroidStorage]); the watch cache and TDLib's database are never here,
     * and never move with it.
     */
    val downloadRoot: Flow<String> = read { it[DOWNLOAD_ROOT] ?: "" }

    suspend fun setDownloadRoot(path: String) {
        prefs.edit { it[DOWNLOAD_ROOT] = path }
    }

    /** Read once where a flow that has not emitted yet would answer the wrong folder. */
    suspend fun downloadRootNow(): String = prefs.data.first()[DOWNLOAD_ROOT] ?: ""

    /**
     * A move of the downloads folder begun and not finished, written before the first file goes
     * so a kill or a crash can pick up where it left off on the next launch (decoded with
     * [StorageRelocationPlan.Pending]; Android leaves `oldCache` blank, since its cache never
     * moves). Blank when nothing is pending.
     */
    val downloadRootPending: Flow<String> = read { it[DOWNLOAD_ROOT_PENDING] ?: "" }

    suspend fun setDownloadRootPending(value: String) {
        prefs.edit { it[DOWNLOAD_ROOT_PENDING] = value }
    }

    suspend fun downloadRootPendingNow(): String = prefs.data.first()[DOWNLOAD_ROOT_PENDING] ?: ""

    // ---- low-end devices (CP68) -------------------------------------------------------------

    /**
     * "Animations and effects" ([Effects]). A profile of an older version has no key of its own and
     * is read from its "Reduce motion" ([Effects.resolve]); garbage reads as [Effects.Full].
     */
    val effects: Flow<Effects> = read { Effects.resolve(it[EFFECTS], it[REDUCE_MOTION], it[LIGHTER_PICTURES]) }

    /** What the viewer picked; null while the setting was never pressed. */
    val effectsChoice: Flow<Effects?> = read { p -> p[EFFECTS]?.let(Effects::of) }

    /**
     * Writes the choice, and the old keys beside it, so 1.29.11 reading the same file (or a backup
     * of it) does the nearest thing. A picture size picked by hand is given up: it is automatic again.
     */
    suspend fun setEffects(value: Effects) {
        prefs.edit {
            it[EFFECTS] = value.stored
            it.remove(CARRIED_KEY)
            it[REDUCE_MOTION] = value == Effects.Off
            if (value == Effects.Full) {
                it.remove(HEAVY_EFFECTS)
                it.remove(BLUR)
            } else {
                it[HEAVY_EFFECTS] = false
                it[BLUR] = false
            }
            it.remove(LIGHTER_PICTURES)
        }
    }

    /**
     * Whether posters, stills and thumbnails are decoded smaller and art is not blurred behind itself,
     * apart from Fast mode, which asks for the same. Automatic: on a device short of memory
     * ([DeviceMemory], or the older setup's verdict), unless Full was chosen by hand or Fast mode is
     * Off. A choice an older version stored by hand stays until [setEffects].
     */
    val lighterPictures: Flow<Boolean> = read { lighter(it) }

    /**
     * [lighterPictures] from what is stored alone, for a platform that sets [DeviceMemory.short] from
     * it (the desktop, which measures no memory of its own).
     */
    val storedShortOfMemory: Flow<Boolean> = read { lighter(it, short = false) }

    /** The stored word of "Animations and effects" if it was pressed on this device. */
    private fun effectsByHand(prefs: Preferences): String? = prefs[EFFECTS]?.takeUnless { prefs[CARRIED_KEY] == true && it == Effects.Full.stored }

    private fun lighter(prefs: Preferences, short: Boolean = DeviceMemory.short): Boolean {
        val setup = prefs[EFFECTS] == null && Effects.bySetup(prefs[REDUCE_MOTION], prefs[LIGHTER_PICTURES])
        return prefs[LIGHTER_PICTURES]?.takeUnless { setup }
            ?: (prefs[FAST_MODE] != FastChoice.Off.stored && effectsByHand(prefs) != Effects.Full.stored &&
                (short || prefs[DEVICE_LIGHT] == true))
    }

    /** "Reduce blur": this device's own, like Fast mode. */
    val blurChoice: Flow<BlurChoice> = read { BlurChoice.of(it[REDUCE_BLUR]) }

    suspend fun setBlurChoice(value: BlurChoice) {
        prefs.edit { it[REDUCE_BLUR] = value.stored }
    }

    /** Fast mode as the viewer chose it: the device's own, never synced or backed up. */
    val fastChoice: Flow<FastChoice> = read { FastChoice.of(it[FAST_MODE]) }

    /** Whether Fast mode is in force on a device with these [facts], and why ([FastMode.resolve]). */
    fun fastMode(facts: FastFacts): Flow<FastVerdict> = read {
        FastMode.resolve(FastChoice.of(it[FAST_MODE]), facts, it[FAST_SLOW] == true, effectsByHand(it))
    }

    /** [FastMode.still] from what is stored. */
    fun still(facts: FastFacts): Flow<Boolean> = read {
        val setup = it[EFFECTS] == null && DeviceMemory.short && Effects.bySetup(it[REDUCE_MOTION], it[LIGHTER_PICTURES])
        FastMode.still(FastChoice.of(it[FAST_MODE]), facts, it[FAST_SLOW] == true, effectsByHand(it), setup)
    }

    /** Picking Automatic again forgets that the device was measured slow, so it is measured anew. */
    suspend fun setFastChoice(value: FastChoice) {
        prefs.edit {
            it[FAST_MODE] = value.stored
            if (value == FastChoice.Automatic) {
                it.remove(FAST_SLOW)
                it.remove(FAST_FRAMES)
            }
        }
    }

    /** The measured verdict: slow. Kept until [setFastChoice] picks Automatic again. */
    suspend fun setFastSlow() {
        prefs.edit { it[FAST_SLOW] = true }
    }

    val frameFigures: Flow<String?> = read { it[FAST_FRAMES] }

    suspend fun setFrameFigures(value: String) {
        prefs.edit { it[FAST_FRAMES] = value }
    }

    /**
     * For the app's start, before the mode is read: a slow verdict the frame watch reached takes
     * effect here, never under the viewer.
     */
    suspend fun applyFrameVerdict() {
        if (FrameVerdict.decode(frameFigures.first()).verdict == FrameVerdict.Verdict.Slow) setFastSlow()
    }

    /**
     * "Show sensitive media without blur": off by default on every build and for a profile that never
     * set it (a settings file without the key reads off). This profile's own: see [AccountKeys.ACCOUNT].
     */
    val showSensitive: Flow<Boolean> = read { it[SHOW_SENSITIVE] ?: false }

    suspend fun setShowSensitive(value: Boolean) {
        prefs.edit { it[SHOW_SENSITIVE] = value }
    }

    /**
     * "High contrast focus" (T8, television only): the focus ring thicker still, with a white (dark
     * themes) or black (light theme) line round it, so it shows on pale artwork. Off by default.
     */
    val highContrastFocus: Flow<Boolean> = read { it[HIGH_CONTRAST_FOCUS] ?: false }

    suspend fun setHighContrastFocus(value: Boolean) {
        prefs.edit { it[HIGH_CONTRAST_FOCUS] = value }
    }

    /** The settings a [Recommendation] is about, as they are now. */
    val lightSettings: Flow<LightSettings> = read {
        LightSettings(
            lowStorageMode = it[LOW_STORAGE_MODE] ?: false,
            seekThumbnails = it[TRICKPLAY] ?: true,
        )
    }

    /** Applies [recommendations] in one write; each stays its own setting, undone in its own row. */
    suspend fun applyRecommendations(recommendations: Collection<Recommendation>) {
        if (recommendations.isEmpty()) return
        prefs.edit {
            for (recommendation in recommendations) {
                when (recommendation) {
                    Recommendation.LowStorageMode -> it[LOW_STORAGE_MODE] = true
                    Recommendation.NoSeekThumbnails -> it[TRICKPLAY] = false
                }
            }
        }
    }

    /** Settings' "Recommended for this device" card, closed by the viewer: it does not come back. */
    val deviceCardDismissed: Flow<Boolean> = read { it[DEVICE_CARD_DISMISSED] ?: false }

    suspend fun dismissDeviceCard() {
        prefs.edit { it[DEVICE_CARD_DISMISSED] = true }
    }

    /**
     * Whether the informational card [id] (one of [CardIds]) was closed with its close button. A card
     * whose cause can come back ([reviveCard]) is brought back by the host when the cause changes. A
     * fact about this device, kept through a sign out and out of backups.
     */
    fun cardDismissed(id: String): Flow<Boolean> = read { id in (it[DISMISSED_CARDS] ?: emptySet()) }

    /** Every closed card and note id at once, for a host that reads them once for all its notes. */
    val closedCards: Flow<Set<String>> = read { it[DISMISSED_CARDS] ?: emptySet() }

    suspend fun dismissCard(id: String) {
        prefs.edit { it[DISMISSED_CARDS] = (it[DISMISSED_CARDS] ?: emptySet()) + id }
    }

    /** Lets the card [id] show again, for a card whose condition went away and may return. */
    suspend fun reviveCard(id: String) {
        prefs.edit { p -> p[DISMISSED_CARDS]?.takeIf { id in it }?.let { p[DISMISSED_CARDS] = it - id } }
    }

    /** The shows whose up next card was removed from Continue watching, by [HomeRows.seriesKeyOf], with when ([UpNext.cards]). */
    val upNextDismissed: Flow<Map<String, Long>> = read { UpNextDismissals.decode(it[UP_NEXT_DISMISSED]) }

    /** Undo for [dismissUpNext]: each show back to when it was removed before, or to never. */
    suspend fun restoreUpNextDismissals(earlier: Map<String, Long?>) {
        if (earlier.isEmpty()) return
        prefs.edit { prefs ->
            val then = earlier.mapNotNull { (key, at) -> at?.let { key to it } }
            prefs[UP_NEXT_DISMISSED] = UpNextDismissals.encode(UpNextDismissals.decode(prefs[UP_NEXT_DISMISSED]) - earlier.keys + then)
        }
    }

    suspend fun finishedPlacesTidied(): Boolean = read { it[FINISHED_PLACES_TIDIED] == true }.first()

    suspend fun setFinishedPlacesTidied() {
        prefs.edit { it[FINISHED_PLACES_TIDIED] = true }
    }

    /** Removes the up next cards of the shows [keys] ([HomeRows.seriesKeyOf]): they return once the show is watched again. */
    suspend fun dismissUpNext(keys: Collection<String>, nowMs: Long = System.currentTimeMillis()) {
        if (keys.isEmpty()) return
        prefs.edit { it[UP_NEXT_DISMISSED] = UpNextDismissals.encode(UpNextDismissals.decode(it[UP_NEXT_DISMISSED]) + keys.associateWith { nowMs }) }
    }

    /** The one-time hint after a stutter or a memory warning: once per install, sign outs included. */
    val deviceHintShown: Flow<Boolean> = read { it[DEVICE_HINT_SHOWN] ?: false }

    suspend fun markDeviceHintShown() {
        prefs.edit { it[DEVICE_HINT_SHOWN] = true }
    }

    /**
     * Whether the soundtrack is folded down to stereo, as the viewer set it, or null while they
     * have not said. Null is an answer of its own: the default differs by device, on for a phone
     * and off for a television, and [com.tmplayer.player.AudioDownmix.wanted] settles it.
     */
    val downmixChoice: Flow<Boolean?> = read { it[DOWNMIX_STEREO] }

    suspend fun setDownmix(value: Boolean) {
        prefs.edit { it[DOWNMIX_STEREO] = value }
    }

    /** Read before the player is built, because the fold is fixed into its audio sink. */
    suspend fun downmixChoiceNow(): Boolean? = playerLaunchPrefs().downmixChoice

    /**
     * Volume boost, the player menu's night mode: quiet dialogue lifted and loud scenes held back.
     * Off until the viewer turns it on, and then kept for every video until they turn it off.
     */
    val volumeBoost: Flow<Boolean> = read { it[VOLUME_BOOST] ?: false }

    suspend fun setVolumeBoost(value: Boolean) {
        prefs.edit { it[VOLUME_BOOST] = value }
    }

    /** Read before the player is built, so the first second of sound is already at its level. */
    suspend fun volumeBoostNow(): Boolean = playerLaunchPrefs().volumeBoost

    /**
     * Night mode for sound: the loud and the quiet brought close together, so dialogue is heard at
     * a low volume and an explosion does not wake the house. Unlike [volumeBoost] it makes the
     * loudest moments quieter rather than everything louder. Off until turned on, then kept.
     */
    val nightMode: Flow<Boolean> = read { it[NIGHT_MODE] ?: false }

    suspend fun setNightMode(value: Boolean) {
        prefs.edit { it[NIGHT_MODE] = value }
    }

    /** Read before the player is built, like [volumeBoostNow]. */
    suspend fun nightModeNow(): Boolean = playerLaunchPrefs().nightMode

    /**
     * Even out volume: a track mastered quietly (a film made for a cinema, most surround tracks)
     * lifted towards the level of everything else, never past a cap and never clipped. On until
     * turned off, because a film 10 dB quieter than the video before it is the common case.
     */
    val evenVolume: Flow<Boolean> = read { it[EVEN_VOLUME] ?: SettingsDefaults.evenVolume }

    suspend fun setEvenVolume(value: Boolean) {
        prefs.edit { it[EVEN_VOLUME] = value }
    }

    /**
     * "Warn when volume goes above 100%": the short line (and, on a phone, the haptic tick) when the
     * level first passes 100 per cent ([com.tmplayer.player.VolumeWarning]). On until turned off, per
     * device. Off keeps the yellow colour: it only drops the line and the tick.
     */
    val volumeWarning: Flow<Boolean> = read { it[VOLUME_WARNING] ?: true }

    suspend fun setVolumeWarning(value: Boolean) {
        prefs.edit { it[VOLUME_WARNING] = value }
    }

    /** Read before the player is built, like [volumeBoostNow]. */
    suspend fun volumeWarningNow(): Boolean = playerLaunchPrefs().volumeWarning

    /** Read before the player is built, like [volumeBoostNow]. */
    suspend fun evenVolumeNow(): Boolean = playerLaunchPrefs().evenVolume

    /**
     * Player volume ([com.tmplayer.player.PlayerVolume]), 0 to 100 per cent of the file's own
     * level, under the device's volume. Full until turned down, then kept for every video. A
     * stored value out of range reads as full, never as silence.
     */
    val playerVolume: Flow<Int> = read { com.tmplayer.player.PlayerVolume.sanitise(it[PLAYER_VOLUME]) }

    suspend fun playerVolumeNow(): Int = playerLaunchPrefs().playerVolume

    /**
     * The brightness the player was left at, in per cent, or [TouchPrefs.BRIGHTNESS_SYSTEM] to follow the system's.
     * Only read when "Remember brightness" is on, and only stored while it is (WP-27).
     */
    suspend fun playerBrightnessNow(): Int = TouchPrefs.sanitiseBrightness(prefs.data.first()[PLAYER_BRIGHTNESS])

    suspend fun setPlayerBrightness(percent: Int) {
        prefs.edit { p ->
            if (p[REMEMBER_BRIGHTNESS] != true || percent < TouchPrefs.BRIGHTNESS_MIN) {
                p.remove(PLAYER_BRIGHTNESS)
            } else {
                p[PLAYER_BRIGHTNESS] = percent.coerceIn(TouchPrefs.BRIGHTNESS_MIN, 100).toLong()
            }
        }
    }

    suspend fun setPlayerVolume(percent: Int) {
        val value = percent.coerceIn(com.tmplayer.player.PlayerVolume.MIN, com.tmplayer.player.PlayerVolume.FULL)
        prefs.edit { it[PLAYER_VOLUME] = value.toLong() }
    }

    /**
     * Resume across devices ([ResumeSync]): Continue watching kept in a message in the viewer's
     * own Saved Messages, edited in place, so another device signed in to the same account picks
     * up where this one stopped. Off until turned on in Settings.
     */
    val resumeSync: Flow<Boolean> = read { it[RESUME_SYNC] ?: false }

    suspend fun setResumeSync(value: Boolean) {
        prefs.edit {
            it[RESUME_SYNC] = value
            // Off forgets which message it was and what it last said, so turning it on again
            // starts by reading the message afresh.
            if (!value) {
                it.remove(RESUME_SYNC_MESSAGE)
                it.remove(RESUME_SYNC_KEYS)
                it.remove(RESUME_SYNC_FILE)
                it.remove(RESUME_SYNC_FAVOURITES)
                it.remove(RESUME_SYNC_AT)
                it.remove(RESUME_SYNC_ACCOUNT)
                it.remove(RESUME_SYNC_STATUS)
                it.remove(RESUME_SYNC_CONFLICT)
                it.remove(SYNC_CONFLICT_ANSWER)
                it.remove(KEEP_PLACE_WROTE_AT)
                it.remove(SYNC_CHANNEL_BLOCK)
                it.remove(SYNC_FILE_CHAT)
                it.remove(SYNC_SENT_CHAT)
            }
        }
    }

    suspend fun resumeSyncNow(): Boolean = prefs.data.first()[RESUME_SYNC] ?: false

    /**
     * Whether the one question about keeping the viewer's place on all their devices still waits
     * to be asked on Home: not once it was answered, seen on [KEEP_PLACE_MAX_VISITS] visits or sync
     * was turned on in Settings.
     */
    val keepPlaceCardPending: Flow<Boolean> = read {
        !(it[KEEP_PLACE_CARD_SEEN] ?: false) && !(it[RESUME_SYNC] ?: false) && (it[KEEP_PLACE_VISITS] ?: 0) < KEEP_PLACE_MAX_VISITS
    }

    /** One more visit to Home on which the question was on screen. */
    suspend fun countKeepPlaceVisit() {
        prefs.edit { it[KEEP_PLACE_VISITS] = (it[KEEP_PLACE_VISITS] ?: 0) + 1 }
    }

    suspend fun kidsLockedNow(): Boolean = prefs.data.first().let { KidsLock.inForce(it[KIDS_LOCK] == true, it[APP_PIN] != null) }

    /** Whether this device has already looked for the account's sync file. */
    suspend fun keepPlaceLookedNow(): Boolean = prefs.data.first()[KEEP_PLACE_LOOKED] ?: false

    /** What that one look found ([ResumeSync.SyncPeek.encoded]); null while it found no file. */
    val keepPlaceFound: Flow<String?> = read { it[KEEP_PLACE_OFFER] }

    suspend fun setKeepPlaceLooked(found: String?) {
        prefs.edit {
            it[KEEP_PLACE_LOOKED] = true
            if (found != null) it[KEEP_PLACE_OFFER] = found
        }
    }

    /** The card was answered: it is not shown again, whatever came of it. */
    suspend fun setKeepPlaceCardSeen() {
        prefs.edit { it[KEEP_PLACE_CARD_SEEN] = true }
    }

    /** When this device last wrote the sync file; 0 before. */
    suspend fun resumeSyncWroteAtNow(): Long = prefs.data.first()[KEEP_PLACE_WROTE_AT] ?: 0L

    suspend fun setResumeSyncWroteAt(at: Long) {
        prefs.edit { it[KEEP_PLACE_WROTE_AT] = at }
    }

    /** The Saved Messages message the places are kept in, once found or sent; 0 before. */
    suspend fun resumeSyncMessageNow(): Long = prefs.data.first()[RESUME_SYNC_MESSAGE] ?: 0L

    suspend fun setResumeSyncMessage(id: Long) {
        prefs.edit { it[RESUME_SYNC_MESSAGE] = id }
    }

    /** The videos ("chat_message") this device last wrote to the message, for telling what it removed since. */
    suspend fun resumeSyncKeysNow(): Set<String> =
        prefs.data.first()[RESUME_SYNC_KEYS].orEmpty().split(',').filter { it.isNotBlank() }.toSet()

    suspend fun setResumeSyncKeys(keys: Set<String>) {
        prefs.edit { it[RESUME_SYNC_KEYS] = keys.joinToString(",") }
    }

    /** The sync file's message in Saved Messages, once found or confirmed sent; 0 before. */
    suspend fun resumeSyncFileNow(): Long = prefs.data.first()[RESUME_SYNC_FILE] ?: 0L

    suspend fun setResumeSyncFile(id: Long) {
        prefs.edit { it[RESUME_SYNC_FILE] = id }
    }

    /** What this device held after its last sync ([SyncBase]), for telling what it removed since. */
    suspend fun resumeSyncBaseNow(): SyncBase {
        val p = prefs.data.first()
        return SyncBase(
            resumeKeys = p[RESUME_SYNC_KEYS].orEmpty().split(',').filter { it.isNotBlank() }.toSet(),
            favourites = p[RESUME_SYNC_FAVOURITES].orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet(),
            at = p[RESUME_SYNC_AT] ?: 0L,
        )
    }

    suspend fun setResumeSyncBase(base: SyncBase) {
        prefs.edit {
            it[RESUME_SYNC_KEYS] = base.resumeKeys.joinToString(",")
            it[RESUME_SYNC_FAVOURITES] = base.favourites.joinToString(",")
            it[RESUME_SYNC_AT] = base.at
        }
    }

    /** The account the last sync was for; 0 before the first. Another account stops the sync. */
    suspend fun resumeSyncAccountNow(): Long = prefs.data.first()[RESUME_SYNC_ACCOUNT] ?: 0L

    suspend fun setResumeSyncAccount(id: Long) {
        prefs.edit { it[RESUME_SYNC_ACCOUNT] = id }
    }

    /**
     * When this device last sent a new sync file. Kept across restarts, so a file Telegram has not
     * confirmed yet is never sent a second time by the next start.
     */
    suspend fun resumeSyncSentAtNow(): Long = prefs.data.first()[RESUME_SYNC_SENT_AT] ?: 0L

    suspend fun setResumeSyncSentAt(at: Long) {
        prefs.edit { it[RESUME_SYNC_SENT_AT] = at }
    }

    /** The private channel chosen for the sync file and backups (HX87); null is Saved Messages. */
    val syncChannel: Flow<SyncChannelChoice?> = read { decodeSyncChannel(it) }

    suspend fun syncChannelNow(): SyncChannelChoice? = decodeSyncChannel(prefs.data.first())

    private fun decodeSyncChannel(p: Preferences): SyncChannelChoice? {
        val chat = p[SYNC_CHANNEL] ?: return null
        if (chat == 0L) return null
        return SyncChannelChoice(chat, p[SYNC_CHANNEL_TITLE].orEmpty(), p[SYNC_CHANNEL_ACCOUNT] ?: 0L)
    }

    /**
     * Chooses the channel, or Saved Messages for null, in one edit. The block that was shown for
     * the old choice goes with it.
     */
    suspend fun setSyncChannel(choice: SyncChannelChoice?) {
        prefs.edit {
            if (choice == null) {
                it.remove(SYNC_CHANNEL)
                it.remove(SYNC_CHANNEL_TITLE)
                it.remove(SYNC_CHANNEL_ACCOUNT)
            } else {
                it[SYNC_CHANNEL] = choice.chatId
                it[SYNC_CHANNEL_TITLE] = choice.title.take(SYNC_TITLE_MAX)
                it[SYNC_CHANNEL_ACCOUNT] = choice.account
            }
            it.remove(SYNC_CHANNEL_BLOCK)
        }
    }

    /** Why the chosen channel is not used now; null when it is, or none is chosen. */
    val syncChannelBlock: Flow<SyncChannelBlock?> = read { SyncChannelBlock.decode(it[SYNC_CHANNEL_BLOCK]) }

    suspend fun setSyncChannelBlock(block: SyncChannelBlock?) {
        prefs.edit { if (block == null) it.remove(SYNC_CHANNEL_BLOCK) else it[SYNC_CHANNEL_BLOCK] = block.encode() }
    }

    /** The chat the remembered sync file message is in; 0 before it is known (Saved Messages, as before HX87). */
    suspend fun syncFileChatNow(): Long = prefs.data.first()[SYNC_FILE_CHAT] ?: 0L

    suspend fun setSyncFileChat(chatId: Long) {
        prefs.edit { it[SYNC_FILE_CHAT] = chatId }
    }

    /** The chat the last new sync file was sent to, so the pause after sending holds for that chat only. */
    suspend fun syncSentChatNow(): Long = prefs.data.first()[SYNC_SENT_CHAT] ?: 0L

    suspend fun setSyncSentChat(chatId: Long) {
        prefs.edit { it[SYNC_SENT_CHAT] = chatId }
    }

    /** Where an older copy of the sync file was left after the viewer moved it ("" for none). */
    val syncOldCopy: Flow<String> = read { it[SYNC_OLD_COPY].orEmpty() }

    suspend fun setSyncOldCopy(place: String) {
        prefs.edit { if (place.isBlank()) it.remove(SYNC_OLD_COPY) else it[SYNC_OLD_COPY] = place.take(SYNC_TITLE_MAX) }
    }

    /** What the last sync came to, for the Settings row; null before the first or on a line it cannot read. */
    val resumeSyncStatus: Flow<SyncStatus?> = read { SyncStatus.decode(it[RESUME_SYNC_STATUS]) }

    /** When the last sync that went through was; 0 before the first. */
    val resumeSyncAt: Flow<Long> = read { it[RESUME_SYNC_AT] ?: 0L }

    suspend fun setResumeSyncStatus(status: SyncStatus) {
        prefs.edit { it[RESUME_SYNC_STATUS] = status.encode() }
    }

    /**
     * The status of a run, written only while sync is still on (HX96): a run that ends after the
     * viewer turned it off must not bring back a line about a sync that is off. [always] is the run
     * that turned it off itself (another account signed in), which has to say so.
     */
    suspend fun setResumeSyncStatusIfOn(status: SyncStatus, always: Boolean = false) {
        prefs.edit { if (always || it[RESUME_SYNC] == true) it[RESUME_SYNC_STATUS] = status.encode() }
    }

    /** The question waiting for the viewer when this device and the sync file disagree (HX96); null for none. */
    val syncConflict: Flow<SyncConflict?> = read { p -> if (p[RESUME_SYNC] == true) SyncConflict.decode(p[RESUME_SYNC_CONFLICT]) else null }

    suspend fun syncConflictNow(): SyncConflict? = SyncConflict.decode(prefs.data.first()[RESUME_SYNC_CONFLICT])

    suspend fun setSyncConflict(conflict: SyncConflict?) {
        prefs.edit { if (conflict == null) it.remove(RESUME_SYNC_CONFLICT) else it[RESUME_SYNC_CONFLICT] = conflict.encode() }
    }

    /**
     * Stores the question only while the sync is on, in the same edit that reads the switch (HX96
     * review): a run that ends after the viewer turned it off leaves no question behind to come up
     * when it is turned on again.
     */
    suspend fun setSyncConflictIfOn(conflict: SyncConflict) {
        prefs.edit { if (it[RESUME_SYNC] == true) it[RESUME_SYNC_CONFLICT] = conflict.encode() }
    }

    /** The viewer's answer not applied yet ([ResumeSync.answerConflict]), or null. */
    suspend fun syncConflictAnswerNow(): SyncAnswer? = SyncAnswer.decode(prefs.data.first()[SYNC_CONFLICT_ANSWER])

    /** Keeps the answer and takes the question away, in one edit, while the sync is on; null forgets the answer. */
    suspend fun setSyncConflictAnswer(answer: SyncAnswer?) {
        prefs.edit {
            if (answer == null) {
                it.remove(SYNC_CONFLICT_ANSWER)
            } else if (it[RESUME_SYNC] == true) {
                it[SYNC_CONFLICT_ANSWER] = answer.encode()
                it.remove(RESUME_SYNC_CONFLICT)
            }
        }
    }

    /**
     * A place another device saved, from the sync file ([ResumeSync]), written as this device's own
     * would be when it is newer than whatever is here. [fileId] and [title] are read from the
     * message on this device: TDLib's file ids differ from one device to the next.
     */
    suspend fun importSyncedResume(
        record: ResumeRecord,
        fileId: Int,
        title: String,
        chatTitle: String,
        fileName: String = "",
        caption: String = "",
    ): Boolean {
        if (fileId <= 0) return false
        var wrote = false
        prefs.edit { prefs ->
            val local = ResumeRecord.updatedAtOf(prefs[metaKey(record.chatId, record.messageId)]) ?: Long.MIN_VALUE
            if (local >= record.updatedAt && prefs[resumeKey(record.chatId, record.messageId)] != null) return@edit
            // Removed here after the other device saved it, perhaps while this sync ran: it stays removed.
            val removed = prefs[longPreferencesKey(SyncDocuments.RESUME_REMOVAL_PREFIX + progressKey(record.chatId, record.messageId))]
            if (removed != null && record.updatedAt <= removed) {
                logContinue("place dropped: removed")
                return@edit
            }
            prefs[resumeKey(record.chatId, record.messageId)] = record.positionMs
            if (record.durationMs > 0) prefs[durationKey(record.chatId, record.messageId)] = record.durationMs
            prefs[metaKey(record.chatId, record.messageId)] = ResumeRecord.encode(
                fileId = fileId,
                title = title.ifBlank { record.title },
                chatTitle = chatTitle,
                sizeBytes = record.sizeBytes,
                durationSec = record.durationSec,
                updatedAt = record.updatedAt,
                state = record.state,
                // So the card folds with its show and its copies.
                fileName = fileName.ifBlank { record.fileName },
                caption = caption.ifBlank { record.caption },
            )
            removedHere.remove(progressKey(record.chatId, record.messageId))
            prefs.remove(longPreferencesKey(SyncDocuments.RESUME_REMOVAL_PREFIX + SettingsStore.progressKey(record.chatId, record.messageId)))
            evictOldestHistory(prefs)
            wrote = true
        }
        return wrote
    }

    /** A place another device removed at [at], after this one last saved it: gone here too. */
    suspend fun dropSyncedResume(key: String, at: Long, now: Long = System.currentTimeMillis()) {
        val ids = key.split('_')
        val chatId = ids.getOrNull(0)?.toLongOrNull() ?: return
        val messageId = ids.getOrNull(1)?.toLongOrNull() ?: return
        prefs.edit { prefs ->
            val local = ResumeRecord.updatedAtOf(prefs[metaKey(chatId, messageId)]) ?: return@edit
            // A time far ahead is a wrong clock, read as now, as the merge reads it.
            if ((if (local >= now + SyncDocuments.MAX_SKEW_MS) now else local) > at) return@edit
            noteRemovedElsewhere(prefs, progressKey(chatId, messageId), at, now)
            prefs.remove(resumeKey(chatId, messageId))
            prefs.remove(durationKey(chatId, messageId))
            prefs.remove(metaKey(chatId, messageId))
        }
    }

    /** Favourite chats starred or unstarred on another device, in one edit. */
    suspend fun applySyncedFavourites(add: Set<Long>, remove: Set<Long>) {
        if (add.isEmpty() && remove.isEmpty()) return
        prefs.edit { prefs ->
            val current = prefs[FAVORITES].orEmpty().toMutableSet()
            current.removeAll(remove.map(Long::toString).toSet())
            current.addAll(add.map(Long::toString))
            prefs[FAVORITES] = current
            for (id in add) prefs.remove(longPreferencesKey(SyncDocuments.FAVOURITE_REMOVAL_PREFIX + id))
        }
    }

    /**
     * A place another device saved ([ResumeSync]), written as this device's own would be, when it
     * is newer than whatever this device has for the same video. [fileId] is this device's id for
     * the file, read from the message here: TDLib's file ids differ from one device to the next.
     */
    suspend fun importResume(entry: ResumeSyncDoc.Entry, fileId: Int): Boolean {
        var wrote = false
        prefs.edit { prefs ->
            val local = ResumeRecord.updatedAtOf(prefs[metaKey(entry.chatId, entry.messageId)]) ?: Long.MIN_VALUE
            if (local >= entry.updatedAt && prefs[resumeKey(entry.chatId, entry.messageId)] != null) return@edit
            // Removed here after the other device saved it: it stays removed, as in [importSyncedResume].
            val line = longPreferencesKey(SyncDocuments.RESUME_REMOVAL_PREFIX + progressKey(entry.chatId, entry.messageId))
            prefs[line]?.let { removed ->
                if (entry.updatedAt <= removed) {
                    logContinue("place dropped: removed")
                    return@edit
                }
            }
            prefs[resumeKey(entry.chatId, entry.messageId)] = entry.positionMs
            if (entry.durationMs > 0) prefs[durationKey(entry.chatId, entry.messageId)] = entry.durationMs
            prefs[metaKey(entry.chatId, entry.messageId)] = ResumeRecord.encode(
                fileId = fileId,
                title = entry.title,
                chatTitle = entry.chatTitle,
                sizeBytes = entry.sizeBytes,
                durationSec = entry.durationSec,
                updatedAt = entry.updatedAt,
                fileName = entry.fileName,
            )
            removedHere.remove(progressKey(entry.chatId, entry.messageId))
            prefs.remove(line)
            evictOldestHistory(prefs)
            wrote = true
        }
        return wrote
    }

    /** A place another device removed after this one last saved it ([ResumeSync]): gone here too. */
    suspend fun dropSyncedResume(tomb: ResumeSyncDoc.Tomb) {
        prefs.edit { prefs ->
            val local = ResumeRecord.updatedAtOf(prefs[metaKey(tomb.chatId, tomb.messageId)]) ?: return@edit
            if (local >= tomb.at) return@edit
            noteRemovedElsewhere(prefs, progressKey(tomb.chatId, tomb.messageId), tomb.at)
            prefs.remove(resumeKey(tomb.chatId, tomb.messageId))
            prefs.remove(durationKey(tomb.chatId, tomb.messageId))
            prefs.remove(metaKey(tomb.chatId, tomb.messageId))
        }
    }

    /**
     * Skip silence, from the speed picker: the quiet stretches of a lecture or a talk played
     * through at once. Off until turned on, then kept for every video.
     *
     * Android only. FFmpeg's silenceremove filter in mpv's audio chain drops samples without the
     * picture following, so sound and picture drift apart; the mpv scripts that skip silence speed
     * playback up through it instead, which is a feature of its own rather than a filter line.
     */
    val skipSilence: Flow<Boolean> = read { it[SKIP_SILENCE] ?: false }

    suspend fun setSkipSilence(value: Boolean) {
        prefs.edit { it[SKIP_SILENCE] = value }
    }

    /** Read before the player is built, so a lecture opens already skipping. */
    suspend fun skipSilenceNow(): Boolean = playerLaunchPrefs().skipSilence

    /**
     * The phone keeps the sound of a video playing with the screen off or in another app, from a
     * media notification with play, pause and seeking. Off until turned on: leaving the player
     * pauses it, as it always has. Picture in picture still comes first where it can. Phone only.
     */
    val backgroundAudio: Flow<Boolean> = read { it[BACKGROUND_AUDIO] ?: false }

    suspend fun setBackgroundAudio(value: Boolean) {
        prefs.edit { it[BACKGROUND_AUDIO] = value }
    }

    suspend fun backgroundAudioNow(): Boolean = playerLaunchPrefs().backgroundAudio

    /**
     * The retired "Keep playing in a mini player" switch (T12): Back from the player now always
     * stops and goes back. An old stored value is never read; this removes it, once, and is safe to
     * call on every start.
     */
    suspend fun dropRetiredMiniPlayer() {
        if (prefs.data.first().contains(MINI_PLAYER)) prefs.edit { it.remove(MINI_PLAYER) }
    }

    /** The retired switch as an older version stored it, for the removal's test. */
    internal suspend fun storeMiniPlayerForTest(on: Boolean) {
        prefs.edit { it[MINI_PLAYER] = on }
    }

    internal suspend fun hasMiniPlayerForTest(): Boolean = prefs.data.first().contains(MINI_PLAYER)

    /**
     * Whether going Home or to another app while a video plays shrinks it into a picture in
     * picture window (HX9). On by default, as it always was; off, leaving pauses the video (or
     * keeps the sound going, with [backgroundAudio]). The Picture in picture buttons work either
     * way, because the viewer asked for those. Android phones only; nothing else enters by itself.
     */
    val pictureInPictureOnLeave: Flow<Boolean> = read { it[PIP_ON_LEAVE] ?: true }

    suspend fun setPictureInPictureOnLeave(value: Boolean) {
        prefs.edit { it[PIP_ON_LEAVE] = value }
    }

    /**
     * How far before the saved position a resumed video starts, one of [ResumeRewind.CHOICES_MS]
     * (zero is off). A stored value off the list reads as the default.
     */
    val resumeRewindMs: Flow<Long> = read { ResumeRewind.sanitise(it[RESUME_REWIND]) }

    suspend fun setResumeRewindMs(value: Long) {
        prefs.edit { it[RESUME_REWIND] = ResumeRewind.sanitise(value) }
    }

    suspend fun resumeRewindNow(): Long = playerLaunchPrefs().resumeRewindMs

    /**
     * Where a video with a saved position opens: that position, a few seconds earlier as the
     * viewer has set ([ResumeRewind]), or zero for one without. Continue watching and the history
     * keep the saved position itself; only the player starts from this.
     */
    suspend fun resumeStart(chatId: Long, messageId: Long): Long =
        playerLaunchPrefs().resumeStart(chatId, messageId)

    // ---- the watch cache ---------------------------------------------------------------------

    /**
     * Every video playback has left behind, newest first.
     *
     * A list, written the same way downloads are, under `wc_`: stepping between episodes inside the
     * player can leave more than one file behind, and anything not listed here is a video nothing in
     * the app can see, name or delete. [WatchCache] keeps it honest by claiming the video being
     * played and giving up everything else at the same moment, so the list is normally one entry.
     */
    val cachedVideos: Flow<List<ResumeRecord>> = read(::decodeCachedListOf)

    /** Read once, at the moment a video is asked for, where a flow yet to emit would lie. */
    suspend fun cachedVideosNow(): List<ResumeRecord> = playerLaunchPrefs().cachedVideos()

    /**
     * Records another video as one playback put on the disk.
     *
     * Adding rather than replacing. Deleting the file is [WatchCache]'s job, since this store knows
     * only preferences and TDLib owns the bytes. Never drop a record before its file has gone, or
     * the disk keeps something nothing can name.
     */
    suspend fun rememberCachedVideo(item: MediaItem, chatTitle: String) {
        // A lighter copy the message gave no size for carries the upload's. Its own, once TDLib
        // knows it, is what tells the two apart at the next start.
        val unsized = item.playingQuality != 0 &&
            item.qualities.any { it.fileId == item.fileId && it.sizeBytes <= 0 }
        val size = (if (unsized) Td.knownSize(item.fileId) else 0L).takeIf { it > 0 } ?: item.sizeBytes
        prefs.edit { prefs ->
            prefs[cachedKey(item.chatId, item.messageId)] = ResumeRecord.encode(
                fileId = item.fileId,
                title = item.title,
                chatTitle = chatTitle,
                sizeBytes = size,
                durationSec = item.durationSec,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    /** Forgets one cached video, once its file has actually gone. */
    suspend fun forgetCachedVideo(chatId: Long, messageId: Long) {
        prefs.edit { prefs ->
            prefs.remove(cachedKey(chatId, messageId))
            if (prefs[CACHED_VIDEO_IDS] == progressKey(chatId, messageId)) {
                prefs.remove(CACHED_VIDEO_IDS)
                prefs.remove(CACHED_VIDEO)
            }
        }
    }

    /** Forgets the lot, for the button that deletes every file behind them. */
    suspend fun forgetCachedVideo() {
        prefs.edit { prefs ->
            val doomed = prefs.asMap().keys.filter { it.name.startsWith(CACHED_PREFIX) }
            for (key in doomed) prefs.remove(key)
            prefs.remove(CACHED_VIDEO_IDS)
            prefs.remove(CACHED_VIDEO)
        }
    }

    /** Whether this video is one the viewer downloaded on purpose, and so is never evicted. */
    suspend fun isKeptDownload(chatId: Long, messageId: Long): Boolean =
        playerLaunchPrefs().isKeptDownload(chatId, messageId)

    /**
     * "On mobile data": Ask first (the default), Never or Allow (R2). Read from the one stored word
     * when the viewer has chosen, else from the two switches it replaced ([MobileData.resolve]).
     */
    val mobileData: Flow<MobileData> = read { mobileDataOf(it) }

    /** Read at the start of playback and of a download, where the flow's first emission has not arrived yet. */
    suspend fun mobileDataNow(): MobileData = playerLaunchPrefs().mobileData

    /**
     * Picks the answer and keeps the old Wi-Fi only switch in step with it (Never is on, the others
     * off), so a backup restored on a build before R2 holds back exactly what this one does.
     *
     * Also ends the old "Save mobile data" streaming bound: its row is gone, so a stored true could
     * never be turned off again, and Allow would still have limited every stream. A pick is the
     * viewer's one answer about mobile data, so the old key is removed (it maps once, here).
     */
    suspend fun setMobileData(value: MobileData) {
        prefs.edit {
            it[MOBILE_DATA] = value.stored
            it[WIFI_ONLY] = value == MobileData.Never
            it.remove(SAVE_MOBILE_DATA)
        }
    }

    /**
     * Refuse to fetch video over a connection the viewer pays for by the byte: "On mobile data:
     * Never". Derived from [mobileData], so the readers of this switch (the download service, the
     * player, the update download) follow the one control without a change.
     */
    val wifiOnlyDownloads: Flow<Boolean> = read { mobileDataOf(it).blocks }

    suspend fun setWifiOnlyDownloads(value: Boolean) {
        prefs.edit {
            it[WIFI_ONLY] = value
            // An answer already chosen moves with the switch: Never on, and off leaves Never.
            val chosen = MobileData.parse(it[MOBILE_DATA])
            if (value) it[MOBILE_DATA] = MobileData.Never.stored
            else if (chosen == MobileData.Never) it[MOBILE_DATA] = MobileData.Ask.stored
        }
    }

    /**
     * Always on since R2 (the switch is gone): the other downloads wait while a video plays from
     * the network, so they do not share its line, and carry on when it ends or has been paused for
     * long ([DownloadYield]). A stream that stutters beside a download looks like a slow video, and
     * nobody has to find a switch to be spared it. The stored value stays in old backups and is not read.
     */
    val pauseDownloadsWhilePlaying: Flow<Boolean> = read { true }

    /** Read at the start of playback, where the flow's first emission has not arrived yet. */
    suspend fun wifiOnlyDownloadsNow(): Boolean = playerLaunchPrefs().mobileData.blocks

    /**
     * "Save mobile data": on a metered connection a streamed video is fetched only a bounded
     * stretch ahead of where it is playing, and the stretch is extended as playback nears its
     * end, so a film stopped after twenty minutes has not cost most of its size. Nothing already
     * fetched is deleted, so seeking back costs nothing. Off by default, because many people
     * watch on mobile data with data to spare, and a stream fetched to the end rides out a
     * patchy signal better. Never applies to a video the viewer is downloading. See
     * [com.tmplayer.player.SaveDataStreams].
     */
    val saveMobileData: Flow<Boolean> = read { it[SAVE_MOBILE_DATA] ?: false }

    suspend fun setSaveMobileData(value: Boolean) {
        prefs.edit { it[SAVE_MOBILE_DATA] = value }
    }

    /** Read once at the start of playback, where a flow that has not emitted yet would lie. */
    suspend fun saveMobileDataNow(): Boolean = playerLaunchPrefs().saveMobileData

    /**
     * "Remove after watching": a download is deleted once it is marked watched. Off by default,
     * because a download is something the viewer asked to keep. See [RemoveAfterWatching].
     */
    val removeAfterWatching: Flow<Boolean> = read { it[REMOVE_AFTER_WATCHING] ?: false }

    suspend fun setRemoveAfterWatching(value: Boolean) {
        prefs.edit { it[REMOVE_AFTER_WATCHING] = value }
    }

    /** The shows with "Keep the next episodes" on (WP-83), this account's. See [KeepNextShows]. */
    val keepNextShows: Flow<Set<KeepNextShow>> = read { KeepNextShows.decode(it[KEEP_NEXT_SHOWS]) }

    suspend fun keepNextShowsNow(): Set<KeepNextShow> = KeepNextShows.decode(prefs.data.first()[KEEP_NEXT_SHOWS])

    /** Turns smart downloads on or off for [show]; read and written in one edit, so two quick presses both land. */
    suspend fun setKeepNext(show: KeepNextShow, on: Boolean) {
        prefs.edit { it[KEEP_NEXT_SHOWS] = KeepNextShows.encode(KeepNextShows.with(KeepNextShows.decode(it[KEEP_NEXT_SHOWS]), show, on)) }
    }

    // ---- trickplay and Watch Next ------------------------------------------------------------

    /**
     * Thumbnails over the scrub bar, from the part of the video already on the disk. See [Trickplay].
     *
     * On unless the viewer turns it off; a device under [Trickplay.MIN_TOTAL_MEMORY_BYTES] never
     * draws them whatever this says.
     */
    val trickplay: Flow<Boolean> = read { it[TRICKPLAY] ?: true }

    suspend fun trickplayNow(): Boolean = prefs.data.first()[TRICKPLAY] ?: true

    suspend fun setTrickplay(value: Boolean) {
        prefs.edit { it[TRICKPLAY] = value }
    }

    /**
     * Entries in the Android TV home screen's "Play next" row. See [WatchNext].
     *
     * Off until the viewer turns it on: it puts the names of what they watch on the home screen,
     * where anybody else in the room sees them.
     */
    val watchNext: Flow<Boolean> = read { it[WATCH_NEXT] ?: false }

    suspend fun watchNextNow(): Boolean = prefs.data.first()[WATCH_NEXT] ?: false

    suspend fun setWatchNext(value: Boolean) {
        prefs.edit { it[WATCH_NEXT] = value }
    }

    /**
     * TMPlayer's own channels on the Android TV home screen. See [TvChannels].
     *
     * On unless the viewer turns it off, unlike "Play next": the channels show what is new in the
     * chats they starred, not what they watched, and the launcher shows an app's channels only
     * once the viewer has the app on the home screen.
     */
    val tvChannels: Flow<Boolean> = read { it[TV_CHANNELS] ?: true }

    suspend fun tvChannelsNow(): Boolean = prefs.data.first()[TV_CHANNELS] ?: true

    suspend fun setTvChannels(value: Boolean) {
        prefs.edit { it[TV_CHANNELS] = value }
    }

    /**
     * The large picture turning over at the top of Home (user, 2026-10-23: an option to turn it
     * off). Off, Home opens on its rows; Recently added stays a row either way.
     */
    val homeCarousel: Flow<Boolean> = read { it[HOME_CAROUSEL] ?: true }

    suspend fun setHomeCarousel(value: Boolean) {
        prefs.edit { it[HOME_CAROUSEL] = value }
    }

    /** Card shape: films and shows as 16:9 cards rather than posters. Off (Portrait) by default. */
    val cardsLandscape: Flow<Boolean> = read { it[CARD_LANDSCAPE] ?: false }

    suspend fun setCardsLandscape(value: Boolean) {
        prefs.edit { it[CARD_LANDSCAPE] = value }
    }

    /** Which rows Home shows ([HomeLayout]); every row on by default. */
    val homeLayout: Flow<HomeLayout> = read {
        HomeLayout.of(
            carousel = it[HOME_CAROUSEL],
            continueWatching = it[HOME_CONTINUE],
            recentlyAdded = it[HOME_RECENT],
            starredRows = it[HOME_STARRED_ROWS],
            order = it[HOME_ORDER],
            hideWatched = it[HOME_HIDE_WATCHED],
            off = it[HOME_OFF],
            added = it[HOME_ADDED],
            releases = it[HOME_RELEASES],
            channelOrder = it[HOME_CHANNELS_ORDER],
            channelsOff = it[HOME_CHANNELS_OFF],
            channelsName = it[HOME_CHANNELS_NAME],
            folderMarks = it[FOLDER_MARKS],
            folders = it[HOME_FOLDERS],
            hidden = it[FOLDERS_HIDDEN],
            openOn = it[OPEN_ON]?.toInt(),
            rowNames = it[HOME_ROW_NAMES],
        ).copy(unread = it[SETTINGS_UNREAD] == true)
    }

    /**
     * Settings, Home: the rows in the order the viewer gave them ([HomeOrder.encode]). Empty puts
     * the rows back in Home's own order. Carried in a backup, not in the sync file: settings
     * never travel by it (SyncDocument).
     */
    suspend fun setHomeOrder(order: List<String>) {
        prefs.edit {
            // Said before the order changes: what an unsaid New releases reads as depends on it.
            keepReleases(it)
            // Keys the new order does not name (a newer version's) are kept; an empty one gives it up.
            val text = HomeOrder.encode(if (order.isEmpty()) order else HomeOrder.merge(HomeOrder.parse(it[HOME_ORDER]), order))
            if (text.isEmpty()) it.remove(HOME_ORDER) else it[HOME_ORDER] = text
        }
    }

    /** Writes New releases' present state where the viewer never said, before the order or Recently added changes. */
    private fun keepReleases(prefs: MutablePreferences) {
        if (PlayPolicy.storeBuild || prefs[HOME_RELEASES] != null) return
        prefs[HOME_RELEASES] = HomeLayout.of(
            carousel = null,
            continueWatching = null,
            recentlyAdded = prefs[HOME_RECENT],
            starredRows = null,
            order = prefs[HOME_ORDER],
        ).releasesOn
    }

    /**
     * Edit Home's switch for one row, the carousel or the hint cards, by its [HomeOrder] key.
     * [chatRows] are the listed chat rows: one asked back while every starred row is off keeps the others off.
     */
    suspend fun setHomeRowOn(key: String, on: Boolean, chatRows: List<String> = emptyList()) {
        prefs.edit {
            when {
                key == HomeOrder.CAROUSEL -> it[HOME_CAROUSEL] = on
                key == HomeOrder.CONTINUE -> it[HOME_CONTINUE] = on
                key == HomeOrder.RECENT -> {
                    keepReleases(it)
                    it[HOME_RECENT] = on
                }
                key == HomeOrder.RELEASES -> if (!PlayPolicy.storeBuild) it[HOME_RELEASES] = on
                key in HomeOrder.OPTIONAL -> {
                    val added = LinkedHashSet(HomeOrder.parse(it[HOME_ADDED]))
                    if (on) added.add(key) else added.remove(key)
                    if (added.isEmpty()) it.remove(HOME_ADDED) else it[HOME_ADDED] = HomeOrder.encode(added.toList())
                }
                else -> {
                    val off = LinkedHashSet(HomeOrder.parse(it[HOME_OFF]))
                    if (on) off.remove(key) else off.add(key)
                    if (on && key.startsWith("chat-") && it[HOME_STARRED_ROWS] == false) {
                        off.addAll(chatRows.filter { row -> row != key })
                        it[HOME_STARRED_ROWS] = true
                    }
                    if (off.isEmpty()) it.remove(HOME_OFF) else it[HOME_OFF] = HomeOrder.encode(off.toList())
                }
            }
        }
    }

    /** Which channels My channels shows and in what order, as [HomeOrder.chatKey]s. */
    suspend fun setHomeChannels(order: List<String>, off: Set<String>? = null) {
        prefs.edit {
            keepChannelOrder(it, order)
            if (off != null) keepChannelsOff(it, off)
        }
    }

    /** One channel of the row switched, over the ones the store has off. */
    suspend fun setHomeChannelOn(order: List<String>, key: String, on: Boolean) {
        prefs.edit {
            keepChannelOrder(it, order)
            val off = HomeOrder.parse(it[HOME_CHANNELS_OFF]).toSet()
            keepChannelsOff(it, if (on) off - key else off + key)
        }
    }

    private fun keepChannelOrder(prefs: MutablePreferences, order: List<String>) {
        val kept = HomeOrder.encode(HomeOrder.merge(HomeOrder.parse(prefs[HOME_CHANNELS_ORDER]), order))
        if (kept.isEmpty()) prefs.remove(HOME_CHANNELS_ORDER) else prefs[HOME_CHANNELS_ORDER] = kept
    }

    private fun keepChannelsOff(prefs: MutablePreferences, off: Set<String>) {
        val left = HomeOrder.encode(off.toList())
        if (left.isEmpty()) prefs.remove(HOME_CHANNELS_OFF) else prefs[HOME_CHANNELS_OFF] = left
    }

    /** The viewer's name for My channels; null or blank gives the app's back. */
    /** Adds or takes off [folderId]'s video row. Adding also switches a removed row back on. */
    suspend fun setHomeFolder(folderId: Int, added: Boolean) {
        prefs.edit {
            val now = HomeLayout.folderIds(it[HOME_FOLDERS])
            val next = if (added) (now + folderId).distinct() else now - folderId
            if (next.isEmpty()) it.remove(HOME_FOLDERS) else it[HOME_FOLDERS] = next.joinToString(",")
            val off = HomeOrder.parse(it[HOME_OFF]) - HomeOrder.folderKey(folderId)
            if (off.isEmpty()) it.remove(HOME_OFF) else it[HOME_OFF] = HomeOrder.encode(off)
        }
    }

    /** Hide folder and its Undo: out of Home and Chats in this app only; Telegram is not told. */
    suspend fun setFolderHidden(folderId: Int, hidden: Boolean) {
        prefs.edit {
            val now = HomeLayout.folderIds(it[FOLDERS_HIDDEN])
            val next = if (hidden) (now + folderId).distinct() else now - folderId
            if (next.isEmpty()) it.remove(FOLDERS_HIDDEN) else it[FOLDERS_HIDDEN] = next.joinToString(",")
        }
    }

    /** Where TMPlayer starts ([HomeLayout.openOn]). */
    suspend fun setOpenOn(value: Int) {
        prefs.edit { if (value == HomeLayout.OPEN_HOME) it.remove(OPEN_ON) else it[OPEN_ON] = value.toLong() }
    }

    /**
     * Forgets the added folders Telegram no longer lists, with their names, so an id it hands to a
     * new folder starts clean. Call it only with a list Telegram really sent.
     */
    suspend fun pruneHomeFolders(present: Set<Int>) {
        prefs.edit {
            val now = HomeLayout.folderIds(it[HOME_FOLDERS])
            val names = HomeLayout.rowNames(it[HOME_ROW_NAMES])
            val kept = now.filter { id -> id in present }
            val keptNames = names.filterKeys { key -> HomeOrder.folderOf(key) in present }
            val hidden = HomeLayout.folderIds(it[FOLDERS_HIDDEN])
            val keptHidden = hidden.filter { id -> id in present }
            if (keptHidden != hidden) {
                if (keptHidden.isEmpty()) it.remove(FOLDERS_HIDDEN) else it[FOLDERS_HIDDEN] = keptHidden.joinToString(",")
            }
            val open = it[OPEN_ON]?.toInt()
            if (open != null && open > 0 && open !in present) it.remove(OPEN_ON)
            if (kept != now) {
                if (kept.isEmpty()) it.remove(HOME_FOLDERS) else it[HOME_FOLDERS] = kept.joinToString(",")
            }
            if (keptNames.size != names.size) {
                if (keptNames.isEmpty()) it.remove(HOME_ROW_NAMES) else it[HOME_ROW_NAMES] = HomeLayout.encodeRowNames(keptNames)
            }
        }
    }

    /** The viewer's own name for the row [key]; null or blank gives the app's back. */
    suspend fun setHomeRowName(key: String, name: String?) {
        prefs.edit {
            val names = HomeLayout.rowNames(it[HOME_ROW_NAMES]).toMutableMap()
            val kept = HomeLayout.rowName(name)
            if (kept == null) names.remove(key) else names[key] = kept
            if (names.isEmpty()) it.remove(HOME_ROW_NAMES) else it[HOME_ROW_NAMES] = HomeLayout.encodeRowNames(names)
        }
    }

    suspend fun setHomeChannelsName(name: String?) {
        prefs.edit {
            val kept = HomeLayout.rowName(name)
            if (kept == null) it.remove(HOME_CHANNELS_NAME) else it[HOME_CHANNELS_NAME] = kept
        }
    }

    /** Edit Channels' "Default": every channel, in the app's order, under the app's name. */
    suspend fun resetHomeChannels() {
        prefs.edit {
            it.remove(HOME_CHANNELS_ORDER)
            it.remove(HOME_CHANNELS_OFF)
            it.remove(HOME_CHANNELS_NAME)
        }
    }

    /** Change icon: what the viewer chose for one folder. Nothing chosen (Automatic) removes it. */
    suspend fun setFolderMark(id: Int, choice: FolderMarkChoice) {
        prefs.edit {
            val all = LinkedHashMap(FolderMarks.parse(it[FOLDER_MARKS]))
            // To the end, so the newest choice is never the one past the cap.
            all.remove(id)
            if (choice.glyph != null || choice.hue != null) all[id] = choice
            val text = FolderMarks.encode(all.entries.toList().takeLast(200).associate { e -> e.key to e.value })
            if (text.isEmpty()) it.remove(FOLDER_MARKS) else it[FOLDER_MARKS] = text
        }
    }

    /** Folders deleted in Telegram take their choices: the next new folder gets a freed id. */
    suspend fun dropFolderMarks(ids: Set<Int>) {
        prefs.edit {
            val text = FolderMarks.encode(FolderMarks.parse(it[FOLDER_MARKS]) - ids)
            if (text.isEmpty()) it.remove(FOLDER_MARKS) else it[FOLDER_MARKS] = text
        }
    }

    suspend fun setHomeContinue(value: Boolean) {
        prefs.edit { it[HOME_CONTINUE] = value }
    }

    suspend fun setHomeRecent(value: Boolean) {
        prefs.edit {
            keepReleases(it)
            it[HOME_RECENT] = value
        }
    }

    suspend fun setHomeStarredRows(value: Boolean) {
        prefs.edit { it[HOME_STARRED_ROWS] = value }
    }

    suspend fun setHomeHideWatched(value: Boolean) {
        prefs.edit { it[HOME_HIDE_WATCHED] = value }
    }

    // ---- the support window ----------------------------------------------------------------

    /** What [SupportReminder] decides from. */
    val supportCounters: Flow<SupportReminder.Counters> = read(::supportCountersOf)

    suspend fun supportCountersNow(): SupportReminder.Counters = supportCountersOf(prefs.data.first())

    private fun supportCountersOf(prefs: Preferences) = SupportReminder.Counters(
        firstSeenAt = prefs[SUPPORT_FIRST_SEEN] ?: 0L,
        completedWatches = (prefs[SUPPORT_WATCHES] ?: 0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        watchTimeMs = prefs[SUPPORT_WATCH_MS] ?: 0L,
        asked = (prefs[SUPPORT_ASKED] ?: 0L).coerceIn(0L, SupportReminder.LADDER_ASKS.toLong()).toInt(),
        // Before the shared clock a snooze was the old 14 days: ignored until the first edit clears it.
        snoozedUntil = if ((prefs[SUPPORT_CLOCK] ?: 0L) >= SPONSOR_CLOCK_VERSION) prefs[SUPPORT_SNOOZED_UNTIL] ?: 0L else 0L,
        neverAgain = prefs[SUPPORT_NEVER] ?: false,
        supporter = prefs[SUPPORT_SUPPORTER] ?: false,
        askedAt = prefs[SUPPORT_ASKED_AT] ?: 0L,
        windows = (prefs[SUPPORT_WINDOWS] ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
        nudgedAt = prefs[SUPPORT_NUDGED_AT] ?: 0L,
        starAskedAt = prefs[SUPPORT_STAR_ASKED_AT] ?: 0L,
        starred = prefs[SUPPORT_STARRED] ?: false,
        snoozeStep = SponsorSnooze.clamp((prefs[SUPPORT_SNOOZE_STEP] ?: 0L).coerceIn(0L, SponsorSnooze.MAX_STEP.toLong()).toInt()),
        armedAt = prefs[SUPPORT_ARMED_AT] ?: 0L,
        supporterSince = prefs[SUPPORT_SUPPORTER_SINCE] ?: 0L,
        downloads = (prefs[SUPPORT_DOWNLOADS] ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
        places = SponsorPrompt.decodePlaces(prefs[SUPPORT_PLACES]),
    )

    /** The shared clock before 1: the old 14 day snooze is cleared, once. Inside an edit. */
    private fun migrateSponsorClock(prefs: MutablePreferences) {
        if ((prefs[SUPPORT_CLOCK] ?: 0L) >= SPONSOR_CLOCK_VERSION) return
        prefs.remove(SUPPORT_SNOOZED_UNTIL)
        prefs[SUPPORT_CLOCK] = SPONSOR_CLOCK_VERSION
    }

    /** What a decline or an undo changes, written back as it is. Inside an edit. */
    private fun writeSponsorState(prefs: MutablePreferences, state: SponsorState) {
        prefs[SUPPORT_SNOOZED_UNTIL] = state.snoozedUntil.coerceAtLeast(0L)
        prefs[SUPPORT_SNOOZE_STEP] = SponsorSnooze.clamp(state.step).toLong()
        prefs[SUPPORT_ARMED_AT] = state.armedAt.coerceAtLeast(0L)
        prefs[SUPPORT_NEVER] = state.never
        prefs[SUPPORT_PLACES] = SponsorPrompt.encodePlaces(state.places)
    }

    /**
     * The day the counting starts. Called on every launch; only the first call writes. An install
     * that predates the card starts counting from its first launch with it. Also where the shared
     * clock's migration runs on an existing install.
     */
    suspend fun noteSupportFirstSeen(now: Long) {
        prefs.edit {
            migrateSponsorClock(it)
            retireFirstRunSteps(it)
            retireDevicePick(it)
            if ((it[SUPPORT_FIRST_SEEN] ?: 0L) <= 0L) it[SUPPORT_FIRST_SEEN] = now
        }
    }

    /**
     * Folds the retired first-run and device-pick steps away, once per launch and for each profile
     * that becomes active. It never touches the support keys (`support_*`, `sponsor_reminders`):
     * the donation surfaces are back (2026-12-15), so those are live state.
     */
    suspend fun retireOldKeys() {
        prefs.edit {
            retireFirstRunSteps(it)
            retireDevicePick(it)
            it.remove(CHAT_FILTER)
        }
    }

    /** A download finished: [SponsorPlace.Download] waits for the third. */
    suspend fun noteSupportDownloadFinished() {
        prefs.edit { it[SUPPORT_DOWNLOADS] = ((it[SUPPORT_DOWNLOADS] ?: 0L) + 1).coerceAtMost(1_000_000L) }
    }

    /**
     * Whether [place] may ask at [now], and if so it counts as shown, in ONE store edit: the rules
     * run on what the edit reads, so two places (the player and the chat list, say) cannot both
     * pass, and the winner has already started the gap for everyone. [nudge] and [star] record the
     * notification and its star rung.
     */
    suspend fun claimSponsorAsk(
        place: SponsorPlace,
        now: Long,
        gates: SponsorGates = SponsorGates(),
        nudge: Boolean = false,
        star: Boolean = false,
    ): Boolean {
        var won = false
        prefs.edit {
            won = false
            migrateSponsorClock(it)
            val state = supportCountersOf(it).sponsor
            if (!SponsorPrompt.shouldAsk(place, now, state, gates)) return@edit
            won = true
            writeSponsorState(it, SponsorPrompt.shown(state, place, now))
            if (place != SponsorPlace.Setup && place != SponsorPlace.Settings && place != SponsorPlace.Thanks) {
                it[SUPPORT_ASKED_AT] = now
                it[SUPPORT_WINDOWS] = ((it[SUPPORT_WINDOWS] ?: 0L) + 1).coerceAtMost(Int.MAX_VALUE.toLong())
            }
            if (nudge) it[SUPPORT_NUDGED_AT] = now
            if (star) it[SUPPORT_STAR_ASKED_AT] = now
        }
        return won
    }

    /** A place's sheet was opened (the Sponsor button, or a tap on its card). Local counter only. */
    suspend fun noteSponsorTapped(place: SponsorPlace) {
        prefs.edit { writeSponsorState(it, SponsorPrompt.tapped(supportCountersOf(it).sponsor, place)) }
    }

    /**
     * "Remind me in N days", Back, a close or a swipe. The result names the days (null once only
     * the Settings row remains) and holds the state before, for [undoSponsorDecline].
     */
    suspend fun sponsorRemindLater(now: Long, place: SponsorPlace? = null): SponsorDecline {
        var out: SponsorDecline? = null
        prefs.edit {
            migrateSponsorClock(it)
            val decline = SponsorPrompt.remindLater(supportCountersOf(it).sponsor, now, place)
            writeSponsorState(it, decline.state)
            out = decline
        }
        return checkNotNull(out)
    }

    /** "Don't ask again" for every place; the result holds the state before, for the Undo. */
    suspend fun sponsorDontAskAgain(): SponsorDecline {
        var out: SponsorDecline? = null
        prefs.edit {
            migrateSponsorClock(it)
            val decline = SponsorPrompt.dontAskAgain(supportCountersOf(it).sponsor)
            writeSponsorState(it, decline.state)
            out = decline
        }
        return checkNotNull(out)
    }

    /** The Undo within [SponsorPrompt.UNDO_MS]: puts the decline's state before back. */
    suspend fun undoSponsorDecline(decline: SponsorDecline) {
        prefs.edit {
            val now = supportCountersOf(it).sponsor
            // Only what the decline changed, so a badge earned in between stays.
            writeSponsorState(it, now.copy(
                snoozedUntil = decline.undo.snoozedUntil,
                step = decline.undo.step,
                never = decline.undo.never,
                places = decline.undo.places,
            ))
        }
    }

    /**
     * A video watched to the end ([SupportReminder.Finished]). Counts once per hour for the same
     * video, however often it is opened again.
     */
    suspend fun noteSupportCompleted(key: String, now: Long) {
        prefs.edit {
            val (recent, counts) = SupportReminder.stepCompleted(SupportReminder.decodeRecent(it[SUPPORT_RECENT]), key, now)
            it[SUPPORT_RECENT] = SupportReminder.encodeRecent(recent)
            if (counts) it[SUPPORT_WATCHES] = (it[SUPPORT_WATCHES] ?: 0L) + 1
        }
    }

    /** Adds the time watched since the last progress report of [key] to the running total. */
    private fun noteSupportProgress(prefs: MutablePreferences, key: String, positionMs: Long, now: Long) {
        val (recent, added) = SupportReminder.stepTime(SupportReminder.decodeRecent(prefs[SUPPORT_RECENT]), key, positionMs, now)
        prefs[SUPPORT_RECENT] = SupportReminder.encodeRecent(recent)
        if (added > 0L) prefs[SUPPORT_WATCH_MS] = (prefs[SUPPORT_WATCH_MS] ?: 0L) + added
    }

    /**
     * The window was shown at [now], whatever the viewer did with it: the next one waits its gap
     * (see [SupportReminder.snoozedUntil]).
     */
    suspend fun recordSupportAsk(now: Long) {
        prefs.edit {
            it[SUPPORT_ASKED_AT] = now
            it[SUPPORT_WINDOWS] = (it[SUPPORT_WINDOWS] ?: 0L) + 1
            it[SUPPORT_SNOOZED_UNTIL] = SupportReminder.snoozedUntil(now)
            it[SUPPORT_CLOCK] = SPONSOR_CLOCK_VERSION
        }
    }

    /**
     * The notification went out at [now]: the "Don't forget to sponsor" one, or with [star] the
     * rung before it that asks only for a star.
     */
    suspend fun recordSupportNudge(now: Long, star: Boolean = false) {
        prefs.edit {
            it[SUPPORT_NUDGED_AT] = now
            if (star) it[SUPPORT_STAR_ASKED_AT] = now
        }
    }

    /** Star on GitHub was pressed, on the notification or the window: no star is asked for again. */
    suspend fun markSupportStarred() {
        prefs.edit { it[SUPPORT_STARRED] = true }
    }

    /** The old "I already support", or the last card's "Done": no more asks, and About says thank you. */
    suspend fun markSupporter(now: Long = System.currentTimeMillis()) {
        prefs.edit {
            it[SUPPORT_SUPPORTER] = true
            if ((it[SUPPORT_SUPPORTER_SINCE] ?: 0L) <= 0L) it[SUPPORT_SUPPORTER_SINCE] = now
        }
    }

    /** Whether the one support note was shown and answered on this device. */
    suspend fun supportNoteSeenNow(): Boolean = prefs.data.first()[SUPPORT_NOTE_SEEN] ?: false

    /** The support note was seen (dismissed or acted on): it never shows by itself again. */
    suspend fun markSupportNoteSeen() {
        prefs.edit { it[SUPPORT_NOTE_SEEN] = true }
    }

    /** "Don't show again" on the window: no more windows or notifications, and no thank you. */
    suspend fun markSupportNever() {
        prefs.edit { it[SUPPORT_NEVER] = true }
    }

    /**
     * "Sponsor reminders": the occasional notification. Off until the viewer turns it on, as
     * every notification but the finished downloads is (CP76).
     */
    val sponsorReminders: Flow<Boolean> = read { it[SPONSOR_REMINDERS] ?: Notice.Support.defaultOn }

    suspend fun sponsorRemindersNow(): Boolean = prefs.data.first()[SPONSOR_REMINDERS] ?: Notice.Support.defaultOn

    suspend fun setSponsorReminders(value: Boolean) {
        prefs.edit { it[SPONSOR_REMINDERS] = value }
    }

    // ---- new videos in starred chats --------------------------------------------------------

    /** "New videos in starred chats": off until the viewer turns it on. */
    val newVideoAlerts: Flow<Boolean> = read { it[NEW_VIDEO_ALERTS] ?: false }

    suspend fun newVideoAlertsNow(): Boolean = prefs.data.first()[NEW_VIDEO_ALERTS] ?: false

    /** Turning it on starts from what each chat has now: what was posted before is not news. */
    suspend fun setNewVideoAlerts(value: Boolean) {
        prefs.edit {
            it[NEW_VIDEO_ALERTS] = value
            it[NEW_VIDEO_OFFERED] = true
            if (value) it.remove(NEW_VIDEO_SEEN)
        }
    }

    /** Whether the one offer after a star has been made (or the switch was touched). */
    suspend fun newVideoOfferedNow(): Boolean = prefs.data.first()[NEW_VIDEO_OFFERED] ?: false

    suspend fun markNewVideoOffered() {
        prefs.edit { it[NEW_VIDEO_OFFERED] = true }
    }

    /** The newest video message id of each starred chat at the last check. See [NewVideoAlerts]. */
    suspend fun newVideoSeenNow(): Map<Long, Long> = NewVideoAlerts.decode(prefs.data.first()[NEW_VIDEO_SEEN])

    suspend fun setNewVideoSeen(seen: Map<Long, Long>) {
        prefs.edit { it[NEW_VIDEO_SEEN] = NewVideoAlerts.encode(seen) }
    }

    /** Starred chats with something new that the last check had no room for, first in line. */
    suspend fun newVideoWaitingNow(): List<Long> = chatIds(prefs.data.first()[NEW_VIDEO_WAITING])

    suspend fun setNewVideoWaiting(chats: List<Long>) {
        prefs.edit { it[NEW_VIDEO_WAITING] = chats.joinToString(";") }
    }

    private fun chatIds(text: String?): List<Long> = text.orEmpty().split(';').mapNotNull(String::toLongOrNull)

    // ---- the notifications that help (CP76) -------------------------------------------------

    private fun noticeKey(notice: Notice): Preferences.Key<Boolean> = when (notice) {
        Notice.Downloads -> NOTIFY_DOWNLOADS
        Notice.NewEpisodes -> NOTIFY_EPISODES
        Notice.NewVideos -> NEW_VIDEO_ALERTS
        Notice.LowStorage -> NOTIFY_LOW_STORAGE
        Notice.MissingPieces -> NOTIFY_PIECES
        Notice.UpdateReady -> NOTIFY_UPDATE
        Notice.Support -> SPONSOR_REMINDERS
    }

    /** Whether [notice] may be posted: its own switch, at [Notice.defaultOn] until it is touched. */
    fun noticeOn(notice: Notice): Flow<Boolean> = read { noticeValue(it, notice) }

    suspend fun noticeOnNow(notice: Notice): Boolean = noticeValue(prefs.data.first(), notice)

    /**
     * [Notice.LowStorage] is always on since R2 (its switch left Settings: a phone about to run out
     * of room says so, and the system's own notification settings can still silence the channel);
     * the stored value stays in old backups and is not read.
     */
    private fun noticeValue(prefs: Preferences, notice: Notice): Boolean =
        if (notice == Notice.LowStorage) true else prefs[noticeKey(notice)] ?: notice.defaultOn

    /**
     * Turns [notice] on or off. Turning one on that watches the chats starts from what they hold
     * now, so what was posted before is never news.
     */
    suspend fun setNoticeOn(notice: Notice, value: Boolean) {
        if (notice == Notice.NewVideos) return setNewVideoAlerts(value)
        prefs.edit {
            it[noticeKey(notice)] = value
            if (value && notice == Notice.NewEpisodes) it.remove(EPISODE_SEEN)
        }
    }

    /** The newest video message id of each chat the episode check read last time. */
    suspend fun episodeSeenNow(): Map<Long, Long> = NewVideoAlerts.decode(prefs.data.first()[EPISODE_SEEN])

    suspend fun setEpisodeSeen(seen: Map<Long, Long>) {
        prefs.edit { it[EPISODE_SEEN] = NewVideoAlerts.encode(seen) }
    }

    /** The same as [newVideoWaitingNow] for the episode check. */
    suspend fun episodeWaitingNow(): List<Long> = chatIds(prefs.data.first()[EPISODE_WAITING])

    suspend fun setEpisodeWaiting(chats: List<Long>) {
        prefs.edit { it[EPISODE_WAITING] = chats.joinToString(";") }
    }

    /** The episodes already announced ([EpisodeAlerts.toldKey]), newest first. */
    suspend fun episodeToldNow(): List<String> =
        prefs.data.first()[EPISODE_TOLD].orEmpty().split(';').filter { it.isNotBlank() }

    suspend fun setEpisodeTold(told: List<String>) {
        prefs.edit { it[EPISODE_TOLD] = told.joinToString(";") }
    }

    suspend fun lowStorageAlertNow(): StorageAlerts.State = StorageAlerts.State.decode(prefs.data.first()[LOW_STORAGE_ALERT])

    suspend fun setLowStorageAlert(state: StorageAlerts.State) {
        prefs.edit { it[LOW_STORAGE_ALERT] = state.encode() }
    }

    /** The cut videos the player found a piece missing from, for [PieceAlerts]. */
    suspend fun pieceGapsNow(): List<PieceAlerts.Gap> = PieceAlerts.decode(prefs.data.first()[PIECE_GAPS])

    suspend fun setPieceGaps(gaps: List<PieceAlerts.Gap>) {
        prefs.edit { it[PIECE_GAPS] = PieceAlerts.encode(gaps) }
    }

    /** The version the "update ready" notification last went out for, or blank. */
    suspend fun updateAlertedNow(): String = prefs.data.first()[UPDATE_ALERTED].orEmpty()

    suspend fun setUpdateAlerted(version: String) {
        prefs.edit { it[UPDATE_ALERTED] = version }
    }

    // ---- updates ----------------------------------------------------------------------------

    /**
     * "Tell me when a new version is out": the scheduled checks. On by default, because a
     * sideloaded app has nothing else to tell anybody; Settings' own button works either way.
     */
    val updateNotify: Flow<Boolean> = read { it[UPDATE_NOTIFY] ?: true }

    suspend fun setUpdateNotify(value: Boolean) {
        prefs.edit { it[UPDATE_NOTIFY] = value }
    }

    /**
     * "Get test versions": the update check also offers GitHub pre-releases (vX.Y.Z-beta.N), the
     * builds that go out before each release for testing. Off by default; switched on only after
     * its warning.
     */
    val updateTestVersions: Flow<Boolean> = read { it[UPDATE_TEST_VERSIONS] ?: false }

    suspend fun setUpdateTestVersions(value: Boolean) {
        prefs.edit { it[UPDATE_TEST_VERSIONS] = value }
    }

    /**
     * "Install updates by itself" (HX5, Android 12 and later): a new version is fetched and
     * installed while TMPlayer is closed and idle, without Android's question. Off by default, and
     * about this device, so a restore never brings it along.
     */
    val updateAutoInstall: Flow<Boolean> = read { it[UPDATE_AUTO_INSTALL] ?: false }

    suspend fun updateAutoInstallNow(): Boolean = prefs.data.first()[UPDATE_AUTO_INSTALL] ?: false

    suspend fun setUpdateAutoInstall(value: Boolean) {
        prefs.edit { it[UPDATE_AUTO_INSTALL] = value }
    }

    /** The automatic install's last try, as [AutoInstall.Tried.encode] writes it; blank for none. */
    suspend fun updateAutoTriedNow(): String = prefs.data.first()[UPDATE_AUTO_TRIED].orEmpty()

    suspend fun setUpdateAutoTried(value: String) {
        prefs.edit { it[UPDATE_AUTO_TRIED] = value }
    }

    /**
     * The Android release (its API level) on which this device refused to update the app without
     * asking, so later updates ask straight away; 0 for never. A new Android release tries again.
     */
    suspend fun updateSilentRefusedNow(): Long = prefs.data.first()[UPDATE_SILENT_REFUSED] ?: 0L

    suspend fun setUpdateSilentRefused(apiLevel: Long) {
        prefs.edit { it[UPDATE_SILENT_REFUSED] = apiLevel }
    }

    /** The install handed to Android, as [UpdateRestart.Pending.encode] writes it; blank for none. */
    suspend fun updateInstallingNow(): String = prefs.data.first()[UPDATE_INSTALLING].orEmpty()

    suspend fun setUpdateInstalling(value: String) {
        prefs.edit { if (value.isEmpty()) it.remove(UPDATE_INSTALLING) else it[UPDATE_INSTALLING] = value }
    }

    /** Whether the Google Play page is live, as the update feed last said. Off until it did. */
    val playListed: Flow<Boolean> = read { it[PLAY_LISTED] ?: false }

    suspend fun setPlayListed(listed: Boolean) {
        prefs.edit { it[PLAY_LISTED] = listed }
    }

    /** The update check's own memory: [UpdateScheduler]'s, and the found version [Updates.check] writes. */
    val updatePrefs: UpdatePrefs = object : UpdatePrefs {
        override suspend fun notify() = prefs.data.first()[UPDATE_NOTIFY] ?: true
        override suspend fun lastCheck() = prefs.data.first()[UPDATE_LAST_CHECK] ?: 0L
        override suspend fun setLastCheck(at: Long) {
            prefs.edit { it[UPDATE_LAST_CHECK] = at }
        }
        override suspend fun foundVersion() = prefs.data.first()[UPDATE_FOUND].orEmpty()
        override suspend fun setFoundVersion(version: String) {
            prefs.edit { it[UPDATE_FOUND] = version }
        }
        override suspend fun skippedVersion() = prefs.data.first()[UPDATE_SKIPPED].orEmpty()
        override suspend fun setSkippedVersion(version: String) {
            prefs.edit { it[UPDATE_SKIPPED] = version }
        }
        override suspend fun snoozedUntil() = prefs.data.first()[UPDATE_SNOOZED_UNTIL] ?: 0L
        override suspend fun setSnoozedUntil(at: Long) {
            prefs.edit { it[UPDATE_SNOOZED_UNTIL] = at }
        }
        override suspend fun popupShownFor() = prefs.data.first()[UPDATE_POPUP_SHOWN].orEmpty()
        override suspend fun setPopupShownFor(version: String) {
            prefs.edit { it[UPDATE_POPUP_SHOWN] = version }
        }
        override suspend fun testVersions() = prefs.data.first()[UPDATE_TEST_VERSIONS] ?: false
    }

    /**
     * Whether a crash may be reported to the project, and the one thing in this app that ever
     * sends anything anywhere except Telegram and GitHub.
     *
     * Off, on a fresh install and after signing out. Nothing is initialised until this is true: see
     * [com.tmplayer.data.CrashReports] for what a report does and does not carry.
     */
    val crashReports: Flow<Boolean> = read { it[CRASH_REPORTS] ?: CrashAsk.OPT_OUT_DEFAULT_ON }

    /** Writes the answer, from wherever it was given, and with it that the question was put (S1). */
    suspend fun setCrashReports(value: Boolean) {
        prefs.edit {
            it[CRASH_REPORTS] = value
            it[CRASH_ASKED] = true
        }
    }

    /**
     * "Keep detailed logs" (reliability plan L4): what the viewer chose, or null when they never
     * chose, so the build decides (on in a beta, preview or debug build, off in a stable one, see
     * `AppLogPolicy`). Kept as a choice, not a value, so a stable build that later turns into a beta
     * does not carry a default that was never anyone's decision.
     */
    val detailedLogs: Flow<Boolean?> = read { it[DETAILED_LOGS] }

    suspend fun setDetailedLogs(value: Boolean) {
        prefs.edit { it[DETAILED_LOGS] = value }
    }

    /** Read once during startup, before anything has had a chance to crash. */
    suspend fun crashReportsNow(): Boolean = prefs.data.first()[CRASH_REPORTS] ?: CrashAsk.OPT_OUT_DEFAULT_ON

    /**
     * Whether the crash report question was ever put to this install (S1, [CrashAsk]): the
     * first-run card or the setup's step shown, or an answer stored either way (Settings' switch,
     * the setup, the question after a crash). An install updated from before the flag existed
     * counts as asked once it has any answer stored.
     */
    val crashReportsAsked: Flow<Boolean> = read { it[CRASH_ASKED] == true || it[CRASH_REPORTS] != null }

    /** Writes down that the question was shown, answered or not. */
    suspend fun markCrashReportsAsked() {
        prefs.edit { it[CRASH_ASKED] = true }
    }

    /**
     * How the picture was last fitted to the screen, saved before HX102.
     *
     * No longer read or written by the players: a picked shape now holds for its series folder in memory only
     * ([com.tmplayer.player.SeriesShape]) and every video opens on Original. The key stays so an old backup still
     * restores and the setting is not reported as unknown.
     */
    suspend fun videoScaleNow(): String? = prefs.data.first()[VIDEO_SCALE]

    suspend fun setVideoScale(name: String) {
        prefs.edit { it[VIDEO_SCALE] = name }
    }

    /**
     * Whether the player's one-time hint has been shown: that a double tap jumps on a phone, that
     * the arrows jump and More lists every key on a television. The controls that used to say so
     * are gone from the screen, so it is said once, the first time.
     */
    suspend fun playerHintSeenNow(): Boolean = hintSeenNow(HintIds.PLAYER)

    suspend fun markPlayerHintSeen() = markHintSeen(HintIds.PLAYER)

    /**
     * Whether the chat list's first-run tip (forward a video to Saved Messages) was put away. It
     * also goes by itself once anything has been played; this is for somebody who closed it first.
     */
    val firstVideoTipDismissed: Flow<Boolean> = read { it[FIRST_VIDEO_TIP_DISMISSED] ?: false }

    suspend fun setFirstVideoTipDismissed(dismissed: Boolean = true) {
        prefs.edit { it[FIRST_VIDEO_TIP_DISMISSED] = dismissed }
    }

    /**
     * Whether the grid's one-time note on online metadata (posters and overviews are looked up by
     * each video's cleaned title) was put away, by Keep or by Turn off. A hint for this device, so
     * it is not in [Backups.SETTINGS] and a restore never brings it back.
     */
    val onlineMetaNoticeDismissed: Flow<Boolean> = read { it[ONLINE_META_NOTICE_DISMISSED] ?: false }

    suspend fun setOnlineMetaNoticeDismissed(dismissed: Boolean = true) {
        prefs.edit { it[ONLINE_META_NOTICE_DISMISSED] = dismissed }
    }

    /**
     * Whether the one-time invite to turn online metadata on was answered (see
     * [com.tmplayer.online.MetaNotice.shouldInvite]). A hint for this device, out of backups.
     */
    val onlineMetaInviteSeen: Flow<Boolean> = read { it[ONLINE_META_INVITE_SEEN] ?: false }

    /** Turn on or Not now: either way it is not asked again, and Turn on also retires the note. */
    suspend fun markOnlineMetaInviteSeen(turnedOn: Boolean) {
        prefs.edit {
            it[ONLINE_META_INVITE_SEEN] = true
            if (turnedOn) it[ONLINE_META_NOTICE_DISMISSED] = true
        }
    }

    /**
     * Whether the television's one-time browse hint (OK opens, hold OK for favourites, Back goes up)
     * has been shown. Marked as it appears, so it is said once even if the app is left mid-way.
     */
    suspend fun tvBrowseHintSeenNow(): Boolean = hintSeenNow(HintIds.TV_BROWSE)

    suspend fun markTvBrowseHintSeen() = markHintSeen(HintIds.TV_BROWSE)

    // ---- the phone player's touch settings -------------------------------------------------

    /**
     * How the phone's player answers a thumb: the tap, the double tap, the hold, the swipes, how
     * long the controls stay up, and whether the total reads as time left. One value rather than
     * nine flows, because the player reads all of it at once and Settings edits it as a set.
     */
    val touchPrefs: Flow<TouchPrefs> = read(::touchPrefsOf)

    suspend fun touchPrefsNow(): TouchPrefs = playerLaunchPrefs().touchPrefs

    suspend fun updateTouchPrefs(change: (TouchPrefs) -> TouchPrefs) {
        prefs.edit { prefs ->
            val before = touchPrefsOf(prefs)
            val next = change(before)
            prefs[TAP_PLAYS_PAUSES] = next.tapPlaysPauses
            prefs[DOUBLE_TAP_MS] = TouchPrefs.sanitiseDoubleTap(next.doubleTapMs)
            prefs[HOLD_SPEED] = TouchPrefs.sanitiseHold(next.holdSpeed)
            // Only a value the viewer chose is stored, so a television's own default (5 s) is not
            // frozen at 3.5 s by changing some other touch setting. A changed time is a choice, so
            // a caller that only copies controlsTimeoutMs is stored too (it used to be dropped
            // while nothing was stored yet, the desktop's Hide the controls after step included).
            if (next.controlsTimeoutStored || next.controlsTimeoutMs != before.controlsTimeoutMs) prefs[CONTROLS_TIMEOUT_MS] = TouchPrefs.sanitiseTimeout(next.controlsTimeoutMs)
            prefs[GESTURE_SEEK] = next.seekGesture
            prefs[GESTURE_BRIGHTNESS] = next.brightnessGesture
            prefs[GESTURE_VOLUME] = next.volumeGesture
            prefs[PLAYER_HAPTICS] = next.haptics
            prefs[SHOW_REMAINING] = next.showRemaining
            prefs[REMEMBER_BRIGHTNESS] = next.rememberBrightness
            // Switching it off forgets the level: the next time it is on starts from the system's.
            if (!next.rememberBrightness) prefs.remove(PLAYER_BRIGHTNESS)
        }
    }

    // ---- subtitle look and per file sync ----------------------------------------------------

    /** Show subtitles for a moment after a jump back ([com.tmplayer.player.JumpBackSubtitles]). */
    val subtitleReplay: Flow<Boolean> = read { it[SUBTITLE_REPLAY] ?: false }

    suspend fun setSubtitleReplay(value: Boolean) {
        prefs.edit { it[SUBTITLE_REPLAY] = value }
    }

    val subtitleStyle: Flow<SubtitleStyle> = read(::subtitleStyleOf)

    suspend fun subtitleStyleNow(): SubtitleStyle = playerLaunchPrefs().subtitleStyle

    suspend fun setSubtitleStyle(style: SubtitleStyle) {
        prefs.edit {
            it[SUBTITLE_SIZE] = style.size.name
            it[SUBTITLE_BOX] = style.box
            it[SUBTITLE_BOX_LEVEL] = style.boxLevel.name
            it[SUBTITLE_POSITION] = style.position.name
            it[SUBTITLE_COLOUR] = style.colour.name
            it[SUBTITLE_EDGE] = style.edge.name
            it[SUBTITLE_FACE] = style.face.name
            it[SUBTITLE_BOLD] = style.bold
            // The fine values (WP-29): stored only while they are set, so the preset names above stay the whole story otherwise.
            if (style.sizePercent > 0) it[SUBTITLE_SIZE_PERCENT] = style.sizePercent.toLong() else it.remove(SUBTITLE_SIZE_PERCENT)
            if (style.positionPercent >= 0) it[SUBTITLE_POSITION_PERCENT] = style.positionPercent.toLong() else it.remove(SUBTITLE_POSITION_PERCENT)
            if (style.customColour != 0) it[SUBTITLE_COLOUR_RGB] = SubtitleStyle.storedColour(style.customColour) else it.remove(SUBTITLE_COLOUR_RGB)
            // The opacity sliders (T15): the step names above stay the whole story until a figure between two steps is chosen.
            if (style.boxPercent >= 0) it[SUBTITLE_BOX_PERCENT] = style.boxPercent.toLong() else it.remove(SUBTITLE_BOX_PERCENT)
            if (style.edgePercent >= 0) it[SUBTITLE_EDGE_PERCENT] = style.edgePercent.toLong() else it.remove(SUBTITLE_EDGE_PERCENT)
        }
    }

    // ---- video decoder (Android) --------------------------------------------------------------

    val videoDecoder: Flow<VideoDecoder> = read { VideoDecoder.from(it[VIDEO_DECODER]) }

    suspend fun videoDecoderNow(): VideoDecoder = playerLaunchPrefs().videoDecoder

    suspend fun setVideoDecoder(decoder: VideoDecoder) {
        prefs.edit { it[VIDEO_DECODER] = decoder.name }
    }

    // ---- default player and engine (Android, PR4 and PR5) -------------------------------------

    /** The player a press on a video opens: TMPlayer's own unless the viewer chose otherwise. */
    val defaultPlayer: Flow<com.tmplayer.player.PlayerChoice> = read { com.tmplayer.player.PlayerChoice.parse(it[DEFAULT_PLAYER]) }

    suspend fun defaultPlayerNow(): com.tmplayer.player.PlayerChoice =
        com.tmplayer.player.PlayerChoice.parse(prefs.data.first()[DEFAULT_PLAYER])

    suspend fun setDefaultPlayer(choice: com.tmplayer.player.PlayerChoice) {
        prefs.edit {
            if (choice == com.tmplayer.player.PlayerChoice.TmPlayer) it.remove(DEFAULT_PLAYER) else it[DEFAULT_PLAYER] = choice.encode()
        }
    }

    /** Whether the one line that says where "Play in TMPlayer" is has been shown (this device only). */
    suspend fun externalHintSeenNow(): Boolean = hintSeenNow(HintIds.EXTERNAL)

    suspend fun markExternalHintSeen() = markHintSeen(HintIds.EXTERNAL)

    /**
     * The one-time hint registry (WP-68, this device only): every hint and device fact the hints need,
     * by id with a count. The three older flags (`player_hint_seen`, `tv_browse_hint_seen`,
     * `external_hint_seen`) still count as seen when set, so nobody meets them twice. See [HintRegistry].
     */
    val hintState: Flow<HintState> = read { hintStateOf(it) }

    /** The ids seen at least once. */
    val hintsSeen: Flow<Set<String>> = hintState.map { it.seenIds }.distinctUntilChanged()

    /** Whether every hint is off: the tour was skipped twice. */
    val hintsOff: Flow<Boolean> = hintState.map { it.hintsOff }.distinctUntilChanged()

    suspend fun hintSeenNow(id: String): Boolean = playerLaunchPrefs().hintSeen(id)

    suspend fun hintCount(id: String): Int = playerLaunchPrefs().hintCount(id)

    /** Marked as the hint appears, so it is said once even if the app is left mid-way. */
    suspend fun markHintSeen(id: String) {
        prefs.edit { it[HINTS_SEEN] = HintRegistry.encode(HintRegistry.raise(hintStateOf(it), id)) }
    }

    /** Counts [id] once more and returns the new count (a hint "the first 5 times"). */
    suspend fun bumpHint(id: String): Int {
        var count = 0
        prefs.edit {
            val next = HintRegistry.bump(hintStateOf(it), id)
            count = next.count(id)
            it[HINTS_SEEN] = HintRegistry.encode(next)
        }
        return count
    }

    /** The quick tour was turned down or skipped: counted, so two skips silence every hint, then done as [markTourDone]. */
    suspend fun markTourSkipped() {
        prefs.edit {
            it[HINTS_SEEN] = HintRegistry.encode(HintRegistry.bump(hintStateOf(it), HintIds.TOUR_SKIPPED))
            it[TOUR] = TOUR_DONE
        }
    }

    /** Automatic, ExoPlayer or VLC. Stored whatever this build can run; [com.tmplayer.player.EngineSelector] decides what it can honour. */
    val engineChoice: Flow<com.tmplayer.player.EngineChoice> = read { com.tmplayer.player.EngineChoice.from(it[PLAYER_ENGINE]) }

    suspend fun engineChoiceNow(): com.tmplayer.player.EngineChoice = playerLaunchPrefs().engineChoice

    suspend fun setEngineChoice(choice: com.tmplayer.player.EngineChoice) {
        prefs.edit {
            // The failure counts are since the viewer last chose ([com.tmplayer.player.EngineHistory]).
            if (com.tmplayer.player.EngineChoice.from(it[PLAYER_ENGINE]) != choice) it.remove(ENGINE_HISTORY)
            it[PLAYER_ENGINE] = choice.key
        }
    }

    /** Decoding failures of each engine on this device since the engine setting last changed. */
    suspend fun engineHistoryNow(): com.tmplayer.player.EngineHistory = playerLaunchPrefs().engineHistory

    /** Counts one decoding failure of [engine] on this device. */
    suspend fun noteEngineFailure(engine: PlayerEngine) {
        prefs.edit { it[ENGINE_HISTORY] = com.tmplayer.player.EngineHistory.decode(it[ENGINE_HISTORY]).failed(engine).encode() }
    }

    // ---- the player's engine sheet (T9): device facts, never synced, left out of backups -----

    /** The engine sheet's pick for the video [chatId]/[messageId], or null for none (garbage reads as none). */
    suspend fun enginePickNow(chatId: Long, messageId: Long): com.tmplayer.player.EnginePick? =
        playerLaunchPrefs().enginePick(chatId, messageId)

    /** This video's pick (the engine popover's on Android, the chip's on the desktop), null for Auto; the device's default is Settings'. */
    suspend fun setVideoEnginePick(chatId: Long, messageId: Long, pick: com.tmplayer.player.EnginePick?) {
        prefs.edit {
            it[ENGINE_PICKS] = com.tmplayer.player.EnginePicks.decode(it[ENGINE_PICKS]).with(ProgressKeys.of(chatId, messageId), pick).encode()
        }
    }

    /** Whether the lag offer was dismissed for this video: it stays quiet there. */
    suspend fun lagQuietNow(chatId: Long, messageId: Long): Boolean =
        playerLaunchPrefs().lagQuiet(chatId, messageId)

    suspend fun quietLag(chatId: Long, messageId: Long) {
        prefs.edit { it[LAG_QUIET] = com.tmplayer.player.VideoKeySet.decode(it[LAG_QUIET]).plus(ProgressKeys.of(chatId, messageId)).encode() }
    }

    /** The remedy ladder's memory per class ([RemedyMemory.decode]: anything unreadable is empty, stale entries dropped). */
    suspend fun remedyMemoryNow(today: Int): RemedyMemory = playerLaunchPrefs().remedyMemory(today)

    suspend fun setRemedyMemory(memory: RemedyMemory) {
        prefs.edit { it[REMEDY_MEMORY] = memory.encode() }
    }

    /** Switch to the other engine by itself when a decoder gives up (on), or only suggest it (off). */
    val switchEngineOnError: Flow<Boolean> = read { it[ENGINE_SWITCH_ON_ERROR] ?: true }

    suspend fun switchEngineOnErrorNow(): Boolean = playerLaunchPrefs().switchEngineOnError

    suspend fun setSwitchEngineOnError(value: Boolean) {
        prefs.edit { it[ENGINE_SWITCH_ON_ERROR] = value }
    }

    /**
     * "Suggest VLC when playback cannot keep up" (PR5): its switch was taken out of Settings by
     * U20, since nothing acted on it, and nothing writes it now. The name stays, read here, so a
     * backup that carries it restores cleanly and a player that comes to offer VLC can honour an
     * answer already given.
     */
    suspend fun suggestVlcNow(): Boolean = prefs.data.first()[SUGGEST_VLC] ?: true

    /** Frame-rate matching on a television (on by default; it still follows the TV's own setting). */
    val frameRateMatching: Flow<Boolean> = read { it[FRAME_RATE_MATCHING] ?: true }

    suspend fun frameRateMatchingNow(): Boolean = prefs.data.first()[FRAME_RATE_MATCHING] ?: true

    /**
     * Scan while holding, jump once when let go (WP-79): a held Left or Right over the bare picture
     * moves a scrub position and seeks once on release, instead of a live seek a few times a second.
     * Off unless chosen: nobody's habit changes, and the live ramp stays the default.
     */
    val scanThenJump: Flow<Boolean> = read { it[SCAN_THEN_JUMP] ?: false }

    /** Read before the player is built, like [frameRateMatchingNow]. */
    suspend fun scanThenJumpNow(): Boolean = playerLaunchPrefs().scanThenJump

    suspend fun setScanThenJump(value: Boolean) {
        prefs.edit { it[SCAN_THEN_JUMP] = value }
    }

    /**
     * Previous and Next on a television's player row, shown unless turned off. The remote's next and
     * previous keys and autoplay next do not depend on it.
     */
    val tvEpisodeButtons: Flow<Boolean> = read { it[TV_EPISODE_BUTTONS] ?: true }

    /** Read before the player is built, like [scanThenJumpNow]. */
    suspend fun tvEpisodeButtonsNow(): Boolean = playerLaunchPrefs().tvEpisodeButtons

    suspend fun setTvEpisodeButtons(value: Boolean) {
        prefs.edit { it[TV_EPISODE_BUTTONS] = value }
    }

    suspend fun setFrameRateMatching(value: Boolean) {
        prefs.edit { it[FRAME_RATE_MATCHING] = value }
    }

    val tunneledMode: Flow<com.tmplayer.player.TunneledMode> = read { com.tmplayer.player.TunneledMode.from(it[TUNNELED_PLAYBACK]) }

    suspend fun tunneledModeNow(): com.tmplayer.player.TunneledMode = playerLaunchPrefs().tunneledMode

    suspend fun setTunneledMode(mode: com.tmplayer.player.TunneledMode) {
        prefs.edit { it[TUNNELED_PLAYBACK] = mode.key }
    }

    /** HDR tone mapping (HX114); Automatic until chosen. Read as a video opens. */
    val pictureToneMapping: Flow<com.tmplayer.player.ToneMapChoice> = read { com.tmplayer.player.ToneMapChoice.from(it[PICTURE_TONE_MAPPING]) }

    suspend fun pictureToneMappingNow(): com.tmplayer.player.ToneMapChoice = playerLaunchPrefs().pictureToneMapping

    suspend fun setPictureToneMapping(choice: com.tmplayer.player.ToneMapChoice) {
        prefs.edit { it[PICTURE_TONE_MAPPING] = choice.key }
    }

    /** Video range (HX114); Automatic until chosen. Read as a video opens. */
    val pictureRange: Flow<com.tmplayer.player.RangeChoice> = read { com.tmplayer.player.RangeChoice.from(it[PICTURE_RANGE]) }

    suspend fun pictureRangeNow(): com.tmplayer.player.RangeChoice = playerLaunchPrefs().pictureRange

    suspend fun setPictureRange(choice: com.tmplayer.player.RangeChoice) {
        prefs.edit { it[PICTURE_RANGE] = choice.key }
    }

    /**
     * Audio passthrough (on by default, which is how every build before it played): a Dolby or DTS
     * track goes to the television or receiver as it is where the output says it takes it. Off
     * keeps every track plain PCM, decoded here. The player reads it as a video opens.
     */
    val audioPassthrough: Flow<Boolean> = read { it[AUDIO_PASSTHROUGH] ?: true }

    suspend fun audioPassthroughNow(): Boolean = playerLaunchPrefs().audioPassthrough

    suspend fun setAudioPassthrough(value: Boolean) {
        prefs.edit { it[AUDIO_PASSTHROUGH] = value }
    }

    /** The playback stats overlay (off). Stored now; the overlay itself comes later. */
    val playbackStats: Flow<Boolean> = read { it[PLAYBACK_STATS] ?: false }

    suspend fun playbackStatsNow(): Boolean = playerLaunchPrefs().playbackStats

    suspend fun setPlaybackStats(value: Boolean) {
        prefs.edit { it[PLAYBACK_STATS] = value }
    }

    /**
     * The offsets set for this file, kept beside its resume position.
     *
     * A key of its own rather than a field of the resume line: an offset is worth keeping for a video
     * watched less than a minute (that is exactly when a viewer fixes one), and the resume line is not
     * written until then.
     */
    suspend fun syncDelays(chatId: Long, messageId: Long): SyncDelays =
        playerLaunchPrefs().syncDelays(chatId, messageId)

    suspend fun setSyncDelays(chatId: Long, messageId: Long, delays: SyncDelays) {
        prefs.edit { prefs ->
            delays.encode()?.let { prefs[delayKey(chatId, messageId)] = it }
                ?: prefs.remove(delayKey(chatId, messageId))
        }
    }

    /** The sound delay every video without one of its own plays with, on this device; 0 for none. */
    val deviceAudioDelay: Flow<Long> = read { SyncDelays.audio(it[DEVICE_AUDIO_DELAY]) }

    suspend fun deviceAudioDelayNow(): Long = playerLaunchPrefs().deviceAudioDelayMs

    suspend fun setDeviceAudioDelay(ms: Long) {
        prefs.edit { prefs ->
            val held = SyncDelays.audio(ms)
            if (held == 0L) prefs.remove(DEVICE_AUDIO_DELAY) else prefs[DEVICE_AUDIO_DELAY] = held
        }
    }

    /** Which way up a player starts on a phone. */
    val videosOpen: Flow<com.tmplayer.player.VideosOpen> = read { com.tmplayer.player.VideosOpen.from(it[VIDEOS_OPEN]) }

    suspend fun setVideosOpen(value: com.tmplayer.player.VideosOpen) {
        prefs.edit { it[VIDEOS_OPEN] = value.name }
    }

    /**
     * The subtitle look this one video has of its own (WP-29 "This video only"), or null when it follows
     * the look of every video. This device only: a look chosen for one video on one screen is not worth
     * a sync line or a backup.
     */
    suspend fun videoSubtitleStyle(chatId: Long, messageId: Long): SubtitleStyle? =
        playerLaunchPrefs().videoSubtitleStyle(chatId, messageId)

    /** Keeps [style] for this video alone, or forgets it when [style] is null (back to the look of every video). */
    suspend fun setVideoSubtitleStyle(chatId: Long, messageId: Long, style: SubtitleStyle?) {
        prefs.edit {
            if (style == null) it.remove(videoSubtitleKey(chatId, messageId))
            else it[videoSubtitleKey(chatId, messageId)] = SubtitleStyle.encode(style)
        }
    }

    // ---- tracks, per series -----------------------------------------------------------------

    /**
     * The audio track and the subtitles this series was last watched with.
     *
     * Per series rather than per file, because the choice belongs to the show and the file id
     * changes with every episode. Per series rather than app-wide, because the answer differs
     * between shows: subtitles on for one, off for another, and neither should overwrite the other.
     *
     * A video that is not part of a series is keyed by its own name, so this is a no-op for it.
     */
    suspend fun trackChoice(series: String): TrackChoice =
        playerLaunchPrefs().trackChoice(series)

    suspend fun setTrackChoice(series: String, choice: TrackChoice) {
        val key = seriesKey(series)
        prefs.edit { prefs ->
            choice.audioLanguage?.let { prefs[audioKey(key)] = it } ?: prefs.remove(audioKey(key))
            choice.textLanguage?.let { prefs[textKey(key)] = it } ?: prefs.remove(textKey(key))
            prefs[subtitlesKey(key)] = choice.subtitlesOn
            // The name as the player had it, so Settings can list the series by it. Not for a
            // memory that says nothing: that one is not listed.
            if (choice.empty) prefs.remove(seriesNameKey(key)) else prefs[seriesNameKey(key)] = series.trim().take(120)
        }
    }

    /** Every series with remembered sound or subtitles, by name. See [LearntLanguages]. */
    val learntLanguages: Flow<List<LearntSeries>> = read { prefs ->
        LearntLanguages.from(prefs.asMap().mapKeys { it.key.name })
    }

    /** Forgets what one series was watched with; its next episode opens with the usual languages. */
    suspend fun forgetLearntLanguages(key: String) {
        prefs.edit { prefs ->
            LearntLanguages.keysOf(key).forEach { name ->
                prefs.asMap().keys.firstOrNull { it.name == name }?.let { prefs.remove(it) }
            }
        }
    }

    /** [forgetLearntLanguages] for every series at once. */
    suspend fun forgetAllLearntLanguages() {
        prefs.edit { prefs ->
            val prefixes = listOf(LearntLanguages.AUDIO, LearntLanguages.TEXT, LearntLanguages.SUBS, LearntLanguages.NAME)
            prefs.asMap().keys.filter { key -> prefixes.any { key.name.startsWith(it) } }.forEach { prefs.remove(it) }
        }
    }

    // ---- speed, per series, chat and topic ---------------------------------------------------

    /**
     * The speed a video opens at: [fileSpeed], its own from its resume point, else the one kept for
     * its series or course, else for its chat or topic, else 1x. See [SpeedMemory].
     */
    suspend fun openingSpeed(fileSpeed: Float?, scopes: SpeedMemory.Scopes): Float =
        playerLaunchPrefs().openingSpeed(fileSpeed, scopes)

    /**
     * Remembers [value] for the narrowest place the video belongs to. 1x forgets it there and in the
     * chat or topic underneath, so the next video of the same kind opens at 1x as well.
     */
    suspend fun rememberSpeed(scopes: SpeedMemory.Scopes, value: Float) {
        val keep = SpeedMemory.toKeep(value)
        prefs.edit { prefs ->
            if (keep == null) {
                scopes.all.forEach { prefs.remove(speedKey(it)) }
            } else {
                scopes.target?.let { prefs[speedKey(it)] = keep }
            }
        }
    }

    // ---- tracks, app-wide -------------------------------------------------------------------

    /**
     * The languages a video opens with when neither its own saved tracks nor its series say
     * otherwise. Read once when a video opens, so a change applies from the next one.
     */
    val trackPreferences: Flow<TrackPreferences> = read(::trackPreferencesOf)

    suspend fun trackPreferencesNow(): TrackPreferences = playerLaunchPrefs().trackPreferences

    suspend fun setTrackPreferences(value: TrackPreferences) {
        prefs.edit {
            // The ordered lists are the codes joined with a comma; a list of one is the single code it always was.
            value.audioStored.ifEmpty { null }?.let { text -> it[PREFERRED_AUDIO] = text } ?: it.remove(PREFERRED_AUDIO)
            value.subtitleStored.ifEmpty { null }?.let { text -> it[PREFERRED_SUBTITLE] = text } ?: it.remove(PREFERRED_SUBTITLE)
            it[SUBTITLE_MODE] = value.mode.key
        }
    }

    // ---- size filter ------------------------------------------------------------------------

    /**
     * The smallest video a chat lists ([SizeFilter.effectiveMin]): 50 MB unless the viewer chose
     * another (0 is "Any size"). Nothing stored, or a stored 400 MB, the old implicit default, reads
     * as 50 MB.
     */
    val minSizeBytes: Flow<Long> =
        read { SizeFilter.readMin(it[MIN_SIZE]) }

    val maxSizeBytes: Flow<Long> =
        read { SizeFilter.effectiveMax(it[MAX_SIZE]) }

    /**
     * The "Hide small clips" switch (Sort sheet, Settings): on stores [SizeFilter.CLIP_MIN] (a floor at
     * or above it is kept), off stores 0, "Any size". Refused, with the plain sentence in the
     * result, when the floor would not be below the largest video shown; nothing is written then.
     */
    suspend fun setHideSmallClips(on: Boolean): SizeFilter.SizeCheck {
        var result = SizeFilter.SizeCheck(null, null)
        prefs.edit { prefs ->
            val floor = SizeFilter.clipSwitchFloor(prefs[MIN_SIZE], on)
            result = SizeFilter.checkMin(floor, SizeFilter.effectiveMax(prefs[MAX_SIZE]))
            if (!result.accepted) return@edit
            val stored = result.stored
            if (stored != null) prefs[MIN_SIZE] = stored else prefs.remove(MIN_SIZE)
        }
        return result
    }

    /**
     * Settings' "Smallest video shown": [value] bytes, 0 for "Any size". Garbage clamps and a value
     * not below the largest video shown is refused (the result says so and nothing is written).
     */
    suspend fun setMinSizeBytes(value: Long): SizeFilter.SizeCheck {
        var result = SizeFilter.SizeCheck(null, null)
        prefs.edit { prefs ->
            result = SizeFilter.checkMin(value, SizeFilter.effectiveMax(prefs[MAX_SIZE]))
            if (!result.accepted) return@edit
            val stored = result.stored
            if (stored != null) prefs[MIN_SIZE] = stored else prefs.remove(MIN_SIZE)
        }
        return result
    }

    /**
     * Settings' "Largest video shown": [value] bytes, 0 or the top for "No limit". A value not above
     * the smallest video shown is refused (the result says so and nothing is written).
     */
    suspend fun setMaxSizeBytes(value: Long): SizeFilter.SizeCheck {
        var result = SizeFilter.SizeCheck(null, null)
        prefs.edit { prefs ->
            result = SizeFilter.checkMax(value, SizeFilter.effectiveMin(prefs[MIN_SIZE]))
            if (!result.accepted) return@edit
            val stored = result.stored
            if (stored != null) prefs[MAX_SIZE] = stored else prefs.remove(MAX_SIZE)
        }
        return result
    }

    /** Reset on the Sort sheet's custom limits line: both stored bounds go: 50 MB and No limit again. */
    suspend fun resetSizeLimits() {
        prefs.edit { prefs ->
            prefs.remove(MIN_SIZE)
            prefs.remove(MAX_SIZE)
        }
    }

    // ---- cold start -------------------------------------------------------------------------

    /**
     * The chat list as it was at the end of the last sync, for the first frame of the next launch.
     *
     * Read straight off disk rather than as a flow: it is wanted once, before anything else has
     * happened, and a flow that has not emitted yet would hand back an empty list.
     */
    suspend fun cachedChatSnapshot(): List<ChatSummary> =
        ChatSnapshot.decode(prefs.data.first()[CHAT_SNAPSHOT])

    suspend fun saveChatSnapshot(chats: List<ChatSummary>) {
        val encoded = ChatSnapshot.encode(chats)
        prefs.edit { prefs ->
            // Written only when it has actually changed: this runs after every sync, and the whole
            // preference file is rewritten and fsynced per edit.
            if (prefs[CHAT_SNAPSHOT] != encoded) prefs[CHAT_SNAPSHOT] = encoded
        }
    }

    /**
     * The account header as it was last seen, so a cold start does not open on "Your account"
     * and a grey circle while TDLib gets its database up.
     *
     * The photo file id is deliberately not written down: a TDLib file id belongs to the session
     * that issued it, and a remembered one would point at nothing after a restart. The blurred
     * mini thumbnail is a couple of hundred bytes and carries the face until the real picture
     * arrives from TDLib's cache, which is the same bargain the chat snapshot makes.
     *
     * Encoded as `username|base64(mini)|name`, the name last because it is the only field that
     * can contain the separator.
     */
    suspend fun cachedAccountSnapshot(): Account? {
        val encoded = prefs.data.first()[ACCOUNT_SNAPSHOT] ?: return null
        val parts = encoded.split("|", limit = 3)
        if (parts.size != 3 || parts[2].isBlank()) return null
        val mini = parts[1].takeIf { it.isNotBlank() }?.let {
            runCatching { java.util.Base64.getDecoder().decode(it) }.getOrNull()
        }
        return Account(
            name = parts[2],
            username = parts[0],
            miniThumbnail = mini,
            photoFileId = 0,
        )
    }

    suspend fun saveAccountSnapshot(account: Account) {
        val mini = account.miniThumbnail
            ?.let { java.util.Base64.getEncoder().encodeToString(it) }
            .orEmpty()
        val encoded = "${account.username}|$mini|${account.name.replace('|', ' ')}"
        prefs.edit { prefs ->
            if (prefs[ACCOUNT_SNAPSHOT] != encoded) prefs[ACCOUNT_SNAPSHOT] = encoded
        }
    }

    /** For sign-out: the next person to open the app must not be greeted as the last one. */
    suspend fun clearColdStartSnapshots() {
        prefs.edit { prefs ->
            prefs.remove(CHAT_SNAPSHOT)
            prefs.remove(ACCOUNT_SNAPSHOT)
        }
    }

    // ---- recent searches --------------------------------------------------------------------

    /**
     * What was searched for lately, newest first, at most [RecentSearches.LIMIT]. One list for
     * every search box: a chat's own and the search across every chat. A viewer looking for a show
     * looks for it wherever it was posted.
     */
    val recentSearches: Flow<List<String>> = read { RecentSearches.decode(it[RECENT_SEARCHES]) }

    /** Whether searches are kept at all. */
    val rememberSearches: Flow<Boolean> = read { it[REMEMBER_SEARCHES] ?: true }

    /**
     * The search page's filters as this device last left them (SRCH): a filter is a choice about
     * how this screen is used, so it stays on the device and the page shows a Clear filters chip
     * whenever one is on, so it never hides results unseen.
     */
    val searchFilters: Flow<SearchFilters> = read { SearchFilters.decode(it[SEARCH_FILTERS]) }

    suspend fun setSearchFilters(filters: SearchFilters) {
        prefs.edit { if (filters.isDefault) it.remove(SEARCH_FILTERS) else it[SEARCH_FILTERS] = filters.encode() }
    }

    /** Turning it off forgets what is kept, which is what somebody switching it off wants. */
    suspend fun setRememberSearches(value: Boolean) {
        prefs.edit {
            it[REMEMBER_SEARCHES] = value
            if (!value) it.remove(RECENT_SEARCHES)
        }
    }

    suspend fun addRecentSearch(query: String) {
        prefs.edit { prefs ->
            if (prefs[REMEMBER_SEARCHES] == false) return@edit
            val before = RecentSearches.decode(prefs[RECENT_SEARCHES])
            val after = RecentSearches.add(before, query)
            if (after != before) prefs[RECENT_SEARCHES] = RecentSearches.encode(after)
        }
    }

    suspend fun removeRecentSearch(query: String) {
        prefs.edit { prefs ->
            val after = RecentSearches.remove(RecentSearches.decode(prefs[RECENT_SEARCHES]), query)
            if (after.isEmpty()) prefs.remove(RECENT_SEARCHES) else prefs[RECENT_SEARCHES] = RecentSearches.encode(after)
        }
    }

    /** Puts back a list Clear all took, for its Undo, under any search made since. */
    suspend fun restoreRecentSearches(searches: List<String>) {
        prefs.edit { it[RECENT_SEARCHES] = RecentSearches.encode(RecentSearches.restore(searches, RecentSearches.decode(it[RECENT_SEARCHES]))) }
    }

    suspend fun clearRecentSearches() {
        prefs.edit { it.remove(RECENT_SEARCHES) }
    }

    // ---- card layout ------------------------------------------------------------------------

    // ---- the chips over Chats and History -----------------------------------------------------

    /** The Chats list's order, `ChatSort` by name: Telegram's recency or by title. */
    val chatSort: Flow<String?> = read { it[CHAT_SORT] }

    suspend fun setChatSort(name: String) {
        prefs.edit { it[CHAT_SORT] = name }
    }

    // ---- "Only my folders", retired ----------------------------------------------------------

    /**
     * Whether "Only my folders" was on, read and forgotten in one write. The option hid Chats and
     * Saved Messages so the sidebar listed the account's Telegram folders; the Chats page now
     * carries Telegram's own folder tabs as chips, so somebody who had it on is shown their first
     * folder's chip once, and nothing is hidden. Called once the folders are known.
     */
    suspend fun takeOnlyFolders(): Boolean {
        var was = false
        prefs.edit { prefs ->
            was = prefs[HIDE_DEFAULT_GROUPS] == true
            prefs.remove(HIDE_DEFAULT_GROUPS)
        }
        return was
    }

    /** The retired option as an older version stored it, for the migration's test. */
    internal suspend fun storeOnlyFoldersForTest(on: Boolean) {
        prefs.edit { it[HIDE_DEFAULT_GROUPS] = on }
    }

    // ---- the app lock and the kids lock (CP57) ------------------------------------------------

    /** Everything the lock rows in Settings show, in one read. */
    val appLock: Flow<AppLockSettings> = read { prefs ->
        val pinSet = prefs[APP_PIN] != null
        AppLockSettings(
            pinSet = pinSet,
            onOpen = pinSet && prefs[LOCK_ON_OPEN] == true,
            kids = KidsLock.inForce(prefs[KIDS_LOCK] == true, pinSet),
            kidsChats = kidsChatsOf(prefs),
            standIn = prefs[APP_PIN] == UNREAD_PIN,
            chatsTab = ChatsTab.effective(ChatsTab.of(prefs[CHATS_TAB]), pinSet),
        )
    }

    /**
     * Whether a fingerprint or face may open the app lock's pad (WP-41), off until it is switched on.
     * True only with a PIN set and the lock asking when the app opens: without either there is no
     * pad for it to open. It never reaches Settings, signing out, a profile's PIN or the kids lock.
     */
    val appLockBiometric: Flow<Boolean> = read { prefs ->
        prefs[APP_PIN] != null && prefs[LOCK_ON_OPEN] == true && prefs[LOCK_BIOMETRIC] == true
    }

    /** The biometric switch (this device's: the sensor is, and a backup never carries it). */
    suspend fun setAppLockBiometric(on: Boolean) {
        prefs.edit { it[LOCK_BIOMETRIC] = on }
    }

    /**
     * The chats the kids lock allows, or null while it is off: what [ChatGate] follows and every
     * list of chats is filtered by.
     */
    override val kidsAllowedChats: Flow<Set<Long>?> = read(::allowedChatsOf)

    /** Whether a PIN is set, now. */
    suspend fun pinSetNow(): Boolean = prefs.data.first()[APP_PIN] != null

    /** The wrong guesses so far and any wait they earned, now. */
    suspend fun pinAttemptsNow(now: Long = PinClock.now()): PinAttempts = attemptsOf(prefs.data.first(), now)

    /** The Telegram account that was open when the PIN was set, 0 when that was not recorded. */
    suspend fun pinAccountNow(): Long = prefs.data.first()[APP_PIN_ACCOUNT] ?: 0L

    /**
     * Sets (or changes) the PIN, and forgets any wrong guesses made against the old one. [account]
     * is remembered as the lock's owner ([AccountRules.ownsAppLock]).
     */
    suspend fun setPin(pin: String, account: Long = AccountSwitcher.current()?.profiles?.value?.active?.telegramId ?: 0L) {
        // Twenty thousand rounds: off the caller, which is often the UI thread.
        val line = kotlinx.coroutines.withContext(Dispatchers.Default) { PinHash.hash(pin) }
        val updated = prefs.edit {
            it[APP_PIN] = line
            if (account != 0L) it[APP_PIN_ACCOUNT] = account else it.remove(APP_PIN_ACCOUNT)
            it.remove(PIN_FAILURES)
            it.remove(PIN_WAIT_LEFT)
            it.remove(PIN_WAIT_STAMP)
        }
        notifyLaunchFlags(updated)
    }

    /**
     * Removes the PIN, and with it everything the PIN guards: the lock on opening, the kids lock
     * and a Chats tab that asks. The chosen chats are kept, so setting a PIN and the lock again
     * starts from them; a hidden Chats tab stays hidden.
     */
    suspend fun removePin() {
        val updated = prefs.edit {
            it.remove(APP_PIN)
            it.remove(APP_PIN_ACCOUNT)
            it.remove(PIN_FAILURES)
            it.remove(PIN_WAIT_LEFT)
            it.remove(PIN_WAIT_STAMP)
            it.remove(LOCK_ON_OPEN)
            it.remove(LOCK_BIOMETRIC)
            it.remove(KIDS_LOCK)
            if (ChatsTab.of(it[CHATS_TAB]) == ChatsTab.Pin) it.remove(CHATS_TAB)
        }
        notifyLaunchFlags(updated)
    }

    /**
     * Checks [pin] against the stored one at [PinClock] time [now], counting a wrong one and refusing
     * to look at all while an earlier run of wrong ones is still waiting out its [PinBackoff].
     * The verdict and the count are written in one edit, so two pads cannot both get a free try.
     */
    suspend fun checkPin(pin: String, now: Long = PinClock.now()): PinCheck {
        // Stays wrong when the edit never ran (the file could not be read): the pad opens on NoPin.
        var verdict: PinCheck = PinCheck.Wrong(PinAttempts())
        prefs.edit { prefs ->
            val stored = prefs[APP_PIN]
            if (stored == null) {
                verdict = PinCheck.NoPin
                return@edit
            }
            val attempts = attemptsOf(prefs, now)
            val wait = attempts.waitMs(now)
            verdict = when {
                wait > 0 -> PinCheck.Waiting(wait)
                PinHash.verify(pin, stored) -> {
                    prefs.remove(PIN_FAILURES)
                    prefs.remove(PIN_WAIT_LEFT)
                    prefs.remove(PIN_WAIT_STAMP)
                    PinCheck.Right
                }
                else -> {
                    val next = attempts.failed(now)
                    prefs[PIN_FAILURES] = next.failures.toLong()
                    prefs[PIN_WAIT_LEFT] = next.waitMs(now)
                    prefs[PIN_WAIT_STAMP] = now
                    PinCheck.Wrong(next)
                }
            }
        }
        return verdict
    }

    /** "Ask when the app opens". Ignored without a PIN. */
    suspend fun setLockOnOpen(on: Boolean) {
        val updated = prefs.edit {
            it[LOCK_ON_OPEN] = on
            // A fingerprint only opens the pad that asks when the app opens: with that off it goes too.
            if (!on) it.remove(LOCK_BIOMETRIC)
        }
        notifyLaunchFlags(updated)
    }

    /** The kids lock's switch. Ignored without a PIN ([KidsLock.inForce]). */
    /** The Chats tab's choice; [ChatsTab.Shown] keeps nothing. Read it as [appLock] has it. */
    suspend fun setChatsTab(tab: ChatsTab) {
        prefs.edit {
            val kept = tab.stored
            if (kept == null) it.remove(CHATS_TAB) else it[CHATS_TAB] = kept
        }
    }

    suspend fun setKidsLock(on: Boolean) {
        val updated = prefs.edit { it[KIDS_LOCK] = on }
        notifyLaunchFlags(updated)
    }

    /** The chats the kids lock allows, as stored, whether or not the lock is on. */
    suspend fun kidsChatsNow(): Set<Long> = kidsChatsOf(prefs.data.first())

    /** Where a chat's id is chosen: each is carried, and remembered, on its own. */
    private enum class UpgradeTarget(val mark: String) { Added("added"), LeftOut("out"), Kids("kids"), Favorites("fav"), Chat("chat"), Rows("rows") }

    private fun upgradesDone(prefs: Preferences, target: UpgradeTarget): Map<Long, Long> =
        if (target == UpgradeTarget.Rows) {
            ChatUpgrades.decode(prefs[CHAT_UPGRADE_ROWS].orEmpty())
        } else {
            val head = "${target.mark}:"
            ChatUpgrades.decode(prefs[CHAT_UPGRADES].orEmpty().filter { it.startsWith(head) }.mapTo(HashSet()) { it.removePrefix(head) })
        }

    private fun setUpgradesDone(prefs: MutablePreferences, target: UpgradeTarget, done: Map<Long, Long>) {
        if (target == UpgradeTarget.Rows) {
            prefs[CHAT_UPGRADE_ROWS] = ChatUpgrades.encode(done)
        } else {
            val head = "${target.mark}:"
            val others = prefs[CHAT_UPGRADES].orEmpty().filterNot { it.startsWith(head) }
            prefs[CHAT_UPGRADES] = (others + ChatUpgrades.encode(done).map { head + it }).toSet()
        }
    }

    private fun holdsChat(prefs: Preferences, target: UpgradeTarget, id: Long): Boolean = when (target) {
        UpgradeTarget.Added -> AddedChats.decode(prefs[ADDED_CHATS]).any { it.id == id }
        UpgradeTarget.LeftOut -> AddedFolders.decode(prefs[ADDED_FOLDERS]).any { id in it.leftOut }
        UpgradeTarget.Kids -> id.toString() in prefs[KIDS_CHATS].orEmpty()
        UpgradeTarget.Favorites -> id.toString() in prefs[FAVORITES].orEmpty()
        UpgradeTarget.Chat ->
            prefs[LAST_CHAT] == id || listOf(videoSortKey(id), videoFilterKey(id), videoFacetsKey(id)).any { prefs[it] != null }
        UpgradeTarget.Rows ->
            HomeOrder.chatKey(id).let { it in HomeOrder.parse(prefs[HOME_CHANNELS_ORDER]) || it in HomeOrder.parse(prefs[HOME_CHANNELS_OFF]) }
    }

    private fun carry(prefs: MutablePreferences, target: UpgradeTarget, links: Map<Long, Long>) {
        when (target) {
            UpgradeTarget.Added ->
                prefs[ADDED_CHATS]?.let { prefs[ADDED_CHATS] = AddedChats.encode(ChatUpgrades.chats(AddedChats.decode(it), links)) }
            // A group taken out of a followed folder stays out under its new id.
            UpgradeTarget.LeftOut -> prefs[ADDED_FOLDERS]?.let { stored ->
                writeFolders(prefs, AddedFolders.decode(stored).map { folder ->
                    folder.copy(leftOut = folder.leftOut + links.filterKeys { it in folder.leftOut }.values)
                })
            }
            UpgradeTarget.Kids -> prefs[KIDS_CHATS]?.let { prefs[KIDS_CHATS] = ChatUpgrades.ids(it, links) }
            UpgradeTarget.Favorites -> prefs[FAVORITES]?.let { prefs[FAVORITES] = ChatUpgrades.ids(it, links) }
            UpgradeTarget.Chat -> for ((old, new) in links) {
                if (prefs[LAST_CHAT] == old) prefs[LAST_CHAT] = new
                for (key in listOf(::videoSortKey, ::videoFilterKey, ::videoFacetsKey)) {
                    prefs[key(old)]?.let { if (prefs[key(new)] == null) prefs[key(new)] = it }
                }
            }
            UpgradeTarget.Rows -> for (rows in listOf(HOME_CHANNELS_ORDER, HOME_CHANNELS_OFF)) {
                prefs[rows]?.let { prefs[rows] = HomeOrder.encode(ChatUpgrades.rowKeys(HomeOrder.parse(it), links)) }
            }
        }
    }

    /** What an upgrade is carried into: a change brings [followUpgrades] back, for an old id that arrived or a write that failed. */
    override val upgradeTriggers: Flow<Any?> = read { prefs ->
        listOf(
            prefs[ADDED_CHATS], prefs[ADDED_FOLDERS], prefs[KIDS_CHATS], prefs[FAVORITES],
            prefs[HOME_CHANNELS_ORDER], prefs[HOME_CHANNELS_OFF],
        )
    }.distinctUntilChanged()

    /**
     * Carries what was chosen for each upgraded group to its supergroup ([ChatUpgrades]): the added
     * chats and those left out of followed folders, the kids lock's allowed chats, favourites, My
     * channels, the chat opened last and the chat's own sort and filters. One edit. The old entries
     * stay. A link is marked only where the old id was found and carried, so one that arrives later
     * (an older device's choice, a backup) is still carried, and a removal after that is the
     * viewer's. The choice's own time is left alone, as nobody chose anything now.
     */
    override suspend fun followUpgrades(links: Map<Long, Long>) {
        prefs.edit { prefs ->
            for (target in UpgradeTarget.entries) {
                val done = upgradesDone(prefs, target)
                val found = links.filter { (old, _) -> old !in done && holdsChat(prefs, target, old) }
                if (found.isEmpty()) continue
                carry(prefs, target, found)
                setUpgradesDone(prefs, target, done + found)
            }
        }
    }

    /** The chats the kids lock allows, replacing the last choice whole. */
    suspend fun setKidsChats(chats: Set<Long>) {
        prefs.edit { keepKidsChats(it, chats) }
    }

    /** [add] allowed and [remove] taken out of the list as the store has it, not as a screen last saw it. */
    suspend fun editKidsChats(add: Set<Long> = emptySet(), remove: Set<Long> = emptySet()) {
        prefs.edit { keepKidsChats(it, kidsChatsOf(it) + add - remove) }
    }

    private fun keepKidsChats(prefs: MutablePreferences, chats: Set<Long>) {
        prefs[KIDS_CHATS] = chats.map(Long::toString).toSet()
        // A parent who saw both chats and allowed this set has answered for them: nothing is added later.
        val answered = ChatUpgrades.seen.value.filter { (old, new) -> old in chats || new in chats }
        if (answered.isNotEmpty()) setUpgradesDone(prefs, UpgradeTarget.Kids, upgradesDone(prefs, UpgradeTarget.Kids) + answered)
    }

    /**
     * Forgets the PIN and both locks, chosen chats included. Called when a sign in screen is up:
     * an account signed out from another device (Telegram's Devices list, the way back from a
     * forgotten PIN) never passes through this app's own sign out, which clears them anyway.
     *
     * [onlyStandIn]: with other profiles on the device, only a lock that stands in for a damaged or
     * unread file goes, whose PIN opens nothing. A file that could not be read stays as it is, so
     * its own locks are back once it can be.
     */
    suspend fun clearAppLock(onlyStandIn: Boolean = false) {
        if (onlyStandIn) {
            val now = prefs.data.first()
            if (now[APP_PIN] != UNREAD_PIN) return
            if (now[SETTINGS_UNREAD] == true) {
                val store = (prefs as? AccountScopedDataStore)?.delegate ?: prefs
                (store as? SafeDataStore)?.forgetLocks()
            }
        }
        val updated = prefs.edit {
            if (onlyStandIn && it[APP_PIN] != UNREAD_PIN) return@edit
            it.remove(APP_PIN)
            it.remove(APP_PIN_ACCOUNT)
            it.remove(PIN_FAILURES)
            it.remove(PIN_WAIT_LEFT)
            it.remove(PIN_WAIT_STAMP)
            it.remove(LOCK_ON_OPEN)
            it.remove(LOCK_BIOMETRIC)
            it.remove(KIDS_LOCK)
            it.remove(KIDS_CHATS)
            if (ChatsTab.of(it[CHATS_TAB]) == ChatsTab.Pin) it.remove(CHATS_TAB)
        }
        notifyLaunchFlags(updated)
    }

    /**
     * The short setup after signing in (CP67): library, posters and storage, one choice a step.
     * Armed by a sign in screen ([armSetup]), so an install that was already signed in when this
     * arrived, and had gone through the old tour, is never walked through it; a fresh sign in,
     * including one after signing out, is. True while it waits to be shown or is on screen.
     */
    val setupPending: Flow<Boolean> = read { it[SETUP] == SETUP_PENDING || it[SETUP] == SETUP_REPLAY || it[SETUP] == SETUP_CARD }

    /**
     * The first run's chats step is over and its last page, the sponsor card, is what is left
     * ([finishChatsStep], [SetupFlow.Next.Card]). Still [setupPending], so nothing else of the shell
     * shows while it is up; [markSetupDone] ends it, shown or skipped.
     */
    val setupCard: Flow<Boolean> = read { it[SETUP] == SETUP_CARD }

    /**
     * The setup is on screen because Settings ran it again ([replaySetup]) rather than because of
     * a sign in: the one question is asked again as the ordinary picker, with the chosen chats
     * ticked and a Back, and ends when it is closed.
     */
    val setupReplay: Flow<Boolean> = read { it[SETUP] == SETUP_REPLAY }

    /**
     * An account is signed in on this device. Kept until Sign out clears the preferences, so a
     * sign in screen that finds it set follows a session that ended elsewhere (HX23).
     */
    suspend fun markSignedIn() {
        if (prefs.data.first()[SIGNED_IN] == true) return
        prefs.edit { it[SIGNED_IN] = true }
    }

    /** Whether [markSignedIn] was set and not yet cleared by Sign out or [forgetSignedIn]. */
    suspend fun wasSignedIn(): Boolean = prefs.data.first()[SIGNED_IN] == true

    /** [wasSignedIn] as it changes, for the intro (UR-10), which must never show to a signed in viewer. */
    val signedInMark: Flow<Boolean> = read { it[SIGNED_IN] == true }

    /** The session that ended elsewhere has been dealt with. */
    suspend fun forgetSignedIn() {
        prefs.edit { it.remove(SIGNED_IN) }
    }

    /**
     * The intro carousel was finished on this device ([com.tmplayer.data.IntroRules]). The device's,
     * not an account's: kept by Sign out and by adding an account, so neither shows it again.
     */
    val introSeen: Flow<Boolean> = read { it[INTRO_SEEN] == true }

    suspend fun markIntroSeen() {
        prefs.edit { it[INTRO_SEEN] = true }
    }

    /**
     * A sign in screen is up: the setup comes once the account is in. The first sign in screen of
     * a fresh install (nothing about setup, signing in or Low storage mode stored yet) also turns
     * [lowStorageMode] on, so a new install starts with it on, and marks the phone's "your account
     * moved" hint seen (it never had the gear); an install that is updated never reaches this, and a
     * stored answer either way is left alone.
     *
     * [tvDarkByDefault] (a television's caller, WP-73): the same fresh install also starts in
     * [ThemeChoice.Dark], as every major television app does, when no theme is stored. Only here:
     * this is the one place that knows the install is new, so an install that is updated, a sign in
     * again and a replay of the setup never change a look somebody has, even one that was never
     * written (it keeps the system's). A backup restored later writes its own theme over it.
     */
    suspend fun armSetup(tvDarkByDefault: Boolean = false) {
        prefs.edit {
            val fresh = it[SETUP] == null && it[SIGNED_IN] != true && it[LOW_STORAGE_MODE] == null
            if (fresh) it[LOW_STORAGE_MODE] = true
            if (fresh && it[THEME_CHOICE] == null) it[THEME_CHOICE] = ThemeChoice.Dark.name
            // A fresh install never had the gear: the hint that says where it went is not for it (WP-103).
            if (fresh) it[HINTS_SEEN] = HintRegistry.encode(HintRegistry.raise(hintStateOf(it), HintIds.NAV_ACCOUNT_MOVED))
            // Nor is New releases a new row to it.
            if (fresh) it[HINTS_SEEN] = HintRegistry.encode(HintRegistry.raise(hintStateOf(it), HintIds.RELEASES_ROW, HintIds.RELEASES_ROW_STARTS))
            if (it[SETUP] != SETUP_PENDING) it[SETUP] = SETUP_PENDING
        }
    }

    /**
     * Finished, or skipped: not shown again until the next sign in or [replaySetup]. The quick
     * tour is no longer part of the setup: unless it was already done, it is left (or put back)
     * at [TourState.Never], so the shell offers it once on its own after the setup and the
     * mandatory chat choice. A tour already taken or turned down stays done.
     */
    suspend fun markSetupDone() {
        prefs.edit {
            // A first run (not a replay from Settings) keeps the sponsor flow's first ask off the first
            // days: no ask before day [SponsorPrompt.SETUP_FIRST_ASK_DAY] of use.
            if (it[SETUP] == SETUP_PENDING || it[SETUP] == SETUP_CARD) {
                val first = SponsorPrompt.firstAskAt(System.currentTimeMillis())
                if ((it[SUPPORT_ARMED_AT] ?: 0L) < first) it[SUPPORT_ARMED_AT] = first
            }
            it[SETUP] = SETUP_DONE
            if (it[TOUR] != TOUR_DONE) it.remove(TOUR)
        }
    }

    /**
     * The chats step ends: the answer is stored already, or, with [allChats] (a first run,
     * [SetupFlow.Next.UseAll]), the All chats switch is turned on in this same write. Only while nothing
     * is answered: a stored pick, or All chats already chosen, is never overwritten, and anything
     * unreadable in the mode counts as unanswered. The picks kept beside the switch are left alone, so
     * switching it off in Settings brings them back.
     *
     * A first run goes on to the sponsor card ([setupCard]), which ends the setup with [markSetupDone];
     * a replay from Settings is simply done. Anything else (the card already up, a setup that is not
     * armed, one that is done) is left as it is, so a late call changes nothing.
     */
    suspend fun finishChatsStep(allChats: Boolean = false) {
        prefs.edit {
            when (it[SETUP]) {
                SETUP_PENDING -> {
                    if (allChats) allChatsIfUnanswered(it)
                    it[SETUP] = SETUP_CARD
                }
                SETUP_REPLAY -> {
                    it[SETUP] = SETUP_DONE
                    if (it[TOUR] != TOUR_DONE) it.remove(TOUR)
                }
                else -> {}
            }
        }
    }

    /** Inside an edit: All chats on while nothing is answered; anything unreadable in the mode counts as unanswered. */
    private fun allChatsIfUnanswered(prefs: MutablePreferences) {
        if (AddedChats.modeOf(prefs[ADDED_CHATS_MODE]) == AddedMode.Unanswered) prefs[ADDED_CHATS_MODE] = AddedChats.MODE_ALL
    }

    /** Settings' "Run the setup again": the one question, asked again as the ordinary picker. */
    suspend fun replaySetup() {
        prefs.edit { it[SETUP] = SETUP_REPLAY }
    }

    /**
     * The quick tour (CP69): [TourState.Never] until it has been shown or offered, [TourState.Pending]
     * while it waits to be shown on its own, [TourState.Done] after. A fresh sign in is offered it
     * once after the setup ([markSetupDone] leaves it at [TourState.Never]), as is an install
     * updated from a version without it.
     */
    val tourState: Flow<TourState> = read {
        when (it[TOUR]) {
            TOUR_PENDING -> TourState.Pending
            TOUR_DONE -> TourState.Done
            else -> TourState.Never
        }
    }

    /**
     * Whether the TV's "Show Continue watching on the TV home screen?" was answered, Yes or Not now
     * ([FirstUseAsks]). Kept by a sign out: it is the device's.
     */
    val watchNextAsked: Flow<Boolean> = read { it[WATCH_NEXT_ASKED] ?: false }

    suspend fun watchNextAskedNow(): Boolean = prefs.data.first()[WATCH_NEXT_ASKED] ?: false

    /** The answer to the TV home screen question: it is never asked again; Yes also turns [watchNext] on, Not now leaves it off. */
    suspend fun answerWatchNextAsk(yes: Boolean) {
        prefs.edit {
            it[WATCH_NEXT_ASKED] = true
            if (yes) it[WATCH_NEXT] = true
        }
    }

    /**
     * The first run used to have a player, a notifications and a support step, stored as text under
     * two keys. They are gone: nothing reads the text, so a state saved half way (process death in
     * the middle of a step) or armed by an older version is simply done. Deleted on launch, once.
     * Inside an edit.
     */
    private fun retireFirstRunSteps(prefs: MutablePreferences) {
        prefs.remove(LEGACY_ONBOARDING_STEPS)
        prefs.remove(LEGACY_ENGINE_STEP_SEEN)
    }

    /**
     * The engine sheet's "Use for all videos on this device" is gone (2026-12-12): the player's
     * popover is per video, and the device's default is Settings' Video decoder. A stored device
     * pick moves there once, on launch: HW and SW become the decoder setting (the pick won over it
     * before, so it wins here too), VLC becomes the Settings engine choice it acted as (Auto in a
     * build without VLC), and the system player and mpv become Auto. Inside an edit.
     */
    internal fun retireDevicePick(prefs: MutablePreferences) {
        when (com.tmplayer.player.EnginePick.from(prefs[ENGINE_DEVICE_PICK])) {
            com.tmplayer.player.EnginePick.Hardware -> prefs[VIDEO_DECODER] = VideoDecoder.Hardware.name
            com.tmplayer.player.EnginePick.Software -> prefs[VIDEO_DECODER] = VideoDecoder.Software.name
            com.tmplayer.player.EnginePick.Vlc -> prefs[PLAYER_ENGINE] = com.tmplayer.player.EngineChoice.Vlc.key
            com.tmplayer.player.EnginePick.Mpv, com.tmplayer.player.EnginePick.System, null -> Unit
        }
        prefs.remove(ENGINE_DEVICE_PICK)
    }

    /** The tour, on its own: taken from the offer, or opened from Settings. */
    suspend fun openTour() {
        prefs.edit { it[TOUR] = TOUR_PENDING }
    }

    /** Finished, skipped, or the offer turned down: not shown again unless Settings opens it. */
    suspend fun markTourDone() {
        prefs.edit { it[TOUR] = TOUR_DONE }
    }

    enum class TourState { Never, Pending, Done }

    /** Which tab of History was last open, `HistoryTab` by name. */
    val historyTab: Flow<String?> = read { it[HISTORY_TAB] }

    suspend fun setHistoryTab(name: String) {
        prefs.edit { it[HISTORY_TAB] = name }
    }

    /** The order of History's lists (Continue watching, Watch later, Watched), `ChatSort` by name: most recent first or by title. */
    val historySort: Flow<String?> = read { it[HISTORY_SORT] }

    suspend fun setHistorySort(name: String) {
        prefs.edit { it[HISTORY_SORT] = name }
    }

    /** The Downloads page's order, once for the page. See [DownloadShelf.Sort]. */
    val downloadsSort: Flow<DownloadShelf.Sort> = read { DownloadShelf.Sort.decode(it[DOWNLOADS_SORT]) }

    suspend fun setDownloadsSort(sort: DownloadShelf.Sort) {
        prefs.edit { it[DOWNLOADS_SORT] = sort.name }
    }

    // ---- appearance -------------------------------------------------------------------------

    /**
     * Light, dark, or whatever the phone is set to.
     *
     * A television has no such setting and never reads this: a panel in a dark room is dark, and
     * Android TV has no system-wide light mode to follow.
     */
    val themeChoice: Flow<ThemeChoice> = flow {
        warmLaunch.awaitThemeMigration()
        emitAll(
            read {
                if (it[THEME_CHOICE] == null && it.asMap().isNotEmpty()) ThemeChoice.System
                else ThemeChoice.from(it[THEME_CHOICE])
            },
        )
    }

    suspend fun setThemeChoice(value: ThemeChoice) {
        prefs.edit {
            settleLegacyBlack(it)
            it[THEME_CHOICE] = value.name
        }
    }

    /**
     * The Pure black switch: dark on true black, for an OLED panel, wherever the app is dark (Dark,
     * or System on a dark device; see [pureBlackGround]). Off by default.
     *
     * Black was a fourth theme until 2026-10-19, stored as [ThemeChoice.LEGACY_BLACK]. That name
     * still reads as Dark with this switch on, whether it was kept on the device or arrives in an
     * old backup, and the first write to either setting rewrites it as the two settings it now is.
     */
    val pureBlack: Flow<Boolean> =
        read { it[THEME_CHOICE] == ThemeChoice.LEGACY_BLACK || it[PURE_BLACK] == true }

    suspend fun setPureBlack(value: Boolean) {
        prefs.edit {
            settleLegacyBlack(it)
            it[PURE_BLACK] = value
        }
    }

    /** The accent colour; see [Accent]. Monochrome until one is picked. */
    val accent: Flow<Accent> = read { Accent.from(it[ACCENT]) }

    suspend fun setAccent(value: Accent) {
        prefs.edit { it[ACCENT] = value.name }
    }

    /** The viewer's own accent colour as ARGB, or null before one was picked; see [Accent.Custom]. */
    val customAccent: Flow<Int?> = read { it[ACCENT_CUSTOM]?.toInt() }

    /** Picks [argb] as the accent, and makes it the one in use. */
    suspend fun setCustomAccent(argb: Int) {
        prefs.edit {
            it[ACCENT_CUSTOM] = argb.toLong() and 0xFFFFFFFFL
            it[ACCENT] = Accent.Custom.name
        }
    }

    /** The typeface every screen is set in; see [AppTypeface]. */
    val typeface: Flow<AppTypeface> = read { AppTypeface.from(it[APP_TYPEFACE]) }

    suspend fun setTypeface(value: AppTypeface) {
        prefs.edit { it[APP_TYPEFACE] = value.name }
    }

    /** Second lines and edges brought forward. */
    val highContrast: Flow<Boolean> = read { it[HIGH_CONTRAST] ?: false }

    suspend fun setHighContrast(value: Boolean) {
        prefs.edit { it[HIGH_CONTRAST] = value }
    }

    /**
     * "Back to the defaults" on the Appearance page: the theme, Pure black, the accent and the
     * viewer's own colour, the wallpaper's colours, the interface size, the typeface and the
     * contrast as a fresh install has them. Hands back what they were, for Undo.
     */
    suspend fun resetAppearance(): AppearanceSnapshot {
        var before: AppearanceSnapshot? = null
        prefs.edit { p ->
            before = AppearanceSnapshot(
                theme = p[THEME_CHOICE], pureBlack = p[PURE_BLACK], accent = p[ACCENT], customAccent = p[ACCENT_CUSTOM]?.toInt(),
                dynamic = p[DYNAMIC_COLOUR], uiScale = p[UI_SCALE], typeface = p[APP_TYPEFACE], highContrast = p[HIGH_CONTRAST],
                blur = p[BLUR], heavyEffects = p[HEAVY_EFFECTS], effects = p[EFFECTS], reduceMotion = p[REDUCE_MOTION], lighterPictures = p[LIGHTER_PICTURES],
                reduceBlur = p[REDUCE_BLUR],
            )
            listOf(ACCENT, UI_SCALE, UI_SCALE_TENTATIVE, APP_TYPEFACE).forEach { p.remove(it) }
            p[THEME_CHOICE] = ThemeChoice.Default.name
            listOf(PURE_BLACK, DYNAMIC_COLOUR, HIGH_CONTRAST, BLUR, HEAVY_EFFECTS, REDUCE_MOTION, LIGHTER_PICTURES).forEach { p.remove(it) }
            p.remove(EFFECTS)
            p.remove(REDUCE_BLUR)
            p.remove(ACCENT_CUSTOM)
        }
        return before!!
    }

    /** Puts back what [resetAppearance] took away. */
    suspend fun restoreAppearance(snapshot: AppearanceSnapshot) {
        prefs.edit { p ->
            fun <T> put(key: Preferences.Key<T>, value: T?) { if (value == null) p.remove(key) else p[key] = value }
            put(THEME_CHOICE, snapshot.theme ?: ThemeChoice.Default.name)
            put(PURE_BLACK, snapshot.pureBlack)
            put(ACCENT, snapshot.accent)
            put(ACCENT_CUSTOM, snapshot.customAccent?.let { it.toLong() and 0xFFFFFFFFL })
            put(DYNAMIC_COLOUR, snapshot.dynamic)
            put(UI_SCALE, snapshot.uiScale)
            put(APP_TYPEFACE, snapshot.typeface)
            put(HIGH_CONTRAST, snapshot.highContrast)
            put(BLUR, snapshot.blur)
            put(HEAVY_EFFECTS, snapshot.heavyEffects)
            put(REDUCE_MOTION, snapshot.reduceMotion)
            put(EFFECTS, snapshot.effects)
            put(REDUCE_BLUR, snapshot.reduceBlur)
            put(LIGHTER_PICTURES, snapshot.lighterPictures)
        }
    }

    /** A stored Black, rewritten as Dark with the Pure black switch on. */
    private fun settleLegacyBlack(prefs: MutablePreferences) {
        if (prefs[THEME_CHOICE] == ThemeChoice.LEGACY_BLACK) {
            prefs[THEME_CHOICE] = ThemeChoice.Dark.name
            prefs[PURE_BLACK] = true
        }
    }

    /**
     * The interface size for a viewer who never chose one: [UiScale.Default] on a phone and a
     * television. The desktop sets it from the screen before its first window ([UiScale.forScreen]),
     * since a maximized window at the phone's size is mostly empty space.
     */
    @Volatile
    var unchosenUiScale: UiScale = UiScale.Default

    /** How large the interface is drawn, on every device; see [UiScale]. */
    val uiScale: Flow<UiScale> = read { UiScale.from(it[UI_SCALE], unchosenUiScale) }

    /**
     * Keeps [value] as the viewer's own choice. Default is only left unwritten where it is also
     * what an unchosen size is, so choosing Default on the desktop sticks.
     */
    suspend fun setUiScale(value: UiScale) {
        prefs.edit { putUiScale(it, value) }
    }

    private fun putUiScale(prefs: MutablePreferences, value: UiScale) {
        if (value == UiScale.Default && unchosenUiScale == UiScale.Default) prefs.remove(UI_SCALE) else prefs[UI_SCALE] = value.name
    }

    /**
     * Interface size tried (WP-10): [next] applies at once and the size before it, [previous], is
     * kept marked until [keepUiScale]. If the app dies before an answer, [revertUiScale] on the next
     * start puts [previous] back, so a stray press can never leave a screen nobody can read. A trial
     * already marked keeps its first old size: that is the one to go back to.
     */
    suspend fun tryUiScale(next: UiScale, previous: UiScale) {
        prefs.edit {
            if (it[UI_SCALE_TENTATIVE] == null) it[UI_SCALE_TENTATIVE] = previous.name
            putUiScale(it, next)
        }
    }

    /** The size tried is the viewer's now: the mark goes, the size stays. */
    suspend fun keepUiScale() {
        prefs.edit { it.remove(UI_SCALE_TENTATIVE) }
    }

    /**
     * Puts back the size before a trial that was never answered (Undo, the countdown, or a start
     * after the app died with the question open), and clears the mark. The size put back, or null
     * when no trial was marked.
     */
    suspend fun revertUiScale(): UiScale? {
        var back: UiScale? = null
        prefs.edit {
            val old = it[UI_SCALE_TENTATIVE] ?: return@edit
            val put = UiScale.from(old, unchosenUiScale)
            back = put
            putUiScale(it, put)
            it.remove(UI_SCALE_TENTATIVE)
        }
        return back
    }

    /**
     * The UI language the viewer picked, as a tag from `Languages.tags`, or "" to follow the
     * system's own list. `Translator.select` turns this and the system list into the language.
     */
    val language: Flow<String> = read { it[LANGUAGE] ?: "" }

    suspend fun setLanguage(tag: String) {
        prefs.edit { if (tag.isBlank()) it.remove(LANGUAGE) else it[LANGUAGE] = tag }
    }

    /**
     * The language the one-time "Now in Español" card was shown for, or "" before any. Kept so the
     * card comes once per language the system hands the app, not once per launch.
     */
    val languageAnnounced: Flow<String> = read { it[LANGUAGE_ANNOUNCED] ?: "" }

    suspend fun setLanguageAnnounced(tag: String) {
        prefs.edit { it[LANGUAGE_ANNOUNCED] = tag }
    }

    /** The newest version this install has opened, for "What's new". "" before the first. */
    val lastSeenVersion: Flow<String> = read { it[LAST_SEEN_VERSION] ?: "" }

    suspend fun setLastSeenVersion(version: String) {
        prefs.edit { it[LAST_SEEN_VERSION] = version }
    }

    /**
     * Whether to take the palette from the phone's wallpaper, where Android offers one.
     *
     * Off by default. TMPlayer has a palette of its own and should look like itself on first run;
     * a wallpaper can take the app somewhere it was never designed for. Turning it on hands the
     * colours over to the phone, and on a phone older than Android 12 there is no palette to take.
     */
    val dynamicColour: Flow<Boolean> = read { it[DYNAMIC_COLOUR] ?: false }

    suspend fun setDynamicColour(value: Boolean) {
        prefs.edit { it[DYNAMIC_COLOUR] = value }
    }

    // ---- resume -----------------------------------------------------------------------------

    suspend fun resumePosition(chatId: Long, messageId: Long): Long =
        playerLaunchPrefs().resumePosition(chatId, messageId)

    /**
     * Where [item] was left, whichever copy of it was playing: its own record, or the newest of its
     * copies' ([VideoCopies.resumeOf]). The record keeps the ids of the copy it was written for, so
     * a caller can tell a place carried over from another file from one of its own.
     */
    suspend fun resumeRecordFor(item: MediaItem): ResumeRecord? =
        playerLaunchPrefs().resumeRecordFor(item)

    /** [resumeStart] for a video whose place may have been written on another copy of it. */
    suspend fun resumeStartFor(item: MediaItem): Long =
        playerLaunchPrefs().resumeStartFor(item)

    // ---- copies -----------------------------------------------------------------------------

    /** The qualities the viewer has played, for choosing a copy: see [VideoCopies.pick]. */
    val qualityHabit: Flow<QualityHabit> = read { QualityHabit.decode(it[QUALITY_HABIT]) }

    suspend fun qualityHabitNow(): QualityHabit = QualityHabit.decode(prefs.data.first()[QUALITY_HABIT])

    /** Counts one play of [item]'s quality towards the habit. */
    suspend fun notePlayedQuality(item: MediaItem) {
        val height = VideoCopies.heightOf(item) ?: return
        prefs.edit { it[QUALITY_HABIT] = QualityHabit.decode(it[QUALITY_HABIT]).noted(height).encode() }
    }

    /** The copy chosen for [item]'s video, by [MediaItem.id], or null. */
    suspend fun copyPickFor(item: MediaItem): String? {
        val key = VideoCopies.keyOf(item) ?: return null
        return prefs.data.first()[copyPickKey(key)]
    }

    /** Every chosen copy at once, video key to [MediaItem.id], for pages that list many. */
    val copyPicks: Flow<Map<String, String>> = read { prefs ->
        buildMap {
            for ((key, value) in prefs.asMap()) {
                val name = key.name.takeIf { it.startsWith("copy_pick_") } ?: continue
                put(name.removePrefix("copy_pick_"), value as? String ?: continue)
            }
        }
    }

    /**
     * The copy of a film posted more than once to play without asking: [VideoCopies.pick] over
     * [item]'s versions with this install's pick, places and habit. [item] itself when it has no
     * other copies. The answer carries the same versions, so the page and the player can still
     * list them.
     */
    suspend fun copyToPlay(item: MediaItem): MediaItem {
        // Never a copy in a chat the kids lock hides.
        val copies = VideoCopies.visible(item.versions).takeIf { it.size > 1 } ?: return item
        val started = continueWatching.first().mapTo(HashSet()) { progressKey(it.chatId, it.messageId) }
        val picked = VideoCopies.pick(
            copies,
            chosen = copyPickFor(item),
            started = { progressKey(it.chatId, it.messageId) in started },
            habit = qualityHabitNow(),
            language = com.tmplayer.player.TrackLanguages.normalise(trackPreferencesNow().audioLanguage),
            tooSlow = VideoCopies.tooSlowHere,
        ) ?: return item
        return picked.asVersion(item)
    }

    /**
     * The copy [copyToPlay] passed over because this device would decode it too slowly, when it
     * did: what the player names in its "Playing the 720p copy" line. Null otherwise.
     */
    suspend fun copyPassedOver(item: MediaItem): MediaItem? {
        val copies = VideoCopies.visible(item.versions).takeIf { it.size > 1 } ?: return null
        val started = continueWatching.first().mapTo(HashSet()) { progressKey(it.chatId, it.messageId) }
        return VideoCopies.passedOver(
            copies,
            chosen = copyPickFor(item),
            started = { progressKey(it.chatId, it.messageId) in started },
            habit = qualityHabitNow(),
            language = com.tmplayer.player.TrackLanguages.normalise(trackPreferencesNow().audioLanguage),
            tooSlow = VideoCopies.tooSlowHere,
        )
    }

    /** What this device remembers of the pictures it played in software ([DecodeMemory]). */
    suspend fun decodeMemoryNow(): Map<String, Boolean> = DecodeMemory.decode(prefs.data.first()[DECODE_MEMORY])

    /** The title reports this device sent, asked about and holds for later (N1), kept on this device only. */
    val titleLedger: TitleLedgerStore = object : TitleLedgerStore {
        override suspend fun read(): TitleLedger = TitleLedger.decode(prefs.data.first()[TITLE_LEDGER])

        // Read and written inside one edit, so a send finishing while a queue is added to loses neither.
        override suspend fun update(change: (TitleLedger) -> TitleLedger) {
            prefs.edit { it[TITLE_LEDGER] = change(TitleLedger.decode(it[TITLE_LEDGER])).encode() }
        }
    }

    /** The "Report a problem" or "Request a feature" being written or waiting to go (HX64), on this device only. */
    val feedbackDraft: FeedbackDraftStore = object : FeedbackDraftStore {
        override suspend fun read(): FeedbackDraft? = FeedbackDraft.decode(prefs.data.first()[FEEDBACK_DRAFT])

        override suspend fun write(draft: FeedbackDraft?) {
            prefs.edit { if (draft == null) it.remove(FEEDBACK_DRAFT) else it[FEEDBACK_DRAFT] = draft.encode() }
        }
    }

    /** The kinds of picture the "may stutter" question is no longer asked for. */
    suspend fun heavyAskSkipsNow(): Set<String> =
        prefs.data.first()[HEAVY_ASK_SKIP]?.split(';')?.filter { it.isNotBlank() }?.toSet().orEmpty()

    /** "Don't ask again for this kind of video": [kind] is a [DecodeMemory.keyOf]. */
    suspend fun skipHeavyAsk(kind: String) {
        prefs.edit {
            val now = it[HEAVY_ASK_SKIP]?.split(';')?.filter { k -> k.isNotBlank() }.orEmpty()
            it[HEAVY_ASK_SKIP] = (now - kind + kind).takeLast(DecodeMemory.MAX).joinToString(";")
        }
    }

    /** Notes whether a picture of [picture]'s kind kept up here. */
    suspend fun noteDecode(picture: DecodeJudge.Picture, keptUp: Boolean) {
        prefs.edit { it[DECODE_MEMORY] = DecodeMemory.encode(DecodeMemory.noted(DecodeMemory.decode(it[DECODE_MEMORY]), picture, keptUp)) }
    }

    /**
     * Remembers [copy] as the one to play for its video, from the copies list or the player's
     * quality button, so the next open plays it and the next episode is chosen like it.
     */
    suspend fun setCopyPick(copy: MediaItem) {
        val key = VideoCopies.keyOf(copy) ?: return
        prefs.edit { it[copyPickKey(key)] = copy.id }
    }

    /**
     * The whole resume point for one video, with the [ResumeState] it was playing with, or null
     * when there is none (or its description is missing).
     */
    suspend fun resumeRecord(chatId: Long, messageId: Long): ResumeRecord? =
        playerLaunchPrefs().resumeRecord(chatId, messageId)

    /**
     * Every stored resume point, keyed by `chatId:messageId`, read in one pass.
     *
     * The grid needs a progress bar on every preview at once; asking DataStore per card would be
     * one disk read per item on a device with very little to spare. Merges the active in-memory
     * playback heartbeat overlay in O(1) without re-scanning the preferences map on every tick.
     */
    val watchProgress: Flow<Map<String, WatchPoint>> = combine(
        prefs.data.map { p ->
            buildMap {
                for ((key, value) in p.asMap()) {
                    val name = key.name
                    if (!name.startsWith("resume_")) continue
                    val ids = name.removePrefix("resume_")
                    val positionMs = value as? Long ?: continue
                    val durationMs = p[longPreferencesKey("duration_$ids")] ?: 0L
                    put(ids, WatchPoint(positionMs, durationMs))
                }
            }
        }.distinctUntilChanged(),
        liveResume.activeOverlayFlow,
    ) { base, overlay ->
        if (overlay == null) {
            base
        } else {
            val ids = progressKey(overlay.chatId, overlay.messageId)
            val dur = overlay.durationMs.takeIf { it > 0L } ?: base[ids]?.durationMs ?: 0L
            base + (ids to WatchPoint(overlay.positionMs, dur))
        }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /**
     * Everything half-watched, most recent first: the "Continue watching" row.
     *
     * Entries without a stored description are skipped rather than guessed at: there is no title to
     * put on the card. Merges the active playback heartbeat overlay without re-scanning DataStore.
     */
    val continueWatching: Flow<List<ResumeRecord>> = combine(
        prefs.data.map { p -> Triple(p, allowedChatsOf(p), continueWatchingOf(p)) }
            .distinctUntilChanged { a, b -> a.second == b.second && a.third == b.third },
        liveResume.activeOverlayFlow,
    ) { (p, _, base), overlay ->
        openPlaces(p, mergeOverlayIntoContinue(p, base, overlay))
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /**
     * Every video this install has ever asked TDLib for, newest first.
     *
     * A record with a [ResumeRecord.localPath] is a download in TMPlayer's own Downloads folder,
     * and the path is where its file is. One without is a download from before downloads had a
     * folder, whose file is wherever TDLib's cache put it: whether that is still on disk is TDLib's
     * answer, not this one, and the screen asks it per row.
     */
    val downloadHistory: Flow<List<ResumeRecord>> = read { prefs -> decodeDownloads(prefs) }

    /** The same list read once, for work that must not wait on a flow's first emission. */
    suspend fun downloadsNow(): List<ResumeRecord> = decodeDownloads(prefs.data.first())

    /** The record for one message, or null when it was never downloaded or has been removed. */
    suspend fun downloadRecord(chatId: Long, messageId: Long): ResumeRecord? =
        playerLaunchPrefs().downloadRecord(chatId, messageId)

    /**
     * Points one download at its file, or at none with a null [localPath].
     *
     * Written per file as each move lands, so an interrupted move of many leaves a list in which
     * every record is right about where its file is. Does nothing for a message with no record:
     * a path on its own, with no title or size, is not a row anything could draw.
     *
     * @return whether there was a record to update.
     */
    suspend fun setDownloadPath(chatId: Long, messageId: Long, localPath: String?): Boolean {
        var updated = false
        prefs.edit { prefs ->
            val key = downloadKey(chatId, messageId)
            val ids = progressKey(chatId, messageId)
            val record = decodeDownload(prefs, ids, prefs[key]) ?: return@edit
            prefs[key] = ResumeRecord.encode(
                fileId = record.fileId,
                title = record.title,
                chatTitle = record.chatTitle,
                sizeBytes = record.sizeBytes,
                durationSec = record.durationSec,
                updatedAt = record.updatedAt,
                localPath = localPath,
            )
            updated = true
        }
        return updated
    }

    /**
     * Whether the downloads recorded before they had a folder of their own have been moved into it.
     *
     * Set once, by whichever platform runs that migration, so it is not attempted on every launch.
     */
    suspend fun downloadsMigratedNow(): Boolean = prefs.data.first()[DOWNLOADS_MIGRATED] ?: false

    suspend fun markDownloadsMigrated() {
        prefs.edit { it[DOWNLOADS_MIGRATED] = true }
    }

    /**
     * Where every profile's downloads are (HX88), not only the open one's: a folder grant is the
     * device's, and one profile's change must not let go of a folder another profile's downloads
     * are in.
     */
    suspend fun downloadPathsOfEveryProfileNow(): List<String> {
        val views = (prefs as? AccountScopedDataStore)?.everyProfileNow()?.values ?: listOf(prefs.data.first())
        return views.flatMap { view -> decodeDownloads(view).mapNotNull { it.localPath } }
    }

    private fun decodeDownloads(prefs: Preferences): List<ResumeRecord> = buildList {
        for ((key, value) in prefs.asMap()) {
            val ids = key.name.removePrefixOrNull("dl_") ?: continue
            add(decodeDownload(prefs, ids, value as? String) ?: continue)
        }
    }.sortedByDescending { it.updatedAt }

    /**
     * The unfinished downloads, as the last write of the queue left them.
     *
     * Read once at launch by [OfflineDownloads.restore]. Not a flow: nothing watches this, because
     * the live queue is the one in memory and this is only its footprint on disk.
     */
    suspend fun downloadQueueNow(): List<DownloadRequest> =
        DownloadRequest.decodeAll(prefs.data.first()[DOWNLOAD_QUEUE])

    /**
     * Records the queue as it now stands. An empty list clears the key rather than storing "".
     * [rowsGeneration] (from [OfflineDownloads.persistSnapshot]) makes it write only while the rows
     * are still that set.
     *
     * Written on every change to the queue, which is a handful of writes per download rather than
     * one per second: progress is deliberately not stored, since a resumed download asks TDLib how
     * many bytes are actually on disk rather than trusting a number the crash may have caught mid
     * write.
     */
    suspend fun saveDownloadQueue(
        requests: List<DownloadRequest>,
        owner: AccountStamp? = null,
        database: String? = DATABASE_OF_STORE,
        rowsGeneration: Long? = null,
        busy: DownloadBusy = DownloadBusy.NONE,
    ) = owned(owner) {
        // The database of the profile this store writes for (its owner, else the open one), read
        // from that profile's own folder (HX88): never from the folder a switch points at first.
        val marker = if (database == DATABASE_OF_STORE) {
            val folder = (owner ?: kotlinx.coroutines.currentCoroutineContext()[AccountOwner]?.stamp)?.folder ?: Accounts.activeFolder.value
            Td.databaseMarkerFor(folder)
        } else {
            database
        }
        prefs.edit { prefs ->
            // The rows these were read from went meanwhile (a sign out or an ended session, which
            // drops them before it renews the marker): they are the old database's, and the marker
            // read above may already be the new one's. Checked inside the edit, which is one at a
            // time, so a write that was waiting never lands after the next database's restore.
            if (rowsGeneration != null && OfflineDownloads.rowsGeneration != rowsGeneration) return@edit
            if (requests.isEmpty()) {
                prefs.remove(DOWNLOAD_QUEUE)
                prefs.remove(DOWNLOAD_QUEUE_DB)
                prefs.remove(DOWNLOAD_QUEUE_BUSY)
            } else {
                if (busy.ids.isEmpty()) prefs.remove(DOWNLOAD_QUEUE_BUSY) else prefs[DOWNLOAD_QUEUE_BUSY] = busy.encode()
                prefs[DOWNLOAD_QUEUE] = DownloadRequest.encodeAll(requests)
                // Its file ids are this database's: a queue of another one is never resumed. A
                // marker that could not be read keeps the tag there was: a tagged queue is never
                // taken for one from before markers.
                if (marker != null) prefs[DOWNLOAD_QUEUE_DB] = marker
            }
        }
    }

    /** What was on its way at the last write of the queue ([DownloadBusy]). */
    suspend fun downloadBusyNow(): DownloadBusy = DownloadBusy.decode(prefs.data.first()[DOWNLOAD_QUEUE_BUSY])

    /** The database the stored queue was written for, or null for one from before markers. */
    suspend fun downloadQueueDatabaseNow(): String? = prefs.data.first()[DOWNLOAD_QUEUE_DB]

    /**
     * Remembers a video as one that has been fetched, so Downloads can name it later.
     *
     * [localPath] is where the file now is, once it has been moved into TMPlayer's Downloads
     * folder; null records a download whose file is still in TDLib's cache.
     *
     * Not capped, unlike the resume history: this list is the only record of which files on the
     * disk are the viewer's, and a download whose record fell off the end would become a file
     * nothing can name, play or delete.
     */
    suspend fun noteDownload(item: MediaItem, chatTitle: String, localPath: String? = null, owner: AccountStamp? = null) = owned(owner) {
        prefs.edit { prefs ->
            prefs[downloadKey(item.chatId, item.messageId)] = ResumeRecord.encode(
                fileId = item.fileId,
                title = item.title,
                chatTitle = chatTitle,
                sizeBytes = item.sizeBytes,
                durationSec = item.durationSec,
                updatedAt = System.currentTimeMillis(),
                localPath = localPath,
            )
        }
    }

    /** Drops one row from Downloads, once its file has actually been deleted. */
    suspend fun forgetDownload(chatId: Long, messageId: Long, owner: AccountStamp? = null) = owned(owner) {
        prefs.edit { it.remove(downloadKey(chatId, messageId)) }
    }

    private suspend fun activeWriteFolder(owner: AccountStamp? = null): String? {
        val ctx = currentCoroutineContext()
        val address = ctx[AccountAddress]
        if (address != null) return address.folder
        return (owner ?: ctx[AccountOwner]?.stamp)?.folder ?: Accounts.activeFolder.value
    }

    /**
     * Mirrors the launch flags of [updated], the store as an edit left it, for the shell's first
     * frame ([onLaunchFlagsChanged]). Always recomputed from the whole store, never assumed from the
     * edit, so a sign out that keeps the app lock keeps it mirrored too. Only the process's disk
     * store ([openDataStore]) is mirrored: Demo mode's sandbox must not unlock the real launch.
     */
    private suspend fun notifyLaunchFlags(updated: Preferences) {
        if (prefs !== mirroredStore) return
        val listener = onLaunchFlagsChanged ?: return
        val folder = activeWriteFolder()
        val _ = runCatching { listener(folder, launchLockedOf(updated), updated[OPEN_LAST_CHAT] ?: false) }
    }

    /**
     * Records a 10 s active-playback heartbeat in memory and in the 24-byte per-profile
     * `last-position.bin` crash file, flushing to DataStore only every 60 s (or when switching
     * items or crossing the 90 % credits mark). Returns true when DataStore was flushed.
     */
    suspend fun heartbeatResumePosition(
        chatId: Long,
        messageId: Long,
        positionMs: Long,
        durationMs: Long = 0L,
        description: String? = null,
        owner: AccountStamp? = null,
        nowMs: Long = System.currentTimeMillis(),
        sessionAt: Long = System.currentTimeMillis(),
    ): Boolean {
        if (chatId == 0L || messageId == 0L) return false
        val ctxOwner = currentCoroutineContext()[AccountOwner]?.stamp
        val targetOwner = owner ?: ctxOwner
        val currentStamp = Accounts.stamp
        if (targetOwner != null && targetOwner != currentStamp) return false
        if (Accounts.activeFolder.value != currentStamp.folder) return false

        liveResume.awaitFolded(currentStamp.folder)
        // A tick taken before this video's place was last saved (the player closed meanwhile).
        if (liveResume.isLate(currentStamp.folder, chatId, messageId, nowMs)) return false
        if (removedSince(progressKey(chatId, messageId), sessionAt)) return false

        val previousOverlay = liveResume.overlayFor(currentStamp)
        var flushedOtherItem = false
        if (
            previousOverlay != null &&
            !previousOverlay.recoveredFromCrash &&
            (previousOverlay.chatId != chatId || previousOverlay.messageId != messageId)
        ) {
            saveResumePositionAt(
                chatId = previousOverlay.chatId,
                messageId = previousOverlay.messageId,
                positionMs = previousOverlay.positionMs,
                durationMs = previousOverlay.durationMs,
                description = previousOverlay.description,
                owner = currentStamp,
                nowMs = previousOverlay.updatedAt,
                sessionAt = previousOverlay.sessionAt,
            )
            flushedOtherItem = true
        }

        val launch = playerLaunchPrefs()
        val currentOverlay = liveResume.overlayFor(currentStamp)
            ?.takeIf { it.chatId == chatId && it.messageId == messageId }
        val baseline = currentOverlay?.positionMs ?: launch.snapshotResumePosition(chatId, messageId).takeIf { it > 0L }
        val keptPositionMs = ResumeRewind.kept(baseline, positionMs, launch.resumeRewindMs)
        if (keptPositionMs < ResumeRules.MIN_POSITION_MS) return flushedOtherItem

        if (!ResumeRules.keeps(keptPositionMs, durationMs)) {
            if (baseline != null) {
                saveResumePositionAt(chatId, messageId, positionMs, durationMs, description, owner = currentStamp, nowMs = nowMs, sessionAt = sessionAt)
                return true
            }
            liveResume.clearIfMatches(currentStamp.folder, chatId, messageId)
            return flushedOtherItem
        }

        val dirtySince = currentOverlay?.takeIf { !it.recoveredFromCrash }?.dirtySinceMs ?: nowMs
        if (nowMs - dirtySince >= LiveResumeHeartbeat.FLUSH_INTERVAL_MS) {
            saveResumePositionAt(chatId, messageId, keptPositionMs, durationMs, description, owner = currentStamp, nowMs = nowMs, sessionAt = sessionAt)
            return true
        }

        liveResume.recordHeartbeat(
            stamp = currentStamp,
            overlay = LiveResumeHeartbeat.LiveOverlay(
                chatId = chatId,
                messageId = messageId,
                positionMs = keptPositionMs,
                durationMs = durationMs,
                description = description ?: currentOverlay?.description,
                updatedAt = nowMs,
                dirtySinceMs = dirtySince,
                sessionAt = sessionAt,
            ),
        )
        return flushedOtherItem
    }

    /** Flushes any pending in-memory playback heartbeat for the active (or [owner]) profile to DataStore now. */
    suspend fun flushResumeHeartbeat(owner: AccountStamp? = null): Boolean {
        val ctxOwner = currentCoroutineContext()[AccountOwner]?.stamp
        val targetOwner = owner ?: ctxOwner
        val currentStamp = Accounts.stamp
        if (targetOwner != null && targetOwner != currentStamp) return false
        val dirty = liveResume.overlayFor(currentStamp)?.takeIf { !it.recoveredFromCrash } ?: return false
        saveResumePositionAt(
            chatId = dirty.chatId,
            messageId = dirty.messageId,
            positionMs = dirty.positionMs,
            durationMs = dirty.durationMs,
            description = dirty.description,
            owner = currentStamp,
            nowMs = dirty.updatedAt,
            sessionAt = dirty.sessionAt,
        )
        return true
    }

    suspend fun saveResumePosition(
        chatId: Long,
        messageId: Long,
        positionMs: Long,
        durationMs: Long = 0L,
        description: String? = null,
        owner: AccountStamp? = null,
        nowMs: Long = System.currentTimeMillis(),
        sessionAt: Long = System.currentTimeMillis(),
    ) = saveResumePositionAt(
        chatId = chatId,
        messageId = messageId,
        positionMs = positionMs,
        durationMs = durationMs,
        description = description,
        owner = owner,
        nowMs = nowMs,
        sessionAt = sessionAt,
    )

    private suspend fun saveResumePositionAt(
        chatId: Long,
        messageId: Long,
        positionMs: Long,
        durationMs: Long,
        description: String?,
        owner: AccountStamp?,
        nowMs: Long,
        sessionAt: Long,
    ) = owned(owner) {
        val folder = activeWriteFolder(owner)
        liveResume.awaitFolded(folder)
        val ownerCheck = owner ?: currentCoroutineContext()[AccountOwner]?.stamp
        if (ownerCheck != null && ownerCheck != Accounts.stamp) return@owned
        liveResume.seal(folder, chatId, messageId, nowMs)
        val liveFallback = liveResume.overlayFor()?.takeIf { it.chatId == chatId && it.messageId == messageId }
        prefs.edit { prefs ->
            // Removed (or finished) since this viewing began: nothing from it comes back.
            if (removedSince(progressKey(chatId, messageId), sessionAt)) {
                logContinue("place dropped: removed")
                return@edit
            }
            writeResumePositionToPrefs(
                prefs = prefs,
                chatId = chatId,
                messageId = messageId,
                rawPositionMs = positionMs,
                durationMs = durationMs.takeIf { it > 0L } ?: (liveFallback?.durationMs ?: 0L),
                description = description ?: liveFallback?.description,
                priorPositionOverride = liveFallback?.positionMs,
                nowMs = nowMs,
            )
        }
        liveResume.clearIfMatches(folder, chatId, messageId)
    }

    private fun writeResumePositionToPrefs(
        prefs: MutablePreferences,
        chatId: Long,
        messageId: Long,
        rawPositionMs: Long,
        durationMs: Long,
        description: String?,
        priorPositionOverride: Long?,
        nowMs: Long,
    ) {
        val key = resumeKey(chatId, messageId)
        val ids = progressKey(chatId, messageId)
        // Watch time for the support ladder, read off the same heartbeat.
        noteSupportProgress(prefs, ids, rawPositionMs, nowMs)
        // Still inside the few seconds the resume rewound: the place saved before stands, or
        // opening and closing a video would walk it back by the rewind every time.
        val prior = priorPositionOverride ?: prefs[key]
        val positionMs = ResumeRewind.kept(prior, rawPositionMs, ResumeRewind.sanitise(prefs[RESUME_REWIND]))
        // In the first three minutes there is nothing new worth resuming, but a place saved
        // before stands: reopening a film and closing it again, or a beat that lands before
        // the resume seek, must not wipe it. Starting over clears it on purpose instead.
        if (positionMs < ResumeRules.MIN_POSITION_MS) return
        // In the credits: there is nothing worth resuming.
        if (!ResumeRules.keeps(positionMs, durationMs)) {
            val played = recordOf(prefs, chatId, messageId, description)?.toMediaItem()
            // Finished: a removal, noted with or without a place here.
            noteRemoved(prefs, ids, nowMs)
            logContinue("place dropped: finished")
            prefs.remove(key)
            prefs.remove(durationKey(chatId, messageId))
            prefs.remove(metaKey(chatId, messageId))
            // Finished in this copy is finished in all of them: an older place in another copy
            // would otherwise come back to Continue watching in its stead.
            if (played != null) forgetCopies(prefs, played)
        } else {
            // Only this copy's own line is written. The other copies keep theirs, and the
            // newest of them is the one read (VideoCopies.resumeOf, HomeRows.foldCopies).
            prefs[key] = positionMs
            if (durationMs > 0) prefs[durationKey(chatId, messageId)] = durationMs
            if (description != null) prefs[metaKey(chatId, messageId)] = description
            // Played again: an earlier removal of it no longer stands, and the cap may let it go quietly.
            val line = longPreferencesKey(SyncDocuments.RESUME_REMOVAL_PREFIX + ids)
            prefs[line]?.let { removedAt ->
                // One dated ahead (another device's clock): the new place is dated after it, so the
                // other devices read it as the later of the two.
                if (removedAt > System.currentTimeMillis()) prefs.redate("meta_$ids", ids, removedAt + 1)
                prefs.remove(line)
            }
            logContinue(if (durationMs > 0) "place saved ${positionMs * 100 / durationMs}%" else "place saved")
            evictOldestHistory(prefs)
        }
    }

    private suspend fun flushOverlayForFolder(folder: String?, overlay: LiveResumeHeartbeat.LiveOverlay) {
        withContext(AccountAddress(folder)) {
            prefs.edit { mutablePrefs ->
                writeResumePositionToPrefs(
                    prefs = mutablePrefs,
                    chatId = overlay.chatId,
                    messageId = overlay.messageId,
                    rawPositionMs = overlay.positionMs,
                    durationMs = overlay.durationMs,
                    description = overlay.description,
                    priorPositionOverride = null,
                    nowMs = overlay.updatedAt,
                )
            }
        }
    }

    private suspend fun foldCrashRecord(folder: String?, record: LiveResumeHeartbeat.Record, modifiedAt: Long) {
        withContext(AccountAddress(folder)) {
            prefs.edit { mutablePrefs ->
                val key = resumeKey(record.chatId, record.messageId)
                val ids = progressKey(record.chatId, record.messageId)
                val removedAt = mutablePrefs[longPreferencesKey(SyncDocuments.RESUME_REMOVAL_PREFIX + ids)]
                if (removedAt != null && modifiedAt <= removedAt) {
                    logContinue("place dropped: removed")
                    return@edit
                }
                noteSupportProgress(mutablePrefs, ids, record.positionMs, modifiedAt)
                val positionMs = ResumeRewind.kept(
                    mutablePrefs[key],
                    record.positionMs,
                    ResumeRewind.sanitise(mutablePrefs[RESUME_REWIND]),
                )
                if (positionMs < ResumeRules.MIN_POSITION_MS) return@edit
                val existingMeta = mutablePrefs[metaKey(record.chatId, record.messageId)]
                val fallbackEncoded = existingMeta
                    ?: mutablePrefs[cachedKey(record.chatId, record.messageId)]
                    ?: mutablePrefs[downloadKey(record.chatId, record.messageId)]
                val fallbackRecord = fallbackEncoded?.let { ResumeRecord.decode(ids, it, 0L, 0L) }
                    ?: homeCachedRecord(folder, record.chatId, record.messageId, modifiedAt)
                val durationMs = (mutablePrefs[durationKey(record.chatId, record.messageId)] ?: 0L)
                    .takeIf { it > 0L }
                    ?: ((fallbackRecord?.durationSec ?: 0).coerceAtLeast(0) * 1_000L)
                val resolvedMeta = fallbackRecord?.let { r ->
                    ResumeRecord.encode(
                        fileId = r.fileId,
                        title = r.title,
                        chatTitle = r.chatTitle,
                        sizeBytes = r.sizeBytes,
                        durationSec = r.durationSec,
                        updatedAt = maxOf(r.updatedAt, modifiedAt),
                        localPath = null,
                        state = r.state,
                        fileName = r.fileName,
                        caption = r.caption,
                    )
                } ?: existingMeta
                if (durationMs > 0L && !ResumeRules.keeps(positionMs, durationMs)) {
                    val played = fallbackRecord?.toMediaItem()
                    noteRemoved(mutablePrefs, ids, modifiedAt)
                    mutablePrefs.remove(key)
                    mutablePrefs.remove(durationKey(record.chatId, record.messageId))
                    mutablePrefs.remove(metaKey(record.chatId, record.messageId))
                    if (played != null) forgetCopies(mutablePrefs, played)
                } else {
                    mutablePrefs[key] = positionMs
                    if (durationMs > 0L) mutablePrefs[durationKey(record.chatId, record.messageId)] = durationMs
                    if (resolvedMeta != null) mutablePrefs[metaKey(record.chatId, record.messageId)] = resolvedMeta
                    mutablePrefs.remove(longPreferencesKey(SyncDocuments.RESUME_REMOVAL_PREFIX + ids))
                    evictOldestHistory(mutablePrefs)
                }
            }
        }
    }

    private fun homeCachedRecord(folder: String?, chatId: Long, messageId: Long, updatedAt: Long): ResumeRecord? {
        if (Accounts.activeFolder.value != folder) return null
        val snap = runCatching { HomeCache.load() }.getOrNull() ?: return null
        val item = snap.loaded[chatId]?.firstOrNull { it.messageId == messageId }
            ?: snap.recent?.firstOrNull { it.chatId == chatId && it.messageId == messageId }
            ?: snap.art[progressKey(chatId, messageId)]
            ?: return null
        val chatTitle = snap.chats.firstOrNull { it.id == chatId }?.title.orEmpty()
        return ResumeRecord(
            chatId = chatId,
            messageId = messageId,
            fileId = item.fileId,
            title = item.title,
            chatTitle = chatTitle,
            sizeBytes = item.sizeBytes,
            durationSec = item.durationSec,
            positionMs = 0L,
            durationMs = item.durationSec * 1_000L,
            updatedAt = updatedAt,
            fileName = item.fileName,
            caption = item.caption,
        )
    }

    /** The record [description] describes for the ids, else the one stored for them, or null. */
    private fun recordOf(prefs: Preferences, chatId: Long, messageId: Long, description: String?): ResumeRecord? {
        val ids = progressKey(chatId, messageId)
        return description?.let { ResumeRecord.decode(ids, it, 0L, 0L) }
            ?: ResumeRecord.decode(ids, prefs[metaKey(chatId, messageId)], 0L, 0L)
    }

    /**
     * Removes the places of every other copy of [played], in this chat or any other: whatever
     * [VideoCopies.sameVideo] calls the same video. The copy's own line is the caller's to remove.
     */
    /** When each place was removed or finished in this process, by this device's own clock. */
    private val removedHere = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun removedSince(ids: String, sessionAt: Long): Boolean = (removedHere[ids] ?: Long.MIN_VALUE) > sessionAt

    /**
     * A removal made at [at] elsewhere and taken in here: its line is kept, as for one made here (a
     * restore dates the place past it), and a viewing begun before it writes no place back.
     * Dated by the removal, not by its arrival, so a rewatch opened since is kept.
     */
    private fun noteRemovedElsewhere(prefs: MutablePreferences, ids: String, at: Long, now: Long = System.currentTimeMillis()) {
        val noted = prefs[longPreferencesKey(SyncDocuments.RESUME_REMOVAL_PREFIX + ids)] ?: at
        SyncRemovals.resume(prefs, ids, minOf(maxOf(at, noted), now + SyncDocuments.MAX_SKEW_MS))
        removedHere.merge(ids, minOf(at, now), ::maxOf)
    }

    /**
     * Every finish, removal and mark: the line the other devices and the readers go by, dated past
     * the place's own time (a clock ahead) but never further than the sync accepts.
     */
    private fun noteRemoved(prefs: MutablePreferences, ids: String, at: Long = System.currentTimeMillis()) {
        val now = System.currentTimeMillis()
        val placeAt = ResumeRecord.updatedAtOf(prefs[stringPreferencesKey("meta_$ids")])
        // Never earlier than the line already there (one dated ahead), up to what the sync accepts.
        val noted = prefs[longPreferencesKey(SyncDocuments.RESUME_REMOVAL_PREFIX + ids)] ?: at
        val past = maxOf(noted, if (placeAt == null) at else placeAt + 1)
        val dated = maxOf(at, minOf(past, now + SyncDocuments.MAX_SKEW_MS))
        SyncRemovals.resume(prefs, ids, dated)
        removedHere[ids] = now
    }

    private fun logContinue(what: String) {
        com.tmplayer.platform.Logger.i("Continue", what)
    }

    private fun savedAfter(prefs: Preferences, chatId: Long, messageId: Long, at: Long): Boolean =
        (ResumeRecord.updatedAtOf(prefs[metaKey(chatId, messageId)]) ?: Long.MIN_VALUE) > at

    private fun forgetCopies(prefs: MutablePreferences, played: MediaItem, repeatOf: Long? = null) {
        val copies = prefs.asMap().keys.mapNotNull { key ->
            val ids = key.name.removePrefixOrNull("meta_") ?: return@mapNotNull null
            ResumeRecord.decode(ids, prefs[stringPreferencesKey(key.name)], 0L, 0L)
        }.filter { it.messageId != played.messageId || it.chatId != played.chatId }
            .filter { VideoCopies.sameVideo(played, it) }
        for (copy in copies) {
            // A removal only for a place that was there, as the finished copy's own (HX96 review).
            if (repeatOf != null && savedAfter(prefs, copy.chatId, copy.messageId, repeatOf)) continue
            if (prefs[resumeKey(copy.chatId, copy.messageId)] != null) noteRemoved(prefs, progressKey(copy.chatId, copy.messageId))
            prefs.remove(resumeKey(copy.chatId, copy.messageId))
            prefs.remove(durationKey(copy.chatId, copy.messageId))
            prefs.remove(metaKey(copy.chatId, copy.messageId))
        }
    }

    /**
     * Keeps the history to [MAX_HISTORY] entries, oldest out first.
     *
     * Unbounded, every key would be walked on every read of Continue watching and rewritten on every
     * ten-second heartbeat. The cap is generous: nobody scrolls past two hundred half-watched videos.
     */
    private fun evictOldestHistory(prefs: MutablePreferences) {
        val stamps = prefs.asMap().keys
            .mapNotNull { it.name.removePrefixOrNull("meta_") }
            .mapNotNull { ids ->
                val meta = prefs[stringPreferencesKey("meta_$ids")] ?: return@mapNotNull null
                ids to (ResumeRecord.updatedAtOf(meta) ?: 0L)
            }
        if (stamps.size <= MAX_HISTORY) return
        stamps.sortedBy { it.second }
            .take(stamps.size - MAX_HISTORY)
            .forEach { (ids, _) ->
                prefs.remove(longPreferencesKey("resume_$ids"))
                prefs.remove(longPreferencesKey("duration_$ids"))
                prefs.remove(stringPreferencesKey("meta_$ids"))
                prefs.remove(stringPreferencesKey("delay_$ids"))
            }
    }

    private fun String.removePrefixOrNull(prefix: String): String? =
        if (startsWith(prefix)) removePrefix(prefix) else null

    /** A place's own `<chat>_<message>`, not another setting that happens to start with "resume_". */
    private fun isPlaceKey(ids: String): Boolean =
        ids.split('_').let { it.size == 2 && it[0].toLongOrNull() != null && it[1].toLongOrNull() != null }

    /**
     * Forgets every half-watched video in one pass, emptying Continue watching.
     *
     * The keys are collected before anything is removed: [MutablePreferences] is being written to
     * while its own map is walked otherwise.
     */
    suspend fun clearWatchHistory() {
        val folder = activeWriteFolder()
        liveResume.awaitFolded(folder)
        prefs.edit { prefs ->
            val doomed = prefs.asMap().keys.filter { key ->
                val name = key.name
                name.startsWith("resume_") || name.startsWith("duration_") || name.startsWith("meta_") ||
                    name.startsWith("delay_")
            }
            val at = System.currentTimeMillis()
            for (key in doomed) {
                key.name.removePrefixOrNull("resume_")?.takeIf(::isPlaceKey)?.let { SyncRemovals.resume(prefs, it, at) }
                prefs.remove(key)
            }
            SyncRemovals.prune(prefs, at)
        }
        liveResume.clearFolder(folder)
    }

    /**
     * Drops half-watched entries that can no longer become a card, and says how many went.
     *
     * A resume position is written the moment playback starts, but the description beside it can be
     * missing: an interrupted write, or a file id since revoked, leaves a position that
     * [continueWatching] can only skip, forever and invisibly. This sweep uses the same decoder as
     * the tab, so anything it deletes is exactly what the tab could not show.
     */
    suspend fun pruneBrokenHistory(): Int {
        liveResume.awaitFolded()
        var removed = 0
        prefs.edit { prefs ->
            // Collected before anything is removed: [MutablePreferences] is being written to while
            // its own map is walked otherwise.
            val doomed = prefs.asMap().keys
                .map { it.name }
                .filter { it.startsWith("resume_") }
                .mapNotNull { name ->
                    val ids = name.removePrefix("resume_")
                    val positionMs = prefs[longPreferencesKey(name)] ?: return@mapNotNull ids
                    val record = ResumeRecord.decode(
                        key = ids,
                        encoded = prefs[stringPreferencesKey("meta_$ids")],
                        positionMs = positionMs,
                        durationMs = prefs[longPreferencesKey("duration_$ids")] ?: 0L,
                    )
                    if (record == null) ids else null
                }

            for (ids in doomed) {
                prefs.remove(longPreferencesKey("resume_$ids"))
                prefs.remove(longPreferencesKey("duration_$ids"))
                prefs.remove(stringPreferencesKey("meta_$ids"))
                removed++
            }
        }
        return removed
    }

    // ---- backup -----------------------------------------------------------------------------

    /** Fires on every write, for [SyncWatch]. */
    val changes: Flow<Any> get() = prefs.data

    /** Every stored value under its stored name, for [Backups.collect] and [Backups.plan]. */
    suspend fun rawEntries(): Map<String, Any> {
        liveResume.awaitFolded()
        return prefs.data.first().asMap().mapKeys { it.key.name }
    }

    /**
     * Writes what [writes] returns for the store as it is at that moment, in one edit, so nothing
     * written between reading the file and confirming the restore is overwritten by a stale merge.
     * The history cap is applied after, as after any other resume point.
     * A fresh install holds no removal line, so a place restored there from before a removal made
     * elsewhere is still taken by the next sync.
     */
    suspend fun restoreEntries(
        clears: (Map<String, Any>) -> Set<String> = { emptySet() },
        writes: (Map<String, Any>) -> Map<String, Any>,
    ) {
        liveResume.awaitFolded()
        val updated = prefs.edit { prefs ->
            val now = prefs.asMap().mapKeys { it.key.name }
            val written = writes(now)
            // Upgrades whose old id a list no longer holds: if the restore brings it back, they are carried again.
            val gone = UpgradeTarget.entries.associateWith { target ->
                upgradesDone(prefs, target).filterKeys { !holdsChat(prefs, target, it) }
            }
            for ((name, value) in written) prefs.putRaw(name, value)
            for (name in clears(now)) prefs.remove(stringPreferencesKey(name))
            for ((target, links) in gone) {
                val back = links.keys.filterTo(HashSet()) { holdsChat(prefs, target, it) }
                if (back.isNotEmpty()) setUpgradesDone(prefs, target, upgradesDone(prefs, target) - back)
            }
            if (
                now.isEmpty() &&
                "theme_choice" !in written &&
                written.keys.any { it in Backups.SETTINGS || it == "favorite_chats" || it == "recent_searches" || it.startsWith("resume_") }
            ) {
                prefs[THEME_CHOICE] = ThemeChoice.System.name
            }
            // A correction brought back by a restore is the viewer's choice: a removal noted for it
            // (here or in a synced file) must not undo it, so it is stamped as changed now.
            val at = System.currentTimeMillis()
            for (name in written.keys) {
                if (VideoCorrections.idOf(name) == null) continue
                val id = name.removePrefix(VideoCorrections.PREFIX)
                val gone = longPreferencesKey(SyncDocuments.CORRECTION_REMOVAL_PREFIX + id)
                if (prefs[gone] != null) {
                    prefs.remove(gone)
                    prefs[longPreferencesKey(SyncDocuments.CORRECTION_AT_PREFIX + id)] = at
                }
            }
            // A place brought back likewise: its removal goes, and it is dated past it, or the next sync
            // takes it again.
            for (name in written.keys) {
                val ids = name.removePrefixOrNull("resume_")?.takeIf(::isPlaceKey) ?: continue
                removedHere.remove(ids)
                val line = longPreferencesKey(SyncDocuments.RESUME_REMOVAL_PREFIX + ids)
                val removedAt = prefs[line] ?: continue
                prefs.redate("meta_$ids", ids, maxOf(at, minOf(removedAt + 1, at + SyncDocuments.MAX_SKEW_MS)))
                prefs.remove(line)
            }
            evictOldestHistory(prefs)
        }
        notifyLaunchFlags(updated)
    }

    /**
     * Forgets where one video was left: this copy's place, and the place of any other copy of the
     * same video ([VideoCopies.sameVideo]), so Start over or Mark as watched on one copy does not
     * leave another's older place to resume from. [item] names the video when this copy has no
     * place of its own to read it from (Start over on a copy never played). [repeatOf] is for a
     * player forgetting again what it forgot at that time ([FinishedHere.forgetAgain]): a removal is
     * noted only for a place really there, and a place saved since (a rewatch elsewhere) stays.
     */
    suspend fun clearResumePosition(chatId: Long, messageId: Long, item: MediaItem? = null, owner: AccountStamp? = null, copies: List<MediaItem> = emptyList(), repeatOf: Long? = null) = owned(owner) {
        val folder = activeWriteFolder(owner)
        liveResume.awaitFolded(folder)
        val ownerCheck = owner ?: currentCoroutineContext()[AccountOwner]?.stamp
        if (ownerCheck != null && ownerCheck != Accounts.stamp) return@owned
        liveResume.seal(folder, chatId, messageId, System.currentTimeMillis())
        var playedItem: MediaItem? = item
        prefs.edit {
            val played = item ?: recordOf(it, chatId, messageId, null)?.toMediaItem()
            playedItem = played
            fun forget(chat: Long, message: Long) {
                val stored = it[resumeKey(chat, message)] != null
                if (repeatOf != null && stored && savedAfter(it, chat, message, repeatOf)) return
                if (repeatOf == null || stored) noteRemoved(it, progressKey(chat, message))
                it.remove(resumeKey(chat, message))
                it.remove(durationKey(chat, message))
                it.remove(metaKey(chat, message))
            }
            forget(chatId, messageId)
            if (played != null) forgetCopies(it, played, repeatOf)
            // Copies the caller names, found by code or id where sameVideo cannot tell (a bare-code copy).
            for (copy in copies) {
                if (copy.chatId == chatId && copy.messageId == messageId) continue
                forget(copy.chatId, copy.messageId)
            }
            SyncRemovals.prune(it)
        }
        val matchPlayed = playedItem
        liveResume.clearMatching(folder) { cur ->
            (cur.chatId == chatId && cur.messageId == messageId) ||
                (matchPlayed != null && cur.description != null &&
                    ResumeRecord.decode(progressKey(cur.chatId, cur.messageId), cur.description, 0L, 0L)?.let { VideoCopies.sameVideo(matchPlayed, it) } == true)
        }
    }

    /**
     * "Remove from Continue watching" for a card that may stand for several copies of one video
     * ([HomeRows.foldCopies]): every copy goes, in one edit, so none comes up in its place.
     */
    suspend fun clearResumeCopies(record: ResumeRecord) {
        val folder = activeWriteFolder()
        liveResume.awaitFolded(folder)
        val copies = HomeRows.copiesOf(record, continueWatching.first())
        val copyKeys = copies.mapTo(HashSet()) { progressKey(it.chatId, it.messageId) }
        prefs.edit {
            val at = System.currentTimeMillis()
            for (copy in copies) {
                noteRemoved(it, progressKey(copy.chatId, copy.messageId), at)
                it.remove(resumeKey(copy.chatId, copy.messageId))
                it.remove(durationKey(copy.chatId, copy.messageId))
                it.remove(metaKey(copy.chatId, copy.messageId))
            }
            SyncRemovals.prune(it, at)
        }
        liveResume.clearMatching(folder) { progressKey(it.chatId, it.messageId) in copyKeys }
    }

    /**
     * Remove from history, for the places of [ids] ([progressKey]s): every line of each (the
     * place, the length, the description and the sync delays) taken out in one edit and handed
     * back as stored, so Undo ([putBackResume]) writes exactly them again. An id with nothing
     * stored is skipped, so removing the same card twice takes nothing the second time.
     * [removedAt] dates an id's removal other than now: a cleanup of places already finished dates
     * each just after the place it takes, so a newer rewatch elsewhere stays.
     */
    suspend fun takeResume(ids: Collection<String>, removedAt: Map<String, Long> = emptyMap()): Map<String, Any> {
        if (ids.isEmpty()) return emptyMap()
        val folder = activeWriteFolder()
        liveResume.awaitFolded(folder)
        val wanted = ids.toHashSet()
        // A tick still on its way from the player must not write the place back after this.
        val sealAt = System.currentTimeMillis()
        for (id in wanted) {
            val chat = id.substringBefore('_').toLongOrNull() ?: continue
            val message = id.substringAfter('_', "").toLongOrNull() ?: continue
            liveResume.seal(folder, chat, message, sealAt)
        }
        val taken = LinkedHashMap<String, Any>()
        val activeLive = liveResume.overlayFor()
        if (activeLive != null && progressKey(activeLive.chatId, activeLive.messageId) in wanted) {
            val key = progressKey(activeLive.chatId, activeLive.messageId)
            taken["resume_$key"] = activeLive.positionMs
            if (activeLive.durationMs > 0L) taken["duration_$key"] = activeLive.durationMs
            if (activeLive.description != null) taken["meta_$key"] = activeLive.description
        }
        prefs.edit { prefs ->
            // Collected before anything is removed: the map cannot be walked while it is written.
            val doomed = prefs.asMap().entries.filter { (key, _) ->
                val ids = RESUME_LINES.firstNotNullOfOrNull { key.name.removePrefixOrNull(it) }
                ids != null && ids in wanted
            }
            val at = System.currentTimeMillis()
            // Noted first: the place's own time is read before its lines go.
            for ((key, _) in doomed) key.name.removePrefixOrNull("resume_")?.takeIf(::isPlaceKey)?.let { noteRemoved(prefs, it, removedAt[it] ?: at) }
            for ((key, value) in doomed) {
                if (key.name !in taken) taken[key.name] = value
                prefs.remove(key)
            }
            SyncRemovals.prune(prefs, at)
        }
        liveResume.clearMatching(folder) { progressKey(it.chatId, it.messageId) in wanted }
        return taken
    }

    /**
     * Notes a removal for the other devices of places this one may not hold ([HistoryEdits.markWatched]).
     * Answers the [ids] that had no note before, which Undo forgets again ([forgetResumeRemovals]).
     */
    suspend fun noteResumeRemovals(ids: Collection<String>, at: Long): List<String> {
        val fresh = ArrayList<String>()
        prefs.edit { prefs ->
            fresh.clear()
            for (id in ids) {
                if (prefs[longPreferencesKey(SyncDocuments.RESUME_REMOVAL_PREFIX + id)] == null) fresh += id
                noteRemoved(prefs, id, at)
            }
            SyncRemovals.prune(prefs, at)
        }
        return fresh
    }

    suspend fun forgetResumeRemovals(ids: Collection<String>) {
        if (ids.isEmpty()) return
        removedHere.keys.removeAll(ids.toSet())
        prefs.edit { prefs -> for (id in ids) prefs.remove(longPreferencesKey(SyncDocuments.RESUME_REMOVAL_PREFIX + id)) }
    }

    /**
     * Undo for [takeResume]: the lines put back as they were, the card's place and its spot in
     * the order included. A video played again since keeps its newer place: an older one written
     * over it would move the viewer back. The history cap applies after, as after any place.
     */
    suspend fun putBackResume(taken: Map<String, Any>, stamps: Map<String, Long> = emptyMap()) {
        if (taken.isEmpty()) return
        liveResume.awaitFolded()
        prefs.edit { prefs ->
            val byIds = taken.entries.groupBy { (name, _) -> RESUME_LINES.firstNotNullOfOrNull { name.removePrefixOrNull(it) }.orEmpty() }
            for ((ids, lines) in byIds) {
                if (ids.isEmpty()) continue
                val then = ResumeRecord.updatedAtOf(taken["meta_$ids"] as? String) ?: Long.MIN_VALUE
                val now = prefs[stringPreferencesKey("meta_$ids")]?.let(ResumeRecord::updatedAtOf)
                if (prefs[longPreferencesKey("resume_$ids")] != null && now != null && now > then) continue
                for ((name, value) in lines) prefs.putRaw(name, value)
                stamps["meta_$ids"]?.let { prefs.redate("meta_$ids", ids, it) }
                // Back: its removal no longer stands (HX96 review).
                removedHere.remove(ids)
                prefs.remove(longPreferencesKey(SyncDocuments.RESUME_REMOVAL_PREFIX + ids))
            }
            evictOldestHistory(prefs)
        }
    }

    private fun MutablePreferences.redate(name: String, ids: String, at: Long) {
        val key = stringPreferencesKey(name)
        val r = this[key]?.let { ResumeRecord.decode(ids, it, 0L, 0L) } ?: return
        this[key] = ResumeRecord.encode(
            r.fileId, r.title, r.chatTitle, r.sizeBytes, r.durationSec, at, r.localPath, r.state, r.fileName, r.caption,
        )
    }

    companion object {
        /** The device's own note that a stored Full came with a backup. */
        const val EFFECTS_CARRIED = "effects_carried"

        /** What one video's place is kept in, each followed by its [progressKey]. */
        private val RESUME_LINES = listOf("resume_", "duration_", "meta_", "delay_")

        /**
         * The file name Android's `preferencesDataStore("tmplayer")` delegate has always used, in
         * `filesDir/datastore/`. Keeping it is what keeps an upgraded install's settings.
         */
        const val FILE_NAME = "tmplayer.preferences_pb"

        /** Beside the settings file: which locks it held ([LockMemory]). */
        private const val LOCKS_SUFFIX = ".locks"

        /**
         * Optional listener invoked when device lock-on-open/kids-lock or per-profile `openLastChat`
         * changes on a disk-backed store, so the Android shell can mirror 1-byte synchronous launch
         * flags without waiting on DataStore during frame-1 startup.
         */
        @Volatile
        var onLaunchFlagsChanged: ((folder: String?, hasLockOnOpen: Boolean, openLastChat: Boolean) -> Unit)? = null

        /** The store [openDataStore] opened: the one whose launch flags are mirrored. */
        @Volatile
        private var mirroredStore: DataStore<Preferences>? = null

        /** Whether the app asks for its PIN before Home shows: the lock on open, or the kids lock in force. */
        fun launchLockedOf(prefs: Preferences): Boolean {
            val pinSet = prefs[APP_PIN] != null
            return (pinSet && prefs[LOCK_ON_OPEN] == true) || KidsLock.inForce(prefs[KIDS_LOCK] == true, pinSet)
        }

        /** Whether the Tips card may show on Home: the tour was never taken or turned down. */
        fun tipsDue(state: TourState): Boolean = state == TourState.Never

        /**
         * Opens the store at [file]. Call once per process and share the result. The account's
         * keys are the open profile's ([AccountScopedDataStore], HX88), and the 24-byte
         * [LiveResumeHeartbeat] crash file lives beside [file], scoped per profile.
         */
        fun openDataStore(file: File): DataStore<Preferences> =
            AccountScopedDataStore.opened(
                openSafeDataStore(file, LockMemory(File(file.path + LOCKS_SUFFIX), APP_PIN, LOCK_ON_OPEN, KIDS_LOCK)),
            ).also { store ->
                mirroredStore = store
                LiveResumeHeartbeat.bindCrashFile(
                    store,
                    File(file.parentFile ?: File("."), LiveResumeHeartbeat.FILE_NAME),
                )
            }

        /** Whether launch should skip the chat list, given what is remembered and the setting. */
        fun autoOpenChatId(lastChatId: Long, enabled: Boolean): Long? =
            if (enabled && lastChatId != 0L) lastChatId else null

        /**
         * How many half-watched videos are kept before the oldest start dropping off.
         *
         * The resume history only. Downloads are not capped: see [noteDownload].
         */
        const val MAX_HISTORY = 200

        fun progressKey(chatId: Long, messageId: Long) = ProgressKeys.of(chatId, messageId)
    }
}

