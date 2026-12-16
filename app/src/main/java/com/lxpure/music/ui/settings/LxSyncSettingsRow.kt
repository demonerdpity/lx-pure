package com.lxpure.music.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lxpure.music.BuildConfig
import com.lxpure.music.core.sync.LxAddBatch
import com.lxpure.music.core.sync.LxListPreview
import com.lxpure.music.core.sync.LxRemoteList
import com.lxpure.music.core.sync.LxSyncClient
import com.lxpure.music.core.sync.LxSyncDevice
import com.lxpure.music.core.sync.LxSyncDeviceStore
import com.lxpure.music.core.sync.LxSyncException
import com.lxpure.music.core.sync.parseLxPreview
import com.lxpure.music.core.sync.planLxAdd
import com.lxpure.music.core.sync.string
import com.lxpure.music.data.repository.CreatePlaylistResult
import com.lxpure.music.data.repository.LibraryRepository
import com.lxpure.music.domain.model.Track
import com.lxpure.music.ui.theme.LocalLxColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
internal fun LxSyncSettingsRow(repository: LibraryRepository, favorites: List<Track>) {
    val colors = LocalLxColors.current
    var opened by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable { opened = true }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("洛雪同步服务", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
            Text(
                "兼容洛雪同步方案，可连接现有服务器预览歌单。",
                style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary
            )
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = colors.textTertiary)
    }
    if (opened) LxSyncDialog(repository, favorites) { opened = false }
}

