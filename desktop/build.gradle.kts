import java.util.concurrent.TimeUnit
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

// TMPlayer for Windows and Linux (Part B of the 2026-10-03 plan): a Compose Desktop front
// end over :core, playing through libmpv (mediamp).
//
// Release packaging: the MSI comes straight from the Compose plugin (jpackage). The Linux AppImage
// and tarball are built by desktop/packaging/linux/package.sh over createDistributable's app
// image, because jpackage's own .desktop file cannot carry StartupWMClass or the full category
// list. The plugin's deb and rpm still work for local builds, but are not released.

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.test.retry)
}

kotlin { jvmToolchain(21) }

// The release passes the tag's x.y.z (-PdesktopVersion=1.18.0). Anything else is a development
// build, numbered below every release so that its MSI never blocks the upgrade to a real one.
val desktopVersion: String = providers.gradleProperty("desktopVersion").getOrElse("1.0.0-dev")

// The version the installers carry, under the release numbering (docs/RELEASING.md, and
// ReleaseVersion.installerVersion in :core, which a desktop test holds this to): major.minor and
// patch*100 + stage, where a test version vX.Y.Z-beta.N is stage N, the release 99 and anything
// else (-dev, -ci.N, -test.N) 0. 1.28.2-beta.1 is 1.28.201 and 1.28.2 is 1.28.299, so Windows
// Installer, which compares only three fields, the third up to 65535, orders a test version
// between the release before it and its own release. jpackage wants a plain x.y.z.
val installerVersion: String = run {
    val name = desktopVersion.trim().removePrefix("v").substringBefore('+')
    val fields = name.substringBefore('-').split('.').map { it.toIntOrNull() }
    require(fields.size == 3 && fields.all { it != null }) { "desktopVersion $desktopVersion is not x.y.z or x.y.z-suffix" }
    val (major, minor, patch) = fields.map { it!! }
    val suffix = name.substringAfter('-', "")
    val stage = when {
        suffix.isEmpty() -> 99
        else -> Regex("""beta\.(\d+)""").matchEntire(suffix)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..98 } ?: 0
    }
    require(major <= 255 && minor <= 255 && patch * 100 + stage <= 65535) { "desktopVersion $desktopVersion does not fit an MSI version" }
    "$major.$minor.${patch * 100 + stage}"
}
val packagingDir = layout.projectDirectory.dir("packaging")

// The same local.properties the Android build reads, for the same Telegram API credentials.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// Which runtime this build ships in ~/.local/share/TMPlayer/natives (os/NativeRefresh): the SHA-256 of
// the pinned natives' lines in natives/linux-2-35/PINS.txt, so it changes exactly when a shipped
// library does, not with the app version. Blank for a build that swaps none in (nothing is refreshed).
// Set below, where the pins are read; the build info task reads it lazily.
var linuxNativesId = ""

// The support surfaces (the first-run card, the Settings and About rows, the sponsor sheet and cards,
// the reminder notification): the same -PtmSupport property as :app. There is no Play build here, so
// the default is on; `./gradlew :desktop:run -PtmSupport=off` hides them all.
val supportEnabled: Boolean = when (val flag = (findProperty("tmSupport") as String?)?.trim()?.lowercase()) {
    null, "", "on" -> true
    "off" -> false
    else -> throw GradleException("-PtmSupport must be on or off, not '$flag'")
}

// Credentials and version reach the app as a generated object, the desktop's BuildConfig.
val generateBuildInfo = tasks.register("generateBuildInfo") {
    val out = layout.buildDirectory.dir("generated/buildinfo")
    val apiId = localProps.getProperty("TG_API_ID") ?: "0"
    val apiHash = localProps.getProperty("TG_API_HASH") ?: ""
    // Optional: without it the desktop hides online subtitles, as the Android build does.
    val openSubtitlesKey = localProps.getProperty("OPENSUBTITLES_API_KEY") ?: System.getenv("OPENSUBTITLES_API_KEY") ?: ""
    inputs.property("apiId", apiId)
    inputs.property("apiHash", apiHash)
    inputs.property("openSubtitlesKey", openSubtitlesKey)
    // Optional: without it the desktop does not offer MSone's subtitles, as on Android.
    val msoneKey = localProps.getProperty("MSONE_GATEWAY_KEY") ?: System.getenv("MSONE_GATEWAY_KEY") ?: ""
    inputs.property("msoneKey", msoneKey)
    // Optional: without it films get no posters, as on Android; shows still come from TVmaze.
    val tmdbKey = localProps.getProperty("TMDB_API_KEY") ?: System.getenv("TMDB_API_KEY") ?: ""
    inputs.property("tmdbKey", tmdbKey)
    // The web proxy for a detail page's other scores, as on Android; a blank value turns them off.
    val omdbProxyUrl = (localProps.getProperty("OMDB_PROXY_URL") ?: System.getenv("OMDB_PROXY_URL") ?: "https://web.tmplayer.org/tmdb/omdb").trim()
    inputs.property("omdbProxyUrl", omdbProxyUrl)
    // Optional: without it the desktop has nowhere to send a crash report, and Settings and the
    // setup never offer the switch, as on Android. The desktop's own Sentry project first
    // (tmplayer-desktop), else the phone's; a blank value counts as none.
    val sentryDsn = listOf("SENTRY_DSN_DESKTOP", "SENTRY_DSN")
        .flatMap { listOf(localProps.getProperty(it), System.getenv(it)) }
        .firstOrNull { !it.isNullOrBlank() }
        .orEmpty()
    inputs.property("sentryDsn", sentryDsn)
    // Optional: the log inbox's address (workers/log-inbox), as on Android. Empty hides "Wrong title?"
    // and the question after a rename; an address that is not https counts as none.
    val logUploadUrl = (localProps.getProperty("LOG_UPLOAD_URL") ?: System.getenv("LOG_UPLOAD_URL") ?: "").trim()
    inputs.property("logUploadUrl", logUploadUrl)
    inputs.property("supportEnabled", supportEnabled)
    inputs.property("version", desktopVersion)
    inputs.property("installerVersion", installerVersion)
    inputs.property("nativesId", providers.provider { linuxNativesId })
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile.resolve("com/tmplayer/desktop").apply { mkdirs() }
        dir.resolve("BuildInfo.kt").writeText(
            """
            |package com.tmplayer.desktop
            |
            |internal object BuildInfo {
            |    const val VERSION = "$desktopVersion"
            |    const val INSTALLER_VERSION = "$installerVersion"
            |    const val TG_API_ID = $apiId
            |    const val TG_API_HASH = "$apiHash"
            |    const val OPENSUBTITLES_API_KEY = "$openSubtitlesKey"
            |    const val MSONE_GATEWAY_KEY = "$msoneKey"
            |    const val TMDB_API_KEY = "$tmdbKey"
            |    const val OMDB_PROXY_URL = "$omdbProxyUrl"
            |    const val SENTRY_DSN = "$sentryDsn"
            |    const val LOG_UPLOAD_URL = "$logUploadUrl"
            |    const val NATIVES_ID = "$linuxNativesId"
            |    const val SUPPORT_ENABLED = $supportEnabled
            |}
            |""".trimMargin(),
        )
    }
}
kotlin.sourceSets.main { kotlin.srcDir(generateBuildInfo) }

// The debug "No poster only" switch for development runs only: its English words are compiled in
// just when `-PtmDevTools` is given (and installed with `-Dtmplayer.dev=true`), so a packaged desktop
// app carries neither the switch nor the words.
if (providers.gradleProperty("tmDevTools").isPresent) kotlin.sourceSets.main { kotlin.srcDir("../app/src/dev/shared") }

