package com.example

import com.example.engine.AdShield
import com.example.engine.FormatUtils
import com.example.engine.MediaSniffer
import com.example.engine.MultiThreadDownloadEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AeroEngineUnitTest {

    @Test
    fun segmentRanges_coverEntireFileWithoutGapsOrOverlaps() {
        val total = 10_000_003L
        val ranges = MultiThreadDownloadEngine.calculateSegmentRanges(total, 8)
        assertEquals(8, ranges.size)
        assertEquals(0L, ranges.first().first)
        assertEquals(total - 1L, ranges.last().second)

        var covered = 0L
        for (i in ranges.indices) {
            val (start, end) = ranges[i]
            assertTrue(end >= start)
            if (i > 0) {
                assertEquals(ranges[i - 1].second + 1L, start)
            }
            covered += (end - start + 1L)
        }
        assertEquals(total, covered)
    }

    @Test
    fun segmentRanges_singleThreadWhenUnknownSize() {
        val ranges = MultiThreadDownloadEngine.calculateSegmentRanges(-1L, 16)
        assertEquals(1, ranges.size)
        assertEquals(0L, ranges.first().first)
    }

    @Test
    fun formatUtils_extractsContentDispositionFilename() {
        val name = FormatUtils.extractFileName(
            url = "https://cdn.example.com/stream?id=42",
            contentDisposition = "attachment; filename=\"Inception.2010.1080p.mkv\""
        )
        assertEquals("Inception.2010.1080p.mkv", name)
    }

    @Test
    fun formatUtils_normalizesDomainsAndSearches() {
        assertEquals(
            "https://hdhub4u.eat/",
            FormatUtils.normalizeInputToUrl("https://hdhub4u.eat/", "https://duckduckgo.com/?q=")
        )
        assertEquals(
            "https://example.org",
            FormatUtils.normalizeInputToUrl("example.org", "https://duckduckgo.com/?q=")
        )
        assertTrue(
            FormatUtils.normalizeInputToUrl("latest sci fi movies", "https://duckduckgo.com/?q=")
                .startsWith("https://duckduckgo.com/?q=")
        )
    }

    @Test
    fun adShield_blocksKnownAdHostsAndAllowsNormalSites() {
        assertTrue(AdShield.shouldBlock("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
        assertTrue(AdShield.shouldBlock("https://www.popads.net/pop.js"))
        assertFalse(AdShield.shouldBlock("https://hdhub4u.eat/"))
        assertFalse(AdShield.shouldBlock("https://new19.hdhub4u.cl/?utm=mn1"))
    }

    @Test
    fun mediaSniffer_detectsVideoStreamsAndIgnoresAssets() {
        val video = MediaSniffer.sniff(
            url = "https://cdn.example.com/videos/sample_movie_1080p.mp4?token=abc",
            pageUrl = "https://hdhub4u.eat/",
            cookies = "",
            userAgent = "Mozilla/5.0"
        )
        assertNotNull(video)
        assertEquals("MP4", video?.extension)

        val asset = MediaSniffer.sniff(
            url = "https://cdn.example.com/assets/style.css",
            pageUrl = "https://hdhub4u.eat/",
            cookies = "",
            userAgent = "Mozilla/5.0"
        )
        assertNull(asset)
    }
}
