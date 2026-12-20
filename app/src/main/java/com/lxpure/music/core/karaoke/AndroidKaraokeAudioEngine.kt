package com.lxpure.music.core.karaoke

import android.annotation.SuppressLint
import android.content.Context
import android.media.audiofx.AcousticEchoCanceler
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Process
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Arrays
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

private const val STEREO_F32_BYTES = 8
private const val MONO_F32_BYTES = 4
private const val PLAYBACK_CHUNK_FRAMES = 1024

private fun pcm16Sample(value: Float): Short {
    val safe = if (value.isFinite()) value else 0f
    val absVal = kotlin.math.abs(safe)
    val limited = if (absVal <= 0.90f) {
        safe
    } else {
        val sign = if (safe < 0f) -1f else 1f
        sign * (0.90f + 0.10f * kotlin.math.tanh(((absVal - 0.90f) / 0.10f).toDouble()).toFloat())
    }
    return (limited.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
}

private fun readRaf(raf: RandomAccessFile, bytes: ByteArray, length: Int) {
    var total = 0
    while (total < length) {
        val n = raf.read(bytes, total, length - total)
        if (n < 0) break
        total += n
    }
}

private class BufferedRandomAccessReader(
    private val raf: RandomAccessFile,
    bufSize: Int = 64 * 1024,
) : Closeable {
    private val buffer = ByteArray(bufSize)
    private var bufferStart = -1L
    private var bufferLength = 0

    val length: Long
        get() = raf.length()

    private fun ensureWindow(offset: Long) {
        if (offset >= bufferStart && offset < bufferStart + bufferLength) return
        raf.seek(offset)
        val n = raf.read(buffer, 0, buffer.size)
        bufferStart = offset
        bufferLength = if (n > 0) n else 0
    }

    fun readFully(offset: Long, out: ByteArray, length: Int) {
        var dst = 0
        var pos = offset
        while (dst < length) {
            ensureWindow(pos)
            val available = (bufferStart + bufferLength - pos).toInt()
            if (available <= 0) {
                Arrays.fill(out, dst, length, 0)
                return
            }
            val n = min(available, length - dst)
            System.arraycopy(buffer, (pos - bufferStart).toInt(), out, dst, n)
            dst += n
            pos += n
        }
    }

    override fun close() {
        raf.close()
    }
}

private fun createPlaybackTrack(sampleRate: Int, isBluetooth: Boolean): AudioTrack {
    val minBuffer = AudioTrack.getMinBufferSize(
        sampleRate,
        AudioFormat.CHANNEL_OUT_STEREO,
        AudioFormat.ENCODING_PCM_16BIT,
    ).coerceAtLeast(4096)
    val raw = if (isBluetooth) {
        maxOf(minBuffer * 3, sampleRate * 4 * 260 / 1000)
    } else {
        maxOf(minBuffer * 2, sampleRate * 4 * 160 / 1000)
    }
    val bufferBytes = ((raw + 3) / 4) * 4
    val track = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()
        )
        .setBufferSizeInBytes(bufferBytes)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_NONE)
        .build()
    if (track.state != AudioTrack.STATE_INITIALIZED) {
        runCatching { track.release() }
        throw IllegalStateException("AudioTrack 初始化失败")
    }
    return track
}

private fun readRecMonoFrames(
    raf: RandomAccessFile,
    totalRecFrames: Long,
    startFrame: Long,
    frames: Int,
    out: FloatArray,
    bytes: ByteArray,
    buffer: ByteBuffer,
) {
    Arrays.fill(out, 0, frames, 0f)
    var outOffset = 0
    var sourceFrame = startFrame
    if (sourceFrame < 0L) {
        val leadingZeros = min(frames.toLong(), -sourceFrame).toInt()
        outOffset = leadingZeros
        sourceFrame = 0L
    }
    val remaining = frames - outOffset
    if (remaining <= 0 || sourceFrame >= totalRecFrames) return
    val toRead = min(remaining.toLong(), totalRecFrames - sourceFrame).toInt()
    val byteCount = toRead * MONO_F32_BYTES
    Arrays.fill(bytes, 0, byteCount, 0)
    raf.seek(sourceFrame * MONO_F32_BYTES)
    readRaf(raf, bytes, byteCount)
    for (i in 0 until toRead) {
        out[outOffset + i] = buffer.getFloat(i * MONO_F32_BYTES)
    }
}

/**
 * Decodes MP3/M4A/FLAC/OGG/WAV via Android's native MediaExtractor + MediaCodec and streams
 * linearly resampled 44.1kHz interleaved stereo float32 PCM to [outPcmFile].
 */
