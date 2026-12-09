package com.tmplayer.data

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ShortcutManager
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The one choke point for notifications (HX88): the pure choice of real or neutral, what a flip of
 * the lock does to each kind, and a post while hidden carrying no title of the profile.
 *
 * A plain [android.app.Application], not the app's: App.onCreate starts its own followers on a
 * background thread (ProfileNotifications.follow, and LauncherShortcuts.follow, whose first value,
 * a lock not read yet, takes the chat off the launcher). Late on a busy runner, that removal landed
 * in the middle of a test and renamed its freshly pinned "Night Train" to "Last chat" (release run
 * 48403540151). Each test here starts the follower it means to test itself
 * ([theFollowerLeavesAPinnedChatNamedUntilALockOrASwitch] drives the app's one by hand).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class ProfileNotificationsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @After
    fun tearDown() {
        ProfileNotifications.forgetAll()
    }

    private fun real(title: String): Notification {
        manager.createNotificationChannel(android.app.NotificationChannel("t", "t", NotificationManager.IMPORTANCE_LOW))
        return notificationBuilder(context, "t", NotificationManager.IMPORTANCE_LOW)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText("Episode 4 of a show")
            .build()
    }

    @Test
    fun `the device's notifications are always real, the profile's neutral while hidden`() {
        assertEquals(ProfileNotifications.Choice.Real, ProfileNotifications.choose(hidden = true, kind = ProfileNotifications.Kind.Device))
        assertEquals(ProfileNotifications.Choice.Neutral, ProfileNotifications.choose(hidden = true, kind = ProfileNotifications.Kind.Ongoing))
        assertEquals(ProfileNotifications.Choice.Neutral, ProfileNotifications.choose(hidden = true, kind = ProfileNotifications.Kind.Result))
        assertEquals(ProfileNotifications.Choice.Real, ProfileNotifications.choose(hidden = false, kind = ProfileNotifications.Kind.Result))
    }

    @Test
    fun `on hiding ongoing ones turn neutral and results come down, on showing ongoing ones are real again`() {
        assertEquals(ProfileNotifications.Choice.Neutral, ProfileNotifications.onFlip(hidden = true, kind = ProfileNotifications.Kind.Ongoing))
        assertNull(ProfileNotifications.onFlip(hidden = true, kind = ProfileNotifications.Kind.Result))
        assertEquals(ProfileNotifications.Choice.Real, ProfileNotifications.onFlip(hidden = false, kind = ProfileNotifications.Kind.Ongoing))
        assertEquals(ProfileNotifications.Choice.Real, ProfileNotifications.onFlip(hidden = true, kind = ProfileNotifications.Kind.Device))
    }

    @Test
    fun `the neutral notification carries the app's name and nothing of the profile`() {
        val neutral = ProfileNotifications.neutral(context, real("A private video title"))
        val title = neutral.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        assertEquals(ProfileNotifications.appName(context), title)
        assertNull(neutral.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertFalse(neutral.extras.toString().contains("A private video title"))
        assertEquals("t", neutral.channelId)
    }

    @Test
    fun `a republish while hidden posts the neutral one in place, and the real one when shown`() {
        ProfileNotifications.post(context, 77, real("A private video title"), ProfileNotifications.Kind.Ongoing)
        ProfileNotifications.post(context, 78, real("Downloaded: a private title"), ProfileNotifications.Kind.Result)
        ProfileNotifications.republish(context, hidden = true)
        val shade = shadowOf(manager)
        val ongoing = shade.getNotification(77)
        assertEquals(ProfileNotifications.appName(context), ongoing.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertNull("a result comes down when the profile hides", shade.getNotification(78))
        ProfileNotifications.republish(context, hidden = false)
        assertEquals("A private video title", shade.getNotification(77).extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertTrue(shade.size() >= 1)
    }

    @Test
    fun `a switch takes down the last profile's notifications, the device's stay`() {
        ProfileNotifications.post(context, 81, real("Downloaded: a private title"), ProfileNotifications.Kind.Result)
        ProfileNotifications.post(context, 82, real("An update is ready"), ProfileNotifications.Kind.Device)
        val shade = shadowOf(manager)
        ProfileNotifications.leftProfile(context, open = "pnext1")
        assertNull("the profile left behind its PIN leaves nothing in the shade", shade.getNotification(81))
        assertEquals("An update is ready", shade.getNotification(82).extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    }

    @Test
    fun `signing a profile out takes all of its notifications down`() {
        ProfileNotifications.post(context, 83, real("A private video title"), ProfileNotifications.Kind.Ongoing)
        ProfileNotifications.clearProfile(context)
        assertNull(shadowOf(manager).getNotification(83))
    }

    @Test
    fun `the neutral copy is still dismissed on a tap and still says when it is swiped away`() {
        val delete = android.app.PendingIntent.getBroadcast(context, 1, android.content.Intent("swiped"), android.app.PendingIntent.FLAG_IMMUTABLE)
        val source = notificationBuilder(context, "t", NotificationManager.IMPORTANCE_LOW)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("A private video title")
            .setAutoCancel(true)
            .setDeleteIntent(delete)
            .build()
        val neutral = ProfileNotifications.neutral(context, source)
        assertTrue(neutral.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertEquals(delete, neutral.deleteIntent)
    }

    @Test
    fun `a cold start with the profile hidden takes down the profile's notifications left, the device's stay`() {
        val left = real("Left by the last process").apply { extras.putString(ProfileNotifications.PROFILE_EXTRA, "pa") }
        manager.notify(90, left)
        val update = real("An update is ready").apply { extras.putBoolean(ProfileNotifications.DEVICE_EXTRA, true) }
        manager.notify(91, update)
        // Posted by a version before the markers: taken for a profile's.
        manager.notify(92, real("Unmarked, from an older version"))
        // On a device channel without the marker: the device's.
        manager.createNotificationChannel(android.app.NotificationChannel(AppNotices.CHANNEL_UPDATES, "u", NotificationManager.IMPORTANCE_LOW))
        manager.notify(
            93,
            notificationBuilder(context, AppNotices.CHANNEL_UPDATES, NotificationManager.IMPORTANCE_LOW)
                .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Updated").build(),
        )
        ProfileNotifications.clearLeftBehind(context)
        val shade = shadowOf(manager)
        assertNull(shade.getNotification(90))
        assertNull("unmarked is a profile's unless on a device channel", shade.getNotification(92))
        assertEquals("An update is ready", shade.getNotification(91).extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("Updated", shade.getNotification(93).extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    }

    @Test
    fun `the first run after the upgrade clears the shade once`() {
        context.getSharedPreferences("profile_notifications", Context.MODE_PRIVATE).edit().clear().commit()
        manager.notify(97, real("From the version before"))
        ProfileNotifications.clearOnceAfterUpgrade(context)
        assertNull(shadowOf(manager).getNotification(97))
        manager.notify(98, real("Posted after"))
        ProfileNotifications.clearOnceAfterUpgrade(context)
        assertEquals("Posted after", shadowOf(manager).getNotification(98).extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    }

    @Test
    fun `a flip never brings back the real titles of a job whose owner is no longer open`() {
        val stale = AccountStamp(Long.MAX_VALUE, "ppin01")
        ProfileNotifications.trackForTest(context, 99, real("Saving: a private title"), ProfileNotifications.Kind.Ongoing, stale)
        ProfileNotifications.republish(context, hidden = false)
        assertEquals(ProfileNotifications.appName(context), shadowOf(manager).getNotification(99).extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        ProfileNotifications.trackForTest(context, 100, real("Saved: a private title"), ProfileNotifications.Kind.Result, stale)
        ProfileNotifications.republish(context, hidden = false)
        assertNull(shadowOf(manager).getNotification(100))
    }

    @Test
    fun `a job started under a PIN profile posts nothing of it once another profile is open`() {
        val started = AccountStamp(1L, "ppin01")
        val now = AccountStamp(2L, null)
        assertFalse(ProfileNotifications.mayPost(ProfileNotifications.Kind.Ongoing, owner = started, current = now))
        assertFalse(ProfileNotifications.mayPost(ProfileNotifications.Kind.Result, owner = started, current = now))
        assertTrue("the device's notices are no profile's", ProfileNotifications.mayPost(ProfileNotifications.Kind.Device, owner = started, current = now))
        assertTrue(ProfileNotifications.mayPost(ProfileNotifications.Kind.Ongoing, owner = now, current = now))
        // Posted for an owner that is not the open profile's turn: nothing reaches the shade.
        ProfileNotifications.post(context, 95, real("Saving: a private title"), ProfileNotifications.Kind.Ongoing, owner = AccountStamp(Long.MAX_VALUE, "ppin01"))
        assertNull(shadowOf(manager).getNotification(95))
    }

    @Test
    fun `a profile's posted notification carries its profile, its neutral copy too`() {
        ProfileNotifications.post(context, 96, real("A private video title"), ProfileNotifications.Kind.Ongoing)
        val posted = shadowOf(manager).getNotification(96)
        assertTrue(posted.extras.containsKey(ProfileNotifications.PROFILE_EXTRA))
        assertTrue(ProfileNotifications.neutral(context, posted).extras.containsKey(ProfileNotifications.PROFILE_EXTRA))
    }

    // From LauncherShortcutsTest.
    // WP-42: the launcher's shortcuts open their screens, the last chat is published only while the
    // profile is not hidden, and nothing is published below Android 7.1.

    private val contextLauncherShortcuts: Context get() = ApplicationProvider.getApplicationContext()

    private fun published() = contextLauncherShortcuts.getSystemService(ShortcutManager::class.java).dynamicShortcuts

    @Test
    fun theRuleIsPure() {
        assertEquals(
            listOf("continue", "search", "downloads", "last_chat"),
            LauncherShortcuts.planIds(hidden = false, lastChatId = 7L, lastChatTitle = "Night Train"),
        )
        // Hidden profile: the chat's name stays off the launcher.
        assertEquals(
            listOf("continue", "search", "downloads"),
            LauncherShortcuts.planIds(hidden = true, lastChatId = 7L, lastChatTitle = "Night Train"),
        )
        // Nothing to name: no chat shortcut.
        assertFalse("last_chat" in LauncherShortcuts.planIds(false, 0L, "x"))
        assertFalse("last_chat" in LauncherShortcuts.planIds(false, 7L, null))
        assertFalse("last_chat" in LauncherShortcuts.planIds(false, 7L, "  "))
    }

    @Test
    @Config(sdk = [30])
    fun eachShortcutOpensItsScreen() {
        LauncherShortcuts.publish(contextLauncherShortcuts, 7L, "Night Train", hidden = false)
        val byId = published().associateBy { it.id }
        assertEquals(setOf("continue", "search", "downloads", "last_chat"), byId.keys)
        assertEquals(LauncherShortcuts.OPEN_CONTINUE, byId.getValue("continue").intent!!.getStringExtra(MainActivity.EXTRA_OPEN))
        assertEquals(LauncherShortcuts.OPEN_SEARCH, byId.getValue("search").intent!!.getStringExtra(MainActivity.EXTRA_OPEN))
        assertEquals(MainActivity.OPEN_DOWNLOADS, byId.getValue("downloads").intent!!.getStringExtra(MainActivity.EXTRA_OPEN))
        assertEquals(7L, byId.getValue("last_chat").intent!!.getLongExtra(BackgroundChecks.EXTRA_OPEN_CHAT, 0L))
        assertEquals("Night Train", byId.getValue("last_chat").shortLabel.toString())
        for (shortcut in byId.values) assertEquals(MainActivity::class.java.name, shortcut.intent!!.component?.className)
    }

    @Test
    @Config(sdk = [30])
    fun locking_a_pin_profile_takes_the_chat_off() {
        LauncherShortcuts.publish(contextLauncherShortcuts, 7L, "Night Train", hidden = false)
        assertTrue(published().any { it.id == "last_chat" })
        LauncherShortcuts.publish(contextLauncherShortcuts, 7L, "Night Train", hidden = true)
        assertFalse(published().any { it.id == "last_chat" })
        assertEquals(3, published().size)
    }

    private fun pinned() = contextLauncherShortcuts.getSystemService(ShortcutManager::class.java).pinnedShortcuts

    @Test
    @Config(sdk = [30])
    fun a_copy_pinned_to_the_home_screen_loses_the_chat_name_SEC2_03() {
        val manager = contextLauncherShortcuts.getSystemService(ShortcutManager::class.java)
        LauncherShortcuts.publish(contextLauncherShortcuts, 7L, "Night Train", hidden = false)
        // The viewer dragged the chat's shortcut to the home screen.
        manager.requestPinShortcut(published().first { it.id == "last_chat" }, null)
        assertEquals("Night Train", pinned().first { it.id == "last_chat" }.shortLabel.toString())

        LauncherShortcuts.removeLastChat(contextLauncherShortcuts)
        val left = pinned().first { it.id == "last_chat" }
        assertEquals(com.tmplayer.i18n.L.chatsLastShortcut, left.shortLabel.toString())
        assertEquals(com.tmplayer.i18n.L.chatsLastShortcut, left.longLabel.toString())
        assertFalse(left.intent!!.hasExtra(BackgroundChecks.EXTRA_OPEN_CHAT))
        assertFalse(published().any { it.id == "last_chat" })

    }

    @Test
    @Config(sdk = [30])
    fun publishing_while_hidden_unnames_a_pinned_copy_too_SEC2_03() {
        val manager = contextLauncherShortcuts.getSystemService(ShortcutManager::class.java)
        LauncherShortcuts.publish(contextLauncherShortcuts, 7L, "Night Train", hidden = false)
        manager.requestPinShortcut(published().first { it.id == "last_chat" }, null)
        LauncherShortcuts.publish(contextLauncherShortcuts, 7L, "Night Train", hidden = true)
        val left = pinned().first { it.id == "last_chat" }
        assertEquals(com.tmplayer.i18n.L.chatsLastShortcut, left.shortLabel.toString())
        assertFalse(left.intent!!.hasExtra(BackgroundChecks.EXTRA_OPEN_CHAT))
    }

    @Test
    fun theLastChatStaysOffWheneverAnythingHidesIt() {
        val open = AppLockSettings()
        assertFalse(LauncherShortcuts.hiddenFor(open, profileHidden = false, profileHasPin = false, mayWrite = true))
        // A lock not read yet: hidden, never open.
        assertTrue(LauncherShortcuts.hiddenFor(null, false, false, true))
        // A locked or away profile; a profile with a PIN even unlocked (its chat names are its own).
        assertTrue(LauncherShortcuts.hiddenFor(open, profileHidden = true, profileHasPin = true, mayWrite = true))
        assertTrue(LauncherShortcuts.hiddenFor(open, profileHidden = false, profileHasPin = true, mayWrite = true))
        // The app lock asking when the app opens, and the kids lock, as the widget has it.
        assertTrue(LauncherShortcuts.hiddenFor(AppLockSettings(pinSet = true, onOpen = true), false, false, true))
        assertTrue(LauncherShortcuts.hiddenFor(AppLockSettings(pinSet = true, kids = true), false, false, true))
        // Outside writes refused.
        assertTrue(LauncherShortcuts.hiddenFor(open, false, false, mayWrite = false))
        // A PIN set without "ask when the app opens" hides nothing by itself.
        assertFalse(LauncherShortcuts.hiddenFor(AppLockSettings(pinSet = true), false, false, true))
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { what }
            Thread.sleep(20)
        }
    }

    @Test
    @Config(sdk = [30])
    fun theFollowerTakesTheChatOffWithTheLockOnOpenAndAtProcessStart() {
        val store = SettingsStore(contextLauncherShortcuts)
        kotlinx.coroutines.runBlocking {
            store.setPin("1234")
            store.setLockOnOpen(true)
        }
        // An earlier run left the chat on the launcher.
        LauncherShortcuts.publish(contextLauncherShortcuts, 7L, "Night Train", hidden = false)
        assertTrue(published().any { it.id == "last_chat" })
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        val job = LauncherShortcuts.follow(contextLauncherShortcuts, scope)
        waitUntil("the chat shortcut is removed") { published().none { it.id == "last_chat" } }
        // Only the chat: the three generic shortcuts hold no content of the profile.
        assertEquals(setOf("continue", "search", "downloads"), published().map { it.id }.toSet())
        // Cancel and wait: a clear() still running on a Default thread when the next test starts, on a
        // loaded machine, took the next test's pinned copy off before it was read (gate run, 2026-11-26).
        job.cancel()
        kotlinx.coroutines.runBlocking { job.join() }
    }

    /**
     * The follower App.onCreate starts (left out of this class, see above), fed the lock and the
     * switches by hand on an unconfined scope, so each step has run when the next line reads it: a
     * chat pinned while nothing hides it keeps its name, a lock unnames every copy, the lock going
     * away names nothing back by itself, and a switch of profile unnames it again.
     */
    @Test
    @Config(sdk = [30])
    fun theFollowerLeavesAPinnedChatNamedUntilALockOrASwitch() {
        val manager = contextLauncherShortcuts.getSystemService(ShortcutManager::class.java)
        val hidden = kotlinx.coroutines.flow.MutableStateFlow(false)
        val switches = kotlinx.coroutines.flow.MutableSharedFlow<Any?>(extraBufferCapacity = 1)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val job = LauncherShortcuts.follow(contextLauncherShortcuts, scope, hidden = hidden, switches = switches)
        fun pinnedLabel() = pinned().first { it.id == "last_chat" }.shortLabel.toString()

        LauncherShortcuts.publish(contextLauncherShortcuts, 7L, "Night Train", hidden = false)
        manager.requestPinShortcut(published().first { it.id == "last_chat" }, null)
        assertEquals("nothing hides it: the follower renames nothing", "Night Train", pinnedLabel())

        hidden.value = true
        assertEquals(com.tmplayer.i18n.L.chatsLastShortcut, pinnedLabel())
        assertFalse(published().any { it.id == "last_chat" })

        hidden.value = false
        assertEquals("only a publish names it again", com.tmplayer.i18n.L.chatsLastShortcut, pinnedLabel())
        LauncherShortcuts.publish(contextLauncherShortcuts, 7L, "Night Train", hidden = false)
        assertEquals("a publish names the pinned copy again", "Night Train", pinnedLabel())

        assertTrue(switches.tryEmit(Unit))
        assertEquals(com.tmplayer.i18n.L.chatsLastShortcut, pinnedLabel())
        assertFalse(published().any { it.id == "last_chat" })
        job.cancel()
    }

    @Test
    @Config(sdk = [24])
    fun android7AndOlderPublishNothing() {
        assertFalse(LauncherShortcuts.supported())
        // Publishing there is a no-op (ShortcutManager is new in Android 7.1): it must not throw.
        LauncherShortcuts.publish(contextLauncherShortcuts, 7L, "Night Train", hidden = false)
    }
}
