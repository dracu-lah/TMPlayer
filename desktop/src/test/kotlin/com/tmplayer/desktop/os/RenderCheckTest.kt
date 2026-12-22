package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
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
}
