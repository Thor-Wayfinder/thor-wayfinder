package app.wayfinder.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em

/**
 * 1.5.1 (panel polish B2): a reading is ONE text, made from its whole catalogue template ("{1} %",
 * "{1} W", "{1} GB", "{1} FPS", "{1} h {2} min", "{1}°"): each language's spacing comes from its translation. A number role
 * draws it as one styled string: the number runs (digits, the decimal mark, + and the minus) and "°" at the role's size in
 * the reading's colour; the unit runs (letters, %, /, and the spaces beside them) smaller, in textSecondary. "°" is never a
 * unit: a 12 sp degree on a 28 sp baseline read as a stray dot ("58·"). The VALUE role keeps its units at full size.
 */
internal object UnitRuns {
    /** The unit runs of [s] (pure; UnitRunsTest). A space belongs to a unit run when a unit character follows it ("64 %"),
     *  or one is before it and no number follows; else to the number ("1 234"). 1.5.1 (panel polish round 2, A2): the space
     *  between a unit and the NEXT number is the number's, at full size ("1 h 23 min" read "1 h23 min", the "h" a subscript). */
    fun of(s: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var start = -1
        for (i in s.indices) {
            val c = s[i]
            val unit = when {
                isNumber(c) -> false
                c.isWhitespace() -> nextSolid(s, i) == 2 || (prevSolid(s, i) == 2 && nextSolid(s, i) != 1)
                else -> true
            }
            if (unit && start < 0) start = i
            if (!unit && start >= 0) { out += start until i; start = -1 }
        }
        if (start >= 0) out += start until s.length
        return out
    }

    /** A number's character: a digit, the decimal mark (. or ,), +, the minus (U+2212) or a hyphen used as one, "°". */
    fun isNumber(c: Char): Boolean = c.isDigit() || c == '.' || c == ',' || c == '+' || c == '−' || c == '-' || c == '°'

    private fun nextSolid(s: String, i: Int): Int {
        var j = i + 1
        while (j < s.length && s[j].isWhitespace()) j++
        return if (j >= s.length) 0 else if (isNumber(s[j])) 1 else 2
    }

    private fun prevSolid(s: String, i: Int): Int {
        var j = i - 1
        while (j >= 0 && s[j].isWhitespace()) j--
        return if (j < 0) 0 else if (isNumber(s[j])) 1 else 2
    }

    /** The unit's size, as a share of [role]'s: 12 sp beside the 28 sp hero (12 / 28), 14 sp beside the 36 sp large hero, 11 sp
     *  (the caption's) beside the 20 sp number, 12 sp beside the 16 sp value (1.5.1 panel polish round 2, A2: a right column's
     *  "9.6 W"; only where the caller passes a unit colour); 1 = units at full size (every other role). */
    fun em(role: TextRole): Float = when (role) {
        TextRole.HERO -> 12f / 28f
        TextRole.HERO_LARGE -> 14f / 36f
        TextRole.NUMBER -> 11f / 20f
        TextRole.VALUE -> 12f / 16f
        else -> 1f
    }

    /** Whether [role] draws its units small. */
    fun styles(role: TextRole): Boolean = em(role) < 1f
}

/** [s] for a [PanelText] of [role]: with [units] (a number role and a [unitColor]), its unit runs smaller in [unitColor]; else
 *  as it is. The one place the panel builds a styled string (PanelPiecesTest). */
internal fun unitText(s: String, role: TextRole, unitColor: Color, units: Boolean): AnnotatedString {
    if (!units || !unitColor.isSpecified) return AnnotatedString(s)
    val runs = UnitRuns.of(s)
    if (runs.isEmpty()) return AnnotatedString(s)
    val small = SpanStyle(fontSize = UnitRuns.em(role).em, color = unitColor, fontWeight = FontWeight.Medium)
    return AnnotatedString(s, spanStyles = runs.map { AnnotatedString.Range(small, it.first, it.last + 1) })
}
