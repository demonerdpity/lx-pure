package com.lxpure.music.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "lx_sync_account")
data class LxSyncAccount(
    @PrimaryKey val slot: Int = 1,
    val serverId: String,
    val favoritesView: String = "",
    val observedNonEmptyCloud: Boolean = false
)

@Entity(tableName = "lx_sync_links", indices = [Index(value = ["remoteId"], unique = true)])
data class LxSyncLink(
    @PrimaryKey val playlistId: Long,
    val remoteId: String,
    val serverId: String,
    val viewHash: String = ""
)

@Entity(tableName = "lx_sync_outbox")
data class LxSyncOutboxRow(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val target: String?,
    val operation: String,
    val expected: String?
)

@Dao
interface LxSyncDao {
    @Query("SELECT * FROM lx_sync_account WHERE slot = 1")
    suspend fun account(): LxSyncAccount?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAccount(account: LxSyncAccount)

    @Query("UPDATE lx_sync_account SET favoritesView = :hash WHERE slot = 1")
    suspend fun setFavoritesView(hash: String)

    @Query("UPDATE lx_sync_account SET observedNonEmptyCloud = :nonEmpty WHERE slot = 1")
    suspend fun setCloudNonEmpty(nonEmpty: Boolean)

    @Query("DELETE FROM lx_sync_account")
    suspend fun clearAccount()

    @Query("SELECT * FROM lx_sync_links ORDER BY playlistId")
    suspend fun links(): List<LxSyncLink>

    @Query("SELECT * FROM lx_sync_links WHERE playlistId = :playlistId")
    suspend fun link(playlistId: Long): LxSyncLink?

    @Query("SELECT * FROM lx_sync_links WHERE remoteId = :remoteId")
    suspend fun remoteLink(remoteId: String): LxSyncLink?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun putLink(link: LxSyncLink)

    @Query("UPDATE lx_sync_links SET viewHash = :hash WHERE playlistId = :playlistId")
    suspend fun setLinkView(playlistId: Long, hash: String)

    @Query("DELETE FROM lx_sync_links WHERE playlistId = :playlistId")
    suspend fun removeLink(playlistId: Long)

    @Query("DELETE FROM lx_sync_links")
    suspend fun clearLinks()

    @Query("SELECT * FROM lx_sync_outbox ORDER BY sequence LIMIT :limit")
    suspend fun outbox(limit: Int = 8192): List<LxSyncOutboxRow>

    @Query("SELECT * FROM lx_sync_outbox ORDER BY sequence LIMIT 1")
    suspend fun firstPending(): LxSyncOutboxRow?

    @Query("SELECT COUNT(*) FROM lx_sync_outbox")
    fun observePendingCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun enqueue(row: LxSyncOutboxRow)

    @Query("DELETE FROM lx_sync_outbox WHERE sequence = :sequence")
    suspend fun complete(sequence: Long)

    @Query("DELETE FROM lx_sync_outbox")
    suspend fun clearOutbox()
}
