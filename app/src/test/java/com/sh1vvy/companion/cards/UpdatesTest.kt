package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Test

class UpdatesTest {
    private val digest = "ab".repeat(32)
    private val asset = """{"name":"companion-12.apk","size":123,
        "digest":"sha256:$digest","browser_download_url":
        "https://github.com/sh1vvy/companion/releases/download/v1.2.0/companion-12.apk"}"""
    private val release = """{"draft":false,"prerelease":false,"tag_name":"v1.2.0","assets":[$asset]}"""

    @Test fun comparesNumericBuilds() {
        val update = requireNotNull(parseRelease(release, 9))
        assertEquals(12, update.code)
        assertEquals(digest, update.digest)
        assertNull(parseRelease(release, 12))
        assertNull(parseRelease(release, 13))
    }

    @Test fun skipsUnpublishedBuilds() {
        for (key in listOf("draft", "prerelease")) {
            assertNull(parseRelease(release.replace("\"$key\":false", "\"$key\":true"), 1))
        }
    }

    @Test fun rejectsUnexpectedAssets() {
        for (invalid in listOf(
            release.replace("github.com", "example.org"),
            release.replace("v1.2.0", "../bad"),
            release.replace(digest, "abcd"),
            release.replace(digest, digest.uppercase()),
            release.replace("sha256:", "md5:"),
            release.replace("123", "0"),
            release.replace("123", (256L * 1024 * 1024 + 1).toString()),
            release.replace("companion-12.apk", "companion-0.apk"),
            release.replace(asset, "$asset,$asset"),
            release.replace(asset, ""),
        )) assertThrows(RuntimeException::class.java) { parseRelease(invalid, 1) }
    }

    @Test fun acceptsExactMaxSizeAndIgnoresNonApkAssets() {
        val maxBytes = 256L * 1024 * 1024
        val notes = """{"name":"SHA256SUMS.txt","size":10,"digest":"sha256:$digest","browser_download_url":"https://example.org/notes"}"""
        val withNotes = release.replace("123", maxBytes.toString()).replace("[$asset]", "[$notes,${asset.replace("123", maxBytes.toString())}]")
        val update = requireNotNull(parseRelease(withNotes, 1))
        assertEquals(maxBytes, update.bytes)
        assertEquals(12, update.code)
    }

    private fun rejects(json: String) {
        assertThrows(RuntimeException::class.java) { parseRelease(json, 1) }
    }

    @Test fun requiresBooleanFlags() {
        for (flag in listOf("draft", "prerelease")) {
            rejects(release.replace("\"$flag\":false", "\"$flag\":\"false\""))
            rejects(release.replace("\"$flag\":false,", ""))
        }
    }

    @Test fun requiresIntegerByteCountWithoutCoercionOrOverflow() {
        for (size in listOf("\"123\"", "123.5", "18446744073709551739", "null", "true")) {
            rejects(release.replace("123", size))
        }
    }

    @Test fun requiresOneCompleteJsonObject() {
        rejects(release + "{}")
        rejects(release.dropLast(1))
        rejects(release.replace('"', '\''))
        rejects(release.replace("{", "{/* comment */"))
        rejects(release.replace("\"draft\":", "\"draft\":true,\"draft\":"))
    }

    @Test fun rejectsExcessiveNestingWithoutStackOverflow() {
        val nested = "[".repeat(20000) + "]".repeat(20000)
        rejects("""{"extra":$nested,${release.drop(1)}""")
    }

    @Test fun enforcesResponseLimitIncludingWhitespace() {
        val atLimit = release.padEnd(1024 * 1024)
        assertEquals(12, parseRelease(atLimit, 1)?.code)
        rejects("$atLimit ")
    }

    @Test fun rejectsVersionsThatCannotBeDownloaded() {
        val huge = "9".repeat(10000)
        rejects(release.replace("v1.2.0", "v$huge.2.0"))
        rejects(release.replace("companion-12", "companion-$huge"))
        rejects(release.replace("companion-12", "companion-2147483648"))
    }

    @Test fun acceptsOnlyTagsThatFitTheCacheFilename() {
        val suffix = "-12-$digest.apk"
        val tag = "v1.2.".padEnd(255 - suffix.length, '9')
        assertEquals(tag, parseRelease(release.replace("v1.2.0", tag), 1)?.tag)
        rejects(release.replace("v1.2.0", "${tag}9"))
    }

    @Test fun allowsReorderedFieldsAndUnrelatedMetadata() {
        val notes = """{"digest":null,"name":"notes.txt"}"""
        val json = """{"assets":[$notes,$asset],"author":{"login":"example"},
            "tag_name":"v1.2.0","prerelease":false,"draft":false}"""
        assertEquals(parseRelease(release, 1), parseRelease(json, 1))
    }

    @Test fun requiresExpectedHttpsUrl() {
        for (scheme in listOf("http:", "file:", "")) rejects(release.replace("https:", scheme))
    }

    @Test fun requiresReleaseAndAssetFields() {
        for (field in listOf("tag_name", "assets", "name", "size", "digest", "browser_download_url")) {
            rejects(release.replace("\"$field\"", "\"other\""))
        }
        rejects(release.replace("[$asset]", asset))
        rejects(release.replace("[$asset]", "[null,$asset]"))
        rejects(release.replace("[$asset]", """[{"name":123},$asset]"""))
        rejects(release.replace("\"v1.2.0\"", "null"))
    }
}
