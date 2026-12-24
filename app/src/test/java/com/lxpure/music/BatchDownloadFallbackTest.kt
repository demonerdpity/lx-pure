package com.lxpure.music

import com.lxpure.music.core.userapi.SourceRaceCoordinator
import com.lxpure.music.domain.model.AudioQuality
import com.lxpure.music.domain.model.MusicSource
import com.lxpure.music.domain.model.Track
import com.lxpure.music.domain.model.UserApiRuntimeStatus
import com.lxpure.music.domain.model.UserApiSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class BatchDownloadFallbackTest {

    @Test
    fun downloadedBadgeLabelsAreHumanReadable() {
        assertEquals("Hi-Res", AudioQuality.FLAC24.downloadedLabel)
        assertEquals("FLAC", AudioQuality.FLAC.downloadedLabel)
        assertEquals("320k", AudioQuality.Q320K.downloadedLabel)
        assertEquals("128k", AudioQuality.Q128K.downloadedLabel)
    }

    @Test
    fun preserveIntermediateQualitiesTries320kAfterFlac24AndFlacMiss() = runBlocking {
        val tried = mutableListOf<AudioQuality>()
        val coordinator = SourceRaceCoordinator(
            isMeteredNetwork = { false },
            isInCooldown = { false },
            markCooldown = { _, _ -> },
            clearCooldown = {},
            fetchStreamUrl = { candidate, _ ->
                tried += candidate.quality
                if (candidate.quality == AudioQuality.Q320K) {
                    Result.success("https://audio.example.com/song-320k.mp3")
                } else {
                    Result.failure(IllegalStateException("tier ${candidate.quality.lxType} unavailable"))
                }
            },
            verifyStreamUrl = { _, _ -> true }
        )
        val source = UserApiSource(
            id = "src_test",
            name = "Test Source",
            description = "",
            version = "1.0.0",
            author = "test",
            homepage = "",
            script = "/* test */",
            sourceUrl = null,
            enabled = true,
            priority = 0,
            status = UserApiRuntimeStatus.READY,
            supportedPlatforms = mapOf("wy" to listOf("128k", "320k", "flac", "flac24bit"))
        )
        val track = Track(
            id = "wy_fallback_1",
            title = "降级测试曲",
            artist = "测试歌手",
            source = MusicSource.WY,
            songmid = "9901"
        )

        val resolved = coordinator.tryResolveTracks(
            tracks = listOf(track),
            preferredQuality = AudioQuality.FLAC24,
            sources = listOf(source),
            switchedPlatform = false,
            preferredSourceId = null,
            prunedSourcePlatforms = mutableSetOf(),
            prunedSourceTracks = mutableSetOf(),
            trackMissCounts = ConcurrentHashMap<String, AtomicInteger>(),
            includeCooling = false,
            deadlineMs = System.currentTimeMillis() + 10_000L,
            strictSourceLock = false,
            preserveIntermediateQualities = true
        )

        assertNotNull(resolved)
        assertEquals(AudioQuality.Q320K, resolved!!.quality)
        assertEquals(listOf(AudioQuality.FLAC24, AudioQuality.FLAC, AudioQuality.Q320K), tried)
    }
}
