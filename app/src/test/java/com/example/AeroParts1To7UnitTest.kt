package com.example

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.DownloadStatus
import com.example.data.model.StorageMode
import com.example.engine.AdShield
import com.example.engine.FileSecurityScanner
import com.example.engine.FormatUtils
import com.example.engine.SecurityScanService
import com.example.engine.SecurityVerdict
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AeroParts1To7UnitTest {

    @Test
    fun presignedS3Url_isDetectedPreservedVerbatimAndParsesDispositionFilename() {
        val rawPresigned = "https://abc.r2.cloudflarestorage.com/bucket/object-id-123" +
            "?response-content-disposition=attachment%3B%20filename%3D%22Dune.Part.Two.2024.1080p.mkv%22" +
            "&X-Amz-Algorithm=AWS4-HMAC-SHA256" +
            "&X-Amz-Credential=KEY%2F20261229%2Fauto%2Fs3%2Faws4_request" +
            "&X-Amz-Date=20261229T000000Z" +
            "&X-Amz-Expires=3600" +
            "&X-Amz-SignedHeaders=host" +
            "&X-Amz-Signature=deadbeefcafebabe0123456789abcdef"

        assertTrue(FormatUtils.isPresignedUrl(rawPresigned))
        assertTrue(FormatUtils.isDirectDownloadUrl(rawPresigned))
        assertEquals(rawPresigned, FormatUtils.normalizeInputToUrl(rawPresigned, "https://duckduckgo.com/?q="))
        assertEquals("Dune.Part.Two.2024.1080p.mkv", FormatUtils.extractFileName(rawPresigned))

        // Verify OkHttp preserves the exact query ordering and signature
        val builtUrl = Request.Builder().url(rawPresigned).build().url.toString()
        assertEquals(rawPresigned, builtUrl)

        // UTF-8 encoded filename* inside response-content-disposition
        val utf8Url = "https://s3.amazonaws.com/b/blob?response-content-disposition=attachment%3B%20filename*%3DUTF-8%27%27My%2520Movie%25204K.mp4&X-Amz-Signature=abc"
        assertEquals("My Movie 4K.mp4", FormatUtils.extractFileName(utf8Url))
    }

    @Test
    fun directDownloadUrl_distinguishesFilesFromNormalWebPages() {
        assertTrue(FormatUtils.isDirectDownloadUrl("https://cdn.example.com/files/archive.zip"))
        assertTrue(FormatUtils.isDirectDownloadUrl("https://cdn.example.com/app/release.apk?v=2"))
        assertTrue(FormatUtils.isDirectDownloadUrl("https://cdn.example.com/docs/manual.pdf"))
        assertTrue(FormatUtils.isDirectDownloadUrl("https://cdn.example.com/os/ubuntu.iso"))
        assertTrue(FormatUtils.isDirectDownloadUrl("https://cdn.example.com/dl?response-content-disposition=attachment"))
        assertFalse(FormatUtils.isDirectDownloadUrl("https://hdhub4u.eat/movie/some-title-2026"))
        assertFalse(FormatUtils.isDirectDownloadUrl("https://example.com/watch?id=42"))
    }

    @Test
    fun adShield_perSitePauseMatchesRootAndSubdomains() {
        val paused = setOf("hdhub4u.eat")
        assertTrue(AdShield.isHostPaused("https://hdhub4u.eat/movie/1", paused))
        assertTrue(AdShield.isHostPaused("https://sub.hdhub4u.eat/dl", paused))
        assertFalse(AdShield.isHostPaused("https://other-site.com/", paused))
        assertFalse(AdShield.isHostPaused("https://hdhub4u.eat/", emptySet()))
    }

    @Test
    fun filenameDeduplication_incrementsCounterWithoutOverwrite() {
        val existing = setOf("movie.mkv", "Movie (1).mkv", "doc.pdf")
        assertEquals("movie (2).mkv", FormatUtils.deduplicateFileName("movie.mkv", existing))
        assertEquals("doc (1).pdf", FormatUtils.deduplicateFileName("doc.pdf", existing))
        assertEquals("fresh.mp4", FormatUtils.deduplicateFileName("fresh.mp4", existing))
    }

    @Test
    fun securityScanner_detectsRtloSpoofHtmlMismatchAndComputesSampledHash() {
        val dummyMp4 = File.createTempFile("rtlo", ".mp4")
        val htmlAsMp4 = File.createTempFile("html", ".mp4")
        try {
            dummyMp4.writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70))
            val rtloRes = FileSecurityScanner.scanFile(dummyMp4, "movie\u202E4pm.exe")
            assertEquals(SecurityVerdict.DANGEROUS, rtloRes.verdict)
            assertTrue(rtloRes.findings.any { it.contains("Unicode bidi") })

            htmlAsMp4.writeText("<!DOCTYPE html><html><body>Expired link</body></html>")
            val htmlRes = FileSecurityScanner.scanFile(htmlAsMp4, "video.mp4")
            assertEquals(SecurityVerdict.CAUTION, htmlRes.verdict)
            assertEquals("HTML Web Page", htmlRes.detectedFormat)

            val h1 = FileSecurityScanner.computeSampledSha256(htmlAsMp4)
            val h2 = FileSecurityScanner.computeSampledSha256(htmlAsMp4)
            assertEquals(64, h1.length)
            assertEquals(h1, h2)
        } finally {
            dummyMp4.delete()
            htmlAsMp4.delete()
        }
    }

    @Test
    fun manifest_version_fileProvider_and_postDownloadStatuses_areConfigured() {
        assertEquals(5, BuildConfig.VERSION_CODE)
        assertEquals("1.2.2", BuildConfig.VERSION_NAME)
        assertEquals("com.aistudio.aerodl.vxqmtk", BuildConfig.APPLICATION_ID)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        val scannerInfo = pm.getServiceInfo(
            ComponentName(context, SecurityScanService::class.java),
            PackageManager.GET_META_DATA
        )
        assertFalse("SecurityScanService must not be exported", scannerInfo.exported)
        assertTrue(
            "SecurityScanService must run in isolated :scanner process",
            scannerInfo.processName.endsWith(":scanner")
        )

        val providerInfo = pm.resolveContentProvider("${context.packageName}.fileprovider", 0)
        assertNotNull("FileProvider must use \${applicationId}.fileprovider", providerInfo)

        assertTrue(DownloadStatus.MERGING in DownloadStatus.entries)
        assertTrue(DownloadStatus.SCANNING in DownloadStatus.entries)
        assertTrue(DownloadStatus.EXPORTING in DownloadStatus.entries)
        assertEquals(3, StorageMode.entries.size)
    }

    @Test
    fun formatUtils_unwrapsIntentFallbackUrlsSafely() {
        val withFallback = "intent://hub.example/dl#Intent;scheme=https;package=com.android.chrome;" +
            "S.browser_fallback_url=https%3A%2F%2Fcdn.example%2Fmovie%2F1080p;end"
        assertEquals(
            "https://cdn.example/movie/1080p",
            FormatUtils.extractSafeIntentFallbackUrl(withFallback)
        )

        val withSchemeOnly = "intent://hub.example/file/42#Intent;scheme=https;package=com.android.chrome;end"
        assertEquals(
            "https://hub.example/file/42",
            FormatUtils.extractSafeIntentFallbackUrl(withSchemeOnly)
        )

        assertEquals(null, FormatUtils.extractSafeIntentFallbackUrl("market://details?id=com.example.app"))
        assertEquals(
            null,
            FormatUtils.extractSafeIntentFallbackUrl("intent://open#Intent;scheme=tg;package=org.telegram.messenger;end")
        )
        assertEquals(null, FormatUtils.extractSafeIntentFallbackUrl("https://example.com/normal"))
    }
}
