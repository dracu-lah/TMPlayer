package com.tmplayer.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities

/** A working Wi-Fi for a Robolectric test: without it the download service holds rows as offline. */
fun usableWifi(context: Context) {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = ShadowNetworkCapabilities.newInstance()
    shadowOf(capabilities).apply {
        addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
    shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, capabilities)
}
