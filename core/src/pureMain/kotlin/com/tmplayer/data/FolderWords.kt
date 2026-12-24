package com.tmplayer.data

/** What a folder's name can be about; [FolderMarks] turns each into a glyph of its family. */
enum class FolderConcept(val words: String) {
    FILM(
        "movie movies film films cinema filme kino cinéma película películas cine filmes filmy фильм фильмы кино " +
            "фільм фільми кіно filmler sinema bioskop phim فيلم أفلام سينما فیلم फिल्म फिल्में সিনেমা ছবি സിനിമ സിനിമകൾ 映画 영화 电影 電影",
    ),
    VIDEO("video videos clip clips vidéo vidéos vídeo vídeos wideo видео відео videa videolar klip فيديو ویدیو वीडियो ভিডিও വീഡിയോ 動画 ビデオ 동영상 비디오 视频 影片"),
    TV(
        "tv series serial serials show shows anime drama serien série séries serie novela novelas seriale seriál seriály " +
            "сериал сериалы серіал серіали аниме аніме dizi diziler sinetron مسلسل مسلسلات سریال انمي सीरियल সিরিয়াল സീരിയൽ ドラマ アニメ 드라마 애니 电视剧 影集 动漫 動漫",
    ),
    MUSIC("music song songs audio musik musique música musica canciones muzyka hudba музыка музика müzik musik lagu nhạc موسيقى أغاني موسیقی آهنگ संगीत गाने গান സംഗീതം പാട്ടുകൾ 音楽 음악 노래 音乐 音樂"),
    NEWS("news nachrichten actualités noticias notícias notizie wiadomości zprávy новости новини haber haberler berita أخبار اخبار خبر समाचार খবর সংবাদ വാർത്ത വാർത്തകൾ ニュース 뉴스 新闻 新聞"),
    PHONE("mobile mobiles phone android iphone handy téléphone móvil celular telefono telefon телефон telefon ponsel جوال موبایل मोबाइल মোবাইল മൊബൈൽ スマホ 휴대폰 手机 手機"),
    WORK("work job jobs office business career arbeit büro travail bureau trabajo oficina trabalho escritório lavoro ufficio praca práce работа робота офис офіс iş kerja kantor عمل شغل وظائف کار काम नौकरी কাজ চাকরি ജോലി 仕事 업무 직장 工作"),
    STUDY(
        "study studies school college course courses class exam exams learning tutorial tutorials studium schule kurs kurse études école cours " +
            "estudio escuela curso cursos estudo escola studio scuola corso corsi nauka szkoła kursy studia škola kurzy учёба учеба школа курс курсы навчання курси " +
            "ders dersler okul eğitim belajar sekolah kursus دراسة مدرسة دروس دورات درس آموزش पढ़ाई শিক্ষা পড়াশোনা പഠനം 勉強 学習 공부 강의 学习 學習 课程 課程",
    ),
    BOOK("book books ebook ebooks buch bücher livre livres libro libros livro livros libri książki knihy книга книги kitap kitaplar buku sách كتاب كتب کتاب किताबें বই പുസ്തകം പുസ്തകങ്ങൾ 本棚 読書 책 书籍 書籍"),
    CODE("code coding dev programming kod код 编程 編程"),
    MONEY("money finance crypto trading stocks bitcoin geld finanzen argent dinero finanzas dinheiro soldi finanza pieniądze peníze деньги крипта гроші keuangan uang مال پول पैसा টাকা പണം お金 돈 理财 理財"),
    FAMILY("family familie famille familia família famiglia rodzina rodina семья сімʼя aile keluarga عائلة خانواده परिवार পরিবার കുടുംബം 家族 가족 家庭"),
    KIDS("kids children baby kinder enfants niños crianças bambini dzieci děti дети діти çocuk çocuklar anak أطفال اطفال کودک बच्चे শিশু കുട്ടികൾ 子供 아이 儿童 兒童"),
    HOME("home house zuhause maison casa dom дом дім ev rumah بيت خانه घर বাড়ি വീട് 우리집"),
    STAR("favorites favourites favorite favourite best favoriten favoris favoritos preferiti ulubione oblíbené избранное обране favoriler favorit مفضلة पसंदीदा পছন্দ お気に入り 즐겨찾기 收藏"),
    LOVE("love liebe amour amor amore любовь любов aşk cinta حب عشق प्यार ভালোবাসা 恋愛 사랑"),
    SPORT("sport sports football soccer cricket basketball fußball fussball foot fútbol futebol calcio deportes esportes piłka fotbal спорт футбол spor futbol olahraga رياضة كرة ورزش فوتبال खेल क्रिकेट খেলা ক্রিকেট കായികം ക്രിക്കറ്റ് スポーツ 스포츠 축구 体育 體育 足球"),
    FITNESS("gym fitness workout yoga training siłownia posilovna тренировки योग യോഗ 筋トレ 운동 健身"),
    GAME("game games gaming spiele jeux juegos jogos giochi gry hry игры ігри oyun oyunlar ألعاب بازی गेम গেম ഗെയിം ゲーム 게임 游戏 遊戲"),
    TRAVEL("travel trip trips holiday vacation reisen urlaub voyage voyages viajes viagem viagens viaggi podróże cestování путешествия подорожі seyahat gezi perjalanan سفر यात्रा ভ্রমণ യാത്ര 旅行 여행"),
    FOOD("food cooking recipe recipes kitchen kochen rezepte cuisine recettes cocina recetas receitas cozinha cucina ricette przepisy kuchnia recepty кухня рецепты рецепти yemek tarifler resep masakan طبخ وصفات آشپزی खाना রান্না പാചകം 料理 レシピ 요리 美食"),
    NATURE("nature garden plants natur garten jardin naturaleza jardín natureza jardim natura giardino ogród zahrada природа сад doğa bahçe taman طبيعة طبیعت प्रकृति বাগান പ്രകൃതി 自然 園芸 자연 花园"),
    ART("art design drawing kunst arte sztuka umění искусство мистецтво дизайн sanat seni فن هنر कला শিল্প കല 아트 디자인 艺术 藝術"),
}

