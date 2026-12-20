package com.lxpure.music.core.karaoke

import android.content.Context
import java.io.File
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Persists karaoke server config, local record history, latency profiles and stem caches. */
class KaraokeLocalStore(private val rootDir: File) {
    private var appContext: Context? = null
    constructor(context: Context) : this(File(context.filesDir, "karaoke")) {
        appContext = context.applicationContext
    }

    internal fun localAi() = KaraokeLocalAi(checkNotNull(appContext), File(rootDir, "models"))

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val configFile: File get() = File(rootDir, "karaoke-config.json")
    private val recordsFile: File get() = File(rootDir, "karaoke-records.json")
    private val latencyFile: File get() = File(rootDir, "karaoke-latency.json")
    private val playlistFile: File get() = File(rootDir, "karaoke-playlist.json")
    private val prepBackendsFile: File get() = File(rootDir, "karaoke-prep-backends.json")

    private inline fun <reified T> readJsonOrNull(file: File): T? {
        if (!file.isFile) return null
        return try {
            json.decodeFromString<T>(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    private fun writeJson(file: File, content: String) {
        file.absoluteFile.parentFile?.mkdirs()
        file.writeText(content, Charsets.UTF_8)
    }

    fun loadConfig(): KaraokeServerConfig =
        readJsonOrNull<KaraokeServerConfig>(configFile) ?: KaraokeServerConfig()

    fun saveConfig(config: KaraokeServerConfig) {
        writeJson(configFile, json.encodeToString(config))
        if (config.isConfigured) {
            purgeNonAiStemCaches()
        }
    }

    private fun loadRecordsInternal(): List<KaraokeRecord> =
        readJsonOrNull<List<KaraokeRecord>>(recordsFile).orEmpty()

    private fun writeRecords(records: List<KaraokeRecord>) {
        writeJson(recordsFile, json.encodeToString(records))
    }

    fun listRecords(songKey: String? = null): List<KaraokeRecord> =
        loadRecordsInternal()
            .filter { !it.deleted && (songKey == null || it.songKey == songKey) }
            .sortedByDescending { it.sungAt }

    fun saveRecord(record: KaraokeRecord) {
        val existing = loadRecordsInternal()
        val previous = existing.firstOrNull { it.recordId == record.recordId }
        val updated = existing.filterNot { it.recordId == record.recordId } + record
        writeRecords(updated)
        val oldAudio = previous?.localAudioPath
        if (!oldAudio.isNullOrBlank() && oldAudio != record.localAudioPath) {
            cleanupAudioIfUnreferenced(oldAudio, updated)
        }
    }

    fun deleteRecord(recordId: String) {
        val existing = loadRecordsInternal()
        val target = existing.firstOrNull { it.recordId == recordId } ?: return
        val tombstone = target.copy(
            deleted = true,
            updatedAt = maxOf(System.currentTimeMillis(), target.updatedAt + 1L),
            localAudioPath = null,
        )
        val updated = existing.map { if (it.recordId == recordId) tombstone else it }
        writeRecords(updated)
        cleanupAudioIfUnreferenced(target.localAudioPath, updated)
    }

    private fun cleanupAudioIfUnreferenced(path: String?, records: List<KaraokeRecord>) {
        if (path.isNullOrBlank()) return
        if (records.any { !it.deleted && it.localAudioPath == path }) return
        runCatching { File(path).delete() }
    }

    private fun loadPlaylistInternal(): List<KaraokePlaylistItem> =
        readJsonOrNull<List<KaraokePlaylistItem>>(playlistFile).orEmpty()

    private fun writePlaylist(items: List<KaraokePlaylistItem>) {
        writeJson(playlistFile, json.encodeToString(items))
    }

    fun listPlaylist(): List<KaraokePlaylistItem> =
        loadPlaylistInternal()
            .filter { !it.deleted }
            .sortedByDescending { it.addedAt }

    fun addToPlaylist(item: KaraokePlaylistItem): KaraokePlaylistItem {
        val existing = loadPlaylistInternal()
        val previous = existing.firstOrNull { it.songKey == item.songKey }
        val now = System.currentTimeMillis()
        val saved = item.copy(
            addedAt = when {
                previous == null || previous.deleted -> item.addedAt.takeIf { it > 0L } ?: now
                previous.addedAt > 0L -> previous.addedAt
                else -> item.addedAt
            },
            updatedAt = maxOf(item.updatedAt.takeIf { it > 0L } ?: now, (previous?.updatedAt ?: 0L) + 1L),
            deleted = false,
            stemReady = if (item.stemReady) true else previous?.takeIf { !it.deleted }?.stemReady ?: false,
        )
        writePlaylist(existing.filterNot { it.songKey == saved.songKey } + saved)
        return saved
    }

    fun removeFromPlaylist(songKey: String) {
        val existing = loadPlaylistInternal()
        val target = existing.firstOrNull { it.songKey == songKey } ?: return
        val tombstone = target.copy(
            deleted = true,
            updatedAt = maxOf(System.currentTimeMillis(), target.updatedAt + 1L),
            stemReady = false,
        )
        writePlaylist(existing.map { if (it.songKey == songKey) tombstone else it })
    }

    /** Merges server playlist items with last-writer-wins semantics and returns active local items. */
    fun mergeRemotePlaylist(remoteItems: List<KaraokePlaylistItem>): List<KaraokePlaylistItem> {
        val merged = loadPlaylistInternal().associateBy { it.songKey }.toMutableMap()
        for (remote in remoteItems) {
            val local = merged[remote.songKey]
            if (local == null || remote.updatedAt >= local.updatedAt) {
                merged[remote.songKey] = remote
            }
        }
        val all = merged.values.toList()
        writePlaylist(all)
        return all.filter { !it.deleted }.sortedByDescending { it.addedAt }
    }

    private fun loadPrepBackendsInternal(): MutableMap<String, String> =
        readJsonOrNull<Map<String, String>>(prepBackendsFile)?.toMutableMap() ?: mutableMapOf()

    @Synchronized
    fun getPrepBackend(stemKey: String): PrepBackend? {
        val raw = loadPrepBackendsInternal()[stemKey] ?: return null
        return PrepBackend.entries.firstOrNull { it.name == raw }
    }

    @Synchronized
    fun savePrepBackend(stemKey: String, backend: PrepBackend) {
        val map = loadPrepBackendsInternal()
        if (map[stemKey] == backend.name) return
        map[stemKey] = backend.name
        writeJson(prepBackendsFile, json.encodeToString<Map<String, String>>(map))
    }

    @Synchronized
    fun removePrepBackend(stemKey: String) {
        val map = loadPrepBackendsInternal()
        if (map.remove(stemKey) != null) {
            writeJson(prepBackendsFile, json.encodeToString<Map<String, String>>(map))
        }
    }

    private fun loadLatencyProfilesInternal(): List<LatencyProfile> =
        readJsonOrNull<List<LatencyProfile>>(latencyFile).orEmpty()

    fun listLatencyProfiles(): List<LatencyProfile> = loadLatencyProfilesInternal()

    fun getLatency(profileKey: String): LatencyProfile? =
        loadLatencyProfilesInternal().firstOrNull { it.profileKey == profileKey }

    fun saveLatency(profile: LatencyProfile) {
        val updated = loadLatencyProfilesInternal()
            .filterNot { it.profileKey == profile.profileKey } + profile
        writeJson(latencyFile, json.encodeToString(updated))
    }

    fun worksDir(): File = ensureDir(File(rootDir, "works"))

    fun stemsCacheDir(stemKey: String): File =
        ensureDir(File(File(rootDir, "stems"), sanitizeKey(stemKey)))

    fun clearStemsCache() {
        deleteRecursively(File(rootDir, "stems"))
    }

    fun deleteStemCache(stemKey: String) {
        deleteRecursively(File(File(rootDir, "stems"), sanitizeKey(stemKey)))
    }

    /** Retain both cloud and on-device AI stems. */
    fun purgeNonAiStemCaches(): Int {
        val stemsRoot = File(rootDir, "stems")
        if (!stemsRoot.isDirectory) return 0
        var purged = 0
        stemsRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.forEach { dir ->
                val source = runCatching { File(dir, "source.txt").readText(Charsets.UTF_8).trim() }.getOrNull()
                if (source != "cloud" && source != "device_ai") {
                    deleteRecursively(dir)
                    purged++
                }
            }
        return purged
    }

    /** Deletes least-recently-modified cached stems until total size fits [maxTotalBytes]. */
    fun pruneStemsCache(maxTotalBytes: Long, keepStemKeys: Set<String> = emptySet()): Long {
        val cacheRoot = File(rootDir, "stems")
        if (!cacheRoot.isDirectory) return 0L
        data class CacheEntry(val dir: File, val key: String, val bytes: Long, val modifiedAt: Long)
        val entries = cacheRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.map { dir ->
                val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { runCatching { it.length() }.getOrDefault(0L) }
                CacheEntry(dir, dir.name, bytes, dir.lastModified())
            }
            .orEmpty()
        var totalBytes = entries.sumOf { it.bytes }
        var freedBytes = 0L
        for (entry in entries.sortedBy { it.modifiedAt }) {
            if (totalBytes <= maxTotalBytes) break
            if (entry.key in keepStemKeys) continue
            deleteRecursively(entry.dir)
            totalBytes -= entry.bytes
            freedBytes += entry.bytes
        }
        return freedBytes
    }

    private fun sanitizeKey(key: String): String =
        key.map { ch ->
            if (ch.isLetterOrDigit() || ch == '_' || ch == '-' || ch == '.') ch else '_'
        }.joinToString("").ifEmpty { "_" }

    private fun ensureDir(dir: File): File {
        dir.mkdirs()
        return dir
    }

    private fun deleteRecursively(path: File) {
        if (!path.exists()) return
        runCatching {
            path.walkBottomUp().forEach { item -> runCatching { item.delete() } }
        }
    }
}
