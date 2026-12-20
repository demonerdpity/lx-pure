package com.lxpure.music.ui.karaoke

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaPlayer
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.lxpure.music.core.karaoke.ActiveAudioDeviceInfo
import com.lxpure.music.core.karaoke.AndroidKaraokeReviewPlayer
import com.lxpure.music.core.karaoke.AndroidKaraokeSession
import com.lxpure.music.core.karaoke.AndroidLatencyDetector
import com.lxpure.music.core.karaoke.KaraokeLocalStore
import com.lxpure.music.core.karaoke.KaraokeMixSettings
import com.lxpure.music.core.karaoke.KaraokePrepJobState
import com.lxpure.music.core.karaoke.KaraokePrepManager
import com.lxpure.music.core.karaoke.KaraokeRecord
import com.lxpure.music.core.karaoke.KaraokeScoreSummary
import com.lxpure.music.core.karaoke.KaraokeScorer
import com.lxpure.music.core.karaoke.KaraokeServerClient
import com.lxpure.music.core.karaoke.LatencyProfile
import com.lxpure.music.core.karaoke.PitchBar
import com.lxpure.music.core.karaoke.PitchTrack
import com.lxpure.music.core.karaoke.PitchVerdict
import com.lxpure.music.core.karaoke.PrepBackend
import com.lxpure.music.core.karaoke.ReverbPreset
import com.lxpure.music.core.karaoke.decodeAudioToStereoF32Pcm
import com.lxpure.music.core.karaoke.encodePcmMixToM4a
import com.lxpure.music.core.karaoke.karaokeSongKey
import com.lxpure.music.core.karaoke.karaokeStemKey
import com.lxpure.music.core.karaoke.runAcousticCalibration
import com.lxpure.music.core.karaoke.separateMidSidePcmFiles
import com.lxpure.music.core.player.AmbientPalette
import com.lxpure.music.domain.model.LyricLine
import com.lxpure.music.domain.model.ParsedLyrics
import com.lxpure.music.domain.model.Track
import com.lxpure.music.ui.theme.FluidAmbientBackground
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class KaraokeStage { PREPARE, SINGING, REVIEW }

enum class MobileKaraokeMode { LOCAL_FAST, AI_FULL }

private enum class StemSource { CLOUD, DEVICE, LOCAL }

private enum class MicPendingAction { START_SINGING, CALIBRATE }

private enum class AiPrepareAction { START, RETRY, REGENERATE }

private data class PreparedKaraokeAssets(
    val accFile: File,
    val vocFile: File,
    val pitchTrack: PitchTrack,
    val stemSource: StemSource,
)

private val KaraokeJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private const val MAX_STEM_CACHE_BYTES = 500L * 1024L * 1024L

private val GlassCardBg = Color(0xFF10141F).copy(alpha = 0.62f)
private val GlassCardBorder = Color.White.copy(alpha = 0.12f)
private val CyanAccent = Color(0xFF38BDF8)
private val TealAccent = Color(0xFF2DD4BF)
private val GoldAccent = Color(0xFFFBBF24)
private val CoralAccent = Color(0xFFFB7185)

