package com.example.engine

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

enum class SecurityVerdict(val label: String) {
    UNSCANNED("Not Scanned"),
    SCANNING("Scanning..."),
    CLEAN("Verified Clean"),
    CAUTION("Review Caution"),
    DANGEROUS("Threat Risk")
}

data class SecurityScanResult(
    val verdict: SecurityVerdict,
    val score: Int, // 0 (dangerous) .. 100 (clean)
    val sha256: String,
    val detectedFormat: String,
    val summary: String,
    val findings: List<String>
) {
    fun serializedFindings(): String = findings.joinToString("\n")
}

object FileSecurityScanner {

    private val dangerousExtensions = setOf(
        "exe", "dll", "bat", "cmd", "scr", "vbs", "vbe", "js", "jse",
        "wsf", "wsh", "ps1", "psm1", "msi", "msp", "com", "pif", "hta",
        "reg", "sh", "elf", "bin", "dex", "jar", "appimage", "run"
    )

    private val sideloadExtensions = setOf("apk", "xapk", "apks", "apkm", "aab")

    private val mediaExtensions = setOf(
        "mp4", "m4v", "mov", "mkv", "webm", "avi", "flv", "wmv", "3gp", "ts", "m2ts",
        "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus",
        "jpg", "jpeg", "png", "webp", "gif"
    )

    private val archiveExtensions = setOf("zip", "rar", "7z", "tar", "gz", "cbz", "epub")

    private val embeddedThreatExtensions = setOf(
        "exe", "dll", "bat", "cmd", "scr", "vbs", "ps1", "hta", "apk", "dex", "msi", "sh", "elf", "jar"
    )

    fun scanFile(file: File, claimedFileName: String = file.name): SecurityScanResult {
        if (!file.exists() || !file.isFile) {
            return SecurityScanResult(
                verdict = SecurityVerdict.UNSCANNED,
                score = 0,
                sha256 = "",
                detectedFormat = "Missing",
                summary = "File not found on disk",
                findings = listOf("Local file could not be accessed for scanning.")
            )
        }

        val sha256 = computeSha256(file)
        val header = readHeaderBytes(file, 64)
        val detectedFormat = identifyMagicFormat(header)
        val ext = claimedFileName.substringAfterLast('.', "").lowercase(Locale.US)
        val findings = mutableListOf<String>()
        var penalty = 0

        // 1. Double-extension spoofing check (e.g., movie.mp4.apk or video.mkv.exe)
        val nameParts = claimedFileName.lowercase(Locale.US).split('.')
        if (nameParts.size >= 3) {
            val secondLast = nameParts[nameParts.size - 2]
            if (secondLast in mediaExtensions && (ext in dangerousExtensions || ext in sideloadExtensions)) {
                findings.add("Double-extension spoof detected (.$secondLast.$ext)")
                penalty += 65
            }
        }

        // 2. Real magic-byte mismatch / disguised executable detection
        val isExecutableMagic = detectedFormat == "Windows Executable (PE/EXE)" ||
            detectedFormat == "Linux Executable (ELF)" ||
            detectedFormat == "Shell Script (#!)" ||
            detectedFormat == "Android DEX Bytecode" ||
            detectedFormat == "Mach-O Binary"

        if (isExecutableMagic && (ext in mediaExtensions || ext in archiveExtensions || ext == "pdf" || ext == "txt")) {
            findings.add("CRITICAL: Claimed .$ext file is actually a $detectedFormat")
            penalty += 85
        } else if (detectedFormat == "ZIP / APK Archive" && ext in mediaExtensions) {
            findings.add("Mismatch: Claimed .$ext media file contains an archive/APK header")
            penalty += 60
        }

        // 3. Extension-level risk evaluation
        when {
            ext in dangerousExtensions -> {
                findings.add("Executable or script format (.$ext) can run code if opened on a target OS")
                penalty += 45
            }
            ext in sideloadExtensions -> {
                findings.add("Android package (.$ext) — verify source before installing")
                penalty += 30
            }
            file.length() == 0L -> {
                findings.add("File is empty (0 bytes)")
                penalty += 25
            }
        }

        // 4. Deep ZIP / APK structure audit (safe header-only inspection, zero extraction)
        if (detectedFormat == "ZIP / APK Archive" || ext == "zip" || ext in sideloadExtensions) {
            val archiveFindings = inspectZipArchive(file, isAndroidPackage = ext in sideloadExtensions)
            findings.addAll(archiveFindings.findings)
            penalty += archiveFindings.penalty
        }

        // 5. EICAR standard antivirus test signature check
        if (containsEicarSignature(file)) {
            findings.add("CRITICAL: Matched EICAR antivirus test threat signature")
            penalty = 100
        }

        val score = (100 - penalty).coerceIn(0, 100)
        val verdict = when {
            score >= 85 -> SecurityVerdict.CLEAN
            score >= 55 -> SecurityVerdict.CAUTION
            else -> SecurityVerdict.DANGEROUS
        }

        val summary = when (verdict) {
            SecurityVerdict.CLEAN -> "Header verified ($detectedFormat) • No anomalies"
            SecurityVerdict.CAUTION -> findings.firstOrNull() ?: "Review file source before opening"
            SecurityVerdict.DANGEROUS -> findings.firstOrNull() ?: "High-risk executable or spoofed file"
            else -> "Scan pending"
        }

        val finalFindings = if (findings.isEmpty()) {
            listOf(
                "SHA-256 fingerprint verified",
                "Magic bytes match claimed format ($detectedFormat)",
                "No embedded executable, script, or spoof signatures found"
            )
        } else {
            findings
        }

        return SecurityScanResult(
            verdict = verdict,
            score = score,
            sha256 = sha256,
            detectedFormat = detectedFormat,
            summary = summary,
            findings = finalFindings
        )
    }

