package com.tmplayer.ui

import android.graphics.ImageDecoder
import android.os.Build
import org.robolectric.annotation.GraphicsMode
import org.robolectric.config.ConfigurationRegistry
import org.robolectric.nativeruntime.DefaultNativeRuntimeLoader
import org.robolectric.pluginapi.TestEnvironmentLifecyclePlugin
import java.io.File
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Makes Robolectric's native runtime look up java.nio's classes on the test's own thread, before
 * any test body runs (HX88: the app test JVM that ended with exit value 134, SIGABRT).
 *
 * The fault: the library (`libandroid_runtime.so`, the real Android graphics code) fills a table of
 * Java classes (`JniConstants`, behind a `pthread_once`) at its first use of a file descriptor. When
 * that first use is a picture decoded on a background thread, which the app's own picture loading
 * does as soon as a screen shows posters, one lookup can fail ("Class not found:
 * java/nio/ShortBuffer"), and the library `abort()`s the whole JVM with no `hs_err` file, only a
 * core dump. [ImageDecoder] reading a file hands the library a file descriptor, so one tiny decode
 * here fills the table. `BitmapFactory.decodeFile` reads a stream and, below SDK 35 at least, does
 * not: it was the warm-up at first, and the abort came back.
 *
 * Registered through `META-INF/services/org.robolectric.pluginapi.TestEnvironmentLifecyclePlugin`,
 * so it runs for every Robolectric test, inside its sandbox and on its main thread. Only in the
 * native graphics mode and from API 28; costs one tiny decode per sandbox, and when that is not
 * possible it prints one line to System.err and goes on.
 */
class NativeJniWarmUp : TestEnvironmentLifecyclePlugin {

    override fun onSetupApplicationState() {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
            if (ConfigurationRegistry.get(GraphicsMode.Mode::class.java) != GraphicsMode.Mode.NATIVE) return
            if (!done.compareAndSet(false, true)) return
            DefaultNativeRuntimeLoader.injectAndLoad()
            val file = File.createTempFile("jni-warm-up", ".png")
            try {
                file.writeBytes(Base64.getDecoder().decode(ONE_PIXEL_PNG))
                val _ = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file))
                System.setProperty(RAN_ON, Thread.currentThread().name)
            } finally {
                file.delete()
            }
        } catch (failed: Throwable) {
            // Never fails a test, but says so: without the warm-up the intermittent abort is back.
            System.err.println("NativeJniWarmUp: the warm-up decode did not run (${failed.javaClass.simpleName}: ${failed.message})")
        }
    }

    companion object {
        /** A system property, not a field: it reads the same from any class loader. */
        const val RAN_ON = "tmplayer.test.jniWarmUpThread"
        private val done = AtomicBoolean(false)
        const val ONE_PIXEL_PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGNgYGBgAAAABQABpfZFQAAAAABJRU5ErkJggg=="
    }
}