@Composable
fun MobileKaraokeScreen(
    track: Track,
    lyrics: ParsedLyrics,
    ambientPalette: AmbientPalette,
    karaokeStore: KaraokeLocalStore,
    resolveAudioFile: suspend () -> File?,
    resolveLyrics: (suspend () -> ParsedLyrics)? = null,
    onShareAudioFile: (File) -> Unit,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit = {},
    prepManager: KaraokePrepManager? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val audioManager = remember(context) {
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val serverClient = remember { KaraokeServerClient() }
    val scope = rememberCoroutineScope()

    val songKey = remember(track.title, track.artist) { karaokeSongKey(track.title, track.artist) }
    val stemKey = remember(songKey, track.durationMs) { karaokeStemKey(songKey, track.durationMs) }
    DisposableEffect(prepManager, stemKey) {
        prepManager?.keepOpen(stemKey)
        onDispose { prepManager?.releaseOpen(stemKey) }
    }

    var resolvedLyrics by remember(track.id) { mutableStateOf(lyrics) }
    LaunchedEffect(lyrics) {
        if (!lyrics.isEmpty) resolvedLyrics = lyrics
    }

    var stage by remember { mutableStateOf(KaraokeStage.PREPARE) }

    // Preload & device state
    var prepareAttempt by remember { mutableIntStateOf(0) }
    val initialPrepJob = remember(stemKey) {
        prepManager?.activeJob?.value?.takeIf { it.stemKey == stemKey && it.error == null }
    }
    val hasInitialAiCache = remember(stemKey) {
        prepManager?.hasValidLocalAiCache(stemKey) == true
    }
    val autoReuseAiOnOpen = initialPrepJob != null || hasInitialAiCache
    var chosenBackend by remember(stemKey) {
        mutableStateOf(prepManager?.savedBackend(stemKey) ?: initialPrepJob?.backend)
    }
    var showBackendChoice by remember { mutableStateOf(false) }
    var pendingAiAction by remember { mutableStateOf<AiPrepareAction?>(null) }
    var selectedMode by remember(stemKey) {
        mutableStateOf(
            if (autoReuseAiOnOpen || karaokeStore.loadConfig().canPrepare) {
                MobileKaraokeMode.AI_FULL
            } else {
                MobileKaraokeMode.LOCAL_FAST
            }
        )
    }
    var hasStartedPrep by remember(stemKey) { mutableStateOf(autoReuseAiOnOpen) }
    var isFastPreparing by remember(stemKey) { mutableStateOf(false) }
    var fastTempDir by remember(stemKey) { mutableStateOf<File?>(null) }
    var showKaraokeConfigDialog by remember { mutableStateOf(false) }
    var rerecordBanner by remember { mutableStateOf<String?>(null) }
    var rerecordBannerNonce by remember { mutableIntStateOf(0) }
    var prepareProgress by remember { mutableFloatStateOf(initialPrepJob?.progress?.coerceIn(0f, 1f) ?: 0f) }
    var prepareStep by remember {
        mutableStateOf(
            initialPrepJob?.step ?: if (autoReuseAiOnOpen) "正在检查本地伴奏缓存…" else "选择伴奏生成方式"
        )
    }
    var prepareError by remember { mutableStateOf<String?>(initialPrepJob?.error) }
    var fallbackNotice by remember {
        mutableStateOf<String?>(
            if (initialPrepJob?.isLocalFallback == true) {
                "云端 AI 服务暂不可用，已无缝切换至本地消音伴奏"
            } else {
                null
            }
        )
    }
    var preparedAssets by remember { mutableStateOf(initialPrepJob?.let { preparedAssetsFromJob(it) }) }
    var activeDevice by remember {
        mutableStateOf(AndroidLatencyDetector.detectActiveOutputDevice(audioManager))
    }
    var latencyMs by remember {
        val dev = AndroidLatencyDetector.detectActiveOutputDevice(audioManager)
        mutableIntStateOf(karaokeStore.getLatency(dev.profileKey)?.latencyMs ?: dev.defaultLatencyMs)
    }
    var isCalibrating by remember { mutableStateOf(false) }
    var calibrationMessage by remember { mutableStateOf<String?>(null) }
    var records by remember(songKey) { mutableStateOf(karaokeStore.listRecords(songKey)) }

    // History audio preview player (MediaPlayer)
    var playingRecordId by remember { mutableStateOf<String?>(null) }
    var historyPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    // Active singing session & temp recording file
    var activeSession by remember { mutableStateOf<AndroidKaraokeSession?>(null) }
    var tempRecFile by remember { mutableStateOf<File?>(null) }
    var sessionNonce by remember { mutableIntStateOf(0) }
    val latestMidiRef = remember { AtomicReference<Float?>(null) }

    var singPositionMs by remember { mutableLongStateOf(0L) }
    var singDurationMs by remember { mutableLongStateOf(track.durationMs) }
    var isSingPaused by remember { mutableStateOf(false) }
    var origVocalVolume by remember { mutableFloatStateOf(0.25f) }
    var lyricOffsetMs by remember { mutableLongStateOf(0L) }
    var countdownValue by remember { mutableStateOf<Int?>(null) }
    var countdownJob by remember { mutableStateOf<Job?>(null) }

    var sungMidi by remember { mutableStateOf<Float?>(null) }
    var hitVerdict by remember { mutableStateOf<PitchVerdict?>(null) }
    var combo by remember { mutableIntStateOf(0) }
    var maxCombo by remember { mutableIntStateOf(0) }
    var liveScore by remember { mutableFloatStateOf(0f) }
    var liveGrade by remember { mutableStateOf("B") }
    var lineGradeBadge by remember { mutableStateOf<String?>(null) }
    var lineGradeNonce by remember { mutableIntStateOf(0) }
    var finalSummary by remember {
        mutableStateOf(KaraokeScoreSummary(0f, 0f, 0f, "B"))
    }
    var sungDurationMs by remember { mutableLongStateOf(0L) }

    // Review player & mix state
    var reviewPlayer by remember { mutableStateOf<AndroidKaraokeReviewPlayer?>(null) }
    var reviewMix by remember { mutableStateOf(KaraokeMixSettings()) }
    var initialReviewOffsetMs by remember { mutableIntStateOf(0) }
    var reviewPositionMs by remember { mutableLongStateOf(0L) }
    var reviewDurationMs by remember { mutableLongStateOf(0L) }
    var isReviewPlaying by remember { mutableStateOf(false) }
    var isSavingWork by remember { mutableStateOf(false) }
    var savedWorkFile by remember { mutableStateOf<File?>(null) }
    var mixDirtySinceSave by remember { mutableStateOf(true) }
    var reviewMessage by remember { mutableStateOf<String?>(null) }

    // Permission helper
    var pendingMicAction by remember { mutableStateOf<MicPendingAction?>(null) }
    var permissionMessage by remember { mutableStateOf<String?>(null) }

    fun stopHistoryPreview() {
        runCatching { historyPlayer?.stop() }
        runCatching { historyPlayer?.release() }
        historyPlayer = null
        playingRecordId = null
    }

    fun closeSingingSession() {
        countdownJob?.cancel()
        countdownJob = null
        countdownValue = null
        runCatching { activeSession?.close() }
        activeSession = null
    }

    fun closeReviewPlayer() {
        runCatching { reviewPlayer?.close() }
        reviewPlayer = null
        isReviewPlaying = false
    }

    fun deleteTempRecFile() {
        tempRecFile?.let { file ->
            runCatching { file.delete() }
        }
        tempRecFile = null
    }

    fun deleteFastTempDir() {
        fastTempDir?.let { dir -> runCatching { dir.deleteRecursively() } }
        fastTempDir = null
    }

    fun triggerAiPrep(force: Boolean, backend: PrepBackend?) {
        hasStartedPrep = true
        prepareError = null
        fallbackNotice = null
        prepareProgress = 0.05f
        prepareStep = if (force) "正在重新生成 AI 伴奏…" else "正在检查本地伴奏缓存…"
        if (force) {
            preparedAssets = null
        }
        if (backend != null) chosenBackend = backend
        val manager = prepManager
        if (manager != null) {
            scope.launch {
                manager.startOrReuse(
                    track = track,
                    forceRegenerate = force,
                    backend = backend,
                    resolveAudio = resolveAudioFile,
                )
            }
        } else {
            val config = karaokeStore.loadConfig()
            if (backend == PrepBackend.DEVICE || !config.isConfigured) {
                hasStartedPrep = false
                prepareProgress = 0f
                prepareStep = "选择伴奏生成方式"
                prepareError = if (backend == PrepBackend.DEVICE) {
                    "手机处理暂不可用，请重新进入 K 歌页面"
                } else {
                    "请先在「设置 → K 歌服务」配置服务器地址与令牌"
                }
            } else {
                prepareAttempt++
            }
        }
    }

    fun openBackendChoice(action: AiPrepareAction) {
        pendingAiAction = action
        showBackendChoice = true
    }

    fun runAiWithBackend(action: AiPrepareAction, backend: PrepBackend) {
        val config = karaokeStore.loadConfig()
        if (backend == PrepBackend.CLOUD && !config.isConfigured) {
            showKaraokeConfigDialog = true
            return
        }
        chosenBackend = backend
        triggerAiPrep(force = action == AiPrepareAction.REGENERATE, backend = backend)
    }

    fun startFastPrepare() {
        if (isFastPreparing) return
        isFastPreparing = true
        prepareError = null
        fallbackNotice = null
        prepareProgress = 0.1f
        prepareStep = "正在获取歌曲音频…"
        deleteFastTempDir()
        val dir = File(context.cacheDir, "karaoke_fast_${System.currentTimeMillis()}")
        scope.launch {
            try {
                val audioFile = withContext(Dispatchers.IO) { resolveAudioFile() }
                if (audioFile == null || !audioFile.isFile) {
                    throw IllegalStateException("未能获取当前歌曲的音频文件，请先缓冲或下载后重试")
                }
                prepareProgress = 0.35f
                prepareStep = "正在解码并分离本地伴奏…"
                withContext(Dispatchers.IO) {
                    dir.mkdirs()
                    val mixPcm = File(dir, "mix.f32")
                    val accPcm = File(dir, "acc.f32")
                    val vocPcm = File(dir, "voc.f32")
                    decodeAudioToStereoF32Pcm(audioFile, mixPcm)
                    separateMidSidePcmFiles(mixPcm, accPcm, vocPcm)
                    runCatching { mixPcm.delete() }
                }
                fastTempDir = dir
                preparedAssets = PreparedKaraokeAssets(
                    accFile = File(dir, "acc.f32"),
                    vocFile = File(dir, "voc.f32"),
                    pitchTrack = PitchTrack(version = 2),
                    stemSource = StemSource.LOCAL,
                )
                prepareProgress = 1f
                prepareStep = "本地极速伴奏已就绪"
            } catch (cancel: CancellationException) {
                runCatching { dir.deleteRecursively() }
                throw cancel
            } catch (t: Throwable) {
                runCatching { dir.deleteRecursively() }
                prepareError = t.message?.ifBlank { null } ?: "本地伴奏生成失败"
                prepareStep = "生成失败"
            } finally {
                isFastPreparing = false
            }
        }
    }

    fun applyPrepJob(job: KaraokePrepJobState?) {
        if (job == null || job.stemKey != stemKey) return
        if (selectedMode != MobileKaraokeMode.AI_FULL) return
        prepareProgress = job.progress.coerceIn(0f, 1f)
        prepareStep = job.step
        prepareError = job.error
        fallbackNotice = if (job.isLocalFallback) {
            "云端 AI 服务暂不可用，已无缝切换至本地消音伴奏"
        } else {
            null
        }
        preparedAssets = preparedAssetsFromJob(job)
    }

    fun enterReviewStage(scorer: KaraokeScorer?, fallbackDurationMs: Long) {
        val session = activeSession
        val recordedDuration = session?.positionMs?.takeIf { it > 0L }
            ?: session?.durationMs?.takeIf { it > 0L }
            ?: fallbackDurationMs
        closeSingingSession()
        finalSummary = scorer?.summary() ?: KaraokeScoreSummary(liveScore, liveScore, liveScore, liveGrade)
        sungDurationMs = recordedDuration
        val clampedLatency = latencyMs.coerceIn(-300, 300)
        initialReviewOffsetMs = clampedLatency
        val initialMix = KaraokeMixSettings(
            accGain = 0.85f,
            vocalGain = 1.0f,
            offsetMs = clampedLatency,
            reverb = ReverbPreset.KTV,
        )
        reviewMix = initialMix
        savedWorkFile = null
        mixDirtySinceSave = true
        reviewMessage = null
        reviewPositionMs = 0L

        val assets = preparedAssets
        val recFile = tempRecFile
        closeReviewPlayer()
        if (assets != null && recFile != null && recFile.isFile) {
            val player = AndroidKaraokeReviewPlayer(
                accPcmFile = assets.accFile,
                recMonoPcmFile = recFile,
                initialMix = initialMix,
            )
            reviewPlayer = player
            reviewDurationMs = player.durationMs
        } else {
            reviewDurationMs = recordedDuration
        }
        stage = KaraokeStage.REVIEW
    }

    fun startSingingNow() {
        val assets = preparedAssets ?: return
        stopHistoryPreview()
        closeReviewPlayer()
        closeSingingSession()
        deleteTempRecFile()

        val recFile = File(context.cacheDir, "karaoke_rec_${System.currentTimeMillis()}.f32")
        tempRecFile = recFile
        latestMidiRef.set(null)

        val session = AndroidKaraokeSession(
            context = context,
            accPcmFile = assets.accFile,
            origVocalPcmFile = assets.vocFile,
            recOutPcmFile = recFile,
            initialAccGain = 0.88f,
            initialOrigVocalGain = origVocalVolume,
            onPitchFrame = { midi -> latestMidiRef.set(midi) },
        )
        activeDevice = session.activeDevice
        activeSession = session
        singPositionMs = 0L
        singDurationMs = session.durationMs.takeIf { it > 0L } ?: track.durationMs
        isSingPaused = false
        sungMidi = null
        hitVerdict = null
        combo = 0
        maxCombo = 0
        liveScore = 0f
        liveGrade = "B"
        lineGradeBadge = null
        sessionNonce++
        stage = KaraokeStage.SINGING

        countdownJob = scope.launch {
            for (n in 3 downTo 1) {
                countdownValue = n
                delay(620L)
            }
            countdownValue = null
            if (stage == KaraokeStage.SINGING && activeSession === session) {
                runCatching { session.play() }.onFailure { err ->
                    permissionMessage = "录音启动失败：${err.message ?: "请检查麦克风权限"}"
                    closeSingingSession()
                    stage = KaraokeStage.PREPARE
                }
            }
        }
    }

    fun runCalibrationNow() {
        if (isCalibrating) return
        stopHistoryPreview()
        isCalibrating = true
        calibrationMessage = "正在播放 3 秒校准声波，请保持环境相对安静…"
        scope.launch {
            val device = AndroidLatencyDetector.detectActiveOutputDevice(audioManager)
            activeDevice = device
            val measured = withContext(Dispatchers.IO) {
                runAcousticCalibration(context, audioManager)
            }
            isCalibrating = false
            if (measured != null) {
                latencyMs = measured
                val profile = LatencyProfile(
                    profileKey = device.profileKey,
                    deviceOs = "android",
                    deviceName = device.displayName,
                    transport = device.transport,
                    latencyMs = measured,
                    calibratedBy = "calibrated",
                    updatedAt = System.currentTimeMillis(),
                )
                withContext(Dispatchers.IO) {
                    karaokeStore.saveLatency(profile)
                    val cfg = karaokeStore.loadConfig()
                    if (cfg.isConfigured) {
                        runCatching { serverClient.pushLatencyProfile(cfg, profile) }
                    }
                }
                calibrationMessage = "校准成功：已将 ${device.displayName} 延迟更新为 ${measured} ms"
            } else {
                calibrationMessage = "未识别到清晰回声，请调大媒体音量或在较安静环境重试"
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val action = pendingMicAction
        pendingMicAction = null
        if (!granted) {
            permissionMessage = "需要授予麦克风权限才能开始演唱或进行声学校准"
            return@rememberLauncherForActivityResult
        }
        permissionMessage = null
        when (action) {
            MicPendingAction.START_SINGING -> startSingingNow()
            MicPendingAction.CALIBRATE -> runCalibrationNow()
            null -> Unit
        }
    }

    fun ensureMicPermissionThen(action: MicPendingAction) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            permissionMessage = null
            when (action) {
                MicPendingAction.START_SINGING -> startSingingNow()
                MicPendingAction.CALIBRATE -> runCalibrationNow()
            }
        } else {
            pendingMicAction = action
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Keep screen on ONLY while singing.
    DisposableEffect(stage, activity) {
        if (stage == KaraokeStage.SINGING) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Release all audio players, sessions, and temporary rec.f32 when leaving screen.
    DisposableEffect(Unit) {
        onDispose {
            stopHistoryPreview()
            closeSingingSession()
            closeReviewPlayer()
            deleteTempRecFile()
            deleteFastTempDir()
        }
    }

    BackHandler {
        stopHistoryPreview()
        closeSingingSession()
        closeReviewPlayer()
        deleteTempRecFile()
        onClose()
    }

    // Stage 1: Device latency detection + history & server sync, plus auto-reuse only when AI prep is ready.
    LaunchedEffect(track.id, prepareAttempt) {
        val reusableJob = prepManager?.activeJob?.value
            ?.takeIf { it.stemKey == stemKey && it.error == null }
        if (reusableJob != null) {
            applyPrepJob(reusableJob)
        } else if (autoReuseAiOnOpen) {
            preparedAssets = null
            prepareError = null
            fallbackNotice = null
            prepareProgress = 0.06f
            prepareStep = "正在准备 AI 完整伴奏…"
        } else if (!hasStartedPrep) {
            preparedAssets = null
            prepareError = null
            fallbackNotice = null
            prepareProgress = 0f
            prepareStep = "选择伴奏生成方式"
        } else {
            preparedAssets = null
            prepareError = null
            fallbackNotice = null
            prepareProgress = 0.06f
            prepareStep = "正在准备伴奏…"
        }

        val lyricsResolver = resolveLyrics
        if (resolvedLyrics.isEmpty && lyricsResolver != null) {
            launch {
                val fetched = try {
                    withContext(Dispatchers.IO) { lyricsResolver() }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Throwable) {
                    ParsedLyrics()
                }
                if (!fetched.isEmpty) resolvedLyrics = fetched
            }
        }

        val detected = AndroidLatencyDetector.detectActiveOutputDevice(audioManager)
        activeDevice = detected
        val localLatency = withContext(Dispatchers.IO) {
            karaokeStore.getLatency(detected.profileKey)?.latencyMs
        }
        latencyMs = localLatency ?: detected.defaultLatencyMs
        records = withContext(Dispatchers.IO) { karaokeStore.listRecords(songKey) }

        val config = withContext(Dispatchers.IO) { karaokeStore.loadConfig() }

        // Background non-blocking sync for records and latency profiles.
        if (config.isConfigured) {
            launch(Dispatchers.IO) {
                runCatching {
                    serverClient.pullRecords(config, 0L).getOrNull()?.let { (_, remoteRecords) ->
                        val localById = karaokeStore.listRecords().associateBy { it.recordId }
                        for (remote in remoteRecords) {
                            if (remote.deleted) {
                                karaokeStore.deleteRecord(remote.recordId)
                            } else {
                                val existing = localById[remote.recordId]
                                if (existing == null || remote.updatedAt >= existing.updatedAt) {
                                    val keepLocalAudio = existing?.localAudioPath
                                        ?.takeIf { File(it).isFile }
                                    karaokeStore.saveRecord(remote.copy(localAudioPath = keepLocalAudio))
                                }
                            }
                        }
                        val refreshed = karaokeStore.listRecords(songKey)
                        withContext(Dispatchers.Main) { records = refreshed }
                    }
                }
                runCatching {
                    serverClient.pullLatencyProfiles(config).getOrNull()?.let { profiles ->
                        for (remote in profiles) {
                            val local = karaokeStore.getLatency(remote.profileKey)
                            if (local == null || remote.updatedAt > local.updatedAt) {
                                karaokeStore.saveLatency(remote)
                            }
                        }
                        val updatedLatency = karaokeStore.getLatency(detected.profileKey)?.latencyMs
                        if (updatedLatency != null) {
                            withContext(Dispatchers.Main) { latencyMs = updatedLatency }
                        }
                    }
                }
            }
        }

        if (prepManager != null) {
            if (autoReuseAiOnOpen) {
                val activeBackend = prepManager.activeJob.value
                    ?.takeIf { it.stemKey == stemKey && it.error == null }
                    ?.backend
                prepManager.startOrReuse(
                    track = track,
                    forceRegenerate = false,
                    backend = activeBackend,
                    resolveAudio = resolveAudioFile,
                )
                if (prepManager.activeJob.value?.stemKey != stemKey) {
                    hasStartedPrep = false
                    prepareProgress = 0f
                    prepareStep = "选择伴奏生成方式"
                }
            }
            launch {
                prepManager.activeJob.collect { job -> applyPrepJob(job) }
            }
            return@LaunchedEffect
        }

        if (!hasStartedPrep || selectedMode != MobileKaraokeMode.AI_FULL) return@LaunchedEffect
        val fallbackConfig = karaokeStore.loadConfig()
        if (chosenBackend == PrepBackend.DEVICE || !fallbackConfig.isConfigured) {
            prepareError = "手机处理暂不可用，请重新进入 K 歌页面"
            return@LaunchedEffect
        }

        try {
            val assets = withContext(Dispatchers.IO) {
                withContext(Dispatchers.Main) {
                    prepareProgress = 0.14f
                    prepareStep = "正在检查本地伴奏缓存…"
                }
                val cacheDir = karaokeStore.stemsCacheDir(stemKey)
                val accFile = File(cacheDir, "acc.f32")
                val vocFile = File(cacheDir, "voc.f32")
                val pitchFile = File(cacheDir, "pitch.json")
                val sourceMarker = File(cacheDir, "source.txt")

                // Cache hit check (cloud AI stems only; stale non-AI caches are purged)
                if (accFile.isFile && accFile.length() > 0L &&
                    vocFile.isFile && vocFile.length() > 0L &&
                    pitchFile.isFile && pitchFile.length() > 0L
                ) {
                    val isCloudCache = runCatching {
                        sourceMarker.readText(Charsets.UTF_8).trim() == "cloud"
                    }.getOrDefault(false)
                    if (!isCloudCache) {
                        karaokeStore.deleteStemCache(stemKey)
                        karaokeStore.stemsCacheDir(stemKey)
                    } else {
                        val cachedPitch = runCatching {
                            KaraokeJson.decodeFromString<PitchTrack>(pitchFile.readText(Charsets.UTF_8))
                        }.getOrNull()
                        if (cachedPitch != null) {
                            val effectivePitch = if (cachedPitch.version < 3 && config.isConfigured) {
                                val pitchUpgradeTmp = File(cacheDir, "pitch.json.tmp")
                                val refreshed = runCatching {
                                    serverClient.downloadStemAsset(config, stemKey, "pitch.json", pitchUpgradeTmp).getOrThrow()
                                    val parsed = KaraokeJson.decodeFromString<PitchTrack>(pitchUpgradeTmp.readText(Charsets.UTF_8))
                                    if (parsed.version >= 3) {
                                        replaceFileAtomically(pitchUpgradeTmp, pitchFile)
                                        parsed
                                    } else {
                                        null
                                    }
                                }.getOrNull()
                                runCatching { pitchUpgradeTmp.delete() }
                                refreshed ?: cachedPitch
                            } else {
                                cachedPitch
                            }
                            cacheDir.setLastModified(System.currentTimeMillis())
                            return@withContext PreparedKaraokeAssets(accFile, vocFile, effectivePitch, StemSource.CLOUD)
                        }
                    }
                }

                if (!config.isConfigured) {
                    throw IllegalStateException("请先在「设置 → K 歌服务」配置服务端地址与访问令牌")
                }

                withContext(Dispatchers.Main) {
                    prepareProgress = 0.26f
                    prepareStep = "正在查询云端 AI 伴奏…"
                }
                val check = serverClient.checkStem(config, stemKey).getOrThrow()
                if (!check.ready) {
                    withContext(Dispatchers.Main) {
                        prepareProgress = 0.32f
                        prepareStep = "正在获取歌曲音频并上传至云端 AI 分离人声…"
                    }
                    val audioFile = resolveAudioFile()
                    if (audioFile == null || !audioFile.isFile) {
                        throw IllegalStateException("未能获取当前歌曲的音频文件，请先缓冲或下载后重试")
                    }
                    val durationSec = (track.durationMs / 1000L).toInt().coerceAtLeast(1)
                    var job = serverClient.prepareStem(
                        config = config,
                        stemKey = stemKey,
                        songKey = songKey,
                        durationSec = durationSec,
                        audioFile = audioFile,
                    ).getOrThrow()

                    var pollCount = 0
                    while (job.status.lowercase(Locale.ROOT) !in setOf("done", "completed", "ready")) {
                        val st = job.status.lowercase(Locale.ROOT)
                        if (st == "failed" || st == "error") {
                            throw IllegalStateException(job.error?.ifBlank { null } ?: "云端 AI 分离失败")
                        }
                        if (pollCount++ > 200) {
                            throw IllegalStateException("云端 AI 分离超时")
                        }
                        withContext(Dispatchers.Main) {
                            prepareProgress = 0.34f + job.progress.coerceIn(0f, 1f) * 0.36f
                            prepareStep = "AI 人声分离中…"
                        }
                        delay(1500L)
                        if (job.jobId.isNotBlank()) {
                            job = serverClient.pollJob(config, job.jobId).getOrThrow()
                        } else {
                            val recheck = serverClient.checkStem(config, stemKey).getOrThrow()
                            if (recheck.ready) break
                        }
                    }
                }

                val accM4a = File(cacheDir, "accompaniment.m4a")
                val vocM4a = File(cacheDir, "vocals.m4a")
                val pitchTmp = File(cacheDir, "pitch.json.tmp")
                val accTmp = File(cacheDir, "acc.f32.tmp")
                val vocTmp = File(cacheDir, "voc.f32.tmp")
                try {
                    withContext(Dispatchers.Main) {
                        prepareProgress = 0.74f
                        prepareStep = "正在下载云端 AI 伴奏与音高数据…"
                    }
                    serverClient.downloadStemAsset(config, stemKey, "accompaniment.m4a", accM4a).getOrThrow()
                    serverClient.downloadStemAsset(config, stemKey, "vocals.m4a", vocM4a).getOrThrow()
                    serverClient.downloadStemAsset(config, stemKey, "pitch.json", pitchTmp).getOrThrow()

                    withContext(Dispatchers.Main) {
                        prepareProgress = 0.86f
                        prepareStep = "正在解码伴奏与人声音轨…"
                    }
                    decodeAudioToStereoF32Pcm(accM4a, accTmp)
                    decodeAudioToStereoF32Pcm(vocM4a, vocTmp)
                    val parsedPitch = KaraokeJson.decodeFromString<PitchTrack>(
                        pitchTmp.readText(Charsets.UTF_8)
                    )

                    replaceFileAtomically(accTmp, accFile)
                    replaceFileAtomically(vocTmp, vocFile)
                    replaceFileAtomically(pitchTmp, pitchFile)
                    sourceMarker.writeText("cloud", Charsets.UTF_8)
                    cacheDir.setLastModified(System.currentTimeMillis())
                    karaokeStore.pruneStemsCache(MAX_STEM_CACHE_BYTES, setOf(cacheDir.name))
                    PreparedKaraokeAssets(accFile, vocFile, parsedPitch, StemSource.CLOUD)
                } finally {
                    runCatching { accM4a.delete() }
                    runCatching { vocM4a.delete() }
                    runCatching { pitchTmp.delete() }
                    runCatching { accTmp.delete() }
                    runCatching { vocTmp.delete() }
                }
            }

            preparedAssets = assets
            prepareProgress = 1f
            prepareStep = if (assets.stemSource == StemSource.CLOUD) {
                "云端 AI 伴奏与音高线已全部就绪"
            } else {
                "本地消音伴奏与音高线已全部就绪"
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            prepareError = t.message?.ifBlank { null } ?: "准备 K 歌伴奏失败"
            prepareStep = "准备失败"
        }
    }

    // Stage 2: 30fps singing loop for position, scoring, line grade bubble & auto-finish.
    val firstLyricTimeMs = resolvedLyrics.lines.firstOrNull()?.timeMs
    val effectiveBars = remember(preparedAssets, firstLyricTimeMs) {
        val bars = preparedAssets?.pitchTrack?.bars.orEmpty()
        if (firstLyricTimeMs == null) {
            bars
        } else {
            bars.filter { it.endMs >= firstLyricTimeMs - 400L }
        }
    }
    val activeScorer = remember(sessionNonce, preparedAssets, effectiveBars) {
        preparedAssets?.let { KaraokeScorer(it.pitchTrack.copy(bars = effectiveBars)) }
    }
    LaunchedEffect(stage, sessionNonce, selectedMode) {
        if (stage != KaraokeStage.SINGING) return@LaunchedEffect
        val session = activeSession ?: return@LaunchedEffect
        val scorer = if (selectedMode == MobileKaraokeMode.AI_FULL) {
            activeScorer ?: return@LaunchedEffect
        } else {
            null
        }
        var lastEvaluatedPos = -1L
        var lastScoreEvalNs = 0L
        var lastLineIndex = -1
        var hadStartedPlaying = false
        var frameTick = 0

        while (stage == KaraokeStage.SINGING && activeSession === session) {
            val frameNanos = withFrameNanos { it }
            val pos = session.positionMs
            val dur = session.durationMs.takeIf { it > 0L } ?: singDurationMs
            val playing = session.isPlaying
            singPositionMs = pos
            if (dur > 0L) singDurationMs = dur

            if (playing) {
                hadStartedPlaying = true
                if (scorer != null) {
                    val scoreDue = pos != lastEvaluatedPos && (
                        frameNanos - lastScoreEvalNs >= 30_000_000L ||
                            abs(pos - lastEvaluatedPos) >= 30L
                        )
                    if (scoreDue) {
                        lastScoreEvalNs = frameNanos
                        val midi = latestMidiRef.get()
                        val hit = scorer.evaluateFrame(pos, midi)
                        sungMidi = midi
                        hitVerdict = hit.verdict
                        combo = hit.combo
                        if (hit.combo > maxCombo) maxCombo = hit.combo
                        lastEvaluatedPos = pos

                        frameTick++
                        if (frameTick % 4 == 0 || hit.verdict != null) {
                            val summary = scorer.summary()
                            liveScore = summary.totalScore
                            liveGrade = summary.grade
                        }

                        if (!resolvedLyrics.isEmpty) {
                            val idx = resolvedLyrics.activeIndexAt(pos + lyricOffsetMs)
                            if (lastLineIndex >= 0 && idx > lastLineIndex && lastLineIndex < resolvedLyrics.lines.size) {
                                val prevStart = (resolvedLyrics.lines[lastLineIndex].timeMs - lyricOffsetMs).coerceAtLeast(0L)
                                val prevEnd = (resolvedLyrics.lines[idx].timeMs - lyricOffsetMs).coerceAtLeast(prevStart)
                                val grade = scorer.finishLine(prevStart, prevEnd)
                                if (grade != null) {
                                    lineGradeBadge = grade
                                    lineGradeNonce++
                                }
                            }
                            if (idx >= 0) lastLineIndex = idx
                        }
                    }
                }
            } else if (hadStartedPlaying && !isSingPaused && dur > 0L && pos >= dur - 300L) {
                enterReviewStage(scorer, dur)
                break
            }
        }
    }

    // Auto-fade single-line grade bubble after 1.2s.
    LaunchedEffect(lineGradeNonce) {
        if (lineGradeBadge == null) return@LaunchedEffect
        delay(1200L)
        lineGradeBadge = null
    }

    // Auto-fade the re-record hint banner after 2s.
    LaunchedEffect(rerecordBannerNonce) {
        if (rerecordBanner == null) return@LaunchedEffect
        delay(2000L)
        rerecordBanner = null
    }

    // Stage 3: Poll review player position & playback state.
    LaunchedEffect(stage, reviewPlayer) {
        if (stage != KaraokeStage.REVIEW) return@LaunchedEffect
        val player = reviewPlayer ?: return@LaunchedEffect
        while (stage == KaraokeStage.REVIEW && reviewPlayer === player) {
            reviewPositionMs = player.positionMs
            reviewDurationMs = player.durationMs
            isReviewPlaying = player.isPlaying
            delay(50L)
        }
    }

    suspend fun saveWorkInternal(): File? {
        val assets = preparedAssets ?: return null
        val recFile = tempRecFile?.takeIf { it.isFile } ?: return null
        isSavingWork = true
        reviewMessage = "正在混音并导出作品…"
        return try {
            val saved = withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                val outTarget = File(karaokeStore.worksDir(), "karaoke_${songKey}_$now.m4a")
                val writtenFile = encodePcmMixToM4a(
                    accStereoF32Pcm = assets.accFile,
                    recMonoF32Pcm = recFile,
                    outM4a = outTarget,
                    mix = reviewMix,
                )
                val record = KaraokeRecord(
                    recordId = UUID.randomUUID().toString(),
                    songKey = songKey,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    totalScore = finalSummary.totalScore,
                    pitchScore = finalSummary.pitchScore,
                    rhythmScore = finalSummary.rhythmScore,
                    grade = finalSummary.grade,
                    durationMs = sungDurationMs,
                    deviceName = activeDevice.displayName,
                    deviceOs = "android",
                    sungAt = now,
                    updatedAt = now,
                    deleted = false,
                    localAudioPath = writtenFile.absolutePath,
                )
                karaokeStore.saveRecord(record)

                val existingLatency = karaokeStore.getLatency(activeDevice.profileKey)
                val userAdjusted = reviewMix.offsetMs != initialReviewOffsetMs
                val updatedProfile = LatencyProfile(
                    profileKey = activeDevice.profileKey,
                    deviceOs = "android",
                    deviceName = activeDevice.displayName,
                    transport = activeDevice.transport,
                    latencyMs = reviewMix.offsetMs,
                    calibratedBy = if (userAdjusted) {
                        "user"
                    } else {
                        existingLatency?.calibratedBy ?: "default"
                    },
                    updatedAt = now,
                )
                karaokeStore.saveLatency(updatedProfile)

                val cfg = karaokeStore.loadConfig()
                if (cfg.isConfigured) {
                    scope.launch(Dispatchers.IO) {
                        runCatching { serverClient.pushRecord(cfg, record) }
                        runCatching { serverClient.pushLatencyProfile(cfg, updatedProfile) }
                    }
                }
                writtenFile
            }

            latencyMs = reviewMix.offsetMs
            initialReviewOffsetMs = reviewMix.offsetMs
            savedWorkFile = saved
            mixDirtySinceSave = false
            records = withContext(Dispatchers.IO) { karaokeStore.listRecords(songKey) }
            reviewMessage = "作品已保存：${saved.name}"
            saved
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            reviewMessage = "保存失败：${t.message ?: "音频编码错误"}"
            null
        } finally {
            isSavingWork = false
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        FluidAmbientBackground(
            palette = ambientPalette,
            enabled = true,
            immersive = true,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.28f)),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top bar
            KaraokeTopBar(
                title = track.title,
                artist = track.artist,
                showLiveScore = stage == KaraokeStage.SINGING && selectedMode == MobileKaraokeMode.AI_FULL,
                liveScore = liveScore,
                liveGrade = liveGrade,
                onClose = {
                    stopHistoryPreview()
                    closeSingingSession()
                    closeReviewPlayer()
                    deleteTempRecFile()
                    onClose()
                },
            )

            when (stage) {
                KaraokeStage.PREPARE -> {
                    val isPreparingForUi = isFastPreparing || (
                        selectedMode == MobileKaraokeMode.AI_FULL &&
                        hasStartedPrep && preparedAssets == null && prepareError == null
                    )
                    PrepareStageContent(
                        prepareProgress = prepareProgress,
                        prepareStep = prepareStep,
                        prepareError = prepareError,
                        fallbackNotice = fallbackNotice,
                        permissionMessage = permissionMessage,
                        preparedAssets = preparedAssets,
                        selectedMode = selectedMode,
                        hasStartedPrep = hasStartedPrep,
                        isFastPreparing = isFastPreparing,
                        activeDevice = activeDevice,
                        latencyMs = latencyMs,
                        isCalibrating = isCalibrating,
                        calibrationMessage = calibrationMessage,
                        records = records,
                        playingRecordId = playingRecordId,
                        onSelectMode = { mode ->
                            if (mode != selectedMode && !isPreparingForUi) {
                                selectedMode = mode
                                prepareError = null
                                fallbackNotice = null
                                preparedAssets = null
                                hasStartedPrep = false
                                prepareProgress = 0f
                                prepareStep = "选择伴奏生成方式"
                                deleteFastTempDir()
                                if (mode == MobileKaraokeMode.AI_FULL) {
                                    val current = prepManager?.activeJob?.value
                                        ?.takeIf { it.stemKey == stemKey && it.error == null }
                                    if (current != null) {
                                        hasStartedPrep = true
                                        applyPrepJob(current)
                                    }
                                }
                            }
                        },
                        onStartPrepare = {
                            if (selectedMode == MobileKaraokeMode.LOCAL_FAST) {
                                startFastPrepare()
                            } else {
                                openBackendChoice(AiPrepareAction.START)
                            }
                        },
                        onRegenerate = {
                            if (selectedMode == MobileKaraokeMode.LOCAL_FAST) {
                                startFastPrepare()
                            } else {
                                val route = chosenBackend ?: prepManager?.savedBackend(stemKey)
                                    ?: prepManager?.activeJob?.value
                                        ?.takeIf { it.stemKey == stemKey }
                                        ?.backend
                                if (route == null) {
                                    openBackendChoice(AiPrepareAction.REGENERATE)
                                } else {
                                    runAiWithBackend(AiPrepareAction.REGENERATE, route)
                                }
                            }
                        },
                        onRetryPrepare = {
                            if (selectedMode == MobileKaraokeMode.LOCAL_FAST) {
                                startFastPrepare()
                            } else {
                                val route = chosenBackend ?: prepManager?.savedBackend(stemKey)
                                    ?: prepManager?.activeJob?.value
                                        ?.takeIf { it.stemKey == stemKey }
                                        ?.backend
                                if (route == null) {
                                    openBackendChoice(AiPrepareAction.RETRY)
                                } else {
                                    runAiWithBackend(AiPrepareAction.RETRY, route)
                                }
                            }
                        },
                        canBackgroundPrepare = selectedMode == MobileKaraokeMode.AI_FULL &&
                            hasStartedPrep && prepManager != null &&
                            preparedAssets == null && prepareError == null,
                        onBackgroundPrepare = { onClose() },
                        onStartSinging = { ensureMicPermissionThen(MicPendingAction.START_SINGING) },
                        onCalibrate = { ensureMicPermissionThen(MicPendingAction.CALIBRATE) },
                        onTogglePlayRecord = { record ->
                            val path = record.localAudioPath
                            if (playingRecordId == record.recordId) {
                                stopHistoryPreview()
                            } else if (!path.isNullOrBlank() && File(path).isFile) {
                                stopHistoryPreview()
                                val mp = MediaPlayer()
                                runCatching {
                                    mp.setDataSource(path)
                                    mp.setOnCompletionListener {
                                        stopHistoryPreview()
                                    }
                                    mp.prepare()
                                    mp.start()
                                    historyPlayer = mp
                                    playingRecordId = record.recordId
                                }.onFailure {
                                    runCatching { mp.release() }
                                }
                            }
                        },
                        onShareRecord = { record ->
                            record.localAudioPath?.let { path ->
                                val file = File(path)
                                if (file.isFile) onShareAudioFile(file)
                            }
                        },
                        onDeleteRecord = { record ->
                            if (playingRecordId == record.recordId) {
                                stopHistoryPreview()
                            }
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    karaokeStore.deleteRecord(record.recordId)
                                    val cfg = karaokeStore.loadConfig()
                                    if (cfg.isConfigured) {
                                        runCatching { serverClient.deleteRecord(cfg, record.recordId) }
                                    }
                                }
                                records = withContext(Dispatchers.IO) {
                                    karaokeStore.listRecords(songKey)
                                }
                            }
                        },
                    )
                }

                KaraokeStage.SINGING -> {
                    val pitchBars = effectiveBars
                    val firstLyricMs = resolvedLyrics.lines.firstOrNull()?.timeMs ?: 0L
                    val canSkipIntro = firstLyricMs > 5000L &&
                        singPositionMs < firstLyricMs - 2500L &&
                        countdownValue == null
                    val showPitchStage = selectedMode == MobileKaraokeMode.AI_FULL

                    Box(modifier = Modifier.fillMaxSize()) {
                        SingingStageContent(
                            bars = pitchBars,
                            lyrics = resolvedLyrics,
                            positionMs = singPositionMs,
                            sungMidi = sungMidi,
                            hitVerdict = hitVerdict,
                            combo = combo,
                            lineGradeBadge = lineGradeBadge,
                            countdownValue = countdownValue,
                            canSkipIntro = canSkipIntro,
                            showPitchStage = showPitchStage,
                            origVocalVolume = origVocalVolume,
                            lyricOffsetMs = lyricOffsetMs,
                            isPaused = isSingPaused,
                            onSkipIntro = {
                                val session = activeSession
                                if (session != null) {
                                    val targetMs = (firstLyricMs - 2000L).coerceAtLeast(0L)
                                    session.seekMs(targetMs)
                                    singPositionMs = targetMs
                                    if (isSingPaused) {
                                        isSingPaused = false
                                        session.play()
                                    }
                                    countdownJob?.cancel()
                                    countdownJob = scope.launch {
                                        for (n in 3 downTo 1) {
                                            countdownValue = n
                                            delay(620L)
                                        }
                                        countdownValue = null
                                    }
                                }
                            },
                            onOrigVocalChange = { value ->
                                origVocalVolume = value
                                activeSession?.setGains(0.88f, value)
                            },
                            onAdjustLyricOffset = { deltaMs ->
                                lyricOffsetMs = (lyricOffsetMs + deltaMs).coerceIn(-5000L, 5000L)
                            },
                            onRerecordLine = { line ->
                                val session = activeSession
                                if (session != null) {
                                    val leadInMs = (line.timeMs - 1500L).coerceAtLeast(0L)
                                    session.seekMs(leadInMs)
                                    singPositionMs = leadInMs
                                    val scorer = if (selectedMode == MobileKaraokeMode.AI_FULL) activeScorer else null
                                    if (scorer != null) {
                                        scorer.rewindTo(leadInMs)
                                        val summary = scorer.summary()
                                        liveScore = summary.totalScore
                                        liveGrade = summary.grade
                                    }
                                    combo = 0
                                    if (isSingPaused) {
                                        isSingPaused = false
                                        session.play()
                                    }
                                    rerecordBanner = "已定位到「${line.text.take(12)}」，准备重录"
                                    rerecordBannerNonce++
                                }
                            },
                            onRestart = { startSingingNow() },
                            onTogglePause = {
                                val session = activeSession
                                if (session != null && countdownValue == null) {
                                    if (isSingPaused) {
                                        isSingPaused = false
                                        session.play()
                                    } else {
                                        isSingPaused = true
                                        session.pause()
                                    }
                                }
                            },
                            onFinish = {
                                enterReviewStage(
                                    if (selectedMode == MobileKaraokeMode.AI_FULL) activeScorer else null,
                                    singDurationMs,
                                )
                            },
                        )
                        rerecordBanner?.let { banner ->
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 10.dp),
                                shape = RoundedCornerShape(999.dp),
                                color = Color.Black.copy(alpha = 0.62f),
                                border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f)),
                            ) {
                                Text(
                                    text = banner,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }

                KaraokeStage.REVIEW -> {
                    ReviewStageContent(
                        summary = finalSummary,
                        showScore = selectedMode == MobileKaraokeMode.AI_FULL,
                        maxCombo = maxCombo,
                        mix = reviewMix,
                        positionMs = reviewPositionMs,
                        durationMs = reviewDurationMs,
                        isPlaying = isReviewPlaying,
                        isSaving = isSavingWork,
                        isSavedUpToDate = savedWorkFile != null && !mixDirtySinceSave,
                        reviewMessage = reviewMessage,
                        onTogglePlay = {
                            val player = reviewPlayer
                            if (player != null) {
                                if (player.isPlaying) {
                                    player.pause()
                                    isReviewPlaying = false
                                } else {
                                    player.play()
                                    isReviewPlaying = true
                                }
                            }
                        },
                        onSeek = { ms ->
                            reviewPositionMs = ms
                            reviewPlayer?.seekMs(ms)
                        },
                        onMixChange = { updated ->
                            reviewMix = updated
                            mixDirtySinceSave = true
                            reviewPlayer?.updateMix(updated)
                        },
                        onSaveWork = {
                            if (!isSavingWork) {
                                scope.launch { saveWorkInternal() }
                            }
                        },
                        onShareWork = {
                            if (!isSavingWork) {
                                scope.launch {
                                    val existing = savedWorkFile?.takeIf { it.isFile && !mixDirtySinceSave }
                                    val fileToShare = existing ?: saveWorkInternal()
                                    if (fileToShare != null && fileToShare.isFile) {
                                        onShareAudioFile(fileToShare)
                                    }
                                }
                            }
                        },
                        onSingAgain = {
                            ensureMicPermissionThen(MicPendingAction.START_SINGING)
                        },
                        onDoneExit = {
                            stopHistoryPreview()
                            closeSingingSession()
                            closeReviewPlayer()
                            deleteTempRecFile()
                            onClose()
                        },
                    )
                }
            }
        }
    }

    if (showBackendChoice) {
        val action = pendingAiAction ?: AiPrepareAction.START
        AlertDialog(
            onDismissRequest = {
                showBackendChoice = false
                pendingAiAction = null
            },
            title = { Text("选择 AI 处理方式") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        when (action) {
                            AiPrepareAction.REGENERATE -> "重新生成《${track.title}》的 AI 伴奏，请选择处理方式。"
                            AiPrepareAction.RETRY -> "重试《${track.title}》的 AI 伴奏，请选择处理方式。"
                            AiPrepareAction.START -> "《${track.title}》将分离人声并生成音高打分轨，请选择处理方式。"
                        }
                    )
                    Button(
                        onClick = {
                            showBackendChoice = false
                            pendingAiAction = null
                            runAiWithBackend(action, PrepBackend.DEVICE)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("手机处理 · 本机完成，不上传原曲")
                    }
                    OutlinedButton(
                        onClick = {
                            showBackendChoice = false
                            pendingAiAction = null
                            runAiWithBackend(action, PrepBackend.CLOUD)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("云端处理 · 上传到自建 K 歌服务")
                    }
                    Text(
                        text = "已有有效缓存会直接复用；重新生成时按所选方式处理。",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.68f),
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = {
                    showBackendChoice = false
                    pendingAiAction = null
                }) { Text("取消") }
            },
        )
    }

    if (showKaraokeConfigDialog) {
        AlertDialog(
            onDismissRequest = { showKaraokeConfigDialog = false },
            title = { Text("尚未配置云端 K 歌服务") },
            text = {
                Text("已选择云端处理，请先在「设置 → K 歌服务」填写服务器地址与访问令牌；也可以改用「手机处理」，无需配置云端，或切换「本地极速伴奏」直接演唱。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showKaraokeConfigDialog = false
                        onOpenSettings()
                    },
                ) {
                    Text("去设置")
                }
            },
            dismissButton = {
                TextButton(onClick = { showKaraokeConfigDialog = false }) {
                    Text("暂不")
                }
            },
        )
    }
}

