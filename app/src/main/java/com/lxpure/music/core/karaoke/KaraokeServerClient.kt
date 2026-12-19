package com.lxpure.music.core.karaoke

import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
private data class RecordsResponse(
    @SerialName("server_time") val serverTime: Long = 0,
    val records: List<KaraokeRecord> = emptyList(),
)

@Serializable
private data class RecordPushResponse(
    val ok: Boolean = false,
    val applied: Boolean = false,
    val record: KaraokeRecord? = null,
)

@Serializable
private data class PlaylistResponse(
    @SerialName("server_time") val serverTime: Long = 0,
    val items: List<KaraokePlaylistItem> = emptyList(),
)

@Serializable
private data class PlaylistPushResponse(
    val ok: Boolean = false,
    val item: KaraokePlaylistItem? = null,
)

@Serializable
private data class LatencyProfilesResponse(
    val profiles: List<LatencyProfile> = emptyList(),
)

@Serializable
private data class LatencyProfileResponse(
    val ok: Boolean = false,
    val profile: LatencyProfile? = null,
)

/** Android client for `lx-pure-karaoke-server` (Bearer token auth, JSON over HTTP). */
class KaraokeServerClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun baseUrl(config: KaraokeServerConfig): HttpUrl {
        val raw = config.serverUrl.trim().trimEnd('/')
        return raw.toHttpUrlOrNull() ?: throw IllegalArgumentException("Karaoke 服务地址无效")
    }

    private fun apiUrl(config: KaraokeServerConfig, vararg segments: String): HttpUrl {
        val builder = baseUrl(config).newBuilder().addPathSegment("api").addPathSegment("v1")
        segments.forEach { builder.addPathSegment(it) }
        return builder.build()
    }

    private fun requestBuilder(config: KaraokeServerConfig, url: HttpUrl): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${config.apiToken.trim()}")
            .header("Accept", "application/json")

    private fun executeForBody(request: Request): String {
        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    "Karaoke 服务请求失败（HTTP ${response.code}）：${body.take(300)}"
                )
            }
            return body
        }
    }

    fun testHealth(config: KaraokeServerConfig): Result<KaraokeServerHealth> = runCatching {
        val request = requestBuilder(config, apiUrl(config, "health")).get().build()
        json.decodeFromString<KaraokeServerHealth>(executeForBody(request))
    }

    /** POST /api/v1/stems/check with JSON {"stem_key": stemKey}. */
    fun checkStem(config: KaraokeServerConfig, stemKey: String): Result<StemCheckResult> = runCatching {
        val reqBody = """{"stem_key":${json.encodeToString(stemKey)}}"""
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = requestBuilder(config, apiUrl(config, "stems", "check")).post(reqBody).build()
        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (response.code == 404) {
                StemCheckResult(ready = false, stemKey = stemKey)
            } else {
                if (!response.isSuccessful) {
                    throw IllegalStateException(
                        "Karaoke 服务请求失败（HTTP ${response.code}）：${body.take(300)}"
                    )
                }
                json.decodeFromString<StemCheckResult>(body)
            }
        }
    }

    /** POST /api/v1/stems/prepare (multipart audio upload); returns the async job status. */
    fun prepareStem(
        config: KaraokeServerConfig,
        stemKey: String,
        songKey: String,
        durationSec: Int,
        audioFile: File,
        force: Boolean = false,
    ): Result<StemJobStatus> = runCatching {
        require(audioFile.isFile) { "音频文件不存在：$audioFile" }
        val multipartBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("stem_key", stemKey)
            .addFormDataPart("song_key", songKey)
            .addFormDataPart("duration_sec", durationSec.toString())
            .addFormDataPart(
                "file",
                audioFile.name.ifBlank { "audio.bin" },
                audioFile.asRequestBody("application/octet-stream".toMediaType()),
            )
        if (force) {
            multipartBuilder.addFormDataPart("force", "true")
        }
        val multipart = multipartBuilder.build()
        val request = requestBuilder(config, apiUrl(config, "stems", "prepare"))
            .post(multipart)
            .build()
        json.decodeFromString<StemJobStatus>(executeForBody(request))
    }

    /** GET /api/v1/stems/jobs/{jobId}. */
    fun pollJob(config: KaraokeServerConfig, jobId: String): Result<StemJobStatus> = runCatching {
        val request = requestBuilder(config, apiUrl(config, "stems", "jobs", jobId)).get().build()
        json.decodeFromString<StemJobStatus>(executeForBody(request))
    }

    /** GET /api/v1/stems/{stemKey}/{assetName}, streamed to [targetFile]. */
    fun downloadStemAsset(
        config: KaraokeServerConfig,
        stemKey: String,
        assetName: String,
        targetFile: File,
    ): Result<File> = runCatching {
        require(assetName.isNotBlank() && !assetName.contains('/') && !assetName.contains('\\') && assetName != "..") {
            "非法资源名：$assetName"
        }
        val request = requestBuilder(config, apiUrl(config, "stems", stemKey, assetName))
            .get()
            .build()
        val absoluteTarget = targetFile.absoluteFile
        absoluteTarget.parentFile?.mkdirs()
        val tempFile = File(absoluteTarget.parentFile, absoluteTarget.name + ".part")
        var lastError: Throwable? = null
        for (attempt in 1..3) {
            try {
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val body = response.body?.string().orEmpty().take(300)
                        throw IllegalStateException(
                            "Karaoke 服务请求失败（HTTP ${response.code}）：$body"
                        )
                    }
                    val stream = response.body?.byteStream() ?: throw IllegalStateException("响应体为空")
                    stream.use { input ->
                        tempFile.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                if (!tempFile.renameTo(absoluteTarget)) {
                    absoluteTarget.delete()
                    if (!tempFile.renameTo(absoluteTarget)) {
                        throw IllegalStateException("无法写入下载文件：$absoluteTarget")
                    }
                }
                return@runCatching targetFile
            } catch (error: Throwable) {
                runCatching { tempFile.delete() }
                lastError = error
                val retryable = error is java.io.IOException && attempt < 3
                if (!retryable) throw error
                Thread.sleep(attempt * 1000L)
            }
        }
        throw lastError ?: IllegalStateException("下载伴奏资源失败：$assetName")
    }

    /** GET /api/v1/records?since=&limit=; returns (server_time, records). */
    fun pullRecords(
        config: KaraokeServerConfig,
        sinceMs: Long,
    ): Result<Pair<Long, List<KaraokeRecord>>> = runCatching {
        val url = apiUrl(config, "records").newBuilder()
            .addQueryParameter("since", sinceMs.coerceAtLeast(0L).toString())
            .addQueryParameter("limit", "1000")
            .build()
        val request = requestBuilder(config, url).get().build()
        val response = json.decodeFromString<RecordsResponse>(executeForBody(request))
        response.serverTime to response.records
    }

    /** POST /api/v1/records; returns the server's canonical stored record. */
    fun pushRecord(config: KaraokeServerConfig, record: KaraokeRecord): Result<KaraokeRecord> = runCatching {
        val body = json.encodeToString(record)
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = requestBuilder(config, apiUrl(config, "records")).post(body).build()
        val response = json.decodeFromString<RecordPushResponse>(executeForBody(request))
        response.record ?: throw IllegalStateException("Karaoke 服务未返回成绩记录")
    }

    /** DELETE /api/v1/records/{recordId} (server writes a soft-delete tombstone). */
    fun deleteRecord(config: KaraokeServerConfig, recordId: String): Result<Unit> = runCatching {
        val request = requestBuilder(config, apiUrl(config, "records", recordId)).delete().build()
        executeForBody(request)
        Unit
    }

    /** GET /api/v1/playlist?since=; returns (server_time, items). */
    fun pullPlaylist(
        config: KaraokeServerConfig,
        since: Long = 0L,
    ): Result<Pair<Long, List<KaraokePlaylistItem>>> = runCatching {
        val url = apiUrl(config, "playlist").newBuilder()
            .addQueryParameter("since", since.coerceAtLeast(0L).toString())
            .build()
        val request = requestBuilder(config, url).get().build()
        val response = json.decodeFromString<PlaylistResponse>(executeForBody(request))
        response.serverTime to response.items
    }

    /** POST /api/v1/playlist; returns the server's canonical stored item (with stem_ready). */
    fun pushPlaylistItem(
        config: KaraokeServerConfig,
        item: KaraokePlaylistItem,
    ): Result<KaraokePlaylistItem> = runCatching {
        val body = json.encodeToString(item)
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = requestBuilder(config, apiUrl(config, "playlist")).post(body).build()
        val response = json.decodeFromString<PlaylistPushResponse>(executeForBody(request))
        response.item ?: throw IllegalStateException("Karaoke 服务未返回歌单条目")
    }

    /** DELETE /api/v1/playlist/{songKey} (server writes a soft-delete tombstone). */
    fun deletePlaylistItem(
        config: KaraokeServerConfig,
        songKey: String,
    ): Result<Unit> = runCatching {
        val request = requestBuilder(config, apiUrl(config, "playlist", songKey)).delete().build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code != 404) {
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException(
                        "Karaoke 服务请求失败（HTTP ${response.code}）：${body.take(300)}"
                    )
                }
            }
        }
        Unit
    }

    fun pullLatencyProfiles(config: KaraokeServerConfig): Result<List<LatencyProfile>> = runCatching {
        val request = requestBuilder(config, apiUrl(config, "latency-profiles")).get().build()
        json.decodeFromString<LatencyProfilesResponse>(executeForBody(request)).profiles
    }

    fun pushLatencyProfile(
        config: KaraokeServerConfig,
        profile: LatencyProfile,
    ): Result<LatencyProfile> = runCatching {
        val body = json.encodeToString(profile)
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = requestBuilder(config, apiUrl(config, "latency-profiles", profile.profileKey))
            .put(body)
            .build()
        val response = json.decodeFromString<LatencyProfileResponse>(executeForBody(request))
        response.profile ?: throw IllegalStateException("Karaoke 服务未返回延迟档案")
    }

    companion object {
        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .build()
    }
}
