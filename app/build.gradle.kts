import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.sentry.android)
    alias(libs.plugins.test.retry)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// Optional release signing: create keystore.properties (gitignored) to enable
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// The architectures a release build carries, and so both what the universal APK weighs and which
// per-ABI APKs exist beside it. Overridable from the command line for a one-off build for hardware
// this project does not otherwise ship for:
//
//     ./gradlew :app:assembleRelease -PtmAbis=x86_64
//
// It is a property rather than a longer default list on purpose. Adding an architecture here adds
// it to the universal APK as well, and that file is what nearly everyone downloads: x86_64 alone
// put 29 MB onto every transfer for emulators and a handful of Chromebooks, which is what made it
// worth removing in the first place.
val releaseAbis: List<String> = (findProperty("tmAbis") as String?)
    ?.split(",")
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() }
    ?: listOf("armeabi-v7a", "arm64-v8a")

// The build F-Droid makes from source, switched on by its recipe:
//
//     ./gradlew :app:assembleRelease -PtmFdroid=true
//
// F-Droid installs and updates the app itself, so in that build the app never asks GitHub for a
// newer release, draws nothing about one (BuildConfig.UPDATE_CHECK, read into Updates.enabled),
// and leaves REQUEST_INSTALL_PACKAGES out of the release manifest (src/fdroid/AndroidManifest.xml).
// It also has no Cast button: Google's Cast framework is not a dependency there at all, the code
// that speaks to it (src/cast) is swapped for a stand-in that offers nothing (src/nocast), and
// the overlay takes the framework's options provider back out of the manifest.
// Off, which is every other build, nothing changes.
val fdroidBuild: Boolean = (findProperty("tmFdroid") as String?)?.trim()?.toBoolean() ?: false

// The build for Google Play, switched on by its own recipe:
//
//     ./gradlew :app:bundleRelease -PtmPlay=true
//
// Play does not allow donation links or payment prompts that bypass its billing
// (docs/distribution/play.md), so that build has no support surface at all (-PtmSupport, below) and
// no build sells anything: no Play Billing library, no BILLING permission.
//
// Play also bans an app updating itself any other way than through Play, and
// REQUEST_INSTALL_PACKAGES without a declared core use. So in this build UPDATE_CHECK is false (no
// release feed check, no APK download, no installer session), the release manifest drops the
// permission (src/play/AndroidManifest.xml), and the update dot, pill and dialog are driven by
// the Play Store's own updates (no in-app update prompt, no Play update library). Off, which is
// every other build, nothing changes.
val playBuild: Boolean = (findProperty("tmPlay") as String?)?.trim()?.toBoolean() ?: false

// The support surfaces (the first-run card, the Settings and About rows, the sponsor sheet and cards,
// the player end card and the reminder notification), one switch for every build:
//
//     ./gradlew :app:assembleRelease -PtmSupport=off
//
// Default: off in the Play build, on in every other. `-PtmPlay=true -PtmSupport=on` fails the build,
// because Play rejects external donation links. It is read into BuildConfig.SUPPORT_ENABLED.
val supportEnabled: Boolean = when (val flag = (findProperty("tmSupport") as String?)?.trim()?.lowercase()) {
    null, "" -> !playBuild
    "on" -> true
    "off" -> false
    else -> throw GradleException("-PtmSupport must be on or off, not '$flag'")
}

// libVLC as a second engine (PR2), with the system player and mpv beside it: off in every build
// since 2026-12-12 (user: "remove vlc from next releases"), so the player offers only Auto, HW and
// SW and no build carries libVLC's 20 to 24 MB per architecture. The code stays and still compiles
// both ways; a build with the other engines is asked for:
//
//     ./gradlew :app:assembleDebug -PtmVlc=true
//
// It is a prebuilt native binary, which F-Droid does not take, so the F-Droid build never has it
// whatever is passed. Off, the VLC code is a stand-in that offers nothing (src/novlc), Settings
// shows no VLC and the player no other engine. See docs/distribution/libvlc-spike.md.
val vlcBuild: Boolean = !fdroidBuild && ((findProperty("tmVlc") as String?)?.trim()?.toBoolean() ?: false)

if (playBuild && supportEnabled) throw GradleException(
    "-PtmPlay=true with -PtmSupport=on is not allowed: Google Play rejects donation links and payment " +
        "prompts outside its billing (docs/distribution/play.md). Drop -PtmSupport=on, or build another store's file.",
)
if (playBuild && fdroidBuild) throw GradleException("-PtmPlay and -PtmFdroid are different stores: pass one")

