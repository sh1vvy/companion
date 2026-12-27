package com.sh1vvy.companion.cards

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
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
import com.sh1vvy.companion.R
import java.time.Instant
import java.time.LocalDate

internal fun JournalCard.fullOn(day: LocalDate) =
    id == JOURNAL_CARD && this.day == day && entries.size >= JOURNAL_PER_DAY

internal fun canSaveJournal(title: String, body: String, full: Boolean) =
    !full && title.length <= JOURNAL_TITLE_CHARS && body.length <= JOURNAL_BODY_CHARS &&
        '\n' !in title && journalEntry(title, body, Instant.EPOCH) != null

/**
 * A quiet page to write one entry on: a line for what happened, room beneath for more if wanted. True black with
 * two tonal Material 3 Expressive fields (extra-large corners, a primary edge while typing), Cancel outlined and
 * Save filled. Stateless; the draft lives with whoever shows it.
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
    val ready = remember(title, body, full) { canSaveJournal(title, body, full) }
    Box(
        modifier.fillMaxSize().background(Roles.Surface)
            // Swallows touches meant for the screen underneath.
            .pointerInput(Unit) { detectTapGestures(onPress = { onTouch() }) },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 600.dp).fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 28.dp),
        ) {
            val heading = @Composable { headingModifier: Modifier ->
                Column(headingModifier) {
                    BasicText(stringResource(R.string.card_journal), style = M3Type.LabelEmphasized)
                    BasicText(cardDate(day, locale), Modifier.padding(top = 2.dp), style = M3Type.TitleEmphasized)
                }
            }
            val buttons = @Composable {
                M3Button(stringResource(R.string.cancel), ButtonKind.Outlined, onClick = onCancel)
                M3Button(stringResource(R.string.journal_save), ButtonKind.Filled, enabled = ready) { if (ready) onSave() }
            }
            if (largeText()) {
                // Large text needs the whole width for the date; the buttons drop beneath it, Save at the end.
                heading(Modifier.padding(start = 8.dp))
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) { buttons() }
            } else {
                Row(
                    Modifier.padding(start = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    heading(Modifier.weight(1f))
                    buttons()
                }
            }
            Spacer(Modifier.height(24.dp))
            Field(
                title, { if (it.length <= JOURNAL_TITLE_CHARS && '\n' !in it) { onTitle(it); onTouch() } },
                stringResource(if (evening) R.string.journal_evening else R.string.journal_title_hint), M3Type.TitleMedium,
                single = true, shape = RoundedCornerShape(Shapes.ExtraLarge, Shapes.ExtraLarge, Shapes.Small, Shapes.Small),
            )
            Spacer(Modifier.height(4.dp))
            Field(
                body, { if (it.length <= JOURNAL_BODY_CHARS) { onBody(it); onTouch() } },
                stringResource(R.string.journal_body_hint), M3Type.Body, single = false,
                shape = RoundedCornerShape(Shapes.Small, Shapes.Small, Shapes.ExtraLarge, Shapes.ExtraLarge),
                modifier = Modifier.heightIn(min = 160.dp),
            )
            BasicText(
                stringResource(if (full) R.string.journal_full else R.string.journal_private),
                Modifier.padding(start = 8.dp, top = 16.dp), style = M3Type.Supporting,
            )
        }
    }
}

/**
 * A tonal field: the two fields join like connected list items, a 2dp primary edge shows the one being typed in,
 * the hint sits in a lower ink until something's written.
 */
@Composable
private fun Field(
    value: String, onValue: (String) -> Unit, hint: String, style: TextStyle, single: Boolean,
    shape: RoundedCornerShape, modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val edge by animateColorAsState(if (focused) Roles.Primary else Roles.SurfaceContainerHigh, Springs.defaultEffect(), label = "edge")
    BasicTextField(
        value, onValue,
        modifier.fillMaxWidth().semantics { contentDescription = hint }
            .onFocusChanged { focused = it.isFocused },
        textStyle = style,
        singleLine = single,
        cursorBrush = SolidColor(Roles.Cursor),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = if (single) ImeAction.Next else ImeAction.Default,
        ),
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().clip(shape).background(Roles.SurfaceContainerHigh).border(2.dp, edge, shape)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                if (value.isEmpty()) BasicText(hint, style = style.copy(color = Roles.OnSurfaceVariant))
                inner()
            }
        },
    )
}
