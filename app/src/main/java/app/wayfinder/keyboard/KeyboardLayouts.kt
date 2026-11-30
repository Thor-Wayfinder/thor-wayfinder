package app.wayfinder.keyboard

import java.util.Locale

/**
 * The keyboard layouts. Each layout is its letter rows (space-separated keys),
 * the long-press alternates that matter for its language first, and the currency
 * shown on the symbols page. The bottom row and the symbol pages are shared.
 *
 * Covered: the most-used alphabetic layouts. 1.5-beta3 (step K): a layout with an [engine] composes (F11 Japanese, romaji
 * to kana and kanji; F12 Chinese, pinyin to Simplified characters: [Composer]). Still not here: Korean, Hindi/Indic,
 * Vietnamese Telex, Chinese zhuyin / cangjie (Traditional).
 */
data class KbLayout(
    val id: String,
    /** Native name (settings list). */
    val name: String,
    /** Short label shown on the space bar. */
    val short: String,
    /** BCP-47 language tags that auto-enable this layout (first = the one used for casing). */
    val languages: List<String>,
    val rows: List<List<String>>,
    /** Long-press alternates for this language, merged in front of the shared ones. */
    val alternates: Map<String, String> = emptyMap(),
    val currency: String = "$",
    /** Scripts without upper case (Arabic, Hebrew) hide the shift key. */
    val cased: Boolean = true,
    /** 1.5-beta3 (step K): the composing engine ([Composers.of]: "ja-romaji", "zh-pinyin"); null = the letters go straight in (every
     *  layout before step K, KeyboardComposeTest pins it). */
    val engine: String? = null,
    /** Step K: the bottom row's comma and full stop keys (Arabic's comma, Japanese 、 and 。, Chinese ， and 。). */
    val comma: String = ",",
    val fullStop: String = ".",
    /** Step K: marked "new" in Keyboard's language list (a layout added in this release). */
    val isNew: Boolean = false,
) {
    val locale: Locale get() = Locale.forLanguageTag(languages.first())

    /**
     * The small hint on the key [key] at ([row], [col]) of the letter rows. Build 18 (KB4): the top row's first ten keys
     * read 1…0 by position, as on every phone keyboard (AZERTY's "a" is 1 — the letters' own digits scrambled it:
     * 1 2 é 4 5 6 ù î ô 0); any other key shows this language's own first accent, or nothing (never noise like ð on
     * English). A long-press offers the hint first ([alternatesFor]).
     */
    fun hintFor(key: String, row: Int, col: Int): String? =
        topRowDigit(row, col) ?: alternates[key].orEmpty().split(' ').firstOrNull { it.isNotBlank() }

    /**
     * Long-press options for [key] (lower-case) at ([row], [col]): the top row's digit (by position) first, then this
     * language's own, then the shared accents — no duplicates. No position = no digit. So the hint ([hintFor]) is always
     * the first option, the one a hold lights (build 18 review, KB4: with the digit after AZERTY e's own five accents, the
     * "3" its hint showed sat past the boxes the bar has room for — about three beside its buttons on the bottom screen).
     */
    fun alternatesFor(key: String, row: Int = -1, col: Int = -1): List<String> {
        val own = alternates[key].orEmpty().split(' ').filter { it.isNotBlank() }
        val shared = SHARED_ALTERNATES[key].orEmpty().split(' ').filter { it.isNotBlank() }
        return (listOfNotNull(topRowDigit(row, col)) + own + shared).distinct().filter { it != key }
    }
}

/** Build 18 (KB4): the digit of the top letter row's key [col] — the first ten keys read 1…0 (a longer row's last keys,
 *  QWERTZ's ü, have none); null on any other row. */
fun topRowDigit(row: Int, col: Int): String? = if (row == 0 && col in 0..9) "1234567890"[col].toString() else null

private fun rows(vararg r: String) = r.map { row -> row.trim().split(Regex("\\s+")) }

/** Latin accents any Latin layout can reach by long-press. The top row's digits come by position ([topRowDigit]), not
 *  by letter (build 18, KB4: AZERTY's q gave 1 and its w 2). */
