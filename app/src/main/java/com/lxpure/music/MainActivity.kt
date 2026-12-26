package com.lxpure.music

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowInsetsControllerCompat
import com.lxpure.music.core.karaoke.KaraokePrepJobState
import com.lxpure.music.core.karaoke.KaraokeQueueItemStatus
import com.lxpure.music.core.karaoke.PrepBackend
import com.lxpure.music.core.karaoke.karaokeSongKey
import com.lxpure.music.core.update.AppUpdateState
import com.lxpure.music.data.repository.CreatePlaylistResult
import com.lxpure.music.data.repository.LibraryRepository
import com.lxpure.music.domain.model.AppSettings
import com.lxpure.music.domain.model.ArtistParser
import com.lxpure.music.domain.model.AudioQuality
import com.lxpure.music.domain.model.DownloadRecord
import com.lxpure.music.domain.model.DownloadStatus
import com.lxpure.music.domain.model.LeaderboardItem
import com.lxpure.music.domain.model.MusicSource
import com.lxpure.music.domain.model.OnlinePlaylist
import com.lxpure.music.domain.model.ParsedLyrics
import com.lxpure.music.domain.model.PlaybackQueueSource
import com.lxpure.music.domain.model.QueueSourceType
import com.lxpure.music.domain.model.Track
import com.lxpure.music.domain.model.UserApiRuntimeStatus
import com.lxpure.music.domain.model.UserPlaylist
import com.lxpure.music.ui.components.AddToPlaylistSheet
import com.lxpure.music.ui.components.AppUpdateDialog
import com.lxpure.music.ui.components.DownloadQualitySheet
import com.lxpure.music.ui.components.FloatingMiniPlayer
import com.lxpure.music.ui.components.LocalDownloadedQualities
import com.lxpure.music.ui.components.TrackActionSheet
import com.lxpure.music.ui.discover.DiscoverScreen
import com.lxpure.music.ui.discover.DiscoverSessionState
import com.lxpure.music.ui.discover.OnlinePlaylistDetailScreen
import com.lxpure.music.ui.discover.normalizeDiscoverSource
import com.lxpure.music.ui.karaoke.MobileKaraokePlaylistScreen
import com.lxpure.music.ui.karaoke.MobileKaraokeScreen
import com.lxpure.music.ui.library.CollectionDetailScreen
import com.lxpure.music.ui.library.DownloadsDetailScreen
import com.lxpure.music.ui.library.LibraryCollectionType
import com.lxpure.music.ui.library.LibraryScreen
import com.lxpure.music.ui.player.FullPlayerScreen
import com.lxpure.music.ui.player.QueueBottomSheet
import com.lxpure.music.ui.search.PendingSearchRequest
import com.lxpure.music.ui.search.SearchScreen
import com.lxpure.music.ui.settings.SettingsScreen
import com.lxpure.music.ui.settings.SourceManagerScreen
import com.lxpure.music.ui.theme.FluidAmbientBackground
import com.lxpure.music.ui.theme.LocalLxColors
import com.lxpure.music.ui.theme.LxPureTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import kotlin.math.roundToInt

private enum class BottomTab(val label: String, val icon: ImageVector) {
    LIBRARY("音乐库", Icons.Rounded.LibraryMusic),
    DISCOVER("发现", Icons.Rounded.Explore),
    SEARCH("搜索", Icons.Rounded.Search)
}

private sealed interface SubRoute {
    data class Collection(val type: LibraryCollectionType) : SubRoute
    data class UserPlaylistDetail(val playlistId: Long) : SubRoute
    data class OnlinePlaylistDetail(val playlist: OnlinePlaylist) : SubRoute
    data class LeaderboardDetail(val board: LeaderboardItem) : SubRoute
    data class AlbumDetail(val track: Track) : SubRoute
    data object KaraokePlaylist : SubRoute
    data object Settings : SubRoute
    data object SourceManager : SubRoute
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )

        val container = (application as LxPureApp).container
        container.playerController.markUiLaunchedForAutoPlay()
        setContent {
            LxPureRoot(container)
        }
    }

    override fun onStart() {
        super.onStart()
        (application as LxPureApp).container.lxAutoSync.foreground(true)
    }

    override fun onPause() {
        super.onPause()
        (application as? LxPureApp)?.container?.playerController?.persistSnapshotAsync()
    }

    override fun onStop() {
        super.onStop()
        (application as? LxPureApp)?.container?.let {
            it.lxAutoSync.foreground(false)
            it.playerController.persistSnapshotNow()
        }
    }
}

