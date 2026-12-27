package com.sh1vvy.companion.clocks

import java.util.Locale

/**
 * The clock gallery: each face has a name you can say ("dot clock", "tall clock"). The names live here, in code,
 * so a spoken request can be matched without Muse learning a new command: [find] turns whatever was heard into a
 * face, and nothing outside the phone is told which face is up.
 *
 * Choosing a face is a standby preference, off by default: with none chosen, standby keeps the Hearth clock.
 *
 * @param id stored in preferences; never rename one, or the choice is forgotten
 * @param label its name in Customize, a proper name like the Hearth clock
 * @param spoken every way of asking for it, lower case, most natural first
 */
enum class ClockFace(val id: String, val label: String, val spoken: List<String>) {
    /** The avatar is the colon. shivvy's favourite. */
    Dot("dot", "Dot", listOf("dot clock", "dot", "colon clock")),
    /** Condensed heavy numerals filling the frame, square colon dots, superscript PM. */
    Tall("tall", "Tall", listOf("tall clock", "tall", "big clock", "large clock")),
    /** The time, spelled: hour heavy, minute light. */
    Word("word", "Word", listOf("word clock", "word", "words clock", "text clock")),
    /** Huge digits on the left, a quiet rail of weather and what's next on the right. */
    StandBy("standby", "StandBy", listOf("standby clock", "standby", "stand by clock", "stand by", "rail clock")),
    /** An analog dial shaped like the cloud, square hands, one red pivot. */
    Blob("blob", "Blob", listOf("blob clock", "blob", "analog clock", "analogue clock", "cloud clock")),
    /** Dim violet on black, thin numerals, no accent. */
    Night("night", "Night", listOf("night clock", "night", "dim clock", "sleep clock")),
    ;

    /** What it's called on screen and when read aloud. */
    val title: String get() = spoken.first().replaceFirstChar { it.titlecase(Locale.ROOT) }

    companion object {
        fun fromId(id: String?): ClockFace? = entries.firstOrNull { it.id == id }

        /**
         * The face asked for in [heard], or null. Tolerates "the", "a", "show", "switch to", "clock face", punctuation
         * and case, so "Muse, switch to the tall clock." finds [Tall]. The longest matching name wins, so "night clock"
         * never reads as something shorter inside it.
         */
        fun find(heard: String): ClockFace? {
            val words = heard.lowercase(Locale.ROOT).replace(Regex("[^a-z ]"), " ")
                .replace("clock face", "clock").replace("standby", "stand by")
                .split(' ').filter { it.isNotBlank() }.joinToString(" ", " ", " ")
            return entries.flatMap { face -> face.spoken.map { it.replace("standby", "stand by") to face } }
                .filter { (name, _) -> words.contains(" $name ") }
                .maxByOrNull { (name, _) -> name.length }?.second
        }
    }
}

/** The order faces are offered in Customize: the favourite first. */
val ClockGallery: List<ClockFace> = ClockFace.entries.toList()
