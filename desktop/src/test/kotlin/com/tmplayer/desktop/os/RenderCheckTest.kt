package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RenderCheckTest {
    @Test
    fun `the software APIs and software cards read as software, all else does not`() {
        val cases = listOf(
            Triple("SOFTWARE_FAST", null, true),
            Triple("SOFTWARE_COMPAT", "", true),
            Triple("OPENGL", "Renderer: llvmpipe (LLVM 17.0.6, 256 bits)", true),
            Triple("OPENGL", "softpipe", true),
            Triple("OPENGL", "Google SwiftShader", true),
            Triple("DIRECT3D", "Microsoft Basic Render Driver", true),
            Triple("OPENGL", "Mesa Intel(R) Iris(R) Xe Graphics", false),
            Triple("METAL", "Apple M2", false),
            Triple("DIRECT3D", null, false),
            Triple(null, null, false),
            Triple("", "\u0000\uFFFF%s".repeat(1_000), false),
            Triple("software_fast", "llvm", false),
        )
        for ((api, name, software) in cases) {
            assertEquals("$api ${name?.take(60)}", software, RenderCheck.isSoftware(api, name))
        }
    }

    @Test
    fun theSlowPathIsTheProcessorAnywhereAndOpenGlOnWindows() {
        val cases = listOf(
            Triple("DIRECT3D", true, false),
            Triple("OPENGL", true, true),
            Triple("OPENGL", false, false),
            Triple("METAL", false, false),
            Triple("SOFTWARE_FAST", true, true),
            Triple("SOFTWARE_COMPAT", false, true),
            Triple(null, true, false),
        )
        for ((api, windows, slow) in cases) assertEquals("$api $windows", slow, RenderCheck.slowPath(api, windows))
    }

    @Test
    fun aWindowsWindowWithoutDirect3dSaysWhy() {
        assertNull(RenderCheck.noDirect3d("DIRECT3D", true, "Intel(R) UHD Graphics", null))
        assertNull(RenderCheck.noDirect3d("OPENGL", false, "Intel(R) HD Graphics 520", null))
        assertNull(RenderCheck.noDirect3d(null, true, null, null))
        assertEquals("Skiko refuses this card", RenderCheck.noDirect3d("OPENGL", true, "Intel(R) HD Graphics 520", null))
        assertEquals("another renderer was asked for", RenderCheck.noDirect3d("OPENGL", true, null, "OPENGL"))
        assertEquals("Skiko could not start it", RenderCheck.noDirect3d("SOFTWARE_FAST", true, "", ""))
    }
}
