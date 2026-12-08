package androidx.appcompat.content.res

import android.content.Context
import android.graphics.drawable.Drawable

/** AppCompat's drawable loader: the app's drawables are read from their XML on iOS, vectors included, so this is the one reader. */
object AppCompatResources {
    fun getDrawable(context: Context, id: Int): Drawable? = androidx.core.content.ContextCompat.getDrawable(context, id)
}
