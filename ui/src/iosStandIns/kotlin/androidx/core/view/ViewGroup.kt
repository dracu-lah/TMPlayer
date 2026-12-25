package androidx.core.view

import android.view.View
import android.view.ViewGroup

/** androidx.core's: the group's children in order. */
val ViewGroup.children: Sequence<View> get() = childList.asSequence()
