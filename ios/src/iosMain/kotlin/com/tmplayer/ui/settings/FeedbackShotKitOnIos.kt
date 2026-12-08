package com.tmplayer.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import com.tmplayer.data.Shot
import com.tmplayer.ui.components.ShotKit

// Screenshots on a report, in place of upstream's FeedbackShotKit.kt, which picks with Android's photo
// picker and re-encodes with its Bitmap, EXIF and Matrix. iOS has no such picker wired yet (its own would
// be PHPickerViewController, with the picture written again through UIImage so EXIF and the location
// never leave): until then the picker answers "nothing chosen", as a viewer who backs out does, and the
// form carries on without pictures. The name is upstream's, so LanguageAndFeedback compiles unchanged.

/** The platform's screenshot picker and preview for the Report a problem form: no picture can be picked on iOS yet. */
@Composable
fun rememberShotKit(): ShotKit = remember {
    object : ShotKit {
        override fun pick(max: Int, onPicked: (List<Shot?>) -> Unit) = onPicked(emptyList())

        override fun preview(shot: Shot): ImageBitmap? = null
    }
}
