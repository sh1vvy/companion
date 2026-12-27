package com.sh1vvy.companion

import com.sh1vvy.companion.cards.CardPrefs
import com.sh1vvy.companion.cards.City
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The promises in README and HANDOFF, held in place: what the app may ask for, keep, move and log. */
class PrivacyTest {
    private fun source(path: String) = listOf(File(path), File("app/$path")).first { it.exists() }

    private fun xml(path: String) = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(source(path)).documentElement

    private fun Element.all(tag: String) = getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }
    private fun Element.android(name: String) = getAttributeNS("http://schemas.android.com/apk/res/android", name)

    @Test fun permissionsAreExactlyTheReviewedOnes() {
        // A new permission widens what the app can reach. Add it here only once shivvy has agreed to it.
        val asked = xml("src/main/AndroidManifest.xml").all("uses-permission").map { it.android("name").substringAfterLast('.') }
        assertEquals(
            sortedSetOf(
                "INTERNET", "READ_CALENDAR", "SET_ALARM", "RECORD_AUDIO", "CAMERA", "VIBRATE", "MODIFY_AUDIO_SETTINGS",
                "BLUETOOTH_ADVERTISE", "BLUETOOTH_CONNECT", "BLUETOOTH", "BLUETOOTH_ADMIN", "FOREGROUND_SERVICE",
                "FOREGROUND_SERVICE_CONNECTED_DEVICE", "CHANGE_NETWORK_STATE", "ACCESS_NETWORK_STATE",
                "POST_NOTIFICATIONS", "USE_FULL_SCREEN_INTENT", "REQUEST_INSTALL_PACKAGES",
            ),
            asked.toSortedSet(),
        )
    }

    @Test fun nothingIsBackedUpOrMovedToAnotherPhone() {
        val manifest = xml("src/main/AndroidManifest.xml")
        val app = manifest.all("application").single()
        assertEquals("false", app.android("allowBackup"))
        assertEquals("@xml/data_extraction_rules", app.android("dataExtractionRules"))
        val rules = xml("src/main/res/xml/data_extraction_rules.xml")
        val domains = setOf("root", "file", "database", "sharedpref", "external",
            "device_root", "device_file", "device_database", "device_sharedpref")
        for (section in listOf("cloud-backup", "device-transfer")) {
            val part = rules.all(section).single()
            assertTrue(part.all("include").isEmpty())
            assertEquals(section, domains, part.all("exclude").filter { it.getAttribute("path") == "." }
                .map { it.getAttribute("domain") }.toSet())
        }
        // Only the activity is reachable from other apps; its services and receiver stay private.
        for (tag in listOf("service", "receiver", "provider")) {
            for (part in manifest.all(tag)) assertEquals(part.android("name"), "false", part.android("exported"))
        }
    }

    @Test fun everythingThatWidensPrivacyStartsOff() {
        val defaults = CardPrefs()
        assertFalse(defaults.museJournal)
        assertFalse(defaults.ringAway)
        assertFalse(defaults.liveMusic)
        assertFalse(defaults.privateBriefs)
        assertFalse(defaults.proximity)
        assertFalse(defaults.motion)
        assertFalse(defaults.eveningPrompt)
        assertEquals(City.Contai, defaults.weatherCity)
    }

    @Test fun logsCarryClassNamesNeverThrowables() {
        // Log.w(TAG, "…", e) prints the exception's text, which can carry tokens or what was said.
        val withThrowable = Regex("""Log\.[vdiwe]\(\s*TAG\s*,\s*"(?:[^"\\]|\\.)*"\s*,""")
        val root = source("src/main/java")
        val offenders = root.walkTopDown().filter { it.extension == "kt" }
            .flatMap { file -> withThrowable.findAll(file.readText()).map { "${file.name}: ${it.value}" } }.toList()
        assertEquals(emptyList<String>(), offenders)
    }

    @Test fun logsInterpolateOnlyReviewedValues() {
        // Every value a log line can carry, reviewed: class names, Python function names, a recognizer error code,
        // a retry delay, a setup packet kind. Nothing heard, said, shown or kept, and no token.
        val reviewed = setOf(
            "it.javaClass.simpleName", "e.javaClass.simpleName", "name", "error", "next.inMs / 1000", "what",
        )
        val files = source("src/main/java").walkTopDown().filter { it.extension == "kt" }.toList()
        val logged = files.flatMap { file ->
            Regex("""Log\.[a-z]+\(\s*TAG\s*,\s*"((?:[^"\\]|\\.)*)"\s*\)""").findAll(file.readText()).map { file.name to it }
        }
        // Each Log call is a single string literal after TAG, so the templates below are all it can print.
        val calls = files.sumOf { Regex("""Log\.[a-z]+\(""").findAll(it.readText()).count() }
        assertEquals(calls, logged.size)
        val values = logged.flatMap { (file, call) ->
            Regex("""\$\{([^}]*)}|\$([A-Za-z_]\w*)""").findAll(call.groupValues[1])
                .map { file to (it.groupValues[1].ifEmpty { it.groupValues[2] }) }
        }
        assertEquals(emptyList<Pair<String, String>>(), values.filter { it.second !in reviewed })
        // Nothing else writes to logcat or stdout behind Log's back.
        val other = Regex("""\bprintln\(|\bprint\(|System\.(out|err)|printStackTrace\(|Timber\.""")
        assertEquals(emptyList<String>(), files.filter { other.containsMatchIn(it.readText()) }.map { it.name })
    }

    @Test fun pythonLogsCarryOnlyClassNamesAndStatusCodes() {
        // The SDK's own loggers are silenced in companion_link._quiet_logs; ours may add only these values.
        val python = source("src/main/python").listFiles { it: File -> it.extension == "py" }!!.toList()
        val call = Regex("""\blog\.\w+\(\s*"(?:[^"\\]|\\.)*"\s*((?:,[^\n]*)?)\)\s*$""", RegexOption.MULTILINE)
        val args = python.flatMap { file -> call.findAll(file.readText()).map { it.groupValues[1].removePrefix(",").trim() } }
            .filter { it.isNotEmpty() }
        val reviewed = setOf("type(exc).__name__", "exc.status", "args.exc_type.__name__", "unraisable.exc_type.__name__")
        assertEquals(emptyList<String>(), args.filter { it !in reviewed })
        val logCalls = python.sumOf { Regex("""\blog\.\w+\(""").findAll(it.readText()).count() }
        assertEquals(logCalls, call.findAll(python.joinToString("\n") { it.readText() }).count())
        assertEquals(emptyList<String>(), python.filter { Regex("""\bprint\(|sys\.std(out|err)|traceback""").containsMatchIn(it.readText()) }.map { it.name })
    }
}