@Composable
private fun LxPureRoot(container: AppContainer) {
    val context = LocalContext.current
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by container.settingsDataStore.settings.collectAsState(initial = AppSettings())
    val playerState by container.playerController.state.collectAsState()
    val sources by container.userApiManager.sources.collectAsState()
    val favorites by container.libraryRepository.favorites.collectAsState(initial = emptyList())
    val favoriteIds by container.libraryRepository.favoriteIds.collectAsState(initial = emptySet())
    val recentHistory by container.libraryRepository.recentHistory.collectAsState(initial = emptyList())
    val playlists by container.libraryRepository.userPlaylists.collectAsState(initial = emptyList())
    val downloads by container.libraryRepository.downloads.collectAsState(initial = emptyList())
    val searchHistory by container.libraryRepository.searchHistory.collectAsState(initial = emptyList())
    val localTracks by container.localMusicScanner.localTracks.collectAsState()
    val isScanningLocal by container.localMusicScanner.isScanning.collectAsState()
    val updateState by container.appUpdateManager.state.collectAsState()
    val karaokePrep by container.karaokePrepManager.activeJob.collectAsState()
    val karaokePlaylist by container.karaokePrepManager.playlistItems.collectAsState()
    val karaokeQueueStatuses by container.karaokePrepManager.queueStatuses.collectAsState()
    val latestSettings = rememberUpdatedState(settings)
    val latestDownloads = rememberUpdatedState(downloads)
    val resolveKaraokeAudio: suspend (Track) -> File? = { track ->
        resolveTrackAudioFileForKaraoke(
            context = context,
            container = container,
            track = track,
            preferredQuality = latestSettings.value.preferredQuality,
            downloadedRecords = latestDownloads.value.associateBy { it.trackId }
        )
    }

    var activeTab by remember { mutableStateOf(BottomTab.LIBRARY) }
    var discoverSource by rememberSaveable { mutableStateOf(MusicSource.WY) }
    var discoverSession by remember {
        mutableStateOf(DiscoverSessionState(selectedSource = normalizeDiscoverSource(discoverSource)))
    }
    val backStack = remember { mutableStateListOf<SubRoute>() }
    var isPlayerExpanded by remember { mutableStateOf(false) }
    var karaokeTrack by remember { mutableStateOf<Track?>(null) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var actionSheetTrack by remember { mutableStateOf<Track?>(null) }
    var addToPlaylistTrack by remember { mutableStateOf<Track?>(null) }
    var isImportingPlaylist by remember { mutableStateOf(false) }
    var downloadedBytes by remember { mutableStateOf(0L) }
    var cacheBytes by remember { mutableStateOf(0L) }
    var pendingInstallApkFile by remember { mutableStateOf<File?>(null) }
    var autoLaunchedApkPath by remember { mutableStateOf<String?>(null) }
    var pendingSearchRequest by remember { mutableStateOf<PendingSearchRequest?>(null) }
    var searchRequestSeq by remember { mutableLongStateOf(0L) }
    var showKaraokeConfigRequiredDialog by remember { mutableStateOf(false) }
    var karaokeChoiceRequest by remember { mutableStateOf<KaraokeChoiceRequest?>(null) }

    val hasReadySource = remember(sources) {
        sources.any { it.enabled && it.status == UserApiRuntimeStatus.READY }
    }

    fun showToast(msg: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    fun executeKaraokeChoice(request: KaraokeChoiceRequest, backend: PrepBackend) {
        val manager = container.karaokePrepManager
        when (request.action) {
            KaraokeChoiceAction.PREPARE_TRACK -> request.track?.let { track ->
                manager.startOrReuse(track, backend = backend) { resolveKaraokeAudio(track) }
                showToast("正在后台按「${backend.label}」准备《${track.title}》K 歌伴奏")
            }
            KaraokeChoiceAction.ENQUEUE_TRACK -> request.track?.let { track ->
                manager.addToKaraokePlaylist(track, backend, resolveKaraokeAudio)
                showToast("已按「${backend.label}」加入卡拉OK歌单并排队解析《${track.title}》")
            }
            KaraokeChoiceAction.RETRY_UNREADY -> {
                manager.retryUnreadyInPlaylist(resolveKaraokeAudio, backend)
                showToast("正在按「${backend.label}」重新排队解析未就绪歌曲…")
            }
        }
    }

    var pendingDownloadTracks by remember { mutableStateOf<List<Track>?>(null) }

    fun executeDownloadWithQuality(tracks: List<Track>, quality: AudioQuality) {
        val valid = tracks.filter { !it.isLocal }.distinctBy(Track::id)
        if (valid.isEmpty()) {
            showToast("本地音乐无需下载")
            return
        }
        if (valid.size == 1) {
            val track = valid.first()
            val existing = downloads.firstOrNull { it.trackId == track.id }
            when (existing?.status) {
                DownloadStatus.COMPLETED -> {
                    scope.launch {
                        val validLocal = container.downloadManager.getLocalCachedPath(track.id)
                        if (validLocal != null && existing.quality.priority >= quality.priority) {
                            showToast("《${track.title}》已离线保存 (${existing.quality.downloadedLabel})")
                        } else {
                            showToast("开始下载《${track.title}》(${quality.downloadedLabel}，缺音质自动降级)…")
                            container.downloadManager.enqueueDownload(track, quality) { msg ->
                                showToast(msg)
                            }
                        }
                    }
                    return
                }
                DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
                    showToast("《${track.title}》正在后台下载中")
                    return
                }
                else -> Unit
            }
            showToast("开始下载《${track.title}》(${quality.downloadedLabel}，缺音质自动降级)…")
            container.downloadManager.enqueueDownload(track, quality) { msg ->
                showToast(msg)
            }
        } else {
            container.downloadManager.enqueueBatchDownload(valid, quality) { queued, skipped ->
                val msg = buildString {
                    if (queued > 0) append("已加入 $queued 首下载队列（目标 ${quality.downloadedLabel}，缺音质自动降级）")
                    else append("所选歌曲均已下载同等或更高音质")
                    if (queued > 0 && skipped > 0) append("，跳过 $skipped 首")
                }
                showToast(msg)
            }
        }
    }

    fun requestDownloadTracks(tracks: List<Track>) {
        val valid = tracks.filter { !it.isLocal }.distinctBy(Track::id)
        if (valid.isEmpty()) {
            showToast("所选曲目均为本地音频，无需下载")
            return
        }
        pendingDownloadTracks = valid
    }

    fun triggerTrackDownload(track: Track) {
        if (track.isLocal) {
            showToast("本地音乐无需下载")
            return
        }
        pendingDownloadTracks = listOf(track)
    }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scope.launch {
                val found = container.localMusicScanner.scan()
                showToast("扫描完成，找到 ${found.size} 首本地音频")
            }
        } else {
            showToast("需要音频读取权限以扫描本地音乐")
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Notification permission optional */ }

    fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            showToast("无法打开浏览器链接")
        }
    }

    fun launchApkInstall(apkFile: File) {
        container.playerController.persistSnapshotNow()
        runCatching {
            context.startActivity(container.appUpdateManager.buildInstallIntent(apkFile))
        }.onFailure { err ->
            showToast("无法调起系统安装器：${err.message ?: "请通过浏览器下载安装"}")
        }
    }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val pendingFile = pendingInstallApkFile
        pendingInstallApkFile = null
        if (pendingFile != null && pendingFile.exists()) {
            if (container.appUpdateManager.canRequestPackageInstalls()) {
                launchApkInstall(pendingFile)
            } else {
                showToast("未授予安装权限，请允许「安装未知应用」后点击立即安装")
            }
        }
    }

    fun requestApkInstall(apkFile: File) {
        if (!apkFile.exists()) {
            showToast("安装包不存在，请重新下载")
            return
        }
        if (container.appUpdateManager.canRequestPackageInstalls()) {
            launchApkInstall(apkFile)
        } else {
            pendingInstallApkFile = apkFile
            showToast("请先开启「允许安装未知应用」，返回后自动继续安装")
            runCatching {
                unknownSourcesLauncher.launch(container.appUpdateManager.buildUnknownSourcesSettingsIntent())
            }.onFailure {
                pendingInstallApkFile = null
                showToast("无法打开安装权限设置，请在系统设置中开启允许安装未知应用")
            }
        }
    }

    fun popBackStack() {
        if (backStack.isNotEmpty()) {
            backStack.removeAt(backStack.lastIndex)
        }
    }

    fun navigateToQueueSource(source: PlaybackQueueSource) {
        isPlayerExpanded = false
        val target: SubRoute? = when (source.type) {
            QueueSourceType.FAVORITES -> SubRoute.Collection(LibraryCollectionType.FAVORITES)
            QueueSourceType.LOCAL -> SubRoute.Collection(LibraryCollectionType.LOCAL)
            QueueSourceType.DOWNLOADS -> SubRoute.Collection(LibraryCollectionType.DOWNLOADS)
            QueueSourceType.HISTORY -> SubRoute.Collection(LibraryCollectionType.HISTORY)
            QueueSourceType.USER_PLAYLIST -> {
                val matched = playlists.firstOrNull { it.id == source.userPlaylistId }
                matched?.let { SubRoute.UserPlaylistDetail(it.id) }
            }
            QueueSourceType.ONLINE_PLAYLIST -> source.onlinePlaylist?.let { SubRoute.OnlinePlaylistDetail(it) }
            QueueSourceType.LEADERBOARD -> source.leaderboard?.let { SubRoute.LeaderboardDetail(it) }
            else -> null
        }
        if (target != null) {
            if (backStack.lastOrNull() != target) {
                backStack.add(target)
            }
        } else {
            showToast("未找到原歌单，当前队列曲目仍可继续播放")
        }
    }

    fun navigateToArtistSearch(artistName: String) {
        val trimmed = artistName.trim()
        if (trimmed.isEmpty() || ArtistParser.isUnknownPlaceholder(trimmed)) return
        isPlayerExpanded = false
        showQueueSheet = false
        actionSheetTrack = null
        addToPlaylistTrack = null
        backStack.clear()
        activeTab = BottomTab.SEARCH
        val nextId = ++searchRequestSeq
        pendingSearchRequest = PendingSearchRequest(id = nextId, query = trimmed)
    }

    fun navigateToAlbumDetail(track: Track) {
        isPlayerExpanded = false
        showQueueSheet = false
        actionSheetTrack = null
        addToPlaylistTrack = null
        val target = SubRoute.AlbumDetail(track)
        if (backStack.lastOrNull() != target) {
            backStack.add(target)
        }
    }

    fun triggerLocalScan() {
        val granted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            scope.launch {
                val found = container.localMusicScanner.scan()
                showToast("扫描完成，找到 ${found.size} 首本地音频")
            }
        } else {
            audioPermissionLauncher.launch(audioPermission)
        }
    }

    // Immediate GitHub version check + initial passive local scan + Android 13 notification permission
    LaunchedEffect(Unit) {
        container.appUpdateManager.checkOnStartupOnce()
        if (ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED) {
            container.localMusicScanner.scan()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        container.karaokePrepManager.loadAndSyncPlaylist(resolveKaraokeAudio)
    }

    LaunchedEffect(Unit) {
        container.appUpdateManager.messages.collect { msg ->
            showToast(msg)
        }
    }

    LaunchedEffect(updateState) {
        val ready = updateState as? AppUpdateState.ReadyToInstall
        if (ready != null && autoLaunchedApkPath != ready.apkFile.absolutePath) {
            autoLaunchedApkPath = ready.apkFile.absolutePath
            requestApkInstall(ready.apkFile)
        } else if (updateState is AppUpdateState.Idle) {
            autoLaunchedApkPath = null
        }
    }

    // Refresh offline storage bytes only when Settings is visible or completed downloads change
    val downloadStatsKey = remember(downloads) {
        val completed = downloads.filter { it.status == DownloadStatus.COMPLETED }
        completed.size to completed.sumOf { it.totalBytes }
    }
    val isSettingsVisible = backStack.lastOrNull() == SubRoute.Settings
    LaunchedEffect(downloadStatsKey, isSettingsVisible) {
        if (!isSettingsVisible) return@LaunchedEffect
        val diskBytes = container.downloadManager.calculateDownloadedBytes()
        val dbBytes = downloads
            .filter { it.status == DownloadStatus.COMPLETED }
            .sumOf { it.totalBytes }
        downloadedBytes = maxOf(diskBytes, dbBytes)
        cacheBytes = container.mediaCacheManager.calculateTotalCacheBytes()
    }

    // Collect player events (errors, source switches, cold-start source onboarding shortcut)
    LaunchedEffect(Unit) {
        container.playerController.events.collect { event ->
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = event.message,
                actionLabel = event.actionLabel,
                duration = if (event.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && event.openSourceManager) {
                isPlayerExpanded = false
                backStack.add(SubRoute.SourceManager)
            }
        }
    }

    // Predictive Back navigation: Player Sheet -> SubRoute -> Library Tab
    BackHandler(enabled = isPlayerExpanded || backStack.isNotEmpty() || activeTab != BottomTab.LIBRARY) {
        when {
            isPlayerExpanded -> isPlayerExpanded = false
            backStack.isNotEmpty() -> popBackStack()
            activeTab != BottomTab.LIBRARY -> activeTab = BottomTab.LIBRARY
        }
    }

    val downloadedQualities = remember(downloads) {
        downloads.asSequence()
            .filter { it.status == DownloadStatus.COMPLETED && !it.filePath.isNullOrBlank() }
            .associate { it.trackId to it.quality }
    }

    LxPureTheme(themeMode = settings.themeMode) {
        CompositionLocalProvider(LocalDownloadedQualities provides downloadedQualities) {
        val lxColors = LocalLxColors.current
        val hasCurrentTrack = playerState.currentTrack != null
        val showBottomNav = backStack.isEmpty()

        LaunchedEffect(hasCurrentTrack) {
            if (!hasCurrentTrack) {
                isPlayerExpanded = false
                showQueueSheet = false
            }
        }

        LaunchedEffect(isPlayerExpanded) {
            if (isPlayerExpanded) {
                focusManager.clearFocus(force = true)
                keyboardController?.hide()
            }
        }

        LaunchedEffect(activeTab, backStack.size) {
            if (activeTab != BottomTab.SEARCH || backStack.isNotEmpty()) {
                pendingSearchRequest = null
            }
        }

        // Dynamically sync system status bar & navigation bar icon contrast with App theme and immersive player
        val useLightSystemBars = !lxColors.isDark && !((isPlayerExpanded && hasCurrentTrack) || karaokeTrack != null)
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowInsetsControllerCompat(window, view).apply {
                isAppearanceLightStatusBars = useLightSystemBars
                isAppearanceLightNavigationBars = useLightSystemBars
            }
        }

        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val contentBottomPadding = navBarBottom + when {
            showBottomNav && hasCurrentTrack -> 172.dp
            showBottomNav -> 104.dp
            hasCurrentTrack -> 104.dp
            else -> 36.dp
        }

        Box(modifier = Modifier.fillMaxSize()) {
            FluidAmbientBackground(
                palette = playerState.ambientPalette,
                enabled = settings.fluidAmbientBackground,
                immersive = false
            )

            // Main Content Surface
            val topRoute = backStack.lastOrNull()
            if (topRoute == null) {
                when (activeTab) {
                    BottomTab.LIBRARY -> LibraryScreen(
                        hasReadySource = hasReadySource,
                        favoritesCount = favorites.size,
                        localCount = localTracks.size,
                        downloadsCount = downloads.count { it.status == DownloadStatus.COMPLETED },
                        recentHistory = recentHistory,
                        playlists = playlists,
                        isImportingPlaylist = isImportingPlaylist,
                        bottomPadding = contentBottomPadding,
                        onOpenSettings = { backStack.add(SubRoute.Settings) },
                        onOpenSourceManager = { backStack.add(SubRoute.SourceManager) },
                        onOpenCollection = { type -> backStack.add(SubRoute.Collection(type)) },
                        onOpenPlaylist = { playlist -> backStack.add(SubRoute.UserPlaylistDetail(playlist.id)) },
                        onPlayTrack = { track ->
                            val idx = recentHistory.indexOfFirst { it.id == track.id }
                            if (idx >= 0) {
                                container.playerController.playTracks(
                                    tracks = recentHistory,
                                    startIndex = idx,
                                    queueSource = PlaybackQueueSource(QueueSourceType.HISTORY, "最近播放")
                                )
                            } else {
                                container.playerController.playSingle(
                                    track = track,
                                    queueSource = PlaybackQueueSource(QueueSourceType.HISTORY, "最近播放")
                                )
                            }
                        },
                        onCreatePlaylist = { name ->
                            scope.launch {
                                val normalizedName = LibraryRepository.normalizePlaylistName(name)
                                when (val result = container.libraryRepository.createPlaylist(normalizedName)) {
                                    is CreatePlaylistResult.Created ->
                                        showToast("已创建歌单《$normalizedName》")
                                    is CreatePlaylistResult.LimitReached ->
                                        showToast("歌单总数已达上限（${result.maxAllowed} 个），请先删除不需要的歌单")
                                }
                            }
                        },
                        onImportExternalPlaylist = { raw ->
                            if (isImportingPlaylist) return@LibraryScreen
                            if (!LibraryRepository.canCreatePlaylist(playlists)) {
                                showToast("歌单总数已达上限（${LibraryRepository.MAX_TOTAL_PLAYLISTS} 个），请先删除不需要的歌单")
                                return@LibraryScreen
                            }
                            scope.launch {
                                isImportingPlaylist = true
                                try {
                                    showToast("正在全量拉取歌单曲目，大歌单请稍候…")
                                    container.musicAggregator.importExternalPlaylist(raw)
                                        .onSuccess { res ->
                                            val displayName = LibraryRepository.normalizePlaylistName(res.playlist.name)
                                            when (
                                                val created = container.libraryRepository.createPlaylist(
                                                    name = displayName,
                                                    description = res.playlist.description,
                                                    coverUrl = res.playlist.coverUrl,
                                                    sourceUrl = raw,
                                                    tracks = res.tracks
                                                )
                                            ) {
                                                is CreatePlaylistResult.Created -> {
                                                    val suffix = if (created.truncatedTrackCount > 0) {
                                                        "，已按单歌单 ${LibraryRepository.MAX_TRACKS_PER_PLAYLIST} 首上限截断"
                                                    } else {
                                                        ""
                                                    }
                                                    showToast("已导入《$displayName》(${created.addedTrackCount} 首$suffix)")
                                                }
                                                is CreatePlaylistResult.LimitReached ->
                                                    showToast("歌单总数已达上限（${created.maxAllowed} 个），请先删除不需要的歌单")
                                            }
                                        }
                                        .onFailure { err ->
                                            showToast("导入歌单失败：${err.message}")
                                        }
                                } finally {
                                    isImportingPlaylist = false
                                }
                            }
                        },
                        karaokePlaylistCount = karaokePlaylist.size,
                        karaokeReadyCount = karaokePlaylist.count { item ->
                            val status = karaokeQueueStatuses[item.songKey]?.status
                            status == KaraokeQueueItemStatus.READY_LOCAL ||
                                status == KaraokeQueueItemStatus.READY_CLOUD ||
                                (status == null && item.stemReady)
                        },
                        onOpenKaraokePlaylist = {
                            backStack.add(SubRoute.KaraokePlaylist)
                        }
                    )

                    BottomTab.DISCOVER -> DiscoverScreen(
                        aggregator = container.musicAggregator,
                        discoverState = discoverSession,
                        onSelectSource = { source ->
                            val next = discoverSession.selectSource(source)
                            discoverSession = next
                            discoverSource = next.activeSource
                        },
                        onRetryLoad = {
                            discoverSession = discoverSession.requestRefresh()
                        },
                        onCommitPlaylists = { targetSource, requestGeneration, playlists ->
                            discoverSession = discoverSession.commitFetchedPlaylists(
                                targetSource = targetSource,
                                requestGeneration = requestGeneration,
                                playlists = playlists
                            )
                        },
                        bottomPadding = contentBottomPadding,
                        onOpenPlaylist = { pl -> backStack.add(SubRoute.OnlinePlaylistDetail(pl)) },
                        onOpenLeaderboard = { board -> backStack.add(SubRoute.LeaderboardDetail(board)) }
                    )

                    BottomTab.SEARCH -> SearchScreen(
                        aggregator = container.musicAggregator,
                        searchHistory = searchHistory,
                        currentTrackId = playerState.currentTrack?.id,
                        isPlaying = playerState.isPlaying,
                        bottomPadding = contentBottomPadding,
                        pendingSearchRequest = pendingSearchRequest,
                        onConsumeSearchRequest = { consumedId ->
                            if (pendingSearchRequest?.id == consumedId) {
                                pendingSearchRequest = null
                            }
                        },
                        onSaveSearchQuery = { q -> scope.launch { container.libraryRepository.saveSearchQuery(q) } },
                        onClearSearchHistory = { scope.launch { container.libraryRepository.clearSearchHistory() } },
                        onPlayTracks = { list, idx ->
                            container.playerController.playTracks(
                                tracks = list,
                                startIndex = idx,
                                queueSource = PlaybackQueueSource(QueueSourceType.SEARCH, "搜索结果")
                            )
                        },
                        onTrackMore = { track -> actionSheetTrack = track },
                        onBatchDownload = { requestDownloadTracks(it) }
                    )
                }
            } else {
                androidx.compose.runtime.key(topRoute) {
                when (topRoute) {
                    is SubRoute.Collection -> when (topRoute.type) {
                        LibraryCollectionType.FAVORITES -> CollectionDetailScreen(
                            title = "我喜欢的",
                            subtitle = "${favorites.size} 首收藏曲目",
                            tracks = favorites,
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                            bottomPadding = contentBottomPadding,
                            emptyHint = "还没有喜欢的歌曲，听到心动的旋律点亮红心吧",
                            onBack = { popBackStack() },
                            onPlayAll = {
                                container.playerController.playTracks(
                                    favorites,
                                    0,
                                    PlaybackQueueSource(QueueSourceType.FAVORITES, "我喜欢的")
                                )
                            },
                            onPlayTrackAt = { idx ->
                                container.playerController.playTracks(
                                    favorites,
                                    idx,
                                    PlaybackQueueSource(QueueSourceType.FAVORITES, "我喜欢的")
                                )
                            },
                            onTrackMore = { actionSheetTrack = it },
                            onBatchDownload = { requestDownloadTracks(it) }
                        )

                        LibraryCollectionType.LOCAL -> CollectionDetailScreen(
                            title = "本地音乐",
                            subtitle = "${localTracks.size} 首本地音频",
                            tracks = localTracks,
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                            bottomPadding = contentBottomPadding,
                            isLoading = isScanningLocal,
                            showScanAction = true,
                            emptyHint = "点击下方按钮扫描手机中的无损或 MP3 音频",
                            onBack = { popBackStack() },
                            onPlayAll = {
                                container.playerController.playTracks(
                                    localTracks,
                                    0,
                                    PlaybackQueueSource(QueueSourceType.LOCAL, "本地音乐")
                                )
                            },
                            onPlayTrackAt = { idx ->
                                container.playerController.playTracks(
                                    localTracks,
                                    idx,
                                    PlaybackQueueSource(QueueSourceType.LOCAL, "本地音乐")
                                )
                            },
                            onTrackMore = { actionSheetTrack = it },
                            onScanLocal = { triggerLocalScan() }
                        )

                        LibraryCollectionType.DOWNLOADS -> DownloadsDetailScreen(
                            records = downloads,
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                            bottomPadding = contentBottomPadding,
                            onBack = { popBackStack() },
                            onPlayTrack = { track ->
                                val completedTracks = downloads
                                    .filter { it.status == DownloadStatus.COMPLETED }
                                    .map { it.track }
                                val idx = completedTracks.indexOfFirst { it.id == track.id }
                                if (idx >= 0) {
                                    container.playerController.playTracks(
                                        completedTracks,
                                        idx,
                                        PlaybackQueueSource(QueueSourceType.DOWNLOADS, "离线下载")
                                    )
                                } else {
                                    container.playerController.playSingle(
                                        track,
                                        PlaybackQueueSource(QueueSourceType.DOWNLOADS, "离线下载")
                                    )
                                }
                            },
                            onPlayAllCompleted = { completedList ->
                                container.playerController.playTracks(
                                    completedList,
                                    0,
                                    PlaybackQueueSource(QueueSourceType.DOWNLOADS, "离线下载")
                                )
                            },
                            onRetryDownload = { track -> triggerTrackDownload(track) },
                            onRetryAllFailed = {
                                container.downloadManager.retryAllFailedDownloads { queued, skipped ->
                                    val msg = when {
                                        queued > 0 && skipped > 0 -> "已开始重试 $queued 首失败曲目（跳过 $skipped 首）"
                                        queued > 0 -> "已开始重试 $queued 首失败曲目"
                                        else -> "暂无可重试的失败曲目"
                                    }
                                    showToast(msg)
                                }
                            },
                            onDeleteDownload = { id ->
                                scope.launch {
                                    container.downloadManager.deleteDownload(id)
                                    showToast("已移除离线文件")
                                }
                            }
                        )

                        LibraryCollectionType.HISTORY -> CollectionDetailScreen(
                            title = "最近播放",
                            subtitle = "${recentHistory.size} 条聆听足迹",
                            tracks = recentHistory,
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                            bottomPadding = contentBottomPadding,
                            showClearAction = true,
                            emptyHint = "还没有播放记录",
                            onBack = { popBackStack() },
                            onPlayAll = {
                                container.playerController.playTracks(
                                    recentHistory,
                                    0,
                                    PlaybackQueueSource(QueueSourceType.HISTORY, "最近播放")
                                )
                            },
                            onPlayTrackAt = { idx ->
                                container.playerController.playTracks(
                                    recentHistory,
                                    idx,
                                    PlaybackQueueSource(QueueSourceType.HISTORY, "最近播放")
                                )
                            },
                            onTrackMore = { actionSheetTrack = it },
                            onClearAction = {
                                scope.launch {
                                    container.libraryRepository.clearHistory()
                                    showToast("已清空播放历史")
                                }
                            },
                            onBatchDownload = { requestDownloadTracks(it) }
                        )
                    }

                    is SubRoute.UserPlaylistDetail -> {
                        val livePlaylist = playlists.firstOrNull { it.id == topRoute.playlistId }
                        val plName = livePlaylist?.name ?: "歌单"
                        val plTracksFlow = remember(topRoute.playlistId) {
                            container.libraryRepository.observePlaylistTracks(topRoute.playlistId)
                        }
                        val plTracks by plTracksFlow.collectAsState(initial = emptyList())
                        val plSource = remember(topRoute.playlistId, plName) {
                            PlaybackQueueSource(
                                type = QueueSourceType.USER_PLAYLIST,
                                title = plName,
                                userPlaylistId = topRoute.playlistId
                            )
                        }

                        var editName by remember(topRoute.playlistId) { mutableStateOf<String?>(null) }
                        editName?.let { name ->
                            AlertDialog(
                                onDismissRequest = { editName = null },
                                title = { Text("编辑歌单") },
                                text = {
                                    Column {
                                        OutlinedTextField(value = name, onValueChange = { editName = it },
                                            label = { Text("歌单名称") }, singleLine = true)
                                        Row {
                                            listOf(-1 to "上移歌单", 1 to "下移歌单").forEach { (direction, label) ->
                                                TextButton(onClick = {
                                                    scope.launch {
                                                        val moved = container.libraryRepository.moveSyncedPlaylist(topRoute.playlistId, direction)
                                                        showToast(if (moved) "已调整歌单顺序" else "当前不能再移动这张同步歌单")
                                                    }
                                                }) { Text(label) }
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    TextButton(enabled = name.isNotBlank(), onClick = {
                                        editName = null
                                        scope.launch {
                                            val ok = container.libraryRepository.renamePlaylist(topRoute.playlistId, name)
                                            showToast(if (ok) "已保存歌单名称" else "内置歌单不可改名")
                                        }
                                    }) { Text("保存") }
                                },
                                dismissButton = { TextButton(onClick = { editName = null }) { Text("取消") } }
                            )
                        }

                        CollectionDetailScreen(
                            title = plName,
                            subtitle = "${plTracks.size} 首歌曲",
                            tracks = plTracks,
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                            bottomPadding = contentBottomPadding,
                            showDeletePlaylistAction = true,
                            enableTrackSearch = true,
                            searchScopeKey = "playlist_${topRoute.playlistId}",
                            allowBackToExitSearch = !isPlayerExpanded && !showQueueSheet && actionSheetTrack == null && addToPlaylistTrack == null,
                            emptyHint = "歌单里还没有歌曲，可在播放页或歌曲菜单中添加",
                            onBack = { popBackStack() },
                            onPlayAll = { container.playerController.playTracks(plTracks, 0, plSource) },
                            onPlayTrackAt = { idx -> container.playerController.playTracks(plTracks, idx, plSource) },
                            onTrackMore = { actionSheetTrack = it },
                            onEditPlaylist = { editName = plName },
                            onDeletePlaylist = {
                                val deletedId = topRoute.playlistId
                                scope.launch {
                                    val deleted = container.libraryRepository.deletePlaylist(deletedId)
                                    if (deleted) {
                                        backStack.removeAll { it is SubRoute.UserPlaylistDetail && it.playlistId == deletedId }
                                    }
                                    showToast(if (deleted) "已删除歌单" else "不能删除内置歌单或歌单已不存在")
                                }
                            },
                            onBatchDownload = { requestDownloadTracks(it) }
                        )
                    }

                    is SubRoute.OnlinePlaylistDetail -> OnlinePlaylistDetailScreen(
                        loadKey = "pl_${topRoute.playlist.source.code}_${topRoute.playlist.id}",
                        title = topRoute.playlist.name,
                        coverUrl = topRoute.playlist.coverUrl,
                        loadDetail = { container.musicAggregator.getPlaylistDetail(topRoute.playlist.source, topRoute.playlist.id) },
                        currentTrackId = playerState.currentTrack?.id,
                        isPlaying = playerState.isPlaying,
                        bottomPadding = contentBottomPadding,
                        onBack = { popBackStack() },
                        onPlayTracks = { list, idx ->
                            container.playerController.playTracks(
                                list,
                                idx,
                                PlaybackQueueSource(
                                    type = QueueSourceType.ONLINE_PLAYLIST,
                                    title = topRoute.playlist.name,
                                    onlinePlaylist = topRoute.playlist
                                )
                            )
                        },
                        onSaveToLibrary = { res ->
                            val srcKey = "${res.playlist.source.code}:${res.playlist.id}"
                            if (playlists.any { it.sourceUrl == srcKey }) {
                                showToast("《${res.playlist.name}》已在我的歌单中")
                                return@OnlinePlaylistDetailScreen
                            }
                            val displayName = LibraryRepository.normalizePlaylistName(res.playlist.name)
                            scope.launch {
                                when (
                                    val created = container.libraryRepository.createPlaylist(
                                        name = displayName,
                                        description = res.playlist.description,
                                        coverUrl = res.playlist.coverUrl,
                                        sourceUrl = srcKey,
                                        tracks = res.tracks
                                    )
                                ) {
                                    is CreatePlaylistResult.Created -> {
                                        val note = if (created.truncatedTrackCount > 0) {
                                            "（已保留前 ${created.addedTrackCount} 首）"
                                        } else {
                                            ""
                                        }
                                        showToast("已收藏到我的歌单：《$displayName》$note")
                                    }
                                    is CreatePlaylistResult.LimitReached ->
                                        showToast("歌单总数已达上限（${created.maxAllowed} 个），请先删除不需要的歌单")
                                }
                            }
                        },
                        onTrackMore = { actionSheetTrack = it },
                        onBatchDownload = { requestDownloadTracks(it) }
                    )

                    is SubRoute.LeaderboardDetail -> OnlinePlaylistDetailScreen(
                        loadKey = "lb_${topRoute.board.source.code}_${topRoute.board.id}",
                        title = topRoute.board.name,
                        coverUrl = null,
                        loadDetail = { container.musicAggregator.getLeaderboardDetail(topRoute.board) },
                        currentTrackId = playerState.currentTrack?.id,
                        isPlaying = playerState.isPlaying,
                        bottomPadding = contentBottomPadding,
                        onBack = { popBackStack() },
                        onPlayTracks = { list, idx ->
                            container.playerController.playTracks(
                                list,
                                idx,
                                PlaybackQueueSource(
                                    type = QueueSourceType.LEADERBOARD,
                                    title = topRoute.board.name,
                                    leaderboard = topRoute.board
                                )
                            )
                        },
                        onSaveToLibrary = { res ->
                            val srcKey = "leaderboard:${topRoute.board.source.code}:${topRoute.board.id}"
                            if (playlists.any { it.sourceUrl == srcKey }) {
                                showToast("榜单《${res.playlist.name}》已在我的歌单中")
                                return@OnlinePlaylistDetailScreen
                            }
                            val displayName = LibraryRepository.normalizePlaylistName(res.playlist.name)
                            scope.launch {
                                when (
                                    val created = container.libraryRepository.createPlaylist(
                                        name = displayName,
                                        description = res.playlist.description,
                                        coverUrl = res.playlist.coverUrl,
                                        sourceUrl = srcKey,
                                        tracks = res.tracks
                                    )
                                ) {
                                    is CreatePlaylistResult.Created -> {
                                        val note = if (created.truncatedTrackCount > 0) {
                                            "（已保留前 ${created.addedTrackCount} 首）"
                                        } else {
                                            ""
                                        }
                                        showToast("已收藏榜单：《$displayName》$note")
                                    }
                                    is CreatePlaylistResult.LimitReached ->
                                        showToast("歌单总数已达上限（${created.maxAllowed} 个），请先删除不需要的歌单")
                                }
                            }
                        },
                        onTrackMore = { actionSheetTrack = it },
                        onBatchDownload = { requestDownloadTracks(it) }
                    )

                    is SubRoute.AlbumDetail -> {
                        val albumTrack = topRoute.track
                        val albumKey = albumTrack.albumMid.orEmpty().ifBlank {
                            albumTrack.albumId.orEmpty().ifBlank { albumTrack.album }
                        }
                        OnlinePlaylistDetailScreen(
                            loadKey = "album_${albumTrack.source.code}_$albumKey",
                            title = albumTrack.album.ifBlank { albumTrack.title },
                            coverUrl = albumTrack.coverUrl,
                            loadDetail = {
                                container.musicAggregator.getAlbumDetail(
                                    albumTrack,
                                    localTracks + favorites + recentHistory
                                )
                            },
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                            bottomPadding = contentBottomPadding,
                            onBack = { popBackStack() },
                            onPlayTracks = { list, idx ->
                                container.playerController.playTracks(
                                    list,
                                    idx,
                                    PlaybackQueueSource(
                                        type = QueueSourceType.SEARCH,
                                        title = albumTrack.album.ifBlank { albumTrack.title }
                                    )
                                )
                            },
                            onSaveToLibrary = { res ->
                                val srcKey = "album:${albumTrack.source.code}:$albumKey"
                                if (playlists.any { it.sourceUrl == srcKey }) {
                                    showToast("专辑《${res.playlist.name}》已在我的歌单中")
                                    return@OnlinePlaylistDetailScreen
                                }
                                val displayName = LibraryRepository.normalizePlaylistName(res.playlist.name)
                                scope.launch {
                                    when (
                                        val created = container.libraryRepository.createPlaylist(
                                            name = displayName,
                                            description = res.playlist.description,
                                            coverUrl = res.playlist.coverUrl,
                                            sourceUrl = srcKey,
                                            tracks = res.tracks
                                        )
                                    ) {
                                        is CreatePlaylistResult.Created -> {
                                            val note = if (created.truncatedTrackCount > 0) {
                                                "（已保留前 ${created.addedTrackCount} 首）"
                                            } else {
                                                ""
                                            }
                                            showToast("已收藏专辑：《$displayName》$note")
                                        }
                                        is CreatePlaylistResult.LimitReached ->
                                            showToast("歌单总数已达上限（${created.maxAllowed} 个），请先删除不需要的歌单")
                                    }
                                }
                            },
                            onTrackMore = { actionSheetTrack = it },
                            onBatchDownload = { requestDownloadTracks(it) }
                        )
                    }

                    SubRoute.KaraokePlaylist -> MobileKaraokePlaylistScreen(
                        items = karaokePlaylist,
                        statuses = karaokeQueueStatuses,
                        bottomPadding = contentBottomPadding,
                        onBack = { popBackStack() },
                        onRefresh = {
                            karaokeChoiceRequest = KaraokeChoiceRequest(KaraokeChoiceAction.RETRY_UNREADY, null)
                        },
                        onStartKaraoke = { item ->
                            val track = container.karaokePrepManager.decodeTrack(item)
                            if (playerState.isPlaying) {
                                container.playerController.togglePlayPause()
                            }
                            karaokeTrack = track
                        },
                        onRemove = { item ->
                            container.karaokePrepManager.removeFromKaraokePlaylist(item.songKey)
                            showToast("已移出卡拉OK歌单")
                        }
                    )

                    SubRoute.Settings -> SettingsScreen(
                        settings = settings,
                        sources = sources,
                        downloadedBytes = downloadedBytes,
                        cacheBytes = cacheBytes,
                        isCheckingUpdate = updateState is AppUpdateState.Checking,
                        bottomPadding = contentBottomPadding,
                        onBack = { popBackStack() },
                        onOpenSourceManager = { backStack.add(SubRoute.SourceManager) },
                        onSelectQuality = { q -> scope.launch { container.settingsDataStore.setPreferredQuality(q) } },
                        onToggleAutoFallback = { e -> scope.launch { container.settingsDataStore.setAutoFallback(e) } },
                        onToggleCellularDataSaver = { e -> scope.launch { container.settingsDataStore.setWifiOnlyHighQuality(e) } },
                        onToggleDisableAutoPlayOnLaunch = { disabled -> scope.launch { container.settingsDataStore.setDisableAutoPlayOnLaunch(disabled) } },
                        onSelectTheme = { t -> scope.launch { container.settingsDataStore.setThemeMode(t) } },
                        onToggleFluidAmbient = { e -> scope.launch { container.settingsDataStore.setFluidAmbient(e) } },
                        onToggleTranslation = { e -> scope.launch { container.settingsDataStore.setShowTranslation(e) } },
                        onScanLocalMusic = { triggerLocalScan() },
                        onClearCache = {
                            scope.launch {
                                container.mediaCacheManager.clearAllCaches(container.imageLoader)
                                cacheBytes = container.mediaCacheManager.calculateTotalCacheBytes()
                                showToast("已清理音频与封面缓存")
                            }
                        },
                        onCheckUpdate = { container.appUpdateManager.checkForUpdate(manual = true) },
                        lxAutoSync = container.lxAutoSync,
                        karaokeStore = container.karaokeStore
                    )

                    SubRoute.SourceManager -> SourceManagerScreen(
                        sources = sources,
                        userApiManager = container.userApiManager,
                        bottomPadding = contentBottomPadding,
                        onBack = { popBackStack() },
                        onMessage = { showToast(it) }
                    )
                }
                }
            }

            // Bottom Floating Stack: Snackbar sits cleanly above the scrim dock (0dp when idle) so it
            // neither adds idle dead space nor pulls the vertical scrim behind the floating toast.
            val hasBottomDock = hasCurrentTrack || showBottomNav
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                if (!isPlayerExpanded || !hasCurrentTrack) {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (!hasBottomDock) Modifier.navigationBarsPadding() else Modifier)
                    ) { data ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            MinimalGlassSnackbar(data = data)
                        }
                    }
                }

                if (hasBottomDock) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Transparent,
                                        0.28f to lxColors.background.copy(alpha = 0.88f),
                                        0.62f to lxColors.background.copy(alpha = 0.96f),
                                        1.0f to lxColors.background
                                    )
                                )
                            )
                            .navigationBarsPadding()
                    ) {
                        Spacer(Modifier.height(8.dp))

                        val prepJob = karaokePrep
                        if (prepJob != null && karaokeTrack == null) {
                            KaraokePrepCapsule(
                                job = prepJob,
                                onOpenKaraoke = {
                                    if (prepJob.isReady && playerState.isPlaying) {
                                        container.playerController.togglePlayPause()
                                    }
                                    karaokeTrack = prepJob.track
                                },
                                onDismiss = {
                                    if (prepJob.isReady || prepJob.error != null) {
                                        container.karaokePrepManager.dismissBanner()
                                    } else {
                                        container.karaokePrepManager.cancel()
                                    }
                                }
                            )
                            Spacer(Modifier.height(6.dp))
                        }

                        if (hasCurrentTrack) {
                            FloatingMiniPlayer(
                                state = playerState,
                                progressFlow = container.playerController.progress,
                                onExpand = { isPlayerExpanded = true },
                                onTogglePlayPause = { container.playerController.togglePlayPause() },
                                onNext = { container.playerController.next() },
                                onPrevious = { container.playerController.previous() },
                                onOpenQueue = { showQueueSheet = true }
                            )
                        }

                        if (showBottomNav) {
                            MinimalBottomBar(
                                activeTab = activeTab,
                                onSelect = { activeTab = it }
                            )
                        }
                    }
                }
            }

            // Full-Screen Immersive Fluid Player Overlay
            AnimatedVisibility(
                visible = isPlayerExpanded && hasCurrentTrack,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
            ) {
                val cur = playerState.currentTrack
                val currentDownloadRecord = remember(cur?.id, downloads) {
                    cur?.let { track -> downloads.firstOrNull { it.trackId == track.id } }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {}
                ) {
                    FullPlayerScreen(
                        state = playerState,
                        progressFlow = container.playerController.progress,
                        isFavorite = cur != null && cur.id in favoriteIds,
                        downloadRecord = currentDownloadRecord,
                        preferredQuality = settings.preferredQuality,
                        fluidAmbientEnabled = settings.fluidAmbientBackground,
                        showTranslationDefault = settings.showTranslationLyrics,
                        onCollapse = { isPlayerExpanded = false },
                        onTogglePlayPause = { container.playerController.togglePlayPause() },
                        onNext = { container.playerController.next() },
                        onPrevious = { container.playerController.previous() },
                        onSeek = { container.playerController.seekTo(it) },
                        onSeekLyric = { container.playerController.seekTo(it, playImmediately = true) },
                        onCycleRepeat = { container.playerController.cycleRepeatMode() },
                        onToggleFavorite = { track ->
                            scope.launch {
                                val liked = container.libraryRepository.toggleFavorite(track)
                                showToast(if (liked) "已添加到我喜欢" else "已取消喜欢")
                            }
                        },
                        onAddToPlaylist = { track ->
                            if (isPlayerExpanded) addToPlaylistTrack = track
                        },
                        onDownload = { track -> triggerTrackDownload(track) },
                        onOpenQueue = {
                            if (isPlayerExpanded) showQueueSheet = true
                        },
                        onSelectQuality = { q ->
                            scope.launch { container.settingsDataStore.setPreferredQuality(q) }
                            container.playerController.retryWithQuality(q)
                        },
                        onSetSleepTimer = { mins ->
                            container.playerController.setSleepTimerMinutes(mins)
                        },
                        readySources = remember(sources) {
                            sources.filter { it.enabled && it.status == UserApiRuntimeStatus.READY }
                        },
                        onSelectSource = { sourceId ->
                            container.playerController.switchSource(sourceId)
                        },
                        onSwitchAlternateSource = {
                            container.playerController.switchToAlternateSource()
                        },
                        isExpanded = isPlayerExpanded,
                        onArtistClick = { artistName ->
                            if (isPlayerExpanded) {
                                navigateToArtistSearch(artistName)
                            }
                        },
                        onAlbumClick = { track ->
                            if (isPlayerExpanded) {
                                navigateToAlbumDetail(track)
                            }
                        },
                        onOpenKaraoke = {
                            val current = playerState.currentTrack
                            if (current != null && isPlayerExpanded) {
                                if (playerState.isPlaying) container.playerController.togglePlayPause()
                                karaokeTrack = current
                            }
                        }
                    )
                    if (!isPlayerExpanded) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {}
                        )
                    }
                }
            }

            // Expanded FullPlayer Snackbar sits cleanly below the top header bar so it never obstructs transport controls
            if (isPlayerExpanded && hasCurrentTrack) {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 74.dp)
                ) { data ->
                    MinimalGlassSnackbar(data = data)
                }
            }

            karaokeTrack?.let { track ->
                val isCurrentPlayerTrack = playerState.currentTrack?.id == track.id
                MobileKaraokeScreen(
                    track = track,
                    lyrics = if (isCurrentPlayerTrack) playerState.lyrics else ParsedLyrics(),
                    ambientPalette = playerState.ambientPalette,
                    karaokeStore = container.karaokeStore,
                    prepManager = container.karaokePrepManager,
                    resolveAudioFile = {
                        resolveTrackAudioFileForKaraoke(
                            context = context,
                            container = container,
                            track = track,
                            preferredQuality = settings.preferredQuality,
                            downloadedRecords = downloads.associateBy { it.trackId }
                        )
                    },
                    resolveLyrics = {
                        val current = if (playerState.currentTrack?.id == track.id) playerState.lyrics else ParsedLyrics()
                        if (!current.isEmpty) {
                            current
                        } else {
                            val direct = try {
                                container.musicAggregator.fetchLyrics(track)
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Throwable) {
                                ParsedLyrics()
                            }
                            if (!direct.isEmpty) {
                                direct
                            } else {
                                try {
                                    container.musicAggregator.fetchLyricsByQuery(track)
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (_: Throwable) {
                                    ParsedLyrics()
                                }
                            }
                        }
                    },
                    onShareAudioFile = { shareKaraokeAudioFile(context, it) },
                    onOpenSettings = {
                        karaokeTrack = null
                        isPlayerExpanded = false
                        if (backStack.lastOrNull() != SubRoute.Settings) backStack.add(SubRoute.Settings)
                    },
                    onClose = { karaokeTrack = null }
                )
            }
        }

        // Modals
        if (showQueueSheet) {
            QueueBottomSheet(
                state = playerState,
                forceDarkStatusBar = isPlayerExpanded,
                onDismiss = { showQueueSheet = false },
                onSelectIndex = { idx ->
                    container.playerController.selectQueueIndex(idx)
                    showQueueSheet = false
                },
                onRemoveIndex = { idx ->
                    val willEmpty = playerState.queue.size <= 1
                    container.playerController.removeFromQueue(idx)
                    if (willEmpty) showQueueSheet = false
                },
                onClearQueue = { container.playerController.clearQueue() },
                onCycleRepeat = { container.playerController.cycleRepeatMode() },
                onOpenQueueSource = { source -> navigateToQueueSource(source) }
            )
        }

        if (updateState !is AppUpdateState.Idle && updateState !is AppUpdateState.Checking) {
            AppUpdateDialog(
                state = updateState,
                onStartDownload = { info -> container.appUpdateManager.startDownload(info) },
                onCancelDownload = { container.appUpdateManager.cancelDownload() },
                onInstallApk = { apkFile -> requestApkInstall(apkFile) },
                onOpenInBrowser = { url -> openExternalUrl(url) },
                onDismiss = { container.appUpdateManager.dismiss() }
            )
        }

        actionSheetTrack?.let { track ->
            val activePlaylistId = (backStack.lastOrNull() as? SubRoute.UserPlaylistDetail)?.playlistId
            val activeUserPlaylist = activePlaylistId?.let { id -> playlists.firstOrNull { it.id == id } }
            val actionSongKey = karaokeSongKey(track.title, track.artist)
            val inKaraokePlaylist = karaokePlaylist.any { it.songKey == actionSongKey }
            TrackActionSheet(
                track = track,
                isFavorite = track.id in favoriteIds,
                onDismiss = { actionSheetTrack = null },
                onPlayNext = { container.playerController.playNextInQueue(track) },
                onAddToQueue = { container.playerController.addToQueue(track) },
                onToggleFavorite = {
                    scope.launch {
                        val liked = container.libraryRepository.toggleFavorite(track)
                        showToast(if (liked) "已添加到我喜欢" else "已取消喜欢")
                    }
                },
                onAddToPlaylist = { addToPlaylistTrack = track },
                onDownload = { triggerTrackDownload(track) },
                onPrepareKaraoke = {
                    karaokeChoiceRequest = KaraokeChoiceRequest(KaraokeChoiceAction.PREPARE_TRACK, track)
                },
                isInKaraokePlaylist = inKaraokePlaylist,
                onToggleKaraokePlaylist = {
                    if (inKaraokePlaylist) {
                        container.karaokePrepManager.removeFromKaraokePlaylist(actionSongKey)
                        showToast("已移出卡拉OK歌单")
                    } else {
                        karaokeChoiceRequest = KaraokeChoiceRequest(KaraokeChoiceAction.ENQUEUE_TRACK, track)
                    }
                },
                onMoveWithinPlaylist = activeUserPlaylist?.let { playlist ->
                    { direction ->
                        scope.launch {
                            val moved = container.libraryRepository.movePlaylistTrack(playlist.id, track.id, direction)
                            if (!moved) showToast("这首歌已在边缘位置")
                        }
                    }
                },
                onRemoveFromPlaylist = activeUserPlaylist?.let { playlist ->
                    {
                        scope.launch {
                            container.libraryRepository.removeTrackFromPlaylist(playlist.id, track.id)
                            showToast("已从《${playlist.name}》移除")
                        }
                    }
                }
            )
        }

        addToPlaylistTrack?.let { track ->
            val containedIds by remember(track.id) {
                container.libraryRepository.observePlaylistIdsForTrack(track.id)
            }.collectAsState(initial = emptySet())
            AddToPlaylistSheet(
                track = track,
                playlists = playlists,
                containedPlaylistIds = containedIds,
                forceDarkStatusBar = isPlayerExpanded,
                onDismiss = { addToPlaylistTrack = null },
                onSelectPlaylist = { playlist ->
                    scope.launch {
                        val res = container.libraryRepository.addTracksToPlaylist(playlist.id, listOf(track))
                        when {
                            res.addedCount > 0 ->
                                showToast("已添加到《${playlist.name}》")
                            res.duplicateCount > 0 ->
                                showToast("《${track.title}》已在《${playlist.name}》中")
                            res.skippedLimitCount > 0 ->
                                showToast("歌单《${playlist.name}》已达单歌单 ${LibraryRepository.MAX_TRACKS_PER_PLAYLIST} 首上限")
                            else ->
                                showToast("未找到目标歌单")
                        }
                    }
                },
                onCreateNewPlaylist = { name ->
                    scope.launch {
                        val normalizedName = LibraryRepository.normalizePlaylistName(name)
                        when (val res = container.libraryRepository.createPlaylist(normalizedName, tracks = listOf(track))) {
                            is CreatePlaylistResult.Created ->
                                showToast("已创建《$normalizedName》并加入歌曲")
                            is CreatePlaylistResult.LimitReached ->
                                showToast("歌单总数已达上限（${res.maxAllowed} 个），请先删除不需要的歌单")
                        }
                    }
                }
            )
        }

        karaokeChoiceRequest?.let { request ->
            AlertDialog(
                onDismissRequest = { karaokeChoiceRequest = null },
                title = { Text("选择 AI 处理方式") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            when (request.action) {
                                KaraokeChoiceAction.PREPARE_TRACK ->
                                    "为《${request.track?.title.orEmpty()}》提前准备 K 歌伴奏，请选择处理方式。"
                                KaraokeChoiceAction.ENQUEUE_TRACK ->
                                    "《${request.track?.title.orEmpty()}》加入卡拉OK歌单并排队解析，请选择处理方式。"
                                KaraokeChoiceAction.RETRY_UNREADY ->
                                    "重新排队解析未就绪歌曲，本次批量任务统一使用所选方式。"
                            }
                        )
                        Button(
                            onClick = {
                                val chosen = request
                                karaokeChoiceRequest = null
                                executeKaraokeChoice(chosen, PrepBackend.DEVICE)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text("手机处理 · 本机完成，不上传原曲")
                        }
                        OutlinedButton(
                            onClick = {
                                val chosen = request
                                karaokeChoiceRequest = null
                                if (!container.karaokeStore.loadConfig().isConfigured) {
                                    showKaraokeConfigRequiredDialog = true
                                } else {
                                    executeKaraokeChoice(chosen, PrepBackend.CLOUD)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text("云端处理 · 上传到自建 K 歌服务")
                        }
                        Text(
                            text = "已有有效缓存会直接复用；已保存选择的歌曲在重试或恢复时沿用原选择。",
                            style = MaterialTheme.typography.labelMedium,
                            color = lxColors.textTertiary,
                        )
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { karaokeChoiceRequest = null }) { Text("取消") }
                },
            )
        }

        pendingDownloadTracks?.let { targets ->
            val sheetTitle = if (targets.size == 1) "选择下载音质 · ${targets.first().title}" else "批量下载 ${targets.size} 首歌曲"
            DownloadQualitySheet(
                title = sheetTitle,
                defaultQuality = settings.preferredQuality,
                forceDarkStatusBar = isPlayerExpanded,
                onDismiss = { pendingDownloadTracks = null },
                onConfirm = { chosenQuality ->
                    pendingDownloadTracks = null
                    executeDownloadWithQuality(targets, chosenQuality)
                }
            )
        }

        if (showKaraokeConfigRequiredDialog) {
            AlertDialog(
                onDismissRequest = { showKaraokeConfigRequiredDialog = false },
                title = { Text("尚未配置云端 K 歌服务") },
                text = {
                    Text("已选择云端处理，请先在「设置 → K 歌服务」填写服务器地址与访问令牌；也可以改选「手机处理」，无需配置云端。")
                },
                confirmButton = {
                    TextButton(onClick = {
                        showKaraokeConfigRequiredDialog = false
                        isPlayerExpanded = false
                        showQueueSheet = false
                        actionSheetTrack = null
                        addToPlaylistTrack = null
                        if (backStack.lastOrNull() != SubRoute.Settings) {
                            backStack.add(SubRoute.Settings)
                        }
                    }) { Text("去设置") }
                },
                dismissButton = {
                    TextButton(onClick = { showKaraokeConfigRequiredDialog = false }) { Text("暂不") }
                }
            )
        }
        }
    }
}

