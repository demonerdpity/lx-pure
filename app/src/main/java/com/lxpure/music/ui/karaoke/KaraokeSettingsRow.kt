package com.lxpure.music.ui.karaoke

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.lxpure.music.core.karaoke.KaraokeLocalStore
import com.lxpure.music.core.karaoke.KaraokeServerClient
import com.lxpure.music.core.karaoke.KaraokeServerConfig
import com.lxpure.music.ui.theme.LocalLxColors
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
fun KaraokeSettingsRow(karaokeStore: KaraokeLocalStore) {
    val lxColors = LocalLxColors.current
    val scope = rememberCoroutineScope()
    val client = remember { KaraokeServerClient() }

    var savedConfig by remember(karaokeStore) { mutableStateOf(karaokeStore.loadConfig()) }
    var dialogOpen by remember { mutableStateOf(false) }

    val subtitle = if (savedConfig.isConfigured) {
        "已配置 · ${extractHost(savedConfig.serverUrl)}"
    } else {
        "未配置（当前使用本地离线消音模式）"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                savedConfig = karaokeStore.loadConfig()
                dialogOpen = true
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = "K 歌云端服务（可选）",
                style = MaterialTheme.typography.titleMedium,
                color = lxColors.textPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (savedConfig.isConfigured) lxColors.success else lxColors.textSecondary,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = lxColors.textTertiary,
        )
    }

    if (!dialogOpen) return

    var serverUrl by remember(dialogOpen) { mutableStateOf(savedConfig.serverUrl) }
    var apiToken by remember(dialogOpen) { mutableStateOf(savedConfig.apiToken) }
    var showToken by remember(dialogOpen) { mutableStateOf(false) }
    var testing by remember(dialogOpen) { mutableStateOf(false) }
    var testStatus by remember(dialogOpen) { mutableStateOf<Pair<Boolean, String>?>(null) }
    var cacheMessage by remember(dialogOpen) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!testing) dialogOpen = false },
        title = { Text("K 歌云端服务") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "配置自建 K 歌后端后，可使用云端 AI 人声分离伴奏并跨端同步成绩与设备延迟；未配置或网络不可用时自动使用本地离线消音模式。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = lxColors.textSecondary,
                )

                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = {
                        serverUrl = it
                        testStatus = null
                    },
                    singleLine = true,
                    label = { Text("服务器地址") },
                    placeholder = { Text("https://karaoke.example.com") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = apiToken,
                    onValueChange = {
                        apiToken = it
                        testStatus = null
                    },
                    singleLine = true,
                    label = { Text("API Token") },
                    visualTransformation = if (showToken) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(
                                imageVector = if (showToken) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = if (showToken) "隐藏 Token" else "显示 Token",
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            val draft = KaraokeServerConfig(
                                serverUrl = serverUrl.trim(),
                                apiToken = apiToken.trim(),
                            )
                            if (!draft.isConfigured) {
                                testStatus = false to "请先填写服务器地址与 API Token"
                                return@OutlinedButton
                            }
                            testing = true
                            testStatus = null
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    client.testHealth(draft)
                                }
                                testing = false
                                testStatus = result.fold(
                                    onSuccess = { health ->
                                        val version = health.version.ifBlank { "未知" }
                                        val model = health.model.ifBlank { "默认" }
                                        val cache = if (health.maxCacheBytes > 0L) {
                                            "${formatCacheBytes(health.cacheUsedBytes)} / ${formatCacheBytes(health.maxCacheBytes)}"
                                        } else {
                                            formatCacheBytes(health.cacheUsedBytes)
                                        }
                                        true to "连接成功 · 版本 $version · 模型 $model · 缓存 $cache"
                                    },
                                    onFailure = { err ->
                                        false to "连接失败：${err.message ?: "无法连接到服务器"}"
                                    },
                                )
                            }
                        },
                        enabled = !testing,
                    ) {
                        if (testing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("测试中…")
                        } else {
                            Text("测试连接")
                        }
                    }

                    TextButton(
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    karaokeStore.clearStemsCache()
                                }
                                cacheMessage = "已清除本地伴奏缓存"
                            }
                        },
                        enabled = !testing,
                    ) {
                        Text("清除本地伴奏缓存")
                    }
                }

                testStatus?.let { (ok, msg) ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (ok) lxColors.success else lxColors.danger,
                    )
                }

                cacheMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = lxColors.accent,
                    )
                }

                HorizontalDivider(color = lxColors.hairline)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            val cleared = KaraokeServerConfig()
                            karaokeStore.saveConfig(cleared)
                            savedConfig = cleared
                            serverUrl = ""
                            apiToken = ""
                            testStatus = null
                            dialogOpen = false
                        },
                        enabled = !testing && (savedConfig.isConfigured || serverUrl.isNotBlank() || apiToken.isNotBlank()),
                    ) {
                        Text("清除配置", color = lxColors.danger)
                    }
                    Spacer(Modifier.height(1.dp))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val updated = KaraokeServerConfig(
                        serverUrl = serverUrl.trim(),
                        apiToken = apiToken.trim(),
                    )
                    karaokeStore.saveConfig(updated)
                    savedConfig = updated
                    dialogOpen = false
                },
                enabled = !testing,
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(
                onClick = { dialogOpen = false },
                enabled = !testing,
            ) {
                Text("取消")
            }
        },
    )
}

private fun extractHost(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    val parsed = trimmed.toHttpUrlOrNull()
    if (parsed != null) {
        val defaultPort = (parsed.scheme == "http" && parsed.port == 80) ||
            (parsed.scheme == "https" && parsed.port == 443)
        return if (defaultPort) parsed.host else "${parsed.host}:${parsed.port}"
    }
    return trimmed.removePrefix("https://").removePrefix("http://").substringBefore('/')
}

private fun formatCacheBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.US, "%.2f GB", mb / 1024.0)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}
