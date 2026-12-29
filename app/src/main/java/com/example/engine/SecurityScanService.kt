package com.example.engine

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * Isolated `:scanner` process service for on-device heuristic & integrity checkpost scanning.
 * Prevents heavy archive/APK/hash work from stalling the UI, dropping download threads,
 * or crashing the main AeroDL process.
 */
class SecurityScanService : Service() {

    private val workerExecutor = Executors.newSingleThreadExecutor()
    private lateinit var messenger: Messenger

    private inner class IncomingHandler(looper: Looper) : Handler(looper) {
        override fun handleMessage(msg: Message) {
            if (msg.what != MSG_SCAN_FILE) {
                super.handleMessage(msg)
                return
            }
            val replyTo = msg.replyTo ?: return
            val data = msg.data
            val filePath = data.getString(KEY_FILE_PATH).orEmpty()
            val claimedName = data.getString(KEY_CLAIMED_NAME).orEmpty().ifBlank { File(filePath).name }
            val fullHash = data.getBoolean(KEY_FULL_HASH, false)
            val requestId = data.getInt(KEY_REQUEST_ID, 0)

            workerExecutor.execute {
                val result = try {
                    FileSecurityScanner.scanFileWithContext(
                        context = applicationContext,
                        file = File(filePath),
                        claimedFileName = claimedName,
                        fullHash = fullHash
                    )
                } catch (e: Exception) {
                    SecurityScanResult(
                        verdict = SecurityVerdict.CAUTION,
                        score = 60,
                        sha256 = "",
                        detectedFormat = "Scan Error",
                        summary = "Checkpost isolated error: ${e.message?.take(80) ?: "unknown"}",
                        findings = listOf("Scanner process isolated an unexpected error while inspecting the file.")
                    )
                }

                val replyMsg = Message.obtain(null, MSG_SCAN_RESULT).apply {
                    this.data = Bundle().apply {
                        putInt(KEY_REQUEST_ID, requestId)
                        putString(KEY_VERDICT, result.verdict.name)
                        putInt(KEY_SCORE, result.score)
                        putString(KEY_SHA256, result.sha256)
                        putString(KEY_FORMAT, result.detectedFormat)
                        putString(KEY_SUMMARY, result.summary)
                        putStringArrayList(KEY_FINDINGS, ArrayList(result.findings))
                        putBoolean(KEY_IS_SAMPLED, result.isSampledHash)
                    }
                }
                runCatching { replyTo.send(replyMsg) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        messenger = Messenger(IncomingHandler(Looper.getMainLooper()))
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        workerExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val MSG_SCAN_FILE = 1001
        const val MSG_SCAN_RESULT = 1002

        const val KEY_REQUEST_ID = "req_id"
        const val KEY_FILE_PATH = "file_path"
        const val KEY_CLAIMED_NAME = "claimed_name"
        const val KEY_FULL_HASH = "full_hash"
        const val KEY_VERDICT = "verdict"
        const val KEY_SCORE = "score"
        const val KEY_SHA256 = "sha256"
        const val KEY_FORMAT = "detected_format"
        const val KEY_SUMMARY = "summary"
        const val KEY_FINDINGS = "findings"
        const val KEY_IS_SAMPLED = "is_sampled_hash"
    }
}

/**
 * Coroutine-friendly IPC client for [SecurityScanService] running in `:scanner`.
 * Falls back safely to in-process IO scan if the isolated binding fails/times out.
 */
object SecurityScanClient {
    private const val SCAN_TIMEOUT_MS = 120_000L

    suspend fun scanIsolated(
        context: Context,
        file: File,
        claimedFileName: String = file.name,
        fullHash: Boolean = false
    ): SecurityScanResult = withContext(Dispatchers.IO) {
        val timeoutMs = if (fullHash && file.length() > FileSecurityScanner.SAMPLED_HASH_THRESHOLD_BYTES) {
            10 * 60 * 1000L
        } else {
            SCAN_TIMEOUT_MS
        }

        val ipcResult = withTimeoutOrNull(timeoutMs) {
            bindAndScan(context.applicationContext, file, claimedFileName, fullHash)
        }
        ipcResult ?: FileSecurityScanner.scanFileWithContext(
            context = context.applicationContext,
            file = file,
            claimedFileName = claimedFileName,
            fullHash = fullHash
        )
    }

    private suspend fun bindAndScan(
        appContext: Context,
        file: File,
        claimedFileName: String,
        fullHash: Boolean
    ): SecurityScanResult? = suspendCancellableCoroutine { cont ->
        val replyThread = HandlerThread("AeroScanReply").apply { start() }
        var unbound = false
        var connectionRef: ServiceConnection? = null

        fun cleanup() {
            if (!unbound) {
                unbound = true
                connectionRef?.let { conn -> runCatching { appContext.unbindService(conn) } }
                replyThread.quitSafely()
            }
        }

        val replyMessenger = Messenger(object : Handler(replyThread.looper) {
            override fun handleMessage(msg: Message) {
                if (msg.what == SecurityScanService.MSG_SCAN_RESULT && cont.isActive) {
                    val data = msg.data
                    val verdict = runCatching {
                        SecurityVerdict.valueOf(data.getString(SecurityScanService.KEY_VERDICT).orEmpty())
                    }.getOrDefault(SecurityVerdict.CAUTION)
                    val result = SecurityScanResult(
                        verdict = verdict,
                        score = data.getInt(SecurityScanService.KEY_SCORE, 60),
                        sha256 = data.getString(SecurityScanService.KEY_SHA256).orEmpty(),
                        detectedFormat = data.getString(SecurityScanService.KEY_FORMAT).orEmpty(),
                        summary = data.getString(SecurityScanService.KEY_SUMMARY).orEmpty(),
                        findings = data.getStringArrayList(SecurityScanService.KEY_FINDINGS).orEmpty(),
                        isSampledHash = data.getBoolean(SecurityScanService.KEY_IS_SAMPLED, false)
                    )
                    cleanup()
                    cont.resume(result)
                }
            }
        })

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                if (!cont.isActive) {
                    cleanup()
                    return
                }
                try {
                    val remote = Messenger(service)
                    val req = Message.obtain(null, SecurityScanService.MSG_SCAN_FILE).apply {
                        replyTo = replyMessenger
                        data = Bundle().apply {
                            putInt(SecurityScanService.KEY_REQUEST_ID, 1)
                            putString(SecurityScanService.KEY_FILE_PATH, file.absolutePath)
                            putString(SecurityScanService.KEY_CLAIMED_NAME, claimedFileName)
                            putBoolean(SecurityScanService.KEY_FULL_HASH, fullHash)
                        }
                    }
                    remote.send(req)
                } catch (_: Exception) {
                    cleanup()
                    if (cont.isActive) cont.resume(null)
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                cleanup()
                if (cont.isActive) cont.resume(null)
            }

            override fun onBindingDied(name: ComponentName?) {
                cleanup()
                if (cont.isActive) cont.resume(null)
            }
        }
        connectionRef = connection

        cont.invokeOnCancellation { cleanup() }

        val bound = runCatching {
            appContext.bindService(
                Intent(appContext, SecurityScanService::class.java),
                connection,
                Context.BIND_AUTO_CREATE
            )
        }.getOrDefault(false)

        if (!bound) {
            cleanup()
            if (cont.isActive) cont.resume(null)
        }
    }
}
