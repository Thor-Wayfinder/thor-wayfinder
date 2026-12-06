package app.wayfinder.keyboard

import java.io.InputStream

/**
 * 1.5-beta4 (batch 7, swipe typing, G1): one swipe typing word list,
 * assets/ime/wl_<lang>.txt (wl_<lang>.txt.gz in the repository: the Android build stores it unpacked, [SortedTable.readText]
 * reads either). Made by tools/wordlists/build_wordlists.py from FrequencyWords: the files keep their own licence (CC BY-SA
 * 4.0, assets/ime/WORDLISTS_NOTICE.txt), so they stay data files read at run time, never compiled into code.
 *
 * The file: "#" lines first ("#wl 1 <lang> <entries>", then the credit), then one word per line, lower case, the most used
 * first (the line order is the rank). A word may end with TAB and "o" = offensive (Block offensive words on: never
 * offered; off: only when a path matches it best, never as another word or a correction).
 *
 * Slurs are not in the files (since 2026-12-04: removed by the build, not flagged), so a glide over one gives the nearest
 * clean word. A line flagged "s" (the slur tier of the first beta4 builds) is still skipped, never read as a word, so an
 * older file can't hand one out. Packed as [SortedTable] is: the words in one String with an IntArray of offsets (a few
 * MB of heap for about 49,000 words, not 49,000 objects), a sorted IntArray for [rankOf]. Pure JVM.
 */
class WordList private constructor(
    /** The list's language ("en", "pt_br"), from its format line. */
    val lang: String,
    /** The number of entries the format line declares (every word line). */
    val declared: Int,
    private val text: String,
    private val starts: IntArray,              // rank → the word's first character in [text] (size + 1 entries)
    private val offensive: BooleanArray,       // rank → flagged "o"
    private val byWord: IntArray,              // the ranks, sorted by word (Java's String order)
    /** Word lines skipped (flagged "s": none in a current file). */
    val skipped: Int,
) {
    /** The words swipe may offer. */
    val size: Int get() = offensive.size

    /** The word of [rank] (0 = the most used). */
    fun word(rank: Int): String = text.substring(starts[rank], starts[rank + 1] - 1)

    /** [rank]'s word is flagged offensive: offered only on a best match, never as another word or a correction. */
    fun isOffensive(rank: Int): Boolean = offensive[rank]

    /** The rank of [word] (lower case, as the list has it), or -1 (not in the list). */
    fun rankOf(word: String): Int {
        var lo = 0; var hi = byWord.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = compare(byWord[mid], word)
            if (c == 0) return byWord[mid]
            if (c < 0) lo = mid + 1 else hi = mid - 1
        }
        return -1
    }

    /** Rank [r]'s word against [word], as String.compareTo, without a substring. */
    private fun compare(r: Int, word: String): Int {
        val s = starts[r]; val n = starts[r + 1] - 1 - s
        val m = minOf(n, word.length)
        for (k in 0 until m) {
            val d = text[s + k] - word[k]
            if (d != 0) return d
        }
        return n - word.length
    }

    companion object {
        /** The lists made (tools/wordlists/build_wordlists.py): the plain layouts that glide. Not uk (held: about 43 % of
         *  its source list is Russian), not ar / he (no glide), not ja / zh / ko (composed). */
        val LANGS: List<String> = listOf("en", "fr", "es", "pt_br", "de", "it", "sv", "fi", "no", "da", "pl", "tr", "ru", "el")

        /** The name in the APK (the build drops ".gz"); the repository's file is this + ".gz". */
        fun asset(lang: String): String = "wl_$lang.txt"

        /** The lists a layout glides with: Svenska / Suomi has two (sv, fi), Norsk the "no" list (Bokmål), none for a
         *  layout that doesn't glide or has no list yet (uk). */
        fun listsFor(layoutId: String): List<String> = when (layoutId) {
            "en_US" -> listOf("en")
            "fr_CA", "fr_FR" -> listOf("fr")
            "pt_BR" -> listOf("pt_br")
            "sv" -> listOf("sv", "fi")
            "nb" -> listOf("no")
            "es", "de", "it", "da", "pl", "tr", "ru", "el" -> listOf(layoutId)
            else -> emptyList()
        }

        /** A list from [input] (gzip'd or plain, [SortedTable.readText]); the stream is closed. */
        fun read(input: InputStream): WordList = parse(SortedTable.readText(input))

        /** A list from its text. Throws [IllegalArgumentException] when the format line is missing or not version 1. */
        fun parse(text: String): WordList {
            val head = Regex("^#wl 1 (\\S+) (\\d+)\n").find(text) ?: throw IllegalArgumentException("not a word list")
            val sb = StringBuilder(text.length)
            val starts = SortedTable.IntArrayList()
            val flags = ArrayList<Boolean>()
            var skipped = 0
            var at = 0
            while (at < text.length) {
                var end = text.indexOf('\n', at)
                if (end < 0) end = text.length
                if (end > at && text[at] != '#') {
                    val tab = text.indexOf('\t', at).let { if (it in at until end) it else end }
                    val w = text.substring(at, tab)
                    when (if (tab < end) text.substring(tab + 1, end) else "") {
                        "s" -> skipped++                                   // an older file's slur line: never a word
                        else -> {
                            starts.add(sb.length); sb.append(w).append('\n')
                            flags += tab < end && text[tab + 1] == 'o'
                        }
                    }
                }
                at = end + 1
            }
            starts.add(sb.length)
            val packed = sb.toString()
            val st = starts.toArray()
            val off = BooleanArray(flags.size) { flags[it] }
            val words = Array(off.size) { packed.substring(st[it], st[it + 1] - 1) }       // for the sort only
            val sorted = (0 until off.size).sortedWith { a, b -> words[a].compareTo(words[b]) }.toIntArray()
            return WordList(head.groupValues[1], head.groupValues[2].toInt(), packed, st, off, sorted, skipped)
        }
    }
}
