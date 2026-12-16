package com.lxpure.music.core.sync

import androidx.room.withTransaction
import com.lxpure.music.data.local.AppDatabase
import com.lxpure.music.data.local.FavoriteEntity
import com.lxpure.music.data.local.LxSyncAccount
import com.lxpure.music.data.local.LxSyncLink
import com.lxpure.music.data.local.LxSyncOutboxRow
import com.lxpure.music.data.local.PlaylistEntity
import com.lxpure.music.data.local.PlaylistTrackEntity
import com.lxpure.music.data.local.roomJson
import com.lxpure.music.domain.model.LibraryLimits
import com.lxpure.music.domain.model.Track
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Room projection + durable outbox. Library write hooks are invoked inside the SAME Room
 * transaction as the original edit. Remote projection deliberately uses DAOs, never the hooks.
 */
internal class LxRoomSyncStore(private val db: AppDatabase) : LxAutoLedger {
    private val dao get() = db.lxSyncDao()
    private val playlists get() = db.playlistDao()
    private val favorites get() = db.favoriteDao()
    override val count get() = dao.observePendingCount()

    override suspend fun activate(serverId: String, snapshot: JsonObject): String? = db.withTransaction {
        val account = dao.account()
        if (account != null && account.serverId != serverId) {
            throw LxSyncException("同步服务器身份变了。请先断开本机配对，歌单会保留。")
        }
        val preview = parseLxPreview(snapshot)
        if (preview.writtenDataGuard != null) return@withTransaction preview.writtenDataGuard
        if (account?.observedNonEmptyCloud == true && !preview.hasCloudContent()) {
            // A cold/reset server or wrong account can momentarily report an empty snapshot.
            // Require recovery/re-pair for this ambiguous case, not a silent local wipe.
            throw LxSyncException("重连后服务器突然返回空音乐库，本机歌单未改动。请确认服务器数据。")
        }
        if (account == null) {
            // Explicit disconnect does not erase where already-shared Room lists came from.
            // Reattach only to a list with the same stable ID on the same server. Do not
            // publish its old Room copy to a different account or duplicate it on re-pair.
            val remoteIds = preview.lists.mapTo(hashSetOf()) { it.id }
            for (prior in dao.links()) {
                if (prior.serverId != serverId || prior.remoteId !in remoteIds || playlists.getById(prior.playlistId) == null) {
                    dao.removeLink(prior.playlistId)
                    playlists.setSyncOrder(prior.playlistId, null)
                } else {
                    dao.setLinkView(prior.playlistId, "")
                }
            }
            // A local edit never modifies a preexisting remote list which only shares its name.
            // Existing compatible favorites merge by stable song ID. Existing custom lists
            // receive fresh IDs and retain their track order, even on a brand-new account.
            dao.putAccount(LxSyncAccount(serverId = serverId))
            val oldFavorites = favorites.allOnce().mapNotNull { it.toTrackOrNull() }
            if (oldFavorites.isNotEmpty()) enqueueTracks("love", oldFavorites, false)
            val existing = playlists.allOnce().filterNot { it.syncProtected }
            val available = (LibraryLimits.MAX_TOTAL_PLAYLISTS - (preview.lists.size - 2)).coerceAtLeast(0)
            // Create at the official first position, so visit oldest-to-newest for the final local order.
            for (playlist in existing.take(available).asReversed()) {
                val remoteId = newId().also { check(it !in remoteIds) }
                dao.putLink(LxSyncLink(playlist.id, remoteId, serverId))
                playlists.protectFromRepublishing(playlist.id)
                enqueue(remoteId, lxCreate(remoteId, playlist.name))
                enqueueTracks(remoteId, playlists.getTracksOnce(playlist.id).mapNotNull { it.toTrackOrNull() }, false)
            }
        }
        projectWithin(snapshot)
    }

    override suspend fun project(snapshot: JsonObject, completed: Long?): String? = db.withTransaction {
        if (completed != null) dao.complete(completed)
        projectWithin(snapshot)
    }

    override suspend fun next(): LxQueuedDelta? = dao.firstPending()?.let(::deserialize)

