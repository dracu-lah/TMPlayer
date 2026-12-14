package androidx.core.graphics

import android.graphics.Path
import androidx.compose.ui.graphics.asSkiaPath
import androidx.compose.ui.graphics.vector.PathParser as ComposePathParser

/** AndroidX's SVG path data parser, backed by Compose's own PathParser and Skia. */
object PathParser {
    fun createPathFromPathData(pathData: String): Path {
        val skia = runCatching { ComposePathParser().parsePathString(pathData).toPath().asSkiaPath() }
            .getOrElse { org.jetbrains.skia.Path() }
        return Path(skia)
    }
}