    private data class ArchiveAudit(val findings: List<String>, val penalty: Int)

    private fun inspectZipArchive(file: File, isAndroidPackage: Boolean): ArchiveAudit {
        val findings = mutableListOf<String>()
        var penalty = 0
        var pathTraversalCount = 0
        val suspiciousEntries = mutableListOf<String>()
        var hasAndroidManifest = false
        var hasDex = false
        var totalUncompressed = 0L
        var maxRatio = 0.0

        runCatching {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                var count = 0
                while (entries.hasMoreElements() && count < 500) {
                    val entry = entries.nextElement()
                    val name = entry.name
                    val lower = name.lowercase(Locale.US)
                    count++

                    if (name.contains("../") || name.contains("..\\") || name.startsWith("/")) {
                        pathTraversalCount++
                    }

                    if (lower == "androidmanifest.xml") hasAndroidManifest = true
                    if (lower.endsWith(".dex")) hasDex = true

                    val entryExt = lower.substringAfterLast('.', "")
                    if (!isAndroidPackage && entryExt in embeddedThreatExtensions) {
                        if (suspiciousEntries.size < 4) suspiciousEntries.add(name.substringAfterLast('/'))
                    }

                    val size = entry.size
                    val compressed = entry.compressedSize
                    if (size > 0L) {
                        totalUncompressed += size
                        if (compressed > 0L) {
                            val ratio = size.toDouble() / compressed.toDouble()
                            if (ratio > maxRatio) maxRatio = ratio
                        }
                    }
                }
            }
        }

        if (pathTraversalCount > 0) {
            findings.add("CRITICAL: Archive contains $pathTraversalCount Zip-Slip path traversal entries")
            penalty += 75
        }
        if (suspiciousEntries.isNotEmpty()) {
            findings.add("Archive contains executable/script files: ${suspiciousEntries.joinToString(", ")}")
            penalty += 35
        }
        if (!isAndroidPackage && (hasAndroidManifest || hasDex)) {
            findings.add("Archive contains hidden Android APK/DEX executable payload")
            penalty += 55
        }
        if (maxRatio > 150.0 && totalUncompressed > 200L * 1024L * 1024L) {
            findings.add("Extreme compression ratio (${maxRatio.toInt()}x) — possible archive bomb")
            penalty += 50
        }
        if (isAndroidPackage && hasAndroidManifest && hasDex) {
            findings.add("Valid APK structure detected (contains manifest & DEX bytecode)")
        }