@Composable
private fun KaraokeTopBar(
    title: String,
    artist: String,
    showLiveScore: Boolean,
    liveScore: Float,
    liveGrade: String,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "关闭",
                tint = Color.White,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (artist.isNotBlank()) {
                Text(
                    text = artist,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (showLiveScore) {
            val gradeColor = gradeAccentColor(liveGrade)
            Row(
                modifier = Modifier
                    .background(
                        color = Color.Black.copy(alpha = 0.34f),
                        shape = RoundedCornerShape(999.dp),
                    )
                    .border(1.dp, gradeColor.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "${liveScore.roundToInt()}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Box(
                    modifier = Modifier
                        .background(gradeColor, RoundedCornerShape(999.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = liveGrade,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = Color(0xFF090B10),
                    )
                }
            }
        } else {
            Spacer(Modifier.size(48.dp))
        }
    }
}

@Composable
private fun PrepareStageContent(
    prepareProgress: Float,
    prepareStep: String,
    prepareError: String?,
    fallbackNotice: String?,
    permissionMessage: String?,
    preparedAssets: PreparedKaraokeAssets?,
    selectedMode: MobileKaraokeMode,
    hasStartedPrep: Boolean,
    isFastPreparing: Boolean,
    activeDevice: ActiveAudioDeviceInfo,
    latencyMs: Int,
    isCalibrating: Boolean,
    calibrationMessage: String?,
    records: List<KaraokeRecord>,
    playingRecordId: String?,
    onSelectMode: (MobileKaraokeMode) -> Unit,
    onStartPrepare: () -> Unit,
    onRegenerate: () -> Unit,
    onRetryPrepare: () -> Unit,
    canBackgroundPrepare: Boolean,
    onBackgroundPrepare: () -> Unit,
    onStartSinging: () -> Unit,
    onCalibrate: () -> Unit,
    onTogglePlayRecord: (KaraokeRecord) -> Unit,
    onShareRecord: (KaraokeRecord) -> Unit,
    onDeleteRecord: (KaraokeRecord) -> Unit,
) {
    val isReady = preparedAssets != null && prepareError == null
    val isIdle = !isFastPreparing && !hasStartedPrep && preparedAssets == null && prepareError == null
    val isPreparing = isFastPreparing || (
        selectedMode == MobileKaraokeMode.AI_FULL &&
        hasStartedPrep && preparedAssets == null && prepareError == null
    )
    val modeCardsEnabled = !isPreparing
    val offlineNotice = if (preparedAssets?.stemSource == StemSource.LOCAL) {
        "当前为本地极速伴奏（非 AI 分离）；切换到「AI 完整 K 歌」可选择手机处理或云端处理"
    } else {
        null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 0. Two-mode selection cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KaraokeModeOptionCard(
                emoji = "🎵",
                title = "本地极速伴奏",
                subtitle = "免服务器 · 几秒出声 · 仅伴奏歌词（无音高打分）",
                selected = selectedMode == MobileKaraokeMode.LOCAL_FAST,
                accent = GoldAccent,
                enabled = modeCardsEnabled && !isFastPreparing,
                onClick = { onSelectMode(MobileKaraokeMode.LOCAL_FAST) },
                modifier = Modifier.weight(1f),
            )
            KaraokeModeOptionCard(
                emoji = "✨",
                title = "AI 完整 K 歌",
                subtitle = "AI 人声分离 · 平稳音高轨 · 实时打分",
                selected = selectedMode == MobileKaraokeMode.AI_FULL,
                accent = CyanAccent,
                enabled = modeCardsEnabled,
                onClick = { onSelectMode(MobileKaraokeMode.AI_FULL) },
                modifier = Modifier.weight(1f),
            )
        }

        // 1. Preload Status Card
        KaraokeGlassPanel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "伴奏准备",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                val badgeText = when {
                    preparedAssets?.stemSource == StemSource.CLOUD -> "云端 AI 伴奏"
                    preparedAssets?.stemSource == StemSource.DEVICE -> "手机 AI 伴奏"
                    preparedAssets?.stemSource == StemSource.LOCAL -> "本地消音伴奏"
                    isIdle && selectedMode == MobileKaraokeMode.LOCAL_FAST -> "本地极速"
                    isIdle -> "AI 完整"
                    else -> "准备中…"
                }
                val badgeColor = when {
                    preparedAssets?.stemSource == StemSource.CLOUD -> CyanAccent
                    preparedAssets?.stemSource == StemSource.LOCAL -> GoldAccent
                    isIdle -> Color.White.copy(alpha = 0.7f)
                    else -> CyanAccent
                }
                Box(
                    modifier = Modifier
                        .background(badgeColor.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
                        .border(1.dp, badgeColor.copy(alpha = 0.48f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = badgeColor,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            LinearProgressIndicator(
                progress = { prepareProgress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = if (prepareError != null) CoralAccent else CyanAccent,
                trackColor = Color.White.copy(alpha = 0.14f),
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val statusText = when {
                    prepareError != null -> prepareError
                    isIdle && selectedMode == MobileKaraokeMode.LOCAL_FAST ->
                        "本地极速模式：无需配置，几秒生成纯伴奏"
                    isIdle -> "AI 完整模式：分离人声并生成音高打分轨"
                    else -> prepareStep
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (prepareError != null) CoralAccent else Color.White.copy(alpha = 0.80f),
                    modifier = Modifier.weight(1f),
                )
                if (prepareError == null && !isIdle) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${(prepareProgress.coerceIn(0f, 1f) * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = CyanAccent,
                    )
                }
            }

            fallbackNotice?.let { notice ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelMedium,
                    color = GoldAccent,
                )
            }

            offlineNotice?.let { notice ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.68f),
                )
            }

            permissionMessage?.let { msg ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelMedium,
                    color = CoralAccent,
                )
            }

            Spacer(Modifier.height(14.dp))

            if (prepareError != null) {
                Button(
                    onClick = onRetryPrepare,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White.copy(alpha = 0.16f),
                        contentColor = Color.White,
                    ),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (selectedMode == MobileKaraokeMode.LOCAL_FAST) "重试本地生成" else "重试 AI 分离")
                }
            } else if (isReady) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.horizontalGradient(listOf(CyanAccent, TealAccent)))
                        .clickable(onClick = onStartSinging),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = Color(0xFF04141F),
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "开始演唱",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color(0xFF04141F),
                        )
                    }
                }
                if (selectedMode == MobileKaraokeMode.AI_FULL) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onRegenerate,
                        enabled = !isPreparing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = CyanAccent,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("重新生成", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                val canPrepare = !isPreparing
                val buttonBrush = Brush.horizontalGradient(
                    listOf(
                        Color.White.copy(alpha = if (canPrepare) 0.18f else 0.10f),
                        Color.White.copy(alpha = if (canPrepare) 0.14f else 0.10f),
                    )
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(buttonBrush)
                        .clickable(enabled = canPrepare, onClick = onStartPrepare),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isPreparing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White.copy(alpha = 0.7f),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Text(
                            text = when {
                                isPreparing -> "正在准备伴奏…"
                                selectedMode == MobileKaraokeMode.LOCAL_FAST -> "生成本地极速伴奏"
                                else -> "生成 AI 完整伴奏"
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (canPrepare) Color.White else Color.White.copy(alpha = 0.45f),
                        )
                    }
                }
            }

            if (canBackgroundPrepare) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = onBackgroundPrepare,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "后台准备（边听边等）",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White.copy(alpha = 0.82f),
                    )
                }
            }
        }

        // 2. Device & Latency Card
        KaraokeGlassPanel {
            val deviceIcon: ImageVector = when {
                activeDevice.isBluetooth -> Icons.Rounded.BluetoothAudio
                activeDevice.isWiredOrUsb -> Icons.Rounded.Headphones
                else -> Icons.Rounded.VolumeUp
            }
            val modeHint = when {
                activeDevice.isBluetooth -> "蓝牙 A2DP · 已启用手机麦克风防音质降级"
                activeDevice.transport == "SPEAKER" -> "已开启回声消除"
                activeDevice.isWiredOrUsb -> "低延迟耳机模式"
                else -> "标准录音模式"
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(CyanAccent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(deviceIcon, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeDevice.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = modeHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.70f),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "当前延迟补偿",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.60f),
                    )
                    Text(
                        text = "$latencyMs ms",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = CyanAccent,
                    )
                }

                OutlinedButton(
                    onClick = onCalibrate,
                    enabled = !isCalibrating,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    if (isCalibrating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = CyanAccent,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("校准中…", color = Color.White)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = CyanAccent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("3秒声学校准", color = Color.White)
                    }
                }
            }

            calibrationMessage?.let { msg ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f),
                )
            }
        }

        // 3. History Records Section
        KaraokeGlassPanel {
            Text(
                text = "本曲 K 歌记录 (${records.size})",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            Spacer(Modifier.height(10.dp))

            if (records.isEmpty()) {
                Text(
                    text = "还没有演唱记录，唱完保存后将展示在这里。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.58f),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    records.forEach { record ->
                        HistoryRecordItem(
                            record = record,
                            isPlaying = playingRecordId == record.recordId,
                            onTogglePlay = { onTogglePlayRecord(record) },
                            onShare = { onShareRecord(record) },
                            onDelete = { onDeleteRecord(record) },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun KaraokeModeOptionCard(
    emoji: String,
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .heightIn(min = 116.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                color = if (selected) accent.copy(alpha = 0.16f) else GlassCardBg,
                shape = RoundedCornerShape(18.dp),
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) accent else GlassCardBorder,
                shape = RoundedCornerShape(18.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(text = emoji, fontSize = 16.sp)
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp),
            color = if (selected) Color.White.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.50f),
        )
        if (selected) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "已选择",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = accent,
                )
            }
        }
    }
}

