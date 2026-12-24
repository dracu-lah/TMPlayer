package com.tmplayer.data

import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** The default network's callback: the network let through again reopens TDLib's line. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NetworkUnblockedTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val telegram = FakeTelegram()

    @After
    fun clear() = telegram.uninstall()

    private fun asked(within: Long): Boolean {
        val end = System.currentTimeMillis() + within
        while ("setNetworkType" !in telegram.calls.toList() && System.currentTimeMillis() < end) Thread.sleep(20)
        return "setNetworkType" in telegram.calls.toList()
    }

    @Test
    fun `an unblocked network is told to TDLib, a blocked one is not`() {
        usableWifi(context)
        ReflectionHelpers.setField(NetworkMonitor, "started", false)
        NetworkMonitor.start(context)
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = shadowOf(manager).networkCallbacks.single()
        telegram.install()
        telegram.calls.clear()
        callback.onBlockedStatusChanged(manager.activeNetwork!!, true)
        assertFalse(asked(500))
        callback.onBlockedStatusChanged(manager.activeNetwork!!, false)
        assertTrue(asked(5_000))
    }
}