// The Android promo build's demo library (plain Kotlin over :core), for the desktop's promo shots.
kotlin.sourceSets.test { kotlin.srcDir("../app/src/promo/shared") }
// The fake TDLib client, shared with core and app tests.
kotlin.sourceSets.test { kotlin.srcDir("../core/src/testShared/kotlin") }

// The tests ask for less motion themselves (Motion.reduced); the machine's own setting stays out
// of them, since the macOS and Windows CI runners have animations off and Linux has none.
val skikoAwtJar: Configuration = configurations.detachedConfiguration(
    dependencies.create("org.jetbrains.skiko:skiko-awt:${StoreRuntimeJars.PATCHED_SKIKO}"),
).apply { isTransitive = false }
tasks.withType<Test>().configureEach {
    systemProperty("tmplayer.systemReducedMotion", "false")
    // The jar's own classes, for Direct3DContextHandlerTest to compare ours with.
    systemProperty("tmplayer.skikoAwtJar", skikoAwtJar.singleFile.path)
    // Picture generators (store, site and review pictures, only a png size asserted) run with -Pshots=true.
    // Whole classes of them are left out here; one test among real ones calls assumeShots() (src/test).
    val shots = providers.gradleProperty("shots").orNull == "true"
    systemProperty("tmplayer.shots", shots.toString())
    if (!shots) {
        listOf(
            "PromoShots",
            "DetailSheetRenderTest",
            "TitlePagesRenderTest",
            "ThemeAuditRenderTest",
            "DownloadsRenderTest",
            "TileRenderTest",
            "BrowseRenderTest",
            "HeroPillsShots",
        ).forEach { exclude("**/$it.class") }
    }
    // The slowest classes (about 5 minutes together, of the 10 the suite takes) run in the nightly set and with
    // -Pheavy=true (or TM_HEAVY_TESTS=1, which desktop-check.yml sets for a hand-started run), not on a push or a pull request.
    val heavy = providers.gradleProperty("heavy").orNull == "true" || System.getenv("TM_HEAVY_TESTS") == "1"
    if (!heavy) {
        listOf("PlayerMouseTest", "ScreenInvariantsTest", "ScreenAuditShotsTest", "SeekPreviewShotsTest")
            .forEach { exclude("**/$it.class") }
    }
    // On CI only, a failed test runs again (twice at most) before the run is red: a frame that came
    // late on a loaded runner is not a bug. Over 25 failures is a real break and is not retried.
    if (System.getenv("CI") != null) {
        retry {
            maxRetries.set(2)
            maxFailures.set(25)
            failOnPassedAfterRetry.set(false)
        }
    }
}

val hostOs: String = System.getProperty("os.name").lowercase()
val hostArm: Boolean = System.getProperty("os.arch").let { it == "aarch64" || it == "arm64" }
val hostMac: Boolean = hostOs.contains("mac")
val mpvRuntime = when {
    hostOs.contains("win") -> libs.mediamp.runtime.windows.x64
    // Apple Silicon only: the DMG is built on an arm64 runner, and Intel Macs are not offered.
    hostMac -> libs.mediamp.runtime.macos.arm64
    else -> libs.mediamp.runtime.linux.x64
}

// Every package is xz, LZMA or cab compressed on the outside, which cannot squeeze a jar that is
// already deflated inside. So each external runtime jar is rewritten with its entries stored, and
// the outer compressor then sees the raw bytes: the Linux tarball drops from 176 MB to about 77 MB.
// The same pass also does two things to specific jars:
//  - tdl-coroutines carries TDLib for six OS and CPU pairs (about 330 MB unpacked). Each installer
//    only ever loads its own, so the other five are removed: about 85 MB off every package.
//  - On a Linux host, the ELF .so entries (libtdjsonjava, libmpv and FFmpeg) are stripped of
//    symbols that nothing reads at runtime. Windows DLLs are left alone.
//  - The mediamp mpv runtime jar stores libmpv and FFmpeg once per SONAME (three byte-identical copies);
//    they are written once and shared by their names (JarSharing): 77 MB to 41 MB, about 11 MB off the AppImage.
//  - On a Mac host, the kept libtdjsonjava.dylib has any reference to the build machine's
//    Homebrew (tdl-coroutines 15.0.0 linked libjvm, libssl and libcrypto by absolute /opt/homebrew
//    paths, upstream g000sha256/tdl-coroutines#163) rewritten to @rpath/<name> and is signed again
//    ad hoc. From 16.0.0 TDLib links OpenSSL statically and only system libraries remain (17.0.0's
//    macos/arm64 loads libz, libc++ and libSystem from /usr/lib), so this is a no-op kept as a
//    guard, and the OpenSSL the app carries (macOpenSsl below, loaded by MacOpenSsl) is unused by
//    TDLib; removing both needs a Mac run.
//  - On a Linux x64 host given -PtmplayerLinuxNatives=<dir> (or TMPLAYER_LINUX_NATIVES), the TDLib
//    and the libmpv libraries that need glibc 2.38 or GCC 13's libstdc++ are replaced by the ones
//    scripts/build-tdlib-linux.sh and scripts/build-mpv-linux-2-35.sh build on Ubuntu 22.04, which
//    run on glibc 2.35 (issue #30). Each file must match natives/linux-2-35/PINS.txt by SHA-256, or
//    the build stops. Without the property nothing changes (jar contents as published).
// A signed jar (META-INF/*.SF) is only ever stored, never changed, so its signature stays valid.
// The transform runs per host OS, since the kept TDLib and the strip step both depend on it, and
// the installers are built on the matching host. The self-test proves the TDLib that remains loads.
val tdlibKeep = when {
    hostOs.contains("win") -> "windows/x64/"
    hostMac -> if (hostArm) "macos/arm64/" else "macos/x64/"
    else -> if (hostArm) "linux/arm64/" else "linux/x64/"
}

// The rebuilt Linux x64 natives (natives/linux-2-35/PINS.txt): sha256, file under the folder, jar
// name prefix, jar entry. Active on a Linux x64 host with the folder given; never committed.
val linuxNativesDir: File? = providers.gradleProperty("tmplayerLinuxNatives")
    .orElse(providers.environmentVariable("TMPLAYER_LINUX_NATIVES"))
    .orNull?.takeIf { it.isNotBlank() }?.let { rootProject.file(it) }
val linuxNativePins: List<String> =
    if (linuxNativesDir == null) {
        emptyList()
    } else if (hostOs.contains("win") || hostMac || hostArm) {
        logger.warn("tmplayerLinuxNatives is set, but only a Linux x64 build uses it; ignored on this host")
        emptyList()
    } else {
        val pinsFile = rootProject.file("natives/linux-2-35/PINS.txt")
        val pins = pinsFile.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { line ->
            val f = line.split(Regex("\\s+"))
            require(f.size == 4 && Regex("[0-9a-f]{64}").matches(f[0])) { "natives/linux-2-35/PINS.txt: bad line '$line'" }
            f.joinToString("|")
        }
        require(pins.isNotEmpty()) { "natives/linux-2-35/PINS.txt lists no files" }
        val missing = pins.map { it.split("|")[1] }.distinct().filter { !File(linuxNativesDir, it).isFile }
        if (!linuxNativesDir.isDirectory || missing.isNotEmpty()) {
            throw GradleException(
                "tmplayerLinuxNatives=$linuxNativesDir is set, but " +
                    (if (!linuxNativesDir.isDirectory) "it is not a folder" else "these pinned files are missing in it: $missing") +
                    ". Build them with scripts/build-tdlib-linux.sh and scripts/build-mpv-linux-2-35.sh " +
                    "(natives/linux-2-35/PINS.txt lists what the build expects), or leave the property out.",
            )
        }
        pins
    }
