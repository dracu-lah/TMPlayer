package com.tmplayer.data

import android.content.Context
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/**
 * The Google Play build (-PtmPlay=true): the one-time Supporter thank-you through Google Play
 * Billing. The cached state is a file in `noBackupFilesDir`, which no Android backup and no
 * TMPlayer backup reads. On the main thread, because the purchase sheet opens from it; a failure
 * in one of its jobs is logged and never ends the process.
 */
fun createStoreBilling(context: Context): StoreBilling {
    val app = context.applicationContext
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, e -> Logger.w("Supporter", "Billing job failed", e) },
    )
    val port = PlayBillingPort(app)
    val logic = SupporterBilling(
        port = port,
        cache = SupporterRecordFile(File(app.noBackupFilesDir, "supporter")),
        scope = scope,
        now = System::currentTimeMillis,
    )
    return PortStoreBilling(logic, port::attach)
}
