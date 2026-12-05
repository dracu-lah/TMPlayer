package com.tmplayer.ui.browse

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.tmplayer.data.CustomPoster
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * "Choose your own picture" on the phone (issue 37): the system's picture picker (the photo picker
 * where the device has it, the document picker otherwise), which needs no storage permission and
 * hands over only the one file chosen. The file is read here, never uploaded and never sent to
 * Telegram, checked and cut by [prepareOwnPoster], and handed to [state]. Returns the function that
 * opens the picker.
 */
@Composable
internal fun rememberOwnPosterPicker(state: FixVideoState): () -> Unit {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            state.ownBusy = true
            state.ownFault = null
            scope.launch {
                val read = withContext(Dispatchers.IO) { readPicked(resolver, uri) }
                state.chooseOwn(prepareOwnPoster(read.bytes, read.tooBig))
            }
        }
    }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** What a picked file read as: its bytes, or why there are none. */
internal class PickedBytes(val bytes: ByteArray?, val tooBig: Boolean)

/**
 * The bytes at [uri], never more than [CustomPoster.MAX_FILE_BYTES]: a file past the cap is
 * [PickedBytes.tooBig] after reading only that far, so a huge or endless file costs nothing. A file
 * that is gone, not allowed or not readable gives no bytes.
 */
internal fun readPicked(resolver: ContentResolver, uri: Uri): PickedBytes = try {
    resolver.openInputStream(uri).use { input ->
        if (input == null) {
            PickedBytes(null, false)
        } else {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0
            var big = false
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > CustomPoster.MAX_FILE_BYTES) {
                    big = true
                    break
                }
                out.write(buffer, 0, n)
            }
            if (big) PickedBytes(null, true) else PickedBytes(out.toByteArray(), false)
        }
    }
} catch (e: Exception) {
    PickedBytes(null, false)
}
