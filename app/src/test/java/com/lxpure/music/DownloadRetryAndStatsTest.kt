package com.lxpure.music

import com.lxpure.music.core.download.DownloadManager
import com.lxpure.music.core.musicsdk.MusicAggregator
import com.lxpure.music.core.userapi.UserApiManager
import com.lxpure.music.core.userapi.UserApiManager.ResolveCandidate
import com.lxpure.music.data.local.DownloadDao
import com.lxpure.music.data.local.DownloadEntity
import com.lxpure.music.data.local.roomJson
import com.lxpure.music.domain.model.AudioQuality
import com.lxpure.music.domain.model.DownloadRecord
import com.lxpure.music.domain.model.DownloadStats
import com.lxpure.music.domain.model.DownloadStatus
import com.lxpure.music.domain.model.MusicSource
import com.lxpure.music.domain.model.Track
import com.lxpure.music.domain.model.UserApiRuntimeStatus
import com.lxpure.music.domain.model.UserApiSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class DownloadRetryAndStatsTest {

    @Test
    fun downloadStatsFromCountsStatusesAndIncompleteTotal() {
        val empty = DownloadStats.from(emptyList())
        assertEquals(0, empty.totalCount)
        assertEquals(0, empty.completedCount)
        assertEquals(0, empty.inProgressCount)
        assertEquals(0, empty.failedCount)
        assertEquals(0, empty.incompleteCount)

        val allCompleted = DownloadStats.from(
            listOf(
                sampleRecord("1", DownloadStatus.COMPLETED),
                sampleRecord("2", DownloadStatus.COMPLETED)
            )
        )
        assertEquals(2, allCompleted.totalCount)
        assertEquals(2, allCompleted.completedCount)
        assertEquals(0, allCompleted.inProgressCount)
        assertEquals(0, allCompleted.failedCount)
        assertEquals(0, allCompleted.incompleteCount)

        val mixed = DownloadStats.from(
            listOf(
                sampleRecord("1", DownloadStatus.COMPLETED),
                sampleRecord("2", DownloadStatus.QUEUED),
                sampleRecord("3", DownloadStatus.DOWNLOADING),
                sampleRecord("4", DownloadStatus.FAILED),
                sampleRecord("5", DownloadStatus.FAILED),
                sampleRecord("6", DownloadStatus.COMPLETED)
            )
        )
        assertEquals(6, mixed.totalCount)
        assertEquals(2, mixed.completedCount)
        assertEquals(2, mixed.inProgressCount)
        assertEquals(2, mixed.failedCount)
        assertEquals(4, mixed.incompleteCount)
    }

    @Test
    fun retryAllFailedDownloadsOnlyRetriesFailedWithOriginalQualityAndSkipsLocal() = runBlocking {
        val tempRoot = File(System.getProperty("java.io.tmpdir"), "lxpure_dl_retry_${System.nanoTime()}")
        val downloadDir = File(tempRoot, "downloads").apply { assertTrue(mkdirs()) }
        val existingFile = File(tempRoot, "completed.mp3").apply {
            writeBytes(ByteArray(4096) { 0x11 })
        }
        val (server, serverThread, baseUrl) = startAudioServer()

        try {
            val httpClient = OkHttpClient.Builder()
                .connectTimeout(3, TimeUnit.SECONDS)
                .readTimeout(3, TimeUnit.SECONDS)
                .build()
            val dao = FakeInMemoryDownloadDao()
            val requestedQualities = CopyOnWriteArrayList<String>()
            val userApi = createTestUserApi(httpClient) { candidate ->
                requestedQualities.add("${candidate.track.id}:${candidate.quality.lxType}")
                val ext = if (candidate.quality == AudioQuality.FLAC) "flac" else "mp3"
                Result.success("$baseUrl/${candidate.track.id}.$ext")
            }
            val manager = DownloadManager.createForTesting(
                downloadDir = downloadDir,
                downloadDao = dao,
                httpClient = httpClient,
                userApiManager = userApi
            )

            val completedTrack = Track(id = "c_done", title = "已完成", artist = "A", source = MusicSource.WY)
            val queuedTrack = Track(id = "q_wait", title = "等待中", artist = "A", source = MusicSource.WY)
            val downloadingTrack = Track(id = "d_run", title = "下载中", artist = "A", source = MusicSource.WY)
            val failedFlacTrack = Track(id = "f_flac", title = "失败无损", artist = "A", source = MusicSource.WY)
            val failedLowTrack = Track(id = "f_128", title = "失败标准", artist = "A", source = MusicSource.WY)
            val localTrack = Track(id = "l_local", title = "本地曲", artist = "A", source = MusicSource.LOCAL)

            val completedEntity = DownloadEntity(
                trackId = completedTrack.id,
                trackJson = roomJson.encodeToString(completedTrack),
                quality = AudioQuality.FLAC.lxType,
                status = DownloadStatus.COMPLETED.name,
                progress = 1f,
                filePath = existingFile.absolutePath,
                totalBytes = existingFile.length(),
                errorMessage = null,
                updatedAt = 1_000L
            )
            val queuedEntity = DownloadEntity(
                trackId = queuedTrack.id,
                trackJson = roomJson.encodeToString(queuedTrack),
                quality = AudioQuality.Q320K.lxType,
                status = DownloadStatus.QUEUED.name,
                progress = 0f,
                filePath = null,
                totalBytes = 0L,
                errorMessage = null,
                updatedAt = 2_000L
            )
            val downloadingEntity = DownloadEntity(
                trackId = downloadingTrack.id,
                trackJson = roomJson.encodeToString(downloadingTrack),
                quality = AudioQuality.FLAC.lxType,
                status = DownloadStatus.DOWNLOADING.name,
                progress = 0.4f,
                filePath = null,
                totalBytes = 1_000_000L,
                errorMessage = null,
                updatedAt = 3_000L
            )
            val failedFlacEntity = DownloadEntity(
                trackId = failedFlacTrack.id,
                trackJson = roomJson.encodeToString(failedFlacTrack),
                quality = AudioQuality.FLAC.lxType,
                status = DownloadStatus.FAILED.name,
                progress = 0f,
                filePath = null,
                totalBytes = 0L,
                errorMessage = "网络异常",
                updatedAt = 4_000L
            )
            val failedLowEntity = DownloadEntity(
                trackId = failedLowTrack.id,
                trackJson = roomJson.encodeToString(failedLowTrack),
                quality = AudioQuality.Q128K.lxType,
                status = DownloadStatus.FAILED.name,
                progress = 0f,
                filePath = null,
                totalBytes = 0L,
                errorMessage = "网络异常",
                updatedAt = 5_000L
            )
            val localEntity = DownloadEntity(
                trackId = localTrack.id,
                trackJson = roomJson.encodeToString(localTrack),
                quality = AudioQuality.Q320K.lxType,
                status = DownloadStatus.FAILED.name,
                progress = 0f,
                filePath = null,
                totalBytes = 0L,
                errorMessage = "本地文件不可下载",
                updatedAt = 6_000L
            )
            for (entity in listOf(
                completedEntity,
                queuedEntity,
                downloadingEntity,
                failedFlacEntity,
                failedLowEntity,
                localEntity
            )) {
                dao.upsert(entity)
            }

            val summary = CompletableDeferred<Pair<Int, Int>>()
            manager.retryAllFailedDownloads { queued, skipped -> summary.complete(queued to skipped) }
            val (queuedCount, skippedCount) = withTimeout(10_000L) { summary.await() }
            assertEquals(2, queuedCount)
            assertEquals(1, skippedCount)

            val completedFlac = awaitStatus(dao, failedFlacTrack.id, DownloadStatus.COMPLETED)
            val completedLow = awaitStatus(dao, failedLowTrack.id, DownloadStatus.COMPLETED)
            assertEquals(AudioQuality.FLAC.lxType, completedFlac.quality)
            assertEquals(AudioQuality.Q128K.lxType, completedLow.quality)
            assertNotNull(completedFlac.filePath)
            assertNotNull(completedLow.filePath)
            assertTrue(File(completedFlac.filePath!!).isFile)
            assertTrue(File(completedLow.filePath!!).isFile)
            assertTrue(
                "FLAC record must request FLAC first, got $requestedQualities",
                requestedQualities.any { it == "${failedFlacTrack.id}:flac" }
            )
            assertTrue(
                "Q128K record must request 128k, got $requestedQualities",
                requestedQualities.any { it == "${failedLowTrack.id}:128k" }
            )
            assertTrue(
                "Q128K record must not request higher tiers, got $requestedQualities",
                requestedQualities.none { it.startsWith("${failedLowTrack.id}:") && !it.endsWith(":128k") }
            )

            // Non-FAILED and local records must remain untouched
            assertEquals(completedEntity, dao.getById(completedTrack.id))
            assertEquals(queuedEntity, dao.getById(queuedTrack.id))
            assertEquals(downloadingEntity, dao.getById(downloadingTrack.id))
            assertEquals(localEntity, dao.getById(localTrack.id))
        } finally {
            runCatching { server.close() }
            serverThread.join(1_000L)
            runCatching { tempRoot.deleteRecursively() }
        }
    }

    @Test
    fun retryAllFailedDownloadsReturnsZeroZeroWhenNoFailedRecords() = runBlocking {
        val tempRoot = File(System.getProperty("java.io.tmpdir"), "lxpure_dl_noretry_${System.nanoTime()}")
        val downloadDir = File(tempRoot, "downloads").apply { assertTrue(mkdirs()) }
        val fetchCalls = AtomicInteger(0)
        try {
            val httpClient = OkHttpClient.Builder().build()
            val dao = FakeInMemoryDownloadDao()
            val userApi = createTestUserApi(httpClient) {
                fetchCalls.incrementAndGet()
                Result.failure(IllegalStateException("should not fetch"))
            }
            val manager = DownloadManager.createForTesting(
                downloadDir = downloadDir,
                downloadDao = dao,
                httpClient = httpClient,
                userApiManager = userApi
            )
            val doneTrack = Track(id = "only_done", title = "已完成", artist = "A", source = MusicSource.WY)
            dao.upsert(
                DownloadEntity(
                    trackId = doneTrack.id,
                    trackJson = roomJson.encodeToString(doneTrack),
                    quality = AudioQuality.FLAC.lxType,
                    status = DownloadStatus.COMPLETED.name,
                    progress = 1f,
                    filePath = "/tmp/only_done.flac",
                    totalBytes = 2048L,
                    errorMessage = null
                )
            )

            val summary = CompletableDeferred<Pair<Int, Int>>()
            manager.retryAllFailedDownloads { queued, skipped -> summary.complete(queued to skipped) }
            val (queued, skipped) = withTimeout(10_000L) { summary.await() }
            assertEquals(0, queued)
            assertEquals(0, skipped)
            assertEquals(0, fetchCalls.get())
        } finally {
            runCatching { tempRoot.deleteRecursively() }
        }
    }

    @Test
    fun retryAllFailedDownloadsDeduplicatesConcurrentRetriesForSameTrack() = runBlocking {
        val tempRoot = File(System.getProperty("java.io.tmpdir"), "lxpure_dl_dedupe_${System.nanoTime()}")
        val downloadDir = File(tempRoot, "downloads").apply { assertTrue(mkdirs()) }
        val (server, serverThread, baseUrl) = startAudioServer()
        try {
            val httpClient = OkHttpClient.Builder()
                .connectTimeout(3, TimeUnit.SECONDS)
                .readTimeout(3, TimeUnit.SECONDS)
                .build()
            val dao = FakeInMemoryDownloadDao()
            val queuedUpsertGate = CompletableDeferred<Unit>()
            dao.blockNextQueuedUpsert = queuedUpsertGate
            val fetchCalls = AtomicInteger(0)
            val userApi = createTestUserApi(httpClient) { candidate ->
                fetchCalls.incrementAndGet()
                Result.success("$baseUrl/${candidate.track.id}.mp3")
            }
            val manager = DownloadManager.createForTesting(
                downloadDir = downloadDir,
                downloadDao = dao,
                httpClient = httpClient,
                userApiManager = userApi
            )
            val failedTrack = Track(id = "f_dedupe", title = "重复重试", artist = "A", source = MusicSource.WY)
            val failedEntity = DownloadEntity(
                trackId = failedTrack.id,
                trackJson = roomJson.encodeToString(failedTrack),
                quality = AudioQuality.Q320K.lxType,
                status = DownloadStatus.FAILED.name,
                progress = 0f,
                filePath = null,
                totalBytes = 0L,
                errorMessage = "失败",
                updatedAt = 1_000L
            )
            dao.upsert(failedEntity)

            // First retry enqueues the track; its job is blocked before writing QUEUED so DAO still reports FAILED.
            val firstSummary = CompletableDeferred<Pair<Int, Int>>()
            manager.retryAllFailedDownloads { queued, skipped -> firstSummary.complete(queued to skipped) }
            val (firstQueued, firstSkipped) = withTimeout(10_000L) { firstSummary.await() }
            assertEquals(1, firstQueued)
            assertEquals(0, firstSkipped)

            // Second rapid retry hits the same active job and must skip instead of re-enqueueing.
            val secondSummary = CompletableDeferred<Pair<Int, Int>>()
            manager.retryAllFailedDownloads { queued, skipped -> secondSummary.complete(queued to skipped) }
            val (secondQueued, secondSkipped) = withTimeout(10_000L) { secondSummary.await() }
            assertEquals(0, secondQueued)
            assertEquals(1, secondSkipped)

            queuedUpsertGate.complete(Unit)
            awaitStatus(dao, failedTrack.id, DownloadStatus.COMPLETED)
            assertEquals("Track must be fetched exactly once across both retries", 1, fetchCalls.get())
        } finally {
            runCatching { server.close() }
            serverThread.join(1_000L)
            runCatching { tempRoot.deleteRecursively() }
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private fun sampleRecord(id: String, status: DownloadStatus): DownloadRecord = DownloadRecord(
        trackId = id,
        track = Track(id = id, title = "曲目 $id", artist = "歌手"),
        quality = AudioQuality.FLAC,
        status = status,
        progress = 0f,
        filePath = null,
        totalBytes = 0L,
        errorMessage = null,
        updatedAt = 0L
    )

    private fun createTestUserApi(
        httpClient: OkHttpClient,
        fetchStreamUrl: suspend (ResolveCandidate) -> Result<String>
    ): UserApiManager {
        val source = UserApiSource(
            id = "dl_retry_source",
            name = "RetryTestSource",
            description = "",
            version = "1.0.0",
            author = "test",
            homepage = "",
            script = "/* dl_retry_source */",
            sourceUrl = null,
            enabled = true,
            priority = 0,
            status = UserApiRuntimeStatus.READY,
            supportedPlatforms = mapOf("wy" to listOf("128k", "320k", "flac", "flac24bit"))
        )
        return UserApiManager.createForTesting(
            httpClient = httpClient,
            aggregator = MusicAggregator(httpClient),
            sources = listOf(source),
            fetchStreamUrl = { candidate, _ -> fetchStreamUrl(candidate) },
            verifyStreamUrl = { true }
        )
    }

    private fun startAudioServer(): Triple<ServerSocket, Thread, String> {
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val serverThread = thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    sock.use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        val requestLine = reader.readLine().orEmpty()
                        while (true) {
                            val line = reader.readLine()
                            if (line.isNullOrEmpty()) break
                        }
                        val path = requestLine.split(" ").getOrNull(1).orEmpty()
                        val isFlac = path.endsWith(".flac")
                        val body = ByteArray(4096) { 0x11 }
                        val headers = "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: ${if (isFlac) "audio/flac" else "audio/mpeg"}\r\n" +
                            "Content-Length: ${body.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        val out = s.getOutputStream()
                        out.write(headers.toByteArray())
                        out.write(body)
                        out.flush()
                    }
                }
            }
        }
        return Triple(server, serverThread, "http://127.0.0.1:${server.localPort}")
    }

    private suspend fun awaitStatus(
        dao: DownloadDao,
        trackId: String,
        status: DownloadStatus,
        timeoutMs: Long = 10_000L
    ): DownloadEntity {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val entity = dao.getById(trackId)
            if (entity?.status == status.name) return entity
            delay(20L)
        }
        error("Timed out waiting for $trackId to reach $status, current=${dao.getById(trackId)}")
    }

    private class FakeInMemoryDownloadDao : DownloadDao {
        private val store = ConcurrentHashMap<String, DownloadEntity>()
        private val flow = MutableStateFlow<List<DownloadEntity>>(emptyList())
        @Volatile
        var blockNextQueuedUpsert: CompletableDeferred<Unit>? = null

        private fun publish() {
            flow.value = store.values.sortedByDescending { it.updatedAt }
        }

        override fun observeAll(): Flow<List<DownloadEntity>> = flow

        override suspend fun getById(trackId: String): DownloadEntity? = store[trackId]

        override suspend fun getInProgressOnce(): List<DownloadEntity> =
            store.values.filter {
                it.status == DownloadStatus.QUEUED.name || it.status == DownloadStatus.DOWNLOADING.name
            }

        override suspend fun getCompletedOnce(): List<DownloadEntity> =
            store.values.filter { it.status == DownloadStatus.COMPLETED.name }

        override suspend fun upsert(entity: DownloadEntity) {
            if (entity.status == DownloadStatus.QUEUED.name) {
                blockNextQueuedUpsert?.await()
            }
            store[entity.trackId] = entity
            publish()
        }

        override suspend fun delete(trackId: String) {
            store.remove(trackId)
            publish()
        }
    }
}
