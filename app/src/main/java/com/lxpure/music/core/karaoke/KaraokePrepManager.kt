package com.lxpure.music.core.karaoke

import com.lxpure.music.domain.model.Track
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    val backend: PrepBackend? = null,
)

private data class PreparedStemsResult(
    val accFile: File,
    val vocFile: File,
    val pitchTrack: PitchTrack,
    val isCloud: Boolean,
    val isLocalFallback: Boolean,
)

private data class QueuedPrep(
    val songKey: String,
    val backend: PrepBackend?,
    val resolveAudio: suspend (Track) -> File?,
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
    private val _playlistItems = MutableStateFlow<List<KaraokePlaylistItem>>(emptyList())
    val playlistItems: StateFlow<List<KaraokePlaylistItem>> = _playlistItems.asStateFlow()
    private val _queueStatuses = MutableStateFlow<Map<String, KaraokeQueueProgress>>(emptyMap())
    val queueStatuses: StateFlow<Map<String, KaraokeQueueProgress>> = _queueStatuses.asStateFlow()
    private val pendingQueue = ConcurrentLinkedQueue<QueuedPrep>()
    private val prepareMutex = Mutex()
    private val openStems = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    internal fun keepOpen(stemKey: String) { openStems.add(stemKey) }
    internal fun releaseOpen(stemKey: String) { openStems.remove(stemKey) }

    private fun pruneAfterSave(cache: File) {
        // A queued job can replace the banner while the singer still needs
        // the previous files for review/export.
        if (karaokeStore.pruneStemsCache(MAX_STEM_CACHE_BYTES, openStems + cache.name) > 0) {
            refreshPlaylistStatuses(_playlistItems.value, karaokeStore.loadConfig())
        }
    }
    private var queueWorkerJob: Job? = null
    private var currentQueueItemJob: Job? = null
    private var currentQueueSongKey: String? = null
    private var runningJob: Job? = null
    @Volatile
    private var generation = 0L

    fun savedBackend(stemKey: String): PrepBackend? = karaokeStore.getPrepBackend(stemKey)

    private fun effectiveBackend(requested: PrepBackend?, config: KaraokeServerConfig): PrepBackend? =
        requested ?: when (config.aiMode) {
            AiMode.DEVICE -> PrepBackend.DEVICE
            AiMode.SERVER -> PrepBackend.CLOUD
            AiMode.AUTO -> null
        }

    @Synchronized
    fun startOrReuse(
        track: Track,
        forceRegenerate: Boolean = false,
        backend: PrepBackend? = null,
        resolveAudio: suspend () -> File?,
    ) {
        val songKey = karaokeSongKey(track.title, track.artist)
        val stemKey = karaokeStemKey(songKey, track.durationMs)
        val config = karaokeStore.loadConfig()
        val requested = backend ?: karaokeStore.getPrepBackend(stemKey)
        val resolvedBackend = effectiveBackend(requested, config)
        val canPrepare = (!forceRegenerate && hasLocalStemCache(stemKey)) || when (resolvedBackend) {
            PrepBackend.DEVICE -> true
            PrepBackend.CLOUD -> config.isConfigured
            null -> config.canPrepare
        }
        if (!canPrepare) {
            runningJob?.cancel()
            runningJob = null
            _activeJob.value = if (resolvedBackend == PrepBackend.CLOUD) {
                KaraokePrepJobState(
                    track = track,
                    songKey = songKey,
                    stemKey = stemKey,
                    step = "请先配置云端 K 歌服务",
                    progress = 0f,
                    isReady = false,
                    isLocalFallback = false,
                    error = "请先在「设置 → K 歌服务」配置服务器地址与令牌，或改用「手机处理」",
                    accPcmFile = null,
                    vocPcmFile = null,
                    pitchTrack = null,
                    backend = resolvedBackend,
                )
            } else {
                null
            }
            return
        }
        if (backend != null) karaokeStore.savePrepBackend(stemKey, backend)
        val previous = _activeJob.value
        if (previous != null && previous.songKey != songKey && runningJob?.isActive == true &&
            _queueStatuses.value[previous.songKey]?.status == KaraokeQueueItemStatus.PREPARING
        ) {
            _queueStatuses.update { it + (previous.songKey to KaraokeQueueProgress(KaraokeQueueItemStatus.PENDING)) }
        }
        if (forceRegenerate) {
            runningJob?.cancel()
            runningJob = null
        } else {
            val current = _activeJob.value
            val hasLocalAssets = current?.accPcmFile?.isFile == true &&
                current.vocPcmFile?.isFile == true &&
                current.pitchTrack != null
            if (current != null && current.stemKey == stemKey && current.error == null &&
                ((current.isReady && hasLocalAssets) || runningJob?.isActive == true)
            ) {
                return
            }
        }
        // Take over from the background playlist queue so queue and foreground never write the same cache concurrently.
        val queueIterator = pendingQueue.iterator()
        while (queueIterator.hasNext()) {
            if (queueIterator.next().songKey == songKey) queueIterator.remove()
        }
        if (currentQueueSongKey == songKey) {
            currentQueueItemJob?.cancel()
            currentQueueItemJob = null
        }
        if (_playlistItems.value.any { it.songKey == songKey }) {
            _queueStatuses.update {
                it + (
                    songKey to KaraokeQueueProgress(
                        status = KaraokeQueueItemStatus.PREPARING,
                        progress = 0.05f,
                        detail = "正在检查本地伴奏缓存…",
                    )
                )
            }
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
            backend = resolvedBackend,
        )
        _activeJob.value = initialState
        val job = scope.launch(start = CoroutineStart.LAZY) {
            fun publish(transform: (KaraokePrepJobState) -> KaraokePrepJobState) {
                if (token == generation) {
                    _activeJob.value = transform(_activeJob.value ?: initialState)
                }
            }
            fun update(progress: Float, step: String) {
                if (token != generation) return
                val clamped = progress.coerceIn(0f, 1f)
                publish { it.copy(progress = clamped, step = step) }
                if (_queueStatuses.value[songKey]?.status == KaraokeQueueItemStatus.PREPARING) {
                    _queueStatuses.update { statuses ->
                        if (statuses.containsKey(songKey)) {
                            statuses + (
                                songKey to KaraokeQueueProgress(
                                    status = KaraokeQueueItemStatus.PREPARING,
                                    progress = clamped,
                                    detail = step,
                                )
                            )
                        } else {
                            statuses
                        }
                    }
                }
            }
            try {
                val result = prepareMutex.withLock {
                    prepare(
                        track = track,
                        songKey = songKey,
                        stemKey = stemKey,
                        resolveAudio = resolveAudio,
                        forceRegenerate = forceRegenerate,
                        backend = resolvedBackend,
                        publish = { transform -> publish(transform) },
                        update = { progress, step -> update(progress, step) },
                    )
                }
                publish { state ->
                    state.copy(
                        step = if (result.isCloud) "云端 AI 伴奏与音高线已全部就绪" else "本机 AI 伴奏与音高线已全部就绪",
                        progress = 1f,
                        isReady = true,
                        isLocalFallback = result.isLocalFallback,
                        error = null,
                        accPcmFile = result.accFile,
                        vocPcmFile = result.vocFile,
                        pitchTrack = result.pitchTrack,
                        backend = resolvedBackend,
                    )
                }
                if (_playlistItems.value.any { it.songKey == songKey }) {
                    val readyStatus = if (hasLocalStemCache(stemKey)) {
                        KaraokeQueueItemStatus.READY_LOCAL
                    } else {
                        KaraokeQueueItemStatus.READY_CLOUD
                    }
                    _queueStatuses.update { statuses ->
                        if (statuses.containsKey(songKey)) {
                            statuses + (
                                songKey to KaraokeQueueProgress(
                                    status = readyStatus,
                                    progress = 1f,
                                    detail = if (readyStatus == KaraokeQueueItemStatus.READY_LOCAL) "本机已就绪" else "云端已就绪",
                                )
                            )
                        } else {
                            statuses
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                if (token == generation && _playlistItems.value.any { it.songKey == songKey } &&
                    _queueStatuses.value[songKey]?.status == KaraokeQueueItemStatus.PREPARING
                ) {
                    _queueStatuses.update {
                        it + (songKey to KaraokeQueueProgress(KaraokeQueueItemStatus.PENDING))
                    }
                }
                throw cancel
            } catch (t: Throwable) {
                currentCoroutineContext().ensureActive()
                val message = t.message?.ifBlank { null } ?: "准备 K 歌伴奏失败"
                publish { state ->
                    state.copy(
                        step = "准备失败",
                        error = message,
                    )
                }
                if (_playlistItems.value.any { it.songKey == songKey }) {
                    _queueStatuses.update {
                        it + (songKey to KaraokeQueueProgress(KaraokeQueueItemStatus.FAILED, 0f, message))
                    }
                }
            }
        }
        runningJob = job
        job.start()
    }

    @Synchronized
    fun cancel() {
        generation++
        val key = _activeJob.value?.songKey
        if (key != null && key == currentQueueSongKey) currentQueueItemJob?.cancel()
        if (key != null && _queueStatuses.value[key]?.status == KaraokeQueueItemStatus.PREPARING) {
            _queueStatuses.update { it + (key to KaraokeQueueProgress(KaraokeQueueItemStatus.PENDING)) }
        }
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

    /** Loads the local karaoke playlist, scans cache/cloud readiness and serially preps unready songs. */
    fun loadAndSyncPlaylist(resolveAudio: suspend (Track) -> File?) {
        scope.launch {
            runCatching { karaokeStore.purgeNonAiStemCaches() }
            val localItems = runCatching { karaokeStore.listPlaylist() }.getOrDefault(emptyList())
            if (_playlistItems.value.isEmpty()) {
                _playlistItems.value = localItems
            }
            val config = karaokeStore.loadConfig()
            refreshPlaylistStatuses(_playlistItems.value, config)
            val remoteItems = if (!config.isConfigured) null else runCatching { serverClient.pullPlaylist(config, 0L).getOrThrow() }
                .getOrNull()
                ?.second
            if (remoteItems != null) {
                val merged = runCatching { karaokeStore.mergeRemotePlaylist(remoteItems) }
                    .getOrNull()
                    ?: localItems
                _playlistItems.value = merged
                refreshPlaylistStatuses(merged, config)
            }
            for (item in _playlistItems.value) {
                val status = _queueStatuses.value[item.songKey]?.status
                if (status != null &&
                    status != KaraokeQueueItemStatus.PENDING &&
                    status != KaraokeQueueItemStatus.FAILED
                ) {
                    continue
                }
                val saved = karaokeStore.getPrepBackend(item.stemKey)
                // Resume explicit per-task choices; legacy rows still only auto-queue in SERVER mode.
                val shouldResume = saved != null || config.aiMode == AiMode.SERVER
                if (shouldResume && canPrepare(saved, config)) {
                    enqueueForPrep(item.songKey, resolveAudio, saved)
                }
            }
        }
    }

    /** Adds a track to the local/server playlist and enqueues background FIFO preparation. */
    fun addToKaraokePlaylist(
        track: Track,
        backend: PrepBackend? = null,
        resolveAudio: suspend (Track) -> File?,
    ) {
        val songKey = karaokeSongKey(track.title, track.artist)
        val stemKey = karaokeStemKey(songKey, track.durationMs)
        val config = karaokeStore.loadConfig()
        val route = backend ?: karaokeStore.getPrepBackend(stemKey)
        if (!canPrepare(route, config)) return
        if (backend != null) karaokeStore.savePrepBackend(stemKey, backend)
        val now = System.currentTimeMillis()
        val item = KaraokePlaylistItem(
            songKey = songKey,
            stemKey = stemKey,
            title = track.title,
            artist = track.artist,
            album = track.album,
            coverUrl = track.coverUrl.orEmpty(),
            durationMs = track.durationMs,
            trackJson = json.encodeToString(track),
            addedAt = now,
            updatedAt = now,
        )
        scope.launch {
            val saved = runCatching { karaokeStore.addToPlaylist(item) }.getOrDefault(item)
            _playlistItems.value = runCatching { karaokeStore.listPlaylist() }
                .getOrDefault(_playlistItems.value)
            if (_queueStatuses.value[songKey] == null) {
                _queueStatuses.update {
                    it + (songKey to KaraokeQueueProgress(KaraokeQueueItemStatus.PENDING))
                }
            }
            enqueueForPrep(songKey, resolveAudio, backend)
            if (config.isConfigured) {
                scope.launch {
                    runCatching { serverClient.pushPlaylistItem(config, saved) }
                }
            }
        }
    }

    /** Removes a song from the local/server playlist and stops any pending queue work for it. */
    fun removeFromKaraokePlaylist(songKey: String) {
        val item = _playlistItems.value.firstOrNull { it.songKey == songKey }
        val iterator = pendingQueue.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().songKey == songKey) iterator.remove()
        }
        synchronized(this) {
            if (currentQueueSongKey == songKey) {
                currentQueueItemJob?.cancel()
                currentQueueItemJob = null
                currentQueueSongKey = null
            }
        }
        _playlistItems.update { items -> items.filterNot { it.songKey == songKey } }
        _queueStatuses.update { it - songKey }
        if (_activeJob.value?.songKey == songKey) {
            _activeJob.value = null
        }
        if (item != null) {
            val stemKey = item.stemKey.ifBlank { karaokeStemKey(songKey, item.durationMs) }
            karaokeStore.removePrepBackend(stemKey)
        }
        scope.launch {
            runCatching { karaokeStore.removeFromPlaylist(songKey) }
            val config = karaokeStore.loadConfig()
            if (config.isConfigured) {
                runCatching { serverClient.deletePlaylistItem(config, songKey) }
            }
        }
    }

    /** Re-scans cache/cloud readiness and re-enqueues every unready song in the playlist. */
    fun retryUnreadyInPlaylist(resolveAudio: suspend (Track) -> File?, backend: PrepBackend? = null) {
        scope.launch {
            val config = karaokeStore.loadConfig()
            if (backend == PrepBackend.CLOUD && !config.isConfigured) return@launch
            if (config.isConfigured) {
                val remoteItems = runCatching { serverClient.pullPlaylist(config, 0L).getOrThrow() }
                    .getOrNull()
                    ?.second
                if (remoteItems != null) {
                    runCatching { karaokeStore.mergeRemotePlaylist(remoteItems) }
                        .getOrNull()
                        ?.let { merged -> _playlistItems.value = merged }
                }
            }
            val items = _playlistItems.value
            val statuses = _queueStatuses.value.toMutableMap()
            val toEnqueue = mutableListOf<Pair<String, PrepBackend?>>()
            for (item in items) {
                val existing = statuses[item.songKey]?.status
                if (existing == KaraokeQueueItemStatus.PREPARING ||
                    existing == KaraokeQueueItemStatus.QUEUED
                ) {
                    continue
                }
                if (backend != null) karaokeStore.savePrepBackend(item.stemKey, backend)
                val saved = backend ?: karaokeStore.getPrepBackend(item.stemKey)
                if (!canPrepare(saved, config)) continue
                when {
                    hasLocalStemCache(item.stemKey) -> statuses[item.songKey] = KaraokeQueueProgress(
                        status = KaraokeQueueItemStatus.READY_LOCAL,
                        progress = 1f,
                        detail = "本机已就绪",
                    )
                    item.stemReady && usesCloudStems(saved, config) -> statuses[item.songKey] = KaraokeQueueProgress(
                        status = KaraokeQueueItemStatus.READY_CLOUD,
                        progress = 1f,
                        detail = "云端已就绪",
                    )
                    else -> {
                        statuses.remove(item.songKey)
                        toEnqueue.add(item.songKey to saved)
                    }
                }
            }
            _queueStatuses.value = statuses
            for ((songKey, route) in toEnqueue) {
                enqueueForPrep(songKey, resolveAudio, route)
            }
        }
    }

    private fun canPrepare(backend: PrepBackend?, config: KaraokeServerConfig): Boolean = when (backend) {
        PrepBackend.DEVICE -> true
        PrepBackend.CLOUD -> config.isConfigured
        null -> config.canPrepare
    }

    private fun usesCloudStems(backend: PrepBackend?, config: KaraokeServerConfig): Boolean = when (backend) {
        PrepBackend.DEVICE -> false
        PrepBackend.CLOUD -> config.isConfigured
        null -> config.useCloudStems
    }

    /** Decodes the stored Track JSON for a playlist item, falling back to lightweight metadata. */
    fun decodeTrack(item: KaraokePlaylistItem): Track {
        val parsed = runCatching { json.decodeFromString<Track>(item.trackJson) }.getOrNull()
        if (parsed != null) {
            return parsed.copy(
                title = parsed.title.ifBlank { item.title },
                artist = parsed.artist.ifBlank { item.artist },
                album = parsed.album.ifBlank { item.album },
                coverUrl = parsed.coverUrl ?: item.coverUrl.ifBlank { null },
                durationMs = if (parsed.durationMs > 0L) parsed.durationMs else item.durationMs,
            )
        }
        return Track(
            id = "karaoke_${item.songKey}",
            title = item.title,
            artist = item.artist,
            album = item.album,
            durationMs = item.durationMs,
            coverUrl = item.coverUrl.ifBlank { null },
        )
    }

    private fun refreshPlaylistStatuses(items: List<KaraokePlaylistItem>, config: KaraokeServerConfig) {
        val activeKeys = items.map { it.songKey }.toSet()
        val updated = _queueStatuses.value.filterKeys { it in activeKeys }.toMutableMap()
        for (item in items) {
            val existingStatus = updated[item.songKey]?.status
            if (existingStatus == KaraokeQueueItemStatus.QUEUED ||
                existingStatus == KaraokeQueueItemStatus.PREPARING
            ) {
                continue
            }
            when {
                hasLocalStemCache(item.stemKey) -> updated[item.songKey] = KaraokeQueueProgress(
                    status = KaraokeQueueItemStatus.READY_LOCAL,
                    progress = 1f,
                    detail = "本机已就绪",
                )
                item.stemReady && usesCloudStems(karaokeStore.getPrepBackend(item.stemKey), config) ->
                    updated[item.songKey] = KaraokeQueueProgress(
                        status = KaraokeQueueItemStatus.READY_CLOUD,
                        progress = 1f,
                        detail = "云端已就绪",
                    )
                existingStatus == KaraokeQueueItemStatus.READY_CLOUD &&
                    !usesCloudStems(karaokeStore.getPrepBackend(item.stemKey), config) ->
                    updated.remove(item.songKey)
                existingStatus == null || existingStatus == KaraokeQueueItemStatus.READY_LOCAL ||
                    existingStatus == KaraokeQueueItemStatus.FAILED ->
                    updated[item.songKey] = KaraokeQueueProgress(KaraokeQueueItemStatus.PENDING)
            }
        }
        _queueStatuses.value = updated
    }

    private fun isAiStemCacheDir(cacheDir: File): Boolean =
        runCatching { File(cacheDir, "source.txt").readText(Charsets.UTF_8).trim() }.getOrNull() in setOf("cloud", "device_ai")

    private fun hasLocalStemCache(stemKey: String): Boolean {
        if (stemKey.isBlank()) return false
        val cacheDir = karaokeStore.stemsCacheDir(stemKey)
        val accFile = File(cacheDir, "acc.f32")
        if (!isAiStemCacheDir(cacheDir)) return false
        val vocFile = File(cacheDir, "voc.f32")
        val pitchFile = File(cacheDir, "pitch.json")
        return accFile.isFile && accFile.length() > 0L &&
            vocFile.isFile && vocFile.length() > 0L &&
            pitchFile.isFile && pitchFile.length() > 0L
    }

    /** Returns true when a complete AI stem cache exists locally for [stemKey]. */
    fun hasValidLocalAiCache(stemKey: String): Boolean = hasLocalStemCache(stemKey)

    @Synchronized
    private fun enqueueForPrep(songKey: String, resolveAudio: suspend (Track) -> File?, backend: PrepBackend? = null) {
        val status = _queueStatuses.value[songKey]?.status
        if (status == KaraokeQueueItemStatus.QUEUED ||
            status == KaraokeQueueItemStatus.PREPARING ||
            status == KaraokeQueueItemStatus.READY_LOCAL ||
            status == KaraokeQueueItemStatus.READY_CLOUD
        ) {
            return
        }
        if (pendingQueue.any { it.songKey == songKey }) return
        pendingQueue.add(QueuedPrep(songKey, backend, resolveAudio))
        _queueStatuses.update {
            it + (songKey to KaraokeQueueProgress(KaraokeQueueItemStatus.QUEUED, 0f, "排队中"))
        }
        if (queueWorkerJob?.isActive != true) {
            queueWorkerJob = scope.launch { runQueueWorker() }
        }
    }

    private suspend fun runQueueWorker() {
        while (true) {
            val next = synchronized(this) {
                val polled = pendingQueue.poll()
                if (polled == null) {
                    queueWorkerJob = null
                }
                polled
            } ?: break
            val itemJob = scope.launch(start = CoroutineStart.LAZY) {
                prepareMutex.withLock { processQueueItem(next) }
            }
            synchronized(this) {
                currentQueueItemJob = itemJob
                currentQueueSongKey = next.songKey
            }
            itemJob.start()
            try {
                itemJob.join()
            } finally {
                synchronized(this) {
                    if (currentQueueItemJob === itemJob) {
                        currentQueueItemJob = null
                        currentQueueSongKey = null
                    }
                }
            }
        }
    }

    private fun publishQueueJobIfIdle(job: KaraokePrepJobState?) {
        if (runningJob?.isActive == true) return
        _activeJob.value = job
    }

    private suspend fun processQueueItem(entry: QueuedPrep) {
        val item = _playlistItems.value.firstOrNull { it.songKey == entry.songKey } ?: return
        val track = decodeTrack(item)
        val songKey = item.songKey
        val stemKey = item.stemKey.ifBlank { karaokeStemKey(songKey, item.durationMs) }
        val backend = entry.backend ?: karaokeStore.getPrepBackend(stemKey)
        val cacheDir = karaokeStore.stemsCacheDir(stemKey)
        val accFile = File(cacheDir, "acc.f32")
        val vocFile = File(cacheDir, "voc.f32")
        val pitchFile = File(cacheDir, "pitch.json")

        var currentJob = KaraokePrepJobState(
            track = track,
            songKey = songKey,
            stemKey = stemKey,
            step = "正在检查本地伴奏缓存…",
            progress = 0.02f,
            isReady = false,
            isLocalFallback = false,
            error = null,
            accPcmFile = null,
            vocPcmFile = null,
            pitchTrack = null,
            backend = backend,
        )

        val queueContext = currentCoroutineContext()
        fun publish(progress: Float, detail: String) {
            queueContext.ensureActive()
            val clamped = progress.coerceIn(0f, 1f)
            if (_playlistItems.value.any { it.songKey == songKey }) {
                _queueStatuses.update { current ->
                    if (current.containsKey(songKey)) {
                        current + (
                            songKey to KaraokeQueueProgress(
                                status = KaraokeQueueItemStatus.PREPARING,
                                progress = clamped,
                                detail = detail,
                            )
                        )
                    } else {
                        current
                    }
                }
            }
            currentJob = currentJob.copy(step = detail, progress = clamped, error = null)
            publishQueueJobIfIdle(currentJob)
        }

        _queueStatuses.update {
            if (it.containsKey(songKey)) {
                it + (
                    songKey to KaraokeQueueProgress(
                        status = KaraokeQueueItemStatus.PREPARING,
                        progress = 0.02f,
                        detail = "正在检查本地伴奏缓存…",
                    )
                )
            } else {
                it
            }
        }
        publishQueueJobIfIdle(currentJob)

        try {
            // 1) Cached cloud AI stems short-circuit; non-AI cache dirs are purged instead of reused.
            val cachedPitch = if (accFile.isFile && accFile.length() > 0L &&
                vocFile.isFile && vocFile.length() > 0L &&
                pitchFile.isFile && pitchFile.length() > 0L
            ) {
                if (!isAiStemCacheDir(cacheDir)) {
                    karaokeStore.deleteStemCache(stemKey)
                    karaokeStore.stemsCacheDir(stemKey)
                    null
                } else {
                    runCatching {
                        json.decodeFromString<PitchTrack>(pitchFile.readText(Charsets.UTF_8))
                    }.getOrNull()
                }
            } else {
                null
            }
            if (cachedPitch != null) {
                val effectivePitch = if (cachedPitch.version < 5) {
                    upgradeLegacyPitchTrack(karaokeStore.loadConfig(), stemKey, pitchFile, cachedPitch, backend)
                } else {
                    cachedPitch
                }
                cacheDir.setLastModified(System.currentTimeMillis())
                finishQueueItemLocal(item, track, currentJob, accFile, vocFile, effectivePitch)
                return
            }

            // 2) Cloud-ready / cloud prepare (metadata only; stems download on demand when singing)
            val config = karaokeStore.loadConfig()
            when (backend) {
                PrepBackend.DEVICE -> {
                    publish(0.18f, "正在获取歌曲音频…")
                    val song = entry.resolveAudio(track)?.takeIf { it.isFile } ?: error("请先缓冲或下载歌曲后重试")
                    val local = prepareDevice(song, cacheDir, ::publish)
                    finishQueueItemLocal(item, track, currentJob, accFile, vocFile, local.pitchTrack)
                    return
                }
                PrepBackend.CLOUD -> {
                    if (!config.isConfigured) {
                        throw IllegalStateException("请先在「设置 → K 歌服务」配置服务器地址与访问令牌")
                    }
                }
                null -> {
                    if (!config.canPrepare) {
                        throw IllegalStateException("请先在「设置 → K 歌服务」配置服务器地址与访问令牌")
                    }
                    if (config.aiMode != AiMode.SERVER) {
                        if (cloudHit(config, stemKey)) {
                            finishQueueItemCloud(item, track, currentJob)
                            return
                        }
                        publish(0.18f, "正在获取歌曲音频…")
                        val song = entry.resolveAudio(track)?.takeIf { it.isFile } ?: error("请先缓冲或下载歌曲后重试")
                        val local = prepareDevice(song, cacheDir, ::publish)
                        finishQueueItemLocal(item, track, currentJob, accFile, vocFile, local.pitchTrack)
                        return
                    }
                }
            }
            val cloudResult = runCatching {
                publish(0.06f, "正在查询云端 AI 伴奏…")
                val check = serverClient.checkStem(config, stemKey).getOrThrow()
                if (!check.ready) {
                    publish(0.12f, "正在获取歌曲音频…")
                    val audioFile = entry.resolveAudio(track)
                    if (audioFile == null || !audioFile.isFile) {
                        throw IllegalStateException("未能获取当前歌曲的音频文件，请先缓冲或下载后重试")
                    }
                    currentCoroutineContext().ensureActive()
                    publish(0.18f, "正在上传音频至云端 AI 分离人声…")
                    val durationSec = (track.durationMs / 1000L).toInt().coerceAtLeast(1)
                    check(karaokeStore.loadConfig() == config) { "解析设置已变更，请重试" }
                    var job = serverClient.prepareStem(
                        config = config,
                        stemKey = stemKey,
                        songKey = songKey,
                        durationSec = durationSec,
                        audioFile = audioFile,
                    ).getOrThrow()
                    var pollCount = 0
                    var consecutivePollErrors = 0
                    while (true) {
                        val status = job.status.lowercase(Locale.ROOT)
                        if (status in setOf("done", "completed", "ready")) break
                        if (status == "failed" || status == "error") {
                            throw IllegalStateException(job.error?.ifBlank { null } ?: "云端 AI 分离失败")
                        }
                        if (pollCount++ > 200) {
                            throw IllegalStateException("云端 AI 分离超时")
                        }
                        publish(0.20f + job.progress.coerceIn(0f, 1f) * 0.76f, "AI 人声分离中…")
                        delay(1500L)
                        currentCoroutineContext().ensureActive()
                        val nextPoll = if (job.jobId.isNotBlank()) {
                            serverClient.pollJob(config, job.jobId)
                        } else {
                            serverClient.checkStem(config, stemKey).map { recheck ->
                                if (recheck.ready) job.copy(status = "done", progress = 1f) else job
                            }
                        }
                        val polled = nextPoll.getOrNull()
                        if (polled != null) {
                            consecutivePollErrors = 0
                            job = polled
                        } else {
                            val err = nextPoll.exceptionOrNull()
                            if (err is CancellationException) throw err
                            if (++consecutivePollErrors >= 3) {
                                throw err ?: IllegalStateException("查询云端分离进度失败")
                            }
                        }
                    }
                }
            }
            val cloudError = cloudResult.exceptionOrNull()
            if (cloudError != null) {
                if (cloudError is CancellationException) throw cloudError
                throw cloudError
            }
            currentCoroutineContext().ensureActive()
            finishQueueItemCloud(item, track, currentJob)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            if (_playlistItems.value.any { it.songKey == songKey }) {
                val message = t.message?.ifBlank { null } ?: "准备 K 歌伴奏失败"
                _queueStatuses.update {
                    it + (songKey to KaraokeQueueProgress(KaraokeQueueItemStatus.FAILED, 0f, message))
                }
                val failedJob = currentJob.copy(step = "准备失败", error = message)
                if (runningJob?.isActive != true && _activeJob.value?.stemKey == stemKey) {
                    _activeJob.value = failedJob
                }
            }
        }
    }

    private fun finishQueueItemLocal(
        item: KaraokePlaylistItem,
        track: Track,
        baseJob: KaraokePrepJobState,
        accFile: File,
        vocFile: File,
        pitchTrack: PitchTrack,
        isLocalFallback: Boolean = false,
    ) {
        if (_playlistItems.value.none { it.songKey == item.songKey }) return
        _queueStatuses.update {
            it + (item.songKey to KaraokeQueueProgress(KaraokeQueueItemStatus.READY_LOCAL, 1f, "本机已就绪"))
        }
        val readyJob = baseJob.copy(
            track = track,
            step = "本机 AI 伴奏与音高线已就绪",
            progress = 1f,
            isReady = true,
            isLocalFallback = isLocalFallback,
            error = null,
            accPcmFile = accFile,
            vocPcmFile = vocFile,
            pitchTrack = pitchTrack,
        )
        publishQueueJobIfIdle(readyJob)
    }

    private fun finishQueueItemCloud(
        item: KaraokePlaylistItem,
        track: Track,
        baseJob: KaraokePrepJobState,
    ) {
        if (_playlistItems.value.none { it.songKey == item.songKey }) return
        _queueStatuses.update {
            it + (item.songKey to KaraokeQueueProgress(KaraokeQueueItemStatus.READY_CLOUD, 1f, "云端已就绪"))
        }
        val readyJob = baseJob.copy(
            track = track,
            step = "云端 AI 伴奏与音高线已就绪",
            progress = 1f,
            isReady = true,
            isLocalFallback = false,
            error = null,
            accPcmFile = null,
            vocPcmFile = null,
            pitchTrack = null,
        )
        publishQueueJobIfIdle(readyJob)
    }

    private suspend fun cloudHit(config: KaraokeServerConfig, stemKey: String): Boolean {
        if (!config.useCloudStems) return false
        val hit = serverClient.checkStem(config, stemKey).getOrNull()?.ready == true
        currentCoroutineContext().ensureActive()
        return hit
    }

    private suspend fun prepareDevice(song: File, cache: File, update: (Float, String) -> Unit): PreparedStemsResult {
        currentCoroutineContext().ensureActive()
        val track = karaokeStore.localAi().prepare(song, cache, update)
        cache.setLastModified(System.currentTimeMillis())
        pruneAfterSave(cache)
        return PreparedStemsResult(File(cache, "acc.f32"), File(cache, "voc.f32"), track, false, false)
    }

    private suspend fun prepare(
        track: Track,
        songKey: String,
        stemKey: String,
        resolveAudio: suspend () -> File?,
        forceRegenerate: Boolean = false,
        backend: PrepBackend? = null,
        publish: ((KaraokePrepJobState) -> KaraokePrepJobState) -> Unit,
        update: (Float, String) -> Unit,
    ): PreparedStemsResult {
        update(0.06f, "正在检查本地伴奏缓存…")
        val cacheDir = karaokeStore.stemsCacheDir(stemKey)
        val accFile = File(cacheDir, "acc.f32")
        val vocFile = File(cacheDir, "voc.f32")
        val pitchFile = File(cacheDir, "pitch.json")
        val sourceMarker = File(cacheDir, "source.txt")
        val config = karaokeStore.loadConfig()

        if (!forceRegenerate && accFile.isFile && accFile.length() > 0L &&
            vocFile.isFile && vocFile.length() > 0L &&
            pitchFile.isFile && pitchFile.length() > 0L
        ) {
            if (!isAiStemCacheDir(cacheDir)) {
                karaokeStore.deleteStemCache(stemKey)
                karaokeStore.stemsCacheDir(stemKey)
            } else {
                val cachedPitch = runCatching {
                    json.decodeFromString<PitchTrack>(pitchFile.readText(Charsets.UTF_8))
                }.getOrNull()
                if (cachedPitch != null) {
                    val effectivePitch = if (cachedPitch.version < 5) {
                        upgradeLegacyPitchTrack(config, stemKey, pitchFile, cachedPitch, backend)
                    } else {
                        cachedPitch
                    }
                    cacheDir.setLastModified(System.currentTimeMillis())
                    return PreparedStemsResult(accFile, vocFile, effectivePitch, sourceMarker.readText().trim() == "cloud", false)
                }
            }
        }

        var resolvedAudio: File? = null
        suspend fun requireAudioFile(): File {
            resolvedAudio?.takeIf { it.isFile }?.let { return it }
            update(0.18f, "正在获取歌曲音频文件…")
            val file = resolveAudio()
            if (file == null || !file.isFile) {
                throw IllegalStateException("未能获取当前歌曲的音频文件，请先缓冲或下载后重试")
            }
            currentCoroutineContext().ensureActive()
            resolvedAudio = file
            return file
        }

        val smart = backend == null && config.aiMode == AiMode.AUTO
        when (backend) {
            PrepBackend.CLOUD -> if (!config.isConfigured) {
                throw IllegalStateException("请先在「设置 → K 歌服务」配置服务器地址与访问令牌")
            }
            PrepBackend.DEVICE -> Unit
            null -> if (!config.canPrepare) {
                throw IllegalStateException("请先在「设置 → K 歌服务」配置服务器地址与访问令牌")
            }
        }
        val useDevice = when (backend) {
            PrepBackend.DEVICE -> true
            PrepBackend.CLOUD -> false
            null -> config.aiMode == AiMode.DEVICE || (smart && (forceRegenerate || !cloudHit(config, stemKey)))
        }
        if (useDevice) {
            return prepareDevice(requireAudioFile(), cacheDir, update)
        }
        val cloudResult = runCatching {
            update(0.14f, if (forceRegenerate) "正在重新生成云端 AI 伴奏…" else "正在查询云端 AI 伴奏…")
            val needsPrepare = !smart && (forceRegenerate || !serverClient.checkStem(config, stemKey).getOrThrow().ready)
            if (needsPrepare) {
                val audioFile = requireAudioFile()
                update(0.24f, "正在上传音频至云端 AI 分离人声…")
                val durationSec = (track.durationMs / 1000L).toInt().coerceAtLeast(1)
                check(karaokeStore.loadConfig() == config) { "解析设置已变更，请重试" }
                var job = serverClient.prepareStem(
                    config = config,
                    stemKey = stemKey,
                    songKey = songKey,
                    durationSec = durationSec,
                    audioFile = audioFile,
                    force = forceRegenerate,
                ).getOrThrow()

                var pollCount = 0
                var consecutivePollErrors = 0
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
                    currentCoroutineContext().ensureActive()
                    val nextPoll = if (job.jobId.isNotBlank()) {
                        serverClient.pollJob(config, job.jobId)
                    } else {
                        serverClient.checkStem(config, stemKey).map { recheck ->
                            if (recheck.ready) job.copy(status = "done", progress = 1f) else job
                        }
                    }
                    val polled = nextPoll.getOrNull()
                    if (polled != null) {
                        consecutivePollErrors = 0
                        job = polled
                    } else {
                        val err = nextPoll.exceptionOrNull()
                        if (err is CancellationException) throw err
                        if (++consecutivePollErrors >= 3) {
                            throw err ?: IllegalStateException("查询云端分离进度失败")
                        }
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
                pruneAfterSave(cacheDir)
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
        if (smart) return prepareDevice(requireAudioFile(), cacheDir, update)
        throw cloudError ?: IllegalStateException("云端 AI 分离失败")
    }

    /**
     * Upgrades a cached older pitch track: re-downloads a fresh v5 pitch.json when
     * the server is configured, falling back to the cached track (or smoothing legacy v1 bars).
     */
    private fun upgradeLegacyPitchTrack(
        config: KaraokeServerConfig,
        stemKey: String,
        pitchFile: File,
        cachedPitch: PitchTrack,
        backend: PrepBackend? = null,
    ): PitchTrack {
        val pitchTmp = File(pitchFile.parentFile, "pitch.json.tmp")
        val allowCloud = usesCloudStems(backend, config)
        if (allowCloud) {
            val downloaded = runCatching {
                serverClient.downloadStemAsset(config, stemKey, "pitch.json", pitchTmp).getOrThrow()
                val parsed = json.decodeFromString<PitchTrack>(pitchTmp.readText(Charsets.UTF_8))
                if (parsed.version >= 5) {
                    replaceFileAtomically(pitchTmp, pitchFile)
                    parsed
                } else {
                    null
                }
            }.getOrNull()
            runCatching { pitchTmp.delete() }
            if (downloaded != null) return downloaded
        }
        if (!allowCloud) {
            val refreshed = runCatching {
                val track = karaokeStore.localAi().refreshPitch(checkNotNull(pitchFile.parentFile))
                check(track.bars.isNotEmpty() || cachedPitch.bars.isEmpty())
                pitchTmp.writeText(json.encodeToString(track), Charsets.UTF_8)
                java.nio.file.Files.move(pitchTmp.toPath(), pitchFile.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                track
            }.onFailure { pitchTmp.delete() }.getOrNull()
            if (refreshed != null) return refreshed
        }
        if (cachedPitch.version >= 2) return cachedPitch
        val smoothed = smoothPitchTrack(cachedPitch)
        runCatching {
            pitchTmp.writeText(json.encodeToString(smoothed), Charsets.UTF_8)
            replaceFileAtomically(pitchTmp, pitchFile)
        }.onFailure { runCatching { pitchTmp.delete() } }
        return smoothed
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