@Suppress("DEPRECATION")
fun decodeAudioToStereoF32Pcm(
    inputFile: File,
    outPcmFile: File,
    targetSr: Int = 44100,
    checkActive: () -> Unit = {},
) {
    checkActive()
    require(inputFile.isFile) { "输入音频不存在：$inputFile" }
    outPcmFile.absoluteFile.parentFile?.mkdirs()
    val extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    try {
        extractor.setDataSource(inputFile.absolutePath)
        var trackIndex = -1
        var mime: String? = null
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val candidate = format.getString(MediaFormat.KEY_MIME)
            if (candidate != null && candidate.startsWith("audio/")) {
                trackIndex = i
                mime = candidate
                break
            }
        }
        require(trackIndex >= 0 && mime != null) { "未找到音频轨道：${inputFile.name}" }
        extractor.selectTrack(trackIndex)
        val trackFormat = extractor.getTrackFormat(trackIndex)
        val activeCodec = MediaCodec.createDecoderByType(mime)
        decoder = activeCodec
        activeCodec.configure(trackFormat, null, null, 0)
        activeCodec.start()

        var inputSampleRate = runCatching { trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(targetSr)
        var inputChannels = runCatching { trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2)
        var pcmEncoding = if (trackFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            runCatching { trackFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) }
                .getOrDefault(AudioFormat.ENCODING_PCM_16BIT)
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }
        val resampler = StreamingStereoResampler(targetSr)
        resampler.setInputSampleRate(inputSampleRate)

        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false

        BufferedOutputStream(FileOutputStream(outPcmFile), 64 * 1024).use { outStream ->
            var writeBytes = ByteArray(0)
            fun writeStereoChunk(chunk: FloatArray, frames: Int) {
                val byteCount = frames * STEREO_F32_BYTES
                if (byteCount <= 0) return
                if (writeBytes.size < byteCount) writeBytes = ByteArray(byteCount)
                val bb = ByteBuffer.wrap(writeBytes).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until frames * 2) bb.putFloat(chunk[i])
                outStream.write(writeBytes, 0, byteCount)
            }

            while (!outputDone) {
                // Keep cancellation responsive even while the codec has no output.
                checkActive()
                if (!inputDone) {
                    val inIdx = activeCodec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = activeCodec.getInputBuffer(inIdx)
                        val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (sampleSize < 0) {
                            activeCodec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            activeCodec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = activeCodec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = activeCodec.outputFormat
                        inputSampleRate = runCatching { outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) }
                            .getOrDefault(inputSampleRate)
                        inputChannels = runCatching { outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                            .getOrDefault(inputChannels)
                        pcmEncoding = if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            runCatching { outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) }
                                .getOrDefault(AudioFormat.ENCODING_PCM_16BIT)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                        resampler.setInputSampleRate(inputSampleRate)
                    }
                    outIdx >= 0 -> {
                        val outBuf = activeCodec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && inputChannels > 0) {
                            val channels = inputChannels.coerceAtLeast(1)
                            val bytesPerSample = when (pcmEncoding) {
                                AudioFormat.ENCODING_PCM_FLOAT -> 4
                                AudioFormat.ENCODING_PCM_8BIT -> 1
                                else -> 2
                            }
                            val frameBytes = channels * bytesPerSample
                            val frames = info.size / frameBytes
                            if (frames > 0) {
                                val stereo = FloatArray(frames * 2)
                                val chunk = outBuf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                                chunk.position(info.offset)
                                chunk.limit(info.offset + info.size)
                                for (frame in 0 until frames) {
                                    var left = 0f
                                    var right = 0f
                                    for (ch in 0 until channels) {
                                        val sample = when (pcmEncoding) {
                                            AudioFormat.ENCODING_PCM_FLOAT -> chunk.float
                                            AudioFormat.ENCODING_PCM_8BIT ->
                                                ((chunk.get().toInt() and 0xff) - 128) / 128f
                                            else -> chunk.short / 32768f
                                        }
                                        if (ch == 0) left = sample
                                        if (ch == 1) right = sample
                                    }
                                    if (channels == 1) right = left
                                    stereo[frame * 2] = left
                                    stereo[frame * 2 + 1] = right
                                }
                                resampler.process(stereo, frames) { chunk, chunkFrames -> writeStereoChunk(chunk, chunkFrames) }
                            }
                        }
                        activeCodec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                    else -> {
                        // INFO_TRY_AGAIN_LATER / INFO_OUTPUT_BUFFERS_CHANGED: keep polling.
                    }
                }
            }
        }
    } finally {
        runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        runCatching { extractor.release() }
    }
}

private class StreamingStereoResampler(private val targetSampleRate: Int) {
    private var inputSampleRate = targetSampleRate
    private var baseFrame = 0L
    private var nextSourcePos = 0.0
    private var prevLeft = 0f
    private var prevRight = 0f
    private var output = FloatArray(0)

    fun setInputSampleRate(rate: Int) {
        if (rate <= 0 || rate == inputSampleRate) return
        inputSampleRate = rate
        baseFrame = 0L
        nextSourcePos = 0.0
        prevLeft = 0f
        prevRight = 0f
    }

    fun process(stereo: FloatArray, frames: Int, sink: (FloatArray, Int) -> Unit) {
        if (frames <= 0) return
        if (inputSampleRate == targetSampleRate) {
            sink(stereo, frames)
            baseFrame += frames
            return
        }
        val step = inputSampleRate.toDouble() / targetSampleRate
        val maxOut = (frames / step).toInt() + 4
        if (output.size < maxOut * 2) output = FloatArray(maxOut * 2)
        val buf = output
        var outCount = 0
        val lastGlobal = baseFrame + frames - 1
        while (true) {
            val idx = floor(nextSourcePos).toLong()
            if (idx + 1 > lastGlobal) break
            if (idx < 0) {
                nextSourcePos += step
                continue
            }
            val frac = (nextSourcePos - idx).toFloat()
            val rel = (idx - baseFrame).toInt()
            val left0: Float
            val right0: Float
            if (rel < 0) {
                left0 = prevLeft
                right0 = prevRight
            } else {
                left0 = stereo[rel * 2]
                right0 = stereo[rel * 2 + 1]
            }
            val rel1 = rel + 1
            val left1: Float
            val right1: Float
            if (rel1 < 0) {
                left1 = prevLeft
                right1 = prevRight
            } else {
                left1 = stereo[rel1 * 2]
                right1 = stereo[rel1 * 2 + 1]
            }
            buf[outCount * 2] = left0 + (left1 - left0) * frac
            buf[outCount * 2 + 1] = right0 + (right1 - right0) * frac
            outCount++
            nextSourcePos += step
        }
        prevLeft = stereo[(frames - 1) * 2]
        prevRight = stereo[(frames - 1) * 2 + 1]
        baseFrame += frames
        if (outCount > 0) sink(buf, outCount)
    }
}