linuxNativesId = if (linuxNativePins.isEmpty()) {
    ""
} else {
    MessageDigest.getInstance("SHA-256").digest(linuxNativePins.joinToString("\n").toByteArray())
        .joinToString("") { "%02x".format(it) }
}
// The name is the transform's cache identity: change it whenever the transform's output changes.
val jarsStored: Attribute<Boolean> = Attribute.of("com.tmplayer.jarsStoredV6", Boolean::class.javaObjectType)

// Shared entries for libmpv and FFmpeg: used by StoreRuntimeJars, and again after ProGuard, whose
// rewrite of every jar puts each name's copy back.
object JarSharing {
    private const val SIZE_FLOOR = 100_000

    /**
     * Rewrites a jar of stored entries so that entries with identical bytes (over 100 KB) share one
     * local header and one copy of the data: several central directory records point at the same
     * offset. A zip reader finds each name in the central directory and takes the sizes and the CRC
     * from it, so every name still reads back its own, unchanged bytes (java.util.zip.ZipFile does;
     * checked on the mediamp runtime jar, 54 entries identical, 77.2 MB down to 41.6 MB). A reader
     * that walks local headers one after the other would see each shared copy once, which is why
     * this is limited to the jar the loader opens through the central directory. Entry times are set
     * to the zip epoch, nothing reads them.
     */
    fun share(file: File) {
        val rewritten = File(file.path + ".shared")
        class Record(val name: ByteArray, val crc: Long, val size: Int, val offset: Long)
        val records = ArrayList<Record>()
        ZipFile(file).use { zin ->
            DataOutputStream(rewritten.outputStream().buffered()).use { out ->
                var pos = 0L
                val firstCopy = HashMap<String, Long>()
                fun le(n: Long, bytes: Int) {
                    for (i in 0 until bytes) out.write(((n shr (8 * i)) and 0xff).toInt())
                    pos += bytes
                }
                for (entry in zin.entries()) {
                    check(entry.method == ZipEntry.STORED) { "${file.name}: ${entry.name} is not stored" }
                    val bytes = if (entry.isDirectory) ByteArray(0) else zin.getInputStream(entry).use { it.readBytes() }
                    val name = entry.name.toByteArray(Charsets.UTF_8)
                    val key = if (bytes.size > SIZE_FLOOR) {
                        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } + ":" + bytes.size
                    } else {
                        null
                    }
                    val shared = key?.let { firstCopy[it] }
                    val offset: Long
                    if (shared != null) {
                        offset = shared
                    } else {
                        offset = pos
                        le(0x04034b50, 4); le(10, 2); le(0x0800, 2); le(0, 2); le(0, 2); le(0x21, 2)
                        le(entry.crc, 4); le(bytes.size.toLong(), 4); le(bytes.size.toLong(), 4)
                        le(name.size.toLong(), 2); le(0, 2)
                        out.write(name); pos += name.size
                        out.write(bytes); pos += bytes.size
                        if (key != null) firstCopy[key] = offset
                    }
                    records += Record(name, entry.crc, bytes.size, offset)
                }
                val centralStart = pos
                for (r in records) {
                    le(0x02014b50, 4); le(20, 2); le(10, 2); le(0x0800, 2); le(0, 2); le(0, 2); le(0x21, 2)
                    le(r.crc, 4); le(r.size.toLong(), 4); le(r.size.toLong(), 4)
                    le(r.name.size.toLong(), 2); le(0, 2); le(0, 2); le(0, 2); le(0, 2); le(0, 4); le(r.offset, 4)
                    out.write(r.name); pos += r.name.size
                }
                val centralSize = pos - centralStart
                check(records.size < 0xffff && pos < 0xffffffffL) { "${file.name} is too big for a plain zip" }
                le(0x06054b50, 4); le(0, 2); le(0, 2); le(records.size.toLong(), 2); le(records.size.toLong(), 2)
                le(centralSize, 4); le(centralStart, 4); le(0, 2)
            }
        }
        // Read it back before it replaces the original: every name, same size and same bytes.
        ZipFile(file).use { before ->
            ZipFile(rewritten).use { after ->
                for (e in before.entries()) {
                    val shared = checkNotNull(after.getEntry(e.name)) { "${file.name}: lost ${e.name}" }
                    check(shared.size == e.size && shared.crc == e.crc) { "${file.name}: ${e.name} changed" }
                    if (!e.isDirectory) {
                        check(after.getInputStream(shared).use { it.readBytes() }.contentEquals(before.getInputStream(e).use { it.readBytes() })) {
                            "${file.name}: ${e.name} reads back differently"
                        }
                    }
                }
            }
        }
        Files.move(rewritten.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    /** Fails where the jar is bigger than its different contents: some library is still in it twice. */
    fun checkNoSecondCopy(file: File) {
        val once = ZipFile(file).use { zip ->
            zip.entries().asSequence().distinctBy { if (it.size > SIZE_FLOOR) "${it.crc}:${it.size}" else it.name }.sumOf { it.size }
        }
        // Headers and the central directory are far under the floor, a second copy is over it.
        check(file.length() < once + SIZE_FLOOR) {
            "${file.name} holds a library twice: ${file.length()} bytes for $once bytes of different entries"
        }
    }
}

abstract class StoreRuntimeJars : TransformAction<StoreRuntimeJars.Params> {
    interface Params : TransformParameters {
        @get:Input
        val keep: Property<String>

        @get:Input
        val stripElf: Property<Boolean>

        @get:Input
        val patchMachO: Property<Boolean>

        /** "sha256|file|jar name prefix|jar entry" per rebuilt native (natives/linux-2-35/PINS.txt). */
        @get:Input
        val nativePins: ListProperty<String>

        /** Where the pinned files are. Not an input itself: the files' bytes are (below), and they must match the pins. */
        @get:Internal
        val nativesDir: Property<String>

        @get:InputFiles
        @get:PathSensitive(PathSensitivity.NONE)
        val nativeFiles: ConfigurableFileCollection
    }

    companion object {
        /** The Skiko that org/jetbrains/skiko/context/Direct3DContextHandler.java was copied from. */
        const val PATCHED_SKIKO = "0.150.2"
    }

    @get:InputArtifact
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val input: Provider<FileSystemLocation>

