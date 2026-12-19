package com.lxpure.music.core.karaoke

import com.lxpure.music.domain.model.Track
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class KaraokePrepJobState(
    val track: Track,
    val songKey: String,
    val stemKey: String,
    val step: String,
    val progress: Float,
    val isReady: Boolean,
    val isLocalFallback: Boolean,
    val error: String?,
    val accPcmFile: File?,
    val vocPcmFile: File?,
    val pitchTrack: PitchTrack?,
)

private data class PreparedStemsResult(
    val accFile: File,
    val vocFile: File,
    val pitchTrack: PitchTrack,
    val isCloud: Boolean,
    val isLocalFallback: Boolean,
)

/** App-level background karaoke stem preparation that keeps running after leaving the K歌 page. */
class KaraokePrepManager(private val karaokeStore: KaraokeLocalStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serverClient = KaraokeServerClient()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val _activeJob = MutableStateFlow<KaraokePrepJobState?>(null)
    val activeJob: StateFlow<KaraokePrepJobState?> = _activeJob.asStateFlow()
    private var runningJob: Job? = null
    @Volatile
    private var generation = 0L

    @Synchronized
    fun startOrReuse(track: Track, resolveAudio: suspend () -> File?) {
        val songKey = karaokeSongKey(track.title, track.artist)
        val stemKey = karaokeStemKey(songKey, track.durationMs)
        val current = _activeJob.value
        if (current != null && current.stemKey == stemKey && current.error == null &&
            (current.isReady || runningJob?.isActive == true)
        ) {
            return
        }
        runningJob?.cancel()
        val token = ++generation
        val initialState = KaraokePrepJobState(
            track = track,
            songKey = songKey,
            stemKey = stemKey,
            step = "正在检查本地伴奏缓存…",
            progress = 0.05f,
            isReady = false,
            isLocalFallback = false,
            error = null,
            accPcmFile = null,
            vocPcmFile = null,
            pitchTrack = null,
        )
        _activeJob.value = initialState
        val job = scope.launch(start = CoroutineStart.LAZY) {
            fun publish(transform: (KaraokePrepJobState) -> KaraokePrepJobState) {
                if (token == generation) {
                    _activeJob.value = transform(_activeJob.value ?: initialState)
                }
            }
            fun update(progress: Float, step: String) {
                publish { it.copy(progress = progress.coerceIn(0f, 1f), step = step) }
            }
            try {
                val result = prepare(
                    track = track,
                    songKey = songKey,
                    stemKey = stemKey,
                    resolveAudio = resolveAudio,
                    publish = { transform -> publish(transform) },
                    update = { progress, step -> update(progress, step) },
                )
                publish { state ->
                    state.copy(
                        step = if (result.isCloud) "云端 AI 伴奏与音高线已全部就绪" else "本地消音伴奏与音高线已全部就绪",
                        progress = 1f,
                        isReady = true,
                        isLocalFallback = result.isLocalFallback,
                        error = null,
                        accPcmFile = result.accFile,
                        vocPcmFile = result.vocFile,
                        pitchTrack = result.pitchTrack,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                publish { state ->
                    state.copy(
                        step = "准备失败",
                        error = t.message?.ifBlank { null } ?: "准备 K 歌伴奏失败",
                    )
                }
            }
        }
        runningJob = job
        job.start()
    }

    @Synchronized
    fun cancel() {
        generation++
        runningJob?.cancel()
        runningJob = null
        _activeJob.value = null
    }

    /** Hides the finished/failed banner without touching any cached stem files on disk. */
    fun dismissBanner() {
        val current = _activeJob.value ?: return
        if (current.isReady || current.error != null || runningJob?.isActive != true) {
            _activeJob.value = null
        }
    }

    private suspend fun prepare(
        track: Track,
        songKey: String,
        stemKey: String,
        resolveAudio: suspend () -> File?,
        publish: ((KaraokePrepJobState) -> KaraokePrepJobState) -> Unit,
        update: (Float, String) -> Unit,
    ): PreparedStemsResult {
        update(0.06f, "正在检查本地伴奏缓存…")
        val cacheDir = karaokeStore.stemsCacheDir(stemKey)
        val accFile = File(cacheDir, "acc.f32")
        val vocFile = File(cacheDir, "voc.f32")
        val pitchFile = File(cacheDir, "pitch.json")
        val sourceMarker = File(cacheDir, "source.txt")

        if (accFile.isFile && accFile.length() > 0L &&
            vocFile.isFile && vocFile.length() > 0L &&
            pitchFile.isFile && pitchFile.length() > 0L
        ) {
            val cachedPitch = runCatching {
                json.decodeFromString<PitchTrack>(pitchFile.readText(Charsets.UTF_8))
            }.getOrNull()
            if (cachedPitch != null) {
                cacheDir.setLastModified(System.currentTimeMillis())
                val isCloud = runCatching { sourceMarker.readText().trim() }.getOrNull() == "cloud"
                return PreparedStemsResult(accFile, vocFile, cachedPitch, isCloud, isLocalFallback = false)
            }
        }

        update(0.12f, "正在获取歌曲音频文件…")
        val audioFile = resolveAudio()
        if (audioFile == null || !audioFile.isFile) {
            throw IllegalStateException("未能获取当前歌曲的音频文件，请先缓冲或下载后重试")
        }
        currentCoroutineContext().ensureActive()

        val config = karaokeStore.loadConfig()
        if (config.isConfigured) {
            val cloudResult = runCatching {
                update(0.18f, "正在查询云端 AI 伴奏…")
                val check = serverClient.checkStem(config, stemKey).getOrThrow()
                if (!check.ready) {
                    update(0.24f, "正在上传音频至云端 AI 分离人声…")
                    val durationSec = (track.durationMs / 1000L).toInt().coerceAtLeast(1)
                    var job = serverClient.prepareStem(
                        config = config,
                        stemKey = stemKey,
                        songKey = songKey,
                        durationSec = durationSec,
                        audioFile = audioFile,
                    ).getOrThrow()

                    var pollCount = 0
                    while (true) {
                        val status = job.status.lowercase(Locale.ROOT)
                        if (status in setOf("done", "completed", "ready")) break
                        if (status == "failed" || status == "error") {
                            throw IllegalStateException(job.error?.ifBlank { null } ?: "云端 AI 分离失败")
                        }
                        if (pollCount++ > 200) {
                            throw IllegalStateException("云端 AI 分离超时")
                        }
                        update(0.24f + job.progress.coerceIn(0f, 1f) * 0.38f, "AI 人声分离中…")
                        delay(1500L)
                        if (job.jobId.isNotBlank()) {
                            job = serverClient.pollJob(config, job.jobId).getOrThrow()
                        } else {
                            val recheck = serverClient.checkStem(config, stemKey).getOrThrow()
                            if (recheck.ready) break
                        }
                    }
                    currentCoroutineContext().ensureActive()
                }

                val accM4a = File(cacheDir, "accompaniment.m4a")
                val vocM4a = File(cacheDir, "vocals.m4a")
                val pitchTmp = File(cacheDir, "pitch.json.tmp")
                val accTmp = File(cacheDir, "acc.f32.tmp")
                val vocTmp = File(cacheDir, "voc.f32.tmp")
                try {
                    update(0.68f, "正在下载云端 AI 伴奏与音高数据…")
                    serverClient.downloadStemAsset(config, stemKey, "accompaniment.m4a", accM4a).getOrThrow()
                    serverClient.downloadStemAsset(config, stemKey, "vocals.m4a", vocM4a).getOrThrow()
                    serverClient.downloadStemAsset(config, stemKey, "pitch.json", pitchTmp).getOrThrow()

                    update(0.82f, "正在解码伴奏与人声音轨…")
                    decodeAudioToStereoF32Pcm(accM4a, accTmp)
                    decodeAudioToStereoF32Pcm(vocM4a, vocTmp)
                    val parsedPitch = json.decodeFromString<PitchTrack>(
                        pitchTmp.readText(Charsets.UTF_8)
                    )
                    currentCoroutineContext().ensureActive()

                    replaceFileAtomically(accTmp, accFile)
                    replaceFileAtomically(vocTmp, vocFile)
                    replaceFileAtomically(pitchTmp, pitchFile)
                    sourceMarker.writeText("cloud", Charsets.UTF_8)
                    cacheDir.setLastModified(System.currentTimeMillis())
                    karaokeStore.pruneStemsCache(MAX_STEM_CACHE_BYTES, setOf(cacheDir.name))
                    PreparedStemsResult(accFile, vocFile, parsedPitch, isCloud = true, isLocalFallback = false)
                } finally {
                    runCatching { accM4a.delete() }
                    runCatching { vocM4a.delete() }
                    runCatching { pitchTmp.delete() }
                    runCatching { accTmp.delete() }
                    runCatching { vocTmp.delete() }
                }
            }

            val cloudAssets = cloudResult.getOrNull()
            if (cloudAssets != null) {
                return cloudAssets
            }
            val cloudError = cloudResult.exceptionOrNull()
            if (cloudError is CancellationException) throw cloudError
        }

        // Local offline / seamless fallback separation
        val usedCloudFallback = config.isConfigured
        if (usedCloudFallback) {
            publish { state -> state.copy(isLocalFallback = true) }
        }
        return prepareLocal(
            audioFile = audioFile,
            cacheDir = cacheDir,
            accFile = accFile,
            vocFile = vocFile,
            pitchFile = pitchFile,
            sourceMarker = sourceMarker,
            isLocalFallback = usedCloudFallback,
            update = update,
        )
    }

    private suspend fun prepareLocal(
        audioFile: File,
        cacheDir: File,
        accFile: File,
        vocFile: File,
        pitchFile: File,
        sourceMarker: File,
        isLocalFallback: Boolean,
        update: (Float, String) -> Unit,
    ): PreparedStemsResult {
        val origPcm = File(cacheDir, "orig.f32")
        val accTmp = File(cacheDir, "acc.f32.tmp")
        val vocTmp = File(cacheDir, "voc.f32.tmp")
        val pitchTmp = File(cacheDir, "pitch.json.tmp")
        try {
            update(0.32f, "正在解码歌曲音频…")
            decodeAudioToStereoF32Pcm(audioFile, origPcm)
            currentCoroutineContext().ensureActive()

            update(0.58f, "正在本地分离伴奏与人声…")
            separateMidSidePcmFiles(origPcm, accTmp, vocTmp)
            currentCoroutineContext().ensureActive()

            update(0.82f, "正在提取参考音高曲线…")
            val extractedPitch = extractLocalPitchTrack(vocTmp, channels = 2)
            pitchTmp.writeText(json.encodeToString(extractedPitch), Charsets.UTF_8)
            currentCoroutineContext().ensureActive()

            replaceFileAtomically(accTmp, accFile)
            replaceFileAtomically(vocTmp, vocFile)
            replaceFileAtomically(pitchTmp, pitchFile)
            sourceMarker.writeText("local", Charsets.UTF_8)
            cacheDir.setLastModified(System.currentTimeMillis())
            karaokeStore.pruneStemsCache(MAX_STEM_CACHE_BYTES, setOf(cacheDir.name))
            return PreparedStemsResult(accFile, vocFile, extractedPitch, isCloud = false, isLocalFallback = isLocalFallback)
        } finally {
            runCatching { origPcm.delete() }
            runCatching { accTmp.delete() }
            runCatching { vocTmp.delete() }
            runCatching { pitchTmp.delete() }
        }
    }

    private companion object {
        const val MAX_STEM_CACHE_BYTES = 500L * 1024L * 1024L

        fun replaceFileAtomically(source: File, target: File) {
            if (target.exists()) target.delete()
            if (!source.renameTo(target)) {
                source.copyTo(target, overwrite = true)
                source.delete()
            }
        }
    }
}
