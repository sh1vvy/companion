package com.sh1vvy.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** Format-arg safety, XML escaping, and reference hygiene for strings.xml. */
class StringsTest {
    private fun source(path: String) = listOf(File(path), File("app/$path")).first { it.exists() }

    private fun stringsXml() = DocumentBuilderFactory.newInstance()
        .newDocumentBuilder().parse(source("src/main/res/values/strings.xml")).documentElement

    private fun Element.children(tag: String) =
        getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }

    private val placeholder = Regex("""%(?:(\d+)\$)?([a-zA-Z%])""")

    private fun parsePlaceholders(name: String, raw: String): Map<Int, Char> {
        // Every '%' must be either '%%' or an explicit positional specifier like %1$s / %2$d.
        var i = 0
        val found = linkedMapOf<Int, Char>()
        while (i < raw.length) {
            if (raw[i] == '%') {
                val match = placeholder.matchAt(raw, i)
                    ?: throw AssertionError("$name: invalid '%' sequence at index $i in \"$raw\"")
                val pos = match.groupValues[1]
                val conv = match.groupValues[2].single()
                if (conv == '%') {
                    assertTrue("$name: escaped percent must not carry position", pos.isEmpty())
                } else {
                    assertTrue("$name: specifier '${match.value}' must be positional (e.g. %1\$$conv)", pos.isNotEmpty())
                    val index = pos.toInt()
                    val previous = found.putIfAbsent(index, conv)
                    if (previous != null) assertEquals("$name: conflicting types for arg $index", previous, conv)
                }
                i = match.range.last + 1
            } else {
                i++
            }
        }
        if (found.isNotEmpty()) {
            assertEquals("$name: placeholder indices must be 1..${found.size}", (1..found.size).toSet(), found.keys)
        }
        return found
    }

    private fun sampleFormat(name: String, raw: String, args: Map<Int, Char>) {
        if (args.isEmpty()) return
        val unescaped = raw.replace("\\'", "'").replace("\\\"", "\"")
        val values: Array<Any> = (1..args.size).map<Int, Any> { idx ->
            when (val conv = args.getValue(idx)) {
                's' -> "sample"
                'd' -> 42
                'f' -> 1.5
                else -> throw AssertionError("$name: unexpected format conversion '%$idx\$$conv'")
            }
        }.toTypedArray()
        String.format(Locale.ROOT, unescaped, *values)
    }

    @Test fun formatSpecifiersArePositionalAndValid() {
        val root = stringsXml()
        for (elem in root.children("string")) {
            val name = elem.getAttribute("name")
            val text = elem.textContent
            val args = parsePlaceholders("string/$name", text)
            sampleFormat("string/$name", text, args)
        }
        for (plural in root.children("plurals")) {
            val name = plural.getAttribute("name")
            val items = plural.children("item")
            assertTrue("plurals/$name must have at least one item", items.isNotEmpty())
            val expected = parsePlaceholders("plurals/$name[${items.first().getAttribute("quantity")}]", items.first().textContent)
            for (item in items) {
                val label = "plurals/$name[${item.getAttribute("quantity")}]"
                val args = parsePlaceholders(label, item.textContent)
                assertEquals("$label: plural items must have matching placeholders", expected, args)
                sampleFormat(label, item.textContent, args)
            }
        }
    }

    @Test fun unescapedAsciiApostrophesAreRejected() {
        val root = stringsXml()
        val unescapedQuote = Regex("""(?<!\\)'""")
        for (elem in root.children("string") + root.children("plurals").flatMap { it.children("item") }) {
            val text = elem.textContent
            assertTrue(
                "Unescaped ASCII apostrophe in '${elem.getAttribute("name") ?: elem.getAttribute("quantity")}': $text",
                unescapedQuote.find(text) == null,
            )
        }
    }

    @Test fun allResourcesAreReferencedAndFormatArgCountsMatchCallSites() {
        val root = stringsXml()
        val stringArgCounts = root.children("string").associate { elem ->
            val name = elem.getAttribute("name")
            name to parsePlaceholders("string/$name", elem.textContent).size
        }
        val pluralArgCounts = root.children("plurals").associate { elem ->
            val name = elem.getAttribute("name")
            val first = elem.children("item").first()
            name to parsePlaceholders("plurals/$name", first.textContent).size
        }

        val mainDir = source("src/main")
        val allMainText = mainDir.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "xml") && it.name != "strings.xml" }
            .joinToString("\n") { it.readText() }

        val unusedStrings = stringArgCounts.keys.filter { it !in allMainText }
        val unusedPlurals = pluralArgCounts.keys.filter { it !in allMainText }
        assertEquals("Unused <string> entries", emptyList<String>(), unusedStrings)
        assertEquals("Unused <plurals> entries", emptyList<String>(), unusedPlurals)

        // Check every direct stringResource(R.string.X, ...) / getString(R.string.X, ...) call arg count.
        val ktFiles = source("src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val callStart = Regex("""\b(stringResource|getString|pluralStringResource)\(\s*R\.(string|plurals)\.([A-Za-z0-9_]+)""")

        fun extractCallArgs(text: String, openParenIndex: Int): String {
            var depth = 0
            var inString = false
            var escaped = false
            var i = openParenIndex
            while (i < text.length) {
                val ch = text[i]
                if (inString) {
                    if (escaped) escaped = false
                    else if (ch == '\\') escaped = true
                    else if (ch == '"') inString = false
                } else {
                    when (ch) {
                        '"' -> inString = true
                        '(' -> depth++
                        ')' -> {
                            depth--
                            if (depth == 0) return text.substring(openParenIndex + 1, i)
                        }
                    }
                }
                i++
            }
            throw AssertionError("Unclosed '(' at index $openParenIndex")
        }

        fun countTopLevelArgs(argsText: String): Int {
            val trimmed = argsText.trim()
            if (trimmed.isEmpty()) return 0
            var depth = 0
            var inString = false
            var escaped = false
            var count = 1
            for (ch in trimmed) {
                if (inString) {
                    if (escaped) escaped = false
                    else if (ch == '\\') escaped = true
                    else if (ch == '"') inString = false
                } else {
                    when (ch) {
                        '"' -> inString = true
                        '(', '[', '{' -> depth++
                        ')', ']', '}' -> depth--
                        ',' -> if (depth == 0) count++
                    }
                }
            }
            return count
        }

        for (file in ktFiles) {
            val text = file.readText()
            for (m in callStart.findAll(text)) {
                val fn = m.groupValues[1]
                val kind = m.groupValues[2]
                val name = m.groupValues[3]
                val openParen = text.indexOf('(', m.range.first)
                val fullArgs = extractCallArgs(text, openParen)
                val totalArgs = countTopLevelArgs(fullArgs)
                if (kind == "string") {
                    val expected = stringArgCounts[name]
                        ?: throw AssertionError("${file.name}: unknown R.string.$name")
                    val provided = totalArgs - 1
                    assertEquals("${file.name}: $fn(R.string.$name) expects $expected format arg(s), got $provided in '$fn($fullArgs)'", expected, provided)
                } else {
                    val expected = pluralArgCounts[name]
                        ?: throw AssertionError("${file.name}: unknown R.plurals.$name")
                    // pluralStringResource(id, count, *formatArgs) -> 1 (id) + 1 (count) + expected format args
                    val provided = totalArgs - 2
                    assertEquals("${file.name}: $fn(R.plurals.$name) expects $expected format arg(s), got $provided in '$fn($fullArgs)'", expected, provided)
                }
            }
        }
    }
}
