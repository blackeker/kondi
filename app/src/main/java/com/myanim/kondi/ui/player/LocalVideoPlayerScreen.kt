package com.myanim.kondi.ui.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.util.TypedValue
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeMute
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.myanim.kondi.data.local.KondiDatabase
import com.myanim.kondi.data.local.WatchHistory
import com.myanim.kondi.ui.theme.AccentBlue
import com.myanim.kondi.ui.theme.Neutral800
import com.myanim.kondi.ui.theme.Neutral900
import com.myanim.kondi.ui.theme.SurfaceDark
import com.myanim.kondi.ui.theme.TextPrimary
import com.myanim.kondi.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class PlayerGestureMode {
    NONE,
    LONG_PRESS_2X,
    SEEK,
    BRIGHTNESS,
    VOLUME
}

data class TrackItem(
    val group: Tracks.Group,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean
)

enum class ScreenOrientationState(val title: String) {
    SENSOR_LANDSCAPE("Yatay (Otomatik)"),
    PORTRAIT("Dikey"),
    UNSPECIFIED("Sistem Sensörü")
}

/**
 * Gelişmiş, hareket kontrollü ve sinema modlu video oynatıcı.
 *
 * Özellikler:
 * - Gerçek Tam Ekran (Immersive sticky mode: Durum ve navigasyon çubuklarını gizler)
 * - Ekran Yönü Kilidi (Yatay / Dikey / Otomatik sensör)
 * - Dokunma / Çocuk Kilidi (Touch Lock: Yanlışlıkla basmaları engeller)
 * - PiP (Picture-in-Picture: Küçük yüzen pencere)
 * - Kaldığı Yerden Devam Etme (İzleme geçmişi ve pozisyon hatırlama)
 * - Ses Güçlendirme (LoudnessEnhancer ile %200'e kadar ses yükseltme)
 * - Harici Altyazı Ekleme (.srt, .vtt) & Yan Dosyaları Otomatik Algılama
 * - Altyazı Boyut Ayarı (Küçük, Normal, Büyük, Çok Büyük)
 * - Uyku Zamanlayıcısı (Sleep Timer: 15, 30, 45, 60 dk)
 * - Uzun basılı tutunca 2X hızlandırma
 * - Sol taraf dikey kaydırma: Ekran parlaklığı
 * - Sağ taraf dikey kaydırma: Ses seviyesi (%0 - %200 Boost)
 * - Yatay kaydırma: Hızlı sarma (Seek Scrubbing)
 * - Çift dokunma: Sol (-10 sn) / Sağ (+10 sn)
 */