/**
 * Streams the mixed accompaniment + recorded vocal into a 160kbps 44.1kHz stereo AAC `.m4a`
 * using Android's native MediaCodec + MediaMuxer. Falls back to a WAV mix on any encoder error
 * and returns the file that was actually written.
 */
fun encodePcmMixToM4a(
    accStereoF32Pcm: File,
    recMonoF32Pcm: File,
    outM4a: File,
    mix: KaraokeMixSettings,
    sampleRate: Int = 44100,
): File {
    return try {
        encodeAacToM4a(accStereoF32Pcm, recMonoF32Pcm, outM4a, mix, sampleRate)
        outM4a
    } catch (_: Throwable) {
        val fallback = File(outM4a.absoluteFile.parentFile, outM4a.nameWithoutExtension + ".wav")
        mixKaraokeToWav(accStereoF32Pcm, recMonoF32Pcm, fallback, mix, sampleRate)
        runCatching { outM4a.delete() }
        fallback
    }
}

private fun encodeAacToM4a(
    accStereoF32Pcm: File,
    recMonoF32Pcm: File,
    outM4a: File,
    mix: KaraokeMixSettings,
    sampleRate: Int,
) {
    outM4a.absoluteFile.parentFile?.mkdirs()
    val tempFile = File(outM4a.absoluteFile.parentFile, outM4a.name + ".tmp")
    tempFile.delete()
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 2).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, 160_000)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
    }
    val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    val muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    val bufferInfo = MediaCodec.BufferInfo()
    var trackIndex = -1
    var muxerStarted = false
    var codecStarted = false
    var outputDone = false
    var inputFrames = 0L
    var succeeded = false

    fun drain(endOfStream: Boolean) {
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                outIdx >= 0 -> {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && bufferInfo.size > 0) {
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0 && muxerStarted) {
                            val sample = ByteBuffer.allocate(bufferInfo.size)
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            sample.put(outBuf)
                            sample.flip()
                            muxer.writeSampleData(trackIndex, sample, bufferInfo)
                        }
                    }
                    val eos = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(outIdx, false)
                    if (eos) {
                        outputDone = true
                        return
                    }
                }
                else -> return
            }
        }
    }

    try {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        codecStarted = true
        streamMixedPcm(accStereoF32Pcm, recMonoF32Pcm, mix, sampleRate) { shorts, frames ->
            var pos = 0
            val totalShorts = frames * 2
            while (pos < totalShorts) {
                drain(false)
                val inIdx = codec.dequeueInputBuffer(10_000L)
                if (inIdx < 0) continue
                val inBuf = codec.getInputBuffer(inIdx)
                    ?: throw IllegalStateException("AAC 编码输入缓冲区为空")
                inBuf.clear()
                val maxShorts = inBuf.remaining() / 2
                if (maxShorts < 2) throw IllegalStateException("AAC 编码输入缓冲区过小")
                val count = min(totalShorts - pos, maxShorts) and 0x7FFFFFFE
                inBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(shorts, pos, count)
                inBuf.position(count * 2)
                val ptsUs = inputFrames * 1_000_000L / sampleRate
                codec.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                inputFrames += (count / 2).toLong()
                pos += count
            }
        }
        var inputDone = false
        while (!inputDone) {
            drain(false)
            val inIdx = codec.dequeueInputBuffer(10_000L)
            if (inIdx >= 0) {
                codec.queueInputBuffer(
                    inIdx,
                    0,
                    0,
                    inputFrames * 1_000_000L / sampleRate,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                )
                inputDone = true
            }
        }
        var guard = 0
        while (!outputDone && guard++ < 4000) drain(true)
        if (!muxerStarted) throw IllegalStateException("AAC 编码器未输出有效音轨")
        codec.stop()
        codecStarted = false
        muxer.stop()
        succeeded = true
    } finally {
        if (codecStarted) runCatching { codec.stop() }
        runCatching { codec.release() }
        if (!succeeded) {
            runCatching { muxer.stop() }
            runCatching { tempFile.delete() }
        }
        runCatching { muxer.release() }
    }
    if (outM4a.exists()) outM4a.delete()
    if (!tempFile.renameTo(outM4a)) {
        tempFile.delete()
        throw IOException("无法写入导出文件：$outM4a")
    }
}

/**
 * Low-latency karaoke session.
 *
 * Playback uses a single AudioTrack clock that reads accompaniment + original vocal stems from
 * the exact same frame index every chunk (zero drift), while AudioRecord streams microphone PCM
 * to [recOutPcmFile] and feeds the latest frame to [YinPitchDetector] via [onPitchFrame].
 * Bluetooth output binds recording to the built-in mic to avoid 8kHz SCO degradation; speaker
 * output enables AcousticEchoCanceler. Microphone monitoring/ear-monitor is never enabled.
 */
