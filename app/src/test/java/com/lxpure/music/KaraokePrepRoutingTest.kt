package com.lxpure.music

import com.lxpure.music.core.karaoke.AiMode
import com.lxpure.music.core.karaoke.KaraokeLocalStore
import com.lxpure.music.core.karaoke.KaraokePlaylistItem
import com.lxpure.music.core.karaoke.KaraokePrepManager
import com.lxpure.music.core.karaoke.KaraokeQueueItemStatus
import com.lxpure.music.core.karaoke.KaraokeServerConfig
import com.lxpure.music.core.karaoke.PrepBackend
import com.lxpure.music.core.karaoke.karaokeSongKey
import com.lxpure.music.core.karaoke.karaokeStemKey
import com.lxpure.music.domain.model.Track
import java.nio.file.Files
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokePrepRoutingTest {
    @Test fun prepBackendChoicePersistsPerTaskAndRemovesWithTask() {
        val root = Files.createTempDirectory("prep-backend-store").toFile()
        try {
            val store = KaraokeLocalStore(root)
            store.savePrepBackend("songA_268", PrepBackend.DEVICE)
            store.savePrepBackend("songB_200", PrepBackend.CLOUD)
            assertEquals(PrepBackend.DEVICE, KaraokeLocalStore(root).getPrepBackend("songA_268"))
            assertEquals(PrepBackend.CLOUD, KaraokeLocalStore(root).getPrepBackend("songB_200"))
            assertNull(store.getPrepBackend("missing_1"))
            store.removePrepBackend("songA_268")
            assertNull(store.getPrepBackend("songA_268"))
            assertEquals(PrepBackend.CLOUD, store.getPrepBackend("songB_200"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun cloudChoiceIsGatedWhenUnconfiguredAndDeviceDoesNotNeedCloud() = runBlocking {
        val root = Files.createTempDirectory("prep-route-gate").toFile()
        try {
            val store = KaraokeLocalStore(root)
            val manager = KaraokePrepManager(store)
            val track = Track(id = "a", title = "晴天", artist = "周杰伦", durationMs = 268_000L)
            val songKey = karaokeSongKey(track.title, track.artist)
            val stemKey = karaokeStemKey(songKey, track.durationMs)
            var audioCalls = 0

            manager.addToKaraokePlaylist(track, PrepBackend.CLOUD) {
                audioCalls++
                null
            }
            delay(200L)
            assertTrue(manager.playlistItems.value.isEmpty())
            assertNull(store.getPrepBackend(stemKey))

            manager.startOrReuse(track, backend = PrepBackend.CLOUD) {
                audioCalls++
                null
            }
            val cloudError = manager.activeJob.value?.error.orEmpty()
            assertTrue("error=$cloudError", cloudError.contains("配置服务器地址与令牌"))
            assertEquals(0, audioCalls)

            manager.addToKaraokePlaylist(track, PrepBackend.DEVICE) {
                audioCalls++
                null
            }
            withTimeout(5_000L) {
                while (manager.queueStatuses.value[songKey]?.status != KaraokeQueueItemStatus.FAILED) {
                    delay(20L)
                }
            }
            assertEquals(1, audioCalls)
            assertEquals(PrepBackend.DEVICE, store.getPrepBackend(stemKey))
            val detail = manager.queueStatuses.value[songKey]?.detail.orEmpty()
            assertTrue("detail=$detail", detail.contains("请先缓冲或下载歌曲后重试"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun queueCloudChoiceUsesCloudRouteWhenConfigured() = runBlocking {
        val root = Files.createTempDirectory("prep-route-cloud").toFile()
        try {
            val store = KaraokeLocalStore(root)
            store.saveConfig(
                KaraokeServerConfig(
                    serverUrl = "http://127.0.0.1:1",
                    apiToken = "token",
                    aiMode = AiMode.SERVER,
                )
            )
            val manager = KaraokePrepManager(store)
            val track = Track(id = "b", title = "七里香", artist = "周杰伦", durationMs = 200_000L)
            val songKey = karaokeSongKey(track.title, track.artist)
            val stemKey = karaokeStemKey(songKey, track.durationMs)
            var audioCalls = 0
            manager.addToKaraokePlaylist(track, PrepBackend.CLOUD) {
                audioCalls++
                null
            }
            withTimeout(8_000L) {
                while (manager.queueStatuses.value[songKey]?.status != KaraokeQueueItemStatus.FAILED) {
                    delay(20L)
                }
            }
            val detail = manager.queueStatuses.value[songKey]?.detail.orEmpty()
            assertTrue("detail=$detail", detail.isNotBlank())
            assertFalse("detail=$detail", detail.contains("请先缓冲或下载歌曲后重试"))
            assertEquals(0, audioCalls)
            assertEquals(PrepBackend.CLOUD, store.getPrepBackend(stemKey))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun completedCacheIsReusedEvenWhenChosenRouteNeedsConfig() = runBlocking {
        val root = Files.createTempDirectory("prep-route-cache").toFile()
        try {
            val store = KaraokeLocalStore(root)
            val manager = KaraokePrepManager(store)
            val track = Track(id = "cache", title = "搁浅", artist = "周杰伦", durationMs = 240_000L)
            val songKey = karaokeSongKey(track.title, track.artist)
            val stemKey = karaokeStemKey(songKey, track.durationMs)
            val cache = store.stemsCacheDir(stemKey)
            java.io.File(cache, "acc.f32").writeBytes(byteArrayOf(1))
            java.io.File(cache, "voc.f32").writeBytes(byteArrayOf(1))
            java.io.File(cache, "pitch.json").writeText("""{"version":4,"bars":[]}""")
            java.io.File(cache, "source.txt").writeText("device_ai")
            var audioCalls = 0
            manager.startOrReuse(track, backend = PrepBackend.CLOUD) {
                audioCalls++
                null
            }
            withTimeout(5_000L) {
                while (manager.activeJob.value?.isReady != true) delay(20L)
            }
            assertEquals(0, audioCalls)
            assertEquals(PrepBackend.CLOUD, store.getPrepBackend(stemKey))
            assertTrue(manager.activeJob.value?.accPcmFile?.isFile == true)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun batchRetryAppliesOneChoiceToUnreadyItemsWithoutCloudConfig() = runBlocking {
        val root = Files.createTempDirectory("prep-batch-choice").toFile()
        try {
            val store = KaraokeLocalStore(root)
            val manager = KaraokePrepManager(store)
            val first = Track(id = "c1", title = "稻香", artist = "周杰伦", durationMs = 223_000L)
            val second = Track(id = "c2", title = "夜曲", artist = "周杰伦", durationMs = 226_000L)
            val firstKey = karaokeSongKey(first.title, first.artist)
            val secondKey = karaokeSongKey(second.title, second.artist)
            store.addToPlaylist(
                KaraokePlaylistItem(
                    songKey = firstKey,
                    stemKey = karaokeStemKey(firstKey, first.durationMs),
                    title = first.title,
                    artist = first.artist,
                    durationMs = first.durationMs,
                    addedAt = 1L,
                    updatedAt = 1L,
                )
            )
            store.addToPlaylist(
                KaraokePlaylistItem(
                    songKey = secondKey,
                    stemKey = karaokeStemKey(secondKey, second.durationMs),
                    title = second.title,
                    artist = second.artist,
                    durationMs = second.durationMs,
                    addedAt = 2L,
                    updatedAt = 2L,
                )
            )
            manager.loadAndSyncPlaylist { null }
            withTimeout(3_000L) {
                while (manager.playlistItems.value.size != 2) delay(20L)
            }
            assertTrue(
                manager.queueStatuses.value.values.all { it.status == KaraokeQueueItemStatus.PENDING }
            )
            var audioCalls = 0
            manager.retryUnreadyInPlaylist({ audioCalls++; null }, PrepBackend.DEVICE)
            withTimeout(8_000L) {
                while (manager.queueStatuses.value[firstKey]?.status != KaraokeQueueItemStatus.FAILED ||
                    manager.queueStatuses.value[secondKey]?.status != KaraokeQueueItemStatus.FAILED
                ) {
                    delay(20L)
                }
            }
            assertTrue(audioCalls >= 1)
            assertEquals(PrepBackend.DEVICE, store.getPrepBackend(karaokeStemKey(firstKey, first.durationMs)))
            assertEquals(PrepBackend.DEVICE, store.getPrepBackend(karaokeStemKey(secondKey, second.durationMs)))
            assertFalse(manager.queueStatuses.value[firstKey]?.detail.orEmpty().contains("配置"))
        } finally {
            root.deleteRecursively()
        }
    }
}
