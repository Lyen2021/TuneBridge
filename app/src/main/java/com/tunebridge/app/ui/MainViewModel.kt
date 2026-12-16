package com.tunebridge.app.ui

import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tunebridge.app.TuneBridgeApplication
import com.tunebridge.app.data.ErrorMessageMapper
import com.tunebridge.app.data.apple.AppleMusicApiClient
import com.tunebridge.app.data.local.MigrationTrackEntity
import com.tunebridge.app.data.qq.PlaylistFileParser
import com.tunebridge.app.data.qq.QqMusicClient
import com.tunebridge.app.domain.model.AppleCredentials
import com.tunebridge.app.domain.model.ApplePlaylistSummary
import com.tunebridge.app.domain.model.CatalogTrack
import com.tunebridge.app.domain.model.MigrationDirection
import com.tunebridge.app.domain.model.MigrationStatus
import com.tunebridge.app.domain.model.QqCredentials
import com.tunebridge.app.domain.model.SourceTrack
import com.tunebridge.app.service.MigrationForegroundService
import com.tunebridge.app.service.MigrationRuntimeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DashboardUiState(
    val direction: MigrationDirection = MigrationDirection.QQ_TO_APPLE,
    val qqLoggedIn: Boolean = false,
    val qqUin: String = "",
    val appleLoggedIn: Boolean = false,
    val appleStorefront: String = "cn",
    val createPlaylist: Boolean = true,
    val isFetchingQqLiked: Boolean = false,
    val isImportingShareLink: Boolean = false,
    val isImportingLocalFile: Boolean = false,
    val isLoadingApplePlaylists: Boolean = false,
    val isFetchingApplePlaylist: Boolean = false,
    val applePlaylists: List<ApplePlaylistSummary> = emptyList(),
    val showApplePlaylistPicker: Boolean = false,
    val showNotificationPermissionHint: Boolean = false,
    val bannerMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TuneBridgeApplication
    private val credentialStore = app.credentialStore
    private val dao = app.database.migrationDao()
    private val qqClient = app.qqMusicClient
    private val appleClient = app.appleMusicApiClient

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    val tracks: StateFlow<List<MigrationTrackEntity>> = _uiState
        .map { it.direction.name }
        .distinctUntilChanged()
        .flatMapLatest { dirName -> dao.observeByDirection(dirName) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val runtimeState: StateFlow<MigrationRuntimeState> = MigrationForegroundService.runtimeState

    // 供配置变更（旋屏/深浅色切换）期间无损保留登录页 WebView 状态，退出登录页时清除
    private val webViewStateCache = mutableMapOf<AuthPlatform, Bundle>()

    init {
        viewModelScope.launch {
            refreshCredentialStateInternal()
        }
    }

    fun hasRequestedNotificationPermission(): Boolean {
        return credentialStore.hasRequestedNotificationPermission()
    }

    fun markNotificationPermissionRequested() {
        credentialStore.markNotificationPermissionRequested()
    }

    fun onNotificationPermissionChanged(granted: Boolean) {
        if (granted) {
            _uiState.update { it.copy(showNotificationPermissionHint = false) }
        }
    }

    fun dismissNotificationPermissionHint() {
        _uiState.update { it.copy(showNotificationPermissionHint = false) }
    }

    fun saveWebViewState(platform: AuthPlatform, state: Bundle) {
        webViewStateCache[platform] = state
    }

    fun consumeWebViewState(platform: AuthPlatform): Bundle? {
        return webViewStateCache.remove(platform)
    }

    fun clearWebViewState(platform: AuthPlatform) {
        webViewStateCache.remove(platform)
    }

    fun refreshCredentialState() {
        viewModelScope.launch {
            refreshCredentialStateInternal()
        }
    }

    private suspend fun refreshCredentialStateInternal() {
        val qq = credentialStore.getQqCredentials()
        val apple = credentialStore.getAppleCredentials()
        _uiState.update {
            it.copy(
                qqLoggedIn = qq?.isValid == true,
                qqUin = qq?.uin.orEmpty(),
                appleLoggedIn = apple?.isValid == true,
                appleStorefront = apple?.storefront ?: "cn"
            )
        }
    }

    fun setDirection(direction: MigrationDirection) {
        if (runtimeState.value.isRunning) {
            setBanner("请先暂停当前正在运行的迁移任务，再切换迁移方向")
            return
        }
        _uiState.update {
            it.copy(
                direction = direction,
                bannerMessage = null
            )
        }
    }

    fun onQqCredentialsCaptured(credentials: QqCredentials) {
        viewModelScope.launch {
            credentialStore.saveQqCredentials(credentials)
            refreshCredentialStateInternal()
            setBanner("QQ 音乐登录成功 (${credentials.uin})")
        }
    }

    fun onAppleCredentialsCaptured(credentials: AppleCredentials) {
        viewModelScope.launch {
            credentialStore.saveAppleCredentials(credentials)
            refreshCredentialStateInternal()
            setBanner("Apple Music 登录成功！已自动获取网页端授权凭证")
        }
    }

    fun setCreatePlaylist(enabled: Boolean) {
        _uiState.update { it.copy(createPlaylist = enabled) }
    }

    fun fetchQqLikedSongs() {
        viewModelScope.launch {
            val creds = credentialStore.getQqCredentials()
            if (creds == null || !creds.isValid) {
                setBanner("请先登录 QQ 音乐")
                return@launch
            }
            _uiState.update { it.copy(isFetchingQqLiked = true, bannerMessage = null) }
            val result = qqClient.fetchLikedPlaylist(creds)
            result.onSuccess { list ->
                saveSourceTracks(list, MigrationDirection.QQ_TO_APPLE)
                setBanner("成功加载 QQ 音乐「我喜欢」共 ${list.size} 首歌曲")
            }.onFailure { err ->
                setBanner("拉取失败：${ErrorMessageMapper.toUserMessage(err)}")
            }
            _uiState.update { it.copy(isFetchingQqLiked = false) }
        }
    }

    fun openApplePlaylistPicker() {
        viewModelScope.launch {
            val creds = credentialStore.getAppleCredentials()
            if (creds == null || !creds.isValid) {
                setBanner("请先登录 Apple Music 账号")
                return@launch
            }
            _uiState.update {
                it.copy(
                    isLoadingApplePlaylists = true,
                    showApplePlaylistPicker = true,
                    bannerMessage = null
                )
            }
            val result = appleClient.fetchLibraryPlaylists(creds)
            result.onSuccess { playlists ->
                _uiState.update {
                    it.copy(
                        applePlaylists = playlists,
                        isLoadingApplePlaylists = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingApplePlaylists = false,
                        showApplePlaylistPicker = false
                    )
                }
                setBanner("获取 Apple Music 歌单列表失败：${ErrorMessageMapper.toUserMessage(err)}")
            }
        }
    }

    fun dismissApplePlaylistPicker() {
        _uiState.update { it.copy(showApplePlaylistPicker = false) }
    }

    fun fetchApplePlaylistSongs(playlist: ApplePlaylistSummary) {
        viewModelScope.launch {
            val creds = credentialStore.getAppleCredentials()
            if (creds == null || !creds.isValid) {
                setBanner("请先登录 Apple Music 账号")
                return@launch
            }
            _uiState.update {
                it.copy(
                    showApplePlaylistPicker = false,
                    isFetchingApplePlaylist = true,
                    bannerMessage = null
                )
            }
            val result = appleClient.fetchPlaylistSongs(creds, playlist.id)
            result.onSuccess { list ->
                if (list.isEmpty()) {
                    setBanner("歌单「${playlist.name}」中没有找到歌曲")
                } else {
                    saveSourceTracks(list, MigrationDirection.APPLE_TO_QQ)
                    setBanner("已加载 Apple Music「${playlist.name}」共 ${list.size} 首歌曲")
                }
            }.onFailure { err ->
                setBanner("读取 Apple Music 歌单失败：${ErrorMessageMapper.toUserMessage(err)}")
            }
            _uiState.update { it.copy(isFetchingApplePlaylist = false) }
        }
    }

    fun importFromShareLink(url: String) {
        if (url.isBlank()) {
            setBanner("请输入歌单分享链接或纯数字歌单 ID")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingShareLink = true, bannerMessage = null) }
            val cookie = credentialStore.getQqCredentials()?.cookieHeader.orEmpty()
            val result = qqClient.fetchFromShareUrl(url, cookie)
            result.onSuccess { list ->
                saveSourceTracks(list, MigrationDirection.QQ_TO_APPLE)
                setBanner("通过分享链接加载了 ${list.size} 首歌曲")
            }.onFailure { err ->
                setBanner("链接解析失败：${ErrorMessageMapper.toUserMessage(err)}")
            }
            _uiState.update { it.copy(isImportingShareLink = false) }
        }
    }

    fun importFromFileUri(uri: Uri, fileName: String) {
        val activeDir = _uiState.value.direction
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingLocalFile = true, bannerMessage = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val content = app.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                        it.readText()
                    } ?: error("无法读取文件内容")
                    PlaylistFileParser.parse(content, fileName)
                }
            }
            result.onSuccess { list ->
                if (list.isEmpty()) {
                    setBanner("文件中未解析出有效歌曲，请检查格式 (JSON/CSV/TXT)")
                } else {
                    saveSourceTracks(list, activeDir)
                    setBanner("从本地文件导入了 ${list.size} 首歌曲")
                }
            }.onFailure { err ->
                setBanner("文件解析失败：${ErrorMessageMapper.toUserMessage(err)}")
            }
            _uiState.update { it.copy(isImportingLocalFile = false) }
        }
    }

    private suspend fun saveSourceTracks(list: List<SourceTrack>, direction: MigrationDirection) {
        withContext(Dispatchers.IO) {
            dao.insertIgnore(list.map { MigrationTrackEntity.fromSourceTrack(it, direction) })
        }
    }

    fun startMigration(hasNotificationPermission: Boolean) {
        val dir = _uiState.value.direction
        val createPlaylist = _uiState.value.createPlaylist
        viewModelScope.launch {
            if (!hasNotificationPermission) {
                _uiState.update { it.copy(showNotificationPermissionHint = true) }
            }
            if (dir == MigrationDirection.QQ_TO_APPLE) {
                val apple = credentialStore.getAppleCredentials()
                if (apple == null || !apple.isValid) {
                    setBanner("请先登录 Apple Music 账号")
                    return@launch
                }
            } else {
                val qq = credentialStore.getQqCredentials()
                if (qq == null || !qq.isValid) {
                    setBanner("请先登录 QQ 音乐账号")
                    return@launch
                }
            }
            if (tracks.value.isEmpty()) {
                setBanner("歌单列表为空，请先加载源歌单或导入本地文件")
                return@launch
            }
            // 未开启通知权限时仅展示非阻塞提示，不阻断迁移启动
            MigrationForegroundService.start(app, dir, createPlaylist)
        }
    }

    fun stopMigration() {
        MigrationForegroundService.stop(app)
    }

    fun retryFailedTracks() {
        val dir = _uiState.value.direction
        viewModelScope.launch(Dispatchers.IO) {
            dao.resetFailedToPending(dir.name)
            withContext(Dispatchers.Main) {
                setBanner("已重置失败/未匹配曲目，点击「开始全自动导入」即可重试")
            }
        }
    }

    fun confirmCandidateAndImport(entity: MigrationTrackEntity, candidate: CatalogTrack) {
        val dir = entity.migrationDirection()
        viewModelScope.launch {
            val result = runCatching {
                when (dir) {
                    MigrationDirection.QQ_TO_APPLE -> {
                        val creds = credentialStore.getAppleCredentials()
                            ?: error("Apple Music 登录态无效，请重新登录")
                        appleClient.addSongToLibrary(creds, candidate.id)
                        if (_uiState.value.createPlaylist) {
                            val playlistId = appleClient.ensurePlaylist(
                                creds,
                                AppleMusicApiClient.DEFAULT_PLAYLIST_NAME
                            )
                            appleClient.addSongsToPlaylist(creds, playlistId, listOf(candidate.id))
                        }
                    }
                    MigrationDirection.APPLE_TO_QQ -> {
                        val creds = credentialStore.getQqCredentials()
                            ?: error("QQ 音乐登录态无效，请重新登录")
                        val targetPlaylist = qqClient.ensureTargetPlaylist(
                            credentials = creds,
                            createPlaylist = _uiState.value.createPlaylist,
                            playlistName = QqMusicClient.DEFAULT_IMPORT_PLAYLIST_NAME
                        )
                        qqClient.addSongsToPlaylist(creds, targetPlaylist.dirId, listOf(candidate.id))
                    }
                }
            }
            result.onSuccess {
                withContext(Dispatchers.IO) {
                    dao.updateMatchResult(
                        sourceId = entity.sourceId,
                        status = MigrationStatus.IMPORTED.name,
                        confidence = entity.confidence,
                        matchedTargetId = candidate.id,
                        matchedTitle = candidate.title,
                        matchedArtist = candidate.artistName,
                        candidatesJson = entity.candidatesJson,
                        errorMessage = null
                    )
                }
                setBanner("已手动确认并导入: ${candidate.title}")
            }.onFailure { err ->
                setBanner("手动导入失败：${ErrorMessageMapper.toUserMessage(err)}")
            }
        }
    }

    fun clearAllCredentials() {
        viewModelScope.launch {
            credentialStore.clearAll()
            refreshCredentialStateInternal()
            setBanner("已清除本地保存的所有登录态与凭证")
        }
    }

    fun clearTrackRecords() {
        val dir = _uiState.value.direction
        viewModelScope.launch(Dispatchers.IO) {
            dao.clearByDirection(dir.name)
            withContext(Dispatchers.Main) {
                setBanner("已清空当前方向的本地迁移任务列表")
            }
        }
    }

    fun buildUnmatchedReportText(): String {
        val unmatched = tracks.value.filter {
            val st = it.migrationStatus()
            st == MigrationStatus.NO_MATCH || st == MigrationStatus.FAILED || st == MigrationStatus.NEEDS_REVIEW
        }
        val dirLabel = if (_uiState.value.direction == MigrationDirection.QQ_TO_APPLE) {
            "QQ音乐 → Apple Music"
        } else {
            "Apple Music → QQ音乐"
        }
        if (unmatched.isEmpty()) return "[$dirLabel] 所有歌曲均已成功匹配并导入！"
        return buildString {
            appendLine("# TuneBridge 未完成/待确认曲目清单 [$dirLabel] (${unmatched.size} 首)")
            unmatched.forEachIndexed { index, item ->
                val src = item.toSourceTrack()
                appendLine("${index + 1}. ${src.title} - ${src.displayArtist} [${item.status}]")
            }
        }
    }

    fun setBanner(msg: String?) {
        _uiState.update { it.copy(bannerMessage = msg) }
    }
}