private enum class KaraokeChoiceAction { PREPARE_TRACK, ENQUEUE_TRACK, RETRY_UNREADY }

private data class KaraokeChoiceRequest(val action: KaraokeChoiceAction, val track: Track?)

@Composable
private fun KaraokePrepCapsule(
    job: KaraokePrepJobState,
    onOpenKaraoke: () -> Unit,
    onDismiss: () -> Unit,
) {
    val lxColors = LocalLxColors.current
    val isReady = job.isReady
    val hasError = job.error != null && !isReady
    val progress = job.progress.coerceIn(0f, 1f)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (lxColors.isDark) Color(0xE61C202E) else Color(0xE61E293B),
        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.14f)),
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable(onClick = onOpenKaraoke)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isReady) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = Color(0xFF38BDF8),
                    modifier = Modifier.size(18.dp),
                )
            } else {
                CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = if (hasError) Color(0xFFFB7185) else Color(0xFF38BDF8),
                    trackColor = Color.White.copy(alpha = 0.16f),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = when {
                    isReady -> "《${job.track.title}》伴奏已就绪 · 去K歌"
                    hasError -> "《${job.track.title}》K 歌伴奏准备失败"
                    else -> "《${job.track.title}》K 歌伴奏 ${(progress * 100f).roundToInt()}%"
                },
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = Color(0xFFF8FAFC),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = if (isReady || hasError) "关闭" else "取消",
                    tint = Color(0xFFCBD5E1),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun MinimalGlassSnackbar(data: SnackbarData) {
    val lxColors = LocalLxColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (lxColors.isDark) Color(0xF01C202E) else Color(0xF21E293B),
        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.12f)),
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = data.visuals.message,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = Color(0xFFF8FAFC),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            data.visuals.actionLabel?.let { action ->
                TextButton(onClick = { data.performAction() }) {
                    Text(
                        text = action,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFF38BDF8)
                    )
                }
            }
        }
    }
}

