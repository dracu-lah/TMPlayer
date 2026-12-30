package com.tmplayer.ui.browse

import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.rules.ActivityScenarioRule

/** Tells the window a keyboard [heightDp] tall is up, as the phone does. */
internal fun <A : ComponentActivity> AndroidComposeTestRule<ActivityScenarioRule<A>, A>.keyboardUp(heightDp: Int) {
    runOnUiThread {
        val height = (heightDp * activity.resources.displayMetrics.density).toInt()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height))
            .setVisible(WindowInsetsCompat.Type.ime(), true)
            .build()
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        val _ = ViewCompat.dispatchApplyWindowInsets(content.getChildAt(0), insets)
    }
    waitForIdle()
}
