package com.tmplayer.desktop.os

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Guid
import com.sun.jna.ptr.PointerByReference
import org.jetbrains.skiko.SkiaLayer

/**
 * The Direct3D 12 device Skiko draws with, on Windows only: whether it was lost, and, for the dev
 * harness, losing it on purpose. Read as mediamp reads it, from the redrawer's `device` field, so
 * a Skiko update that moves it gives no reading rather than a wrong one.
 */
internal class GpuDevice private constructor(private val device: Pointer) {

    // Looked up once: it is asked on every frame.
    private val removedReasonMethod by lazy { call(device, GET_DEVICE_REMOVED_REASON) }
    private val arguments = arrayOf<Any>(device)

    /** 0 while the device is well, else the HRESULT it was removed with. Cheap: one COM call. */
    fun removedReason(): Int = removedReasonMethod.invokeInt(arguments)

    /** The device's address, to tell one device from another. */
    val address: Long get() = Pointer.nativeValue(device)

    /** Removes the device, as a driver reset does. For the dev harness only. False if it cannot. */
    fun remove(): Boolean {
        val iid = Guid.GUID.fromString(ID3D12_DEVICE5).apply { write() }
        val found = PointerByReference()
        if (call(device, QUERY_INTERFACE).invokeInt(arrayOf<Any>(device, iid.pointer, found)) != 0) return false
        val device5 = found.value ?: return false
        call(device5, REMOVE_DEVICE).invokeVoid(arrayOf<Any>(device5))
        val _ = call(device5, RELEASE).invokeInt(arrayOf<Any>(device5))
        return true
    }

    /** The COM method in [slot] of [self]'s table. */
    private fun call(self: Pointer, slot: Int): Function =
        Function.getFunction(self.getPointer(0).getPointer(slot.toLong() * Long.SIZE_BYTES))

    companion object {
        private const val REDRAWER = "org.jetbrains.skiko.redrawer.Direct3DRedrawer"
        private const val ID3D12_DEVICE5 = "{8B4F173B-2FEA-4B80-8F58-4307191AB95D}"

        // Slots counted from Microsoft's d3d12.h.
        private const val QUERY_INTERFACE = 0
        private const val RELEASE = 2
        private const val GET_DEVICE_REMOVED_REASON = 37
        private const val REMOVE_DEVICE = 58

        /** Where Skiko's native `DirectXDevice` keeps its `ID3D12Device`, twice over. */
        private const val FIRST_SLOT = 16L
        private const val SECOND_SLOT = 48L

        /** The device [window] is drawn with, or null when there is none to read. */
        fun find(window: java.awt.Component): GpuDevice? = runCatching {
            val layer = RenderCheck.skiaLayer(window) ?: return null
            of(SkiaLayer::class.java.getMethod("getRedrawer\$skiko").invoke(layer))
        }.getOrNull()

        /** The device of Skiko's [redrawer], or null when it is not Direct3D or cannot be read. */
        fun of(redrawer: Any?): GpuDevice? = runCatching {
            val address = addressOf(redrawer, OsInfo.isWindows) { at, offset -> Pointer.nativeValue(Pointer(at).getPointer(offset)) }
            address?.let { GpuDevice(Pointer(it)) }
        }.getOrNull()

        /**
         * The `ID3D12Device`'s address behind [redrawer]: both slots of the native device must hold
         * the same pointer, which is mediamp's own check that the layout is the one it knows.
         */
        fun addressOf(
            redrawer: Any?,
            windows: Boolean,
            expected: String = REDRAWER,
            read: (address: Long, offset: Long) -> Long,
        ): Long? = runCatching {
            if (!windows || redrawer == null || redrawer.javaClass.name != expected) return null
            val field = redrawer.javaClass.getDeclaredField("device").apply { isAccessible = true }
            val native = field.getLong(redrawer)
            if (native == 0L) return null
            val first = read(native, FIRST_SLOT)
            first.takeIf { it != 0L && it == read(native, SECOND_SLOT) }
        }.getOrNull()
    }
}
