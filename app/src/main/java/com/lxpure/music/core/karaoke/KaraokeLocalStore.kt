package com.lxpure.music.core.karaoke

import android.content.Context
import java.io.File
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Persists karaoke server config, local record history, latency profiles and stem caches. */
class KaraokeLocalStore(private val rootDir: File) {
    constructor(context: Context) : this(File(context.filesDir, "karaoke"))

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val configFile: File get() = File(rootDir, "karaoke-config.json")
    private val recordsFile: File get() = File(rootDir, "karaoke-records.json")
    private val latencyFile: File get() = File(rootDir, "karaoke-latency.json")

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