@Composable
private fun MinimalBottomBar(
    activeTab: BottomTab,
    onSelect: (BottomTab) -> Unit
) {
    val lxColors = LocalLxColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        shape = RoundedCornerShape(24.dp),
        color = if (lxColors.isDark) Color(0xF212151E) else Color(0xFAFFFFFF),
        border = BorderStroke(0.8.dp, lxColors.hairline),
        shadowElevation = if (lxColors.isDark) 8.dp else 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomTab.entries.forEach { tab ->
                val selected = tab == activeTab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelect(tab) }
                        )
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) lxColors.accent else lxColors.textTertiary,
                        modifier = Modifier.size(23.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (selected) lxColors.accent else lxColors.textTertiary
                    )
                }
            }
        }
    }
}

private suspend fun resolveTrackAudioFileForKaraoke(
    context: Context,
    container: AppContainer,
    track: Track,
    preferredQuality: AudioQuality,
    downloadedRecords: Map<String, DownloadRecord>
): File? = withContext(Dispatchers.IO) {
    // 1) Completed offline download
    val record = downloadedRecords[track.id]
    if (record != null && record.status == DownloadStatus.COMPLETED) {
        val path = record.filePath
        if (!path.isNullOrBlank()) {
            val file = File(path)
            if (file.isFile && file.length() > 0L) return@withContext file
        }
    }

    // 2) Local track / localUri
    val localUri = track.localUri
    if (!localUri.isNullOrBlank()) {
        if (localUri.startsWith("content://")) {
            val target = File(context.cacheDir, "karaoke_src/${track.id.hashCode()}.audio")
            val copied = runCatching {
                target.parentFile?.mkdirs()
                val input = context.contentResolver.openInputStream(Uri.parse(localUri))
                    ?: return@runCatching null
                input.use { stream ->
                    target.outputStream().use { output -> stream.copyTo(output) }
                }
                target.takeIf { it.isFile && it.length() > 0L }
            }.getOrNull()
            if (copied != null) return@withContext copied
        } else {
            val candidate = Uri.parse(localUri).path?.let { File(it) } ?: File(localUri)
            if (candidate.isFile && candidate.length() > 0L) return@withContext candidate
        }
    }

    // 3) Online track: reuse cached source file, otherwise resolve and stream download
    val target = File(context.cacheDir, "karaoke_src/${track.id.hashCode()}.audio")
    if (target.isFile && target.length() > 4096L) return@withContext target

    val resolved = container.userApiManager.resolveStream(
        track = track,
        preferredQuality = preferredQuality,
        allowCrossPlatformFallback = true
    ).getOrNull() ?: return@withContext null

    val request = Request.Builder()
        .url(resolved.url)
        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
        .build()

    return@withContext runCatching {
        target.parentFile?.mkdirs()
        val partFile = File(target.parentFile, "${target.name}.part")
        container.streamHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body ?: error("响应体为空")
            body.byteStream().use { input ->
                partFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        if (partFile.isFile && partFile.length() > 4096L) {
            if (target.exists()) target.delete()
            if (!partFile.renameTo(target)) {
                partFile.copyTo(target, overwrite = true)
                partFile.delete()
            }
            target
        } else {
            partFile.delete()
            null
        }
    }.getOrNull()
}

private fun shareKaraokeAudioFile(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = if (file.name.endsWith(".wav", ignoreCase = true)) "audio/wav" else "audio/mp4"
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "分享 K 歌作品"))
    }
}
