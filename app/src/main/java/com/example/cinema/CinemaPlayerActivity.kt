package com.example.cinema

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.audiofx.AudioEffect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.Surface
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.AeroThemePrefs
import kotlinx.coroutines.delay

/**
 * Aero Cinema — Flagship OLED Video Player Activity.
 * Supports GPU enhancement shaders, gesture HUD, PiP RemoteActions, external subtitles,
 * background audio handoff, and stream header forwarding.
 */
class CinemaPlayerActivity : ComponentActivity() {

    private var activeSurfaceView: SurfaceView? = null
    private var activeDecoderSurface: Surface? = null
    private val launchedForDirectPlaybackState = mutableStateOf(false)
    private var preLongPressSpeed: Float = 1.0f

    private val pickVideoLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            tryPersistReadPermission(uri)
            CinemaPlayerController.openVideo(this, uri, sourceTag = "Gallery")
        }
    }

    private val browseVideoLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            tryPersistReadPermission(uri)
            CinemaPlayerController.openVideo(this, uri, sourceTag = "Files")
        }
    }

    private val externalSubLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            tryPersistReadPermission(uri)
            CinemaPlayerController.loadExternalSubtitle(this, uri)
        }
    }

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_PLAY_PAUSE -> {
                    CinemaPlayerController.playPauseToggle()
                    updatePipParamsIfSupported()
                }
                ACTION_PIP_REWIND -> CinemaPlayerController.seekBy(-10_000L)
                ACTION_PIP_FORWARD -> CinemaPlayerController.seekBy(10_000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val filter = IntentFilter().apply {
            addAction(ACTION_PIP_PLAY_PAUSE)
            addAction(ACTION_PIP_REWIND)
            addAction(ACTION_PIP_FORWARD)
        }
        ContextCompat.registerReceiver(this, pipActionReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        CinemaPlayerController.ensurePlayer(this)
        CinemaNetworkBooster.ensureLoaded(this)
        VideoEnhancerEngine.ensureLoaded(this)
        CinemaPlayerController.refreshLibrary(this)
        handleIncomingIntent(intent)

        val activeTheme = AeroThemePrefs.load(this)

        setContent {
            AeroCinemaTheme(themeId = activeTheme) {
                CinemaRootScreen(
                    onFinishActivity = { finish() },
                    onPickVideo = {
                        pickVideoLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                        )
                    },
                    onBrowseFiles = {
                        browseVideoLauncher.launch(arrayOf("video/*"))
                    },
                    onLoadExternalSubtitle = {
                        externalSubLauncher.launch(arrayOf("*/*"))
                    },
                    onOpenSystemEq = { launchSystemEqualizer() },
                    onEnterPip = { enterPipModeCompat() },
                    onEnterBackgroundAudio = {
                        CinemaPlayerController.enterBackgroundAudioMode(this)
                        moveTaskToBack(true)
                    },
                    onRotateScreen = { toggleOrientation() },
                    onScreenshot = {
                        CinemaPlayerController.captureScreenshot(this, activeSurfaceView)
                    },
                    onReadBrightness = { readWindowBrightness() },
                    onSetBrightness = { setWindowBrightness(it) },
                    onReadUnifiedVolume = { CinemaPlayerController.readUnifiedVolumePercent(this) },
                    onSetUnifiedVolume = { CinemaPlayerController.applyUnifiedVolume(this, it) },
                    onSurfaceReady = { sv -> activeSurfaceView = sv },
                    onSurfaceDispose = { sv -> if (activeSurfaceView === sv) activeSurfaceView = null },
                    onDecoderSurfaceReady = { surf ->
                        activeDecoderSurface = surf
                        runOnUiThread {
                            if (!CinemaPlayerController.uiState.value.isBackgroundAudio) {
                                CinemaPlayerController.attachVideoSurface(surf)
                            }
                        }
                    },
                    onDecoderSurfaceReleased = { surf ->
                        if (activeDecoderSurface === surf) activeDecoderSurface = null
                        runOnUiThread { CinemaPlayerController.detachVideoSurface(surf) }
                    },
                    onLongPressSpeed = { active ->
                        if (active) {
                            preLongPressSpeed = CinemaPlayerController.uiState.value.playbackSpeed
                            CinemaPlayerController.setPlaybackSpeed(2.0f, persist = false)
                        } else {
                            CinemaPlayerController.setPlaybackSpeed(preLongPressSpeed, persist = false)
                        }
                    },
                    onUpdateSystemBars = { immersive -> applyImmersiveSystemBars(immersive) },
                    onUpdateKeepScreenOn = { keepOn ->
                        if (keepOn) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                    },
                    onPipParamsRefresh = { updatePipParamsIfSupported() },
                    launchedDirectly = launchedForDirectPlaybackState.value
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        val state = CinemaPlayerController.uiState.value
        if (state.isBackgroundAudio) {
            CinemaPlayerController.exitBackgroundAudioMode(this)
            activeDecoderSurface?.let { CinemaPlayerController.attachVideoSurface(it) }
        }
        CinemaPlayerController.refreshLibrary(this)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val state = CinemaPlayerController.uiState.value
        if (state.currentVideo != null && state.isPlaying && !state.isBackgroundAudio && !state.isLocked) {
            enterPipModeCompat()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        CinemaPlayerController.setInPip(isInPictureInPictureMode)
    }

    override fun onStop() {
        super.onStop()
        val state = CinemaPlayerController.uiState.value
        if (!isInPictureInPictureMode && !state.isBackgroundAudio && !isChangingConfigurations) {
            CinemaPlayerController.pause()
            CinemaPlayerController.persistCurrentProgress()
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(pipActionReceiver) } catch (_: Exception) {}
        if (!isChangingConfigurations && !CinemaPlayerController.uiState.value.isBackgroundAudio) {
            CinemaPlayerController.persistCurrentProgress()
            CinemaPlayerController.pause()
        }
        super.onDestroy()
    }

    private fun launchSystemEqualizer() {
        runCatching {
            val eqIntent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, CinemaPlayerController.getAudioSessionId())
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MOVIE)
            }
            startActivity(eqIntent)
        }.onFailure {
            CinemaPlayerController.showToast("System equalizer unavailable on this device")
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val explicitUri = intent.getStringExtra(EXTRA_VIDEO_URI)?.trim()
        val explicitTitle = intent.getStringExtra(EXTRA_VIDEO_TITLE)?.trim()
        val explicitSource = intent.getStringExtra(EXTRA_SOURCE_TAG)?.trim().orEmpty().ifBlank { "AeroDL" }
        val explicitReferer = intent.getStringExtra(EXTRA_REFERER)?.trim()
        val explicitOrigin = intent.getStringExtra(EXTRA_ORIGIN)?.trim()
        val explicitCookie = intent.getStringExtra(EXTRA_COOKIE)?.trim()
        val explicitUa = intent.getStringExtra(EXTRA_USER_AGENT)?.trim()
        val resumeFromSaved = intent.getBooleanExtra(EXTRA_RESUME, true)

        if (!explicitUri.isNullOrEmpty()) {
            launchedForDirectPlaybackState.value = true
            CinemaPlayerController.openVideo(
                context = this,
                uri = Uri.parse(explicitUri),
                title = explicitTitle,
                sourceTag = explicitSource,
                resumeFromSaved = resumeFromSaved,
                streamUserAgent = explicitUa,
                refererUrl = explicitReferer,
                originUrl = explicitOrigin,
                cookieHeader = explicitCookie
            )
            return
        }

        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val data = intent.data ?: return
                launchedForDirectPlaybackState.value = true
                CinemaPlayerController.openVideo(
                    context = this,
                    uri = data,
                    title = explicitTitle,
                    sourceTag = if (data.scheme?.startsWith("http", true) == true) "Stream" else "External",
                    resumeFromSaved = resumeFromSaved,
                    streamUserAgent = explicitUa,
                    refererUrl = explicitReferer,
                    originUrl = explicitOrigin,
                    cookieHeader = explicitCookie
                )
            }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (streamUri != null) {
                    launchedForDirectPlaybackState.value = true
                    CinemaPlayerController.openVideo(this, streamUri, sourceTag = "Shared")
                } else {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                    if (sharedText.startsWith("http://", true) || sharedText.startsWith("https://", true)) {
                        launchedForDirectPlaybackState.value = true
                        CinemaPlayerController.openVideo(this, Uri.parse(sharedText), sourceTag = "Stream")
                    }
                }
            }
        }
    }

    private fun tryPersistReadPermission(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
    }

    private fun readWindowBrightness(): Float {
        val current = window.attributes.screenBrightness
        return if (current in 0.01f..1.0f) current else 0.55f
    }

    private fun setWindowBrightness(fraction: Float) {
        val attrs = window.attributes
        attrs.screenBrightness = fraction.coerceIn(0.01f, 1.0f)
        window.attributes = attrs
    }

    private fun toggleOrientation() {
        requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun applyImmersiveSystemBars(immersive: Boolean) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (immersive) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun buildPipParams(): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val state = CinemaPlayerController.uiState.value
        val w = state.videoWidth.takeIf { it > 0 } ?: 16
        val h = state.videoHeight.takeIf { it > 0 } ?: 9
        val ratioFloat = (w.toFloat() / h.toFloat()).coerceIn(0.45f, 2.35f)
        val aspectRatio = Rational((ratioFloat * 1000).toInt(), 1000)

        val rewPending = PendingIntent.getBroadcast(
            this, 201, Intent(ACTION_PIP_REWIND).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val togglePending = PendingIntent.getBroadcast(
            this, 202, Intent(ACTION_PIP_PLAY_PAUSE).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val fwdPending = PendingIntent.getBroadcast(
            this, 203, Intent(ACTION_PIP_FORWARD).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val actions = listOf(
            RemoteAction(
                Icon.createWithResource(this, android.R.drawable.ic_media_rew),
                "-10s", "Rewind 10 seconds", rewPending
            ),
            RemoteAction(
                Icon.createWithResource(
                    this,
                    if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                ),
                if (state.isPlaying) "Pause" else "Play",
                if (state.isPlaying) "Pause video" else "Play video",
                togglePending
            ),
            RemoteAction(
                Icon.createWithResource(this, android.R.drawable.ic_media_ff),
                "+10s", "Forward 10 seconds", fwdPending
            )
        )

        return PictureInPictureParams.Builder()
            .setAspectRatio(aspectRatio)
            .setActions(actions)
            .build()
    }

    private fun updatePipParamsIfSupported() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                buildPipParams()?.let { setPictureInPictureParams(it) }
            } catch (_: Exception) {}
        }
    }

    private fun enterPipModeCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val params = buildPipParams() ?: return
                enterPictureInPictureMode(params)
            } catch (_: Exception) {
                CinemaPlayerController.showToast("Picture-in-Picture unavailable on this device")
            }
        } else {
            CinemaPlayerController.showToast("Picture-in-Picture requires Android 8+")
        }
    }

    companion object {
        const val EXTRA_VIDEO_URI = "cinema_video_uri"
        const val EXTRA_VIDEO_TITLE = "cinema_video_title"
        const val EXTRA_SOURCE_TAG = "cinema_source_tag"
        const val EXTRA_REFERER = "cinema_referer"
        const val EXTRA_ORIGIN = "cinema_origin"
        const val EXTRA_COOKIE = "cinema_cookie"
        const val EXTRA_USER_AGENT = "cinema_user_agent"
        const val EXTRA_RESUME = "cinema_resume"

        private const val ACTION_PIP_PLAY_PAUSE = "com.example.cinema.PIP_PLAY_PAUSE"
        private const val ACTION_PIP_REWIND = "com.example.cinema.PIP_REWIND"
        private const val ACTION_PIP_FORWARD = "com.example.cinema.PIP_FORWARD"

        fun launch(
            context: Context,
            videoUri: String? = null,
            title: String? = null,
            sourceTag: String = "AeroDL",
            referer: String? = null,
            origin: String? = null,
            cookies: String? = null,
            userAgent: String? = null,
            resumeFromSaved: Boolean = true
        ) {
            val intent = Intent(context, CinemaPlayerActivity::class.java).apply {
                if (!videoUri.isNullOrBlank()) {
                    putExtra(EXTRA_VIDEO_URI, videoUri)
                    if (videoUri.startsWith("content://", true)) {
                        clipData = ClipData.newRawUri("cinema_video", Uri.parse(videoUri))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                if (!title.isNullOrBlank()) putExtra(EXTRA_VIDEO_TITLE, title)
                putExtra(EXTRA_SOURCE_TAG, sourceTag)
                if (!referer.isNullOrBlank()) putExtra(EXTRA_REFERER, referer)
                if (!origin.isNullOrBlank()) putExtra(EXTRA_ORIGIN, origin)
                if (!cookies.isNullOrBlank()) putExtra(EXTRA_COOKIE, cookies)
                if (!userAgent.isNullOrBlank()) putExtra(EXTRA_USER_AGENT, userAgent)
                putExtra(EXTRA_RESUME, resumeFromSaved)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            context.startActivity(intent)
        }
    }
}

@Composable
private fun CinemaRootScreen(
    onFinishActivity: () -> Unit,
    onPickVideo: () -> Unit,
    onBrowseFiles: () -> Unit,
    onLoadExternalSubtitle: () -> Unit,
    onOpenSystemEq: () -> Unit,
    onEnterPip: () -> Unit,
    onEnterBackgroundAudio: () -> Unit,
    onRotateScreen: () -> Unit,
    onScreenshot: () -> Unit,
    onReadBrightness: () -> Float,
    onSetBrightness: (Float) -> Unit,
    onReadUnifiedVolume: () -> Int,
    onSetUnifiedVolume: (Int) -> Int,
    onSurfaceReady: (SurfaceView) -> Unit,
    onSurfaceDispose: (SurfaceView) -> Unit,
    onDecoderSurfaceReady: (Surface) -> Unit,
    onDecoderSurfaceReleased: (Surface) -> Unit,
    onLongPressSpeed: (Boolean) -> Unit,
    onUpdateSystemBars: (Boolean) -> Unit,
    onUpdateKeepScreenOn: (Boolean) -> Unit,
    onPipParamsRefresh: () -> Unit,
    launchedDirectly: Boolean
) {
    val state by CinemaPlayerController.uiState.collectAsStateWithLifecycle()
    val enhanceState by VideoEnhancerEngine.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val isPlayingScreen = state.currentVideo != null || state.isResolvingStream
    var hudVisible by remember { mutableStateOf(true) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(isPlayingScreen) {
        onUpdateSystemBars(isPlayingScreen)
        if (isPlayingScreen) {
            hudVisible = true
            lastInteractionMs = System.currentTimeMillis()
        }
    }

    LaunchedEffect(state.isPlaying, isPlayingScreen) {
        onUpdateKeepScreenOn(isPlayingScreen && state.isPlaying)
        if (isPlayingScreen) onPipParamsRefresh()
    }

    LaunchedEffect(hudVisible, lastInteractionMs, state.isPlaying, state.activeSheet, state.isLocked) {
        if (hudVisible && isPlayingScreen && state.isPlaying && state.activeSheet == CinemaSheet.NONE) {
            delay(3_800L)
            hudVisible = false
        }
    }

    BackHandler(enabled = isPlayingScreen || state.activeSheet != CinemaSheet.NONE) {
        when {
            state.activeSheet != CinemaSheet.NONE -> CinemaPlayerController.setActiveSheet(CinemaSheet.NONE)
            state.isLocked -> {
                hudVisible = true
                lastInteractionMs = System.currentTimeMillis()
                CinemaPlayerController.showToast("Screen is locked — tap Unlock")
            }
            launchedDirectly -> {
                CinemaPlayerController.closeCurrentVideo(context)
                onFinishActivity()
            }
            else -> CinemaPlayerController.closeCurrentVideo(context)
        }
    }

    if (!isPlayingScreen) {
        AeroCinemaHubContent(
            state = state,
            onBack = onFinishActivity,
            onPickVideo = onPickVideo,
            onBrowseFiles = onBrowseFiles,
            onOpenUrlStream = { CinemaPlayerController.setActiveSheet(CinemaSheet.URL_STREAM) },
            onPlayItem = { item ->
                CinemaPlayerController.openVideo(
                    context = context,
                    uri = Uri.parse(item.uri),
                    title = item.title,
                    sourceTag = item.sourceTag,
                    resumeFromSaved = true,
                    streamUserAgent = item.userAgent,
                    refererUrl = item.refererUrl,
                    originUrl = item.originUrl
                )
            },
            onRemoveRecent = { item ->
                CinemaPlayerController.removeHistoryItem(context, item.uri)
            }
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                val density = LocalDensity.current
                val (targetW, targetH) = CinemaMath.computeSurfaceBox(
                    containerW = constraints.maxWidth.toFloat(),
                    containerH = constraints.maxHeight.toFloat(),
                    videoW = state.videoWidth,
                    videoH = state.videoHeight,
                    mode = state.aspectMode
                )
                val wDp = with(density) { targetW.toDp() }
                val hDp = with(density) { targetH.toDp() }

                val surfaceViewRef = remember { mutableStateOf<VideoEnhancerGLSurfaceView?>(null) }
                DisposableEffect(Unit) {
                    onDispose {
                        surfaceViewRef.value?.let {
                            it.releaseResources()
                            onSurfaceDispose(it)
                        }
                    }
                }

                AndroidView(
                    factory = { ctx ->
                        VideoEnhancerGLSurfaceView(
                            context = ctx,
                            onDecoderSurfaceReady = onDecoderSurfaceReady,
                            onDecoderSurfaceReleased = onDecoderSurfaceReleased
                        ).apply {
                            surfaceViewRef.value = this
                            applyState(enhanceState, state.videoWidth, state.videoHeight)
                            onSurfaceReady(this)
                        }
                    },
                    update = { view ->
                        view.applyState(enhanceState, state.videoWidth, state.videoHeight)
                    },
                    modifier = Modifier
                        .size(wDp, hDp)
                        .graphicsLayer {
                            scaleX = state.zoomScale
                            scaleY = state.zoomScale
                            translationX = state.panX
                            translationY = state.panY
                        }
                )
            }

            CinemaGestureLayer(
                state = state,
                onSingleTap = {
                    hudVisible = !hudVisible
                    lastInteractionMs = System.currentTimeMillis()
                },
                onReadBrightness = onReadBrightness,
                onSetBrightness = onSetBrightness,
                onReadUnifiedVolume = onReadUnifiedVolume,
                onSetUnifiedVolume = onSetUnifiedVolume,
                onSeekCommit = { targetMs -> CinemaPlayerController.seekTo(targetMs) },
                onDoubleTapSeek = { forward -> CinemaPlayerController.seekBy(if (forward) 10_000L else -10_000L) },
                onLongPressSpeed = onLongPressSpeed,
                onZoomPanChange = { scale, px, py -> CinemaPlayerController.setZoomAndPan(scale, px, py) },
                onOverlayChange = { ov -> CinemaPlayerController.setGestureOverlay(ov) }
            )

            CinemaPlayerOverlay(
                state = state,
                hudVisible = hudVisible,
                onInteraction = {
                    hudVisible = true
                    lastInteractionMs = System.currentTimeMillis()
                },
                onBackToHub = {
                    CinemaPlayerController.closeCurrentVideo(context)
                    if (launchedDirectly) onFinishActivity()
                },
                onPlayPause = { CinemaPlayerController.playPauseToggle() },
                onSeekBy = { CinemaPlayerController.seekBy(it) },
                onSeekTo = { CinemaPlayerController.seekTo(it) },
                onStepFrame = { CinemaPlayerController.stepFrame(it) },
                onToggleLock = {
                    CinemaPlayerController.setLocked(!state.isLocked)
                    hudVisible = true
                    lastInteractionMs = System.currentTimeMillis()
                },
                onCycleAspect = { CinemaPlayerController.cycleAspectMode() },
                onOpenSheet = { CinemaPlayerController.setActiveSheet(it) },
                onScreenshot = onScreenshot,
                onEnterPip = onEnterPip,
                onEnterBackgroundAudio = onEnterBackgroundAudio,
                onToggleCodecStats = { CinemaPlayerController.toggleCodecStats() },
                onRotateScreen = onRotateScreen,
                onOpenSystemEq = onOpenSystemEq,
                onRetryError = {
                    val v = state.currentVideo
                    if (v != null) {
                        CinemaPlayerController.openVideo(
                            context = context,
                            uri = Uri.parse(v.uri),
                            title = v.title,
                            sourceTag = v.sourceTag,
                            resumeFromSaved = true,
                            streamUserAgent = v.userAgent,
                            refererUrl = v.refererUrl,
                            originUrl = v.originUrl
                        )
                    } else {
                        CinemaPlayerController.dismissError()
                    }
                },
                enhanceState = enhanceState,
                onToggleEnhance = {
                    val toast = VideoEnhancerEngine.toggle(context)
                    CinemaPlayerController.showToast(toast)
                },
                onSelectEnhanceMode = { mode ->
                    val toast = VideoEnhancerEngine.setMode(context, mode)
                    CinemaPlayerController.showToast(toast)
                }
            )
        }
    }

    CinemaProSheets(
        state = state,
        onDismiss = { CinemaPlayerController.setActiveSheet(CinemaSheet.NONE) },
        onSelectAudioTrack = { CinemaPlayerController.selectAudioTrack(it) },
        onSelectSubtitleTrack = { CinemaPlayerController.selectSubtitleTrack(it) },
        onLoadExternalSubtitle = onLoadExternalSubtitle,
        onSubtitleScaleChange = { CinemaPlayerController.setSubtitleScale(it) },
        onSubtitleDelayAdjust = { CinemaPlayerController.adjustSubtitleDelay(it) },
        onSubtitleDelayReset = { CinemaPlayerController.resetSubtitleDelay() },
        onSubtitleBgOpacityChange = { CinemaPlayerController.setSubtitleBgOpacity(it) },
        onSpeedChange = { CinemaPlayerController.setPlaybackSpeed(it) },
        onSetLoopA = { CinemaPlayerController.setAbLoopPointA() },
        onSetLoopB = { CinemaPlayerController.setAbLoopPointB() },
        onClearLoop = { CinemaPlayerController.clearAbLoop() },
        onVolumeBoostChange = { CinemaPlayerController.setVolumeBoostPercent(it) },
        onSleepTimerMinutes = { CinemaPlayerController.setSleepTimerMinutes(it) },
        onSleepEndOfVideo = { CinemaPlayerController.setSleepEndOfVideo(it) },
        onOpenSystemEq = {
            CinemaPlayerController.setActiveSheet(CinemaSheet.NONE)
            onOpenSystemEq()
        },
        onSubmitStreamUrl = { url ->
            CinemaPlayerController.openVideo(
                context = context,
                uri = Uri.parse(url),
                sourceTag = "Stream",
                resumeFromSaved = false
            )
        }
    )
}

@Composable
private fun AeroCinemaHubContent(
    state: CinemaUiState,
    onBack: () -> Unit,
    onPickVideo: () -> Unit,
    onBrowseFiles: () -> Unit,
    onOpenUrlStream: () -> Unit,
    onPlayItem: (CinemaVideoItem) -> Unit,
    onRemoveRecent: (CinemaVideoItem) -> Unit
) {
    val colors = LocalCinemaColors.current
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(colors.hubBgStart, colors.hubBgMid, colors.hubBgEnd))
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.glassSurface,
                    border = BorderStroke(1.dp, colors.glassBorder)
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = colors.title)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Aero Cinema", style = MaterialTheme.typography.headlineSmall, color = colors.title)
                    Text("GPU-Enhanced HDR Player & HLS Streamer", style = MaterialTheme.typography.bodySmall, color = colors.subtitle)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HubActionTile("Gallery", Icons.Rounded.VideoLibrary, onPickVideo, Modifier.weight(1f))
                HubActionTile("Files", Icons.Rounded.FolderOpen, onBrowseFiles, Modifier.weight(1f))
                HubActionTile("URL Stream", Icons.Rounded.Link, onOpenUrlStream, Modifier.weight(1f))
            }
        }

        if (state.recentVideos.isNotEmpty()) {
            item {
                Text("Continue Watching", style = MaterialTheme.typography.titleMedium, color = colors.title)
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.recentVideos, key = { it.uri }) { item ->
                        var thumb by remember(item.uri) { mutableStateOf<Bitmap?>(VideoThumbnailCache.peekThumbnail(item.uri)) }
                        LaunchedEffect(item.uri) {
                            if (thumb == null) {
                                thumb = VideoThumbnailCache.load(context, item.uri, item.positionMs).thumbnail
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.glassSurface,
                            border = BorderStroke(1.dp, colors.glassBorder),
                            modifier = Modifier
                                .width(200.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { onPlayItem(item) }
                        ) {
                            Column {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .background(colors.glassElevated),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (thumb != null && !thumb!!.isRecycled) {
                                        Image(
                                            bitmap = thumb!!.asImageBitmap(),
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Movie, contentDescription = null, tint = colors.accent.copy(alpha = 0.7f), modifier = Modifier.size(32.dp))
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))))
                                    )
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume", tint = Color.White, modifier = Modifier.size(34.dp))
                                    if (item.progressFraction > 0f) {
                                        LinearProgressIndicator(
                                            progress = { item.progressFraction },
                                            color = colors.accent,
                                            trackColor = Color.White.copy(alpha = 0.2f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(3.dp)
                                                .align(Alignment.BottomCenter)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, style = MaterialTheme.typography.titleSmall, color = colors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = if (item.durationMs > 0L) {
                                                "${CinemaMath.formatTimecode(item.positionMs)} / ${CinemaMath.formatTimecode(item.durationMs)}"
                                            } else item.sourceTag,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.subtitle
                                        )
                                    }
                                    IconButton(onClick = { onRemoveRecent(item) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", tint = colors.subtitle, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (state.downloadedVideos.isNotEmpty()) {
            item {
                Text("Downloaded Videos", style = MaterialTheme.typography.titleMedium, color = colors.title)
            }
            items(state.downloadedVideos, key = { it.uri }) { item ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.glassSurface,
                    border = BorderStroke(1.dp, colors.glassBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onPlayItem(item) }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Movie, contentDescription = null, tint = colors.accent, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, color = colors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val meta = listOfNotNull(
                                item.resolutionLabel.takeIf { it.isNotBlank() },
                                CinemaMath.formatFileSize(item.sizeBytes).takeIf { it.isNotBlank() }
                            ).joinToString(" · ")
                            Text(meta.ifBlank { item.sourceTag }, style = MaterialTheme.typography.labelSmall, color = colors.subtitle)
                        }
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = colors.accent)
                    }
                }
            }
        } else if (state.recentVideos.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.glassSurface,
                    border = BorderStroke(1.dp, colors.glassBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.Movie, contentDescription = null, tint = colors.accent, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Pick a video or paste a stream URL", style = MaterialTheme.typography.titleSmall, color = colors.title)
                        Text("Supports MP4, MKV, HLS (.m3u8), DASH (.mpd), and external SRT/VTT subtitles.", style = MaterialTheme.typography.bodySmall, color = colors.subtitle)
                    }
                }
            }
        }
    }
}

@Composable
private fun HubActionTile(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalCinemaColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.glassSurface,
        border = BorderStroke(1.dp, colors.glassBorder),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = label, tint = colors.accent, modifier = Modifier.size(22.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = colors.title, maxLines = 1)
        }
    }
}
