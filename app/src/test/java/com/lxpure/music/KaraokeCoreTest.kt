package com.lxpure.music

import com.lxpure.music.core.karaoke.FreeverbProcessor
import com.lxpure.music.core.karaoke.KaraokeLocalStore
import com.lxpure.music.core.karaoke.KaraokeMixSettings
import com.lxpure.music.core.karaoke.KaraokeRecord
import com.lxpure.music.core.karaoke.KaraokeScorer
import com.lxpure.music.core.karaoke.KaraokeServerConfig
import com.lxpure.music.core.karaoke.LatencyProfile
import com.lxpure.music.core.karaoke.PitchBar
import com.lxpure.music.core.karaoke.PitchHitResult
import com.lxpure.music.core.karaoke.PitchTrack
import com.lxpure.music.core.karaoke.PitchVerdict
import com.lxpure.music.core.karaoke.ReverbPreset
import com.lxpure.music.core.karaoke.YinPitchDetector
import com.lxpure.music.core.karaoke.extractLocalPitchTrack
import com.lxpure.music.core.karaoke.generateCalibrationChirp
import com.lxpure.music.core.karaoke.karaokeSongKey
import com.lxpure.music.core.karaoke.karaokeStemKey
import com.lxpure.music.core.karaoke.measureAcousticLatencyMs
import com.lxpure.music.core.karaoke.mixKaraokeToWav
import com.lxpure.music.core.karaoke.separateMidSidePcmFiles
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeCoreTest {
    @Test
    fun songKeyNormalizesAcrossPlatformsAndStemKeyBucketsDuration() {
        val key = karaokeSongKey("晴天", "周杰伦 / 方文山")
        assertEquals(key, karaokeSongKey(" 晴 天 ", "周杰伦"))
        assertTrue("key=$key", key.matches(Regex("[0-9a-f]{16}")))
        assertEquals(karaokeSongKey("Hello World", "Artist"), karaokeSongKey("hello world", "ARTIST"))
        assertNotEquals(karaokeSongKey("晴天", "周杰伦"), karaokeSongKey("七里香", "周杰伦"))

        assertEquals("${key}_268", karaokeStemKey(key, 267_000))
        assertEquals("${key}_268", karaokeStemKey(key, 268_000))
        assertEquals("${key}_270", karaokeStemKey(key, 269_000))
        assertEquals("${key}_270", karaokeStemKey(key, 270_000))
        assertNotEquals(karaokeStemKey(key, 268_000), karaokeStemKey(key, 269_000))
    }

    @Test
    fun yinDetectorTracksStandardPitches() {
        val detector = YinPitchDetector(44100, 2048)
        val a4 = detector.detectMidi(sine(440.0))
        assertNotNull(a4)
        assertNear(69f, a4!!, 0.3f)
        val c4 = detector.detectMidi(sine(261.63))
        assertNotNull(c4)
        assertNear(60f, c4!!, 0.3f)
        assertNull(detector.detectMidi(FloatArray(2048)))
    }

    @Test
    fun scorerFoldsOctavesAndAccumulatesScores() {
        val scorer = KaraokeScorer(PitchTrack(bars = listOf(PitchBar(0L, 2000L, 69f))))
        var result: PitchHitResult? = null
        for (i in 0 until 20) {
            val current = scorer.evaluateFrame(i * 100L, 57f) // A3 sung against an A4 reference
            assertEquals(PitchVerdict.PERFECT, current.verdict)
            result = current
        }
        assertNotNull(result)
        val last = result!!
        assertNotNull(last.semitonesOff)
        assertNear(0f, last.semitonesOff!!, 0.001f)
        assertEquals(20, last.combo)
        val summary = scorer.summary()
        assertNear(100f, summary.pitchScore, 0.001f)
        assertNear(100f, summary.rhythmScore, 0.001f)
        assertTrue(summary.totalScore >= 92f)
        assertEquals("SSS", summary.grade)
        assertEquals("SSS", scorer.finishLine(0L, 2000L))

        val octaveUp = KaraokeScorer(PitchTrack(bars = listOf(PitchBar(0L, 1000L, 60f))))
        assertEquals(PitchVerdict.PERFECT, octaveUp.evaluateFrame(0L, 72f).verdict)

        val mixed = KaraokeScorer(PitchTrack(bars = listOf(PitchBar(0L, 1000L, 60f))))
        assertEquals(PitchVerdict.PERFECT, mixed.evaluateFrame(0L, 60f).verdict)
        assertEquals(PitchVerdict.GOOD, mixed.evaluateFrame(100L, 61.2f).verdict)
        assertEquals(PitchVerdict.MISS, mixed.evaluateFrame(200L, 63f).verdict)
        val silence = mixed.evaluateFrame(300L, null)
        assertEquals(PitchVerdict.MISS, silence.verdict)
        assertEquals(0, silence.combo)
        assertNull(mixed.finishLine(5000L, 6000L))
        assertTrue(mixed.summary().totalScore < 100f)
    }

    @Test
    fun offlineSeparationAndMixWriteValidWav() {
        val dir = Files.createTempDirectory("karaoke-dsp-test").toFile()
        try {
            val frames = 6000 // crosses the 4096-frame streaming chunk boundary
            val left = FloatArray(frames) { i ->
                (0.4 * sin(2.0 * PI * 440.0 * i / 44100.0) + 0.2 * sin(2.0 * PI * 100.0 * i / 44100.0)).toFloat()
            }
            val right = FloatArray(frames) { i ->
                (0.4 * sin(2.0 * PI * 440.0 * i / 44100.0) - 0.15 * sin(2.0 * PI * 100.0 * i / 44100.0)).toFloat()
            }
            val input = File(dir, "input.f32")
            writeStereoF32(input, left, right)
            val acc = File(dir, "acc.f32")
            val voc = File(dir, "voc.f32")
            separateMidSidePcmFiles(input, acc, voc)

            val original = readAllFloats(input)
            val accFloats = readAllFloats(acc)
            val vocFloats = readAllFloats(voc)
            assertEquals(original.size, accFloats.size)
            assertEquals(original.size, vocFloats.size)
            for (i in original.indices) {
                assertNear(original[i], accFloats[i] + vocFloats[i], 1e-5f)
            }
            for (frame in 0 until frames) {
                assertNear(vocFloats[frame * 2], vocFloats[frame * 2 + 1], 1e-6f)
            }

            val recPcm = File(dir, "rec.f32")
            val rec = FloatArray(frames) { i -> (0.3 * sin(2.0 * PI * 523.25 * i / 44100.0)).toFloat() }
            writeMonoF32(recPcm, rec)
            val wav = File(dir, "mix.wav")
            mixKaraokeToWav(
                acc,
                recPcm,
                wav,
                KaraokeMixSettings(offsetMs = 50, reverb = ReverbPreset.KTV),
            )

            val bytes = Files.readAllBytes(wav.toPath())
            assertEquals("RIFF", String(bytes.copyOfRange(0, 4), Charsets.US_ASCII))
            assertEquals("WAVE", String(bytes.copyOfRange(8, 12), Charsets.US_ASCII))
            assertEquals(44 + frames * 4, bytes.size)
            val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(1, header.getShort(20).toInt()) // PCM
            assertEquals(2, header.getShort(22).toInt()) // stereo
            assertEquals(44100, header.getInt(24))
            assertEquals(16, header.getShort(34).toInt()) // 16-bit
            assertEquals(frames * 4, header.getInt(40))
            val data = ByteBuffer.wrap(bytes, 44, frames * 4).order(ByteOrder.LITTLE_ENDIAN)
            var nonZeroSamples = 0
            repeat(frames * 2) { if (data.short != 0.toShort()) nonZeroSamples++ }
            assertTrue(nonZeroSamples > 0)

            val originalSignal = FloatArray(4410) { i -> (0.2 * sin(2.0 * PI * 330.0 * i / 44100.0)).toFloat() }
            val reverbed = originalSignal.copyOf()
            FreeverbProcessor().applyInPlace(reverbed, ReverbPreset.KTV)
            assertTrue(reverbed.all { it.isFinite() })
            val untouched = originalSignal.copyOf()
            FreeverbProcessor().applyInPlace(untouched, ReverbPreset.ORIGINAL)
            assertTrue(originalSignal.contentEquals(untouched))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun extractLocalPitchTrackFindsSustainedNote() {
        val dir = Files.createTempDirectory("karaoke-pitch-test").toFile()
        try {
            val samples = FloatArray(22050) { i -> (0.4 * sin(2.0 * PI * 440.0 * i / 44100.0)).toFloat() }
            val pcm = File(dir, "vocal.f32")
            writeMonoF32(pcm, samples)
            val track = extractLocalPitchTrack(pcm, channels = 1)
            assertTrue("expected at least one pitch bar", track.bars.isNotEmpty())
            val bar = track.bars.maxBy { it.endMs - it.startMs }
            assertNear(69f, bar.midi, 0.3f)
            assertTrue(bar.endMs - bar.startMs >= 80L)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun acousticLatencyMeasurementFindsArtificialDelay() {
        val chirp = generateCalibrationChirp(44100)
        val delaySamples = 44100 * 165 / 1000
        val recorded = FloatArray(delaySamples + chirp.size)
        for (i in chirp.indices) recorded[delaySamples + i] = chirp[i] * 0.7f
        val measured = measureAcousticLatencyMs(chirp, recorded, 44100)
        assertNotNull(measured)
        assertTrue("measured=$measured", measured!! in 162..168)
        assertNull(measureAcousticLatencyMs(chirp, FloatArray(chirp.size)))
    }

    @Test
    fun localStorePersistsConfigRecordsLatencyAndCleansAudio() {
        val dir = Files.createTempDirectory("karaoke-store-test").toFile()
        try {
            val store = KaraokeLocalStore(dir)
            assertFalse(store.loadConfig().isConfigured)
            val config = KaraokeServerConfig("http://127.0.0.1:8080", "secret")
            store.saveConfig(config)
            assertEquals(config, KaraokeLocalStore(dir).loadConfig())
            assertTrue(store.loadConfig().isConfigured)

            val works = store.worksDir()
            assertTrue(works.isDirectory)
            val stemsDir = store.stemsCacheDir("abc_268")
            assertTrue(stemsDir.isDirectory)
            File(stemsDir, "vocal.f32").writeText("x")
            store.pruneStemsCache(0L)
            assertFalse(stemsDir.exists())
            val secondStem = store.stemsCacheDir("def_270")
            File(secondStem, "vocal.f32").writeText("y")
            store.clearStemsCache()
            assertFalse(secondStem.exists())

            val audioFile = File(works, "rec-1.wav")
            audioFile.writeText("audio")
            val record = KaraokeRecord(
                recordId = "rec-1",
                songKey = "songkey",
                title = "晴天",
                artist = "周杰伦",
                album = "叶惠美",
                totalScore = 95f,
                pitchScore = 96f,
                rhythmScore = 93f,
                grade = "SSS",
                durationMs = 269000,
                deviceName = "Android",
                deviceOs = "android",
                sungAt = 1000L,
                updatedAt = 1000L,
                localAudioPath = audioFile.toString(),
            )
            store.saveRecord(record)
            store.saveRecord(record.copy(recordId = "rec-2", songKey = "other", sungAt = 2000L, localAudioPath = null))
            assertEquals(listOf("rec-2", "rec-1"), store.listRecords().map { it.recordId })
            assertEquals(listOf("rec-1"), store.listRecords("songkey").map { it.recordId })
            assertTrue(audioFile.exists())
            store.deleteRecord("rec-1")
            assertFalse(audioFile.exists())
            assertEquals(listOf("rec-2"), KaraokeLocalStore(dir).listRecords().map { it.recordId })

            assertNull(store.getLatency("airpods"))
            val profile = LatencyProfile("airpods", "android", "AirPods Pro", "BLUETOOTH_A2DP", 165, "user", 5000L)
            store.saveLatency(profile)
            assertEquals(profile, KaraokeLocalStore(dir).getLatency("airpods"))
        } finally {
            dir.deleteRecursively()
        }
    }
}

private fun assertNear(expected: Float, actual: Float, delta: Float) {
    assertEquals(expected.toDouble(), actual.toDouble(), delta.toDouble())
}

private fun sine(freq: Double, sampleRate: Int = 44100, size: Int = 2048, amplitude: Float = 0.5f): FloatArray =
    FloatArray(size) { i -> (amplitude * sin(2.0 * PI * freq * i / sampleRate)).toFloat() }

private fun writeStereoF32(path: File, left: FloatArray, right: FloatArray) {
    val buffer = ByteBuffer.allocate(left.size * 8).order(ByteOrder.LITTLE_ENDIAN)
    for (i in left.indices) {
        buffer.putFloat(left[i])
        buffer.putFloat(right[i])
    }
    path.writeBytes(buffer.array())
}

private fun writeMonoF32(path: File, samples: FloatArray) {
    val buffer = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
    for (sample in samples) buffer.putFloat(sample)
    path.writeBytes(buffer.array())
}

private fun readAllFloats(path: File): FloatArray {
    val bytes = path.readBytes()
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    return FloatArray(bytes.size / 4) { buffer.float }
}
