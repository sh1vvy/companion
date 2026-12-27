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
}
