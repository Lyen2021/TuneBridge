package com.tunebridge.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.tunebridge.app.MainActivity
import com.tunebridge.app.R
import com.tunebridge.app.TuneBridgeApplication
import com.tunebridge.app.data.ErrorMessageMapper
import com.tunebridge.app.data.apple.AppleAuthExpiredException
import com.tunebridge.app.data.apple.AppleMusicApiClient
import com.tunebridge.app.data.local.MigrationTrackEntity
import com.tunebridge.app.data.qq.QqAuthExpiredException
import com.tunebridge.app.data.qq.QqMusicClient
import com.tunebridge.app.domain.matching.TextNormalizer
import com.tunebridge.app.domain.model.MatchConfidence
import com.tunebridge.app.domain.model.MigrationDirection
import com.tunebridge.app.domain.model.MigrationStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class MigrationRuntimeState(
    val isRunning: Boolean = false,
    val activeDirection: MigrationDirection = MigrationDirection.QQ_TO_APPLE,
    val totalCount: Int = 0,
    val processedCount: Int = 0,
    val currentTrackLabel: String = "",
    val statusMessage: String = "就绪",
    val lastError: String? = null
)

class MigrationForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var migrationJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                migrationJob?.cancel()
                _runtimeState.value = _runtimeState.value.copy(
                    isRunning = false,
                    statusMessage = "已暂停，下次可从断点继续"
                )
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                if (migrationJob?.isActive == true) {
                    return START_STICKY
                }
                val createPlaylist = intent.getBooleanExtra(EXTRA_CREATE_PLAYLIST, true)
                val directionName = intent.getStringExtra(EXTRA_DIRECTION)
                    ?: MigrationDirection.QQ_TO_APPLE.name
                val direction = runCatching { MigrationDirection.valueOf(directionName) }
                    .getOrDefault(MigrationDirection.QQ_TO_APPLE)

                startAsForeground("正在准备导入任务...")
                migrationJob = serviceScope.launch {
                    when (direction) {
                        MigrationDirection.QQ_TO_APPLE -> runQqToAppleLoop(createPlaylist)
                        MigrationDirection.APPLE_TO_QQ -> runAppleToQqLoop(createPlaylist)
                    }
                }
            }
        }
        return START_STICKY
    }

    private suspend fun runQqToAppleLoop(createPlaylist: Boolean) {
        val app = application as TuneBridgeApplication
        val dao = app.database.migrationDao()
        val appleClient = app.appleMusicApiClient
        val matcher = app.trackMatcher
        val direction = MigrationDirection.QQ_TO_APPLE

        try {
            val appleCreds = app.credentialStore.getAppleCredentials()
                ?: error("未检测到 Apple Music 登录态，请先登录")

            _runtimeState.value = MigrationRuntimeState(
                isRunning = true,
                activeDirection = direction,
                statusMessage = "正在同步 Apple Music 账号地区与已有资料库..."
            )
            updateNotification("正在同步 Apple Music 资料库以进行增量去重...", 0, 0)

            val detectedStorefront = appleClient.detectStorefront(appleCreds).getOrDefault(appleCreds.storefront)
            val activeCreds = if (detectedStorefront != appleCreds.storefront) {
                appleCreds.copy(storefront = detectedStorefront).also {
                    app.credentialStore.saveAppleCredentials(it)
                }
            } else {
                appleCreds
            }

            val existingCatalogIds = appleClient.fetchLibraryCatalogIds(activeCreds).toMutableSet()
            val targetPlaylistId = if (createPlaylist) {
                appleClient.ensurePlaylist(activeCreds, AppleMusicApiClient.DEFAULT_PLAYLIST_NAME)
            } else {
                null
            }

            val allTracks = dao.getAllByDirection(direction.name)
            val pendingTracks = dao.getRunnableTracks(direction.name)
            val total = allTracks.size
            var processed = total - pendingTracks.size

            _runtimeState.value = MigrationRuntimeState(
                isRunning = true,
                activeDirection = direction,
                totalCount = total,
                processedCount = processed,
                statusMessage = "开始匹配与导入 Apple Music（共 ${pendingTracks.size} 首待处理）"
            )

            val pendingPlaylistSongIds = mutableListOf<String>()

            for (entity in pendingTracks) {
                val source = entity.toSourceTrack()
                _runtimeState.value = _runtimeState.value.copy(
                    currentTrackLabel = "${source.title} - ${source.displayArtist}",
                    processedCount = processed,
                    statusMessage = "正在处理 ($processed/$total): ${source.title}"
                )
                updateNotification("导入到 Apple Music: ${source.title}", processed, total)

                try {
                    val primaryQuery = "${source.title} ${source.artists.firstOrNull().orEmpty()}".trim()
                    var searchResults = appleClient.searchSongs(activeCreds, primaryQuery)

                    if (searchResults.isEmpty()) {
                        val cleanedTitle = TextNormalizer.normalizeTitle(source.title).core
                        if (cleanedTitle.isNotBlank() && cleanedTitle != source.title) {
                            searchResults = appleClient.searchSongs(activeCreds, cleanedTitle)
                        }
                    }

                    val eval = matcher.evaluate(source, searchResults)
                    val encodedCandidates = MigrationTrackEntity.encodeCandidates(eval.candidates)

                    when (eval.confidence) {
                        MatchConfidence.HIGH -> {
                            val best = eval.bestCandidate!!.track
                            val isDuplicate = existingCatalogIds.contains(best.id)
                            if (!isDuplicate) {
                                appleClient.addSongToLibrary(activeCreds, best.id)
                                existingCatalogIds += best.id
                            }
                            if (targetPlaylistId != null) {
                                pendingPlaylistSongIds += best.id
                                if (pendingPlaylistSongIds.size >= 10) {
                                    appleClient.addSongsToPlaylist(
                                        activeCreds,
                                        targetPlaylistId,
                                        pendingPlaylistSongIds.toList()
                                    )
                                    pendingPlaylistSongIds.clear()
                                }
                            }
                            dao.updateMatchResult(
                                sourceId = entity.sourceId,
                                status = if (isDuplicate) {
                                    MigrationStatus.SKIPPED_DUPLICATE.name
                                } else {
                                    MigrationStatus.IMPORTED.name
                                },
                                confidence = eval.confidence.name,
                                matchedTargetId = best.id,
                                matchedTitle = best.title,
                                matchedArtist = best.artistName,
                                candidatesJson = encodedCandidates,
                                errorMessage = null
                            )
                        }
                        MatchConfidence.MEDIUM, MatchConfidence.LOW -> {
                            dao.updateMatchResult(
                                sourceId = entity.sourceId,
                                status = MigrationStatus.NEEDS_REVIEW.name,
                                confidence = eval.confidence.name,
                                matchedTargetId = eval.bestCandidate?.track?.id,
                                matchedTitle = eval.bestCandidate?.track?.title,
                                matchedArtist = eval.bestCandidate?.track?.artistName,
                                candidatesJson = encodedCandidates,
                                errorMessage = null
                            )
                        }
                        MatchConfidence.NONE -> {
                            dao.updateMatchResult(
                                sourceId = entity.sourceId,
                                status = MigrationStatus.NO_MATCH.name,
                                confidence = MatchConfidence.NONE.name,
                                matchedTargetId = null,
                                matchedTitle = null,
                                matchedArtist = null,
                                candidatesJson = encodedCandidates,
                                errorMessage = "Apple Music 目录未找到匹配曲目"
                            )
                        }
                    }
                } catch (authEx: AppleAuthExpiredException) {
                    throw authEx
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    dao.updateMatchResult(
                        sourceId = entity.sourceId,
                        status = MigrationStatus.FAILED.name,
                        confidence = entity.confidence,
                        matchedTargetId = entity.matchedTargetId,
                        matchedTitle = entity.matchedTitle,
                        matchedArtist = entity.matchedArtist,
                        candidatesJson = entity.candidatesJson,
                        errorMessage = ErrorMessageMapper.toUserMessage(e, "网络或写入异常")
                    )
                }

                processed++
                delay(260L)
            }

            if (targetPlaylistId != null && pendingPlaylistSongIds.isNotEmpty()) {
                appleClient.addSongsToPlaylist(
                    activeCreds,
                    targetPlaylistId,
                    pendingPlaylistSongIds.toList()
                )
            }

            _runtimeState.value = MigrationRuntimeState(
                isRunning = false,
                activeDirection = direction,
                totalCount = total,
                processedCount = total,
                currentTrackLabel = "",
                statusMessage = "已全部导入 Apple Music！如有待确认曲目可在「待处理」页核对"
            )
            updateNotification("Apple Music 迁移完成 ($total/$total)", total, total)
        } catch (ce: CancellationException) {
            _runtimeState.value = _runtimeState.value.copy(
                isRunning = false,
                statusMessage = "任务已暂停，可随时从断点继续"
            )
        } catch (e: Exception) {
            val friendlyMsg = ErrorMessageMapper.toUserMessage(e, "网络或服务异常")
            _runtimeState.value = _runtimeState.value.copy(
                isRunning = false,
                statusMessage = "导入中断: $friendlyMsg",
                lastError = friendlyMsg
            )
            updateNotification("导入中断: $friendlyMsg", 0, 0)
        } finally {
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
    }

    private suspend fun runAppleToQqLoop(createPlaylist: Boolean) {
        val app = application as TuneBridgeApplication
        val dao = app.database.migrationDao()
        val qqClient = app.qqMusicClient
        val matcher = app.trackMatcher
        val direction = MigrationDirection.APPLE_TO_QQ

        try {
            val qqCreds = app.credentialStore.getQqCredentials()
                ?: error("未检测到 QQ 音乐登录态，请先登录")

            _runtimeState.value = MigrationRuntimeState(
                isRunning = true,
                activeDirection = direction,
                statusMessage = "正在准备 QQ 音乐目标歌单并同步已有曲目..."
            )
            updateNotification("正在准备 QQ 音乐目标歌单...", 0, 0)

            val targetPlaylist = qqClient.ensureTargetPlaylist(
                credentials = qqCreds,
                createPlaylist = createPlaylist,
                playlistName = QqMusicClient.DEFAULT_IMPORT_PLAYLIST_NAME
            )
            val existingSongMids = qqClient.fetchExistingSongMids(qqCreds, targetPlaylist.dissId).toMutableSet()

            val allTracks = dao.getAllByDirection(direction.name)
            val pendingTracks = dao.getRunnableTracks(direction.name)
            val total = allTracks.size
            var processed = total - pendingTracks.size

            _runtimeState.value = MigrationRuntimeState(
                isRunning = true,
                activeDirection = direction,
                totalCount = total,
                processedCount = processed,
                statusMessage = "开始匹配并写入 QQ 音乐「${targetPlaylist.name}」（共 ${pendingTracks.size} 首）"
            )

            val pendingBatchMids = mutableListOf<String>()
            val pendingBatchEntityIds = mutableListOf<String>()

            for (entity in pendingTracks) {
                val source = entity.toSourceTrack()
                _runtimeState.value = _runtimeState.value.copy(
                    currentTrackLabel = "${source.title} - ${source.displayArtist}",
                    processedCount = processed,
                    statusMessage = "正在处理 ($processed/$total): ${source.title}"
                )
                updateNotification("导入到 QQ 音乐: ${source.title}", processed, total)

                try {
                    val primaryQuery = "${source.title} ${source.artists.firstOrNull().orEmpty()}".trim()
                    var searchResults = qqClient.searchSongs(qqCreds, primaryQuery)

                    if (searchResults.isEmpty()) {
                        val cleanedTitle = TextNormalizer.normalizeTitle(source.title).core
                        if (cleanedTitle.isNotBlank() && cleanedTitle != source.title) {
                            searchResults = qqClient.searchSongs(qqCreds, cleanedTitle)
                        }
                    }

                    val eval = matcher.evaluate(source, searchResults)
                    val encodedCandidates = MigrationTrackEntity.encodeCandidates(eval.candidates)

                    when (eval.confidence) {
                        MatchConfidence.HIGH -> {
                            val best = eval.bestCandidate!!.track
                            val isDuplicate = existingSongMids.contains(best.id)
                            if (isDuplicate) {
                                dao.updateMatchResult(
                                    sourceId = entity.sourceId,
                                    status = MigrationStatus.SKIPPED_DUPLICATE.name,
                                    confidence = eval.confidence.name,
                                    matchedTargetId = best.id,
                                    matchedTitle = best.title,
                                    matchedArtist = best.artistName,
                                    candidatesJson = encodedCandidates,
                                    errorMessage = null
                                )
                            } else {
                                pendingBatchMids += best.id
                                pendingBatchEntityIds += entity.sourceId
                                existingSongMids += best.id

                                dao.updateMatchResult(
                                    sourceId = entity.sourceId,
                                    status = MigrationStatus.IMPORTED.name,
                                    confidence = eval.confidence.name,
                                    matchedTargetId = best.id,
                                    matchedTitle = best.title,
                                    matchedArtist = best.artistName,
                                    candidatesJson = encodedCandidates,
                                    errorMessage = null
                                )

                                if (pendingBatchMids.size >= 10) {
                                    qqClient.addSongsToPlaylist(qqCreds, targetPlaylist.dirId, pendingBatchMids.toList())
                                    pendingBatchMids.clear()
                                    pendingBatchEntityIds.clear()
                                }
                            }
                        }
                        MatchConfidence.MEDIUM, MatchConfidence.LOW -> {
                            dao.updateMatchResult(
                                sourceId = entity.sourceId,
                                status = MigrationStatus.NEEDS_REVIEW.name,
                                confidence = eval.confidence.name,
                                matchedTargetId = eval.bestCandidate?.track?.id,
                                matchedTitle = eval.bestCandidate?.track?.title,
                                matchedArtist = eval.bestCandidate?.track?.artistName,
                                candidatesJson = encodedCandidates,
                                errorMessage = null
                            )
                        }
                        MatchConfidence.NONE -> {
                            dao.updateMatchResult(
                                sourceId = entity.sourceId,
                                status = MigrationStatus.NO_MATCH.name,
                                confidence = MatchConfidence.NONE.name,
                                matchedTargetId = null,
                                matchedTitle = null,
                                matchedArtist = null,
                                candidatesJson = encodedCandidates,
                                errorMessage = "QQ 音乐曲库未找到匹配曲目"
                            )
                        }
                    }
                } catch (authEx: QqAuthExpiredException) {
                    throw authEx
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    dao.updateMatchResult(
                        sourceId = entity.sourceId,
                        status = MigrationStatus.FAILED.name,
                        confidence = entity.confidence,
                        matchedTargetId = entity.matchedTargetId,
                        matchedTitle = entity.matchedTitle,
                        matchedArtist = entity.matchedArtist,
                        candidatesJson = entity.candidatesJson,
                        errorMessage = ErrorMessageMapper.toUserMessage(e, "网络或写入异常")
                    )
                }

                processed++
                delay(280L)
            }

            if (pendingBatchMids.isNotEmpty()) {
                qqClient.addSongsToPlaylist(qqCreds, targetPlaylist.dirId, pendingBatchMids.toList())
            }

            _runtimeState.value = MigrationRuntimeState(
                isRunning = false,
                activeDirection = direction,
                totalCount = total,
                processedCount = total,
                currentTrackLabel = "",
                statusMessage = "已全部导入 QQ 音乐「${targetPlaylist.name}」！如有待确认曲目可在「待处理」页核对"
            )
            updateNotification("QQ 音乐迁移完成 ($total/$total)", total, total)
        } catch (ce: CancellationException) {
            _runtimeState.value = _runtimeState.value.copy(
                isRunning = false,
                statusMessage = "任务已暂停，可随时从断点继续"
            )
        } catch (e: Exception) {
            val friendlyMsg = ErrorMessageMapper.toUserMessage(e, "网络或服务异常")
            _runtimeState.value = _runtimeState.value.copy(
                isRunning = false,
                statusMessage = "导入中断: $friendlyMsg",
                lastError = friendlyMsg
            )
            updateNotification("导入中断: $friendlyMsg", 0, 0)
        } finally {
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
    }

    private fun startAsForeground(contentText: String) {
        val notification = buildNotification(contentText, 0, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(contentText: String, progress: Int, max: Int) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(contentText, progress, max))
    }

    private fun buildNotification(contentText: String, progress: Int, max: Int): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("TuneBridge 歌单自动迁移")
            .setContentText(contentText)
            .setContentIntent(openAppIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(_runtimeState.value.isRunning)

        if (max > 0) {
            builder.setProgress(max, progress, false)
        }
        return builder.build()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        private const val CHANNEL_ID = "tunebridge_migration_channel"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.tunebridge.app.ACTION_START_MIGRATION"
        const val ACTION_STOP = "com.tunebridge.app.ACTION_STOP_MIGRATION"
        const val EXTRA_CREATE_PLAYLIST = "extra_create_playlist"
        const val EXTRA_DIRECTION = "extra_direction"

        private val _runtimeState = MutableStateFlow(MigrationRuntimeState())
        val runtimeState: StateFlow<MigrationRuntimeState> = _runtimeState.asStateFlow()

        fun start(
            context: Context,
            direction: MigrationDirection,
            createPlaylist: Boolean = true
        ) {
            val intent = Intent(context, MigrationForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_DIRECTION, direction.name)
                putExtra(EXTRA_CREATE_PLAYLIST, createPlaylist)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, MigrationForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