@Composable
private fun HistoryRecordItem(
    record: KaraokeRecord,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val gradeColor = gradeAccentColor(record.grade)
    val hasLocalAudio = remember(record.localAudioPath) {
        !record.localAudioPath.isNullOrBlank() && File(record.localAudioPath).isFile
    }
    val dateLabel = remember(record.sungAt) { formatRecordDate(record.sungAt) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(14.dp))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(gradeColor.copy(alpha = 0.22f), CircleShape)
                    .border(1.dp, gradeColor.copy(alpha = 0.70f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = record.grade,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = gradeColor,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${record.totalScore.roundToInt()} 分",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                    Text(
                        text = "音准 ${record.pitchScore.roundToInt()} · 节奏 ${record.rhythmScore.roundToInt()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.70f),
                    )
                }
                Text(
                    text = listOf(dateLabel, record.deviceName.ifBlank { "未知设备" }).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.54f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasLocalAudio) {
                TextButton(
                    onClick = onTogglePlay,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = CyanAccent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (isPlaying) "停止" else "试听", color = CyanAccent)
                }

                TextButton(
                    onClick = onShare,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("分享", color = Color.White.copy(alpha = 0.85f))
                }
            }

            TextButton(
                onClick = onDelete,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = null,
                    tint = CoralAccent,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text("删除", color = CoralAccent)
            }
        }
    }
}