private val SHARED_ALTERNATES = mapOf(
    "e" to "é è ê ë ē ę ė", "t" to "þ",
    "y" to "ý ÿ", "u" to "ù ú û ü ū", "i" to "í ì î ï ī į ı", "o" to "ó ò ô ö õ ø œ ō",
    "a" to "à á â ä æ ã å ā ą", "s" to "ß ś š", "d" to "ð", "g" to "ğ",
    "l" to "ł", "z" to "ž ź ż", "c" to "ç ć č", "n" to "ñ ń",
    "." to ", ? ! ' \" : ; - … @ #", "," to "; : …",
)

private const val QWERTY_1 = "q w e r t y u i o p"
private const val QWERTY_2 = "a s d f g h j k l"
private const val QWERTY_3 = "z x c v b n m"

val ALL_LAYOUTS: List<KbLayout> = listOf(
    KbLayout("en_US", "English (US)", "EN", listOf("en"), rows(QWERTY_1, QWERTY_2, QWERTY_3)),
    KbLayout(
        "fr_CA", "Français (Canada)", "FR-CA", listOf("fr-CA"), rows(QWERTY_1, QWERTY_2, QWERTY_3),
        alternates = mapOf("e" to "é è ê ë", "a" to "à â", "c" to "ç", "u" to "ù û ü", "i" to "î ï", "o" to "ô œ",
            "y" to "ÿ", "." to "« » ' - ? !"),
    ),
    KbLayout(
        "fr_FR", "Français (AZERTY)", "FR", listOf("fr"),
        rows("a z e r t y u i o p", "q s d f g h j k l m", "w x c v b n '"),
        alternates = mapOf("e" to "é è ê ë €", "a" to "à â æ", "c" to "ç", "u" to "ù û ü", "i" to "î ï", "o" to "ô œ",
            "y" to "ÿ", "'" to "’ « » \""),
        currency = "€",
    ),
    KbLayout(
        "es", "Español", "ES", listOf("es"), rows(QWERTY_1, "a s d f g h j k l ñ", QWERTY_3),
        alternates = mapOf("e" to "é", "a" to "á", "i" to "í", "o" to "ó", "u" to "ú ü", "." to "¿ ¡ ? !"),
        currency = "€",
    ),
    KbLayout(
        "pt_BR", "Português", "PT", listOf("pt"), rows(QWERTY_1, "a s d f g h j k l ç", QWERTY_3),
        alternates = mapOf("a" to "ã á â à", "e" to "é ê", "i" to "í", "o" to "õ ó ô", "u" to "ú ü", "c" to "ç"),
        currency = "R$",
    ),
    KbLayout(
        "de", "Deutsch (QWERTZ)", "DE", listOf("de"),
        rows("q w e r t z u i o p ü", "a s d f g h j k l ö ä", "y x c v b n m"),
        alternates = mapOf("s" to "ß", "a" to "ä", "o" to "ö", "u" to "ü", "y" to "ý"),
        currency = "€",
    ),
    KbLayout(
        "it", "Italiano", "IT", listOf("it"), rows(QWERTY_1, QWERTY_2, QWERTY_3),
        alternates = mapOf("e" to "è é", "a" to "à", "i" to "ì", "o" to "ò", "u" to "ù"),
        currency = "€",
    ),
    KbLayout(
        "sv", "Svenska / Suomi", "SV", listOf("sv", "fi"),
        rows("q w e r t y u i o p å", "a s d f g h j k l ö ä", QWERTY_3),
        currency = "kr",
    ),
    KbLayout(
        "nb", "Norsk", "NO", listOf("nb", "no", "nn"),
        rows("q w e r t y u i o p å", "a s d f g h j k l ø æ", QWERTY_3),
        currency = "kr",
    ),
    KbLayout(
        "da", "Dansk", "DA", listOf("da"),
        rows("q w e r t y u i o p å", "a s d f g h j k l æ ø", QWERTY_3),
        currency = "kr",
    ),
    KbLayout(
        "pl", "Polski", "PL", listOf("pl"), rows(QWERTY_1, QWERTY_2, QWERTY_3),
        alternates = mapOf("a" to "ą", "c" to "ć", "e" to "ę", "l" to "ł", "n" to "ń", "o" to "ó", "s" to "ś", "z" to "ż ź"),
        currency = "zł",
    ),
    KbLayout(
        "tr", "Türkçe", "TR", listOf("tr"),
        rows("q w e r t y u ı o p ğ ü", "a s d f g h j k l ş i", "z x c v b n m ö ç"),
        currency = "₺",
    ),
    KbLayout(
        "ru", "Русский", "RU", listOf("ru"),
        rows("й ц у к е н г ш щ з х", "ф ы в а п р о л д ж э", "я ч с м и т ь б ю"),
        alternates = mapOf("е" to "ё", "ь" to "ъ"),
        currency = "₽",
    ),
    KbLayout(
        "uk", "Українська", "UK", listOf("uk"),
        rows("й ц у к е н г ш щ з х ї", "ф і в а п р о л д ж є", "я ч с м и т ь б ю"),
        alternates = mapOf("г" to "ґ", "і" to "ї", "ь" to "'"),
        currency = "₴",
    ),
    KbLayout(
        "el", "Ελληνικά", "EL", listOf("el"),
        rows("; ς ε ρ τ υ θ ι ο π", "α σ δ φ γ η ξ κ λ", "ζ χ ψ ω β ν μ"),
        alternates = mapOf("ε" to "έ", "α" to "ά", "η" to "ή", "ι" to "ί ϊ ΐ", "ο" to "ό", "υ" to "ύ ϋ ΰ", "ω" to "ώ"),
        currency = "€",
    ),
    KbLayout(
        "ar", "العربية", "ع", listOf("ar"),
        rows("ض ص ث ق ف غ ع ه خ ح ج", "ش س ي ب ل ا ت ن م ك ط", "ذ ء ؤ ر ى ة و ز ظ د"),
        alternates = mapOf("ا" to "أ إ آ ٱ", "ي" to "ئ", "ه" to "ة", "." to "، ؟ ؛"),
        cased = false, comma = "،",
    ),
    KbLayout(
        "he", "עברית", "עב", listOf("he", "iw"),
        rows("ק ר א ט ו ן ם פ", "ש ד ג כ ע י ח ל ך ף", "ז ס ב ה נ מ צ ת ץ"),
        currency = "₪", cased = false,
    ),
    // 1.5-beta3 (step K, F11, GitHub D#148): romaji typed on QWERTY, shown as hiragana, kanji / katakana / the letters as
    // candidates ([RomajiKana]). No Shift (romaji are small letters; the letters as typed are a candidate). The full stop's
    // hold gives ー first (it goes into the buffer), then the brackets and marks
    KbLayout(
        "ja", "日本語 (ローマ字)", "JA", listOf("ja"), rows(QWERTY_1, QWERTY_2, QWERTY_3),
        alternates = mapOf("。" to "ー 「 」 ・ ！ ？ …", "、" to "， ・"),
        currency = "¥", cased = false, engine = Composers.JA, comma = "、", fullStop = "。", isNew = true,
    ),
    // 1.5-beta3 (step K part 2, F12, GitHub D#124): pinyin typed on QWERTY without tones (ü as v, or from the hold of v
    // and u), Simplified words and characters as candidates ([Pinyin]). No Shift, like Japanese. Comma ， (its hold: the
    // apostrophe that cuts syllables first, then 、), full stop 。 (its hold: the usual Chinese marks), ¥. Only a device
    // in Simplified Chinese (zh-CN, zh-Hans, zh-SG) gets it on a new install; zh-TW / zh-HK users type zhuyin or cangjie
    KbLayout(
        "zh_pinyin", "中文 (拼音)", "ZH", listOf("zh-CN", "zh-Hans", "zh-SG"), rows(QWERTY_1, QWERTY_2, QWERTY_3),
        alternates = mapOf("v" to "ü", "u" to "ü", "，" to "' 、", "。" to "？ ！ ： ； “ ” （ ） 《 》 、 …"),
        currency = "¥", cased = false, engine = Composers.ZH, comma = "，", fullStop = "。", isNew = true,
    ),
)

