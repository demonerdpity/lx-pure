package com.lxpure.music

import com.lxpure.music.core.karaoke.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class KaraokeLocalAiTest {
    @Test fun deviceDoesNotRequireServerOrUseCloudStems() {
        val old = Json.decodeFromString<KaraokeServerConfig>("""{"serverUrl":"https://example.org","apiToken":"token"}""")
        assertEquals(AiMode.SERVER, old.aiMode)
        assertTrue(old.useCloudStems)
        assertFalse(old.copy(aiMode = AiMode.DEVICE).useCloudStems)
        assertTrue(KaraokeServerConfig(aiMode = AiMode.AUTO).canPrepare)
        assertFalse(KaraokeServerConfig().canPrepare)
    }

    @Test fun localCachesSurviveConfigAndLegacyCleanup() {
        val root = Files.createTempDirectory("local-ai").toFile()
        try {
            val store = KaraokeLocalStore(root)
            val device = store.stemsCacheDir("device")
            device.resolve("source.txt").writeText("device_ai")
            val legacy = store.stemsCacheDir("legacy")
            legacy.resolve("source.txt").writeText("local")
            val config = KaraokeServerConfig("https://example.org", "token", AiMode.DEVICE)
            store.saveConfig(config)
            assertEquals(config, store.loadConfig())
            assertTrue(device.isDirectory)
            assertFalse(legacy.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun resamplingIsContinuousAcrossBlocksAndRejectsBackingLeak() {
        val pcm = Files.createTempFile("tone", ".f32")
        try {
            val buf = ByteBuffer.allocate(44100 * 8).order(ByteOrder.LITTLE_ENDIAN)
            repeat(44100) {
                val x = sin(2 * PI * 440 * it / 44100).toFloat()
                buf.putFloat(x).putFloat(x)
            }
            Files.write(pcm, buf.array())
            var checks = 0
            val backing = downmixAndResampleTo16k(pcm, 44100) { checks++ }
            assertEquals(16000, backing.size)
            assertTrue(checks >= 4)
            for (i in 10 until 15990) assertTrue(abs(backing[i] - sin(2 * PI * 440 * i / 16000)) < 0.01)
            val notes = mutableListOf<Float?>(69f, 69f)
            val voice = FloatArray(16000) { if (it < 8000) 0.18f * backing[it] else backing[it] }
            rejectInstrumentBleed(notes, voice, backing, 8000, 4000)
            assertNull(notes.first())
            assertEquals(69f, notes.last())
        } finally {
            Files.deleteIfExists(pcm)
        }
    }
}
