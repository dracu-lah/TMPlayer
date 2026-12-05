package com.tmplayer.data

import android.content.Context

/** Every build but Google Play's: nothing can be bought, no billing library (see [PlayBillingPort] in src/playlib). */
@Suppress("UNUSED_PARAMETER")
fun createStoreBilling(context: Context): StoreBilling = NoStoreBilling
