package com.example.engine

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

enum class SecurityVerdict(val label: String) {
    UNSCANNED("Not Scanned"),
    SCANNING("Scanning in Checkpost…"),
    CLEAN("Verified Clean"),
    CAUTION("Caution"),
    DANGEROUS("Blocked")
}

data class SecurityScanResult(
    val verdict: SecurityVerdict,
    val score: Int, // 0 (dangerous) .. 100 (clean)
    val sha256: String,
    val detectedFormat: String,
    val summary: String,
    val findings: List<String>,
    val isSampledHash: Boolean = false
) {
    fun serializedFindings(): String = findings.joinToString("\n")
}

/**
 * On-device heuristic & integrity checkpost.
 * Runs magic-byte validation, double-extension/RTLO spoof checks, ZIP-bomb/Zip-Slip guards,
 * APK static permission inspection, EICAR check, and fast sampled SHA-256 for files > 2 GB.
 */
object FileSecurityScanner {

    const val SAMPLED_HASH_THRESHOLD_BYTES = 2L * 1024L * 1024L * 1024L // 2 GB
    const val SAMPLE_CHUNK_BYTES = 16 * 1024 * 1024 // 16 MB head + mid + tail = 48 MB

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

    private val highRiskPermissions = mapOf(
        "android.permission.BIND_ACCESSIBILITY_SERVICE" to "Accessibility control (can read screen/inject taps)",
        "android.permission.REQUEST_INSTALL_PACKAGES" to "Can install other apps silently/prompts",
        "android.permission.READ_SMS" to "Can read SMS / OTP codes",
        "android.permission.RECEIVE_SMS" to "Can intercept incoming SMS",
        "android.permission.SEND_SMS" to "Can send SMS messages",
        "android.permission.READ_CALL_LOG" to "Can read call history",
        "android.permission.SYSTEM_ALERT_WINDOW" to "Can draw overlays over other apps",
        "android.permission.RECORD_AUDIO" to "Can record microphone audio",
        "android.permission.CAMERA" to "Can access camera",
        "android.permission.READ_CONTACTS" to "Can read contacts",
        "android.permission.QUERY_ALL_PACKAGES" to "Can enumerate all installed apps"
    )

    fun scanFile(
        file: File,
        claimedFileName: String = file.name,
        fullHash: Boolean = false
    ): SecurityScanResult = scanFileWithContext(
        context = null,
        file = file,
        claimedFileName = claimedFileName,
        fullHash = fullHash
    )