fun layoutById(id: String): KbLayout? = ALL_LAYOUTS.firstOrNull { it.id == id }

/**
 * Review (rules 1): whether the default layouts may hold the layouts new in this release ([defaultLayoutIds]'s newInstall).
 * Decided once and kept ([stored], thor_keyboard's "new_layouts_default", a new key; backups carry it): a new install
 * (Android's first install time = its last update time) yes, an update no. Unknown times: no (today's defaults).
 */
fun newLayoutsInDefaults(stored: Boolean?, firstInstall: Long, lastUpdate: Long): Boolean =
    stored ?: (firstInstall > 0 && firstInstall == lastUpdate)

/**
 * Plug-and-play default: the layouts matching the device's languages (in the user's
 * order), plus English. A Québec device (fr-CA) gets the Canadian French QWERTY, not
 * AZERTY — region tags are matched before bare languages.
 */
fun defaultLayoutIds(locales: List<Locale>, newInstall: Boolean = true): List<String> {
    val out = LinkedHashSet<String>()
    // review (rules 1): the layouts new in this release (Japanese, Chinese: composing) only on a NEW install; an update keeps
    // the defaults it had (an existing user who never saved a list gets no composing layout by surprise)
    val pool = if (newInstall) ALL_LAYOUTS else ALL_LAYOUTS.filter { !it.isNew && it.engine == null }
    for (loc in locales) {
        val tag = loc.toLanguageTag()
        val exact = pool.firstOrNull { l -> l.languages.any { it.equals(tag, true) || (it.contains('-') && tag.startsWith(it, true)) } }
        val lang = exact ?: pool.firstOrNull { l -> l.languages.any { !it.contains('-') && it.equals(loc.language, true) } }
        lang?.let { out.add(it.id) }
    }
    out.add("en_US")
    return out.toList()
}