    override fun transform(outputs: TransformOutputs) {
        val jar = input.get().asFile
        if (!jar.name.endsWith(".jar")) {
            outputs.file(input)
            return
        }
        // Skiko's Direct3DContextHandler is replaced by ours (src/main/java). The copy was made from
        // one version of Skiko, so any other stops the build until it is made again or dropped.
        val skiko = jar.name.startsWith("skiko-awt-") && !jar.name.startsWith("skiko-awt-runtime-")
        val replacedByUs = "org/jetbrains/skiko/context/Direct3DContextHandler.class"
        if (skiko) {
            require(jar.name == "skiko-awt-$PATCHED_SKIKO.jar") { "Direct3DContextHandler was copied from Skiko $PATCHED_SKIKO, not ${jar.name}" }
            require(ZipFile(jar).use { it.getEntry(replacedByUs) != null }) { "${jar.name} has no $replacedByUs" }
        }
        val tdlib = jar.name.startsWith("tdl-coroutines-jvm")
        // TDLib's loader is ours (src/main/kotlin/dev/g000sha256/tdl), so the library's is left out.
        val tdlLoader = "dev/g000sha256/tdl/TdlSystemLibraryKt.class"
        if (tdlib) require(ZipFile(jar).use { it.getEntry(tdlLoader) != null }) { "${jar.name} has no $tdlLoader" }
        val keep = parameters.keep.get()
        val native = Regex("^(linux|macos|windows)/")
        val strip = parameters.stripElf.get()
        val patchMac = parameters.patchMachO.get()
        // The rebuilt natives for this jar, entry name to the file's verified bytes.
        val pinned = parameters.nativePins.get().map { it.split("|") }.filter { jar.name.startsWith(it[2]) }
        val replaced = HashSet<String>()
        val tmp = Files.createTempDirectory("tmplayer-jar").toFile()
        try {
            ZipFile(jar).use { zin ->
                val signed = zin.entries().asSequence().any {
                    it.name.startsWith("META-INF/") && it.name.endsWith(".SF")
                }
                val outJar = outputs.file(jar.name)
                ZipOutputStream(outJar.outputStream().buffered()).use { zout ->
                    zout.setLevel(Deflater.NO_COMPRESSION)
                    // The same library appears under several names in a jar, so strip each once.
                    val stripped = HashMap<Long, ByteArray>()
                    for (entry in zin.entries()) {
                        if (skiko && entry.name == replacedByUs) continue
                        if (tdlib && entry.name == tdlLoader) continue
                        if (tdlib && native.containsMatchIn(entry.name) && !entry.isDirectory && !entry.name.startsWith(keep)) continue
                        var bytes = if (entry.isDirectory) ByteArray(0) else zin.getInputStream(entry).use { it.readBytes() }
                        val pin = if (entry.isDirectory) null else pinned.firstOrNull { it[3] == entry.name }
                        if (pin != null) {
                            bytes = pinnedNative(File(parameters.nativesDir.get(), pin[1]), pin[0])
                            replaced += entry.name
                        }
                        if (strip && !signed && !entry.isDirectory && bytes.size > 4 &&
                            bytes[0] == 0x7f.toByte() && bytes[1] == 'E'.code.toByte() &&
                            bytes[2] == 'L'.code.toByte() && bytes[3] == 'F'.code.toByte()
                        ) {
                            val key = entry.crc * 31 + bytes.size
                            bytes = stripped.getOrPut(key) { stripElf(bytes, tmp) }
                        }
                        if (tdlib && patchMac && entry.name.endsWith(".dylib")) bytes = portableMachO(bytes, tmp)
                        val crc = CRC32().apply { update(bytes) }
                        zout.putNextEntry(
                            ZipEntry(entry.name).apply {
                                time = entry.time
                                if (!entry.isDirectory) {
                                    method = ZipEntry.STORED
                                    size = bytes.size.toLong()
                                    compressedSize = bytes.size.toLong()
                                    this.crc = crc.value
                                } else {
                                    method = ZipEntry.STORED
                                    size = 0
                                    compressedSize = 0
                                    this.crc = 0
                                }
                            },
                        )
                        zout.write(bytes)
                        zout.closeEntry()
                    }
                }
                // libmpv and FFmpeg sit in this jar once per SONAME the loader needs (libmpv.so,
                // libmpv.so.2, libmpv.so.2.x ...), byte for byte the same. The names stay, the bytes
                // are written once. See JarSharing.
                if (!signed && jar.name.startsWith("mediamp-mpv-runtime")) JarSharing.share(outJar)
            }
            val absent = pinned.map { it[3] }.filter { it !in replaced }
            check(absent.isEmpty()) { "${jar.name} has no entry $absent for natives/linux-2-35/PINS.txt to replace; the jar changed, so the pins need a new recipe" }
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** The bytes of a rebuilt native, only if its SHA-256 is the pinned one: nothing unpinned goes into a package. */
    private fun pinnedNative(file: File, sha256: String): ByteArray {
        check(file.isFile) { "pinned native ${file.path} is missing; build it with scripts/build-tdlib-linux.sh or scripts/build-mpv-linux-2-35.sh" }
        val bytes = file.readBytes()
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(actual == sha256) {
            "${file.path} has SHA-256 $actual, natives/linux-2-35/PINS.txt pins $sha256. " +
                "Rebuild it with the scripts, or update the pin if the recipe changed on purpose."
        }
        return bytes
    }

    /**
     * Points every reference to a library outside the system (/usr/lib, /System) at @rpath/<name>
     * and signs the result ad hoc again, as Apple Silicon requires. Fails the build rather than
     * ship a library that only loads on a Mac with the build machine's Homebrew.
     */
    private fun portableMachO(bytes: ByteArray, dir: File): ByteArray {
        val f = File(dir, "lib.dylib")
        f.writeBytes(bytes)
        val foreign = machORefs(f, dir).filter { it.startsWith("/") && !it.startsWith("/usr/lib/") && !it.startsWith("/System/") }
        if (foreign.isEmpty()) return bytes
        run(dir, "install_name_tool", *foreign.flatMap { listOf("-change", it, "@rpath/" + it.substringAfterLast('/')) }.toTypedArray(), f.path)
        run(dir, "codesign", "--force", "--sign", "-", f.path)
        val left = machORefs(f, dir).filter { it in foreign }
        check(left.isEmpty()) { "still linked by absolute path: $left" }
        return f.readBytes()
    }

    /** The libraries a Mach-O file loads, by `otool -L` (its own install name included). */
    private fun machORefs(f: File, dir: File): List<String> =
        run(dir, "otool", "-L", f.path).lines().drop(1).map { it.trim().substringBefore(" (") }.filter { it.isNotEmpty() }

    private fun run(dir: File, vararg cmd: String): String {
        val p = ProcessBuilder(*cmd).directory(dir).redirectErrorStream(true).start()
        val out = p.inputStream.readBytes().decodeToString()
        check(p.waitFor() == 0) { "${cmd.first()} failed: $out" }
        return out
    }

    /** Runs `strip --strip-unneeded` over a copy, and keeps the original if strip is missing or fails. */
    private fun stripElf(bytes: ByteArray, dir: File): ByteArray {
        val f = File(dir, "lib.so")
        f.writeBytes(bytes)
        return try {
            val p = ProcessBuilder("strip", "--strip-unneeded", f.path).redirectErrorStream(true).start()
            p.inputStream.readBytes()
            if (p.waitFor() == 0 && f.length() in 1 until bytes.size.toLong()) f.readBytes() else bytes
        } catch (e: IOException) {
            bytes
        }
    }
}

dependencies {
    attributesSchema { attribute(jarsStored) }
    artifactTypes.getByName("jar") { attributes.attribute(jarsStored, false) }
    registerTransform(StoreRuntimeJars::class) {
        from.attribute(jarsStored, false).attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "jar")
        to.attribute(jarsStored, true).attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "jar")
        parameters.keep.set(tdlibKeep)
        parameters.stripElf.set(!hostOs.contains("win") && !hostMac)
        parameters.patchMachO.set(hostMac)
        parameters.nativePins.set(linuxNativePins)
        linuxNativesDir?.let { dir ->
            if (linuxNativePins.isNotEmpty()) {
                parameters.nativesDir.set(dir.path)
                linuxNativePins.map { File(dir, it.split("|")[1]) }.distinct().forEach { parameters.nativeFiles.from(it) }
            }
        }
    }
}
configurations.named("runtimeClasspath") {
    attributes.attribute(jarsStored, true)
    // The extended icon set (38 MB) only arrives through mediamp, which never touches it. The app
    // draws its own icons, TmIcons.
    exclude(group = "org.jetbrains.compose.material", module = "material-icons-extended")
    exclude(group = "org.jetbrains.compose.material", module = "material-icons-extended-desktop")
    exclude(group = "androidx.compose.material", module = "material-icons-extended")
    exclude(group = "androidx.compose.material", module = "material-icons-extended-desktop")
    // mediamp's published desktop modules also list Compose's UI test kit as a runtime dependency,
    // which drags JUnit, Hamcrest and kotlinx-coroutines-test into the package. None of its classes
    // reference them, and coroutines-test registers a ServiceLoader handler that, once ProGuard has
    // removed its class, kills the app on the first uncaught coroutine error. The tests resolve
    // their own copies through testRuntimeClasspath.
    exclude(group = "org.jetbrains.compose.ui", module = "ui-test")
    exclude(group = "org.jetbrains.compose.ui", module = "ui-test-desktop")
    exclude(group = "org.jetbrains.compose.ui", module = "ui-test-junit4")
    exclude(group = "org.jetbrains.compose.ui", module = "ui-test-junit4-desktop")
    exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-test")
    exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-test-jvm")
    exclude(group = "junit", module = "junit")
    exclude(group = "org.hamcrest")
}

dependencies {
    implementation(project(":core"))
    implementation(project(":ui"))
    implementation(compose.desktop.currentOs)
    implementation(libs.cmp.material3)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.appdirs)
    implementation(libs.zxing.core)
    implementation(libs.mediamp.api)
    implementation(libs.mediamp.mpv)
    // libmpv and its FFmpeg for the OS being built on, and only that one: installers are made on
    // the matching host anyway, and each runtime is 30 to 75 MB the other two would never load.
    runtimeOnly(mpvRuntime)
    implementation(libs.dbus.java.core)
    implementation(libs.dbus.java.transport.native.unixsocket)
    implementation(libs.jna)
    implementation(libs.jna.platform)
    implementation(libs.filekit.dialogs.compose)
    // In-app trailers (ui/TrailerEngine.kt): JCEF's Java API and loader only. Chromium is
    // downloaded on the first trailer, with consent. JOGL and GlueGen serve JCEF's off-screen
    // mode, which TMPlayer does not use (its browser is a windowed one), so they stay out: 5.5 MB.
    implementation(libs.jcefmaven) {
        exclude(group = "me.friwi", module = "jogl-all")
        exclude(group = "me.friwi", module = "gluegen-rt")
    }
    // The Cast protocol's messages are JSON (CP73). Already on the runtime classpath through
    // :core's jvm target; named here so the cast client compiles against it.
    implementation(libs.json)
    // Crash reports, only once the viewer turns them on (DesktopCrashReports): the plain JVM SDK,
    // with no integration of its own beyond the uncaught exception handler.
    implementation(libs.sentry)
    runtimeOnly(libs.slf4j.nop)

