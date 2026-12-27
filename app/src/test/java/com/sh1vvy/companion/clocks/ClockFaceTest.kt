package com.sh1vvy.companion.clocks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class ClockFaceTest {
    @Test fun galleryHasTheSixApprovedFacesWithTheFavouriteFirst() {
        assertEquals(
            listOf(ClockFace.Dot, ClockFace.Tall, ClockFace.Word, ClockFace.StandBy, ClockFace.Blob, ClockFace.Night),
            ClockGallery,
        )
        assertEquals(listOf("dot", "tall", "word", "standby", "blob", "night"), ClockGallery.map { it.id })
    }

    @Test fun idsAndSpokenNamesAreUniqueSoEveryRequestHasOneAnswer() {
        assertEquals(ClockFace.entries.size, ClockFace.entries.map { it.id }.toSet().size)
        val names = ClockFace.entries.flatMap { it.spoken }
        assertEquals(names.size, names.toSet().size)
        ClockFace.entries.forEach { face ->
            assertTrue(face.spoken.first().endsWith(" clock"))
            assertEquals(face, ClockFace.fromId(face.id))
            face.spoken.forEach { assertEquals(it, face, ClockFace.find(it)) }
        }
    }

    @Test fun findsTheFaceInNaturalRequests() {
        assertEquals(ClockFace.Tall, ClockFace.find("Muse, switch to the tall clock."))
        assertEquals(ClockFace.Dot, ClockFace.find("show me the DOT clock face please"))
        assertEquals(ClockFace.StandBy, ClockFace.find("stand-by clock"))
        assertEquals(ClockFace.StandBy, ClockFace.find("Standby clock"))
        assertEquals(ClockFace.Blob, ClockFace.find("the analogue one, the blob clock"))
        assertEquals(ClockFace.Night, ClockFace.find("night clock"))
        assertEquals(ClockFace.Word, ClockFace.find("word clock!"))
    }

    @Test fun ignoresRequestsThatNameNoFace() {
        assertNull(ClockFace.find("what's the weather"))
        assertNull(ClockFace.find(""))
        assertNull(ClockFace.find("tallish clocks"))
        assertNull(ClockFace.fromId(null))
        assertNull(ClockFace.fromId("hearth"))
    }

    @Test fun momentFormatsBothDials() {
        val pm = ClockMoment(LocalTime.of(16, 27), h24 = false, day = "Sat", date = "27 Dec")
        assertEquals("4", pm.hour)
        assertEquals("27", pm.minute)
        assertEquals("PM", pm.meridiem)
        assertEquals("4:27", pm.digits)
        val midnight = pm.copy(time = LocalTime.of(0, 5))
        assertEquals("12:05", midnight.digits)
        assertEquals("AM", midnight.meridiem)
        val h24 = pm.copy(time = LocalTime.of(9, 4), h24 = true)
        assertEquals("09:04", h24.digits)
        assertNull(h24.meridiem)
    }

    @Test fun spellsTheTimeTheWayItIsSaid() {
        assertEquals("eleven" to "fourteen", spelled(LocalTime.of(11, 14)))
        assertEquals("four" to "twenty-seven", spelled(LocalTime.of(16, 27)))
        assertEquals("twelve" to "o’clock", spelled(LocalTime.of(0, 0)))
        assertEquals("nine" to "oh five", spelled(LocalTime.of(21, 5)))
        assertEquals("one" to "forty", spelled(LocalTime.of(13, 40)))
        assertEquals("twelve" to "fifty-nine", spelled(LocalTime.of(12, 59)))
        // Every minute of the day has words.
        for (m in 0 until 24 * 60) {
            val (h, mm) = spelled(LocalTime.of(m / 60, m % 60))
            assertTrue(h.isNotBlank() && mm.isNotBlank())
        }
    }

    @Test fun rotationRestsOnTheClockAndNeverLosesIt() {
        // Nothing to say: the clock stays full screen.
        assertEquals(Rotation.Clock to ROTATION_CLOCK_S, rotationAt(1_000_000L, hasWords = false))
        val cycle = (ROTATION_CLOCK_S + ROTATION_WORDS_S).toLong()
        val start = cycle * 1000
        assertEquals(Rotation.Clock to ROTATION_CLOCK_S, rotationAt(start, true))
        assertEquals(Rotation.Clock to 1, rotationAt(start + ROTATION_CLOCK_S - 1, true))
        assertEquals(Rotation.Words to ROTATION_WORDS_S, rotationAt(start + ROTATION_CLOCK_S, true))
        assertEquals(Rotation.Words to 1, rotationAt(start + cycle - 1, true))
        assertEquals(Rotation.Clock to ROTATION_CLOCK_S, rotationAt(start + cycle, true))
        // Words are the short part: the clock is full screen most of the time.
        val wordsShare = (0 until cycle).count { rotationAt(start + it, true).first == Rotation.Words }
        assertEquals(ROTATION_WORDS_S, wordsShare)
        assertTrue(ROTATION_WORDS_S * 4 < ROTATION_CLOCK_S)
        // Before 1970 still works.
        assertEquals(Rotation.Words, rotationAt(-1, true).first)
    }
}