@Composable
private fun SingingStageContent(
    bars: List<PitchBar>,
    lyrics: ParsedLyrics,
    positionMs: Long,
    sungMidi: Float?,
    hitVerdict: PitchVerdict?,
    combo: Int,
    lineGradeBadge: String?,
    countdownValue: Int?,
    canSkipIntro: Boolean,
    showPitchStage: Boolean,
    origVocalVolume: Float,
    lyricOffsetMs: Long,
    isPaused: Boolean,
    onSkipIntro: () -> Unit,
    onOrigVocalChange: (Float) -> Unit,
    onAdjustLyricOffset: (Long) -> Unit,
    onRerecordLine: (LyricLine) -> Unit,
    onRestart: () -> Unit,
    onTogglePause: () -> Unit,
    onFinish: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Top ~30%: Pitch canvas + line grade bubble + 3-2-1 countdown overlay
        if (showPitchStage) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.30f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.28f))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(20.dp)),
            ) {
                KaraokePitchCanvas(
                    bars = bars,
                    positionMs = positionMs,
                    sungMidi = sungMidi,
                    hitVerdict = hitVerdict,
                    combo = combo,
                    modifier = Modifier.fillMaxSize(),
                )

                // Single-line grade bubble
                androidx.compose.animation.AnimatedVisibility(
                    visible = lineGradeBadge != null,
                    enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.72f, animationSpec = tween(180)),
                    exit = fadeOut(tween(320)) + scaleOut(targetScale = 1.12f, animationSpec = tween(320)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp),
                ) {
                    val grade = lineGradeBadge.orEmpty()
                    val color = gradeAccentColor(grade)
                    Box(
                        modifier = Modifier
                            .background(color.copy(alpha = 0.26f), RoundedCornerShape(999.dp))
                            .border(1.2.dp, color, RoundedCornerShape(999.dp))
                            .padding(horizontal = 16.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = grade,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.sp,
                            ),
                            color = Color.White,
                        )
                    }
                }

                SingingCountdownOverlay(countdownValue)
            }
        }

        // Middle: Word-by-word sweep lyrics + skip intro capsule
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (showPitchStage) 0.42f else 1f)
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            KaraokeSweepLyricsView(
                lyrics = lyrics,
                adjustedPositionMs = positionMs + lyricOffsetMs,
                onRerecordLine = onRerecordLine,
                modifier = Modifier.fillMaxWidth(),
            )

            if (!showPitchStage) {
                SingingCountdownOverlay(countdownValue)
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = canSkipIntro,
                enter = fadeIn() + scaleIn(initialScale = 0.9f),
                exit = fadeOut() + scaleOut(targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp),
            ) {
                Surface(
                    onClick = onSkipIntro,
                    shape = RoundedCornerShape(999.dp),
                    color = Color.White.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.55f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FastForward,
                            contentDescription = null,
                            tint = CyanAccent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "跳过前奏",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }
                }
            }
        }

        // Bottom frosted-glass control dock
        KaraokeGlassPanel(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        ) {
            // Original vocal volume slider
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "纯伴奏",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (origVocalVolume <= 0.05f) CyanAccent else Color.White.copy(alpha = 0.62f),
                )
                Text(
                    text = "导唱 ${(origVocalVolume * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White.copy(alpha = 0.88f),
                )
                Text(
                    text = "原唱",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (origVocalVolume >= 0.85f) CyanAccent else Color.White.copy(alpha = 0.62f),
                )
            }
            Slider(
                value = origVocalVolume,
                onValueChange = onOrigVocalChange,
                valueRange = 0f..1f,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = CyanAccent,
                    inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                ),
            )

            // Compact lyric timing offset tweak
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "歌词微调",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.65f),
                )
                Spacer(Modifier.width(10.dp))
                SmallPillButton(label = "-0.2s", onClick = { onAdjustLyricOffset(-200L) })
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatOffsetSeconds(lyricOffsetMs),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (lyricOffsetMs == 0L) Color.White.copy(alpha = 0.78f) else CyanAccent,
                    modifier = Modifier.width(46.dp),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.width(8.dp))
                SmallPillButton(label = "+0.2s", onClick = { onAdjustLyricOffset(200L) })
            }

            // Bottom transport actions: Restart · Pause/Resume · Finish
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                DockTextAction(
                    icon = Icons.Rounded.Replay,
                    label = "重唱",
                    tint = Color.White.copy(alpha = 0.88f),
                    onClick = onRestart,
                )

                val playScale by animateFloatAsState(
                    targetValue = if (isPaused) 0.96f else 1f,
                    label = "singPlayScale",
                )
                Box(
                    modifier = Modifier
                        .size((58 * playScale).dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(CyanAccent, TealAccent)))
                        .clickable(onClick = onTogglePause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (isPaused) "继续" else "暂停",
                        tint = Color(0xFF04141F),
                        modifier = Modifier.size(32.dp),
                    )
                }

                DockTextAction(
                    icon = Icons.Rounded.Check,
                    label = "完成演唱",
                    tint = TealAccent,
                    onClick = onFinish,
                )
            }
        }
    }
}