    testImplementation(libs.asm)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // ComposeUiTest: the browse keyboard and the player's mouse driven off screen.
    testImplementation(libs.cmp.ui.test.junit4)
}

// Per-user cache directory for JVM AppCDS dynamic class archives during local Desktop runs only.
// A packaged app gets the JDK's base archive instead (below): an AppImage is mounted at a new path
// on every start, so an archive of its classes written by one start never loads in the next.
val appCdsCacheDir: File = when {
    hostOs.contains("win") -> {
        val localAppData = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let(::File)
            ?: File(System.getProperty("user.home"), "AppData/Local")
        File(localAppData, "TMPlayer/Cache")
    }
    hostMac -> File(System.getProperty("user.home"), "Library/Caches/TMPlayer")
    else -> {
        val xdg = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }?.let(::File)
            ?: File(System.getProperty("user.home"), ".cache")
        File(xdg, "TMPlayer")
    }
}
val appCdsFile: File = File(appCdsCacheDir, "tmplayer-appcds.jsa")
val appCdsJvmArgs: List<String> = listOf(
    "-XX:+IgnoreUnrecognizedVMOptions",
    "-XX:+AutoCreateSharedArchive",
    "-XX:SharedArchiveFile=${appCdsFile.absolutePath}",
)

// The player on its own, over a file on disk, for working on it without a Telegram account:
// ./gradlew :desktop:runPlayerDev --args="--file /path/to/clip.mkv"
tasks.register<JavaExec>("runPlayerDev") {
    group = "application"
    description = "Plays a local video through the desktop PlayerScreen (pass --args=\"--file <path>\")."
    mainClass.set("com.tmplayer.desktop.player.DevPlayerMainKt")
    classpath = project.extensions.getByType<JavaPluginExtension>().sourceSets["main"].runtimeClasspath
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    jvmArgs("-Dsun.java2d.uiScale.enabled=true")
    // No AppCDS archive here: this runs from class folders, which a dynamic archive cannot hold
    // ("Cannot have non-empty directory in paths"), and the JVM then exits 1 as the harness quits,
    // which failed the Windows "Fullscreen round trip" step after the round trip itself was fine.
}

// The trailer player on its own (trailer/DevTrailerMain.kt), for a real Windows, Linux or Mac:
// ./gradlew :desktop:runTrailerSmoke --args="--dir /tmp/tm-browser [--natives <jar>] [--key <id>]"
tasks.register<JavaExec>("runTrailerSmoke") {
    group = "application"
    description = "Installs the trailer player into --dir, plays a trailer and ends 0 once it plays."
    mainClass.set("com.tmplayer.desktop.trailer.DevTrailerMainKt")
    classpath = project.extensions.getByType<JavaPluginExtension>().sourceSets["main"].runtimeClasspath
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    jvmArgs("--add-opens=java.desktop/sun.awt=ALL-UNNAMED", "--add-opens=java.desktop/java.awt.peer=ALL-UNNAMED")
    providers.gradleProperty("cefLog").orNull?.let { jvmArgs("-Dtmplayer.cefLog=$it") }
    if (hostMac) jvmArgs("--add-opens=java.desktop/sun.lwawt=ALL-UNNAMED", "--add-opens=java.desktop/sun.lwawt.macosx=ALL-UNNAMED")
}

