package com.lxpure.music.core.karaoke

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.HashingSource
import okio.buffer
import okio.source

private const val MODEL = "UVR-MDX-NET-Inst_HQ_3.onnx"
private const val MODEL_BYTES = 66759214L
private const val MODEL_SHA = "317554b07fe1ea5279a77f2b1520a41ea4b93432560c4ffd08792c30fddf9adc"

internal class KaraokeLocalAi(private val context: Context, private val models: File) {
    private fun valid(file: File): Boolean {
        if (file.length() != MODEL_BYTES) return false
        val hash = HashingSource.sha256(file.source())
        hash.buffer().use { it.skip(MODEL_BYTES) }
        return hash.hash.hex() == MODEL_SHA
    }

    private fun model(checkActive: () -> Unit, update: (Float, String) -> Unit): File {
        models.mkdirs()
        val file = File(models, MODEL)
        if (valid(file)) return file
        val tmp = File(models, "$MODEL.part")
        val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS).followSslRedirects(false).build()
        var failure: IOException? = null
        for (host in listOf("hf-mirror.com", "huggingface.co")) {
            checkActive()
            update(0.2f, "首次下载手机 AI 模型（约 64 MB）…")
            try {
                val url = "https://$host/seanghay/uvr_models/resolve/main/$MODEL"
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val stream = response.body?.byteStream() ?: throw IOException("模型为空")
                    val buffer = ByteArray(65536)
                    tmp.outputStream().use { out ->
                        var total = 0L
                        var percent = 0
                        while (true) {
                            checkActive()
                            val n = stream.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > MODEL_BYTES) throw IOException("模型大小不符")
                            out.write(buffer, 0, n)
                            val progress = (total * 100 / MODEL_BYTES).toInt()
                            if (progress != percent) {
                                percent = progress
                                update(0.2f + percent * 0.001f, "正在下载手机 AI 模型 · $percent%")
                            }
                        }
                    }
                }
                if (!valid(tmp)) throw IOException("模型校验失败")
                if (!tmp.renameTo(file)) throw IOException("无法保存模型")
                return file
            } catch (error: IOException) {
                failure = error
            } finally {
                tmp.delete()
            }
        }
        throw IOException("手机 AI 模型下载失败，请检查网络后重试", failure)
    }

    // Called under the same preparation mutex for both foreground and queued jobs.
    suspend fun prepare(song: File, cache: File, update: (Float, String) -> Unit): PitchTrack {
        val job = currentCoroutineContext()
        val checkActive = { job.ensureActive() }
        val mdx = model(checkActive, update)
        val crepe = File(models, "crepe_tiny.onnx")
        context.assets.open(crepe.name).use { input -> crepe.outputStream().use { input.copyTo(it) } }
        val work = File(context.cacheDir, "karaoke-inference")
        work.mkdirs()
        val input = File(work, "input.f32")
        val acc = File(work, "acc.f32")
        val voc = File(work, "voc.f32")
        val pitch = File(work, "pitch.json")
        try {
            update(0.31f, "手机正在解码歌曲…")
            decodeAudioToStereoF32Pcm(song, input, checkActive = checkActive)
            check(input.length() in 8L..(44100L * 8 * 600)) { "手机 AI 支持最长 10 分钟的歌曲" }
            check(work.usableSpace > input.length() * 2 + 64L * 1024 * 1024) { "手机存储空间不足，请清理后重试" }
            update(0.35f, "手机正在分离伴奏与人声…")
            runLocalMdxSeparation(input.toPath(), acc.toPath(), voc.toPath(), mdx.toPath(), 3) {
                checkActive()
                update(0.35f + it * 0.006f, "手机正在分离伴奏与人声 · ${it * 100 / 90}%")
            }
            check(acc.length() == input.length() && voc.length() == input.length()) { "分离音轨不完整" }
            update(0.9f, "手机正在分析歌声音高…")
            val track = extractCrepePitchTrack(voc.toPath(), crepe.toPath(), accPcmPath = acc.toPath(), checkActive = checkActive)
            pitch.writeText(Json.encodeToString(track))
            checkActive()
            cache.mkdirs()
            val marker = File(cache, "source.txt")
            check(!marker.exists() || marker.delete())
            for (part in listOf(acc, voc, pitch)) {
                check(part.renameTo(File(cache, part.name))) { "无法保存手机 AI 伴奏" }
            }
            marker.writeText("device_ai")
            return track
        } finally {
            listOf(input, acc, voc, pitch).forEach { it.delete() }
        }
    }
}
