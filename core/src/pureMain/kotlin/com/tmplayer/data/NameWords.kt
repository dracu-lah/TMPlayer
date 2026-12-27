package com.tmplayer.data

/**
 * The words a file name or a caption is read by, in every language, as data: one row is a meaning,
 * where the number stands and the words, lower case and composed (NFC). Made from the tables of the
 * names research (N1). A new word is one word in one row, and one example row in
 * `resources/names/languages.tsv`. No patterns here: [NumberedWords] looks each word of a name up.
 *
 * Meanings: `season`, `episode`, `part`, `weakseason` (a season only beside an episode word);
 * `hard` (only ever says how the file is voiced or that it is whole), `soft` (the same, but never
 * cut right before a year), `lang` (also a plain word, so it ends a title only with a release tag
 * after it); `join` (a word a title does not end on); `kind` (a word in front of a title, "Series"); `key.title` and `key.year` (caption
 * labels). Places: `before` the number, `after` it, `both`, or `-` where there is no number.
 */
internal object NameWords {
    class Row(val meaning: String, val place: String, val words: String)

    val ROWS: List<Row> = listOf(
        Row("season", "both", "temporada|saison|staffel|stagione|sezon|sezonu|série|serie|řada|séria|sezona|sezóna|sezone|sezonul|seizoen|säsong|sæson|sesong|kausi|évad|сезон|сезона|сезону|κύκλος|σεζόν|시즌|fasl|mavsum"),
        Row("season", "before", "musim|mùa|עונה|الموسم|موسم|فصل|سیزن|सीज़न|सीजन|सीझन|সিজন|সিজ়ন|சீசன்|సీజన్|ಸೀಸನ್|സീസൺ|സീസണ്‍|ซีซั่น|ซีซัน|ซีซั่นที่|ปี|シーズン|season|ਸੀਜ਼ਨ|ਸੀਜਨ"),
        Row("episode", "both", "capítulo|capitulo|episodio|episódio|épisode|episode|folge|folgen|puntata|odcinek|odc|díl|epizoda|epizóda|časť|episodul|episod|avsnitt|afsnit|jakso|серия|серии|серію|серія|серії|эпизод|епізод|выпуск|випуск|bölüm|bölümü|bolum|blm"),
        Row("episode", "before", "aflevering|afl|episod|eps|tập|επεισόδιο|פרק|الحلقة|الحلقه|حلقة|حلقه|ح|قسمت|قسط|एपिसोड|भाग एपिसोड|পর্ব|এপিসোড|எபிசோட்|எபிசோடு|ఎపిసోడ్|ಸಂಚಿಕೆ|ಎಪಿಸೋಡ್|എപ്പിസോഡ്|ตอนที่|ตอน|에피소드|エピソード|episode|ਐਪੀਸੋਡ|قسط نمبر"),
        Row("episode", "after", "rész|화|회|qism|qismi"),
        Row("weakseason", "before", "phần"),
        Row("part", "both", "parte|partie|teil|część|část|часть|частина|kısım|bagian|μέρος|partea|deel|del"),
        Row("part", "before", "phần|الجزء|جزء|بخش|حصہ|भाग|খণ্ড|ഭാഗം|பகுதி|భాగం|ಭಾಗ|ਭਾਗ|ภาค|חלק"),
        Row("part", "after", "rész|부"),
        Row("part", "word", "前編=1|後編=2|上=1|下=2|上集=1|下集=2"),
        Row("key.title", "-", "título|titulo|nombre|película|nome|filme|titre|nom|titel|name|titolo|tytuł|nazwa|název|название|фильм|сериал|назва|adı|isim|film adı|judul|tên|tên phim|الاسم|اسم الفيلم|اسم المسلسل|نام|نام فیلم|片名|名称|名稱|剧名|劇名|タイトル|作品名|제목|नाम|शीर्षक|নাম|പേര്"),
        Row("key.year", "-", "año|ano|année|jahr|anno|rok|год|рік|yıl|tahun|năm|السنة|سنة|سال|年份|年代|年|연도|년도|वर्ष|साल|সাল|വർഷം"),
        Row("kind", "-", "مسلسل|فيلم|سریال|فیلم|сериал|фильм|película|serie|电视剧|电影"),
        Row("join", "-", "de|la|los|las|del|el|da|do|dos|von|der|den|du|di|le|il|na|в|на|и|с|из|am|im|à|au|aux|و|في|من|از|در|की|का|के|में|o|os|um|uma|un|une|una|uno|ein|eine|het|een|les|lo|gli"),
        Row("hard", "-", "filme completo|pelicula completa|película completa|film completo|film complet|cały film|ganzer film|tam film|full izle|phim đầy đủ|полный фильм|фильм целиком|الفيلم كامل|فيلم كامل|فیلم کامل"),
        Row("soft", "-", "dublado|legendado|dual áudio|dual audio latino|vostfr|vostf|truefrench|vff|vfq|vf2|subfrench|sub ita|lektor pl|napisy pl|dubbing pl|cz dabing|cz titulky|türkçe dublaj|türkçe altyazılı|sub indo|dub indo|vietsub|thuyết minh|lồng tiếng|مترجم|مترجمة|مدبلج|مدبلجة|مدبلجه|دوبله فارسی|دوبله|زیرنویس چسبیده|زیرنویس فارسی|زیرنویس|国语中字|中字|中文字幕|国语|粤语|双语|國語|吹替|吹き替え|字幕版|더빙|한글자막|자막|พากย์ไทย|ซับไทย|हिंदी डब|हिंदी में|हिंदी डब्ड|বাংলা ডাবিং|বাংলা ডাবড|hindi dub|tamil dub|telugu dub|தமிழ் டப்பிங்|தெலுங்கு டப்பிங்|తెలుగు డబ్బింగ్|മലയാളം ഡബ്ബ്|ಕನ್ನಡ ಡಬ್|मराठी डब|ਪੰਜਾਬੀ ਡੱਬ|اردو ڈبنگ|μεταγλωττισμένο|ελληνικοί υπότιτλοι|מדובב|תרגום מובנה|hebsubs|hebdub|dublat în română|rosubbed|hundub|magyar szinkron|magyar felirat|nederlands gesproken|nl subs|svenskt tal|swesub|audio latino|dubbing indo"),
        Row("lang", "-", "latino|castellano|español latino|español|deutsch|vf|vo|français|italiano|ita|português|polski|čeština|русский|українською|українська|türkçe|bahasa indonesia|tiếng việt|العربية|فارسی|हिंदी|हिन्दी|বাংলা|தமிழ்|తెలుగు|ಕನ್ನಡ|മലയാളം|मराठी|ไทย|한국어|日本語|中文|ਪੰਜਾਬੀ|اردو|ελληνικά|עברית|română|magyar|nederlands|svenska|completa|completas|completo|komplett|complète|полностью|повністю|lektor|dubbing|napisy|titulky|dabing|doblado|doblada|subtitulado|subtitulada|vose|vof|vfi|укр|дубл|озвучка|субтитры|многоголосый|дубляж|дублированный|дублированная|dublaj|altyazılı|dublat|subtitrat"),
    )

    /** Every word of [meaning] with its place. */
    fun words(meaning: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (row in ROWS) if (row.meaning == meaning) {
            for (word in row.words.split('|')) out[word] = if (out[word] == null || out[word] == row.place) row.place else "both"
        }
        return out
    }
}