// ProGuard writes every jar it produces deflated again, which would undo StoreRuntimeJars for the
// release image. So each output jar is rewritten with its entries stored, as the transform does, and
// the mpv runtime's copies are shared again. This comes before the class archive is recorded, which
// holds each jar's size.
tasks.matching { it.name == "proguardReleaseJars" }.configureEach {
    doLast {
        val jars = outputs.files.asFileTree.matching { include("**/*.jar") }.files
        jars.forEach { jar ->
            val tmp = File(jar.path + ".stored")
            ZipFile(jar).use { zin ->
                ZipOutputStream(tmp.outputStream().buffered()).use { zout ->
                    for (entry in zin.entries()) {
                        val bytes = if (entry.isDirectory) ByteArray(0) else zin.getInputStream(entry).use { it.readBytes() }
                        zout.putNextEntry(
                            ZipEntry(entry.name).apply {
                                time = entry.time
                                method = ZipEntry.STORED
                                size = bytes.size.toLong()
                                compressedSize = bytes.size.toLong()
                                crc = CRC32().apply { update(bytes) }.value
                            },
                        )
                        zout.write(bytes)
                        zout.closeEntry()
                    }
                }
            }
            Files.move(tmp.toPath(), jar.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        val mpv = jars.filter { it.name.startsWith("mediamp-mpv-runtime") }
        check(mpv.isNotEmpty()) { "no mediamp-mpv-runtime jar in ProGuard's output to share the libraries of" }
        mpv.forEach {
            JarSharing.share(it)
            JarSharing.checkNoSecondCopy(it)
        }
    }
}

// Every class of the app's own code in ProGuard's jars must load and link with the verifier on
// (ClassLinkCheck). ProGuard computes each method's stack map frames again, and in 1.28.1 it wrote
// frames the JVM refused for SeriesKt (HX1): the desktop app crashed on the first show it drew.
// Run on the jars alone, as the app's classpath, before any release image or installer is made;
// the packaged app's --self-test checks the same again on its bundled runtime.
val verifyReleaseClasses = tasks.register<JavaExec>("verifyReleaseClasses") {
    group = "verification"
    description = "Links every com.tmplayer class of the ProGuard output with the bytecode verifier on."
    dependsOn("proguardReleaseJars")
    mainClass.set("com.tmplayer.desktop.ClassLinkCheck")
    classpath(provider { tasks.getByName("proguardReleaseJars").outputs.files.asFileTree.matching { include("**/*.jar") } })
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    jvmArgs("-Djava.awt.headless=true")
    val marker = layout.buildDirectory.file("verify-release-classes/passed")
    outputs.file(marker)
    doLast { marker.get().asFile.writeText("passed\n") }
}
tasks.matching { it.name == "createReleaseDistributable" || it.name.startsWith("packageRelease") }.configureEach {
    dependsOn(verifyReleaseClasses)
}

// LICENSE, the OpenSSL permission, the third-party notices and the fonts' OFL travel inside the
// app image, so the MSI, the tarball, the AppImage and the AUR package all carry them without each
// packaging step copying them again. Compose copies appResourcesRootDir/common into the image's app/resources
// (lib/app/resources on Linux) and names that folder in the compose.application.resources.dir
// system property, which is where the About screen reads them from.
val legalResources = layout.buildDirectory.dir("legal-resources")
val syncLegalResources = tasks.register<Sync>("syncLegalResources") {
    from(
        rootProject.file("LICENSE"),
        rootProject.file("LICENSE-OPENSSL-EXCEPTION.md"),
        rootProject.file("THIRD_PARTY_NOTICES.md"),
    )
    // The OFL text and copyright lines of the Noto fonts :ui bundles for scripts the system lacks.
    from(project(":ui").file("src/jvmMain/resources/fonts/OFL.txt")) { rename { "OFL-Noto.txt" } }
    from(project(":ui").file("src/jvmMain/resources/fonts/OFL-Manrope.txt"))
    // The splash's pictures (art/icon-square.svg as it is, packaging/icons/generate.sh).
    from(packagingDir.dir("splash"))
    into(legalResources.map { it.dir("common") })
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(syncLegalResources) }

// The OpenSSL 3 that macOS TDLib links (see StoreRuntimeJars and MacOpenSsl): Homebrew's openssl@3
// on the Mac that builds the DMG (or -PmacOpenSsl=<its prefix>), copied into the macos-arm64
// resources, which Compose merges into the app's resources on a Mac only. Each library gets an
// @rpath install name, libssl finds libcrypto by that name, nothing points into Homebrew any more,
// and both are signed again ad hoc.
val macOpenSsl = tasks.register("macOpenSsl") {
    onlyIf { hostMac }
    val out = legalResources.map { it.dir("macos-arm64") }
    val prefix = providers.gradleProperty("macOpenSsl")
    outputs.dir(out)
    doLast {
        fun run(vararg cmd: String): String {
            val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
            val text = p.inputStream.readBytes().decodeToString()
            check(p.waitFor() == 0) { "${cmd.joinToString(" ")} failed: $text" }
            return text
        }
        val lib = File(prefix.orNull ?: run("brew", "--prefix", "openssl@3").trim(), "lib")
        val dir = out.get().asFile
        dir.deleteRecursively()
        dir.mkdirs()
        val names = listOf("libcrypto.3.dylib", "libssl.3.dylib")
        names.forEach { name ->
            val target = File(dir, name)
            // The real file, not Homebrew's symlink to it, and writable for install_name_tool.
            File(lib, name).canonicalFile.copyTo(target, overwrite = true)
            target.setWritable(true)
            val refs = run("otool", "-L", target.path).lines().drop(2).map { it.trim().substringBefore(" (") }.filter { it.isNotEmpty() }
            val changes = refs.filter { it.startsWith("/") && !it.startsWith("/usr/lib/") && !it.startsWith("/System/") }
                .flatMap { listOf("-change", it, "@rpath/" + it.substringAfterLast('/')) }
            run("install_name_tool", "-id", "@rpath/$name", *changes.toTypedArray(), target.path)
            run("codesign", "--force", "--sign", "-", target.path)
            val left = run("otool", "-L", target.path).lines().drop(1).map { it.trim() }
                .filter { it.startsWith("/") && !it.startsWith("/usr/lib/") && !it.startsWith("/System/") }
            check(left.isEmpty()) { "$name still links $left" }
        }
    }
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(macOpenSsl) }

compose.desktop {
    application {
        mainClass = "com.tmplayer.desktop.MainKt"
        // apple.awt.application.appearance lets the macOS title bar follow the system's light or dark
        // look; other systems ignore it.
        jvmArgs += listOf(
            "-XX:+IgnoreUnrecognizedVMOptions",
            "-Dsun.java2d.uiScale.enabled=true",
            "-Dapple.awt.application.appearance=system",
        )
        // The logo within a fifth of a second, before the JVM has loaded anything (os/FirstPaint,
        // which holds it until the window has painted: hence the opening of java.awt).
        jvmArgs += listOf("-splash:\$APPDIR/resources/splash.png", "--add-opens=java.desktop/java.awt=ALL-UNNAMED")
        // The trailer player (JCEF, trailer/CefTrailerEngine) reaches AWT's peers for its native
        // window, and on a Mac the LWAWT ones; without these the JDK refuses it at the first trailer.
        jvmArgs += listOf("--add-opens=java.desktop/sun.awt=ALL-UNNAMED", "--add-opens=java.desktop/java.awt.peer=ALL-UNNAMED")
        if (hostMac) {
            jvmArgs += listOf("--add-opens=java.desktop/sun.lwawt=ALL-UNNAMED", "--add-opens=java.desktop/sun.lwawt.macosx=ALL-UNNAMED")
        }
        // The release image (createReleaseDistributable, packageReleaseMsi) runs ProGuard over the
        // classpath to drop code nothing reaches: Compose, Material, coroutines and the big
        // libraries are mostly unused. Names are kept and optimisation is off, because the risk is in
        // reflection and JNI, not in size. desktop/proguard-rules.pro says what must survive.
        buildTypes.release.proguard {
            isEnabled.set(true)
            obfuscate.set(false)
            optimize.set(false)
            configurationFiles.from(project.file("proguard-rules.pro"))
        }
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Rpm, TargetFormat.Msi, TargetFormat.Exe)
            packageName = "TMPlayer"
            // jpackage wants a plain x.y.z. The deb and rpm (not published) take the release's own;
            // the MSI and macOS's CFBundleVersion take the installer version, below.
            packageVersion = desktopVersion.removePrefix("v").substringBefore('-').substringBefore('+')
            vendor = "TMPlayer"
            description = "Unofficial Telegram media player"
            copyright = "GPL-3.0-or-later"
            licenseFile.set(rootProject.file("LICENSE"))
            appResourcesRootDir.set(legalResources)
            // What the runtime reaches beyond the modules Compose already adds. Evidence is jdeps
            // over the release image's jars plus suggestRuntimeModules: jdk.security.auth is dbus-java's
            // UnixSystem credentials, jdk.net its unix socket options, jdk.unsupported the protobuf
            // Unsafe in datastore. Nothing references java.sql or java.management, and java.naming
            // still arrives on its own because jdk.security.auth requires it.
            modules("jdk.unsupported", "jdk.security.auth", "jdk.net")
            // Windows only: the Java Access Bridge, which screen readers read Java windows through
            // (os/AssistiveTechnologyGuard).
            if (hostOs.contains("win")) modules("jdk.accessibility")
            linux {
                packageName = "tmplayer"
                iconFile.set(packagingDir.file("icons/tmplayer.png"))
                menuGroup = "AudioVideo;Video;Player;"
                appCategory = "video"
                debMaintainer = "TMPlayer <noreply@github.com>"
                rpmLicenseType = "GPLv3+"
                shortcut = true
            }
            // The DMG (a preview, Apple Silicon, from 1.26.0) is not made by jpackage: the release
            // job signs the app image ad hoc and packs it with hdiutil (.github/actions/desktop-macos),
            // so this only shapes the app bundle. macOS 26 is the floor because the TDLib in
            // tdl-coroutines 15.0.0 was built for it (18.0.0's asks for macOS 11 and the mpv
            // runtime's libraries for 15, so it can come down after a Mac check), and the floor in
            // Info.plist makes an older Mac say so instead of failing at sign in.
            macOS {
                bundleID = "io.github.dracu-lah.tmplayer"
                iconFile.set(packagingDir.file("icons/tmplayer.icns"))
                appCategory = "public.app-category.video"
                minimumSystemVersion = "26.0"
                dockName = "TMPlayer"
                // CFBundleShortVersionString stays the release's x.y.z (1.28.2 for its test
                // versions too); CFBundleVersion, the build number, orders them (1.28.201, 1.28.299).
                packageBuildVersion = installerVersion
                // macOS 15 and later asks before an app talks to devices on the local network
                // (casting to a TV: Cast over mDNS, DLNA over SSDP). The text is what the prompt says.
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSLocalNetworkUsageDescription</key>
                        <string>TMPlayer looks for TVs on your network to cast the video you are watching to them.</string>
                        <key>NSBonjourServices</key>
                        <array>
                            <string>_googlecast._tcp</string>
                        </array>
                    """.trimIndent()
                }
            }
            windows {
                iconFile.set(packagingDir.file("icons/tmplayer.ico"))
                // Start menu folder, desktop shortcut, installed under %LOCALAPPDATA% without an
                // administrator prompt. The upgrade code never changes: it is what lets a newer
                // MSI replace an older one instead of installing beside it.
                menu = true
                menuGroup = "TMPlayer"
                shortcut = true
                perUserInstall = true
                // %LOCALAPPDATA%\TMPlayer App, not %LOCALAPPDATA%\TMPlayer: that one is where the
                // app keeps its sign in, settings and cache, and jpackage's MSI deletes its whole
                // install folder on uninstall, which every upgrade runs first (issue #7). One level:
                // jpackage cannot make a per user MSI into a nested folder such as Programs\TMPlayer.
                installationPath = "TMPlayer App"
                dirChooser = false
                upgradeUuid = "6f1d3c0e-2b8a-4b7e-9d2c-7a1e5f4c3b21"
                // The ProductVersion that orders a test version between the release before it and
                // its own release, so every step (stable to test, test to test, test to stable) is
                // an upgrade. msi-update.ps1 and the CI self-test check for this number.
                msiPackageVersion = installerVersion
                exePackageVersion = installerVersion
            }
        }
    }
}

// Local Compose Desktop run tasks write and reuse tmplayer-appcds.jsa in the user's cache folder.
tasks.withType<JavaExec>()
    .matching { it.name == "run" || it.name == "runRelease" }
    .configureEach {
        jvmArgs(appCdsJvmArgs)
        doFirst { appCdsCacheDir.mkdirs() }
    }

// The JDK's class data sharing archive for the bundled runtime. jlink writes none, and without it
// every start, and every page opened for the first time, reads and verifies its JDK classes from
// scratch (D6: none of about 11,700 classes came from an archive). Compose strips the runtime's
// java command, which --generate-cds-archive and -Xshare:dump need, so the build JDK's own launcher
// is put in for the dump and taken out again. It runs the runtime's libjvm, so the archive matches it.
// About 13 MB unpacked, 3 MB in a package. `TMPlayer --self-test` fails if a package does not use it.
tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractJLinkTask>().configureEach {
    val jdk = javaHome
    val image = destinationDir
    doLast {
        val name = if (org.gradle.internal.os.OperatingSystem.current().isWindows) "java.exe" else "java"
        val runtime = image.get().asFile
        val java = runtime.resolve("bin/$name")
        val added = !java.exists()
        if (added) {
            java.parentFile.mkdirs()
            File(jdk.get(), "bin/$name").copyTo(java)
            java.setExecutable(true)
        }
        try {
            val p = ProcessBuilder(java.absolutePath, "-Xshare:dump").redirectErrorStream(true).start()
            val out = p.inputStream.readBytes().decodeToString()
            check(p.waitFor() == 0) { "java -Xshare:dump failed in $runtime: $out" }
            // Written read-only, which on Windows stands in the way of an update replacing it.
            runtime.walk().filter { it.name == "classes.jsa" }.forEach { it.setWritable(true) }
        } finally {
            if (added) java.delete()
        }
    }
}

// The class archive of the release app image (ClassArchive in the app). The packaged app is run
// once with an empty profile of its own and writes a dynamic archive over the JDK's, so a refused
// one still leaves the JDK's. It halves the time to the window.
//
// The JVM refuses the archive unless every jar is found under the name it was recorded with, so
// that name must hold on the viewer's computer, not only here (JDK 21):
//   Linux: /proc/self/fd/9/<jar>. AppRun and the tarball's bin/tmplayer-start open the app's jar
//          folder as descriptor 9, wherever that folder is. bin/TMPlayer alone starts without it.
//   Windows: app\<jar>, relative to the install folder, where the shortcuts start the app.
//   macOS: recorded from /Applications/TMPlayer.app, where the DMG says to put the app. A copy
//          elsewhere starts without it. The archive is copied back before the bundle is signed.
// The proof is a copy of the image in another place, with the build's own folder gone.
// The run needs a display and must not open a window on a developer's screen, so -PtmCds decides:
//   auto (default): Linux where xvfb-run is installed, Windows and macOS on CI; else skipped.
//   require: CI's, the same but a missing or unused archive fails the build.
//   on: on the display this shell names. off: never.
// Adds about 45 s of build time, 75 MB unpacked and 17 MB to the AppImage (119 to 136 MB).
val classArchiveMode: String = providers.gradleProperty("tmCds").getOrElse("auto")
tasks.matching { it.name == "createReleaseDistributable" }.configureEach {
    val images = (this as org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask).destinationDir
    val work = layout.buildDirectory.dir("class-archive")
    val mode = classArchiveMode
    inputs.property("tmCds", mode)
    doLast {
        if (mode != "off") recordClassArchive(images.get().asFile, work.get().asFile, mode)
        // After the archive's line is in the config, which the copy takes over.
        addProbeLauncher(images.get().asFile)
    }
}

/**
 * `-splash` is read by the launcher before the app runs, so the trailer probe's child process
 * (trailer/CefProbe) would flash the logo. It starts through a copy of the launcher whose config,
 * found by the launcher's own name, has no splash.
 */
fun addProbeLauncher(images: File) {
    val windows = hostOs.contains("win")
    val (binDir, appDir) = when {
        hostMac -> images.resolve("TMPlayer.app").let { it.resolve("Contents/MacOS") to it.resolve("Contents/app") }
        windows -> images.resolve("TMPlayer").let { it to it.resolve("app") }
        else -> images.resolve("TMPlayer").let { it.resolve("bin") to it.resolve("lib/app") }
    }
    val extension = if (windows) ".exe" else ""
    val launcher = binDir.resolve("TMPlayer$extension")
    val probe = binDir.resolve("TMPlayer-probe$extension")
    probe.delete()
    launcher.copyTo(probe)
    probe.setExecutable(true, false)
    val config = appDir.resolve("TMPlayer.cfg").readLines().filterNot { it.startsWith("java-options=-splash:") }
    appDir.resolve("TMPlayer-probe.cfg").writeText(config.joinToString("\n", postfix = "\n"))
}

fun recordClassArchive(images: File, work: File, mode: String) {
    val required = mode == "require"
    val windows = hostOs.contains("win")
    val linux = !windows && !hostMac
    val image = images.resolve(if (hostMac) "TMPlayer.app" else "TMPlayer")
    fun launcherIn(root: File) = root.resolve(if (hostMac) "Contents/MacOS/TMPlayer" else if (windows) "TMPlayer.exe" else "bin/TMPlayer")
    fun appDirIn(root: File) = root.resolve(if (hostMac) "Contents/app" else if (windows) "app" else "lib/app")
    val appDir = appDirIn(image)
    val config = appDir.resolve("TMPlayer.cfg")
    check(launcherIn(image).isFile && config.isFile) { "no app image in $images to record the class archive from" }
    val xvfb = linux && mode != "on" && System.getenv("PATH").orEmpty().split(File.pathSeparator).any { File(it, "xvfb-run").canExecute() }
    val usable = mode == "on" || xvfb || (!linux && (required || System.getenv("CI") != null))
    if (!usable) {
        check(!required) { "no xvfb-run: the class archive cannot be recorded" }
        logger.warn("The app image carries no class archive (no xvfb-run, or not CI; -PtmCds=on records it on this display)")
        return
    }
    // Where a Mac's viewer has the app. Never written over: a developer's own install stays.
    val installed = File("/Applications/TMPlayer.app")
    if (hostMac && installed.exists()) {
        check(!required) { "$installed is in the way: the class archive is recorded from there" }
        logger.warn("The app image carries no class archive ($installed is in the way)")
        return
    }
    work.deleteRecursively()
    work.mkdirs()
    // One time for every jar, even seconds: an installer's two second clock cannot move it, and
    // the app can put it back (ClassArchive.JAR_TIME_MS, the same number).
    appDir.listFiles { f -> f.name.endsWith(".jar") }.orEmpty().forEach { it.setLastModified(1_700_000_000_000L) }
    val archive = appDir.resolve("tmplayer.jsa")
    archive.delete()

    fun run(root: File, options: List<String>, args: List<String>): String {
        // Descriptor 9 as AppRun opens it; harmless where no name goes through it.
        val opened = if (linux) listOf("sh", "-c", "exec 9<\"$1\"; shift; exec \"$@\"", "sh", appDirIn(root).absolutePath) else emptyList()
        val command = (if (xvfb) listOf("xvfb-run", "-a") else emptyList()) + opened + launcherIn(root).absolutePath + args
        val log = work.resolve("run.log")
        val builder = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log)
        // Windows: the names in the archive are relative to the install folder.
        builder.directory(if (windows) root else work)
        val env = builder.environment()
        if (xvfb) listOf("WAYLAND_DISPLAY", "SWAYSOCK", "HYPRLAND_INSTANCE_SIGNATURE").forEach(env::remove)
        env["JAVA_TOOL_OPTIONS"] = options.joinToString(" ") { "\"$it\"" }
        listOf("XDG_DATA_HOME", "XDG_CONFIG_HOME", "XDG_CACHE_HOME").forEach { name ->
            env[name] = work.resolve(name).apply { mkdirs() }.absolutePath
        }
        val process = builder.start()
        if (!process.waitFor(180, TimeUnit.SECONDS)) {
            process.descendants().forEach { it.destroyForcibly() }
            process.destroyForcibly()
        }
        return log.readText()
    }

    val profile = "-Dtmplayer.dataRoot=${work.resolve("profile").absolutePath}"
    val shipped = config.readText()
    val recordIn = if (hostMac) installed else image
    var output = ""
    try {
        if (hostMac) {
            ditto(image, installed)
        } else {
            // The names the archive is to carry, for this one run: the config is put back below.
            val prefix = if (windows) "app\\" else "/proc/self/fd/9/"
            val renamed = shipped.replace("app.classpath=\$APPDIR${File.separator}", "app.classpath=$prefix")
            check(renamed != shipped) { "no \$APPDIR class path in $config to record the class archive with" }
            config.writeText(renamed)
        }
        val recorded = appDirIn(recordIn).resolve("tmplayer.jsa")
        output = run(recordIn, listOf("-XX:ArchiveClassesAtExit=${recorded.absolutePath}", "-Dtmplayer.cdsTraining=10000", profile), emptyList())
        if (hostMac && recorded.isFile) recorded.copyTo(archive)
    } finally {
        config.writeText(shipped)
        if (hostMac) installed.deleteRecursively()
    }
    if (!archive.isFile) {
        check(!required) { "the training run wrote no class archive:\n${output.takeLast(3000)}" }
        logger.warn("The training run wrote no class archive; the app image starts without one")
        return
    }
    archive.setWritable(true)
    config.appendText("java-options=-XX:SharedArchiveFile=\$APPDIR${File.separator}tmplayer.jsa\n")

    // The proof that it holds away from the build: the image moved elsewhere (a Mac's to
    // /Applications), our classes come out of the archive. Moved back whatever happens.
    val moved = if (hostMac) installed else work.resolve("moved/TMPlayer")
    moved.parentFile.mkdirs()
    Files.move(image.toPath(), moved.toPath())
    val shared = try {
        val loads = "classload.log"
        run(moved, listOf("-Xlog:class+load:file=$loads", profile), listOf("--self-test"))
        val written = (if (windows) moved else work).resolve(loads)
        val count = if (written.isFile) written.useLines { lines -> lines.count { " com.tmplayer." in it && "shared objects file" in it } } else 0
        written.delete()
        count
    } finally {
        Files.move(moved.toPath(), image.toPath())
    }
    check(shared > 500) { "the class archive is not used by a moved app: $shared of the app's classes came from it" }
    logger.lifecycle("Class archive: ${archive.length() / (1 shl 20)} MB, $shared of the app's classes load from it")
    work.resolve("profile").deleteRecursively()
}

/** A Mac bundle's copy, with its links, permissions and times as they are. */
fun ditto(from: File, to: File) {
    val p = ProcessBuilder("ditto", from.absolutePath, to.absolutePath).redirectErrorStream(true).start()
    val out = p.inputStream.readBytes().decodeToString()
    check(p.waitFor() == 0) { "ditto to $to failed: $out" }
}

// The Windows installer is made from that app image, so that it carries the archive too; Compose
// would otherwise hand jpackage the bare jars.
if (org.gradle.internal.os.OperatingSystem.current().isWindows) {
    tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask>()
        .matching { it.name == "packageReleaseMsi" }
        .configureEach {
            val images = tasks.named<org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask>("createReleaseDistributable")
            appImage.set(images.flatMap { it.destinationDir.dir("TMPlayer") })
        }
}

// Windows MSI cab compression. The jars inside the app image are stored uncompressed, so the
// cabinet inside the MSI is the only place the bytes get squeezed. jpackage's own main.wxs has no
// CompressionLevel on its Media element, which leaves WiX at the mszip default, and jpackage
// offers no hook to change it. Its --resource-dir does let a main.wxs of our own replace the
// built-in one, and Compose passes extra arguments through freeArgs after its own, so desktop/packaging/windows/main.wxs is the stock file for the JDK we build
// with plus CompressionLevel="high" (LZX). Only the MSI tasks get it, and only on a Windows
// host, because that is the only place the WiX step runs.
if (org.gradle.internal.os.OperatingSystem.current().isWindows) {
    tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask>()
        .matching { it.targetFormat == TargetFormat.Msi }
        .configureEach {
            freeArgs.addAll(
                "--resource-dir",
                layout.projectDirectory.dir("packaging/windows").asFile.absolutePath,
            )
        }
}
