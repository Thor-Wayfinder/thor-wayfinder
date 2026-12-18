package app.wayfinder.keyboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 1.3.2 (GitHub #45) — the last few things you copied, for the clipboard key (Wayfinder Keyboard) and
 * the Clipboard button of the Keyboard & mouse deck. Android only lets the active keyboard read the
 * clipboard, so the list is kept by Wayfinder Keyboard while it's your keyboard ([start] / [stop]).
 * In memory only — never saved, never sent; clips Android marks as sensitive (passwords) are skipped.
 */
object ClipHistory {
    /** 1.5.1 (kb): internal, the keyboard's clipboard page keeps a row for each ([KeyboardUi]'s KeyGrid). */
    internal const val MAX = 5
    /** Newest first. */
    val items = mutableStateListOf<String>()
    /** Wayfinder Keyboard is listening (it's the keyboard in use). */
    var listening by mutableStateOf(false)
        private set
    /** 1.5.1 (kb, device pass 2026-12-13): told on the main thread after the list changed ([read], [remove]): Wayfinder
     *  Keyboard's open clipboard page moves its light with it (KeyboardController.followClips; the service wires it). */
    var onChange: (() -> Unit)? = null

    private var cm: ClipboardManager? = null
    /** 1.5.1 (kb): a new copy (even of a text deleted from the list) comes back: the dismissed text is forgotten first. */
    private val listener = ClipboardManager.OnPrimaryClipChangedListener { dismissed = null; read() }
    /** 1.5.1 (kb, GitHub #160): the text X deleted from the list while it is still the system's clip: [read] doesn't put it
     *  back at the next key press. Wayfinder's list only: the system clipboard is never touched. */
    private var dismissed: String? = null

    fun start(context: Context) {
        if (cm != null) return
        cm = context.getSystemService(ClipboardManager::class.java)?.also { it.addPrimaryClipChangedListener(listener) }
        listening = cm != null
        read()
    }

    fun stop() {
        runCatching { cm?.removePrimaryClipChangedListener(listener) }
        cm = null; listening = false
        clear()   // not kept once Wayfinder Keyboard isn't the keyboard any more
    }

    private const val MAX_CHARS = 20_000
    private const val KEEP_MS = 60 * 60 * 1000L
    private val addedAt = HashMap<String, Long>()
    private fun clear() { items.clear(); addedAt.clear(); dismissed = null }

    /** 1.5.1 (kb, GitHub #160): X on the keyboard's clipboard page: [text] goes from Wayfinder's list (never from the system
     *  clipboard: that would change the user's system, and [read] would then empty the whole list). */
    fun remove(text: String) {
        val before = items.toList()
        items.remove(text); addedAt.remove(text)
        // 1.5.1 (kb, review): only the system's clip itself needs keeping out ([read] reads nothing else). An older text
        // deleted after it must not take its place, or the newest text deleted first came back at the next key press
        val clip = runCatching { cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() }.getOrNull()
        if (clip == null) { if (dismissed == null) dismissed = text } else if (clip == text) dismissed = text
        if (items.toList() != before) onChange?.invoke()
    }
    /** Clips older than an hour go (Android clears its own clipboard after an hour too). */
    private fun expire() {
        val now = System.currentTimeMillis()
        items.filter { now - (addedAt[it] ?: now) > KEEP_MS }.forEach { items.remove(it); addedAt.remove(it) }
    }

    /** The clipboard now (also when the key is pressed: a copy made before the keyboard started). */
    fun read() {
        val m = cm ?: return
        val before = items.toList()
        try { readFrom(m) } finally { if (items.toList() != before) onChange?.invoke() }   // 1.5.1 (kb): the open page's light
    }

    private fun readFrom(m: ClipboardManager) {
        runCatching {
            expire()
            // the system clipboard emptied (cleared by the user or by Android after an hour): the list goes too
            val clip = m.primaryClip ?: run { clear(); return }
            if (clip.itemCount == 0) { clear(); return }
            val sensitive = clip.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true
            if (sensitive) return
            // text only, never a file / URI (reading one could block), and capped
            val item = clip.getItemAt(0)
            val text = (item.text ?: item.htmlText?.let { android.text.Html.fromHtml(it, android.text.Html.FROM_HTML_MODE_COMPACT) })
                ?.toString()?.takeIf { it.isNotBlank() && it.length <= MAX_CHARS } ?: return
            // 1.5.1 (kb): the pure rule ([ClipRules.added]): to the front, once, capped; a text X deleted stays out
            // 1.5.1 (device pass 2026-12-13): a copy, never the live list itself: the same clip read again gave back `items`,
            // and clear() below then emptied both (Android tells the keyboard twice per copy, so every copy wiped the list)
            val next = ClipRules.added(items.toList(), text, dismissed, MAX) ?: return
            addedAt[text] = System.currentTimeMillis()
            items.filter { it !in next }.forEach { addedAt.remove(it) }
            if (next != items.toList()) { items.clear(); items.addAll(next) }
        }
    }

    /** One line for a chip: newlines as spaces, long text cut. */
    fun preview(text: String, max: Int = 40): String {
        val one = text.replace(Regex("\\s+"), " ").trim()
        return if (one.length <= max) one else one.take(max - 1) + "…"
    }
}

/** 1.5.1 (kb, GitHub #160): the clipboard list's rule, pure (KeyboardQolTest). */
internal object ClipRules {
    /** [list] (newest first) with [text] copied: to the front, never twice, at most [max]. A text X deleted ([dismissed]) stays
     *  out until it is copied again. null = left out. */
    fun added(list: List<String>, text: String, dismissed: String?, max: Int): List<String>? {
        if (text == dismissed) return null
        if (list.firstOrNull() == text) return list.toList() // the same clip read again: no change (its hour starts again); a copy
        return (listOf(text) + list.filter { it != text }).take(max)
    }
}