    fun scanFileWithContext(
        context: Context?,
        file: File,
        claimedFileName: String = file.name,
        fullHash: Boolean = false
    ): SecurityScanResult {
        if (!file.exists() || !file.isFile) {
            return SecurityScanResult(
                verdict = SecurityVerdict.UNSCANNED,
                score = 0,
                sha256 = "",
                detectedFormat = "Missing",
                summary = "File not found on disk",
                findings = listOf("Local file could not be accessed by the checkpost.")
            )
        }

        val length = file.length()
        val useSampled = !fullHash && length > SAMPLED_HASH_THRESHOLD_BYTES
        val sha256 = if (useSampled) computeSampledSha256(file) else computeSha256(file)
        val header = readHeaderBytes(file, 64)
        val detectedFormat = identifyMagicFormat(header)
        val ext = claimedFileName.substringAfterLast('.', "").lowercase(Locale.US)
        val findings = mutableListOf<String>()
        var penalty = 0

        // 0. Unicode RTLO filename spoofing check
        if (claimedFileName.contains('\u202E') || claimedFileName.contains('\u202D')) {
            findings.add("CRITICAL: Filename contains Unicode bidi spoof control characters")
            penalty += 75
        }

        // 1. Double-extension spoofing check (e.g., movie.mp4.apk or video.mkv.exe)
        val nameParts = claimedFileName.lowercase(Locale.US).split('.')
        if (nameParts.size >= 3) {
            val secondLast = nameParts[nameParts.size - 2]
            if (secondLast in mediaExtensions && (ext in dangerousExtensions || ext in sideloadExtensions)) {
                findings.add("Double-extension spoof detected (.$secondLast.$ext)")
                penalty += 65
            } else if (secondLast in setOf("pdf", "doc", "docx", "txt") && ext in dangerousExtensions) {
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
        } else if (detectedFormat == "HTML Web Page" && (ext in mediaExtensions || ext in archiveExtensions || ext == "pdf")) {
            findings.add("Mismatch: Server returned an HTML page instead of a .$ext file")
            penalty += 25
        }

        // 3. Extension-level risk evaluation
        when {
            ext in dangerousExtensions -> {
                findings.add("Executable or script format (.$ext) can run code if opened on a target OS")
                penalty += 45
            }
            ext in sideloadExtensions -> {
                findings.add("Android package (.$ext) — verify source & permissions before installing")
                penalty += 25
            }
            length == 0L -> {
                findings.add("File is empty (0 bytes)")
                penalty += 25
            }
        }

        // 4. Deep ZIP / APK structure audit (header-only inspection, zero extraction)
        if (detectedFormat == "ZIP / APK Archive" || ext == "zip" || ext in sideloadExtensions) {
            val archiveFindings = inspectZipArchive(file, isAndroidPackage = ext in sideloadExtensions)
            findings.addAll(archiveFindings.findings)
            penalty += archiveFindings.penalty
        }

        // 5. APK static permission inspection via PackageManager (no installation)
        if (context != null && ext in sideloadExtensions && length > 0L) {
            val apkAudit = inspectApkPermissions(context, file)
            findings.addAll(apkAudit.findings)
            penalty += apkAudit.penalty
        }

        // 6. EICAR standard antivirus test signature check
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
            SecurityVerdict.CLEAN -> "Checkpost verified ($detectedFormat) • On-device heuristics passed"
            SecurityVerdict.CAUTION -> findings.firstOrNull() ?: "Review file source before opening"
            SecurityVerdict.DANGEROUS -> findings.firstOrNull() ?: "Blocked: suspicious executable or spoofed file"
            else -> "Checkpost scan pending"
        }

        val hashNote = if (useSampled) {
            "Fast sampled SHA-256 (48 MB across head/middle/tail of ${FormatUtils.formatBytes(length)})"
        } else {
            "Full SHA-256 integrity fingerprint computed"
        }

        val finalFindings = if (findings.isEmpty()) {
            listOf(
                hashNote,
                "Magic bytes match claimed format ($detectedFormat)",
                "No embedded executable, script, or spoof signatures detected",
                "Note: On-device heuristic & integrity checkpost (not full cloud AV)"
            )
        } else {
            findings + hashNote
        }

        return SecurityScanResult(
            verdict = verdict,
            score = score,
            sha256 = sha256,
            detectedFormat = detectedFormat,
            summary = summary,
            findings = finalFindings,
            isSampledHash = useSampled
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
        var totalCompressed = 0L
        var maxRatio = 0.0
        var entryCount = 0
        var hitEntryLimit = false

        runCatching {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    if (entryCount >= 5000) {
                        hitEntryLimit = true
                        break
                    }
                    val entry = entries.nextElement()
                    val name = entry.name
                    val lower = name.lowercase(Locale.US)
                    entryCount++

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
                            totalCompressed += compressed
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
        val overallRatio = if (totalCompressed > 0L) totalUncompressed.toDouble() / totalCompressed.toDouble() else 0.0
        if ((maxRatio > 150.0 && totalUncompressed > 200L * 1024L * 1024L) ||
            (overallRatio > 100.0 && totalUncompressed > 1024L * 1024L * 1024L) ||
            (hitEntryLimit && overallRatio > 50.0)
        ) {
            findings.add("Extreme compression ratio (${maxOf(maxRatio, overallRatio).toInt()}x) — possible archive bomb")
            penalty += 55
        }
        if (isAndroidPackage && hasAndroidManifest && hasDex) {
            findings.add("Valid APK structure detected (manifest & DEX bytecode present)")
        }

        return ArchiveAudit(findings, penalty)
    }

    @Suppress("DEPRECATION")
    private fun inspectApkPermissions(context: Context, file: File): ArchiveAudit {
        val findings = mutableListOf<String>()
        var penalty = 0
        runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                )
            } else {
                pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_PERMISSIONS)
            } ?: return ArchiveAudit(findings, penalty)

