package androidx.compose.ui.platform

import androidx.compose.runtime.MonotonicFrameClock
import kotlin.coroutines.CoroutineContext
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay

/** Android's main dispatcher with a frame clock, for an animation run outside a composition. */
class AndroidUiDispatcher private constructor() {
    companion object {
        val Main: CoroutineContext by lazy { Dispatchers.Main + FrameClock }
    }
}

private object FrameClock : MonotonicFrameClock {
    private val start = TimeSource.Monotonic.markNow()

    override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
        delay(16)
        return onFrame(start.elapsedNow().inWholeNanoseconds)
    }
}
