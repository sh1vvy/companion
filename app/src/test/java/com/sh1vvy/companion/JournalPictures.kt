package com.sh1vvy.companion

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.NightMode
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.cards.Card
import com.sh1vvy.companion.cards.CardDeckView
import com.sh1vvy.companion.cards.CardKind
import com.sh1vvy.companion.cards.CardPrefs
import com.sh1vvy.companion.cards.CardStage
import com.sh1vvy.companion.cards.Customize
import com.sh1vvy.companion.cards.JOURNAL_BODY_CHARS
import com.sh1vvy.companion.cards.JOURNAL_CARD
import com.sh1vvy.companion.cards.JOURNAL_PER_DAY
import com.sh1vvy.companion.cards.JOURNAL_TITLE_CHARS
import com.sh1vvy.companion.cards.JournalCard
import com.sh1vvy.companion.cards.JournalWrite
import com.sh1vvy.companion.cards.MUSE_SLOT
import com.sh1vvy.companion.cards.TodayCard
import com.sh1vvy.companion.cards.fullOn
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.face.talking
import com.sh1vvy.companion.standby.CARD_NIGHT_INK
import com.sh1vvy.companion.standby.CallStrip
import com.sh1vvy.companion.standby.StandbyLayout
import com.sh1vvy.companion.standby.lightAngleAt
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The journal at the OnePlus 7's size, upright and docked: `./gradlew :app:recordPaparazziDebug`. Made-up entries. */
class JournalPictures {
    private val onePlus7 = DeviceConfig(
        screenWidth = 1080, screenHeight = 2340, xdpi = 402, ydpi = 402, density = Density(420),
        softButtons = false,
    )
    private val docked = onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE)

    @get:Rule val paparazzi = Paparazzi(deviceConfig = onePlus7, theme = "android:Theme.Material.NoActionBar")

    private val zone = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2026, 12, 27)
    private val afternoon = ZonedDateTime.of(day, LocalTime.of(16, 40), zone)
    private val evening = ZonedDateTime.of(day, LocalTime.of(22, 4), zone)

    private val page = JournalCard(
        JOURNAL_CARD, day,
        listOf(
            JournalCard.Line(LocalTime.of(7, 15), "Up before the alarm, felt good"),
            JournalCard.Line(LocalTime.of(11, 2), "Bus was late again", "Missed the 9:10 and waited forty minutes at the stand"),
            JournalCard.Line(LocalTime.of(15, 48), "Form kept losing what I typed", "Third time this week. Saving a copy first now."),
        ),
    )
    private val fuller = page.copy(entries = listOf(JournalCard.Line(LocalTime.of(6, 5), "Tea on the roof")) + page.entries)
    private val longTitle = "Paper boats in the model harbour ".repeat(3).take(JOURNAL_TITLE_CHARS)
    private val longBody = "The blue boat sailed past the lighthouse and around the island. ".repeat(16).take(JOURNAL_BODY_CHARS)
    private val fullPage = page.copy(entries = List(JOURNAL_PER_DAY) { i ->
        JournalCard.Line(LocalTime.of(8, 0).plusMinutes(i * 10L), "Model boat number ${i + 1}")
    })
    private val empty = JournalCard(JOURNAL_CARD, day, emptyList())
    private val today = TodayCard("t", day, listOf(TodayCard.Event(LocalTime.of(10, 0), "Portfolio review")))

    private fun card(
        name: String, card: JournalCard, at: ZonedDateTime = afternoon, places: List<Card> = listOf(today, card),
        drift: Offset = Offset.Zero, night: Boolean = false,
    ) =
        paparazzi.snapshot(name) {
            StandbyLayout(
                time = clock(at), line = "Sunday, 27 December", faceLabel = "", lightAngle = lightAngleAt(at.toLocalTime()),
                pose = { if (night) poseAt(5.2, wake = 1f, sleep = 1f) else FacePose() },
                drift = { drift }, ink = { if (night) 0.64f else 0.82f },
                cards = CardStage({ 1f }) { unit ->
                    CardDeckView(places, card, at, 0L, false, unit, reveal = { 1f }, ink = { if (night) CARD_NIGHT_INK else 0.92f })
                },
            )
        }

    private fun clock(at: ZonedDateTime) = "${(at.hour + 11) % 12 + 1}:%02d".format(at.minute)

    @Test fun journal() = card("journal", page)
    @Test fun journalAtNight() = card("journalAtNight", page, at = evening.plusHours(1), night = true)
    @Test fun journalEmpty() = card("journalEmpty", empty)
    @Test fun journalFuller() = card("journalFuller", fuller)
    @Test fun journalEvening() = card("journalEvening", empty.copy(evening = true), at = evening)
    @Test fun journalEveningWritten() = card("journalEveningWritten", page.copy(evening = true), at = evening)
    @Test fun journalCorner() = card("journalCorner", page, drift = Offset(1f, 1f))

    @Test fun journalDocked() {
        paparazzi.unsafeUpdateConfig(docked)
        card("journalDocked", page)
    }

    @Test fun journalDockedEvening() {
        paparazzi.unsafeUpdateConfig(docked)
        card("journalDockedEvening", empty.copy(evening = true), at = evening)
    }

    @Test fun journalDockedAtNight() {
        paparazzi.unsafeUpdateConfig(docked)
        card("journalDockedAtNight", page, at = evening.plusHours(1), night = true)
    }

    @Test fun journalLimits() {
        val longPage = page.copy(entries = page.entries.map { it.copy(title = longTitle, body = longBody) })
        for ((orientation, device) in listOf("Portrait" to onePlus7, "Landscape" to docked)) {
            paparazzi.unsafeUpdateConfig(device)
            card("fullDay$orientation", fullPage)
            val fullEvening = fullPage.copy(evening = true, entries = fullPage.entries.map { it.copy(title = longTitle, body = longBody) })
            card("fullEvening$orientation", fullEvening, at = evening)
            checkSave("fullWriter$orientation", "Model harbour", "", disabled = true, full = fullPage.fullOn(day))

            paparazzi.unsafeUpdateConfig(device.copy(fontScale = 2f))
            card("longCard$orientation", longPage)
            card("longNightCard$orientation", longPage, at = evening.plusHours(1), night = true)
            checkSave("longWriter$orientation", longTitle, longBody, disabled = false)

            // JournalWrite has no wind-down variant. Check the same draft with Android night resources.
            paparazzi.unsafeUpdateConfig(device.copy(nightMode = NightMode.NIGHT))
            filledDraft("nightWriter$orientation")
        }
    }

    /** Muse's copy, in a call, shows only what it just added. */
    @Test fun journalAddedInCall() = paparazzi.snapshot("journalAddedInCall") {
        val added = JournalCard(MUSE_SLOT, day, listOf(JournalCard.Line(LocalTime.of(16, 40), "Printer jammed before the interview")))
        StandbyLayout(
            call = CallStrip("2:05") {},
            time = "4:40", line = "Speaking", keepLine = true, faceLabel = "", lightAngle = lightAngleAt(afternoon.toLocalTime()),
            pose = { FacePose().talking(0.4, 0f, 0f, 1f, 0.6f) },
            drift = { Offset(1f, 1f) }, ink = { 0.6f }, lineInk = { 0.85f },
            cards = CardStage({ 1f }) { unit ->
                CardDeckView(listOf(added), added, afternoon, 0L, false, unit, reveal = { 1f }, ink = { 0.92f })
            },
        )
    }

    @Test fun write() = checkSave("write", "", "", disabled = true)

    @Test fun writeFilled() = filledDraft("writeFilled")

    @Test fun writeFullDay() = checkSave("writeFullDay", "A", "", disabled = true, full = true)

    @Test fun writeDockedEmpty() {
        paparazzi.unsafeUpdateConfig(docked)
        checkSave("writeDockedEmpty", "", "", disabled = true)
    }

    @Test fun writeDockedFilled() {
        paparazzi.unsafeUpdateConfig(docked)
        filledDraft("writeDockedFilled")
    }

    private fun filledDraft(name: String) = checkSave(
        name, "Form kept losing what I typed", "Third time this week. Saving a copy first now.",
        disabled = false,
    )

    private fun checkSave(name: String, title: String, body: String, disabled: Boolean, full: Boolean = false) {
        var saveDisabled: Boolean? = null
        paparazzi.snapshot(name) {
            val owner = (LocalView.current as RootForTest).semanticsOwner
            val save = stringResource(R.string.journal_save)
            JournalWrite(
                day, title, body, evening = false, full = full, onTitle = {}, onBody = {}, onSave = {}, onCancel = {},
                modifier = Modifier.onGloballyPositioned {
                    val button = owner.getAllSemanticsNodes(mergingEnabled = true).single {
                        it.config.getOrNull(SemanticsProperties.Role) == Role.Button &&
                            it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == save } == true
                    }
                    saveDisabled = SemanticsProperties.Disabled in button.config
                },
            )
        }
        assertEquals(disabled, saveDisabled)
    }

    @Test fun writeEvening() = paparazzi.snapshot("writeEvening") {
        JournalWrite(day, "", "", evening = true, onTitle = {}, onBody = {}, onSave = {}, onCancel = {})
    }

    @Test fun writeDocked() {
        paparazzi.unsafeUpdateConfig(docked)
        paparazzi.snapshot("writeDocked") {
            JournalWrite(day, "Bus was late again", "", evening = false, onTitle = {}, onBody = {}, onSave = {}, onCancel = {})
        }
    }

    /** Customize is taller than the phone; a tall screen shows the journal's switches at the end, both off. */
    @Test fun customizeJournal() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(screenHeight = 4600))
        paparazzi.snapshot("customizeJournal") {
            Customize(CardPrefs(shown = CardKind.entries.toSet()), h24 = false, onChange = {}, onDone = {})
        }
    }
}