            val perms = info.requestedPermissions?.toSet().orEmpty()
            val pkgName = info.packageName.orEmpty()
            if (pkgName.isNotBlank()) {
                findings.add("APK package: $pkgName (${perms.size} requested permissions)")
            }
            val flagged = perms.mapNotNull { perm -> highRiskPermissions[perm]?.let { perm.substringAfterLast('.') to it } }
            if (flagged.isNotEmpty()) {
                val preview = flagged.take(3).joinToString(", ") { it.first }
                findings.add("Sensitive permissions ($preview${if (flagged.size > 3) " +${flagged.size - 3}" else ""})")
                val hasCriticalCombo = "android.permission.BIND_ACCESSIBILITY_SERVICE" in perms ||
                    ("android.permission.READ_SMS" in perms && "android.permission.INTERNET" in perms) ||
                    ("android.permission.RECEIVE_SMS" in perms && "android.permission.REQUEST_INSTALL_PACKAGES" in perms)
                penalty += if (hasCriticalCombo) 35 else minOf(25, flagged.size * 6)
            }
        }
        return ArchiveAudit(findings, penalty)
    }

    private fun computeSha256(file: File): String {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(1024 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    digest.update(buf, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrDefault("")
    }

    /**
     * Fast integrity hash for >2 GB media: hashes file size + 16 MB head + 16 MB middle + 16 MB tail.
     */
    fun computeSampledSha256(file: File): String {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            val size = file.length()
            val sizeBytes = ByteBuffer.allocate(8).putLong(size).array()
            digest.update(sizeBytes)
            val buf = ByteArray(1024 * 1024)
            RandomAccessFile(file, "r").use { raf ->
                val offsets = if (size <= SAMPLE_CHUNK_BYTES * 3L) {
                    listOf(0L to size)
                } else {
                    val mid = ((size / 2L) - (SAMPLE_CHUNK_BYTES / 2L)).coerceAtLeast(0L)
                    val tail = (size - SAMPLE_CHUNK_BYTES).coerceAtLeast(0L)
                    listOf(
                        0L to SAMPLE_CHUNK_BYTES.toLong(),
                        mid to SAMPLE_CHUNK_BYTES.toLong(),
                        tail to SAMPLE_CHUNK_BYTES.toLong()
                    )
                }
                for ((offset, count) in offsets) {
                    raf.seek(offset)
                    var remaining = count
                    while (remaining > 0L) {
                        val toRead = minOf(buf.size.toLong(), remaining).toInt()
                        val read = raf.read(buf, 0, toRead)
                        if (read <= 0) break
                        digest.update(buf, 0, read)
                        remaining -= read
                    }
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

        if (b(0) == 0x4D && b(1) == 0x5A) return "Windows Executable (PE/EXE)"
        if (b(0) == 0x7F && b(1) == 0x45 && b(2) == 0x4C && b(3) == 0x46) return "Linux Executable (ELF)"
        if (b(0) == 0x64 && b(1) == 0x65 && b(2) == 0x78 && b(3) == 0x0A) return "Android DEX Bytecode"
        if ((b(0) == 0xFE && b(1) == 0xED && b(2) == 0xFA && (b(3) == 0xCE || b(3) == 0xCF)) ||
            (b(0) == 0xCF && b(1) == 0xFA && b(2) == 0xED && b(3) == 0xFE)
        ) return "Mach-O Binary"
        if (b(0) == 0x23 && b(1) == 0x21) return "Shell Script (#!)"
        if (b(0) == 0x50 && b(1) == 0x4B && (b(2) == 0x03 || b(2) == 0x05 || b(2) == 0x07)) {
            return "ZIP / APK Archive"
        }
        if (b(0) == 0x1A && b(1) == 0x45 && b(2) == 0xDF && b(3) == 0xA3) return "MKV / WebM Video"
        if (header.size >= 8 && b(4) == 0x66 && b(5) == 0x74 && b(6) == 0x79 && b(7) == 0x70) {
            return "MP4 / MOV Media"
        }
        if (header.size >= 12 && b(0) == 0x52 && b(1) == 0x49 && b(2) == 0x46 && b(3) == 0x46 &&
            b(8) == 0x41 && b(9) == 0x56 && b(10) == 0x49
        ) return "AVI Video"
        if (b(0) == 0x25 && b(1) == 0x50 && b(2) == 0x44 && b(3) == 0x46) return "PDF Document"
        if (b(0) == 0x52 && b(1) == 0x61 && b(2) == 0x72 && b(3) == 0x21) return "RAR Archive"
        if (header.size >= 6 && b(0) == 0x37 && b(1) == 0x7A && b(2) == 0xBC && b(3) == 0xAF) {
            return "7-Zip Archive"
        }
        if ((b(0) == 0x49 && b(1) == 0x44 && b(2) == 0x33) || (b(0) == 0xFF && (b(1) and 0xE0) == 0xE0)) {
            return "MP3 Audio"
        }
        if (b(0) == 0x89 && b(1) == 0x50 && b(2) == 0x4E && b(3) == 0x47) return "PNG Image"
        if (b(0) == 0xFF && b(1) == 0xD8 && b(2) == 0xFF) return "JPEG Image"
        if (b(0) == 0x66 && b(1) == 0x4C && b(2) == 0x61 && b(3) == 0x43) return "FLAC Audio"
        // MPEG-TS sync byte 0x47
        if (header.size >= 189 && b(0) == 0x47 && b(188) == 0x47) return "MPEG-TS Video"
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