@Composable
private fun SingingCountdownOverlay(countdownValue: Int?) {
    androidx.compose.animation.AnimatedVisibility(
        visible = countdownValue != null,
        enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.7f, animationSpec = tween(160)),
        exit = fadeOut(tween(160)),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(CyanAccent.copy(alpha = 0.24f), CircleShape)
                    .border(2.dp, CyanAccent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = countdownValue?.toString().orEmpty(),
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontSize = 36.sp,
                        fontWeight = FontWeight.ExtraBold,
                    ),
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun KaraokeSweepLyricsView(
    lyrics: ParsedLyrics,
    adjustedPositionMs: Long,
    onRerecordLine: (LyricLine) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (lyrics.isEmpty) {
        Text(
            text = "暂无歌词，请跟随音乐演唱",
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.60f),
            textAlign = TextAlign.Center,
            modifier = modifier,
        )
        return
    }

    val lines = lyrics.lines
    val listState = rememberLazyListState()
    val activeIdx = lyrics.activeIndexAt(adjustedPositionMs)
    val isDragged by listState.interactionSource.collectIsDraggedAsState()
    var manualScrollLock by remember { mutableStateOf(false) }
    var scrollResetNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(isDragged, listState.isScrollInProgress) {
        if (isDragged) {
            manualScrollLock = true
        } else if (!listState.isScrollInProgress && manualScrollLock) {
            delay(3000L)
            manualScrollLock = false
        }
    }

    LaunchedEffect(activeIdx, manualScrollLock, scrollResetNonce) {
        if (manualScrollLock) return@LaunchedEffect
        if (activeIdx in lines.indices) {
            listState.animateScrollToItem(
                index = (activeIdx - 1).coerceAtLeast(0),
            )
        }
    }

    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            userScrollEnabled = true,
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(
                items = lines,
                key = { index, line -> "${index}_${line.timeMs}" },
            ) { index, line ->
                val isActive = index == activeIdx
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            manualScrollLock = false
                            scrollResetNonce++
                            onRerecordLine(line)
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (isActive) {
                        Text(
                            text = buildSweepLyricText(line, adjustedPositionMs),
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = 24.sp,
                                lineHeight = 33.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            textAlign = TextAlign.Center,
                        )
                        if (!line.translation.isNullOrBlank()) {
                            Text(
                                text = line.translation,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                color = Color.White.copy(alpha = 0.72f),
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        val isPast = index < activeIdx
                        Text(
                            text = line.text,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = if (isPast) 15.sp else 16.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = Color.White.copy(alpha = if (isPast) 0.34f else 0.56f),
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private fun buildSweepLyricText(line: LyricLine, positionMs: Long) = buildAnnotatedString {
    val sungColor = Color(0xFFE0F7FF)
    val activeGlowColor = Color(0xFF7DD3FC)
    val unsungColor = Color.White.copy(alpha = 0.45f)

    if (line.words.isEmpty()) {
        withStyle(SpanStyle(color = sungColor)) {
            append(line.text)
        }
        return@buildAnnotatedString
    }

    for (word in line.words) {
        val text = word.text
        if (text.isEmpty()) continue
        val duration = word.durationMs.coerceAtLeast(1L)
        val progress = ((positionMs - word.startMs).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
        when {
            progress >= 1f -> {
                withStyle(SpanStyle(color = sungColor)) { append(text) }
            }
            progress <= 0f -> {
                withStyle(SpanStyle(color = unsungColor)) { append(text) }
            }
            text.length == 1 -> {
                val color = lerp(unsungColor, activeGlowColor, progress)
                withStyle(SpanStyle(color = color)) { append(text) }
            }
            else -> {
                val exactPos = progress * text.length
                val fullChars = exactPos.toInt().coerceIn(0, text.length)
                val frac = exactPos - fullChars
                if (fullChars > 0) {
                    withStyle(SpanStyle(color = sungColor)) {
                        append(text.substring(0, fullChars))
                    }
                }
                if (fullChars < text.length) {
                    val edgeColor = lerp(unsungColor, activeGlowColor, frac)
                    withStyle(SpanStyle(color = edgeColor)) {
                        append(text[fullChars])
                    }
                    if (fullChars + 1 < text.length) {
                        withStyle(SpanStyle(color = unsungColor)) {
                            append(text.substring(fullChars + 1))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewStageContent(
    summary: KaraokeScoreSummary,
    showScore: Boolean,
    maxCombo: Int,
    mix: KaraokeMixSettings,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    isSaving: Boolean,
    isSavedUpToDate: Boolean,
    reviewMessage: String?,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onMixChange: (KaraokeMixSettings) -> Unit,
    onSaveWork: () -> Unit,
    onShareWork: () -> Unit,
    onSingAgain: () -> Unit,
    onDoneExit: () -> Unit,
) {
    val gradeColor = gradeAccentColor(summary.grade)
    var draggingSeek by remember { mutableStateOf(false) }
    var dragSeekMs by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Score Report Card
        KaraokeGlassPanel {
            if (showScore) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .background(
                                brush = Brush.radialGradient(
                                    listOf(gradeColor.copy(alpha = 0.36f), gradeColor.copy(alpha = 0.08f))
                                ),
                                shape = CircleShape,
                            )
                            .border(2.dp, gradeColor, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = summary.grade,
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = gradeColor,
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "本次演唱得分",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.65f),
                        )
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = "${summary.totalScore.roundToInt()}",
                                style = MaterialTheme.typography.headlineLarge.copy(
                                    fontSize = 36.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                ),
                                color = Color.White,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "分",
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.padding(bottom = 5.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ScoreStatBox(label = "音准分", value = "${summary.pitchScore.roundToInt()}", modifier = Modifier.weight(1f))
                    ScoreStatBox(label = "节奏分", value = "${summary.rhythmScore.roundToInt()}", modifier = Modifier.weight(1f))
                    ScoreStatBox(label = "最高连击", value = "×$maxCombo", modifier = Modifier.weight(1f))
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .background(CyanAccent.copy(alpha = 0.18f), CircleShape)
                            .border(1.5.dp, CyanAccent.copy(alpha = 0.75f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = CyanAccent,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "自由清唱完成",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "本地极速伴奏未启用 AI 音高打分，可在下方试听混音并保存作品。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.68f),
                        )
                    }
                }
            }
        }

        // 2. Real-time Mix Preview Card
        KaraokeGlassPanel {
            Text(
                text = "实时混音试听",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )

            Spacer(Modifier.height(10.dp))

            // Play/pause + seek slider
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(CyanAccent, TealAccent)))
                        .clickable(onClick = onTogglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "暂停试听" else "试听作品",
                        tint = Color(0xFF04141F),
                        modifier = Modifier.size(26.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    val maxDur = durationMs.coerceAtLeast(1L).toFloat()
                    val sliderVal = if (draggingSeek) dragSeekMs else positionMs.toFloat().coerceIn(0f, maxDur)
                    Slider(
                        value = sliderVal,
                        onValueChange = {
                            draggingSeek = true
                            dragSeekMs = it
                        },
                        onValueChangeFinished = {
                            draggingSeek = false
                            onSeek(dragSeekMs.toLong())
                        },
                        valueRange = 0f..maxDur,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = CyanAccent,
                            inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                        ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatDurationMs(sliderVal.toLong()),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.65f),
                        )
                        Text(
                            text = formatDurationMs(durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.65f),
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Reverb preset chips
            Text(
                text = "混响音效",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.68f),
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReverbPreset.entries.forEach { preset ->
                    val selected = mix.reverb == preset
                    Surface(
                        onClick = { onMixChange(mix.copy(reverb = preset)) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) CyanAccent else Color.White.copy(alpha = 0.08f),
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selected) Color(0xFF04141F) else Color.White.copy(alpha = 0.82f),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Vocal Gain slider (0%–180%)
            MixSliderRow(
                label = "人声大小",
                valueText = "${(mix.vocalGain * 100f).roundToInt()}%",
                value = mix.vocalGain,
                valueRange = 0f..1.8f,
                onValueChange = { onMixChange(mix.copy(vocalGain = it)) },
            )

            // Accompaniment Gain slider (0%–150%)
            MixSliderRow(
                label = "伴奏大小",
                valueText = "${(mix.accGain * 100f).roundToInt()}%",
                value = mix.accGain,
                valueRange = 0f..1.5f,
                onValueChange = { onMixChange(mix.copy(accGain = it)) },
            )

            // Vocal Latency Offset slider (-300ms..+300ms)
            MixSliderRow(
                label = "人声延迟对齐",
                valueText = "${if (mix.offsetMs > 0) "+" else ""}${mix.offsetMs} ms",
                value = mix.offsetMs.toFloat(),
                valueRange = -300f..300f,
                onValueChange = { onMixChange(mix.copy(offsetMs = it.roundToInt())) },
            )

            reviewMessage?.let { msg ->
                Spacer(Modifier.height(6.dp))
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CyanAccent,
                )
            }
        }

        // 3. Primary Export & Save Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onSaveWork,
                enabled = !isSaving,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyanAccent,
                    contentColor = Color(0xFF04141F),
                ),
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color(0xFF04141F),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("保存中…", fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isSavedUpToDate) "已保存" else "保存作品", fontWeight = FontWeight.Bold)
                }
            }

            OutlinedButton(
                onClick = onShareWork,
                enabled = !isSaving,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("导出 / 分享", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }

        // 4. Secondary Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextButton(
                onClick = onSingAgain,
                enabled = !isSaving,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Replay, contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("再唱一遍", color = Color.White.copy(alpha = 0.85f))
            }

            TextButton(
                onClick = onDoneExit,
                enabled = !isSaving,
                modifier = Modifier.weight(1f),
            ) {
                Text("完成退出", color = Color.White.copy(alpha = 0.72f))
            }
        }

        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun KaraokeGlassPanel(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(GlassCardBg)
            .border(1.dp, GlassCardBorder, RoundedCornerShape(20.dp))
            .padding(contentPadding),
    ) {
        content()
    }
}

@Composable
private fun ScoreStatBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(12.dp))
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.62f),
        )
    }
}

@Composable
private fun MixSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.80f),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = CyanAccent,
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = CyanAccent,
                inactiveTrackColor = Color.White.copy(alpha = 0.18f),
            ),
        )
    }
}

