package com.tmplayer.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** Which buzz a message gets when a press caused it, and that a message nobody pressed for never does. */
class ToastPressHapticTest {

    @Test
    fun `a good result confirms and a failure or a warning rejects`() {
        assertEquals(Haptic.Confirm, ToastKind.Success.pressHaptic())
        assertEquals(Haptic.Confirm, ToastKind.Info.pressHaptic())
        assertEquals(Haptic.Reject, ToastKind.Error.pressHaptic())
        assertEquals(Haptic.Reject, ToastKind.Warning.pressHaptic())
    }

    @Test
    fun `only a message flagged as caused by a press goes the buzzing way`() {
        val plain = mutableListOf<String>()
        val pressed = mutableListOf<String>()
        val toast = Toaster(post = { m, _ -> plain += m }, postByPress = { m, _ -> pressed += m })
        toast("background")
        toast("also background", ToastKind.Success)
        toast("copied", ToastKind.Success, byPress = true)
        toast("failed", ToastKind.Error, byPress = true)
        assertEquals(listOf("background", "also background"), plain)
        assertEquals(listOf("copied", "failed"), pressed)
    }

    @Test
    fun `a platform with no motor posts a pressed message as any other`() {
        val plain = mutableListOf<String>()
        val toast = Toaster(post = { m, _ -> plain += m })
        toast("copied", ToastKind.Success, byPress = true)
        assertEquals(listOf("copied"), plain)
    }

    @Test
    fun `an Undo message carries the press flag only through the byPress call`() {
        val seen = mutableListOf<Pair<String, Boolean>>()
        val undo = ActionToaster { m, _, _, byPress, _ -> seen += m to byPress }
        undo("plain", "Undo") {}
        undo("kinded", "Undo", ToastKind.Warning) {}
        undo("pressed", "Undo", byPress = true) {}
        undo("pressed kinded", "Undo", ToastKind.Error, byPress = true) {}
        assertEquals(listOf("plain" to false, "kinded" to false, "pressed" to true, "pressed kinded" to true), seen)
    }
}
