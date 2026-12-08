package androidx.core.splashscreen

import android.app.Activity

/**
 * Android's launch splash (androidx.core.splashscreen). iOS draws its own from the launch screen
 * storyboard before the app runs, so installing one here has nothing to do.
 */
class SplashScreen private constructor() {
    companion object {
        @Suppress("UnusedReceiverParameter")
        fun Activity.installSplashScreen(): SplashScreen = SplashScreen()
    }
}