@Composable
private fun LxSyncDialog(repository: LibraryRepository, favorites: List<Track>, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { LxSyncDeviceStore(context) }
    val client = remember { LxSyncClient(allowInsecureLoopbackForTests = BuildConfig.LX_SYNC_ALLOW_LOOPBACK) }
    val scope = rememberCoroutineScope()
    var device by remember { mutableStateOf<LxSyncDevice?>(null) }
    var address by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var uploadEnabled by remember { mutableStateOf(false) }
    val localPlaylists by repository.userPlaylists.collectAsState(initial = emptyList())
    var sourceLocalIndex by remember { mutableStateOf(0) }
    var preview by remember { mutableStateOf<LxListPreview?>(null) }
    var selectedId by remember { mutableStateOf("love") }
    var notice by remember { mutableStateOf<String?>(null) }
    var pendingUpload by remember { mutableStateOf<LxAddBatch?>(null) }
    var pendingCopy by remember { mutableStateOf<LxRemoteList?>(null) }

    LaunchedEffect(store) {
        device = store.load()
        address = device?.address.orEmpty()
        loaded = true
    }

    fun launchWork(label: String, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        notice = label
        scope.launch {
            try {
                block()
            } catch (_: TimeoutCancellationException) {
                notice = "操作超时。若刚尝试上传，请重新读取后核对，不要重复提交。"
            } catch (error: CancellationException) {
                throw error
            } catch (error: LxSyncException) {
                notice = error.message
            } catch (_: Exception) {
                notice = "操作未完成，请检查网络和设置。若刚尝试上传，请重新读取后核对。"
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("洛雪同步") },
        text = {
            Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("兼容洛雪同步服务 v2 的歌单协议。先只读，服务器上的音乐和你的本地歌单不会被覆盖。")
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it; preview = null; uploadEnabled = false },
                    label = { Text("服务器 HTTPS 地址") },
                    enabled = loaded && !busy,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it; preview = null; uploadEnabled = false },
                    label = { Text(if (device?.address == address) "连接码（已配对可留空）" else "连接码") },
                    enabled = loaded && !busy,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(enabled = loaded && !busy && address.isNotBlank(), onClick = {
                    val entered = code
                    code = ""
                    uploadEnabled = false
                    preview = null
                    launchWork("正在连接并读取服务器歌单…") {
                        val paired = client.pair(address, entered, device)
                        val read = client.open(paired).use { parseLxPreview(it.snapshot) }
                        device = paired
                        address = paired.address
                        preview = read
                        selectedId = read.lists.firstOrNull { it.id == selectedId }?.id ?: "love"
                        val stored = runCatching { store.save(paired) }
                        stored.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                        notice = if (stored.isSuccess) "已读取 ${read.lists.size} 个列表，未修改服务器歌单。"
                            else "已读取服务器歌单，但无法安全保存设备密钥。只在本次打开期间有效。"
                    }
                }) { Text("读取服务器歌单") }
                notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                preview?.let { read ->
                    HorizontalDivider()
                    read.writtenDataGuard?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    val position = read.lists.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
                    val list = read.lists[position]
                    Text("${list.name}（${list.tracks.size} 首）", style = MaterialTheme.typography.titleSmall)
                    if (read.lists.size > 1) {
                        Row {
                            TextButton(enabled = !busy && position > 0, onClick = { selectedId = read.lists[position - 1].id }) {
                                Text("上一歌单")
                            }
                            TextButton(enabled = !busy && position < read.lists.lastIndex, onClick = { selectedId = read.lists[position + 1].id }) {
                                Text("下一歌单")
                            }
                        }
                    }
                    list.tracks.take(12).forEach { song ->
                        Text(song.string("name").orEmpty().take(100).ifBlank { "未命名歌曲" },
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (list.tracks.size > 12) Text("这里只显示前 12 首。", style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy && list.tracks.isNotEmpty() &&
                        list.tracks.size <= LibraryRepository.MAX_TRACKS_PER_PLAYLIST, onClick = { pendingCopy = list }) {
                        Text("复制为新的本地歌单")
                    }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("允许手动上传", Modifier.weight(1f))
                        Switch(checked = uploadEnabled, enabled = !busy && read.writtenDataGuard == null,
                            onCheckedChange = { uploadEnabled = it })
                    }
                    Text("上传只追加兼容歌曲，不覆盖现有数据，也不向服务器同步删除或排序。")
                    if (uploadEnabled) {
                        val sourceIndex = sourceLocalIndex.coerceIn(0, localPlaylists.size)
                        val sourceLocal = localPlaylists.getOrNull(sourceIndex - 1)
                        Text("本地来源：${sourceLocal?.name ?: "我的收藏"}")
                        if (localPlaylists.isNotEmpty()) {
                            Row {
                                TextButton(enabled = !busy && sourceIndex > 0,
                                    onClick = { sourceLocalIndex = sourceIndex - 1 }) { Text("上一来源") }
                                TextButton(enabled = !busy && sourceIndex < localPlaylists.size,
                                    onClick = { sourceLocalIndex = sourceIndex + 1 }) { Text("下一来源") }
                            }
                        }
                        Button(enabled = !busy && (sourceLocal != null || favorites.isNotEmpty()), onClick = {
                            launchWork("正在准备追加清单…") {
                                val tracks = sourceLocal?.let { repository.observePlaylistTracks(it.id).first() } ?: favorites
                                val batch = planLxAdd(read, list.id, tracks)
                                if (batch.items.isEmpty()) notice = "没有可追加的歌曲（已跳过重复或不兼容歌曲）。"
                                else {
                                    pendingUpload = batch
                                    notice = "追加清单已准备好，确认前不会上传。"
                                }
                            }
                        }) { Text("预览追加本地歌曲") }
                    }
                }
                if (device != null) {
                    TextButton(enabled = !busy, onClick = {
                        launchWork("正在清除本机配对信息…") {
                            store.forget()
                            device = null
                            preview = null
                            uploadEnabled = false
                            notice = "已清除本机配对信息；服务器数据没有改动。"
                        }
                    }) { Text("忘记本机配对") }
                }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("关闭") } }
    )

    pendingCopy?.let { list ->
        AlertDialog(
            onDismissRequest = { pendingCopy = null },
            title = { Text("复制为新的本地歌单？") },
            text = { Text("会创建「洛雪 · ${list.name}」，保留可导入歌曲的顺序。文件路径和不支持的音源不会导入。") },
            dismissButton = { TextButton(onClick = { pendingCopy = null }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    pendingCopy = null
                    launchWork("正在复制歌单…") {
                        val tracks = list.importableTracks()
                        if (tracks.isEmpty()) throw LxSyncException("这个列表没有可导入的歌曲。")
                        when (val result = repository.createPlaylist("洛雪 · ${list.name}", tracks = tracks)) {
                            is CreatePlaylistResult.Created ->
                                notice = "已创建本地歌单，导入 ${result.addedTrackCount} 首，跳过 ${list.tracks.size - result.addedTrackCount} 首。"
                            is CreatePlaylistResult.LimitReached -> notice = "本地歌单已达 ${result.maxAllowed} 个，未导入。"
                        }
                    }
                }) { Text("创建副本") }
            }
        )
    }

    pendingUpload?.let { batch ->
        val target = preview?.lists?.firstOrNull { it.id == batch.listId }
        AlertDialog(
            onDismissRequest = { pendingUpload = null },
            title = { Text("确认追加到服务器？") },
            text = { Text("向「${target?.name.orEmpty()}」追加 ${batch.items.size} 首歌曲，跳过 ${batch.skipped} 首。不会删除或覆盖歌曲。") },
            dismissButton = { TextButton(onClick = { pendingUpload = null }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    pendingUpload = null
                    val currentDevice = device ?: return@TextButton
                    val expected = preview?.raw ?: return@TextButton
                    launchWork("正在核对服务器快照…") {
                        client.open(currentDevice).use { connection ->
                            val current = parseLxPreview(connection.snapshot)
                            if (current.raw != expected || connection.needsRefresh) {
                                preview = current
                                uploadEnabled = false
                                notice = "服务器歌单已变化。本次没有上传，请重新检查后确认。"
                                return@launchWork
                            }
                            current.writtenDataGuard?.let { throw LxSyncException(it) }
                            connection.addOnly(batch.listId, batch.items)
                        }
                        // Don't let a stale preview be reused for a second write.
                        preview = null
                        uploadEnabled = false
                        val updated = client.open(currentDevice).use { parseLxPreview(it.snapshot) }
                        preview = updated
                        val actual = updated.lists.firstOrNull { it.id == batch.listId }?.tracks
                            .orEmpty().mapNotNull { it.string("id") }.toSet()
                        val requested = batch.items.mapNotNull { (it as? kotlinx.serialization.json.JsonObject)?.string("id") }
                        notice = if (requested.all(actual::contains)) "已确认服务器歌单包含这 ${requested.size} 首歌曲。"
                            else "服务器结果和预期不一致，请先核对，不要重复上传。"
                    }
                }) { Text("追加") }
            }
        )
    }
}