/**
 * The words and emoji a folder's name is read by, in the app's 22 languages where cheap. A wrong
 * or missing word costs only a glyph. No name and no word ever leaves the device or goes into a log.
 */
internal object FolderWords {

    /** Latin letters with a mark, by the letter they fold to: there is no decomposing in common code. */
    private val PLAIN = mapOf(
        'a' to "àáâãäåāăąạảấầẩẫậắằẳẵặ", 'c' to "çćč", 'd' to "ďđ", 'e' to "èéêëēĕėęěẹẻẽếềểễệ",
        'g' to "ğ", 'i' to "ìíîïīĭįıỉị", 'l' to "ĺľłļ", 'n' to "ñńňņ", 'o' to "òóôõöōŏőơọỏốồổỗộớờởỡợø",
        'r' to "ŕřŗ", 's' to "śŝşšș", 't' to "ţťț", 'u' to "ùúûüūŭůűųưụủứừửữự", 'y' to "ýÿỳỵỷỹ", 'z' to "źżž",
        // Cyrillic and Arabic letters that are the same word typed two ways.
        'и' to "й", 'е' to "ё", 'і' to "ї", 'ا' to "أإآ", 'و' to "ؤ", 'ي' to "ئىی", 'ك' to "ک",
    ).flatMap { (to, from) -> from.map { it to to } }.toMap()

    /** Lower case without the locale, without accents and the Arabic vowel marks. */
    fun fold(text: String): String = buildString(text.length) {
        for (c in text.lowercase()) {
            if (c in '\u0300'..'\u036F' || c in '\u064B'..'\u0655') continue
            append(PLAIN[c] ?: c)
        }
    }

    /** Japanese, Chinese and Korean are written without spaces: these are looked for inside the name. */
    private fun unspaced(word: String): Boolean =
        word.any { it in '\u3040'..'\u30FF' || it in '\u3400'..'\u9FFF' || it in '\uAC00'..'\uD7AF' }

    private val spaced = HashMap<String, FolderConcept>()
    private val inside = ArrayList<Pair<String, FolderConcept>>()

    init {
        for (concept in FolderConcept.entries) {
            for (word in concept.words.split(' ')) {
                val folded = fold(word)
                if (unspaced(folded)) inside.add(folded to concept) else spaced.getOrPut(folded) { concept }
            }
        }
    }

    private fun isWord(c: Char): Boolean = c.isLetterOrDigit() || when (c.category) {
        CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK -> true
        // Malayalam and Bengali join letters with these.
        else -> c == '\u200C' || c == '\u200D'
    }