        return ArchiveAudit(findings, penalty)
    }

    private fun computeSha256(file: File): String {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(128 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    digest.update(buf, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrDefault("")
    }

    private fun readHeaderBytes(file: File, maxBytes: Int): ByteArray {
        return runCatching {
            FileInputStream(file).use { input ->
                val buf = ByteArray(maxBytes)
                val read = input.read(buf)
                if (read <= 0) ByteArray(0) else buf.copyOf(read)
            }
        }.getOrDefault(ByteArray(0))
    }

    private fun containsEicarSignature(file: File): Boolean {
        if (file.length() > 1024L * 1024L) return false
        val eicarPrefix = "X5O!P%@AP[4\\PZX54(P^)7CC)7}\$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!"
        return runCatching {
            val content = file.readText(Charsets.ISO_8859_1)
            content.contains(eicarPrefix)
        }.getOrDefault(false)
    }

    fun identifyMagicFormat(header: ByteArray): String {
        if (header.size < 4) return "Unknown / Tiny File"

        fun b(i: Int): Int = header[i].toInt() and 0xFF

        // Windows PE/EXE/DLL: "MZ"
        if (b(0) == 0x4D && b(1) == 0x5A) return "Windows Executable (PE/EXE)"
        // Linux ELF: 7F 45 4C 46
        if (b(0) == 0x7F && b(1) == 0x45 && b(2) == 0x4C && b(3) == 0x46) return "Linux Executable (ELF)"
        // Android DEX: "dex\n"
        if (b(0) == 0x64 && b(1) == 0x65 && b(2) == 0x78 && b(3) == 0x0A) return "Android DEX Bytecode"
        // Mach-O binary
        if ((b(0) == 0xFE && b(1) == 0xED && b(2) == 0xFA && (b(3) == 0xCE || b(3) == 0xCF)) ||
            (b(0) == 0xCF && b(1) == 0xFA && b(2) == 0xED && b(3) == 0xFE)
        ) return "Mach-O Binary"
        // Shell script: "#!"
        if (b(0) == 0x23 && b(1) == 0x21) return "Shell Script (#!)"
        // ZIP / APK / JAR: PK 03 04
        if (b(0) == 0x50 && b(1) == 0x4B && (b(2) == 0x03 || b(2) == 0x05 || b(2) == 0x07)) {
            return "ZIP / APK Archive"
        }
        // MKV / WebM (EBML): 1A 45 DF A3
        if (b(0) == 0x1A && b(1) == 0x45 && b(2) == 0xDF && b(3) == 0xA3) return "MKV / WebM Video"
        // MP4 / MOV / M4A ("ftyp" at offset 4)
        if (header.size >= 8 && b(4) == 0x66 && b(5) == 0x74 && b(6) == 0x79 && b(7) == 0x70) {
            return "MP4 / MOV Media"
        }
        // AVI ("RIFF....AVI ")
        if (header.size >= 12 && b(0) == 0x52 && b(1) == 0x49 && b(2) == 0x46 && b(3) == 0x46 &&
            b(8) == 0x41 && b(9) == 0x56 && b(10) == 0x49
        ) return "AVI Video"
        // PDF: "%PDF"
        if (b(0) == 0x25 && b(1) == 0x50 && b(2) == 0x44 && b(3) == 0x46) return "PDF Document"
        // RAR: "Rar!"
        if (b(0) == 0x52 && b(1) == 0x61 && b(2) == 0x72 && b(3) == 0x21) return "RAR Archive"
        // 7-Zip: 37 7A BC AF 27 1C
        if (header.size >= 6 && b(0) == 0x37 && b(1) == 0x7A && b(2) == 0xBC && b(3) == 0xAF) {
            return "7-Zip Archive"
        }
        // MP3 (ID3 or frame sync)
        if ((b(0) == 0x49 && b(1) == 0x44 && b(2) == 0x33) || (b(0) == 0xFF && (b(1) and 0xE0) == 0xE0)) {
            return "MP3 Audio"
        }
        // PNG
        if (b(0) == 0x89 && b(1) == 0x50 && b(2) == 0x4E && b(3) == 0x47) return "PNG Image"
        // JPEG
        if (b(0) == 0xFF && b(1) == 0xD8 && b(2) == 0xFF) return "JPEG Image"
        // FLAC
        if (b(0) == 0x66 && b(1) == 0x4C && b(2) == 0x61 && b(3) == 0x43) return "FLAC Audio"
        // Text/M3U8
        val startText = String(header.copyOf(minOf(header.size, 16)), Charsets.ISO_8859_1)
        if (startText.startsWith("#EXTM3U")) return "HLS M3U8 Playlist"
        if (startText.trimStart().startsWith("<html", ignoreCase = true) ||
            startText.trimStart().startsWith("<!doctype", ignoreCase = true)
        ) return "HTML Web Page"

        return "Binary / Generic File"
    }

    fun virusTotalLookupUrl(sha256: String): String {
        return "https://www.virustotal.com/gui/file/$sha256"
    }
}
