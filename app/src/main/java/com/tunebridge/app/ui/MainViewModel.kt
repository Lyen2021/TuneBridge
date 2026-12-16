package com.tunebridge.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tunebridge.app.TuneBridgeApplication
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DashboardUiState(
    val direction: MigrationDirection = MigrationDirection.QQ_TO_APPLE,
    val qqLoggedIn: Boolean = false,
    val qqUin: String = "",
    val appleLoggedIn: Boolean = false,
    val appleStorefront: String = "cn",
    val createPlaylist: Boolean = true,
    val isFetchingSource: Boolean = false,
    val isLoadingApplePlaylists: Boolean = false,
    val applePlaylists: List<ApplePlaylistSummary> = emptyList(),
    val showApplePlaylistPicker: Boolean = false,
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

    init {
        refreshCredentialState()
    }

    fun refreshCredentialState() {
        val qq = credentialStore.getQqCredentials()
        val apple = credentialStore.getAppleCredentials()
        _uiState.value = _uiState.value.copy(
            qqLoggedIn = qq?.isValid == true,
            qqUin = qq?.uin.orEmpty(),
            appleLoggedIn = apple?.isValid == true,
            appleStorefront = apple?.storefront ?: "cn"
        )
    }

    fun setDirection(direction: MigrationDirection) {
        if (runtimeState.value.isRunning) {
            setBanner("请先暂停当前正在运行的迁移任务，再切换迁移方向")
            return
        }
        _uiState.value = _uiState.value.copy(
            direction = direction,
            bannerMessage = null
        )
    }

    fun onQqCredentialsCaptured(credentials: QqCredentials) {
        credentialStore.saveQqCredentials(credentials)
        refreshCredentialState()
        setBanner("QQ 音乐登录成功 (${credentials.uin})")
    }

    fun onAppleCredentialsCaptured(credentials: AppleCredentials) {
        credentialStore.saveAppleCredentials(credentials)
        refreshCredentialState()
        setBanner("Apple Music 登录成功！已自动获取网页端授权凭证")
    }

    fun setCreatePlaylist(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(createPlaylist = enabled)
    }

    fun fetchQqLikedSongs() {
        val creds = credentialStore.getQqCredentials()
        if (creds == null || !creds.isValid) {
            setBanner("请先登录 QQ 音乐")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isFetchingSource = true, bannerMessage = null)
            val result = qqClient.fetchLikedPlaylist(creds)
            result.onSuccess { list ->
                saveSourceTracks(list, MigrationDirection.QQ_TO_APPLE)
                setBanner("成功加载 QQ 音乐「我喜欢」共 ${list.size} 首歌曲")
            }.onFailure { err ->
                setBanner("拉取失败: ${err.message}")
            }
            _uiState.value = _uiState.value.copy(isFetchingSource = false)
        }
    }

    fun openApplePlaylistPicker() {
        val creds = credentialStore.getAppleCredentials()
        if (creds == null || !creds.isValid) {
            setBanner("请先登录 Apple Music 账号")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoadingApplePlaylists = true,
                showApplePlaylistPicker = true,
                bannerMessage = null
            )
            val result = appleClient.fetchLibraryPlaylists(creds)
            result.onSuccess { playlists ->
                _uiState.value = _uiState.value.copy(
                    applePlaylists = playlists,
                    isLoadingApplePlaylists = false
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isLoadingApplePlaylists = false,
                    showApplePlaylistPicker = false
                )
                setBanner("获取 Apple Music 歌单列表失败: ${err.message}")
            }
        }
    }

    fun dismissApplePlaylistPicker() {
        _uiState.value = _uiState.value.copy(showApplePlaylistPicker = false)
    }

    fun fetchApplePlaylistSongs(playlist: ApplePlaylistSummary) {
        val creds = credentialStore.getAppleCredentials()
        if (creds == null || !creds.isValid) {
            setBanner("请先登录 Apple Music 账号")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                showApplePlaylistPicker = false,
                isFetchingSource = true,
                bannerMessage = null
            )
            val result = appleClient.fetchPlaylistSongs(creds, playlist.id)
            result.onSuccess { list ->
                if (list.isEmpty()) {
                    setBanner("歌单「${playlist.name}」中没有找到歌曲")
                } else {
                    saveSourceTracks(list, MigrationDirection.APPLE_TO_QQ)
                    setBanner("已加载 Apple Music「${playlist.name}」共 ${list.size} 首歌曲")
                }
            }.onFailure { err ->
                setBanner("读取 Apple Music 歌单失败: ${err.message}")
            }
            _uiState.value = _uiState.value.copy(isFetchingSource = false)
        }
    }

    fun importFromShareLink(url: String) {
        if (url.isBlank()) {
            setBanner("请输入歌单分享链接")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isFetchingSource = true, bannerMessage = null)
            val cookie = credentialStore.getQqCredentials()?.cookieHeader.orEmpty()
            val result = qqClient.fetchFromShareUrl(url, cookie)
            result.onSuccess { list ->
                saveSourceTracks(list, MigrationDirection.QQ_TO_APPLE)
                setBanner("通过分享链接加载了 ${list.size} 首歌曲")
            }.onFailure { err ->
                setBanner("链接解析失败: ${err.message}")
            }
            _uiState.value = _uiState.value.copy(isFetchingSource = false)
        }
    }

    fun importFromFileUri(uri: Uri, fileName: String) {
        val activeDir = _uiState.value.direction
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isFetchingSource = true, bannerMessage = null)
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
                setBanner("文件解析失败: ${err.message}")
            }
            _uiState.value = _uiState.value.copy(isFetchingSource = false)
        }
    }

    private suspend fun saveSourceTracks(list: List<SourceTrack>, direction: MigrationDirection) {
        withContext(Dispatchers.IO) {
            dao.insertIgnore(list.map { MigrationTrackEntity.fromSourceTrack(it, direction) })
        }
    }

    fun startMigration() {
        val dir = _uiState.value.direction
        if (dir == MigrationDirection.QQ_TO_APPLE) {
            val apple = credentialStore.getAppleCredentials()
            if (apple == null || !apple.isValid) {
                setBanner("请先登录 Apple Music 账号")
                return
            }
        } else {
            val qq = credentialStore.getQqCredentials()
            if (qq == null || !qq.isValid) {
                setBanner("请先登录 QQ 音乐账号")
                return
            }
        }
        if (tracks.value.isEmpty()) {
            setBanner("歌单列表为空，请先加载源歌单或导入本地文件")
            return
        }
        MigrationForegroundService.start(app, dir, _uiState.value.createPlaylist)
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
                setBanner("手动导入失败: ${err.message}")
            }
        }
    }

    fun clearAllCredentials() {
        credentialStore.clearAll()
        refreshCredentialState()
        setBanner("已清除本地保存的所有登录态与凭证")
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
        _uiState.value = _uiState.value.copy(bannerMessage = msg)
    }
}