// versionCode from the version name, under the release numbering (docs/RELEASING.md, and
// ReleaseVersion.androidCode in :core, which an app test holds this to): major*1000000 +
// minor*10000 + patch*100 + stage, where a test version x.y.z-beta.N is stage N, the release 99
// and any other suffix (-dev, -hx2) 0. 1.28.2-beta.1 is 1280201 and 1.28.2 is 1280299, above
// every code of the old scheme (12801 for 1.28.1). The release workflow passes the same number
// from scripts/release-version.py.
fun releaseVersionCode(name: String): Int {
    val clean = name.trim().removePrefix("v").substringBefore('+')
    val fields = clean.substringBefore('-').split('.').map { it.toIntOrNull() }
    if (fields.size != 3 || fields.any { it == null }) throw GradleException("tmVersionName $name is not x.y.z or x.y.z-suffix")
    val (major, minor, patch) = fields.map { it!! }
    val suffix = clean.substringAfter('-', "")
    val stage = when {
        suffix.isEmpty() -> 99
        else -> Regex("""beta\.(\d+)""").matchEntire(suffix)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..98 } ?: 0
    }
    if (major < 1 || minor > 99 || patch > 99) throw GradleException("tmVersionName $name does not fit the versionCode scheme")
    val code = major.toLong() * 1_000_000 + minor * 10_000L + patch * 100L + stage
    if (code > 2_100_000_000L) throw GradleException("tmVersionName $name passes Google Play's versionCode ceiling")
    return code.toInt()
}

// The version name and code of a build without -PtmVersionName: a development build of what
// comes after the newest release or test version tag in HEAD's history, one code above it so it
// installs over either. v1.29.2 gives 1.29.3-dev (1290300, the release being 1290299); a newer
// v1.29.3-beta.1 (1290301) gives 1.29.3-dev at 1290302. A name written here by hand fell behind
// the tags: main said 1.28.1 after 1.29.2 was out, so its update window offered 1.29.2 to newer
// code and said "You have 1.28.1". With no tags to read (a shallow CI checkout, a source archive,
// no git) it is 1.0.0-dev, like the desktop's: below every release, so nothing takes it for one.
fun devVersion(): Pair<String, Int> {
    val tags = runCatching {
        providers.exec {
            commandLine("git", "tag", "--list", "v*", "--merged", "HEAD")
            isIgnoreExitValue = true
        }.standardOutput.asText.get()
    }.getOrDefault("")
    // Tags from before the scheme (v0.x) do not fit it and are passed over.
    val newest = tags.lines().map(String::trim)
        .filter { Regex("""v\d+\.\d+\.\d+(-beta\.\d+)?""").matches(it) }
        .mapNotNull { runCatching { releaseVersionCode(it) }.getOrNull() }
        .maxOrNull()
        ?: return "1.0.0-dev" to releaseVersionCode("1.0.0-dev")
    val code = newest + 1
    // A release's code + 1 is the next x.y.z's stage 0; a test version's stays in its own x.y.z.
    val major = code / 1_000_000
    val minor = code / 10_000 % 100
    val patch = code / 100 % 100
    return "$major.$minor.$patch-dev" to code
}

// The FFmpeg extension. scripts/build-media3ext.sh builds nextlib-media3ext from its pinned
// source with TMPlayer's extra decoders (MPEG-4 Part 2, DivX 3, VC-1, Motion JPEG, and in tm3 the old
// and exotic video, extra audio, PCM and ADPCM ones listed in docs/BUILDING.md), the light video
// mode for weak devices (HX2c) and, in tm4, the container reader of FfmpegExtractor into this
// AAR; without it the build takes the same nextlib from Maven Central, which lacks all of them
// and says so. A release (and F-Droid's recipe)
// passes -PtmRequireMedia3ext=true, which fails the build instead of shipping without them.
val media3extAar = rootProject.file("build/media3ext/nextlib-media3ext-${libs.versions.nextlib.get()}-tm4.aar")
val requireMedia3ext: Boolean = (findProperty("tmRequireMedia3ext") as String?)?.trim()?.toBoolean() ?: false
if (!media3extAar.isFile) {
    if (requireMedia3ext) {
        throw GradleException("${media3extAar.name} is missing: run scripts/build-media3ext.sh first")
    }
    logger.lifecycle("FFmpeg extension: nextlib from Maven Central, without the extra video decoders (scripts/build-media3ext.sh builds them)")
}