class AndroidKaraokeSession(
    context: Context,
    private val accPcmFile: File,
    private val origVocalPcmFile: File,
    private val recOutPcmFile: File,
    private val sampleRate: Int = 44100,
    initialAccGain: Float = 0.85f,
    initialOrigVocalGain: Float = 0f,
    private val onPitchFrame: ((Float?) -> Unit)? = null,
) : Closeable {
    private val audioManager = context.applicationContext
        .getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val activeDevice: ActiveAudioDeviceInfo = AndroidLatencyDetector.detectActiveOutputDevice(audioManager)
    private val totalFrames = accPcmFile.length() / STEREO_F32_BYTES
    val durationMs: Long = if (totalFrames > 0L) totalFrames * 1000L / sampleRate else 0L

    private val stateLock = Any()
    @Volatile private var released = false
    @Volatile private var playing = false
    @Volatile private var seekGeneration = 0
    private val positionFrames = AtomicLong(0L)
    @Volatile private var clockAnchorMs: Long = 0L
    @Volatile private var clockAnchorNs: Long = 0L
    @Volatile private var accGain = initialAccGain
    @Volatile private var origVocalGain = initialOrigVocalGain

    private var audioTrack: AudioTrack? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var pumpThread: Thread? = null
    private var recordThread: Thread? = null
    private var playbackBufferMs = 100L

    val positionMs: Long
        get() {
            val writtenMs = (positionFrames.get() * 1000L / sampleRate).coerceIn(0L, durationMs)
            if (!playing) {
                return if (clockAnchorNs == 0L) clockAnchorMs.coerceIn(0L, durationMs) else writtenMs
            }
            val anchorNs = clockAnchorNs
            if (anchorNs == 0L) return writtenMs
            val elapsedMs = (System.nanoTime() - anchorNs) / 1_000_000L
            var estimated = clockAnchorMs + elapsedMs
            if (writtenMs > 0L) {
                estimated = when {
                    estimated > writtenMs -> writtenMs
                    writtenMs - estimated > playbackBufferMs + 150L ->
                        (writtenMs - playbackBufferMs).coerceAtLeast(0L)
                    else -> estimated
                }
            }
            return estimated.coerceIn(0L, durationMs)
        }

    val isPlaying: Boolean
        get() = playing

    fun setGains(accGain: Float, origVocalGain: Float) {
        this.accGain = if (accGain.isFinite()) accGain.coerceIn(0f, 2f) else 0f
        this.origVocalGain = if (origVocalGain.isFinite()) origVocalGain.coerceIn(0f, 2f) else 0f
    }

    fun play() {
        synchronized(stateLock) {
            if (released || playing) return
            ensurePreparedLocked()
            if (totalFrames > 0L && positionFrames.get() >= totalFrames) {
                positionFrames.set(0L)
                seekGeneration++
                runCatching { audioTrack?.flush() }
            }
            clockAnchorMs = (positionFrames.get() * 1000L / sampleRate).coerceIn(0L, durationMs)
            clockAnchorNs = System.nanoTime()
            playing = true
            runCatching { audioTrack?.play() }
            ensureThreadsLocked()
        }
    }

    fun pause() {
        synchronized(stateLock) {
            if (!playing) return
            val pausedMs = positionMs
            playing = false
            clockAnchorMs = pausedMs
            clockAnchorNs = 0L
            positionFrames.set((pausedMs * sampleRate / 1000L).coerceIn(0L, totalFrames))
            seekGeneration++
            runCatching { audioTrack?.pause() }
            runCatching { audioTrack?.flush() }
        }
    }

    fun seekMs(ms: Long) {
        synchronized(stateLock) {
            if (released) return
            val targetFrame = (ms.coerceIn(0L, durationMs) * sampleRate / 1000L).coerceIn(0L, totalFrames)
            positionFrames.set(targetFrame)
            clockAnchorMs = (targetFrame * 1000L / sampleRate).coerceIn(0L, durationMs)
            clockAnchorNs = if (playing) System.nanoTime() else 0L
            seekGeneration++
            if (playing) {
                audioTrack?.let { track ->
                    runCatching { track.pause() }
                    runCatching { track.flush() }
                    runCatching { track.play() }
                    ensureThreadsLocked()
                }
            }
        }
    }

    override fun close() {
        synchronized(stateLock) {
            if (released) return
            released = true
            playing = false
            runCatching { audioTrack?.pause() }
            runCatching { audioTrack?.flush() }
            runCatching { audioTrack?.stop() }
            runCatching { audioRecord?.stop() }
        }
        pumpThread?.let { thread -> if (thread !== Thread.currentThread()) runCatching { thread.join(1500) } }
        recordThread?.let { thread -> if (thread !== Thread.currentThread()) runCatching { thread.join(1500) } }
        synchronized(stateLock) {
            pumpThread = null
            recordThread = null
            runCatching { audioTrack?.release() }
            runCatching { echoCanceler?.release() }
            runCatching { audioRecord?.release() }
            audioTrack = null
            audioRecord = null
            echoCanceler = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun ensurePreparedLocked() {
        if (audioTrack != null) return
        val track = createPlaybackTrack(sampleRate, isBluetooth = activeDevice.isBluetooth)
        playbackBufferMs = track.bufferSizeInFrames.toLong() * 1000L / sampleRate + 60L
        val minRecBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(2048)
        val record = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minRecBuffer * 2, sampleRate / 5 * 2))
            .build()
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { record.release() }
            runCatching { track.release() }
            throw IllegalStateException("AudioRecord 初始化失败")
        }
        // Bluetooth payloads stay in high-quality A2DP/LE by recording from the built-in mic,
        // instead of forcing the headset into 8kHz SCO.
        if (activeDevice.isBluetooth) {
            AndroidLatencyDetector.findBuiltInMic(audioManager)?.let { mic ->
                runCatching { record.setPreferredDevice(mic) }
            }
        }
        if (activeDevice.transport == "SPEAKER") {
            runCatching {
                val aec = AcousticEchoCanceler.create(record.audioSessionId)
                if (aec != null && AcousticEchoCanceler.isAvailable()) {
                    aec.enabled = true
                    echoCanceler = aec
                } else {
                    aec?.release()
                }
            }
        }
        audioTrack = track
        audioRecord = record
    }

    private fun ensureThreadsLocked() {
        if (pumpThread == null) {
            pumpThread = Thread({ pumpLoop() }, "karaoke-playback").also {
                it.isDaemon = true
                it.start()
            }
        }
        if (recordThread == null) {
            recordThread = Thread({ recordLoop() }, "karaoke-record").also {
                it.isDaemon = true
                it.start()
            }
        }
    }

    private fun pumpLoop() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        val pendingShorts = ShortArray(PLAYBACK_CHUNK_FRAMES * 2)
        val accBytes = ByteArray(PLAYBACK_CHUNK_FRAMES * STEREO_F32_BYTES)
        val vocBytes = ByteArray(PLAYBACK_CHUNK_FRAMES * STEREO_F32_BYTES)
        val accBuffer = ByteBuffer.wrap(accBytes).order(ByteOrder.LITTLE_ENDIAN)
        val vocBuffer = ByteBuffer.wrap(vocBytes).order(ByteOrder.LITTLE_ENDIAN)
        var pendingFrames = 0
        var pendingOffsetShorts = 0
        var lastGen = seekGeneration
        var endDrainUntilNs = 0L
        val accRaf = try {
            BufferedRandomAccessReader(RandomAccessFile(accPcmFile, "r"))
        } catch (_: Throwable) {
            return
        }
        val vocRaf = try {
            BufferedRandomAccessReader(RandomAccessFile(origVocalPcmFile, "r"))
        } catch (_: Throwable) {
            runCatching { accRaf.close() }
            return
        }
        try {
            val vocFileLength = vocRaf.length
            while (true) {
                var active: Boolean
                var gen: Int
                synchronized(stateLock) {
                    if (released) return
                    active = playing
                    gen = seekGeneration
                }
                if (gen != lastGen) {
                    lastGen = gen
                    pendingFrames = 0
                    pendingOffsetShorts = 0
                    endDrainUntilNs = 0L
                }
                if (!active) {
                    Thread.sleep(8)
                    continue
                }
                if (endDrainUntilNs != 0L) {
                    if (System.nanoTime() < endDrainUntilNs) {
                        Thread.sleep(5)
                        continue
                    }
                    synchronized(stateLock) {
                        if (!released && seekGeneration == lastGen && playing) {
                            playing = false
                            runCatching { audioTrack?.pause() }
                        }
                    }
                    endDrainUntilNs = 0L
                    continue
                }
                if (pendingOffsetShorts >= pendingFrames * 2) {
                    var target = -1L
                    synchronized(stateLock) {
                        if (!released && playing && seekGeneration == lastGen) {
                            target = positionFrames.get()
                        }
                    }
                    if (target < 0L) continue
                    if (target >= totalFrames) {
                        endDrainUntilNs = System.nanoTime() + playbackBufferMs * 1_000_000L
                        continue
                    }
                    val frames = min(PLAYBACK_CHUNK_FRAMES.toLong(), totalFrames - target).toInt()
                    val wantedBytes = frames * STEREO_F32_BYTES
                    Arrays.fill(accBytes, 0, wantedBytes, 0)
                    Arrays.fill(vocBytes, 0, wantedBytes, 0)
                    accRaf.readFully(target * STEREO_F32_BYTES, accBytes, wantedBytes)
                    val vocStartByte = target * STEREO_F32_BYTES
                    if (vocStartByte < vocFileLength) {
                        val toRead = min(wantedBytes.toLong(), vocFileLength - vocStartByte).toInt()
                        vocRaf.readFully(vocStartByte, vocBytes, toRead)
                    }
                    val gainAcc = accGain
                    val gainOrig = origVocalGain
                    val gainSum = gainAcc + gainOrig
                    val headroom = if (gainSum > 1.05f) 1.05f / gainSum else 1f
                    val effAcc = gainAcc * headroom
                    val effOrig = gainOrig * headroom
                    for (i in 0 until frames) {
                        val left = accBuffer.getFloat(i * STEREO_F32_BYTES) * effAcc +
                            vocBuffer.getFloat(i * STEREO_F32_BYTES) * effOrig
                        val right = accBuffer.getFloat(i * STEREO_F32_BYTES + 4) * effAcc +
                            vocBuffer.getFloat(i * STEREO_F32_BYTES + 4) * effOrig
                        pendingShorts[i * 2] = pcm16Sample(left)
                        pendingShorts[i * 2 + 1] = pcm16Sample(right)
                    }
                    pendingFrames = frames
                    pendingOffsetShorts = 0
                }
                val track = synchronized(stateLock) {
                    if (released || !playing || seekGeneration != lastGen) null else audioTrack
                } ?: continue
                val remaining = pendingFrames * 2 - pendingOffsetShorts
                if (remaining <= 0) continue
                val written = track.write(
                    pendingShorts,
                    pendingOffsetShorts,
                    remaining,
                    AudioTrack.WRITE_BLOCKING,
                )
                if (written > 0) {
                    val writtenFrames = written / 2
                    if (writtenFrames > 0) {
                        pendingOffsetShorts += writtenFrames * 2
                        synchronized(stateLock) {
                            if (seekGeneration == lastGen) {
                                positionFrames.addAndGet(writtenFrames.toLong())
                            }
                        }
                    }
                } else {
                    Thread.sleep(4)
                }
            }
        } catch (_: Throwable) {
            // Playback errors stop the pump; resources are released in close().
        } finally {
            runCatching { accRaf.close() }
            runCatching { vocRaf.close() }
        }
    }

    private fun recordLoop() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
        val record = audioRecord ?: return
        val detector = YinPitchDetector(sampleRate, PITCH_FRAME_SIZE)
        val ring = FloatArray(PITCH_FRAME_SIZE)
        val frame = FloatArray(PITCH_FRAME_SIZE)
        val shortBuf = ShortArray(1024)
        val floatBytes = ByteArray(1024 * MONO_F32_BYTES)
        val floatBuffer = ByteBuffer.wrap(floatBytes).order(ByteOrder.LITTLE_ENDIAN)
        val hopSamples = sampleRate * 20 / 1000
        var writePos = 0
        var filled = 0
        var sinceEmit = 0
        var recording = false
        var lastRecGen = -1
        var outRaf: RandomAccessFile? = null
        val recWriteBuf = ByteArray(32 * 1024)
        var recWritePos = 0
        fun flushRecWriteBuf() {
            val raf = outRaf ?: return
            if (recWritePos > 0) {
                raf.write(recWriteBuf, 0, recWritePos)
                recWritePos = 0
            }
        }
        try {
            recOutPcmFile.absoluteFile.parentFile?.mkdirs()
            val raf = RandomAccessFile(recOutPcmFile, "rw").apply { setLength(0L) }
            outRaf = raf
            while (!released) {
                if (!playing) {
                    flushRecWriteBuf()
                    if (recording) {
                        runCatching { record.stop() }
                        recording = false
                    }
                    Thread.sleep(10)
                    continue
                }
                val currentGen = seekGeneration
                if (currentGen != lastRecGen) {
                    flushRecWriteBuf()
                    lastRecGen = currentGen
                    val targetBytes = positionFrames.get().coerceAtLeast(0L) * MONO_F32_BYTES
                    // Truncate stale tail on seek-back and zero-pad on seek-forward.
                    raf.setLength(targetBytes)
                    raf.seek(targetBytes)
                }
                if (!recording) {
                    val started = runCatching { record.startRecording() }.isSuccess
                    if (!started) {
                        Thread.sleep(20)
                        continue
                    }
                    recording = true
                }
                val read = record.read(shortBuf, 0, shortBuf.size)
                if (read <= 0) {
                    Thread.sleep(10)
                    continue
                }
                floatBuffer.clear()
                for (i in 0 until read) {
                    val sample = shortBuf[i] / 32768f
                    floatBuffer.putFloat(sample)
                    ring[writePos] = sample
                    writePos++
                    if (writePos >= PITCH_FRAME_SIZE) writePos = 0
                    if (filled < PITCH_FRAME_SIZE) filled++
                    sinceEmit++
                    if (filled == PITCH_FRAME_SIZE && sinceEmit >= hopSamples) {
                        for (j in 0 until PITCH_FRAME_SIZE) {
                            frame[j] = ring[(writePos + j) % PITCH_FRAME_SIZE]
                        }
                        val midi = detector.detectMidi(frame)
                        sinceEmit = 0
                        onPitchFrame?.let { callback -> runCatching { callback(midi) } }
                    }
                }
                val byteCount = read * MONO_F32_BYTES
                if (recWritePos + byteCount > recWriteBuf.size) flushRecWriteBuf()
                System.arraycopy(floatBytes, 0, recWriteBuf, recWritePos, byteCount)
                recWritePos += byteCount
            }
        } catch (_: Throwable) {
            // Recording errors leave whatever PCM was captured on disk.
        } finally {
            if (recording) runCatching { record.stop() }
            runCatching { flushRecWriteBuf() }
            runCatching { outRaf?.fd?.sync() }
            runCatching { outRaf?.close() }
        }
    }

    private companion object {
        const val PITCH_FRAME_SIZE = 2048
    }
}

