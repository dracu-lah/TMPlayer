package android.view.accessibility

import android.accessibilityservice.AccessibilityServiceInfo

/** Whether a screen reader is on: VoiceOver on iOS. */
class AccessibilityManager {
    val isEnabled: Boolean get() = platform.UIKit.UIAccessibilityIsVoiceOverRunning()
    val isTouchExplorationEnabled: Boolean get() = platform.UIKit.UIAccessibilityIsVoiceOverRunning()
    fun interface TouchExplorationStateChangeListener {
        fun onTouchExplorationStateChanged(enabled: Boolean)
    }

    fun addTouchExplorationStateChangeListener(listener: TouchExplorationStateChangeListener): Boolean = true
    fun removeTouchExplorationStateChangeListener(listener: TouchExplorationStateChangeListener): Boolean = true

    /** iOS changes nothing here by itself: screens read [isEnabled] again on coming back. */
    fun interface AccessibilityStateChangeListener {
        fun onAccessibilityStateChanged(enabled: Boolean)
    }

    fun addAccessibilityStateChangeListener(listener: AccessibilityStateChangeListener): Boolean = true
    fun removeAccessibilityStateChangeListener(listener: AccessibilityStateChangeListener): Boolean = true

    /** VoiceOver as the one service that speaks, while it is on. */
    fun getEnabledAccessibilityServiceList(feedbackTypeFlags: Int): List<AccessibilityServiceInfo> =
        if (isEnabled && feedbackTypeFlags and AccessibilityServiceInfo.FEEDBACK_SPOKEN != 0) listOf(AccessibilityServiceInfo()) else emptyList()

    fun getRecommendedTimeoutMillis(originalTimeout: Int, uiContentFlags: Int): Int = originalTimeout

    companion object {
        const val FLAG_CONTENT_TEXT = 2
        const val FLAG_CONTENT_CONTROLS = 4
        const val FLAG_CONTENT_ICONS = 1
    }
}