    /** What the first word of [name] that says anything is about, or null. */
    fun concept(name: String): FolderConcept? {
        val folded = fold(name.take(NAME_MAX))
        var at = Int.MAX_VALUE
        var found: FolderConcept? = null
        var start = 0
        for (i in 0..folded.length) {
            if (i < folded.length && isWord(folded[i])) continue
            val concept = if (i > start) spaced[folded.substring(start, i)] else null
            if (concept != null) {
                at = start
                found = concept
                break
            }
            start = i + 1
        }
        for ((word, concept) in inside) {
            val i = folded.indexOf(word)
            if (i in 0 until at) {
                at = i
                found = concept
            }
        }
        return found
    }

    /** Telegram caps a folder's name at 12; this only stops a made up one from costing anything. */
    private const val NAME_MAX = 200

    /** An emoji without its variation selector and skin tone, as [EMOJI] writes them. */
    private fun bare(emoji: String): String = buildString(emoji.length) {
        var i = 0
        while (i < emoji.length) {
            val c = emoji[i]
            if (c == '\uFE0F') {
                i++
            } else if (c == '\uD83C' && i + 1 < emoji.length && emoji[i + 1] in '\uDFFB'..'\uDFFF') {
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }

    private val EMOJI: Map<String, FolderGlyph> = buildMap {
        fun put(glyph: FolderGlyph, emoji: String) {
            for (one in emoji.split(' ')) put(one, glyph)
        }
        put(FolderGlyph.CLAPPER, "🎬 📽")
        put(FolderGlyph.REEL, "🎞")
        put(FolderGlyph.VIDEO, "🎥 📹")
        put(FolderGlyph.TV, "📺")
        put(FolderGlyph.PLAY, "▶")
        put(FolderGlyph.MUSIC, "🎵 🎶")
        put(FolderGlyph.HEADPHONES, "🎧")
        put(FolderGlyph.GUITAR, "🎸")
        put(FolderGlyph.NEWS, "📰 🗞")
        put(FolderGlyph.PHONE, "📱")
        put(FolderGlyph.WORK, "💼")
        put(FolderGlyph.STUDY, "🎓")
        put(FolderGlyph.BOOK, "📕 📖 📗 📘 📙 📚")
        put(FolderGlyph.NOTE, "📝")
        put(FolderGlyph.TASKS, "📋")
        put(FolderGlyph.CODE, "💻")
        put(FolderGlyph.MONEY, "💰 💵 💳")
        put(FolderGlyph.CHART, "📈 📊")
        put(FolderGlyph.GROUP, "👪")
        put(FolderGlyph.KIDS, "👶 🧒")
        put(FolderGlyph.HOME, "🏠 🏡")
        put(FolderGlyph.HEART, "❤ 🧡 💛 💚 💙 💜 🖤 🤍 🤎")
        put(FolderGlyph.STAR, "⭐ 🌟")
        put(FolderGlyph.SPORT, "⚽ 🏀 🏈 🎾 🏏")
        put(FolderGlyph.TROPHY, "🏆")
        put(FolderGlyph.FITNESS, "🏋 💪")
        put(FolderGlyph.GAME, "🎮 🕹")
        put(FolderGlyph.TRAVEL, "✈")
        put(FolderGlyph.TAKEOFF, "🛫")
        put(FolderGlyph.GLOBE, "🌍 🌎 🌏 🌐")
        put(FolderGlyph.FOOD, "🍳 🍕 🍔 🍴")
        put(FolderGlyph.NATURE, "🌱 🌿 🍃")
        put(FolderGlyph.FLOWER, "🌹 🌸 🌷 🌻")
        put(FolderGlyph.ART, "🎨")
        put(FolderGlyph.IDEA, "💡")
        put(FolderGlyph.LIKE, "👍")
        put(FolderGlyph.CAT, "🐱")
        put(FolderGlyph.CROWN, "👑")
        put(FolderGlyph.MASK, "🎭")
        put(FolderGlyph.PARTY, "🎉 🎊")
        put(FolderGlyph.BOT, "🤖")
        put(FolderGlyph.CHANNEL, "📢 📣")
        put(FolderGlyph.BELL, "🔔")
        put(FolderGlyph.FOLDER, "📁 📂")
    }

    fun glyph(emoji: String): FolderGlyph? = EMOJI[bare(emoji)]
}
