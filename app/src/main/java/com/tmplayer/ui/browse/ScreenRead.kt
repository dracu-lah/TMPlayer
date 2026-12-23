package com.tmplayer.ui.browse

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tmplayer.BuildConfig
import com.tmplayer.data.FormFactor
import com.tmplayer.data.InterfaceChoice
import com.tmplayer.platform.Logger

// To Compose any enabled accessibility service means "on": after every key it walks the whole screen
// on the UI thread, even for a key mapper that can read none of it, which made Home late on the
// television. There, and only there, the screen's content is left out of the accessibility tree while
// every enabled service is known to be unable to read it. In doubt it stays in.

/** What one enabled accessibility service says it can do. */
internal data class ScreenService(val capabilities: Int, val feedback: Int)

private const val READING_CAPABILITIES = AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT or
    AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_TOUCH_EXPLORATION

private const val READING_FEEDBACK = AccessibilityServiceInfo.FEEDBACK_SPOKEN or AccessibilityServiceInfo.FEEDBACK_BRAILLE or
    AccessibilityServiceInfo.FEEDBACK_AUDIBLE or AccessibilityServiceInfo.FEEDBACK_HAPTIC

/**
 * Whether the screen's content must be there for somebody. [services] null or empty means the system
 * gave no full answer, which counts as a reader, as does a service that names no feedback at all.
 */
internal fun readsScreen(enabled: Boolean, touchExploration: Boolean, services: List<ScreenService>?): Boolean =
    !enabled || touchExploration || services.isNullOrEmpty() || services.any {
        it.capabilities and READING_CAPABILITIES != 0 || it.feedback and READING_FEEDBACK != 0 || it.feedback == 0
    }

/**
 * The enabled services, or null while the answer is not complete: a service named in the system's
 * setting but not yet in the manager's list is one still starting, TalkBack for all we know.
 */
private fun enabledServices(context: Context, manager: AccessibilityManager): List<ScreenService>? {
    val listed = manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
    val named = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        ?.split(':')?.filter { it.isNotBlank() }.orEmpty()
    val bound = listed.mapNotNullTo(HashSet()) { info -> info.id?.let(ComponentName::unflattenFromString) }
    if (named.isEmpty() || !named.all { ComponentName.unflattenFromString(it) in bound }) return null
    return listed.map { ScreenService(it.capabilities, it.feedbackType) }
}

private fun askScreenRead(context: Context): Boolean = runCatching {
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return true
    if (!manager.isEnabled) return true
    readsScreen(true, manager.isTouchExplorationEnabled, enabledServices(context, manager))
}.getOrDefault(true)

/**
 * [readsScreen] for this device, asked again whenever the answer may have changed. The accessibility
 * state listener alone is not enough: with one service already on, TalkBack starting does not call it.
 */
@Composable
internal fun rememberScreenRead(): State<Boolean> {
    val context = LocalContext.current.applicationContext
    val read = remember(context) { mutableStateOf(true) }
    // Not heard from the system yet, or not able to: the content stays.
    val listening = remember(context) { BooleanArray(1) }
    val ask = remember(context) { { read.value = !listening[0] || askScreenRead(context) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(context, lifecycle) {
        val manager = context.getSystemService(AccessibilityManager::class.java)
        val state = AccessibilityManager.AccessibilityStateChangeListener { ask() }
        val touch = AccessibilityManager.TouchExplorationStateChangeListener { ask() }
        val resumed = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) ask() }
        val setting = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = ask()
        }
        var services: AccessibilityManager.AccessibilityServicesStateChangeListener? = null
        listening[0] = runCatching {
            checkNotNull(manager)
            manager.addAccessibilityStateChangeListener(state)
            manager.addTouchExplorationStateChangeListener(touch)
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, setting,
            )
        }.isSuccess
        // One more prompt where the system has it; the listeners above are enough without it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val _ = runCatching {
                services = AccessibilityManager.AccessibilityServicesStateChangeListener { ask() }
                    .also { manager?.addAccessibilityServicesStateChangeListener(it) }
            }
        }
        lifecycle.addObserver(resumed)
        ask()
        onDispose {
            lifecycle.removeObserver(resumed)
            runCatching {
                manager?.removeAccessibilityStateChangeListener(state)
                manager?.removeTouchExplorationStateChangeListener(touch)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    services?.let { manager?.removeAccessibilityServicesStateChangeListener(it) }
                }
                context.contentResolver.unregisterContentObserver(setting)
            }
        }
    }
    val window = LocalWindowInfo.current
    LaunchedEffect(window, ask) { snapshotFlow { window.isWindowFocused }.collect { if (it) ask() } }
    return read
}

/**
 * The launch extra that keeps the whole tree, for `uiautomator dump` in the device passes, which is
 * not a service the system lists. Debug and preview builds only.
 */
internal object ScreenSemantics {
    private const val EXTRA = "semantics"

    var kept by mutableStateOf(false)

    fun note(intent: Intent?) {
        if (!BuildConfig.DEBUG && BuildConfig.BUILD_TYPE != "preview") return
        if (intent?.getBooleanExtra(EXTRA, false) == true) kept = true
    }
}

/**
 * On a television, leaves what is under this node out of the accessibility tree while nothing that is
 * on can read it. It is read in the node itself: nothing is composed again and focus stays put.
 */
@Composable
internal fun Modifier.hideUnreadContent(): Modifier {
    val context = LocalContext.current
    // Not a phone or tablet set by hand to the TV layout: that one stays as it was.
    val television = remember(context) {
        FormFactor.isTv(context) && (FormFactor.choice(context) != InterfaceChoice.Tv || FormFactor.autoIsTv(context))
    }
    if (!television) return this
    return this then UnreadContentElement(rememberScreenRead())
}

private data class UnreadContentElement(private val read: State<Boolean>) : ModifierNodeElement<UnreadContentNode>() {
    override fun create() = UnreadContentNode(read)

    override fun update(node: UnreadContentNode) {
        node.read = read
        node.look()
    }
}

private class UnreadContentNode(var read: State<Boolean>) :
    Modifier.Node(), SemanticsModifierNode, ObserverModifierNode {
    private var hidden = false

    override val shouldClearDescendantSemantics: Boolean get() = hidden

    override fun SemanticsPropertyReceiver.applySemantics() = Unit

    override fun onAttach() = look()

    override fun onObservedReadsChanged() = look()

    fun look() {
        val before = hidden
        observeReads { hidden = !read.value && !ScreenSemantics.kept }
        // For a report of a screen reader that finds nothing.
        if (hidden != before) Logger.i("tm-a11y", "screen content left out of the accessibility tree: $hidden")
        invalidateSemantics()
    }
}
