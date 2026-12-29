# TV key ownership

One table says what each remote key means in each TV context, so two screens never claim the same
key. Written by WP-69 of the UX plan; the test is
`app/src/test/java/com/tmplayer/tvux/TvKeyOwnershipTest.kt`.

Read it before binding a key on Android TV or Fire TV (web TV keys follow in `webapp/src/tv/remote.ts`
where they apply). A new binding, or a key that changes meaning, edits its row here and its test in
the same change.

## How to read it

- A cell marked "today" is what the code does now and a test pins it.
- A cell naming a WP changes there: that package updates this row and turns the cell into a test.
- The last column is the fallback for a remote that lacks the key: everything reachable with the
  arrows and OK alone.
- "Row down" is the player's transport row hidden, "row up" is it shown.
- A tile acts on Menu on the key down (`Holdable.kt`); the player acts on it on the key up where the
  quirk says so (Fire TV), so that a held Menu can still become the handover. A test of a Menu
  binding sends both the down and the up. A keyboard's Shift+F10 equals Menu on a phone or tablet
  (`Holdable.kt`).

## The table

| Key | Bar | Tile, chat row, picker tile | Long list, nothing focused | Settings rail and pane | Player, row down | Player, row up | Player panels (More, pickers) | Arrows-and-OK fallback |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Menu | account menu, on release (today) | item options (today) | account menu where the bar is shown, else the profile picker with two profiles or more (today) | the profile picker with two profiles or more, as no bar is shown there (today) | player menu where the quirk says so (today) | player menu (today) | closes the panel (today, check) | OK on the picture; long OK on a tile; the video grid header's "Options for {name}" button (WP-14); the details page's buttons; More button |
| Info | nothing | item options (today) | nothing | nothing | details on a short Info, report stutter on a held one (today; the first short Info says so once through the hint registry, WP-21) | same | nothing | long OK; More, Help (today, WP-89) |
| Long OK | picture: account menu (today, plain OK does the same) | item options (today) | nothing | nothing | the "open with" chooser after 1.5 s, only when the press began over the bare picture (WP-19, today) | plain OK (WP-19, today) | nothing | More, Open in another app |
| Back | leaves to Home or exits (today); in the reviewer demo, Home's bar leaves the demo to the sign in (CP35, `TvKeyOwnershipTest`) | to the bar, or to the top first in the chat list and the video grid once more than 2 screens down (today, WP-12) | top first, then leave (today, WP-12) | pane to rail (a sub-page closes first), rail out (today, WP-07, `SettingsPaneTvFocusTest`) | leave (today) | row down; a row that came by itself at the start does not count, Back leaves (`BackStopsThePlayerTest`) | closes the panel, focus on its opener | n/a |
| Search | TV search (today) | TV search (today: the browse shell answers it, a chat's videos and Downloads go to it from `MainActivity`, WP-22) | TV search (today, WP-22) | nothing | nothing | nothing | nothing | the bar's Search tab |
| CC, Audio | nothing | nothing | nothing | nothing | CC toggles subtitles (last used track, or off), a second press within 3 s or a held CC opens the picker (WP-19, today); Audio opens its picker (today) | same | nothing | the row's subtitle and audio buttons |
| Page, Channel | nothing | screenful (today, WP-12; Fast forward and Rewind too) | screenful (today, WP-12) | section jump: first row of the next section, Up: this section then the one before (today, WP-75, `SettingsPaneTvFocusTest`) | Page: chapter, or 60 s without chapters, once per press (WP-18); Channel: previous or next video (today) | same | group jump in More (WP-20) | Back to top; row buttons; More entries (today, WP-89) |
| Play/Pause, Stop | nothing | nothing | nothing | nothing | toggle (today); Stop leaves (today) | same | Play/Pause, Play, Pause and Stop still work under the panel and the pickers (WP-19, today) | OK on the play button |
| Left, Right hold | move (today, tested on tiles only) | move, stale repeats dropped (WP-13) | same | rail and pane: move, stale repeats dropped; Right or OK on the rail enters the pane (today, WP-07) | 10 s, live ramp, gated (WP-18); with the scan option (WP-79, behind Settings, off) a held key from its 3rd repeat moves the bar's thumb and a time card and seeks once on release | bar: 10 s, ramped scrub, stale repeats dropped, one commit (WP-18); a scan under way keeps the keys | move | n/a |
| Rewind hold | nothing | screenful (today, WP-12) | screenful (today, WP-12) | nothing | jump back, ramped (today); with the scan option (WP-79, behind Settings, off) it scans like a held Left | same | group jump in More (WP-20) | Left |
| Any key, paused 10 s on a TV | n/a | n/a | n/a | n/a | the row goes away and nothing takes its place, no text (WP-21): any key but Play/Pause, Play, Pause, Stop, Fast forward, Rewind, Next, Previous, CC and volume only raises the row, the play disc holding the remote, its repeats and release taken too (PB2-03, `PlayerRemoteKeys.PausedRowKeys`): Back does not leave, the arrows do not seek, OK does not resume | n/a | n/a | n/a |

## Player actions without a key

Nothing in the television's player works only through a key the Google TV remote lacks or a hold
nobody sees (WP-89, designer M3). Each action a key does has a path with the arrows and OK: a row
button (Down from the scrub bar, then Left or Right) or a line of More (the row's last button).
`PlayerKeyFallbackTest` holds the list.

| Action | Key | Arrows and OK |
| --- | --- | --- |
| Subtitles on, off or the picker | CC | the row's Subtitles button |
| Audio track | Audio | the row's Audio button |
| Speed, and 2x while held | held Fast forward | the row's Speed button; More, Speed |
| Previous and next video | Channel keys | the row's Previous and Next buttons, while there is one to go to and Settings, Playback has not hidden them (then the Episodes button's list, for a series) |
| A chapter, or a minute | Page keys | More, Next chapter and Previous chapter (a file with chapters); Left and Right otherwise |
| Details | Info | More, Playback details |
| Report a stutter | held Info | More, Report stutter |
| The handover to another app | long OK, held Menu | More, Open in another app (left off for a chat that restricts saving) |
| Zoom out and in (50 to 400 per cent, one step a press, back to the fit at 100) | Zoom in and Zoom out keys, where a remote has them (T15) | More, Zoom out and Zoom in (kept open so they can be pressed again), and Reset zoom once the picture is off the fit |
| Stop | Stop | Back |
| The keys themselves | none | More, Remote keys |

## What the code does today, beyond the table

Found while pinning the table (WP-69):

- **Held Menu and held OK in the player.** A held Menu hands the video to another app
  (`isLongPressOnTheVideo`, `openInAnotherApp`, a chooser, never a direct launch). On a television a
  held OK does it only after 1.5 s and only when the press began over the bare picture (row down,
  no skip pill, no next-up card, no offer): with the row up a held OK is a plain OK, so a slow press
  on a button never leaves the app (WP-19).
- **Skip pill (WP-19).** Row down: OK skips while the pill shows (its second line reads "OK to
  skip"); Up raises the row and never skips. Row up: the pill is focusable, Up from the scrub bar
  lands on it (its line reads "Up, then OK to skip" until the remote is there), OK skips, Down goes
  back to the bar. A Previous episode button stands left of Next on the row while the chat has an
  earlier episode.
- **Sponsor card at the end (S3b).** Once the last video has ended (nothing playing next by itself,
  no queue), the end screen's Watch again keeps the remote and OK; the sponsor card in the bottom end
  corner never takes focus by itself. Right or Down walks onto its Sponsor button, then OK opens the
  sponsor dialog; Left or Up walks back to Watch again. Back puts the card away, counted as Remind me
  (a 10 s Undo line takes the remote), and the next Back leaves (`PlayerSponsorRule.key`,
  `PlayerSponsorTest`). While the shared end screen (HX107, below) is up, the card is not offered on
  a television: its rows need Right and Down (2026-12-07 integration of the 3 Dec batch; a place
  for the card inside the end screen is the owner's call).
- **Engine chip (T9, popover 2026-12-12).** Row up: the chip in the top right corner ("Auto HW",
  "Auto SW", "HW", "SW") is reached with Up from the play disc (two Ups from the scrub bar; while a
  skip pill is up the bar's Up is the pill's, as above) and Down goes back to the disc. OK opens a
  small popover with Auto, HW and SW; focus starts on the current row, Up and Down move, OK picks,
  and Back closes it and returns focus to the chip (`EnginePopoverFocusTest`). Up from the disc is the chip's even while "Back to" or a
  subtitle offer stands, which take Up everywhere else (`PlayerControls.upReachesEngineChip`, Mi TV 2026-12-06). The lag offer ("Choppy? Try software
  decoder") takes the remote like any offer: OK takes it, Back puts it away.
- **Panels.** Only the More panel closes on Menu (where the quirk says so); the track pickers hand
  every key to their own view. In the More panel on a TV, Page Up and Page Down (and Channel,
  Fast forward, Rewind) jump between its groups (`PlayerMorePanel`, `PlayerMenu.pageTarget`, WP-20):
  down to the next group's first line, up to this group's first line, then the one before.
- **Subtitle file browser (TV).** A page of the subtitles panel (`SubtitleBrowserSheet`), no key of its
  own: Up and Down walk the lines, OK opens a folder or loads a file, Back goes up one folder and
  lands on the folder it left, then to the volumes, then leaves (to the track list, or closes when
  opened from More). Page and Channel keys jump a screenful through `pageKeys`, as in every long list.
  Reached without a key: the subtitles panel's "Browse files" line, and More, Load a subtitle file
  where the television has no system picker.
- **Stop, Channel and Media Next, Previous and Skip.** Stop saves the place and leaves like Back.
  Channel up and down, Next, Previous and Skip step the video (`PlayerRemoteKeys.episodeStep`), once
  per press. Page Up and Page Down step a chapter, or a minute without
  chapters, once per press, on a TV only (`PlayerRemoteKeys.pageStep`, WP-18). On a phone, a tablet,
  a Chromebook, the desktop and the web a keyboard's Page Up and Page Down are the previous and next
  episode (`PlayerKeyMap`, the desktop's `PlayerKeys`), as the desktop and the web had them before
  WP-28; with none to go to the player says so. One meaning per kind of device: the chapter step is
  a television remote's only, whatever sent the key there (PB-03).
- **Info.** A short Info (released before the long press) shows the details; a held Info reports a
  stutter.
- **Select in a chat's grid.** A tile's menu (held OK or Menu) has Select: that video is ticked, OK
  ticks more, the bar downloads them or marks them watched, and Back leaves the mode.
- **Home's sync question.** It stands under Continue watching: Down from that row reaches it, and
  the remote never lands on it by itself.
- **Menu elsewhere.** Besides the tile (`Holdable.kt`) and the player: the profile picker's tiles
  (options, on key up), the Add chats rows (star), and `MainActivity.onKeyUp`, which opens the
  profile picker for a Menu nobody took when the device has two or more profiles. Since WP-02 that
  fallback opens the account menu first (`TvBarSignals.askAccountMenu()`, answered by the bar for every
  profile count) and keeps the picker for where no bar is shown (Settings, a phone). The bar
  (`TvTopBar.kt`) takes Menu on its release while the remote is inside it, and the account menu
  (`TvMenu.kt`, `closeOnMenu`) closes on a Menu release; a tile's Menu is never seen by either, since
  `Holdable.kt` takes both its press and its release.
- **Left and Right.** The table's "move (today)" is tested on tiles. In the player (WP-18) a TV
  remote jumps 10 s both ways over the bare picture (`PlayerRemoteKeys.remoteBaseMs`; a phone's
  keyboard keeps 5 back and 10 forward, and `Skip.BACK_MS` still feeds Media3 and the
  notification), a held key ramps through `RemoteQuirks.holdStepMs` (x1, x3 after 2 s, x6 after
  5 s, capped at a 200th of the length, 10 s to 120 s) behind the 150 ms gate, and the pace shows
  beside the total, to one decimal. On a TV's focused bar `FineTimeBar.onKeyDown` takes the same
  steps, drops stale
  repeats, and Media3 commits one seek a second after the last key (`FineTimeBarKeysTest`).
  The scan option (WP-79, Settings, off by default) turns a held Left, Right or Rewind, from its
  3rd repeat, into a scrub of the bar's thumb with a time card and no frames fetched; the seek
  lands once when the key is let go, or 400 ms after the last repeat (`RemoteScan`).
- **The pause hide (WP-21).** Paused 10 s on a television, the row goes and nothing takes its
  place (no text over the picture, by the owner's choice), so the first key only brings the row back (PB2-03); with the row up the keys
  are the row's again, so Back puts the row down and the next Back leaves.

- **An episode's hold on a show's page (HX108).** Held OK on an episode card opens its menu (Mark this
  and earlier as watched, Mark following as watched, each with its episode count); the first line takes
  the remote, Down reaches the next, and OK on a line asks "Mark N episodes as watched?" before it marks
  (a remote cannot reach an Undo line). Plain OK still plays; Cancel and Back close. Pinned by
  `EpisodeMarksMenuTest` (app). A show with nothing to mark (one episode, or all watched) opens nothing.

- **One menu for a video (UX-B), and Select (UX-A).** Held OK, Menu or Info on a video opens the same
  lines on every page: Play or Resume, Details, Select (a chat's grid and History), Watched, Watch later,
  list, download, the page's Remove, the rest under More past 8 lines. Select ticks that card: OK ticks
  more, Back leaves choosing and the remote stays on the card. A search result's Menu or held OK opens
  its menu (a show's: the show menu) and never plays (`holdKeys` on the top card, `holdable` on a poster).
  On a phone a hold ticks and the bar's dots open the menu.
- **Options without a Menu key (WP-14).** A video tile and a History row keep Menu, Info and a held OK
  for their options (`Holdable.kt`) and OK plays at once. A remote with none of those (Google TV)
  has the "Options for {name}" button in the video grid's header (beside Sort, hidden until a tile
  has had the remote; it brings the tile into view first and opens the same menu), the details
  page's one row (Play, Download, Trailer, Watch later, Watched, More, one Right apart; Down goes to
  the versions or seasons and Up comes back to the button left; Add to list is in More), and
  the hint "Hold OK or press Menu for options" for its first five focuses
  (`HintIds.TILE_OPTIONS`, through the hint registry), said in the strip at the foot of the page
  (`TvFootStrip`: a chat's grid, Home, History) so it lies over no card; Home says a name there too
  when its card cut it. Watch later is no tab in the TV bar: it is
  in the account menu and in History. Web TV: a held OK or the context key opens the card menu,
  and the chat page's header has the same Options button (`ui/CardMenu.tsx`); Back from a menu it
  opened lands on the card, as on Android. The Options button is the video grid's only
  (`MediaGridScreen`): it does not scroll a web grid first, since the card menu carries its video.
  Search results and list tiles have no tip and no pill (Home's and History's have the hint, no pill): they rely on Menu or a held OK (and
  the details page's row), so a Google TV remote reaches their options from the video's page.

- **The end screen (HX107).** After the last video, or a single one, with no next episode to play
  by itself, the shared `PlayerEndScreen` (`PlayerEndHost` over the status sheet) takes the keys, no
  key is bound for it: focus starts on Replay, Left and Right move between Replay and Back and along a
  row, Down from either goes to the first card of the first row (and to a "Next: episode" button first
  when Autoplay next is off), Up and Down walk the rows, OK plays or replays, Back leaves to where the
  player was opened from (`leaveByBack`), and the content scrolls to the focused card. Pinned by
  `PlayerEndHostTest` (TV) and the desktop `PlayerEndScreenTest`.

- **Settings pane, arrows (Mi TV 2026-12-07).** Up that no row takes and that finds nothing above it in
  the page goes to the header's Find a setting, so a button over the first row (Free up space over Storage
  location) is reached first. About's privacy paragraph takes the remote like a row; while it runs past
  the pane, Down and Up move it a little more than half a screen before focus may leave
  (`TvReadableNote`). While more follows, the pane's foot fades over the next row and a bar at its end edge shows the place; the
  focused row stays above the fade (`MoreBelow`), and no row is drawn cut under the header.
  Pinned by `SettingsPaneTvFocusTest`.
- **Key prompts (TMDB, OMDb).** The field follows the text field rule below (OK opens the keyboard
  when it is let go, never on its press: the keyboard took the press's release as a key); the
  keyboard's Done, or Enter, puts the remote on OK, and the panel stands above the keyboard while it
  is up (`TvKeyDialogTest`).

- **Search inside a folder.** The Folder pill stands after Filters. OK on it opens a row of folder pills
  under the line; OK on a folder searches it. With a folder chosen the pill carries its name and OK lets it
  go. "Search the rest of" the folder leads the count line, as "Search my other chats" does. No new key.

- **The folder rail on Chats** (only with Telegram folders). Up and Down walk All chats and the
  folders and read nothing; Down on the last stays. OK, or the key towards the list (Right, Left in a
  right to left language), opens a folder and moves to its first chat; an empty one keeps the rail,
  and pressing towards the list again reaches its button. The key away from the list does nothing.
  Back and Up from the top behave as on the rest of the page. No new key.

- **Text fields (2026-12-29).** On a television a field is closed or typing (`TvFieldState`,
  `Modifier.tvField` in `ui/.../components/FieldDpad.kt`). Closed, it is read only: focus alone
  starts no text input session, so no keyboard comes up and none stays attached. OK (or Enter) opens
  it, on the release and only after its own press; Back closes it and the remote stays on the field,
  the next Back leaves; the keyboard's Done or Search closes it, runs the action and moves to the
  first result or the button; the arrows close it and leave. Nothing else opens it, except a sheet
  whose only purpose is typing, once, on entry (a bookmark's note, a new list, Find a setting, the
  sign in's number, code, password and email). The keyboard's Next opens the field it lands on.
  The TV search box and Find a topic keep their own box that opens on OK. Pinned by
  `TvFieldKeyboardTest` and `TvFieldsClosedTest`.

## Who may claim a key today

The test lists, per key, the source files that bind it. A file not on the list that starts binding
the key fails the test: add it here with its context first.

| Key | Bound in |
| --- | --- |
| Menu | `Holdable.kt`, `ProfilePicker.kt`, `AddChatsScreen.kt`, `MainActivity.kt`, `PlayerActivity.kt`, `TvTopBar.kt`, `TvMenu.kt`, `TvAccountSheet.kt` |
| Info | `Holdable.kt`, `PlayerActivity.kt` and `PlayerRemoteKeys.kt` (short Info), `PlaybackMarks.kt` (held) |
| Search | `BrowseScreen.kt`, `MainActivity.kt` (a chat's videos and Downloads, WP-22), `SearchKeyGuard.kt` (swallows it on a phone) |
| Page, Channel | `PageKeys.kt` (every long list: the key names live there only), `PlayerActivity.kt` and `PlayerRemoteKeys.kt` (Channel steps the video, Page a chapter or a minute) |
| Stop | `PlayerActivity.kt`, `PlayerRemoteKeys.kt` |

## Informational cards (2026-12-11)

A card that only informs (the Home migration card, the favourites hint, the first-video tip, the
notifications-off card) has a close button, `CardCloseButton` (`DismissibleCard.kt`), named "Dismiss".
The remote reaches it with the arrows like any button and OK closes it for good (`CardIds`,
`SettingsStore.dismissCard`); focus moves off it first. Back does not close a card: it keeps its own
job (leave, up a level). Cards that ask a question (language, layout, tour offer, device hint) are
answered by their own buttons and are not given a second way out.

## Web TV (Samsung Tizen, LG webOS)

`webapp/src/tv/remote.ts` reads the keys, `focus.ts` owns Back; `tv/test/remote.test.ts` checks them.

| Key | What it does |
| --- | --- |
| Back | closes what is open, a sub page, then to the bar, then Home; on Home's bar it asks whether to leave |
| Play, Pause, Stop, Rewind, Fast forward | the player |
| Next, Previous, Channel up and down | the next and previous video |
| Info, CC | the player's details and subtitles |
| Colour keys | Red Settings, Green Search, Yellow Home, Blue Chats |

Samsung hands a page these keys only once asked for each (`TIZEN_KEYS`, and the same list in `tv/shell`).