/**
 * Result-screen preview player: streams the accompaniment stem + recorded vocal with live
 * [KaraokeMixSettings] (accGain, vocalGain, offsetMs, ReverbPreset) applied on the fly.
 */
class AndroidKaraokeReviewPlayer(
    private val accPcmFile: File,
    private val recMonoPcmFile: File,
    initialMix: KaraokeMixSettings = KaraokeMixSettings(),
    private val sampleRate: Int = 44100,
) : Closeable {
    private val totalFrames = accPcmFile.length() / STEREO_F32_BYTES
    private val recTotalFrames = recMonoPcmFile.length() / MONO_F32_BYTES
    val durationMs: Long = if (totalFrames > 0L) totalFrames * 1000L / sampleRate else 0L

    private val stateLock = Any()
    @Volatile private var released = false
    @Volatile private var playing = false
    @Volatile private var seekGeneration = 0
    private val positionFrames = AtomicLong(0L)
    @Volatile private var clockAnchorMs: Long = 0L
    @Volatile private var clockAnchorNs: Long = 0L
    @Volatile private var mix: KaraokeMixSettings = initialMix

    private var audioTrack: AudioTrack? = null
    private var pumpThread: Thread? = null
    private var playbackBufferMs = 100L

    val positionMs: Long
        get() {
            val writtenMs = (positionFrames.get() * 1000L / sampleRate).coerceIn(0L, durationMs)
            if (!playing) {
                return if (clockAnchorNs == 0L) clockAnchorMs.coerceIn(0L, durationMs) else writtenMs
            }
            val anchorNs = clockAnchorNs
            if (anchorNs == 0L) return writtenMs
            val elapsedMs = (System.nanoTime() - anchorNs) / 1_000_000L
            var estimated = clockAnchorMs + elapsedMs
            if (writtenMs > 0L) {
                estimated = when {
                    estimated > writtenMs -> writtenMs
                    writtenMs - estimated > playbackBufferMs + 150L ->
                        (writtenMs - playbackBufferMs).coerceAtLeast(0L)
                    else -> estimated
                }
            }
            return estimated.coerceIn(0L, durationMs)
        }

    val isPlaying: Boolean
        get() = playing

    fun updateMix(settings: KaraokeMixSettings) {
        mix = settings
    }

    fun setGains(accGain: Float, vocalGain: Float) {
        val current = mix
        mix = current.copy(
            accGain = if (accGain.isFinite()) accGain.coerceIn(0f, 2f) else 0f,
            vocalGain = if (vocalGain.isFinite()) vocalGain.coerceIn(0f, 2f) else 0f,
        )
    }

    fun setOffsetMs(offsetMs: Int) {
        val current = mix
        mix = current.copy(offsetMs = offsetMs)
    }

    fun setReverb(preset: ReverbPreset) {
        val current = mix
        mix = current.copy(reverb = preset)
    }

    fun play() {
        synchronized(stateLock) {
            if (released || playing) return
            if (audioTrack == null) {
                val track = createPlaybackTrack(sampleRate, isBluetooth = true)
                playbackBufferMs = track.bufferSizeInFrames.toLong() * 1000L / sampleRate + 60L
                audioTrack = track
            }
            if (totalFrames > 0L && positionFrames.get() >= totalFrames) {
                positionFrames.set(0L)
                seekGeneration++
                runCatching { audioTrack?.flush() }
            }
            clockAnchorMs = (positionFrames.get() * 1000L / sampleRate).coerceIn(0L, durationMs)
            clockAnchorNs = System.nanoTime()
            playing = true
            runCatching { audioTrack?.play() }
            if (pumpThread == null) {
                pumpThread = Thread({ pumpLoop() }, "karaoke-review-playback").also {
                    it.isDaemon = true
                    it.start()
                }
            }
        }
    }

    fun pause() {
        synchronized(stateLock) {
            if (!playing) return
            val pausedMs = positionMs
            playing = false
            clockAnchorMs = pausedMs
            clockAnchorNs = 0L
            positionFrames.set((pausedMs * sampleRate / 1000L).coerceIn(0L, totalFrames))
            seekGeneration++
            runCatching { audioTrack?.pause() }
            runCatching { audioTrack?.flush() }
        }
    }

    fun seekMs(ms: Long) {
        synchronized(stateLock) {
            if (released) return
            val targetFrame = (ms.coerceIn(0L, durationMs) * sampleRate / 1000L).coerceIn(0L, totalFrames)
            positionFrames.set(targetFrame)
            clockAnchorMs = (targetFrame * 1000L / sampleRate).coerceIn(0L, durationMs)
            clockAnchorNs = if (playing) System.nanoTime() else 0L
            seekGeneration++
            if (playing) {
                audioTrack?.let { track ->
                    runCatching { track.pause() }
                    runCatching { track.flush() }
                    runCatching { track.play() }
                }
            }
        }
    }

    override fun close() {
        synchronized(stateLock) {
            if (released) return
            released = true
            playing = false
            runCatching { audioTrack?.pause() }
            runCatching { audioTrack?.flush() }
            runCatching { audioTrack?.stop() }
        }
        pumpThread?.let { thread -> if (thread !== Thread.currentThread()) runCatching { thread.join(1500) } }
        synchronized(stateLock) {
            pumpThread = null
            runCatching { audioTrack?.release() }
            audioTrack = null
        }
    }

    private fun pumpLoop() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        val pendingShorts = ShortArray(PLAYBACK_CHUNK_FRAMES * 2)
        val accBytes = ByteArray(PLAYBACK_CHUNK_FRAMES * STEREO_F32_BYTES)
        val recBytes = ByteArray(PLAYBACK_CHUNK_FRAMES * MONO_F32_BYTES)
        val accBuffer = ByteBuffer.wrap(accBytes).order(ByteOrder.LITTLE_ENDIAN)
        val recBuffer = ByteBuffer.wrap(recBytes).order(ByteOrder.LITTLE_ENDIAN)
        val vocalIn = FloatArray(PLAYBACK_CHUNK_FRAMES)
        val wetLeft = FloatArray(PLAYBACK_CHUNK_FRAMES)
        val wetRight = FloatArray(PLAYBACK_CHUNK_FRAMES)
        val reverb = FreeverbProcessor(sampleRate)
        var activeReverb: ReverbPreset? = null
        var pendingFrames = 0
        var pendingOffsetShorts = 0
        var lastGen = seekGeneration
        var endDrainUntilNs = 0L
        val accRaf = try {
            BufferedRandomAccessReader(RandomAccessFile(accPcmFile, "r"))
        } catch (_: Throwable) {
            return
        }
        val recRaf = try {
            RandomAccessFile(recMonoPcmFile, "r")
        } catch (_: Throwable) {
            runCatching { accRaf.close() }
            return
        }
        try {
            while (true) {
                var active: Boolean
                var gen: Int
                synchronized(stateLock) {
                    if (released) return
                    active = playing
                    gen = seekGeneration
                }
                if (gen != lastGen) {
                    lastGen = gen
                    pendingFrames = 0
                    pendingOffsetShorts = 0
                    endDrainUntilNs = 0L
                    activeReverb = null
                }
                if (!active) {
                    Thread.sleep(8)
                    continue
                }
                if (endDrainUntilNs != 0L) {
                    if (System.nanoTime() < endDrainUntilNs) {
                        Thread.sleep(5)
                        continue
                    }
                    synchronized(stateLock) {
                        if (!released && seekGeneration == lastGen && playing) {
                            playing = false
                            runCatching { audioTrack?.pause() }
                        }
                    }
                    endDrainUntilNs = 0L
                    continue
                }
                if (pendingOffsetShorts >= pendingFrames * 2) {
                    var target = -1L
                    synchronized(stateLock) {
                        if (!released && playing && seekGeneration == lastGen) {
                            target = positionFrames.get()
                        }
                    }
                    if (target < 0L) continue
                    if (target >= totalFrames) {
                        endDrainUntilNs = System.nanoTime() + playbackBufferMs * 1_000_000L
                        continue
                    }
                    val currentMix = mix
                    val gainSum = currentMix.accGain + currentMix.vocalGain
                    val headroom = if (gainSum > 1.15f) 1.15f / gainSum else 1f
                    val effAccGain = currentMix.accGain * headroom
                    val effVocalGain = currentMix.vocalGain * headroom
                    val frames = min(PLAYBACK_CHUNK_FRAMES.toLong(), totalFrames - target).toInt()
                    val wantedBytes = frames * STEREO_F32_BYTES
                    Arrays.fill(accBytes, 0, wantedBytes, 0)
                    accRaf.readFully(target * STEREO_F32_BYTES, accBytes, wantedBytes)
                    val offsetSamples = currentMix.offsetMs.toLong() * sampleRate / 1000L
                    readRecMonoFrames(
                        recRaf,
                        recTotalFrames,
                        target + offsetSamples,
                        frames,
                        vocalIn,
                        recBytes,
                        recBuffer,
                    )
                    if (activeReverb != currentMix.reverb) {
                        reverb.beginStream(currentMix.reverb)
                        activeReverb = currentMix.reverb
                    }
                    reverb.processStreamChunk(vocalIn, wetLeft, wetRight, frames, currentMix.reverb)
                    for (i in 0 until frames) {
                        val accLeft = accBuffer.getFloat(i * STEREO_F32_BYTES) * effAccGain
                        val accRight = accBuffer.getFloat(i * STEREO_F32_BYTES + 4) * effAccGain
                        pendingShorts[i * 2] = pcm16Sample(accLeft + wetLeft[i] * effVocalGain)
                        pendingShorts[i * 2 + 1] = pcm16Sample(accRight + wetRight[i] * effVocalGain)
                    }
                    pendingFrames = frames
                    pendingOffsetShorts = 0
                }
                val track = synchronized(stateLock) {
                    if (released || !playing || seekGeneration != lastGen) null else audioTrack
                } ?: continue
                val remaining = pendingFrames * 2 - pendingOffsetShorts
                if (remaining <= 0) continue
                val written = track.write(
                    pendingShorts,
                    pendingOffsetShorts,
                    remaining,
                    AudioTrack.WRITE_BLOCKING,
                )
                if (written > 0) {
                    val writtenFrames = written / 2
                    if (writtenFrames > 0) {
                        pendingOffsetShorts += writtenFrames * 2
                        synchronized(stateLock) {
                            if (seekGeneration == lastGen) {
                                positionFrames.addAndGet(writtenFrames.toLong())
                            }
                        }
                    }
                } else {
                    Thread.sleep(4)
                }
            }
        } catch (_: Throwable) {
            // Playback errors stop the pump; resources are released in close().
        } finally {
            runCatching { accRaf.close() }
            runCatching { recRaf.close() }
        }
    }
}

