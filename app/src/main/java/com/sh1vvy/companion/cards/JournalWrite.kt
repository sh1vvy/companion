package com.sh1vvy.companion.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sh1vvy.companion.InstrumentSans
import com.sh1vvy.companion.R
import java.time.Instant
import java.time.LocalDate

internal fun JournalCard.fullOn(day: LocalDate) =
    id == JOURNAL_CARD && this.day == day && entries.size >= JOURNAL_PER_DAY

internal fun canSaveJournal(title: String, body: String, full: Boolean) =
    !full && title.length <= JOURNAL_TITLE_CHARS && body.length <= JOURNAL_BODY_CHARS &&
        '\n' !in title && journalEntry(title, body, Instant.EPOCH) != null

/**
 * A quiet page to write one entry on: a line for what happened, room beneath for more if wanted. Black, warm
 * ink, nothing else. Stateless; the draft lives with whoever shows it.
 *
 * @param evening opened from the evening question, so the first line asks it
 * @param onTouch any touch or keystroke, so the page stays open while used
 */
@Composable
fun JournalWrite(
    day: LocalDate,
    title: String,
    body: String,
    evening: Boolean,
    onTitle: (String) -> Unit,
    onBody: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    onTouch: () -> Unit = {},
    full: Boolean = false,
) {
    val locale = LocalConfiguration.current.locales[0]
    val ready = androidx.compose.runtime.remember(title, body, full) { canSaveJournal(title, body, full) }
    Box(
        modifier.fillMaxSize().background(Color.Black)
            // Swallows touches meant for the screen underneath.
            .pointerInput(Unit) { detectTapGestures(onPress = { onTouch() }) },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 32.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    BasicText(stringResource(R.string.card_journal), style = Kicker)
                    BasicText(cardDate(day, locale), Modifier.padding(top = 2.dp), style = Title)
                }
                Button(stringResource(R.string.cancel), filled = false, onClick = onCancel)
                Button(stringResource(R.string.journal_save), filled = ready, enabled = ready) { if (ready) onSave() }
            }
            Spacer(Modifier.height(26.dp))
            Field(
                title, { if (it.length <= JOURNAL_TITLE_CHARS && '\n' !in it) { onTitle(it); onTouch() } },
                stringResource(if (evening) R.string.journal_evening else R.string.journal_title_hint), Line,
                single = true,
            )
            Spacer(Modifier.height(18.dp))
            Field(
                body, { if (it.length <= JOURNAL_BODY_CHARS) { onBody(it); onTouch() } },
                stringResource(R.string.journal_body_hint), Note, single = false,
                modifier = Modifier.heightIn(min = 140.dp),
            )
            BasicText(stringResource(if (full) R.string.journal_full else R.string.journal_private), Modifier.padding(top = 22.dp), style = Small)
        }
    }
}

/** Words on ruled paper: a faint line under the text, the hint in a lower ink until something's written. */
@Composable
private fun Field(
    value: String, onValue: (String) -> Unit, hint: String, style: TextStyle, single: Boolean, modifier: Modifier = Modifier,
) {
    BasicTextField(
        value, onValue,
        modifier.fillMaxWidth().semantics { contentDescription = hint }
            .drawBehind { drawRect(Rule, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
            .padding(bottom = 12.dp),
        textStyle = style,
        singleLine = single,
        cursorBrush = SolidColor(Cursor),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = if (single) ImeAction.Next else ImeAction.Default,
        ),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) BasicText(hint, style = style.copy(color = Hint))
                inner()
            }
        },
    )
}

@Composable
private fun Button(text: String, filled: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp)
            .background(if (filled) Chosen else Color.Black, RoundedCornerShape(50))
            .border(1.dp, if (filled) Chosen else Border, RoundedCornerShape(50))
            .pressable(null, enabled, onClick).padding(horizontal = 20.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) { BasicText(text, style = Small.copy(fontSize = 15.sp, color = if (filled) ChosenInk else Light)) }
}

private val Kicker = TextStyle(color = Gold, fontFamily = InstrumentSans, fontSize = 15.sp, lineHeight = 20.sp)
private val Title = TextStyle(color = Light, fontFamily = InstrumentSans, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.03).em)
private val Line = TextStyle(color = Light, fontFamily = InstrumentSans, fontSize = 22.sp, lineHeight = 30.sp)
private val Note = TextStyle(color = Light, fontFamily = InstrumentSans, fontSize = 18.sp, lineHeight = 27.sp)
private val Small = TextStyle(color = Low, fontFamily = InstrumentSans, fontSize = 14.sp, lineHeight = 20.sp)
private val Hint = Color(0xFF6E6254)
private val Rule = Color(0xFF332A22)
private val Border = Color(0xFF413930)
private val Cursor = Color(0xFFFFB35C)
private val Chosen = Color(0xFFEDBF88)
private val ChosenInk = Color(0xFF1A120A)