    override suspend fun discard(sequence: Long) = db.withTransaction {
        if (dao.firstPending()?.sequence == sequence) dao.complete(sequence)
    }

    override suspend fun disconnect() = db.withTransaction {
        dao.clearOutbox()
        // Keep provenance for re-pairing, but hooks are disabled until a new activation.
        dao.clearAccount()
    }

    suspend fun onPlaylistCreated(id: Long) {
        val account = dao.account() ?: return
        val p = playlists.getById(id) ?: return
        val remoteId = newId()
        dao.putLink(LxSyncLink(p.id, remoteId, account.serverId))
        playlists.protectFromRepublishing(p.id)
        enqueue(remoteId, lxCreate(remoteId, p.name))
        enqueueTracks(remoteId, playlists.getTracksOnce(id).mapNotNull { it.toTrackOrNull() }, false)
    }

    suspend fun onFavorite(track: Track, added: Boolean) {
        if (dao.account() == null) return
        val info = toLxTrack(track) ?: return
        if (added) enqueue("love", lxTrackAdd("love", listOf(info), true))
        else enqueue("love", lxTrackRemove("love", listOf(requireNotNull(info.string("id")))))
        dao.setFavoritesView("")
    }

    suspend fun onTracksAdded(id: Long, tracks: List<Track>, prepend: Boolean) {
        val link = activeLink(id) ?: return
        enqueueTracks(link.remoteId, tracks, prepend)
        dao.setLinkView(id, "")
    }

    suspend fun onTrackRemoved(id: Long, track: Track) {
        val link = activeLink(id) ?: return
        val song = toLxTrack(track)?.string("id") ?: return
        enqueue(link.remoteId, lxTrackRemove(link.remoteId, listOf(song)))
        dao.setLinkView(id, "")
    }

    suspend fun canChangePlaylist(id: Long): Boolean = dao.link(id)?.remoteId != "default"

    suspend fun onRename(playlist: PlaylistEntity, name: String) {
        val link = activeLink(playlist.id) ?: return
        enqueue(link.remoteId, lxAction("list_update", lxObjects(listOf(lxMetadata(link.remoteId, name)))), playlist.name)
        dao.setLinkView(playlist.id, "")
    }

    suspend fun onDelete(playlist: PlaylistEntity) {
        val link = activeLink(playlist.id) ?: return
        val ids = playlists.getTracksOnce(playlist.id).mapNotNull { it.toTrackOrNull()?.wireId() }
        enqueue(link.remoteId, lxAction("list_remove", lxStrings(listOf(link.remoteId))),
            lxListFingerprint(playlist.name, ids))
        // Retain the mapping until the queued operation has resolved; local row may no longer exist.
        dao.setLinkView(playlist.id, "")
    }

    suspend fun onTrackMove(playlistId: Long, before: List<Track>, moved: Track, newIndex: Int) {
        val link = activeLink(playlistId) ?: return
        val id = moved.wireId() ?: return
        val known = before.mapNotNull { it.wireId() }
        val remaining = before.filterNot { it.id == moved.id }
        val position = remaining.take(newIndex).count { it.wireId() != null }
        enqueue(link.remoteId, lxMove(link.remoteId, position, listOf(id)), lxListFingerprint(link.remoteId, known))
        dao.setLinkView(playlistId, "")
    }

    suspend fun movePlaylist(id: Long, offset: Int): Boolean = db.withTransaction {
        val account = dao.account() ?: return@withTransaction false
        val links = dao.links().filter { it.serverId == account.serverId }.associateBy { it.playlistId }
        val known = playlists.allOnce().filter { links[it.id]?.remoteId?.let { remote -> remote != "default" } == true }
        val from = known.indexOfFirst { it.id == id }
        if (from < 0 || from + offset !in known.indices) return@withTransaction false
        val to = from + offset
        val ids = known.map { links.getValue(it.id).remoteId }
        val target = ids[from]
        enqueue(target, lxMove(null, to, listOf(target)), lxListFingerprint("", ids))
        val reordered = known.toMutableList().also { it.add(to, it.removeAt(from)) }
        reordered.forEachIndexed { index, row -> playlists.setSyncOrder(row.id, index + 1) }
        true
    }

