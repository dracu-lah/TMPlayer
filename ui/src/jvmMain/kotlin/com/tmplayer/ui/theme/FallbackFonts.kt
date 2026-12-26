package com.tmplayer.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.platform.Typeface
import com.tmplayer.i18n.Translator
import com.tmplayer.platform.Background
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontVariation
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Starts loading and resolving [FallbackFonts] on a background thread so Skia's font manager and
 * the bundled subset files never stall the first Compose frame on the AWT event dispatch thread.
 */
fun warmFallbackFonts() {
    FallbackFonts.warmAsync()
}

/**
 * Noto subsets for the scripts a desktop may have no font for: Chinese (Simplified and
 * Traditional), Japanese, Korean, Devanagari, Bengali, Malayalam and Arabic, which Persian shares.
 *
 * They are not a font family the text asks for. The text keeps the system's own sans serif, and
 * Skia only reaches these when neither that nor any other installed font has the character: every
 * typeface Compose has loaded sits behind the system fonts in Skia's fallback search. So a desktop
 * with its own CJK or Indic fonts draws with those, and a bare one draws with these instead of
 * boxes. The files are cut by ui/fonts/subset-noto.py; the licence is the SIL Open Font License
 * 1.1, in THIRD_PARTY_NOTICES.md.
 *
 * Each file is a variable font on the weight axis, loaded once and cloned at the weights the app
 * uses, so a SemiBold title in Hindi is drawn SemiBold rather than thickened by Skia.
 *
 * The other scripts ([SCRIPTS]: Tamil, Telugu, Thai, Hebrew and more) reuse the whole Noto files
 * the desktop app already ships for mpv's subtitles. Those are Regular only, so Skia thickens
 * their bold text.
 */
internal object FallbackFonts {
    private val HAN = listOf("NotoSansSC", "NotoSansTC", "NotoSansJP", "NotoSansKR")
    private val OTHERS = listOf("NotoSansDevanagari", "NotoSansBengali", "NotoSansMalayalam", "NotoSansArabicUI")
    val SCRIPTS = listOf(
        "Tamil", "Telugu", "Kannada", "Gujarati", "Gurmukhi", "Oriya", "Sinhala", "Thai", "Lao", "Khmer",
        "Myanmar", "Hebrew", "Armenian", "Georgian", "Ethiopic",
    ).map { "NotoSans$it" }
    private val WEIGHTS = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)

    private val warmStarted = AtomicBoolean(false)
    private val loadLock = Any()

    @Volatile
    private var loadedFaces: Map<String, List<FontFamily>>? = null

    private val resolvers = ConcurrentHashMap<String, FontFamily.Resolver>()

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    /** Each file read once, off the classpath and off the AWT EDT; a missing file is skipped rather than fatal. */
    fun ensureFacesLoaded(): Map<String, List<FontFamily>> {
        loadedFaces?.let { return it }
        synchronized(loadLock) {
            loadedFaces?.let { return it }
            val built = (HAN + OTHERS + SCRIPTS).associateWith { name ->
                val base = skiaFace(name)
                when {
                    base == null -> emptyList()
                    name in SCRIPTS -> listOf(FontFamily(Typeface(base, alias = "TmFallback-$name")))
                    else -> WEIGHTS.map { weight ->
                        val face = base.makeClone(arrayOf(FontVariation("wght", weight.weight.toFloat())))
                        FontFamily(Typeface(face, alias = "TmFallback-$name-${weight.weight}"))
                    }
                }
            }
            loadedFaces = built
            return built
        }
    }

    fun skiaFace(name: String): org.jetbrains.skia.Typeface? {
        val path = if (name in SCRIPTS) "/subfonts/$name-Regular.ttf" else "/fonts/$name-Subset.ttf"
        val bytes = FallbackFonts::class.java.getResourceAsStream(path)?.use { it.readBytes() }
        return bytes?.let { FontMgr.default.makeFromData(Data.makeFromBytes(it)) }
    }

    fun warmAsync() {
        if (_ready.value) return
        if (!warmStarted.compareAndSet(false, true)) return
        Background.scope.launch(Dispatchers.IO) {
            val _ = runCatching {
                ensureFacesLoaded()
                resolverFor(hanFor(Translator.active.value.tag))
            }
            _ready.value = true
        }
    }

    fun peekResolver(han: String): FontFamily.Resolver? = resolvers[han]

    fun resolverFor(han: String): FontFamily.Resolver {
        resolvers[han]?.let { return it }
        val faces = ensureFacesLoaded()
        return resolvers.computeIfAbsent(han) { key ->
            createFontFamilyResolver().also { resolver ->
                for (family in inOrder(key, faces)) {
                    val _ = runCatching { resolver.resolve(family) }
                }
            }
        }
    }

    /**
     * Skia's fallback takes the first registered font that has the character and does not weigh
     * the language, so the order of the four CJK fonts decides how a Han character is drawn: 直
     * is a different shape in Japanese and in Chinese. The font of the language in use goes first.
     */
    fun inOrder(han: String, faces: Map<String, List<FontFamily>> = ensureFacesLoaded()): List<FontFamily> =
        (listOf(han) + (HAN - han) + OTHERS + SCRIPTS).flatMap { faces[it].orEmpty() }

    /** Which CJK font leads for [tag], the app's language, or the system's when that is not CJK. */
    fun hanFor(tag: String): String {
        fun of(lang: String, region: String, script: String): String? = when (lang) {
            "ja" -> "NotoSansJP"
            "ko" -> "NotoSansKR"
            "zh" -> if (script == "Hant" || region in setOf("TW", "HK", "MO")) "NotoSansTC" else "NotoSansSC"
            else -> null
        }
        val app = Locale.forLanguageTag(tag)
        val system = Locale.getDefault()
        return of(app.language, app.country, app.script)
            ?: of(system.language, system.country, system.script)
            ?: "NotoSansSC"
    }
}

/**
 * Gives the content a font resolver that has [FallbackFonts] registered, in the order the current
 * language wants, without blocking the first Compose frame on the AWT EDT while the subsets load.
 * A change between Chinese, Japanese and Korean swaps in a fresh resolver built off the EDT, since
 * one that has registered a font cannot reorder it; any other change keeps the one it has.
 */
@Composable
internal fun ProvideFallbackFonts(content: @Composable () -> Unit) {
    val baseResolver = LocalFontFamilyResolver.current
    val messages by Translator.active.collectAsState()
    val han = FallbackFonts.hanFor(messages.tag)
    val ready by FallbackFonts.ready.collectAsState()
    val resolver by produceState<FontFamily.Resolver?>(initialValue = FallbackFonts.peekResolver(han), ready, han) {
        if (!ready) {
            FallbackFonts.warmAsync()
            value = FallbackFonts.peekResolver(han)
        } else {
            value = FallbackFonts.peekResolver(han) ?: withContext(Dispatchers.Default) {
                runCatching { FallbackFonts.resolverFor(han) }.getOrNull()
            }
        }
    }
    CompositionLocalProvider(LocalFontFamilyResolver provides (resolver ?: baseResolver), content = content)
}