@UnstableApi
@Composable
fun LocalVideoPlayerScreen(
    mediaUri: String,
    title: String,
    onBack: () -> Unit,
    nextEpisodeTitle: String? = null,
    onNextEpisode: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val db = remember { KondiDatabase.getDatabase(context) }
    val historyDao = remember { db.watchHistoryDao() }

    // Activity & System Services
    val activity = remember(context) {
        var ctx = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return@remember ctx
            ctx = ctx.baseContext
        }
        null
    }
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember(audioManager) { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    // Player State
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isBuffering by remember { mutableStateOf(true) }
    var hasStarted by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(true) }
    var currentPosition by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var permanentSpeed by remember { mutableFloatStateOf(1.0f) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }

    // Gesture State
    var is2xActive by remember { mutableStateOf(false) }
    var showBrightnessOverlay by remember { mutableStateOf(false) }
    var brightnessPercent by remember { mutableIntStateOf(50) }
    var showVolumeOverlay by remember { mutableStateOf(false) }
    var volumePercent by remember { mutableIntStateOf(50) } // 0..200 (100 üstü Boost!)
    var showSeekOverlay by remember { mutableStateOf(false) }
    var seekTargetPos by remember { mutableStateOf<Long?>(null) }
    var seekDeltaMs by remember { mutableLongStateOf(0L) }
    var doubleTapIndicator by remember { mutableStateOf<String?>(null) }
    var doubleTapSide by remember { mutableStateOf<String?>(null) }
    var doubleTapSeconds by remember { mutableIntStateOf(0) }
    var lastDoubleTapTime by remember { mutableLongStateOf(0L) }
    var showControls by remember { mutableStateOf(true) }

    // Touch Lock State
    var isTouchLocked by remember { mutableStateOf(false) }
    var showUnlockButton by remember { mutableStateOf(false) }

    // Next Episode Auto-play Overlay State
    var isNextDismissed by remember { mutableStateOf(false) }
    var nextCountdown by remember { mutableIntStateOf(5) }
    var showNextEpisodeOverlay by remember { mutableStateOf(false) }

    // Orientation State
    var orientationState by remember { mutableStateOf(ScreenOrientationState.SENSOR_LANDSCAPE) }

    // Dialogs
    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var sleepTimerRemainingMin by remember { mutableStateOf<Int?>(null) }

    // Geri tuşu ve jest yönetimi
    BackHandler {
        when {
            isTouchLocked -> {
                showUnlockButton = true
                Toast.makeText(context, "Ekran kilitli! Kilidi açmak için kilit simgesine dokunun", Toast.LENGTH_SHORT).show()
            }
            showAudioDialog -> showAudioDialog = false
            showSubtitleDialog -> showSubtitleDialog = false
            showSpeedDialog -> showSpeedDialog = false
            showSleepTimerDialog -> showSleepTimerDialog = false
            showNextEpisodeOverlay -> showNextEpisodeOverlay = false
            else -> onBack()
        }
    }
    var audioTracks by remember { mutableStateOf<List<TrackItem>>(emptyList()) }
    var subtitleTracks by remember { mutableStateOf<List<TrackItem>>(emptyList()) }
    var isSubtitleDisabled by remember { mutableStateOf(false) }
    var subtitleFontSizeSp by remember { mutableFloatStateOf(18f) }

    // External Subtitles
    val dynamicSubtitleConfigs = remember { mutableStateListOf<MediaItem.SubtitleConfiguration>() }

    // Player Reference
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    // Automatic Sidecar Subtitle Finder (Aynı klasördeki .srt / .vtt dosyalarını bulur)
    val sidecarSubtitles = remember(mediaUri) {
        findSidecarSubtitles(mediaUri)
    }

    // Media3 ExoPlayer Instance
    val player = remember(mediaUri) {
        val uri = toPlayableUri(mediaUri)
        val allSubs = mutableListOf<MediaItem.SubtitleConfiguration>().apply {
            addAll(sidecarSubtitles)
            addAll(dynamicSubtitleConfigs)
        }
        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .setSubtitleConfigurations(allSubs)
            .build()

        ExoPlayer.Builder(context).build().apply {
            setMediaItem(mediaItem)
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguage("tur")
                .setPreferredTextLanguage("tur")
                .build()
            prepare()
            playWhenReady = true
        }
    }

    // Loudness Enhancer for Volume Boost (101% - 200%)
    val loudnessEnhancer = remember(player) {
        try {
            LoudnessEnhancer(player.audioSessionId).apply { enabled = true }
        } catch (_: Exception) {
            null
        }
    }

    // Harici Altyazı Dosyası Seçici (.srt, .vtt)
    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri ->
        if (pickedUri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    pickedUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}

            val fileName = pickedUri.lastPathSegment ?: "Harici Altyazı"
            val mime = if (fileName.endsWith(".vtt", ignoreCase = true)) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP
            val config = MediaItem.SubtitleConfiguration.Builder(pickedUri)
                .setMimeType(mime)
                .setLanguage("tr")
                .setLabel("Harici: ${fileName.substringAfterLast("/")}")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()

            dynamicSubtitleConfigs.add(config)

            // Mevcut pozisyonu kaybetmeden yeni altyazıyı ekle
            val currentPos = player.currentPosition
            val playState = player.playWhenReady
            val currentItem = player.currentMediaItem
            if (currentItem != null) {
                val updatedSubtitles = mutableListOf<MediaItem.SubtitleConfiguration>().apply {
                    addAll(sidecarSubtitles)
                    addAll(dynamicSubtitleConfigs)
                }
                val updatedItem = currentItem.buildUpon()
                    .setSubtitleConfigurations(updatedSubtitles)
                    .build()
                player.setMediaItem(updatedItem, currentPos)
                player.playWhenReady = playState
            }

            Toast.makeText(context, "Altyazı eklendi!", Toast.LENGTH_SHORT).show()
        }
    }

    // Gerçek Tam Ekran (Immersive Mode) & Ekran Yönü Yönetimi
    DisposableEffect(activity) {
        val window = activity?.window
        if (window != null) {
            val insetsController = WindowCompat.getInsetsController(window, window.decorView)
            insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        }
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        onDispose {
            val win = activity?.window
            if (win != null) {
                val insetsController = WindowCompat.getInsetsController(win, win.decorView)
                insetsController.show(WindowInsetsCompat.Type.systemBars())
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Kaldığı Yerden Devam Etme (Auto-Resume from History)
    LaunchedEffect(mediaUri) {
        try {
            val history = withContext(Dispatchers.IO) { historyDao.getHistoryItem(mediaUri) }
            if (history != null && history.positionMs > 5000L && (history.durationMs == 0L || history.positionMs < history.durationMs - 15000L)) {
                player.seekTo(history.positionMs)
                Toast.makeText(context, "Kaldığınız yerden devam ediliyor (${formatTime(history.positionMs)})", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {}
    }

    // Pozisyon Güncelleme ve İzleme Geçmişini Otomatik Kaydetme Loop'u (10 sn'de bir DB kaydı)
    LaunchedEffect(player, isPlaying) {
        var lastSavedSec = 0L
        while (isActive) {
            currentPosition = player.currentPosition
            duration = player.duration.coerceAtLeast(0L)

            // Sonraki bölüm geri sayımı tetikleme (kalan süre <= 25 sn)
            if (!isNextDismissed && onNextEpisode != null && duration > 30_000L) {
                val remainingMs = duration - currentPosition
                if (remainingMs in 1L..25_000L && !showNextEpisodeOverlay) {
                    showNextEpisodeOverlay = true
                }
            }

            val currentSec = currentPosition / 1000L
            if (duration > 0L && currentPosition > 2000L && isPlaying && (currentSec - lastSavedSec >= 10L)) {
                lastSavedSec = currentSec
                withContext(Dispatchers.IO) {
                    try {
                        historyDao.insertHistory(
                            WatchHistory(
                                videoUrl = mediaUri,
                                title = title,
                                animeUrl = "",
                                posterUrl = null,
                                positionMs = currentPosition,
                                durationMs = duration,
                                source = "PLAYER"
                            )
                        )
                    } catch (_: Exception) {}
                }
            }
            delay(1000L)
        }
    }

    // Uyku Zamanlayıcısı (Sleep Timer) - Süre dolunca videoyu duraklatır
    LaunchedEffect(sleepTimerRemainingMin) {
        val min = sleepTimerRemainingMin ?: return@LaunchedEffect
        if (min > 0) {
            delay(min * 60 * 1000L)
            player.pause()
            Toast.makeText(context, "Uyku zamanlayıcısı: Oynatma durduruldu", Toast.LENGTH_LONG).show()
            sleepTimerRemainingMin = null
        }
    }

    // Kontrolleri Otomatik Gizleme (Auto-Hide Controls)
    LaunchedEffect(showControls, isPlaying, isTouchLocked) {
        if (showControls && isPlaying && !isTouchLocked) {
            delay(4500L)
            showControls = false
        }
    }

    // Kilit Açma Butonunu Otomatik Gizleme
    LaunchedEffect(showUnlockButton) {
        if (showUnlockButton) {
            delay(3500L)
            showUnlockButton = false
        }
    }

    // Track Listener
    fun updateTracksList() {
        val aTracks = mutableListOf<TrackItem>()
        val sTracks = mutableListOf<TrackItem>()
        val tracks = player.currentTracks

        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val lang = format.language?.uppercase() ?: "BİLİNMİYOR"
                    val label = format.label ?: when (format.language?.lowercase()) {
                        "tr", "tur" -> "Türkçe (Dublaj/Ses)"
                        "en", "eng" -> "İngilizce (Orijinal Ses)"
                        "ja", "jpn" -> "Japonca (Orijinal Ses)"
                        else -> "Ses Parçası ${aTracks.size + 1} ($lang)"
                    }
                    aTracks.add(TrackItem(group, i, label, group.isTrackSelected(i)))
                }
            } else if (group.type == C.TRACK_TYPE_TEXT) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val lang = format.language?.uppercase() ?: "BİLİNMİYOR"
                    val label = format.label ?: when (format.language?.lowercase()) {
                        "tr", "tur" -> "Türkçe Altyazı"
                        "en", "eng" -> "İngilizce Altyazı"
                        else -> "Altyazı ${sTracks.size + 1} ($lang)"
                    }
                    sTracks.add(TrackItem(group, i, label, group.isTrackSelected(i)))
                }
            }
        }
        audioTracks = aTracks
        subtitleTracks = sTracks
        isSubtitleDisabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
    }

    // Sonraki Bölüm Otomatik Geçiş Geri Sayımı
    LaunchedEffect(showNextEpisodeOverlay) {
        if (showNextEpisodeOverlay) {
            nextCountdown = 5
            while (nextCountdown > 0) {
                delay(1000L)
                if (!showNextEpisodeOverlay) break
                nextCountdown--
            }
            if (showNextEpisodeOverlay && !isNextDismissed) {
                showNextEpisodeOverlay = false
                onNextEpisode?.invoke()
            }
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                hasStarted = playbackState == Player.STATE_READY
                duration = player.duration.coerceAtLeast(0L)
                if (playbackState == Player.STATE_ENDED) {
                    if (!isNextDismissed && onNextEpisode != null) {
                        showNextEpisodeOverlay = true
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onTracksChanged(tracks: Tracks) {
                updateTracksList()
            }

            override fun onPlayerError(error: PlaybackException) {
                errorMessage = "Video oynatılamadı: ${error.errorCodeName}"
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            loudnessEnhancer?.release()
            player.release()
        }
    }

    // PiP Moduna Geçiş
    fun enterPiP() {
        showControls = false
        isTouchLocked = false
        doubleTapSide = null
        showSeekOverlay = false
        showBrightnessOverlay = false
        showVolumeOverlay = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val w = player.videoSize.width
                val h = player.videoSize.height
                val aspect = if (w > 0 && h > 0) {
                    val ratio = w.toFloat() / h.toFloat()
                    when {
                        ratio < 0.41841f -> Rational(418, 1000)
                        ratio > 2.39f -> Rational(2390, 1000)
                        else -> Rational(w, h)
                    }
                } else {
                    Rational(16, 9)
                }
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(aspect)
                    .build()
                activity?.enterPictureInPictureMode(params)
            } catch (_: Exception) {
                activity?.enterPictureInPictureMode()
            }
        } else {
            Toast.makeText(context, "PiP modu bu cihaz sürümünde desteklenmiyor", Toast.LENGTH_SHORT).show()
        }
    }

    // Parlaklık ve Ses Yardımcıları
    fun getCurrentBrightness(): Float {
        val lp = activity?.window?.attributes
        return if (lp != null && lp.screenBrightness >= 0f) {
            lp.screenBrightness
        } else {
            0.5f
        }
    }

    fun setBrightness(brightness: Float) {
        activity?.let { act ->
            val lp = act.window.attributes
            lp.screenBrightness = brightness.coerceIn(0.01f, 1.0f)
            act.window.attributes = lp
        }
    }

    // Ses ve Boost (%0 - %200) Ayarı
    fun setVolumeAndBoost(targetPercent: Int) {
        val clamped = targetPercent.coerceIn(0, 200)
        volumePercent = clamped

        if (clamped <= 100) {
            val vol = (clamped * maxVolume / 100).coerceIn(0, maxVolume)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, vol, 0)
            try {
                loudnessEnhancer?.setTargetGain(0)
            } catch (_: Exception) {}
        } else {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxVolume, 0)
            // 101% - 200% aralığında +18dB (1800mB) ses yükseltme
            val boostFraction = (clamped - 100) / 100f
            val gainMilliBels = (boostFraction * 1800).toInt()
            try {
                loudnessEnhancer?.setTargetGain(gainMilliBels)
            } catch (_: Exception) {}
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Player Surface (Media3 PlayerView)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    this.resizeMode = resizeMode
                    this.subtitleView?.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleFontSizeSp)
                    playerViewRef = this
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = {
                it.player = player
                it.resizeMode = resizeMode
                it.subtitleView?.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleFontSizeSp)
            }
        )

        // Gesture Overlay Layer (Eğer kilitliyse jestleri devre dışı bırakır)
        var lastTapTime by remember { mutableLongStateOf(0L) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isTouchLocked) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downTime = System.currentTimeMillis()
                        val startX = down.position.x
                        val startY = down.position.y
                        val screenWidth = size.width
                        val screenHeight = size.height

                        // KİLİTLİ DURUM: Sadece kilit açma butonunu tetikler
                        if (isTouchLocked) {
                            showUnlockButton = true
                            return@awaitEachGesture
                        }

                        var mode = PlayerGestureMode.NONE
                        var initialSeekPos = player.currentPosition
                        val totalDuration = player.duration.coerceAtLeast(1L)
                        val initialBrightness = getCurrentBrightness()
                        val currentStreamVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val initialVolPercent = volumePercent.coerceAtLeast(currentStreamVol * 100 / maxVolume)

                        var longPressJob: Job? = null
                        if (player.isPlaying) {
                            longPressJob = scope.launch {
                                delay(320L)
                                mode = PlayerGestureMode.LONG_PRESS_2X
                                is2xActive = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                player.setPlaybackSpeed(2.0f)
                            }
                        }

                        var isDragStarted = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break

                            if (!change.pressed) {
                                break // Parmağı kaldırdı
                            }

                            val totalDx = change.position.x - startX
                            val totalDy = change.position.y - startY

                            if (mode == PlayerGestureMode.LONG_PRESS_2X) {
                                change.consume()
                                continue
                            }

                            if (!isDragStarted) {
                                val distanceSquared = totalDx * totalDx + totalDy * totalDy
                                val touchSlop = 18f
                                if (distanceSquared > touchSlop * touchSlop) {
                                    isDragStarted = true
                                    longPressJob?.cancel()

                                    if (kotlin.math.abs(totalDx) > kotlin.math.abs(totalDy)) {
                                        mode = PlayerGestureMode.SEEK
                                        initialSeekPos = player.currentPosition
                                    } else {
                                        if (startX < screenWidth / 2f) {
                                            mode = PlayerGestureMode.BRIGHTNESS
                                        } else {
                                            mode = PlayerGestureMode.VOLUME
                                        }
                                    }
                                }
                            }

                            if (isDragStarted) {
                                change.consume()
                                when (mode) {
                                    PlayerGestureMode.SEEK -> {
                                        val deltaSec = ((totalDx / screenWidth) * 90f).toLong()
                                        val deltaMs = deltaSec * 1000L
                                        val target = (initialSeekPos + deltaMs).coerceIn(0L, totalDuration)
                                        seekTargetPos = target
                                        seekDeltaMs = deltaMs
                                        showSeekOverlay = true
                                    }
                                    PlayerGestureMode.BRIGHTNESS -> {
                                        val deltaPercent = -(totalDy / screenHeight)
                                        val newBrightness = (initialBrightness + deltaPercent).coerceIn(0.01f, 1.0f)
                                        setBrightness(newBrightness)
                                        brightnessPercent = (newBrightness * 100).toInt()
                                        showBrightnessOverlay = true
                                    }
                                    PlayerGestureMode.VOLUME -> {
                                        val deltaPercent = -(totalDy / screenHeight) * 160f
                                        val newVolPercent = (initialVolPercent + deltaPercent).toInt().coerceIn(0, 200)
                                        setVolumeAndBoost(newVolPercent)
                                        showVolumeOverlay = true
                                    }
                                    else -> {}
                                }
                            }
                        }

                        longPressJob?.cancel()

                        // Jest Bitişi
                        if (mode == PlayerGestureMode.LONG_PRESS_2X) {
                            is2xActive = false
                            player.setPlaybackSpeed(permanentSpeed)
                        } else if (mode == PlayerGestureMode.SEEK) {
                            seekTargetPos?.let { target ->
                                player.seekTo(target)
                            }
                            showSeekOverlay = false
                            seekTargetPos = null
                        } else if (mode == PlayerGestureMode.BRIGHTNESS) {
                            scope.launch {
                                delay(1000L)
                                showBrightnessOverlay = false
                            }
                        } else if (mode == PlayerGestureMode.VOLUME) {
                            scope.launch {
                                delay(1000L)
                                showVolumeOverlay = false
                            }
                        } else if (!isDragStarted) {
                            // Tap event
                            val tapDuration = System.currentTimeMillis() - downTime
                            if (tapDuration < 300L) {
                                val now = System.currentTimeMillis()
                                if (now - lastTapTime < 320L) {
                                    // Çift dokunma atlama (+10 / -10)
                                    val isRight = startX >= screenWidth / 2f
                                    if (isRight) {
                                        val newPos = (player.currentPosition + 10_000L).coerceAtMost(totalDuration)
                                        player.seekTo(newPos)
                                        if (doubleTapSide == "RIGHT" && (now - lastDoubleTapTime < 800L)) {
                                            doubleTapSeconds += 10
                                        } else {
                                            doubleTapSide = "RIGHT"
                                            doubleTapSeconds = 10
                                        }
                                    } else {
                                        val newPos = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                                        player.seekTo(newPos)
                                        if (doubleTapSide == "LEFT" && (now - lastDoubleTapTime < 800L)) {
                                            doubleTapSeconds += 10
                                        } else {
                                            doubleTapSide = "LEFT"
                                            doubleTapSeconds = 10
                                        }
                                    }
                                    lastDoubleTapTime = now
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch {
                                        delay(750L)
                                        if (System.currentTimeMillis() - lastDoubleTapTime >= 700L) {
                                            doubleTapSide = null
                                            doubleTapSeconds = 0
                                        }
                                    }
                                    lastTapTime = 0L
                                } else {
                                    lastTapTime = now
                                    showControls = !showControls
                                }
                            }
                        }
                    }
                }
        )

        // 2X Speed Indicator (Basılı tutunca üst bildirim)
        AnimatedVisibility(
            visible = is2xActive,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 60.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.8f))
                    .border(1.dp, Color(0xFFFF1A1A).copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Default.FastForward, contentDescription = null, tint = Color(0xFFFF1A1A), modifier = Modifier.size(20.dp))
                Text("2X HIZ", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Double Tap YouTube Style Ripple Overlay
        AnimatedVisibility(
            visible = doubleTapSide != null,
            enter = fadeIn(animationSpec = tween(150)),
            exit = fadeOut(animationSpec = tween(250)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (doubleTapSide == "LEFT") {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(0.42f)
                            .align(Alignment.CenterStart)
                            .clip(RoundedCornerShape(topEnd = 160.dp, bottomEnd = 160.dp))
                            .background(Color.White.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FastRewind,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(38.dp)
                            )
                            Text(
                                text = "-$doubleTapSeconds sn",
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = 16.sp
                            )
                        }
                    }
                } else if (doubleTapSide == "RIGHT") {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(0.42f)
                            .align(Alignment.CenterEnd)
                            .clip(RoundedCornerShape(topStart = 160.dp, bottomStart = 160.dp))
                            .background(Color.White.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FastForward,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(38.dp)
                            )
                            Text(
                                text = "+$doubleTapSeconds sn",
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = 16.sp
                            )
                        }
                    }
                }
            }
        }

        // Brightness Indicator Overlay (Sol Orta)
        AnimatedVisibility(
            visible = showBrightnessOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 28.dp)
        ) {
            GestureSliderOverlay(
                icon = if (brightnessPercent > 50) Icons.Default.BrightnessHigh else Icons.Default.BrightnessMedium,
                label = "Parlaklık",
                percent = brightnessPercent,
                accentColor = AccentBlue
            )
        }

        // Volume Indicator Overlay (Sağ Orta - %200 Boost Destekli)
        AnimatedVisibility(
            visible = showVolumeOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 28.dp)
        ) {
            val isBoost = volumePercent > 100
            val volIcon = when {
                volumePercent <= 0 -> Icons.Default.VolumeMute
                volumePercent < 50 -> Icons.Default.VolumeDown
                else -> Icons.Default.VolumeUp
            }
            GestureSliderOverlay(
                icon = volIcon,
                label = if (isBoost) "⚡ BOOST" else "Ses",
                percent = volumePercent,
                accentColor = if (isBoost) Color(0xFFFFB800) else AccentBlue,
                maxVal = 200
            )
        }

        // Seek Scrub Indicator Overlay (Orta)
        AnimatedVisibility(
            visible = showSeekOverlay && seekTargetPos != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            seekTargetPos?.let { target ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.85f))
                        .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 24.dp, vertical = 16.dp)
                ) {
                    val isForward = seekDeltaMs >= 0L
                    Icon(
                        imageVector = if (isForward) Icons.Default.FastForward else Icons.Default.FastRewind,
                        contentDescription = null,
                        tint = if (isForward) Color(0xFF10B981) else Color(0xFFFF1A1A),
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "${formatTime(target)} / ${formatTime(duration)}",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val deltaSec = seekDeltaMs / 1000
                    val deltaFormatted = if (deltaSec >= 0) "+${formatTime(seekDeltaMs)}" else "-${formatTime(-seekDeltaMs)}"
                    Text(
                        text = "[$deltaFormatted]",
                        color = if (isForward) Color(0xFF10B981) else Color(0xFFFF1A1A),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Buffering Indicator
        if (isBuffering && !hasStarted) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AccentBlue, strokeWidth = 3.dp)
            }
        }

        // Kilitliyken Ekrana Basılınca Çıkan "KİLİDİ AÇ" Butonu
        AnimatedVisibility(
            visible = isTouchLocked && showUnlockButton,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 40.dp)
        ) {
            Button(
                onClick = {
                    isTouchLocked = false
                    showUnlockButton = false
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    Toast.makeText(context, "Ekran kilidi açıldı", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color.Black.copy(alpha = 0.85f)),
                border = BorderStroke(1.dp, Color(0xFF10B981)),
                shape = RoundedCornerShape(24.dp)
            ) {
                Icon(Icons.Default.LockOpen, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("KİLİDİ AÇ", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }

        // Oynatıcı Kontrolleri (Üst Bar, Merkez Butonlar, Alt SeekBar)
        AnimatedVisibility(
            visible = showControls && !isTouchLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Üst Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Geri",
                            tint = Color.White
                        )
                    }
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
                    )

                    // Dokunma Kilidi Butonu (Lock)
                    IconButton(onClick = {
                        isTouchLocked = true
                        showControls = false
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        Toast.makeText(context, "Ekran kilitlendi 🔒", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.Lock, contentDescription = "Dokunma Kilidi", tint = Color.White)
                    }

                    // PiP (Resim içinde Resim) Butonu
                    IconButton(onClick = { enterPiP() }) {
                        Icon(Icons.Default.PictureInPicture, contentDescription = "PiP Modu", tint = Color.White)
                    }

                    // Ekran Yönü Kilidi (Landscape / Portrait)
                    IconButton(onClick = {
                        orientationState = when (orientationState) {
                            ScreenOrientationState.SENSOR_LANDSCAPE -> {
                                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                ScreenOrientationState.PORTRAIT
                            }
                            ScreenOrientationState.PORTRAIT -> {
                                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
                                ScreenOrientationState.UNSPECIFIED
                            }
                            ScreenOrientationState.UNSPECIFIED -> {
                                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                ScreenOrientationState.SENSOR_LANDSCAPE
                            }
                        }
                        Toast.makeText(context, orientationState.title, Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.ScreenRotation, contentDescription = "Ekran Yönü", tint = Color.White)
                    }

                    // Dublaj & Dil Seçici
                    IconButton(onClick = {
                        updateTracksList()
                        showAudioDialog = true
                    }) {
                        Icon(
                            imageVector = Icons.Default.Audiotrack,
                            contentDescription = "Ses ve Dublaj Seçimi",
                            tint = if (audioTracks.isNotEmpty()) AccentBlue else Color.White
                        )
                    }

                    // Altyazı Seçici
                    IconButton(onClick = {
                        updateTracksList()
                        showSubtitleDialog = true
                    }) {
                        Icon(
                            imageVector = Icons.Default.Subtitles,
                            contentDescription = "Altyazı Seçimi",
                            tint = if (!isSubtitleDisabled && (subtitleTracks.any { it.isSelected } || dynamicSubtitleConfigs.isNotEmpty())) AccentBlue else Color.White
                        )
                    }

                    // Hız Seçici
                    IconButton(onClick = { showSpeedDialog = true }) {
                        Text(
                            text = "${permanentSpeed}x",
                            color = if (permanentSpeed != 1.0f) AccentBlue else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Boyutlandırma (Aspect Ratio: Fit / Zoom / Fill)
                    IconButton(onClick = {
                        resizeMode = when (resizeMode) {
                            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    }) {
                        Icon(
                            imageVector = Icons.Default.AspectRatio,
                            contentDescription = "Boyutlandır",
                            tint = Color.White
                        )
                    }

                    // Uyku Zamanlayıcısı
                    IconButton(onClick = { showSleepTimerDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = "Uyku Zamanlayıcısı",
                            tint = if (sleepTimerRemainingMin != null) AccentBlue else Color.White
                        )
                    }
                }

                // Orta Kontroller: Geri 10sn, Oynat/Duraklat, İleri 10sn
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(40.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            val newPos = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                            player.seekTo(newPos)
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = "10 sn geri", tint = Color.White, modifier = Modifier.size(30.dp))
                    }

                    IconButton(
                        onClick = {
                            if (player.isPlaying) {
                                player.pause()
                            } else {
                                player.play()
                            }
                        },
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(AccentBlue)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Duraklat" else "Oynat",
                            tint = Color.Black,
                            modifier = Modifier.size(42.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            val newPos = (player.currentPosition + 10_000L).coerceAtMost(player.duration.coerceAtLeast(0L))
                            player.seekTo(newPos)
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                    ) {
                        Icon(Icons.Default.Forward10, contentDescription = "10 sn ileri", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                }

                // Alt Bar (Zaman, SeekBar, Uyku Bilgisi)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatTime(currentPosition),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )

                        if (sleepTimerRemainingMin != null) {
                            Text(
                                text = "⏰ Uyku: ${sleepTimerRemainingMin} dk",
                                color = AccentBlue,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            text = formatTime(duration),
                            color = TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Slider(
                        value = if (duration > 0L) (currentPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f,
                        onValueChange = { fraction ->
                            currentPosition = (fraction * duration).toLong()
                        },
                        onValueChangeFinished = {
                            player.seekTo(currentPosition)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = AccentBlue,
                            activeTrackColor = AccentBlue,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Sonraki Bölüm Otomatik Geçiş & Geri Sayım Overlay'i
        AnimatedVisibility(
            visible = showNextEpisodeOverlay && onNextEpisode != null,
            enter = fadeIn(tween(250)) + slideInVertically(tween(250)) { it / 2 },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = if (showControls) 96.dp else 24.dp)
        ) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF13131C).copy(alpha = 0.95f)),
                modifier = Modifier
                    .widthIn(min = 280.dp, max = 360.dp)
                    .border(1.dp, Color(0xFF3B82F6).copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Dairesel Geri Sayım Göstergesi
                    Box(
                        modifier = Modifier.size(40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            progress = { (nextCountdown.coerceIn(0, 5) / 5f) },
                            modifier = Modifier.fillMaxSize(),
                            color = AccentBlue,
                            trackColor = Color.White.copy(alpha = 0.15f),
                            strokeWidth = 3.dp
                        )
                        Text(
                            text = "$nextCountdown",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }

                    // Bölüm Bilgisi
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Sonraki Bölüm ($nextCountdown sn)",
                            fontSize = 11.sp,
                            color = AccentBlue,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = nextEpisodeTitle ?: "Sıradaki Bölüm",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Hemen İzle Butonu
                    Button(
                        onClick = {
                            showNextEpisodeOverlay = false
                            onNextEpisode?.invoke()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("İzle", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    // İptal Butonu
                    IconButton(
                        onClick = {
                            isNextDismissed = true
                            showNextEpisodeOverlay = false
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "İptal",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Hata Mesajı Katmanı
        errorMessage?.let { message ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.85f))
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(text = message, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
                    Spacer(modifier = Modifier.size(16.dp))
                    TextButton(onClick = onBack) {
                        Text(text = "Geri dön", color = AccentBlue, fontSize = 14.sp)
                    }
                }
            }
        }
    }

    // Audio / Dublaj Seçim Diyaloğu
    if (showAudioDialog) {
        AlertDialog(
            onDismissRequest = { showAudioDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Audiotrack, contentDescription = null, tint = AccentBlue)
                    Text("Ses ve Dublaj Seçimi", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (audioTracks.isEmpty()) {
                        Text("Bu videoda alternatif ses veya dublaj parçası bulunamadı.", color = TextSecondary, fontSize = 13.sp)
                    } else {
                        audioTracks.forEach { track ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (track.isSelected) AccentBlue.copy(alpha = 0.2f) else Neutral900)
                                    .clickable {
                                        player.trackSelectionParameters = player.trackSelectionParameters
                                            .buildUpon()
                                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                            .setOverrideForType(TrackSelectionOverride(track.group.mediaTrackGroup, track.trackIndex))
                                            .build()
                                        updateTracksList()
                                        showAudioDialog = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = track.label,
                                    color = if (track.isSelected) AccentBlue else TextPrimary,
                                    fontWeight = if (track.isSelected) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 13.sp
                                )
                                if (track.isSelected) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAudioDialog = false }) {
                    Text("Kapat", color = TextSecondary)
                }
            },
            containerColor = SurfaceDark
        )
    }

    // Altyazı Seçim & Harici Altyazı Ekleme & Boyut Ayarı Diyaloğu
    if (showSubtitleDialog) {
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Subtitles, contentDescription = null, tint = AccentBlue)
                    Text("Altyazı Ayarları", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Altyazı Kapatma Butonu
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSubtitleDisabled) AccentBlue.copy(alpha = 0.2f) else Neutral900)
                            .clickable {
                                player.trackSelectionParameters = player.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build()
                                updateTracksList()
                                showSubtitleDialog = false
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "❌ Altyazı Kapalı",
                            color = if (isSubtitleDisabled) AccentBlue else TextPrimary,
                            fontWeight = if (isSubtitleDisabled) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 13.sp
                        )
                        if (isSubtitleDisabled) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                        }
                    }

                    // Mevcut Altyazı Parçaları
                    subtitleTracks.forEach { track ->
                        val isChosen = !isSubtitleDisabled && track.isSelected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isChosen) AccentBlue.copy(alpha = 0.2f) else Neutral900)
                            .clickable {
                                player.trackSelectionParameters = player.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(track.group.mediaTrackGroup, track.trackIndex))
                                    .build()
                                updateTracksList()
                                showSubtitleDialog = false
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = track.label,
                            color = if (isChosen) AccentBlue else TextPrimary,
                            fontWeight = if (isChosen) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 13.sp
                        )
                        if (isChosen) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                    // Harici Altyazı Dosyası Ekle (.srt / .vtt)
                    Button(
                        onClick = {
                            subtitlePickerLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Neutral800),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Dosyadan Altyazı Seç (.srt / .vtt)", color = TextPrimary, fontSize = 12.sp)
                    }

                    // Altyazı Boyut Ayarı
                    Text("Altyazı Boyutu:", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "Küçük" to 14f,
                            "Normal" to 18f,
                            "Büyük" to 24f,
                            "Çok Büyük" to 30f
                        ).forEach { (label, size) ->
                            val isSelected = subtitleFontSizeSp == size
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isSelected) AccentBlue else Neutral900)
                                    .clickable {
                                        subtitleFontSizeSp = size
                                        playerViewRef?.subtitleView?.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, size)
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (isSelected) Color.Black else TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleDialog = false }) {
                    Text("Kapat", color = TextSecondary)
                }
            },
            containerColor = SurfaceDark
        )
    }

    // Oynatma Hızı Diyaloğu
    if (showSpeedDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Speed, contentDescription = null, tint = AccentBlue)
                    Text("Oynatma Hızı", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { speed ->
                        val isSelected = permanentSpeed == speed
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) AccentBlue.copy(alpha = 0.2f) else Neutral900)
                                .clickable {
                                    permanentSpeed = speed
                                    player.setPlaybackSpeed(speed)
                                    showSpeedDialog = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${speed}x ${if (speed == 1.0f) "(Normal)" else ""}",
                                color = if (isSelected) AccentBlue else TextPrimary,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 13.sp
                            )
                            if (isSelected) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) {
                    Text("Kapat", color = TextSecondary)
                }
            },
            containerColor = SurfaceDark
        )
    }

    // Uyku Zamanlayıcısı Diyaloğu
    if (showSleepTimerDialog) {
        AlertDialog(
            onDismissRequest = { showSleepTimerDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Timer, contentDescription = null, tint = AccentBlue)
                    Text("Uyku Zamanlayıcısı", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Kapat" to null,
                        "15 Dakika" to 15,
                        "30 Dakika" to 30,
                        "45 Dakika" to 45,
                        "60 Dakika" to 60
                    ).forEach { (label, min) ->
                        val isSelected = sleepTimerRemainingMin == min
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) AccentBlue.copy(alpha = 0.2f) else Neutral900)
                                .clickable {
                                    sleepTimerRemainingMin = min
                                    showSleepTimerDialog = false
                                    Toast.makeText(
                                        context,
                                        if (min == null) "Uyku zamanlayıcısı kapatıldı" else "$min dakika sonra oynatıcı durdurulacak",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) AccentBlue else TextPrimary,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 13.sp
                            )
                            if (isSelected) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepTimerDialog = false }) {
                    Text("Kapat", color = TextSecondary)
                }
            },
            containerColor = SurfaceDark
        )
    }
}