/**
 * Plays three short calibration chirps through the current output route and records ~3 seconds
 * from the microphone, returning the acoustic round-trip latency in milliseconds (or null).
 */
@SuppressLint("MissingPermission")
fun runAcousticCalibration(context: Context, audioManager: AudioManager): Int? {
    val sampleRate = 44100
    val chirp = generateCalibrationChirp(sampleRate)
    val recordFrames = sampleRate * 3
    var track: AudioTrack? = null
    var record: AudioRecord? = null
    var writer: Thread? = null
    return try {
        val device = AndroidLatencyDetector.detectActiveOutputDevice(audioManager)
        val calibrationTrack = createPlaybackTrack(sampleRate, isBluetooth = device.isBluetooth)
        track = calibrationTrack
        runCatching { calibrationTrack.setVolume(AudioTrack.getMaxVolume()) }

        val minRecBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)
        val calibrationRecord = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minRecBuffer * 2, sampleRate / 5 * 2))
            .build()
        record = calibrationRecord
        if (calibrationRecord.state != AudioRecord.STATE_INITIALIZED) {
            return null
        }
        if (device.isBluetooth) {
            AndroidLatencyDetector.findBuiltInMic(audioManager)?.let { mic ->
                runCatching { calibrationRecord.setPreferredDevice(mic) }
            }
        }

        val playSamples = ShortArray(chirp.size * 2)
        for (i in chirp.indices) {
            val sample = pcm16Sample(chirp[i] * 0.8f)
            playSamples[i * 2] = sample
            playSamples[i * 2 + 1] = sample
        }
        val recorded = FloatArray(recordFrames)
        val readShorts = ShortArray(1024)

        calibrationRecord.startRecording()
        calibrationTrack.play()
        writer = Thread({
            runCatching { calibrationTrack.write(playSamples, 0, playSamples.size) }
        }, "karaoke-calibration-chirp").also {
            it.isDaemon = true
            it.start()
        }

        var recordedFrames = 0
        while (recordedFrames < recordFrames) {
            val want = min(readShorts.size, recordFrames - recordedFrames)
            val n = calibrationRecord.read(readShorts, 0, want)
            if (n < 0) break
            if (n == 0) continue
            for (i in 0 until n) {
                recorded[recordedFrames + i] = readShorts[i] / 32768f
            }
            recordedFrames += n
        }
        writer?.join(1000)
        val micSignal = if (recordedFrames == recordFrames) recorded else recorded.copyOf(recordedFrames)
        measureAcousticLatencyMs(chirp, micSignal, sampleRate)?.takeIf { it in 5..450 }
    } catch (_: Throwable) {
        null
    } finally {
        writer?.let { runCatching { it.join(1000) } }
        runCatching { track?.stop() }
        runCatching { track?.release() }
        runCatching { record?.stop() }
        runCatching { record?.release() }
    }
}