@Composable
private fun SmallPillButton(
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = Color.White.copy(alpha = 0.12f),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun DockTextAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
        )
    }
}

private fun gradeAccentColor(grade: String): Color = when (grade) {
    "SSS" -> Color(0xFF38BDF8)
    "SS" -> Color(0xFF2DD4BF)
    "S" -> Color(0xFFFBBF24)
    "A" -> Color(0xFFA78BFA)
    else -> Color(0xFF94A3B8)
}

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", min, sec)
}

private fun formatOffsetSeconds(offsetMs: Long): String {
    val sec = offsetMs / 1000.0
    val sign = if (offsetMs > 0L) "+" else ""
    return String.format(Locale.US, "%s%.1fs", sign, sec)
}

private fun formatRecordDate(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(timestampMs))
}

private fun preparedAssetsFromJob(job: KaraokePrepJobState): PreparedKaraokeAssets? {
    if (!job.isReady) return null
    val acc = job.accPcmFile ?: return null
    val voc = job.vocPcmFile ?: return null
    val pitch = job.pitchTrack ?: return null
    val marker = acc.parentFile?.let { File(it, "source.txt") }
    val isCloud = runCatching { marker?.readText(Charsets.UTF_8)?.trim() }.getOrNull() == "cloud"
    return PreparedKaraokeAssets(
        accFile = acc,
        vocFile = voc,
        pitchTrack = pitch,
        stemSource = if (isCloud) StemSource.CLOUD else StemSource.DEVICE,
    )
}

private fun replaceFileAtomically(source: File, target: File) {
    if (target.exists()) target.delete()
    if (!source.renameTo(target)) {
        source.copyTo(target, overwrite = true)
        source.delete()
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
