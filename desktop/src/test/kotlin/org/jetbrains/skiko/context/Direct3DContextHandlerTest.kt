package org.jetbrains.skiko.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier
import java.net.URLClassLoader

/** Our copy of Skiko's class against the one in the jar, so a Skiko update cannot slip past. */
class Direct3DContextHandlerTest {

    private val target = "org.jetbrains.skiko.context.Direct3DContextHandler"

    private fun members(type: Class<*>): Set<String> = (
        type.declaredMethods.filterNot { it.isSynthetic }.map { "${Modifier.toString(it.modifiers)} ${it.returnType.name} ${it.name}(${it.parameterTypes.joinToString { p -> p.name }})" } +
            type.declaredFields.filterNot { it.isSynthetic }.map { "field ${it.type.name} ${it.name}" } +
            type.declaredConstructors.map { "new(${it.parameterTypes.joinToString { p -> p.name }})" }
        ).toSet()

    @Test
    fun oursIsTheClassLoadedAndKeepsTheJarsMembers() {
        val ours = Class.forName(target, false, javaClass.classLoader)
        assertTrue(ours.protectionDomain.codeSource.location.path, !ours.protectionDomain.codeSource.location.path.endsWith(".jar"))

        val jar = File(System.getProperty("tmplayer.skikoAwtJar"))
        val original = object : URLClassLoader(arrayOf(jar.toURI().toURL()), javaClass.classLoader) {
            override fun loadClass(wanted: String, resolve: Boolean): Class<*> =
                if (wanted == target) findLoadedClass(wanted) ?: findClass(wanted) else super.loadClass(wanted, resolve)
        }.use { loader -> members(loader.loadClass(target)) }

        assertEquals("missing or changed", emptySet<String>(), original - members(ours))
        // Ours adds only the field that keeps the device reading.
        assertEquals(setOf("field com.tmplayer.desktop.os.DeviceLoss loss"), members(ours) - original)
    }
}