    private suspend fun activeLink(id: Long): LxSyncLink? {
        val server = dao.account()?.serverId ?: return null
        return dao.link(id)?.takeIf { it.serverId == server }
    }

    private suspend fun enqueueTracks(id: String, tracks: List<Track>, prepend: Boolean) {
        val bins = buildList {
            var size = 0
            var batch = mutableListOf<JsonObject>()
            for (song in tracks.mapNotNull(::toLxTrack).distinctBy { it.string("id") }) {
                val bytes = song.toString().toByteArray(Charsets.UTF_8).size
                if (batch.isNotEmpty() && (batch.size == 100 || size + bytes > 128_000)) {
                    add(batch.toList()); size = 0; batch = mutableListOf()
                }
                batch.add(song); size += bytes
            }
            if (batch.isNotEmpty()) add(batch.toList())
        }
        val sendOrder = if (prepend) bins.asReversed() else bins
        sendOrder.forEach { enqueue(id, lxTrackAdd(id, it, prepend)) }
    }

    private suspend fun enqueue(target: String?, delta: JsonObject, expected: String? = null) {
        dao.enqueue(LxSyncOutboxRow(target = target, operation = delta.toString(), expected = expected))
    }

    private suspend fun projectWithin(snapshot: JsonObject): String? {
        val cloud = parseLxPreview(snapshot)
        cloud.writtenDataGuard?.let { return it }
        dao.setCloudNonEmpty(cloud.hasCloudContent())
        val queued = dao.outbox(513).map(::deserialize)
        // Never overwrite current local optimistic edits if too many remain to overlay in memory.
        // The worker can drain one row at a time until the projection fits.
        if (queued.size > 512) return "正在处理大量本地修改，完成后会更新歌单视图。"
        val overlay = overlayLxDeltas(snapshot, queued)
        val view = parseLxPreview(overlay)
        val account = dao.account() ?: return null
        val peerLists = view.lists.filter { it.id != "love" }
        val liveIds = peerLists.mapTo(hashSetOf()) { it.id }
        val pendingTargets = queued.mapNotNullTo(hashSetOf()) { it.target }
        val known = dao.links().filter { it.serverId == account.serverId }.associateBy { it.remoteId }.toMutableMap()
        val pendingAdds = queued.filter { it.action.string("action") == "list_music_add" }
            .groupBy { it.target }.mapValues { (_, jobs) ->
                jobs.flatMap { job ->
                    ((job.action["data"] as? JsonObject)?.get("musicInfos") as? kotlinx.serialization.json.JsonArray)
                        ?.mapNotNull { (it as? JsonObject)?.string("id") }.orEmpty()
                }.toHashSet()
            }
        for ((remoteId, link) in known.toMap()) {
            if (remoteId in liveIds) continue
            val room = playlists.getById(link.playlistId)
            if (room != null) {
                val hasUnshareableTracks = playlists.getTracksOnce(room.id).any { it.toTrackOrNull()?.wireId() == null }
                if (remoteId in pendingTargets || hasUnshareableTracks) playlists.setSyncOrder(room.id, null)
                else playlists.deletePlaylist(room.id)
            }
            // A blocked create retains its reserved ID. A deleted peer list with local edits
            // is detached immediately, so clearing the conflict cannot erase those edits.
            val waitingForCreate = queued.any { it.target == remoteId && it.action.string("action") == "list_create" }
            if (!waitingForCreate || room == null) {
                dao.removeLink(link.playlistId)
                known.remove(remoteId)
            }
        }
        var skipped = 0
        for ((position, remote) in peerLists.withIndex()) {
            val oldLink = known[remote.id]
            val oldRow = oldLink?.let { playlists.getById(it.playlistId) }
            val hash = listHash(remote, position)
            if (oldLink != null && oldRow != null && oldLink.viewHash == hash) continue
            val tracks = remote.importableTracks()
            val room = oldRow ?: run {
                if (playlists.countAllPlaylists() >= LibraryLimits.MAX_TOTAL_PLAYLISTS) {
                    skipped++; null
                } else {
                    // A prior local deletion may leave a tombstoned mapping, never reuse its Room ID.
                    if (oldLink != null) dao.removeLink(oldLink.playlistId)
                    val newRoomId = playlists.insert(PlaylistEntity(name = remote.name,
                        coverUrl = tracks.firstOrNull()?.coverUrl, syncOrder = position, syncProtected = true))
                    dao.putLink(LxSyncLink(newRoomId, remote.id, account.serverId))
                    playlists.getById(newRoomId)
                }
            } ?: continue
            val existing = playlists.getTracksOnce(room.id)
            val representedIds = tracks.mapTo(hashSetOf()) { it.id }
            val intendedAdds = pendingAdds[remote.id].orEmpty()
            val localOnly = existing.filter {
                val id = it.toTrackOrNull()?.wireId()
                id == null || (id in intendedAdds && id !in representedIds)
            }
            val slots = (LibraryLimits.MAX_TRACKS_PER_PLAYLIST - localOnly.size).coerceAtLeast(0)
            val localOnlyIds = localOnly.mapTo(hashSetOf()) { it.trackId }
            val accepted = tracks.filterNot { it.id in localOnlyIds }.take(slots)
            if (accepted.size < tracks.size) skipped++
            val rows = accepted.mapIndexed { index, track ->
                PlaylistTrackEntity(room.id, track.id, roomJson.encodeToString(track), index)
            } + localOnly.mapIndexed { index, row -> row.copy(position = accepted.size + index) }
            playlists.clearPlaylistTracks(room.id)
            rows.chunked(250).forEach { if (it.isNotEmpty()) playlists.insertTracks(it) }
            if (room.name != remote.name) playlists.rename(room.id, remote.name)
            if (room.syncOrder != position) playlists.setSyncOrder(room.id, position)
            dao.setLinkView(room.id, hash)
        }
        val love = view.lists.first { it.id == "love" }
        val favoritesHash = listHash(love, 0)
        if (favoritesHash != account.favoritesView) {
            val current = favorites.allOnce()
            val imported = love.importableTracks()
            val represented = imported.mapTo(hashSetOf()) { it.id }
            val intendedAdds = pendingAdds["love"].orEmpty()
            val unshareable = current.filter {
                val id = it.toTrackOrNull()?.wireId()
                id == null || (id in intendedAdds && id !in represented)
            }
            val unshareableIds = unshareable.mapTo(hashSetOf()) { it.trackId }
            val remoteFavorites = imported.filterNot { it.id in unshareableIds }
            val stamp = System.currentTimeMillis()
            val rows = remoteFavorites.mapIndexed { index, track ->
                FavoriteEntity(track.id, roomJson.encodeToString(track), stamp - index)
            } + unshareable.mapIndexed { index, row -> row.copy(addedAt = stamp - remoteFavorites.size - index) }
            val target = rows.mapTo(hashSetOf()) { it.trackId }
            current.map { it.trackId }.filterNot(target::contains).chunked(200).forEach {
                if (it.isNotEmpty()) favorites.deleteIds(it)
            }
            rows.chunked(250).forEach { if (it.isNotEmpty()) favorites.putAll(it) }
            dao.setFavoritesView(favoritesHash)
        }
        return if (skipped == 0) null else "部分列表超过本地显示上限，未改动服务器上的原数据。"
    }

    private fun deserialize(row: LxSyncOutboxRow) = LxQueuedDelta(
        row.sequence, row.target, Json.parseToJsonElement(row.operation) as JsonObject, row.expected
    )

    private fun newId() = "user_lxpure_" + UUID.randomUUID().toString().replace("-", "")
    private fun Track.wireId(): String? = toLxTrack(this)?.string("id")
    private fun listHash(list: LxRemoteList, index: Int): String {
        val text = list.name + "\u0000" + index + "\u0000" + lxObjects(list.tracks)
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
    }
}
