package com.tmplayer.desktop.player

import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.Profile
import com.tmplayer.ui.theme.warmFallbackFonts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class MpvPlaybackEngineTest {

    @Test
    fun configureInitialOptionsSetsCacheHysteresisShaderCacheDirectRenderAndIdle() {
        val tempCache = Files.createTempDirectory("mpv-shader-cache").toFile()
        try {
            val shaderDir = File(tempCache, MpvPlaybackEngine.SHADER_CACHE_DIR_NAME)
            val options = LinkedHashMap<String, String>()
            MpvPlaybackEngine.configureInitialOptions(
                setOption = { name, value -> options[name] = value },
                hwdec = OpenPrefs.HWDEC_AUTO,
                shaderCacheDir = shaderDir,
                demuxerMaxMib = 256,
            )

            assertEquals(OpenPrefs.HWDEC_AUTO, options["hwdec"])
            assertEquals("yes", options["hwdec-software-fallback"])
            assertEquals("yes", options["vd-lavc-dr"])
            assertEquals("yes", options["idle"])
            assertEquals("no", options["keep-open"])
            assertEquals("yes", options["cache"])
            assertEquals("30", options["cache-secs"])
            assertEquals("30", options["demuxer-readahead-secs"])
            assertEquals("10", options["demuxer-hysteresis-secs"])
            assertEquals("256MiB", options["demuxer-max-bytes"])
            assertEquals("${MpvPlaybackEngine.BACK_CACHE_MIB}MiB", options["demuxer-max-back-bytes"])
            assertEquals("0.25", options["cache-pause-wait"])
            assertEquals("yes", options["gpu-shader-cache"])
            assertEquals(shaderDir.absolutePath, options["gpu-shader-cache-dir"])
            assertTrue("shader cache directory should be created", shaderDir.isDirectory)
        } finally {
            tempCache.deleteRecursively()
        }
    }

    @Test
    fun resetNativeForReuseStopsPlaybackClearsPlaylistAndResetsPerFileProperties() {
        val commands = ArrayList<List<String>>()
        val strings = LinkedHashMap<String, String>()
        val doubles = LinkedHashMap<String, Double>()
        val booleans = LinkedHashMap<String, Boolean>()
        var stopped = 0

        MpvPlaybackEngine.resetNativeForReuse(
            object : MpvPlaybackEngine.MpvResetOps {
                override fun stopPlayback() {
                    stopped++
                }
                override fun command(vararg args: String): Boolean {
                    commands += args.toList()
                    return true
                }
                override fun setString(name: String, value: String): Boolean {
                    strings[name] = value
                    return true
                }
                override fun setDouble(name: String, value: Double): Boolean {
                    doubles[name] = value
                    return true
                }
                override fun setBoolean(name: String, value: Boolean): Boolean {
                    booleans[name] = value
                    return true
                }
            },
        )

        assertEquals(1, stopped)
        assertTrue(listOf("playlist-clear") in commands)
        assertTrue(listOf("af", "remove", MpvPlaybackEngine.LEVELLER_LABEL) in commands)
        assertTrue(listOf("af", "remove", MpvPlaybackEngine.NIGHT_LABEL) in commands)
        assertEquals("", strings["af"])
        assertEquals("", strings["glsl-shaders"])
        assertEquals("", strings["vf"])
        assertEquals("0", strings["video-rotate"])
        assertEquals("no", strings["ab-loop-a"])
        assertEquals("no", strings["ab-loop-b"])
        assertEquals("auto", strings["sid"])
        assertEquals("auto", strings["aid"])
        assertEquals("auto-safe", strings["audio-channels"])
        assertEquals(0.0, doubles["video-zoom"]!!, 0.0001)
        assertEquals(0.0, doubles["sub-delay"]!!, 0.0001)
        assertEquals(0.0, doubles["audio-delay"]!!, 0.0001)
        assertEquals(1.0, doubles["speed"]!!, 0.0001)
        assertEquals(100.0, doubles["volume"]!!, 0.0001)
        assertEquals(100.0, doubles["volume-max"]!!, 0.0001)
        assertEquals(MpvPlaybackEngine.CACHE_PAUSE_WAIT_INITIAL_SEC, doubles["cache-pause-wait"]!!, 0.0001)
        assertEquals(false, booleans["mute"])
        assertEquals(true, booleans["keepaspect"])
        assertEquals(true, booleans["sub-visibility"])
    }

    private class FakePooledEngine(
        var hwdec: String,
        private val returnHook: (FakePooledEngine) -> Boolean,
    ) {
        var resetCount = 0
        var destroyed = false
        private var inUse = false

        fun activate(nextHwdec: String) {
            hwdec = nextHwdec
            inUse = true
        }

        fun reset() {
            resetCount++
        }

        fun close() {
            if (destroyed) return
            if (!inUse) return
            inUse = false
            if (!returnHook(this)) destroy()
        }

        fun destroy() {
            destroyed = true
            inUse = false
        }
    }

    @Test
    fun warmMpvPoolPrewarmsOffEdtReusesAcrossOpensAndDestroysOnProfileSwitch() {
        val created = AtomicInteger(0)
        val destroyed = AtomicInteger(0)
        val stamp = AtomicReference(AccountStamp(0L, null))
        var onEdt = false

        val pool = WarmMpvPool<FakePooledEngine>(
            createEngine = { hwdec, onClose ->
                created.incrementAndGet()
                FakePooledEngine(hwdec, onClose)
            },
            activateEngine = { engine, hwdec -> engine.activate(hwdec) },
            resetEngine = { engine -> engine.reset() },
            destroyEngine = { engine ->
                if (!engine.destroyed) destroyed.incrementAndGet()
                engine.destroy()
            },
            stampOf = { stamp.get() },
            isEdt = { onEdt },
        )

        // Never pre-warms when called on the AWT EDT.
        onEdt = true
        assertFalse(pool.warmOffEdt(OpenPrefs.HWDEC_AUTO))
        assertEquals(0, created.get())

        // Pre-warms off the AWT EDT.
        onEdt = false
        assertTrue(pool.warmOffEdt(OpenPrefs.HWDEC_AUTO))
        assertTrue(pool.hasWarmEngine)
        assertEquals(1, created.get())

        // First video open acquires the pre-warmed engine and updates hwdec.
        val first = pool.acquire(OpenPrefs.HWDEC_SOFTWARE)
        assertFalse(pool.hasWarmEngine)
        assertEquals(1, created.get())
        assertEquals(OpenPrefs.HWDEC_SOFTWARE, first.hwdec)

        // Closing returns and resets the engine instead of destroying it; duplicate close is a no-op.
        first.close()
        first.close()
        assertTrue(pool.hasWarmEngine)
        assertEquals(1, first.resetCount)
        assertEquals(0, destroyed.get())
        assertFalse(first.destroyed)

        // Second video open reuses the exact same engine instance.
        val second = pool.acquire(OpenPrefs.HWDEC_AUTO)
        assertSame(first, second)
        assertEquals(1, created.get())
        assertEquals(OpenPrefs.HWDEC_AUTO, second.hwdec)

        // Profile switch while the engine is open: closing it afterwards must destroy it rather than pool across profiles.
        stamp.set(AccountStamp(1L, "p2"))
        pool.onProfileSwitch()
        second.close()
        assertFalse("engine from old profile must not enter new profile's pool", pool.hasWarmEngine)
        assertTrue("engine from old profile must be destroyed on close", second.destroyed)
        assertEquals(1, destroyed.get())

        // Pre-warming under profile 2, then switching to profile 3 immediately destroys the idle pooled engine.
        assertTrue(pool.warmOffEdt(OpenPrefs.HWDEC_AUTO))
        assertTrue(pool.hasWarmEngine)
        stamp.set(AccountStamp(2L, "p3"))
        pool.onProfileSwitch()
        assertFalse(pool.hasWarmEngine)
        assertEquals(2, destroyed.get())

        // Next acquire under profile 3 creates a clean engine.
        val third = pool.acquire(OpenPrefs.HWDEC_AUTO)
        assertNotSame(first, third)
        assertEquals(3, created.get())
        third.close()
        assertTrue(pool.hasWarmEngine)
        pool.clear()
        assertFalse(pool.hasWarmEngine)
    }

    @Test
    fun inFlightWarmUpAbortedAcrossProfileSwitchIsDestroyedImmediately() {
        val stamp = AtomicReference(AccountStamp(0L, null))
        val enterCreate = CountDownLatch(1)
        val allowFinishCreate = CountDownLatch(1)
        val destroyed = AtomicInteger(0)

        lateinit var pool: WarmMpvPool<FakePooledEngine>
        pool = WarmMpvPool(
            createEngine = { hwdec, onClose ->
                enterCreate.countDown()
                assertTrue(allowFinishCreate.await(5, TimeUnit.SECONDS))
                FakePooledEngine(hwdec, onClose)
            },
            activateEngine = { engine, hwdec -> engine.activate(hwdec) },
            resetEngine = { engine -> engine.reset() },
            destroyEngine = { engine ->
                if (!engine.destroyed) destroyed.incrementAndGet()
                engine.destroy()
            },
            stampOf = { stamp.get() },
            isEdt = { false },
        )

        val warmResult = AtomicReference<Boolean>()
        val worker = Thread {
            warmResult.set(pool.warmOffEdt(OpenPrefs.HWDEC_AUTO))
        }.apply { start() }

        assertTrue(enterCreate.await(5, TimeUnit.SECONDS))
        // Switch profile while mpv warm-up is mid-flight.
        stamp.set(AccountStamp(1L, "switched"))
        pool.onProfileSwitch()
        allowFinishCreate.countDown()
        worker.join(5_000)

        assertEquals(false, warmResult.get())
        assertFalse(pool.hasWarmEngine)
        assertEquals(1, destroyed.get())
    }

    @Test
    fun accountsSwitchHookWipesRealMpvNativesPool() {
        val hadBook = Accounts.book != null
        val tempAccounts = Files.createTempDirectory("mpv-accounts-switch").toFile().apply { deleteOnExit() }
        try {
            val book = Accounts.book ?: Accounts.open(tempAccounts)
            MpvNatives.ensureSwitchHook()
            val switchedCount = AtomicInteger(0)
            Accounts.onSwitch { switchedCount.incrementAndGet() }

            val nextFolder = "desk-${System.nanoTime()}"
            val nextId = "id-$nextFolder"
            val prevId = book.active.id
            try {
                book.update { list ->
                    list.copy(
                        profiles = list.profiles + Profile(id = nextId, folder = nextFolder),
                        activeId = nextId,
                    )
                }
                assertEquals(1, switchedCount.get())
                assertFalse(MpvNatives.pool.hasWarmEngine)
            } finally {
                book.update { list ->
                    list.copy(
                        profiles = list.profiles.filterNot { it.id == nextId },
                        activeId = prevId,
                    )
                }
            }
        } finally {
            if (hadBook) tempAccounts.deleteRecursively()
        }
    }

    @Test
    fun fallbackFontsWarmAsyncAndAppRunExportsAppCdsOptionsSafely() {
        assumeFalse("needs /bin/sh", System.getProperty("os.name").startsWith("Windows"))
        // Starts background font discovery off EDT without throwing.
        warmFallbackFonts()

        val root = if (File("packaging/linux/AppRun").isFile) File(".") else File("desktop")
        val appRun = File(root, "packaging/linux/AppRun")
        assertTrue("AppRun must exist at ${appRun.absolutePath}", appRun.isFile)

        val tempRoot = Files.createTempDirectory("apprun-appcds").toFile()
        try {
            val appDir = File(tempRoot, "AppDir")
            val binDir = File(appDir, "usr/lib/tmplayer/bin").apply { mkdirs() }
            val homeWithSpace = File(tempRoot, "user home").apply { mkdirs() }
            val copiedAppRun = File(appDir, "AppRun")
            appRun.copyTo(copiedAppRun, overwrite = true)
            copiedAppRun.setExecutable(true)

            val stubLauncher = File(binDir, "TMPlayer")
            stubLauncher.writeText(
                "#!/bin/sh\nprintf '%s' \"\${_JAVA_OPTIONS:-}\"\n",
            )
            stubLauncher.setExecutable(true)

            val process = ProcessBuilder("/bin/sh", copiedAppRun.absolutePath, "--self-test")
                .apply {
                    environment().clear()
                    environment()["PATH"] = "/usr/bin:/bin"
                    environment()["HOME"] = homeWithSpace.absolutePath
                }
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.readBytes().decodeToString()
            assertEquals("AppRun failed: $output", 0, process.waitFor())
            val expectedCacheDir = File(homeWithSpace, ".cache/TMPlayer")
            assertTrue("AppRun should create user cache dir", expectedCacheDir.isDirectory)
            assertTrue("missing IgnoreUnrecognizedVMOptions in: $output", "-XX:+IgnoreUnrecognizedVMOptions" in output)
            assertTrue("missing AutoCreateSharedArchive in: $output", "-XX:+AutoCreateSharedArchive" in output)
            assertTrue(
                "missing quoted SharedArchiveFile in: $output",
                "\"-XX:SharedArchiveFile=${expectedCacheDir.absolutePath}/tmplayer-appcds.jsa\"" in output,
            )
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
