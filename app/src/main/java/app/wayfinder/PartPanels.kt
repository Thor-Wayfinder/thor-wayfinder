package app.wayfinder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.wayfinder.ui.FieldLabel
import app.wayfinder.ui.FocusRole
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.GlassOption
import app.wayfinder.ui.WordSense
import app.wayfinder.ui.GlassSegmentedControl
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.ModalHeader
import app.wayfinder.ui.Radii
import app.wayfinder.ui.scrollFade

/*
 * 1.5-beta3 step G, phase 3 (mockup 7b): the row that opens a part's level 2 ("Stick
 * feel ›", "Its click (R3) ›", "Directions ›", "More feel ›", "Trigger feel ›"), and a controller's own part's panel (W8:
 * SL, SR, a Home given to the game), which used to be rows of Game settings › Its other buttons. Same stored values
 * ([PadRemap.withPart], [PadRemap.withPartFire]); the choices are the old rows' (keys, actions and macros on these parts
 * are not offered, as before).
 */

/** A row that opens a level of the panel: its name, what it is now, the chevron at the right edge (Game settings' rows look). */
@Composable
internal fun OpenRow(word: String, value: String, modifier: Modifier = Modifier, focus: FocusRequester? = null, onClick: () -> Unit) {
    val g = LocalGlass.current
    FocusableGlass(onClick = onClick, radius = Radii.Row, modifier = modifier.fillMaxWidth(), focusRequester = focus, role = FocusRole.OPEN) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(word, color = g.textPrimary, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text(value, Modifier.weight(1f), color = g.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            Text("›", color = g.textSecondary, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/**
 * W8: a controller's own part (SL, SR, a Home given to the game) in its own panel, like a button's. Level 1: what it becomes
 * (itself, another button, nothing; another of its parts when it was set so, kept) and how it fires (One press, Rapid, Stays
 * on). Level 2 ([page] PART_BUTTON): the button it becomes, the badges laid out as the button panel's. B goes back one level
 * ([back]); [putBack]: the header's Put back (Y, twice), the page's.
 */
@Composable
internal fun PartPopup(code: Int, name: String, look: PadLook, remap: PadRemap, page: PartPage?, first: FocusRequester,
                       save: (PadRemap) -> Unit, onPage: (PartPage) -> Unit, back: () -> Unit, close: () -> Unit,
                       putBack: @Composable () -> Unit) {
    val cur = remap.part(code)
    val choice = PartPanelRules.partChoice(cur)
    val btn = PartPanelRules.partButton(cur)
    val other = cur?.takeIf { choice == PartPanelRules.PartChoice.OTHER_PART }?.let { PadRemap.partWord(it, look) }
    if (page == PartPage.PART_BUTTON) {
        // ── level 2: the button it becomes ──
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalHeader(PartPanelRules.partPickTitle(name), back, closeLabel = "Back", leading = { Spacer(Modifier.width(0.dp)) }) { putBack() }
            val firstOn = btn ?: PartPanelRules.partBadges().flatten().first().first
            val scroll = rememberScrollState()
            Column(Modifier.scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in PartPanelRules.partBadges()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((b, span) in ButtonPanelRules.badgeSlots(row)) {
                        if (b == null) Spacer(Modifier.weight(span.toFloat()))
                        // 1.5-beta4 (D#128 P4): TalkBack says the button's name as printed
                        else WordSense(L10n.NAME) { GlassOption(b.label(look), b == btn, { save(remap.withPart(code, PadRemap.outCode(b))) },
                            Modifier.weight(span.toFloat()), tight = true, focusRequester = if (b == firstOn) first else null,
                            picture = { BadgePicture(b, look, b == btn) }, showText = false) }
                    }
                }
            }
        }
        return
    }
    // ── level 1: the part's panel ──
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val now = when (choice) {
            PartPanelRules.PartChoice.ITSELF -> "itself"
            PartPanelRules.PartChoice.NOTHING -> "nothing"
            PartPanelRules.PartChoice.BUTTON -> btn!!.spoken(look)
            PartPanelRules.PartChoice.OTHER_PART -> other!!
        } + (remap.partFire(code)?.let { " · ${it.word}" } ?: "")
        ModalHeader(PartPanelRules.partTitle(name), close, status = "Now: $now", leading = { Spacer(Modifier.width(0.dp)) }) { putBack() }
        val choices = listOfNotNull(PartPanelRules.PartChoice.ITSELF, PartPanelRules.PartChoice.BUTTON, PartPanelRules.PartChoice.NOTHING,
            PartPanelRules.PartChoice.OTHER_PART.takeIf { other != null })
        GlassSegmentedControl(choices.map { when (it) {
            PartPanelRules.PartChoice.ITSELF -> "Itself"
            PartPanelRules.PartChoice.BUTTON -> PartPage.PART_BUTTON.word
            PartPanelRules.PartChoice.NOTHING -> "Nothing"
            PartPanelRules.PartChoice.OTHER_PART -> other!!
        } }, choices.indexOf(choice), Modifier.fillMaxWidth(), collapse = false, focusRequester = first,
            captions = choices.map { if (it == PartPanelRules.PartChoice.BUTTON) (btn?.spoken(look) ?: "pick one") + " ›" else null },
            pictures = picturesOf(choices.size) { i, s -> PartChoicePicture(choices[i], name, s) }) { i ->
            when (choices[i]) {
                PartPanelRules.PartChoice.ITSELF -> save(remap.withPart(code, null))
                PartPanelRules.PartChoice.BUTTON -> onPage(PartPage.PART_BUTTON)
                PartPanelRules.PartChoice.NOTHING -> save(remap.withPart(code, 0xffff))
                PartPanelRules.PartChoice.OTHER_PART -> {}
            }
        }
        FieldLabel("How it fires")                                       // b3zb (gc_words 1.7): as the button panel
        val fires = PartPanelRules.PART_FIRES
        GlassSegmentedControl(fires.map { it.label }, PartPanelRules.partFireIndex(remap.partFire(code)), Modifier.fillMaxWidth(),
            collapse = false, pictures = picturesOf(fires.size) { i, s -> FirePicture(fires[i], s) }) { n ->
            save(remap.withPartFire(code, n.takeIf { it > 0 }))
        }
    }
}
