package com.tmplayer.player

import android.media.MediaFormat
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Kotlin's `by` drops a Java interface's default methods. Every default method of the interfaces the
 * app wraps is called on each wrapper and must arrive at the one inside: one that a Media3 upgrade
 * adds fails here until the wrapper passes it on.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PassingWrappersTest {

    private val heard = ArrayList<String>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> recording(type: Class<T>): T =
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
            heard += method.name
            empty(method.returnType)
        } as T

    private fun empty(type: Class<*>): Any? = when (type) {
        Boolean::class.javaPrimitiveType -> false
        Int::class.javaPrimitiveType -> 0
        Long::class.javaPrimitiveType -> 0L
        else -> if (type.isInterface) Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, _, _ -> null } else null
    }

    private fun defaults(type: Class<*>): List<Method> =
        type.methods.filter { !it.isSynthetic && !Modifier.isAbstract(it.modifiers) && !Modifier.isStatic(it.modifiers) }

    private fun <T> passesEverything(name: String, type: Class<T>, wrapped: (T) -> T) {
        val wrapper = wrapped(recording(type))
        for (method in defaults(type)) {
            heard.clear()
            method.invoke(wrapper, *method.parameterTypes.map(::empty).toTypedArray())
            assertTrue("$name drops ${method.name}", method.name in heard)
        }
    }

    private fun configuration(): MediaCodecAdapter.Configuration {
        val info = androidx.media3.exoplayer.mediacodec.MediaCodecInfo.newInstance(
            "c2.test.decoder", MimeTypes.VIDEO_H265, MimeTypes.VIDEO_H265, null, false, false, false, false, false,
        )
        val format = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).setCodecs("dvhe.08.06").build()
        return MediaCodecAdapter.Configuration.createForVideoDecoding(
            info, MediaFormat.createVideoFormat(MimeTypes.VIDEO_H265, 1920, 1080), format, null, null,
        )
    }

    private fun wrap(factory: (MediaCodecAdapter.Factory) -> MediaCodecAdapter.Factory): (MediaCodecAdapter) -> MediaCodecAdapter =
        { inner -> factory(MediaCodecAdapter.Factory { inner }).createAdapter(configuration()) }

    @Test
    fun `the interfaces still have the default methods this is about`() {
        assertEquals(
            setOf("registerOnBufferAvailableListener", "useBuffer"),
            defaults(MediaCodecAdapter::class.java).map { it.name }.toSet(),
        )
    }

    @Test
    fun `every codec wrapper passes on every default method`() {
        val type = MediaCodecAdapter::class.java
        passesEverything("Output facts", type, wrap { OutputFactsCodecAdapterFactory(it) { } })
        passesEverything("Picture colour", type, wrap { PictureColourCodecAdapterFactory(it, ToneMapChoice.Auto, RangeChoice.Auto) })
        passesEverything("HDR10+ masking", type, wrap { Hdr10PlusMaskingCodecAdapterFactory(it) })
    }

    @Test
    fun `both capability wrappers pass on every default method`() {
        val type = RendererCapabilities::class.java
        passesEverything("Gated", type) { GatedCapabilities(it, DecoderGate(), ffmpeg = false) }
        passesEverything("Level lenient", type) { LenientCapabilities(it) }
    }
}
