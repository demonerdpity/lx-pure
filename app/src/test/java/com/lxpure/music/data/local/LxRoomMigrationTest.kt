package com.lxpure.music.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import java.lang.reflect.Proxy
import java.sql.DriverManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LxRoomMigrationTest {
    @Test fun v2ToV3KeepsExistingPlaylistsAndCreatesDurableOutbox() {
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite::memory:").use { connection ->
            fun sql(query: String) { connection.createStatement().use { it.execute(query) } }
            sql("PRAGMA foreign_keys=ON")
            sql("CREATE TABLE playlists (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, " +
                "coverUrl TEXT, description TEXT NOT NULL, sourceUrl TEXT, createdAt INTEGER NOT NULL)")
            sql("CREATE TABLE playlist_tracks (playlistId INTEGER NOT NULL, trackId TEXT NOT NULL, " +
                "trackJson TEXT NOT NULL, position INTEGER NOT NULL, addedAt INTEGER NOT NULL, " +
                "PRIMARY KEY(playlistId,trackId), FOREIGN KEY(playlistId) REFERENCES playlists(id) ON DELETE CASCADE)")
            sql("CREATE TABLE favorites (trackId TEXT NOT NULL PRIMARY KEY, trackJson TEXT NOT NULL, addedAt INTEGER NOT NULL)")
            sql("INSERT INTO playlists (id,name,description,createdAt) VALUES (42,'已存在','保留',100)")
            sql("INSERT INTO playlist_tracks VALUES (42,'track1','{}',0,100)")
            sql("INSERT INTO favorites VALUES ('track2','{}',100)")
            val migrationDb = Proxy.newProxyInstance(SupportSQLiteDatabase::class.java.classLoader,
                arrayOf(SupportSQLiteDatabase::class.java)) { _, method, args ->
                val values = requireNotNull(args)
                check(method.name == "execSQL" && values.size == 1)
                sql(values[0] as String)
                null
            } as SupportSQLiteDatabase
            AppDatabase.MIGRATION_2_3.migrate(migrationDb)
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT name,syncOrder,syncProtected FROM playlists WHERE id=42").use { row ->
                    assertTrue(row.next())
                    assertEquals("已存在", row.getString("name"))
                    assertEquals(null, row.getObject("syncOrder"))
                    assertEquals(0, row.getInt("syncProtected"))
                }
                statement.executeQuery("SELECT trackId FROM playlist_tracks WHERE playlistId=42").use {
                    assertTrue(it.next()); assertEquals("track1", it.getString(1))
                }
                statement.executeQuery("SELECT trackId FROM favorites").use {
                    assertTrue(it.next()); assertEquals("track2", it.getString(1))
                }
                statement.executeQuery("SELECT count(*) FROM lx_sync_outbox").use {
                    assertTrue(it.next()); assertEquals(0, it.getInt(1))
                }
            }
            // A queued outbound action and its local Room edit roll back together.
            connection.autoCommit = false
            sql("UPDATE playlists SET name='待发送' WHERE id=42")
            sql("INSERT INTO lx_sync_outbox(target,operation) VALUES ('list42','gesture')")
            connection.rollback()
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT name FROM playlists WHERE id=42").use {
                    assertTrue(it.next()); assertEquals("已存在", it.getString(1))
                }
                statement.executeQuery("SELECT sequence FROM lx_sync_outbox").use { assertFalse(it.next()) }
            }
        }
    }
}