android {
    namespace = "com.tmplayer"
    // 37 because tdl-coroutines 14+ refuses to be compiled against anything older. targetSdk is
    // separate: 36, which Google Play has required for new apps and updates since 2026-08-31.
    compileSdk = 37

    // Pack cold-start classes from src/main/baselineProfiles/startup-prof.txt into primary classes.dex.
    experimentalProperties["android.experimental.r8.dex-startup-optimization"] = true

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    defaultConfig {
        // com.tmplayer is the id of every GitHub, Obtainium, F-Droid and sideloaded install, and an
        // update must keep it (the in-app updater and Android both refuse another id). It is taken on
        // Google Play, so the Play build (-PtmPlay=true) is org.tmplayer. -PtmApplicationId=<id>
        // overrides both.
        applicationId = (findProperty("tmApplicationId") as String?)?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (playBuild) "org.tmplayer" else "com.tmplayer"
        // Android 6. The floor is the highest minSdk among the libraries (TDLib's tdl-coroutines,
        // Media3, nextlib, Compose, AndroidX and the Cast framework all declare 23), so older TVs
        // such as the Fire TV Stick 4K on Fire OS 6 (Android 7.1) and the Android 6 and 7 boxes
        // install it. What only Android 8 and later have is guarded where it is called
        // (LegacyApiCompat.kt); `:app:lintRelease` reports a new one in :app as NewApi.
        minSdk = 23
        targetSdk = 36
        // A release is cut by pushing a git tag, and the workflow passes the version through as
        // Gradle properties. Any other build is a development one named after the newest tag
        // (devVersion above), so it installs over the release it is meant to be debugging
        // and its updater never offers that release, or an older one, as news.
        // Every APK in a release carries this same code, the universal one and the per-ABI ones
        // alike. A store would want them to differ, so that it can offer the right file as an
        // upgrade of the wrong one; nothing here goes to a store. For sideloading, equal codes are
        // what lets somebody who took the universal file swap to the arm64 one without Android
        // refusing it as a downgrade, which an offset scheme would cause in one direction.
        val (tmVersionName, defaultCode) = (findProperty("tmVersionName") as String?)
            ?.let { it to releaseVersionCode(it) } ?: devVersion()
        versionCode = (findProperty("tmVersionCode") as String?)?.toInt() ?: defaultCode
        versionName = tmVersionName

        // Telegram API credentials. Bring your own via local.properties (see README)
        buildConfigField("int", "TG_API_ID", localProps.getProperty("TG_API_ID") ?: "0")
        buildConfigField("String", "TG_API_HASH", "\"${localProps.getProperty("TG_API_HASH") ?: ""}\"")

        // Where an opted-in crash report goes. Empty is the normal case and the honest default:
        // with no DSN the reporting code never initialises, the Settings switch is not offered,
        // and a fork or a CI build carries no endpoint of mine. Set SENTRY_DSN in local.properties
        // or in the environment. It is not a secret in the usual sense, since a DSN that ships in
        // an APK can be read out of it, but it is still nobody's business but the project's.
        val sentryDsn = localProps.getProperty("SENTRY_DSN")
            ?: System.getenv("SENTRY_DSN")
            ?: ""
        buildConfigField("String", "SENTRY_DSN", "\"$sentryDsn\"")

        // Where "Send to developer" posts a report (workers/log-inbox, deployed by the maintainer).
        // Empty is the normal case: the button is not drawn, and a fork or a CI build carries no
        // address of mine. Set LOG_UPLOAD_URL in local.properties or in the environment.
        val logUploadUrl = localProps.getProperty("LOG_UPLOAD_URL")
            ?: System.getenv("LOG_UPLOAD_URL")
            ?: ""
        buildConfigField("String", "LOG_UPLOAD_URL", "\"$logUploadUrl\"")

        // The OpenSubtitles app key for online subtitles. Like the DSN, optional: a build without
        // it hides the feature (OnlineSubtitles.inBuild). Set OPENSUBTITLES_API_KEY in
        // local.properties or the environment; CI takes it from the repository secret.
        val openSubtitlesKey = localProps.getProperty("OPENSUBTITLES_API_KEY")
            ?: System.getenv("OPENSUBTITLES_API_KEY")
            ?: ""
        buildConfigField("String", "OPENSUBTITLES_API_KEY", "\"$openSubtitlesKey\"")
        // The key for TMPlayer's subtitle gateway (subs.tmplayer.org), which finds MSone's Malayalam
        // subtitles. Optional: a build without it does not offer MSone. Set MSONE_GATEWAY_KEY in
        // local.properties or the environment; CI takes it from the repository secret.
        val msoneKey = localProps.getProperty("MSONE_GATEWAY_KEY")
            ?: System.getenv("MSONE_GATEWAY_KEY")
            ?: ""
        buildConfigField("String", "MSONE_GATEWAY_KEY", "\"$msoneKey\"")
        // The TMDB key for posters and overviews. Optional: a build without it still finds shows on
        // TVmaze and anime on AniList, and Settings asks for a key of the viewer's own for films.
        // Set TMDB_API_KEY in local.properties or the environment; CI takes it from the secret.
        val tmdbKey = localProps.getProperty("TMDB_API_KEY")
            ?: System.getenv("TMDB_API_KEY")
            ?: ""
        buildConfigField("String", "TMDB_API_KEY", "\"$tmdbKey\"")
        // The web proxy that asks OMDb for IMDb's, Rotten Tomatoes' and Metacritic's scores on a
        // detail page; the OMDb key lives on the server, never in the app. Set OMDB_PROXY_URL in
        // local.properties or the environment to point at another one; a blank value turns the
        // scores off (the page shows the provider's own score alone, or the viewer's own key's).
        val omdbProxyUrl = localProps.getProperty("OMDB_PROXY_URL")
            ?: System.getenv("OMDB_PROXY_URL")
            ?: "https://web.tmplayer.org/tmdb/omdb"
        buildConfigField("String", "OMDB_PROXY_URL", "\"${omdbProxyUrl.trim()}\"")

        // The update check and the APK install that follows it, off in the F-Droid build (see
        // fdroidBuild above): F-Droid is what updates that build. Off in the Play build too (see
        // playBuild above): Play updates that one on its own.
        buildConfigField("boolean", "UPDATE_CHECK", "${!fdroidBuild && !playBuild}")
        // True in the Play build only (it carries the reviewer demo); no in-app update library.
        buildConfigField("boolean", "STORE_UPDATES", "$playBuild")

        // The support surfaces and the reminder notification (SupportReminder.asking, .links, .notify):
        // -PtmSupport, off by default in the Play build (see supportEnabled above).
        buildConfigField("boolean", "SUPPORT_ENABLED", "$supportEnabled")

        // libVLC is in this build (see vlcBuild above); whether it loads on the device is
        // EngineAvailability's question.
        buildConfigField("boolean", "VLC_ENGINE", "$vlcBuild")

        // The languages of res/xml/locales_config.xml, so the Material, Media3, AppCompat and Cast
        // words (the device chooser, TalkBack's names) are in the app's language too; the ~60 others
        // the libraries ship stay out. es and es-rUS are how AndroidX names Spanish, pt is Portuguese
        // outside Brazil. LocalesConfigTest holds this list to the languages the app has.
        androidResources.localeFilters += listOf(
            "en", "es", "es-rUS", "b+es+419", "pt", "pt-rBR", "fr", "de", "it", "pl", "cs", "ru", "uk", "tr",
            "in", "vi", "ar", "fa", "zh-rCN", "zh-rTW", "ja", "ko", "hi", "bn", "ml",
        )

    }

    // Per-ABI APKs beside the universal one. This was tried and dropped once, on the grounds that
    // a viewer who takes the wrong file gets an install that fails at the first video rather than
    // at install time. That is not what happens: an APK whose native libraries match no ABI on the
    // device is refused by the package installer itself, with INSTALL_FAILED_NO_MATCHING_ABIS,
    // before anything is unpacked. The wrong choice costs a download and a clear error, not a
    // broken app, so the megabytes are worth having after all.
    //
    // Measured on 1.11.1, where 92 per cent of the download is native code:
    //
    //     universal     47.8 MB   both architectures, still the default download
    //     arm64-v8a     29.2 MB   nearly every television, stick and phone made since 2017
    //     armeabi-v7a   22.8 MB   the older 32-bit sticks
    //
    // The universal APK is unchanged and stays the file the site links to, because "works
    // everywhere" is the right default for something people sideload onto a television with a
    // remote control. The release publishes the splits beside it (release.yml) for the in-app
    // updater, which knows what its device is (UpdateFeed.androidAsset).
    splits {
        abi {
            // Release only. Enabled unconditionally this would package five APKs on every debug
            // build too, which for a 48 MB app is a slow way to change one line of Kotlin.
            // Reading the task names at configuration time is what makes that possible; it is
            // also the one thing here that would need rethinking if the configuration cache is
            // ever switched on in gradle.properties.
            // Not for a bundle (the Google Play build): AGP refuses an app bundle with per-ABI APKs
            // switched on, and Play cuts each device its own ABI from the bundle anyway.
            isEnable = gradle.startParameter.taskNames.any { it.contains("Release") && !it.contains("bundle", ignoreCase = true) }
            reset()
            include(*releaseAbis.toTypedArray())
            isUniversalApk = true
        }
    }

    packaging {
        jniLibs {
            // Compressed in the APK and extracted at install. TDLib and FFmpeg for two ABIs are
            // almost all of the universal APK, and stored uncompressed they made it a 52 MB
            // download; deflated it is about half that. The cost is a second, extracted copy on
            // the device, which every phone and TV we target can afford more easily than a
            // download twice the size.
            useLegacyPackaging = true
        }
        resources.excludes += setOf("META-INF/*.version", "kotlin/**", "DebugProbesKt.bin")
        // Each language is read from its flat file (:core generates them), so Android does not carry
        // the JSON too: that was 2.3 MB of the APK. en.json stays, as the one fallback.
        resources.excludes += rootProject.file("core/src/commonMain/resources/i18n").list().orEmpty()
            .filter { it.endsWith(".json") && it != "en.json" }
            .map { "i18n/$it" }
    }

    signingConfigs {
        if (!keystoreProps.isEmpty) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // The architectures the published APK carries, and the whole of why it is the size
            // it is: TDLib alone is 20 MB per architecture, FFmpeg another 4.
            //
            // Until now no such list was applied at all. `splits.abi.include` decides which
            // per-ABI APKs are produced and has no say over what goes into the universal one,
            // which takes every architecture the dependencies happen to carry. TDLib ships four,
            // so every download held a 24 MB x86 copy of it, plus x86 builds of FFmpeg and the
            // Media3 extension, for a platform the project never offered a build for.
            //
            // x86_64 goes with it, being emulators and a handful of Chromebooks rather than any
            // television or phone, and 29 MB of every viewer's download. Both stay available to
            // developers, because this filter is on the release build alone: a debug build still
            // carries every architecture, and the x86_64 emulator that BUILDING.md names as the
            // reference environment still runs one. Only the file the public downloads is cut.
            //
            // See releaseAbis above for the list itself and how to override it for a one-off.
            ndk.abiFilters += releaseAbis

            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        // A preview build for testers in the community group: the release build (minified,
        // signed, the same speed) under its own package, so it installs beside the real app and
        // leaves it, its sign in and its downloads alone. No updater, since the only thing it could
        // offer is the release it is ahead of, and no crash reports, since its traces would land
        // among the release's with no mapping uploaded for them.
        // `./gradlew :app:assemblePreview -PtmRequireMedia3ext=true -PtmVersionName=<next release>`
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            buildConfigField("boolean", "UPDATE_CHECK", "false")
            buildConfigField("String", "SENTRY_DSN", "\"\"")
            matchingFallbacks += listOf("release")
        }
        create("promo") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".promo"
            // `-PpromoShots` drops the suffix, so the site's screenshots show the version people
            // download rather than "1.24.0-promo" in the rail and on the About line.
            versionNameSuffix = if (project.hasProperty("promoShots")) null else "-promo"
            matchingFallbacks += listOf("debug")
        }
    }

    // The F-Droid build's manifest overlay, which removes the install permission. On the release
    // source set because a release is all F-Droid builds; debug and promo keep main's manifest.
    // The promo fixture's demo library, plain Kotlin that the desktop's promo render test compiles
    // too, so every platform's screenshots show the same chats and titles. The Play build already
    // has it in main (the reviewer demo below), and one class twice in a variant does not compile.
    // The demo's shared screens (CP35) are lifted out of the promo shell, which draws them too.
    if (!playBuild) sourceSets.getByName("promo").kotlin.directories += listOf("src/promo/shared", "src/demo/java/com/tmplayer/demo/shell")
    // The reviewer demo (CP35): Google Play only. The Play build compiles the library, the demo's
    // activities and service and their pictures into main; its manifest is merged into every Play
    // variant (androidComponents below). Every other build ships none of it: its debug build has
    // the pictures, so a test can name them, and its unit tests compile the demo's code, the
    // playlib pattern, so the default test run covers it. ManifestCrashGuardsTest holds both sides.
    if (playBuild) {
        sourceSets.getByName("main").kotlin.directories += listOf("src/promo/shared", "src/demo/java")
        sourceSets.getByName("main").res.directories += listOf("src/promo/res", "src/demo/res")
    } else {
        sourceSets.getByName("debug").res.directories += listOf("src/promo/res", "src/demo/res")
        sourceSets.getByName("test").kotlin.directories += listOf("src/promo/shared", "src/demo/java")
    }
    // The fake TDLib client, shared with core and desktop tests.
    sourceSets.getByName("test").kotlin.directories += "../core/src/testShared/kotlin"
    // The large-account model the UI's scale tests use, for the debug-only fake chat source on the
    // picker (`--ez fakechats true`). Debug alone: a release carries none of it.
    sourceSets.getByName("debug").kotlin.directories += "../ui/src/synthetic/kotlin"
    // The names dump (`com.tmplayer.DUMP_NAMES`, docs/BUILDING.md): debug and preview only, each
    // declaring its receiver in its own manifest, so a release compiles none of it.
    sourceSets.getByName("debug").kotlin.directories += "src/dev/java"
    sourceSets.getByName("preview").kotlin.directories += "src/dev/java"
    // The debug "No poster only" switch's words: plain Kotlin over :core and :ui, hard-coded English,
    // compiled by the debug and preview builds alone (a release has neither the switch nor the words).
    sourceSets.getByName("debug").kotlin.directories += "src/dev/shared"
    sourceSets.getByName("preview").kotlin.directories += "src/dev/shared"
    // The promo build's own name, so it is told apart from the real one on a launcher; with
    // `-PpromoShots` the real name, since the home screen channel shots carry it over the row.
    // The preview build's name and marked TV banner, so it is told apart from the real one.
    sourceSets.getByName("preview").res.directories += "src/preview/label"
    sourceSets.getByName("promo").res.directories += if (project.hasProperty("promoShots")) "src/promo/shots-label" else "src/promo/label"

    if (fdroidBuild) {
        sourceSets.getByName("release").manifest.srcFile("src/fdroid/AndroidManifest.xml")
    }
    // The Google Play build's overlay: no REQUEST_INSTALL_PACKAGES (Play bans the self updater).
    if (playBuild) {
        sourceSets.getByName("release").manifest.srcFile("src/play/AndroidManifest.xml")
    }
    // Casting (CP73): Google's Cast framework behind CastBuild in the regular build, a stand-in
    // with no Google code in the F-Droid one. Every build type of one build gets the same side.
    sourceSets.getByName("main").kotlin.directories += if (fdroidBuild) "src/nocast/java" else "src/cast/java"
    // The Play build's own classes (reviewer demo entry, SelfInstaller stand-in); the other builds get src/noplay.
    sourceSets.getByName("main").kotlin.directories += if (playBuild) "src/play/java" else "src/noplay/java"
    // The VLC engine (PR2): libVLC behind VlcRuntime in a build with it, a stand-in without.
    sourceSets.getByName("main").kotlin.directories += if (vlcBuild) "src/vlc/java" else "src/novlc/java"

    // Google Play would otherwise send each device its own languages only, and the in-app language
    // choice can be any of them.
    bundle { language { enableSplit = false } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // The shared core uses java.time and java.nio.file (File.toPath(), Files.move,
        // FileChannel.open), which Android only has from 8.0. Desugaring rewrites those calls at
        // build time to a bundled copy, so nothing is looked up or loaded at start-up: the classes
        // load lazily on first use, the same as the platform's would.
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
        viewBinding = false
    }


    testOptions {
        unitTests {
            // Without this, every android.jar method is a stub that throws, so a single
            // Log.w in otherwise pure code fails the test that covers it, which pushes
            // logging out of exactly the error paths that most need it.
            isReturnDefaultValues = true
            // Robolectric reads the real resources, so a vectorResource in a smoke test resolves.
            isIncludeAndroidResources = true
            all {
                // The render tests draw whole screens in Robolectric (the TV's top bar, Settings and
                // its pages, the player), more than the test worker's default heap holds: CI ran
                // out of memory part way once they grew (2026-10-19).
                it.maxHeapSize = "3g"
                // A fresh process for each test class. After many render tests in one process,
                // Compose's frame clock under Robolectric stopped delivering frames, so effects
                // inside a screen never started: the fast scroller's handle never came out and a
                // changed setting never reached the screen (CP101), and whole runs sat for close to
                // an hour on CI. Each class starting clean costs a few seconds and removes all of it.
                it.forkEvery = 1
                // On CI only, a test that failed is run again (twice at most) before the run is
                // red: a Robolectric frame that came late is not a bug. More than 25 failures
                // means a real break, so those are not retried. Local runs never retry.
                if (System.getenv("CI") != null) {
                    it.extensions.configure<org.gradle.testretry.TestRetryTaskExtension>("retry") {
                        maxRetries.set(2)
                        maxFailures.set(25)
                        failOnPassedAfterRetry.set(false)
                    }
                }
                // CI splits the suite over several machines: -PtestShard=2/5 runs the second of five
                // parts. A class's part follows from its name, so every class is in exactly one.
                providers.gradleProperty("testShard").orNull?.let { shard ->
                    val (part, parts) = shard.split("/").map(String::toInt)
                    require(part in 1..parts) { "testShard is part/parts, for example 2/5, not $shard" }
                    it.exclude { file ->
                        !file.isDirectory &&
                            file.path.removeSuffix(".class").substringBefore('$').hashCode().mod(parts) != part - 1
                    }
                }
                // The tv-ux-review checklist as a machine suite (WP-16) walks every TV screen and
                // takes minutes, so it runs only with -Ptvux=true: once in every batch gate, never in
                // the pre-push hook. Only its TvUx classes: the rest of com.tmplayer.tvux runs as usual.
                if (providers.gradleProperty("tvux").orNull != "true") it.exclude("com/tmplayer/tvux/TvUx*")
                // Picture generators (review, site and store pictures; they write files and assert at
                // most that a file exists) run only with -Pshots=true: the nightly and the batch gate
                // before a release, never the pre-push hook or a pull request. Test prune, 2026-12-07.
                if (providers.gradleProperty("shots").orNull != "true") {
                    listOf(
                        "com/tmplayer/ui/audit/PhoneAudit*",
                        "com/tmplayer/player/PlayerControlsShotsRenderTest*",
                        "com/tmplayer/demo/DemoShell*Shots*",
                        "com/tmplayer/ui/browse/SearchReview*Shots*",
                        "com/tmplayer/ui/browse/PlayListed*Shots*",
                        "com/tmplayer/ui/onboarding/Onboarding*Shots*",
                        "com/tmplayer/ui/auth/QrPaneShots*",
                        "com/tmplayer/ui/settings/SupportCardsRenderTest*",
                        "com/tmplayer/ui/settings/SettingsSectionShots*",
                        "com/tmplayer/ui/settings/SettingsPagesShots*",
                        "com/tmplayer/ui/settings/PhoneSettingsShots*",
                        "com/tmplayer/ui/settings/AppearanceRenderTest*",
                        "com/tmplayer/ui/settings/SettingsRootRenderTest*",
                        "com/tmplayer/ui/settings/ProfileHeaderRenderTest*",
                        "com/tmplayer/ui/browse/TileGridRenderTest*",
                        "com/tmplayer/ui/browse/TvHeroShots*",
                        "com/tmplayer/ui/browse/HeroPillsShots*",
                        "com/tmplayer/ui/browse/SelectManyShots*",
                        "com/tmplayer/ui/browse/FastModeShots*",
                        "com/tmplayer/ui/browse/SeeAll*Shots*",
                        "com/tmplayer/ui/browse/TvDetailRowShots*",
                        "com/tmplayer/ui/downloads/StorageChartRenderTest*",
                        "com/tmplayer/ui/settings/CoffeeDialogRenderTest*",
                        "com/tmplayer/ui/browse/TvFocusPicturesTest*",
                        "com/tmplayer/ui/connect/ConnectHelpRenderTest*",
                        "com/tmplayer/ui/settings/SyncChannelRenderTest*",
                        "com/tmplayer/ui/settings/DownloadLocationRenderTest*",
                        "com/tmplayer/ui/settings/DevicesRenderTest*",
                        "com/tmplayer/ui/browse/MoreVideosRenderTest*",
                        "com/tmplayer/ui/browse/SearchUx*Shots*",
                        "com/tmplayer/ui/components/FastScrollerRenderDarkTest*",
                        "com/tmplayer/ui/components/FastScrollerRenderLightTest*",
                        "com/tmplayer/player/PlayerMoreRenderTest*",
                        "com/tmplayer/player/SubtitleRtlRenderTest*",
                        "com/tmplayer/ui/components/BrandLoaderRenderTest*",
                        "com/tmplayer/ui/components/EmptyAndFillRenderTest*",
                        "com/tmplayer/ui/auth/IntroScreenShots*",
                    ).forEach { pattern -> it.exclude(pattern) }
                }
                // Exit value 134 (SIGABRT) from a test JVM is not a shutdown fault: it is the native
                // graphics library aborting when several threads decode their first picture at once
                // (core dump in `coredumpctl`, no hs_err file). NativeJniWarmUp (src/test) prevents it;
                // if it comes back, read the core's stack before tolerating the exit value.
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    // TDLib, the repositories, settings, the download queue and the streaming window: everything
    // that is not Android's, shared with the desktop app. It brings tdl-coroutines, coroutines and
    // DataStore's preferences core with it.
    implementation(project(":core"))
    // The Compose pieces shared with the desktop: palette and Material 3 theme, icons, skeletons,
    // thumbnails, the QR code, back handling and the device form. Built against the same BOM.
    implementation(project(":ui"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)

    // Telegram: prebuilt TDLib 1.8.61 with a typed coroutine API and native libs for every ABI
    implementation(libs.tdl.coroutines)
    implementation(libs.zxing.core)

    // Playback: Media3 core and NextLib's FFmpeg audio renderers for DTS / TrueHD / E-AC3
    // tracks the stick can't decode natively. The transport UI and the track picker are the app's
    // own; leanback stays only for the TV player's theme (values-television/themes.xml).
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    // Only for 3D video: the anaglyph shader ([Stereo3dEffect]). Nothing goes through it otherwise.
    implementation(libs.androidx.media3.effect)
    // The transport controls the system draws for us: notification, lock screen, headset
    // buttons and the Assistant, none of which the app has to lay out itself.
    implementation(libs.androidx.media3.session)
    // Casting a video the TV cannot play: the device's decoders, GL and hardware H.264 and AAC
    // encoders into a live fragmented MP4 (cast/TransformerEngine.kt). Apache 2.0, like the rest of Media3.
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.leanback)
    implementation(libs.androidx.fragment.ktx)
    // The fingerprint or face on the app lock's pad only (WP-41); the prompt lives in ui/lock/BiometricPrompter.kt.
    implementation(libs.androidx.biometric)
    if (media3extAar.isFile) {
        // The AAR's own dependencies, which a file dependency does not bring: the ones the Maven
        // Central POM lists, Media3 itself being above.
        implementation(files(media3extAar))
        implementation(libs.androidx.annotation)
        implementation(libs.errorprone.annotations)
    } else {
        implementation(libs.nextlib.media3ext)
    }

    // Casting to a Chromecast or Google TV (CP73), in every build but F-Droid's: see fdroidBuild.
    // Looked up by name rather than through the typed accessor, so a recipe that deletes the
    // library's line from the catalog (F-Droid's scanner reads it) still has a script that compiles.
    if (!fdroidBuild) {
        val catalog = project.extensions.getByType<VersionCatalogsExtension>().named("libs")
        implementation(catalog.findLibrary("play-services-cast-framework").get())
        implementation(libs.androidx.mediarouter)
    }

    // libVLC (PR2), only with -PtmVlc=true: see vlcBuild. Looked up by name, as the Cast library
    // is, so a recipe that deletes its catalog line still has a script that compiles.
    if (vlcBuild) {
        val catalog = project.extensions.getByType<VersionCatalogsExtension>().named("libs")
        implementation(catalog.findLibrary("libvlc-all").get())
    }

    // Crash reporting, off unless the viewer turns it on in Settings. Nothing here runs at
    // startup: auto-init is switched off in the manifest and CrashReports does the rest.
    implementation(libs.sentry.android.core)

    testImplementation(libs.asm)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    // Focus and D-pad tests of the app's own screens, run under Robolectric (HX57).
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // Declares the empty ComponentActivity the compose rule starts; debug only, so no release APK has it.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    // The unit tests run against android.jar stubs, whose org.json returns nothing, and the UI
    // text catalog is parsed with org.json. The real library goes first on the test classpath.
    testImplementation(libs.json)
}

/**
 * The baseline profile as dex metadata for Android 9 and later (`assets/updates/base.dm` for
 * API 31+, `assets/updates/base-28.dm` for API 28 to 30, and per-level files when AGP emits a
 * distinct one), which the in-app updater writes beside the APK into its install session so
 * Android compiles the app as it installs it (HX73). Taken from what AGP's
 * compile<Variant>ArtProfile already makes for `adb install` (one `.dm` per profile format,
 * mapped by API level), so it is the profile of this very APK's dex. A sideloaded install is
 * otherwise compiled only by the idle job, which a TV that is never idle seldom runs, and an
 * uncompiled Home cost three times the CPU on the Mi TV.
 */
abstract class UpdateDexMetadata : DefaultTask() {
    @get:InputFiles
    abstract val profiles: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun pack() {
        val out = output.get().asFile
        out.deleteRecursively()
        val map = profiles.asFileTree.matching { include("**/dex-metadata-map.properties") }.files.firstOrNull() ?: return
        val levels = Properties().apply { map.inputStream().use { load(it) } }
        // The format Android 12 (API 31) reads; its entry also covers every later level.
        levels.getProperty("31")
            ?.let { File(map.parentFile, it) }
            ?.takeIf { it.isFile }
            ?.copyTo(File(out, "updates/base.dm"), overwrite = true)
        // Android 9 to 11 (API 28 to 30): pack API 28 once and only write 29 or 30 separately
        // when AGP maps that level to a different .dm file.
        val entry28 = levels.getProperty("28")
        entry28
            ?.let { File(map.parentFile, it) }
            ?.takeIf { it.isFile }
            ?.copyTo(File(out, "updates/base-28.dm"), overwrite = true)
        for (api in listOf(29, 30)) {
            val entry = levels.getProperty(api.toString()) ?: continue
            if (entry == entry28) continue
            File(map.parentFile, entry)
                .takeIf { it.isFile }
                ?.copyTo(File(out, "updates/base-$api.dm"), overwrite = true)
        }
    }
}

androidComponents {
    // The reviewer demo's activities and service (CP35), declared in the Play build alone.
    if (playBuild) {
        onVariants { variant -> variant.sources.manifests.addStaticManifestFile("src/demo/AndroidManifest.xml") }
    } else {
        onVariants { variant -> variant.sources.manifests.addStaticManifestFile("src/noplay/AndroidManifest.xml") }
    }
    onVariants { variant ->
        // Only the builds that have a baseline profile compiled and an updater to install with.
        if (variant.buildType != "release" && variant.buildType != "preview") return@onVariants
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val pack = tasks.register<UpdateDexMetadata>("pack${name}UpdateDexMetadata") {
            profiles.from(tasks.matching { it.name == "compile${name}ArtProfile" })
        }
        variant.sources.assets?.addGeneratedSourceDirectory(pack, UpdateDexMetadata::output)
    }
}

// No method of ours too large to be compiled, or past the registers that once made R8 write code
// Android refused to load at start, and a baseline profile that still covers what a start runs:
// read off R8's output, so a preview build or install, or a Play bundle, fails by itself and no
// device is needed.
// Not for release: F-Droid's own assembleRelease must not need python (release.yml runs the same
// scripts).
fun perfCheck(task: String, script: String, outputs: String, extension: String, mappingFile: String, vararg more: String) =
    tasks.register<Exec>(task) {
        val built = fileTree(layout.buildDirectory.dir(outputs)) { include("*.$extension") }
        val mapping = layout.buildDirectory.file(mappingFile).get().asFile
        val rest = more.map { rootProject.file(it).absolutePath }
        commandLine("python3", "-I", rootProject.file("scripts/perf/$script").absolutePath)
        argumentProviders.add(
            CommandLineArgumentProvider {
                listOf(built.files.minByOrNull { it.name }?.absolutePath ?: "no $extension in $outputs", mapping.absolutePath) + rest
            },
        )
    }
val previewChecks = listOf(
    perfCheck("checkPreviewMethodSize", "check-method-size.py", "outputs/apk/preview", "apk", "outputs/mapping/preview/mapping.txt"),
    perfCheck("checkPreviewProfile", "check-profile.py", "outputs/apk/preview", "apk", "outputs/mapping/preview/mapping.txt", "app/src/main/baseline-prof.txt"),
)
// installPreview does not run assemblePreview, so it asks for them itself.
tasks.matching { it.name == "assemblePreview" || it.name == "installPreview" }.configureEach { finalizedBy(previewChecks) }
if (playBuild) {
    val bundleChecks = listOf(
        perfCheck("checkBundleMethodSize", "check-method-size.py", "outputs/bundle/release", "aab", "outputs/mapping/release/mapping.txt"),
        perfCheck("checkBundleProfile", "check-profile.py", "outputs/bundle/release", "aab", "outputs/mapping/release/mapping.txt", "app/src/main/baseline-prof.txt"),
    )
    tasks.matching { it.name == "bundleRelease" }.configureEach { finalizedBy(bundleChecks) }
}

// The :core models that are immutable in fact though the compiler cannot see it; the file says which.
composeCompiler {
    stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("compose-stability.conf"))
}

// The R8 mapping for crash reports, and nothing else of Sentry's plugin. A release build is
// minified, so without its mapping a report's stack trace is a list of renamed classes. The
// plugin writes a UUID into the APK and the matching mapping is uploaded under it, but only when
// SENTRY_AUTH_TOKEN is set (the release workflow, or a local `export`): any other build, a fork's
// included, uploads nothing and needs no account. No SDK is added (the app picks its own, core
// only), no code is instrumented, and the plugin sends no telemetry of its own.
sentry {
    org.set(System.getenv("SENTRY_ORG") ?: "nevil-i0")
    // The project is the DSN's last path segment, its numeric id, which sentry-cli takes as well
    // as a slug, so nothing but the DSN has to be configured.
    val dsn = localProps.getProperty("SENTRY_DSN") ?: System.getenv("SENTRY_DSN") ?: ""
    projectName.set(System.getenv("SENTRY_PROJECT") ?: dsn.substringAfterLast('/', ""))
    authToken.set(System.getenv("SENTRY_AUTH_TOKEN") ?: "")
    val upload = !System.getenv("SENTRY_AUTH_TOKEN").isNullOrBlank() && dsn.isNotBlank()

    includeProguardMapping.set(true)
    autoUploadProguardMapping.set(upload)
    uploadNativeSymbols.set(false)
    includeNativeSources.set(false)
    includeSourceContext.set(false)
    includeDependenciesReport.set(false)
    telemetry.set(false)
    // Release only: the debug and promo builds are not minified, and never report anything.
    ignoredVariants.set(listOf("debug", "promoDebug", "promoRelease", "promo", "preview"))

    tracingInstrumentation {
        enabled.set(false)
    }
    autoInstallation {
        enabled.set(false)
    }
}
