package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.cinema.CinemaAspectMode
import com.example.cinema.CinemaLibraryStore
import com.example.cinema.CinemaMath
import com.example.cinema.CinemaPlayerActivity
import com.example.cinema.CinemaVideoItem
import com.example.engine.HlsStreamDownloader
import com.example.engine.MediaSniffer
import com.example.ui.theme.AeroThemeId
import com.example.ui.theme.aeroPaletteFor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AeroCinemaAndHlsUnitTest {

    @Test
    fun hlsMasterPlaylist_parsesAndSortsQualityVariants() {
        val master = """
            #EXTM3U
            #EXT-X-VERSION:4
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=854x480,CODECS="avc1.4d401f,mp4a.40.2"
            streams/480p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
            https://cdn.example.com/1080p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2600000,RESOLUTION=1280x720
            720p/index.m3u8
        """.trimIndent()

        assertTrue(HlsStreamDownloader.isMasterPlaylist(master))
        val variants = HlsStreamDownloader.parseMasterPlaylist(master, "https://origin.example.com/video/master.m3u8")
        assertEquals(3, variants.size)
        assertEquals(1080, variants[0].height)
        assertEquals("https://cdn.example.com/1080p/index.m3u8", variants[0].url)
        assertEquals(720, variants[1].height)
        assertEquals("https://origin.example.com/video/720p/index.m3u8", variants[1].url)
        assertEquals(480, variants[2].height)
        assertEquals("https://origin.example.com/video/streams/480p/index.m3u8", variants[2].url)
    }

    @Test
    fun hlsMediaPlaylist_parsesMapKeyIvAndSegments() {
        val media = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:10
            #EXT-X-MAP:URI="init.mp4",BYTERANGE="720@0"
            #EXT-X-KEY:METHOD=AES-128,URI="keys/enc.key",IV=0x0000000000000000000000000000000A
            #EXTINF:6.0,
            seg10.m4s
            #EXTINF:5.5,
            seg11.m4s
            #EXT-X-KEY:METHOD=NONE
            #EXTINF:4.0,
            seg12.m4s
            #EXT-X-ENDLIST
        """.trimIndent()

        val parsed = HlsStreamDownloader.parseMediaPlaylist(media, "https://cdn.example.com/hls/playlist.m3u8")
        assertTrue(parsed.isEndList)
        assertEquals("https://cdn.example.com/hls/init.mp4", parsed.initMapUrl)
        assertEquals("720@0", parsed.initMapByteRange)
        assertEquals(3, parsed.segments.size)
        assertEquals(10L, parsed.segments[0].sequence)
        assertEquals("AES-128", parsed.segments[0].key?.method)
        assertEquals("https://cdn.example.com/hls/keys/enc.key", parsed.segments[0].key?.uri)
        assertNotNull(parsed.segments[0].key?.iv)
        assertEquals(11L, parsed.segments[1].sequence)
        assertEquals(12L, parsed.segments[2].sequence)
        assertEquals(null, parsed.segments[2].key)
    }

    @Test
    fun hlsAes128Decrypt_roundTripsEncryptedSegment() {
        val plain = "AeroDL HLS AES-128 test payload 0123456789ABCDEF".toByteArray(Charsets.UTF_8)
        val key = ByteArray(16) { (it + 1).toByte() }
        val iv = HlsStreamDownloader.sequenceToIv(42L)

        val encCipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        encCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val encrypted = encCipher.doFinal(plain)

        val decrypted = HlsStreamDownloader.decryptAes128Cbc(encrypted, key, iv)
        assertArrayEquals(plain, decrypted)
    }

    @Test
    fun mediaSniffer_extractsEmbeddedHlsAndNestedIframesPassingOrigin() {
        val html = """
            <html><head><title>Demo Movie</title></head>
            <body>
              <script>var player = { file: "https:\/\/cdn.movie.test\/hls\/master.m3u8?token=1" };</script>
              <script>var bad = "https://doubleclick.net/ads/promo.mp4";</script>
              <iframe src="/embed/player?v=99"></iframe>
            </body></html>
        """.trimIndent()

        val mediaUrls = MediaSniffer.extractMediaUrlsFromHtml(html, "https://site.test/watch/1")
        assertEquals(1, mediaUrls.size)
        assertEquals("https://cdn.movie.test/hls/master.m3u8?token=1", mediaUrls.first())

        val iframes = MediaSniffer.extractIframeUrlsFromHtml(html, "https://site.test/watch/1")
        assertEquals(listOf("https://site.test/embed/player?v=99"), iframes)

        val sniffed = MediaSniffer.sniff(
            url = "https://cdn.movie.test/hls/master.m3u8?token=1",
            pageUrl = "https://site.test/watch/1",
            cookies = "sid=xyz",
            userAgent = "AeroUA/1.0"
        )
        assertNotNull(sniffed)
        assertEquals("https://site.test", sniffed?.origin)
        assertEquals("https://site.test/watch/1", sniffed?.referer)
        assertEquals("sid=xyz", sniffed?.cookies)
        assertEquals("M3U8", sniffed?.extension)
    }

    @Test
    fun cinemaMath_andLibraryStore_andManifestIntent_workCleanly() {
        assertEquals("1:02:03", CinemaMath.formatTimecode(3_723_000L))
        assertEquals(17L, CinemaMath.frameStepMs(60f))
        assertTrue(CinemaMath.shouldLoopBackToA(6_000L, 1_000L, 6_000L))
        assertFalse(CinemaMath.shouldLoopBackToA(5_000L, 1_000L, 6_000L))

        val (fitW, fitH) = CinemaMath.computeSurfaceBox(1080f, 1920f, 1920, 1080, CinemaAspectMode.FIT)
        assertEquals(1080f, fitW, 1f)
        assertEquals(607.5f, fitH, 1f)

        val cues = CinemaMath.parseSrtOrVtt(
            """
            1
            00:00:01,000 --> 00:00:03,000
            <i>Hello</i> <b>Aero</b>
            """.trimIndent()
        )
        assertEquals("Hello Aero", CinemaMath.findActiveCueText(cues, 2_000L, 0L))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val uri = "https://cdn.example.com/demo_movie.m3u8"
        CinemaLibraryStore.saveWatchProgress(
            context,
            CinemaVideoItem(
                uri = uri,
                title = "Demo Movie",
                durationMs = 100_000L,
                positionMs = 45_000L,
                refererUrl = "https://origin.example.com/watch",
                originUrl = "https://origin.example.com"
            )
        )
        assertEquals(45_000L, CinemaLibraryStore.getSavedPosition(context, uri))
        val loaded = CinemaLibraryStore.loadHistory(context).first { it.uri == uri }
        assertEquals("https://origin.example.com/watch", loaded.refererUrl)

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("content://example/demo.mp4"), "video/mp4")
            setPackage(context.packageName)
        }
        val resolved = context.packageManager.resolveActivity(viewIntent, 0)
        assertNotNull("Expected CinemaPlayerActivity to handle video/mp4 VIEW intent", resolved)
        assertEquals(CinemaPlayerActivity::class.java.name, resolved?.activityInfo?.name)
    }

    @Test
    fun fiveCinemaAuraThemes_areDistinctAndAmoledIsTrueBlack() {
        assertEquals(5, AeroThemeId.entries.size)
        val palettes = AeroThemeId.entries.map { aeroPaletteFor(it) }
        assertEquals(5, palettes.map { it.primary }.toSet().size)
        assertEquals(0xFF000000L, AeroThemeId.AMOLED_STEALTH.canvasHex)
    }
}