/** Symbols pages (shared). "\$CUR" = the layout's currency. */
val SYMBOLS_1 = rows("1 2 3 4 5 6 7 8 9 0", "@ # \$CUR _ & - + ( ) /", "* \" ' : ; ! ?")
val SYMBOLS_2 = rows("~ ` | < > • √ π ÷ ×", "€ £ ¥ ¢ ^ ° = { } \\", "% © ® ™ ✓ [ ]")

/** 1.3.2 (GitHub #48): emoji groups — each 3 rows of 10 (name, rows). */
val EMOJI_GROUPS: List<Pair<String, List<List<String>>>> = listOf(
    "😀" to rows("😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇", "🙂 😉 😍 🥰 😘 😋 😜 🤔 😎 🥳", "😐 🙄 😏 😢 😭 😤 😡 😱 😴 🤯"),
    "👍" to rows("👍 👎 👌 ✌️ 🤞 🤘 👏 🙌 🙏 💪", "👋 🤝 👀 🫶 🙈 🤷 🤦 🙋 🎉 🔥", "💯 ✨ ⭐ 💥 💤 💬 ✅ ❌ ❗ ❓"),
    "❤️" to rows("❤️ 🧡 💛 💚 💙 💜 🖤 🤍 💔 💕", "😺 🐶 🐱 🐭 🦊 🐻 🐼 🐸 🐧 🦄", "🌞 🌙 ⭐ 🌈 ☁️ ⚡ ❄️ 🌊 🌸 🍀"),
    "🎮" to rows("🎮 🕹️ 👾 🏆 🥇 🎯 🎲 🧩 🎵 🎧", "📱 💻 🖥️ ⌨️ 🔋 🔌 📷 🎬 📺 💾", "⏰ 🚀 🚗 ✈️ 🏠 🎁 💡 🔑 🛠️ 💰"),
    "🍕" to rows("🍕 🍔 🍟 🌭 🌮 🍣 🍜 🍩 🍪 🎂", "🍎 🍌 🍓 🍉 🍒 🥑 🥕 🌽 🧀 🥚", "☕ 🍵 🥤 🍺 🍷 🥂 🍾 🧃 🥛 🍫"),
)
