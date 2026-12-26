package com.example

import com.example.engine.AdShield
import com.example.engine.FileSecurityScanner
import com.example.engine.FormatUtils
import com.example.engine.MediaSniffer
import com.example.engine.MultiThreadDownloadEngine
import com.example.engine.RedirectDecision
import com.example.engine.RedirectGuardMode
import com.example.engine.SecurityVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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
    fun adShield_blocksKnownAdAndPopunderHosts() {
        assertTrue(AdShield.shouldBlock("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
        assertTrue(AdShield.shouldBlock("https://www.popads.net/pop.js"))
        assertTrue(AdShield.shouldBlock("https://www.profitableratecpm.com/abc/invoke.js"))
        assertFalse(AdShield.shouldBlock("https://hdhub4u.eat/"))
        assertFalse(AdShield.shouldBlock("https://new19.hdhub4u.cl/?utm=mn1"))
    }

    @Test
    fun adShield_classifiesSpamVsUserRedirectsAccurately() {
        // Same-site navigation allowed silently
        assertEquals(
            RedirectDecision.Allow,
            AdShield.classifyRedirect(
                currentUrl = "https://hdhub4u.eat/movies",
                targetUrl = "https://hdhub4u.eat/movie/123",
                mode = RedirectGuardMode.SMART,
                trustedHosts = emptySet(),
                hasGesture = true,
                isServerRedirect = false,
                recentUserLinkTap = true,
                recentHitTestIsLink = true,
                overlayRecentlyBlocked = false
            )
        )

        // Overlay trap redirect flagged as suspicious
        val overlayDecision = AdShield.classifyRedirect(
            currentUrl = "https://hdhub4u.eat/",
            targetUrl = "https://random-redirect.xyz/win",
            mode = RedirectGuardMode.BALANCED,
            trustedHosts = emptySet(),
            hasGesture = true,
            isServerRedirect = false,
            recentUserLinkTap = false,
            recentHitTestIsLink = false,
            overlayRecentlyBlocked = true
        )
        assertTrue(overlayDecision is RedirectDecision.Prompt && overlayDecision.isSuspicious)

        // Legitimate direct user tap in Smart mode prompts cleanly (not suspicious)
        val userTapDecision = AdShield.classifyRedirect(
            currentUrl = "https://hdhub4u.eat/",
            targetUrl = "https://hubcloud.one/file/abc",
            mode = RedirectGuardMode.SMART,
            trustedHosts = emptySet(),
            hasGesture = true,
            isServerRedirect = false,
            recentUserLinkTap = true,
            recentHitTestIsLink = true,
            overlayRecentlyBlocked = false
        )
        assertTrue(userTapDecision is RedirectDecision.Prompt && !userTapDecision.isSuspicious)

        // Trusted host passes immediately
        assertEquals(
            RedirectDecision.Allow,
            AdShield.classifyRedirect(
                currentUrl = "https://hdhub4u.eat/",
                targetUrl = "https://hubcloud.one/file/abc",
                mode = RedirectGuardMode.SMART,
                trustedHosts = setOf("hubcloud.one"),
                hasGesture = true,
                isServerRedirect = false,
                recentUserLinkTap = true,
                recentHitTestIsLink = true,
                overlayRecentlyBlocked = false
            )
        )
    }

    @Test
    fun fileSecurityScanner_detectsDisguisedExecutableAndCleanMp4() {
        val fakeMp4 = File.createTempFile("spoof", ".mp4")
        try {
            // Windows MZ executable header disguised as .mp4
            fakeMp4.writeBytes(byteArrayOf(0x4D, 0x5A, 0x90.toByte(), 0x00, 0x03, 0x00, 0x00, 0x00))
            val result = FileSecurityScanner.scanFile(fakeMp4, "LatestMovie.1080p.mp4")
            assertEquals(SecurityVerdict.DANGEROUS, result.verdict)
            assertTrue(result.sha256.length == 64)
            assertTrue(result.findings.any { it.contains("CRITICAL") })
        } finally {
            fakeMp4.delete()
        }

        val realMp4 = File.createTempFile("clean", ".mp4")
        try {
            // Valid MP4 ftyp header
            realMp4.writeBytes(
                byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6F, 0x6D)
            )
            val result = FileSecurityScanner.scanFile(realMp4, "Trailer.1080p.mp4")
            assertEquals(SecurityVerdict.CLEAN, result.verdict)
            assertEquals(100, result.score)
        } finally {
            realMp4.delete()
        }
    }

    @Test
    fun fileSecurityScanner_detectsDoubleExtensionSpoofAndEicar() {
        val doubleExt = File.createTempFile("sample", ".apk")
        try {
            doubleExt.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x00))
            val res = FileSecurityScanner.scanFile(doubleExt, "Movie.mp4.apk")
            assertEquals(SecurityVerdict.DANGEROUS, res.verdict)
            assertTrue(res.findings.any { it.contains("Double-extension") })
        } finally {
            doubleExt.delete()
        }

        val eicar = File.createTempFile("eicar", ".txt")
        try {
            eicar.writeText("X5O!P%@AP[4\\PZX54(P^)7CC)7}\$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!\$H+H*")
            val res = FileSecurityScanner.scanFile(eicar, "test.txt")
            assertEquals(SecurityVerdict.DANGEROUS, res.verdict)
            assertEquals(0, res.score)
        } finally {
            eicar.delete()
        }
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

    @Test
    fun filterListParser_parsesUblockAndEasyListRulesAccurately() {
        val sampleLines = listOf(
            "! Comment line",
            "||evil-popunder.com^",
            "||tracker.example.net^${'$'}third-party",
            "@@||safe-cdn.example.net^",
            "0.0.0.0 spam-ads.org",
            "##.floating-ad-banner"
        ).asSequence()

        val parsed = com.example.engine.FilterListParser.parseLines(sampleLines)
        assertTrue(parsed.blockedDomains.contains("evil-popunder.com"))
        assertTrue(parsed.blockedDomains.contains("tracker.example.net"))
        assertTrue(parsed.blockedDomains.contains("spam-ads.org"))
        assertTrue(parsed.allowedDomains.contains("safe-cdn.example.net"))
        assertTrue(parsed.cosmeticSelectors.contains(".floating-ad-banner"))
    }

    @Test
    fun adShield_preservesEssentialServicesAndVideoStreams() {
        assertFalse(AdShield.shouldBlock("https://challenges.cloudflare.com/turnstile/v0/api.js"))
        assertFalse(AdShield.shouldBlock("https://www.google.com/recaptcha/api.js"))
        assertFalse(AdShield.shouldBlock("https://fonts.googleapis.com/css2?family=Inter"))
        assertFalse(AdShield.shouldBlock("https://www.virustotal.com/gui/file/abc123", isMainFrame = true))
        assertFalse(AdShield.shouldBlock("https://cdn.moviehost.example/stream/segment_001.ts", isMainFrame = false))
    }

    @Test
    fun gitHubUpdateChecker_comparesSemverAndNormalizesRepo() {
        assertEquals("myuser/AeroDL", com.example.engine.GitHubUpdateChecker.normalizeRepoSlug("https://github.com/myuser/AeroDL.git"))
        assertEquals("myuser/AeroDL", com.example.engine.GitHubUpdateChecker.normalizeRepoSlug("myuser/AeroDL"))
        assertEquals("mayankg900/Browser-movie-", com.example.engine.GitHubUpdateChecker.normalizeRepoSlug("https://github.com/mayankg900/Browser-movie-"))
        assertTrue(com.example.engine.GitHubUpdateChecker.isNewerVersion("v1.2.0", "1.1.0"))
        assertTrue(com.example.engine.GitHubUpdateChecker.isNewerVersion("v2.0.0", "1.9.9"))
        assertFalse(com.example.engine.GitHubUpdateChecker.isNewerVersion("v1.1.0", "1.1.0"))
        assertFalse(com.example.engine.GitHubUpdateChecker.isNewerVersion("v0.9.5", "1.0"))
    }

    @Test
    fun workStealing_splitsLargeRemainingRangeWithoutOverlap() {
        // 4 MB remaining -> splits cleanly in half
        val split = MultiThreadDownloadEngine.computeStealSplit(
            safeCursor = 1_000_000L,
            endByte = 4_999_999L,
            minStealBytes = 1_024_000L
        )
        assertNotNull(split)
        assertEquals(3_000_000L, split)
        // Too small -> refuses to split
        assertNull(
            MultiThreadDownloadEngine.computeStealSplit(
                safeCursor = 1_000_000L,
                endByte = 1_500_000L,
                minStealBytes = 1_024_000L
            )
        )
        // Already done -> null
        assertNull(
            MultiThreadDownloadEngine.computeStealSplit(
                safeCursor = 500_000L,
                endByte = 499_999L,
                minStealBytes = 1024L
            )
        )
    }

    @Test
    fun speedBenchmark_computesAccurateMbpsAndJitter() {
        // 12.5 MB/s = 100 Mbps exactly
        val mbps = com.example.engine.SpeedBenchmarkEngine.bytesPerSecToMbps(12_500_000.0)
        assertEquals(100.0, mbps, 0.001)
        assertEquals(0.0, com.example.engine.SpeedBenchmarkEngine.bytesPerSecToMbps(0.0), 0.001)

        // Jitter of [20, 30, 20, 40]: diffs = 10, 10, 20 -> avg 13.33 -> rounded 13
        assertEquals(13L, com.example.engine.SpeedBenchmarkEngine.computeJitterMs(listOf(20L, 30L, 20L, 40L)))
        assertEquals(0L, com.example.engine.SpeedBenchmarkEngine.computeJitterMs(listOf(25L)))
    }

    @Test
    fun stabilityEngine_detectsStallsSlowWorkersAndCalculatesStability() {
        val eng = com.example.engine.DownloadStabilityEngine

        // Warm-up grace period prevents premature cancellation
        assertEquals(
            com.example.engine.DownloadStabilityEngine.WorkerHealth.HEALTHY,
            eng.evaluateWorkerHealth(6_000L, 0L, 0L, 2_000_000L, workerAgeMs = 1_500L)
        )
        // Silent stall past timeout
        assertEquals(
            com.example.engine.DownloadStabilityEngine.WorkerHealth.STALLED,
            eng.evaluateWorkerHealth(5_500L, 50_000L, 0L, 2_000_000L, workerAgeMs = 8_000L)
        )
        // Crawling socket (< 20% of 2 MB/s median for > 6s)
        assertEquals(
            com.example.engine.DownloadStabilityEngine.WorkerHealth.TOO_SLOW,
            eng.evaluateWorkerHealth(200L, 120_000L, 6_500L, 2_000_000L, workerAgeMs = 10_000L)
        )
        // Retry-After numeric parsing & clamping
        assertEquals(3_000L, eng.parseRetryAfterMs("3", 900L))
        assertEquals(10_000L, eng.parseRetryAfterMs("60", 900L))
        assertEquals(900L, eng.parseRetryAfterMs("invalid", 900L))

        // Steady throughput yields near-100% stability; erratic throughput scores lower
        val steady = eng.computeStabilityPercent(listOf(5_000_000L, 5_100_000L, 4_950_000L, 5_050_000L, 5_000_000L))
        val erratic = eng.computeStabilityPercent(listOf(500_000L, 6_000_000L, 400_000L, 5_500_000L, 700_000L))
        assertTrue(steady >= 95)
        assertTrue(erratic < 50)
        assertEquals(-1, eng.computeStabilityPercent(listOf(5_000_000L, 5_000_000L)))
    }
}