@Composable
private fun GestureSliderOverlay(
    icon: ImageVector,
    label: String,
    percent: Int,
    accentColor: Color = AccentBlue,
    maxVal: Int = 100
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.85f))
            .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 16.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(28.dp))
        Box(
            modifier = Modifier
                .width(8.dp)
                .height(100.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.White.copy(alpha = 0.25f)),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight((percent.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f))
                    .background(accentColor)
            )
        }
        Text(
            text = "$label %$percent",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Yanındaki altyazı dosyalarını otomatik olarak arar (.srt, .vtt, .ass).
 */
internal fun findSidecarSubtitles(filePath: String): List<MediaItem.SubtitleConfiguration> {
    val configs = mutableListOf<MediaItem.SubtitleConfiguration>()
    try {
        val file = File(filePath)
        if (file.exists() && file.isFile) {
            val parent = file.parentFile
            val baseName = file.nameWithoutExtension
            parent?.listFiles()?.forEach { candidate ->
                if (candidate.isFile && candidate.name.startsWith(baseName) && candidate.name != file.name) {
                    val ext = candidate.extension.lowercase()
                    if (ext in listOf("srt", "vtt", "ass", "ssa")) {
                        val mime = when (ext) {
                            "vtt" -> MimeTypes.TEXT_VTT
                            "ass", "ssa" -> MimeTypes.TEXT_SSA
                            else -> MimeTypes.APPLICATION_SUBRIP
                        }
                        val lang = if (candidate.name.contains(".tr.", ignoreCase = true) || candidate.name.endsWith(".tr.$ext", ignoreCase = true)) "tr" else "en"
                        val label = "Otomatik: ${candidate.name}"
                        val config = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(candidate))
                            .setMimeType(mime)
                            .setLanguage(lang)
                            .setLabel(label)
                            .setSelectionFlags(if (lang == "tr") C.SELECTION_FLAG_DEFAULT else 0)
                            .build()
                        configs.add(config)
                    }
                }
            }
        }
    } catch (_: Exception) {}
    return configs
}

/**
 * Ham dosya yollarını ExoPlayer'ın anlayacağı URI biçimine çevirir.
 */
internal fun toPlayableUri(path: String): Uri {
    val trimmed = path.trim()
    return when (resolvePlayableScheme(trimmed)) {
        PlayableScheme.CONTENT, PlayableScheme.FILE, PlayableScheme.REMOTE -> Uri.parse(trimmed)
        PlayableScheme.RAW_PATH -> Uri.fromFile(File(trimmed))
    }
}

internal enum class PlayableScheme { CONTENT, FILE, REMOTE, RAW_PATH }

internal fun resolvePlayableScheme(path: String): PlayableScheme {
    val trimmed = path.trim()
    return when {
        trimmed.startsWith("content://") -> PlayableScheme.CONTENT
        trimmed.startsWith("file://") -> PlayableScheme.FILE
        trimmed.startsWith("http://") || trimmed.startsWith("https://") -> PlayableScheme.REMOTE
        else -> PlayableScheme.RAW_PATH
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000
    val hours = totalSec / 3600
    val minutes = (totalSec % 3600) / 60
    val seconds = totalSec % 60
    return if (hours > 0) {
        String.format("%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%02d:%02d", minutes, seconds)
    }
}
