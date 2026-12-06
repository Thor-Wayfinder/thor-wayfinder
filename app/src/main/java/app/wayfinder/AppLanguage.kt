package app.wayfinder

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration

/**
 * 1.5-beta3 step K (F28): the language Wayfinder shows its words in. The one source of truth is Android's
 * per-app language (Android 13: LocaleManager, which Android's Settings › Apps › Wayfinder › Language also sets;
 * res/xml/locales_config.xml lists what ships). Before Android 13 there is none: the choice is the thor_settings key
 * [PREF] (new; backups carry thor_settings whole).
 *
 * Off by default: no language picked = English, whatever the Thor's own language (a Thor in Chinese stays English until
 * a language is picked: [LangRules.choose]). The translations are the PO files in assets/lang/, shipped in the APK and read
 * only when their language is picked or listed (nothing is downloaded). With none shipped, More › Language lists English.
 */
object AppLanguage {
    /** The translations' folder in the APK's assets. */
    const val DIR = "lang"
    /** Before Android 13 only: the language picked (a tag; absent = English). */
    const val PREF = "app_language"

    /** A language of the list: its tag ("en", "zh-Hans"), its own name, the share of the template it translates. */
    class Lang(val tag: String, val name: String, val share: Float) { val partial: Boolean get() = share < LangRules.FULL }

    @Volatile private var appCtx: Context? = null
    /** The tags of the translations shipped (file names; nothing parsed). */
    @Volatile var shipped: List<String> = emptyList()
        private set

    /** Once per process (AppSettings.init): the shipped list, the language picked, its catalogue; and Android's changes of it. */
    fun init(ctx: Context) {
        if (appCtx != null) return
        val a = ctx.applicationContext ?: ctx
        appCtx = a
        shipped = runCatching { a.assets.list(DIR)?.mapNotNull { LangRules.tagOf(it) }?.sorted() }.getOrNull() ?: emptyList()
        L10n.onChange = { app.wayfinder.ui.LangState.bump() }
        apply(a)
        // Android's Settings page can change it while Wayfinder runs: the change arrives as a configuration change
        runCatching {
            a.registerComponentCallbacks(object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) { apply(a) }
                @Deprecated("Deprecated in Java") override fun onLowMemory() {}
            })
        }
    }

    /** The app's own language list (Android's per-app language; empty = none picked). Never the device's languages. */
    fun appTags(ctx: Context): List<String> {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val l = runCatching { ctx.getSystemService(android.app.LocaleManager::class.java)?.applicationLocales }.getOrNull()
                ?: return emptyList()
            return (0 until l.size()).map { l[it].toLanguageTag() }
        }
        return listOfNotNull(prefs(ctx).getString(PREF, null))
    }

    /** The language picked now: [L10n.ENGLISH] or a shipped tag. */
    val current: String get() = L10n.language

    /** Loads the language [appTags] means (English: none). */
    fun apply(ctx: Context) {
        val tag = LangRules.choose(runCatching { appTags(ctx) }.getOrDefault(emptyList()), shipped)
        if (tag == null) { L10n.use(null); return }
        if (tag == L10n.language) return
        val t0 = android.os.SystemClock.elapsedRealtime()
        val po = read(ctx, tag)
        val cat = po?.let { Catalogue.of(tag, it) }
        L10n.use(cat)
        // 1.5-beta4 (D#128 F7): it runs on the main thread at every process start with a language picked; over the budget
        // it is a warning (a release build keeps it: no names, only the language, the count and the time)
        val ms = android.os.SystemClock.elapsedRealtime() - t0
        if (ms > LOAD_BUDGET_MS) android.util.Log.w(TAG, "language $tag: ${cat?.count ?: 0} entries loaded in $ms ms (budget $LOAD_BUDGET_MS)")
        else android.util.Log.i(TAG, "language $tag: ${cat?.count ?: 0} entries loaded in $ms ms")
    }

    private const val TAG = "WfLang"
    /** 1.5-beta4 (D#128 F7): what loading a language may take on the main thread before it moves to a background thread
     *  (measured on the Thor first). */
    const val LOAD_BUDGET_MS = 50L

    /** The list, made once (the APK's files don't change while it runs; More's row reads it at every redraw). */
    @Volatile private var listed: List<Lang>? = null

    /** English, then each shipped translation by its own name ("简体中文"); their names are never translated. */
    fun languages(ctx: Context): List<Lang> = listed ?: list(ctx).also { listed = it }

    private fun list(ctx: Context): List<Lang> {
        val out = arrayListOf(Lang(L10n.ENGLISH, L10n.ENGLISH_NAME, 1f))
        for (tag in shipped) {
            val po = read(ctx, tag) ?: continue
            val f = Po.parse(po)
            val all = f.entries.count { it.ctxt == null }
            val done = PoCheck.accepted(tag, f.entries).count { it.ctxt == null }
            // review of step K (privacy 4): the file's own name only when it passes [PoCheck.nameOk]
            out += Lang(tag, f.header["X-Language-Name"]?.takeIf { PoCheck.nameOk(it, f.entries.mapTo(HashSet()) { e -> e.id }) } ?: ownName(tag),
                if (all == 0) 0f else done.toFloat() / all)
        }
        L10n.keepNames(out.map { it.name })
        return out
    }

    /** [tag]'s name in itself (Android's locale data). */
    fun ownName(tag: String): String = java.util.Locale.forLanguageTag(tag).let { it.getDisplayName(it) }
        .replaceFirstChar { it.uppercase() }

    /** The user picks [tag] (More › Language): English clears the app's language (none picked), any other is set. */
    fun pick(ctx: Context, tag: String) {
        val english = tag == L10n.ENGLISH || tag !in shipped
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            runCatching {
                ctx.getSystemService(android.app.LocaleManager::class.java)?.applicationLocales =
                    if (english) android.os.LocaleList.getEmptyLocaleList() else android.os.LocaleList.forLanguageTags(tag)
            }
        } else prefs(ctx).edit().apply { if (english) remove(PREF) else putString(PREF, tag) }.apply()
        apply(ctx)
    }

    private fun read(ctx: Context, tag: String): String? = runCatching {
        ctx.assets.open("$DIR/$tag.po").use { String(it.readBytes(), Charsets.UTF_8) }
    }.getOrNull()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("thor_settings", Context.MODE_PRIVATE)
}
