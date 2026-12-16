package com.lxpure.music.core.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class LxSyncDeviceStore(context: Context) {
    // Do not auto-enable syncing when upgrading a build whose pairing was read/copy only.
    private val file = AtomicFile(File(context.noBackupFilesDir, "lx_sync_auto_device.v1"))

    suspend fun load(): LxSyncDevice? = withContext(Dispatchers.IO) {
        if (!file.baseFile.exists()) return@withContext null
        // Keep the secret device-bound and outside Android's backups.
        runCatching {
            val bytes = file.readFully()
            require(bytes.size in 29..8192)
            val key = keystore().getKey(KEY_ALIAS, null) as? SecretKey ?: return@runCatching null
            val aes = Cipher.getInstance(TRANSFORM)
            aes.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
            val info = Json.parseToJsonElement(aes.doFinal(bytes, 12, bytes.size - 12).toString(Charsets.UTF_8)) as JsonObject
            LxSyncDevice(
                address = info.string("address") ?: return@runCatching null,
                serverId = info.string("serverId") ?: return@runCatching null,
                clientId = info.string("clientId") ?: return@runCatching null,
                secret = info.string("secret") ?: return@runCatching null,
                serverName = info.string("serverName").orEmpty()
            )
        }.getOrNull()
    }

    suspend fun save(info: LxSyncDevice) = withContext(Dispatchers.IO) {
        val store = keystore()
        val key = store.getKey(KEY_ALIAS, null) as? SecretKey ?: KeyGenerator.getInstance("AES", STORE).apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }.generateKey()
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == 12)
        val encoded = buildJsonObject {
            put("address", info.address)
            put("serverId", info.serverId)
            put("clientId", info.clientId)
            put("secret", info.secret)
            put("serverName", info.serverName)
        }.toString().toByteArray(Charsets.UTF_8)
        val payload = cipher.iv + cipher.doFinal(encoded)
        val output = file.startWrite()
        try {
            output.write(payload)
            file.finishWrite(output)
        } catch (problem: Exception) {
            file.failWrite(output)
            throw problem
        }
    }

    suspend fun forget() = withContext(Dispatchers.IO) {
        file.delete()
        keystore().deleteEntry(KEY_ALIAS)
    }

    companion object {
        private const val STORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "lx-pure-auto-sync-device-v1"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private fun keystore() = KeyStore.getInstance(STORE).apply { load(null) }
    }
}
