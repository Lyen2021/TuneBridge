package com.tunebridge.app.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunebridge.app.data.local.MigrationTrackEntity
import com.tunebridge.app.domain.model.ApplePlaylistSummary
import com.tunebridge.app.domain.model.MigrationDirection
import com.tunebridge.app.domain.model.MigrationStatus
import com.tunebridge.app.service.MigrationRuntimeState
import com.tunebridge.app.ui.theme.AmbientGlassBackground
import com.tunebridge.app.ui.theme.IosDivider
import com.tunebridge.app.ui.theme.IosGlassCard
import com.tunebridge.app.ui.theme.IosSectionHeader
import com.tunebridge.app.ui.theme.IosSegmentedControl
import com.tunebridge.app.ui.theme.LocalIosColors

private data class MigrationStats(
    val imported: Int,
    val skipped: Int,
    val review: Int,
    val failed: Int
)

@Composable
fun DashboardScreen(
    uiState: DashboardUiState,
    runtimeState: MigrationRuntimeState,
    tracks: List<MigrationTrackEntity>,
    openShareLinkRequest: Boolean = false,
    onShareLinkRequestConsumed: () -> Unit = {},
    onSelectDirection: (MigrationDirection) -> Unit,
    onLoginQq: () -> Unit,
    onLoginApple: () -> Unit,
    onFetchQqLiked: () -> Unit,
    onOpenApplePlaylistPicker: () -> Unit,
    onSelectApplePlaylist: (ApplePlaylistSummary) -> Unit,
    onDismissApplePlaylistPicker: () -> Unit,
    onImportShareLink: (String) -> Unit,
    onPickLocalFile: () -> Unit,
    onToggleCreatePlaylist: (Boolean) -> Unit,
    onStartMigration: () -> Unit,
    onStopMigration: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onDismissNotificationHint: () -> Unit,
    onOpenReview: () -> Unit,
    onRetryFailed: () -> Unit,
    onClearCredentials: () -> Unit,
    onClearTracks: () -> Unit,
    onDismissBanner: () -> Unit
) {
    val colors = LocalIosColors.current
    val context = LocalContext.current
    var showLinkDialog by rememberSaveable { mutableStateOf(false) }
    var shareLinkInput by rememberSaveable { mutableStateOf("") }
    var clipboardTip by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(openShareLinkRequest) {
        if (openShareLinkRequest) {
            clipboardTip = null
            showLinkDialog = true
            onShareLinkRequestConsumed()
        }
    }

    val isQqToApple = uiState.direction == MigrationDirection.QQ_TO_APPLE

    val stats = remember(tracks) {
        var imported = 0
        var skipped = 0
        var review = 0
        var failed = 0
        for (item in tracks) {
            when (item.migrationStatus()) {
                MigrationStatus.IMPORTED -> imported++
                MigrationStatus.SKIPPED_DUPLICATE -> skipped++
                MigrationStatus.NEEDS_REVIEW -> review++
                MigrationStatus.FAILED, MigrationStatus.NO_MATCH -> failed++
                else -> Unit
            }
        }
        MigrationStats(imported, skipped, review, failed)
    }

    val isSameDirectionProgress = runtimeState.activeDirection == uiState.direction
    val rawFraction = if (isSameDirectionProgress && runtimeState.totalCount > 0) {
        (runtimeState.processedCount.toFloat() / runtimeState.totalCount.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = rawFraction,
        animationSpec = tween(durationMillis = 320),
        label = "migrationProgress"
    )

    val canStartMigration = if (isQqToApple) {
        uiState.appleLoggedIn && tracks.isNotEmpty()
    } else {
        uiState.qqLoggedIn && tracks.isNotEmpty()
    }

    AmbientGlassBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))

            // iOS Large Title 顶栏 + 磨砂胶囊操作按钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TuneBridge",
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.labelPrimary,
                        letterSpacing = (-0.6).sp
                    )
                    Text(
                        text = if (isQqToApple) {
                            "QQ 音乐 → Apple Music 资料库"
                        } else {
                            "Apple Music → QQ 音乐歌单"
                        },
                        fontSize = 13.sp,
                        color = colors.labelSecondary
                    )
                }

                Spacer(Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.glassSurface)
                        .clickable(onClick = onClearCredentials)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "清除登录",
                        color = colors.systemBlue,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // 双向迁移方向切换胶囊
            IosSegmentedControl(
                options = listOf("QQ 音乐 → Apple", "Apple → QQ 音乐"),
                selectedIndex = if (isQqToApple) 0 else 1,
                onSelect = { idx ->
                    onSelectDirection(
                        if (idx == 0) MigrationDirection.QQ_TO_APPLE else MigrationDirection.APPLE_TO_QQ
                    )
                }
            )

            // 平滑玻璃提示横幅
            AnimatedVisibility(
                visible = !uiState.bannerMessage.isNullOrBlank(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                IosGlassCard(
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                    cornerRadius = 20.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(colors.accentRed)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = uiState.bannerMessage.orEmpty(),
                            color = colors.labelPrimary,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissBanner,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "关闭提示",
                                tint = colors.labelSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // 第一组：账号连接（磨砂玻璃圆润卡片）
            IosSectionHeader("账号连接")
            IosGlassCard {
                IosNavigationRow(
                    icon = Icons.Default.MusicNote,
                    iconBg = Color(0xFF31C27C),
                    title = "QQ 音乐",
                    subtitle = if (uiState.qqLoggedIn) "UIN ${uiState.qqUin}" else "PC 通道直登，支持扫码/QQ/微信",
                    statusText = if (uiState.qqLoggedIn) "已连接" else "去登录",
                    statusColor = if (uiState.qqLoggedIn) colors.systemGreen else colors.systemBlue,
                    onClick = onLoginQq
                )
                IosDivider(startIndent = 64.dp)
                IosNavigationRow(
                    icon = Icons.Default.LibraryMusic,
                    iconBg = colors.accentRed,
                    title = "Apple Music",
                    subtitle = if (uiState.appleLoggedIn) "地区 ${uiState.appleStorefront.uppercase()}" else "普通账号免开发者",
                    statusText = if (uiState.appleLoggedIn) "已连接" else "去登录",
                    statusColor = if (uiState.appleLoggedIn) colors.systemGreen else colors.systemBlue,
                    onClick = onLoginApple
                )
            }

            Spacer(Modifier.height(18.dp))

            // 第二组：加载源歌单（按当前方向动态切换，每个入口加载态独立隔离）
            IosSectionHeader(if (isQqToApple) "加载 QQ 音乐源歌单" else "加载 Apple Music 源歌单")
            IosGlassCard {
                if (isQqToApple) {
                    IosActionRow(
                        icon = Icons.Default.CloudDownload,
                        iconBg = colors.systemBlue,
                        title = if (uiState.isFetchingQqLiked) "正在拉取「我喜欢」..." else "一键拉取「我喜欢」",
                        subtitle = "自动读取 QQ 音乐私密或公开列表",
                        enabled = uiState.qqLoggedIn && !uiState.isFetchingQqLiked && !runtimeState.isRunning,
                        isLoading = uiState.isFetchingQqLiked,
                        onClick = onFetchQqLiked
                    )
                    IosDivider(startIndent = 64.dp)
                    IosActionRow(
                        icon = Icons.Default.Link,
                        iconBg = Color(0xFF5856D6),
                        title = if (uiState.isImportingShareLink) "正在解析分享链接..." else "通过分享链接解析",
                        subtitle = "支持粘贴分享文案、歌单链接或纯数字 ID",
                        enabled = !uiState.isImportingShareLink && !runtimeState.isRunning,
                        isLoading = uiState.isImportingShareLink,
                        onClick = {
                            clipboardTip = null
                            showLinkDialog = true
                        }
                    )
                    IosDivider(startIndent = 64.dp)
                } else {
                    val isAppleBusy = uiState.isLoadingApplePlaylists || uiState.isFetchingApplePlaylist
                    IosActionRow(
                        icon = Icons.Default.QueueMusic,
                        iconBg = colors.accentRed,
                        title = if (uiState.isFetchingApplePlaylist) "正在读取 Apple 歌单..." else "选择 Apple Music 歌单 / 资料库",
                        subtitle = "支持同步整个资料库或任一自建歌单",
                        enabled = uiState.appleLoggedIn && !isAppleBusy && !runtimeState.isRunning,
                        isLoading = isAppleBusy,
                        onClick = onOpenApplePlaylistPicker
                    )
                    IosDivider(startIndent = 64.dp)
                }

                IosActionRow(
                    icon = Icons.Default.FileOpen,
                    iconBg = colors.systemOrange,
                    title = if (uiState.isImportingLocalFile) "正在导入本地文件..." else "导入本地歌单文件",
                    subtitle = "支持 JSON / CSV / TXT 文本兜底",
                    enabled = !uiState.isImportingLocalFile && !runtimeState.isRunning,
                    isLoading = uiState.isImportingLocalFile,
                    onClick = onPickLocalFile
                )
            }

            Spacer(Modifier.height(18.dp))

            // 第三组：自动迁移选项与进度
            IosSectionHeader("自动迁移")
            IosGlassCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IosIconBadge(icon = Icons.Default.Tune, background = Color(0xFF8E8E93))
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isQqToApple) {
                                "同步建「QQ音乐我喜欢」歌单"
                            } else {
                                "同步建「Apple Music 导入」歌单"
                            },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = if (isQqToApple) {
                                "写入资料库的同时归档并自动去重"
                            } else {
                                "关闭则直接写入 QQ 音乐「我喜欢」，均自动去重"
                            },
                            fontSize = 12.sp,
                            color = colors.labelSecondary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = uiState.createPlaylist,
                        onCheckedChange = onToggleCreatePlaylist,
                        enabled = !runtimeState.isRunning,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.systemGreen
                        )
                    )
                }

                if (isSameDirectionProgress && (runtimeState.isRunning || runtimeState.totalCount > 0)) {
                    IosDivider(startIndent = 16.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = runtimeState.statusMessage,
                                fontSize = 13.sp,
                                color = colors.labelPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (runtimeState.totalCount > 0) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${runtimeState.processedCount}/${runtimeState.totalCount}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.labelSecondary
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(CircleShape),
                            color = if (isQqToApple) colors.accentRed else Color(0xFF31C27C),
                            trackColor = colors.fillTertiary,
                            strokeCap = StrokeCap.Round
                        )
                    }
                }
            }

            // 未开启通知权限时的轻量非阻塞提示（不阻断迁移执行）
            AnimatedVisibility(
                visible = uiState.showNotificationPermissionHint,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                IosGlassCard(
                    modifier = Modifier.padding(top = 12.dp),
                    cornerRadius = 18.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.NotificationsOff,
                            contentDescription = null,
                            tint = colors.systemOrange,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "未开启通知权限，后台迁移进度将无法通过通知栏显示",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = colors.labelPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onOpenNotificationSettings
                        ) {
                            Text(
                                text = "去设置",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.systemBlue
                            )
                        }
                        IconButton(
                            onClick = onDismissNotificationHint,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "关闭通知提示",
                                tint = colors.labelSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // 全圆润胶囊主操作按钮
            if (runtimeState.isRunning) {
                Button(
                    onClick = onStopMigration,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.labelPrimary,
                        contentColor = colors.cardBackground
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("暂停迁移（支持断点续传）", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            } else {
                val primaryBtnColor = if (isQqToApple) colors.accentRed else Color(0xFF31C27C)
                Button(
                    onClick = onStartMigration,
                    enabled = canStartMigration,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryBtnColor,
                        contentColor = Color.White,
                        disabledContainerColor = colors.glassSurface,
                        disabledContentColor = colors.labelSecondary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when {
                            tracks.isEmpty() -> "请先加载歌单"
                            isQqToApple -> "开始全自动导入 Apple Music (${tracks.size} 首)"
                            else -> "开始全自动导入 QQ 音乐 (${tracks.size} 首)"
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // 第四组：统计与结果核对
            if (tracks.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                IosSectionHeader("迁移统计 (${tracks.size} 首)")
                IosGlassCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp, horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        IosStatItem("已导入", stats.imported, colors.systemGreen)
                        IosStatItem("已去重", stats.skipped, colors.systemBlue)
                        IosStatItem("待确认", stats.review, colors.systemOrange)
                        IosStatItem("未匹配", stats.failed, colors.accentRed)
                    }

                    IosDivider(startIndent = 16.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenReview() }
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "待确认与未匹配清单",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.labelPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        val pendingReview = stats.review + stats.failed
                        if (pendingReview > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.accentRed)
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = pendingReview.toString(),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = colors.labelSecondary
                        )
                    }

                    if (stats.failed > 0 && !runtimeState.isRunning) {
                        IosDivider(startIndent = 16.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onRetryFailed() }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = colors.systemBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "重置失败曲目并准备重试",
                                fontSize = 15.sp,
                                color = colors.systemBlue,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    if (!runtimeState.isRunning) {
                        IosDivider(startIndent = 16.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onClearTracks() }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = null,
                                tint = colors.accentRed,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "清空当前方向歌单任务",
                                fontSize = 15.sp,
                                color = colors.accentRed,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(32.dp))
        }
    }

    if (showLinkDialog) {
        val submitShareLink = {
            showLinkDialog = false
            onImportShareLink(shareLinkInput.trim())
        }
        AlertDialog(
            onDismissRequest = { showLinkDialog = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("粘贴 QQ 音乐歌单链接", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = shareLinkInput,
                        onValueChange = {
                            shareLinkInput = it
                            clipboardTip = null
                        },
                        placeholder = {
                            Text(
                                text = "支持粘贴完整分享文案、歌单链接或纯数字 ID",
                                fontSize = 13.sp
                            )
                        },
                        singleLine = false,
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (shareLinkInput.isNotBlank()) submitShareLink()
                            }
                        ),
                        trailingIcon = if (shareLinkInput.isNotEmpty()) {
                            {
                                IconButton(
                                    onClick = {
                                        shareLinkInput = ""
                                        clipboardTip = null
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "清空输入",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        } else null,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OutlinedButton(
                            onClick = {
                                val pasted = readClipboardText(context)
                                if (!pasted.isNullOrBlank()) {
                                    shareLinkInput = pasted
                                    clipboardTip = null
                                } else {
                                    clipboardTip = "剪贴板暂无可用文本"
                                }
                            },
                            shape = CircleShape
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("粘贴", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }

                        Text(
                            text = clipboardTip ?: "自动识别文案内链接或纯数字 ID",
                            fontSize = 11.sp,
                            color = if (clipboardTip != null) colors.accentRed else colors.labelSecondary,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = submitShareLink) {
                    Text("解析导入", color = colors.systemBlue, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLinkDialog = false }) {
                    Text("取消", color = colors.labelSecondary)
                }
            }
        )
    }

    if (uiState.showApplePlaylistPicker) {
        AlertDialog(
            onDismissRequest = onDismissApplePlaylistPicker,
            shape = RoundedCornerShape(24.dp),
            title = { Text("选择 Apple Music 歌单", fontWeight = FontWeight.SemiBold) },
            text = {
                if (uiState.isLoadingApplePlaylists) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = colors.accentRed)
                    }
                } else if (uiState.applePlaylists.isEmpty()) {
                    Text("未找到可用的 Apple Music 歌单", color = colors.labelSecondary)
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        items(uiState.applePlaylists, key = { it.id }) { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectApplePlaylist(pl) }
                                    .padding(horizontal = 8.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (pl.isLibraryAll) Icons.Default.LibraryMusic else Icons.Default.QueueMusic,
                                    contentDescription = null,
                                    tint = colors.accentRed,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = pl.name,
                                    fontSize = 15.sp,
                                    fontWeight = if (pl.isLibraryAll) FontWeight.SemiBold else FontWeight.Normal,
                                    color = colors.labelPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = onDismissApplePlaylistPicker) {
                    Text("取消", color = colors.labelSecondary)
                }
            }
        )
    }
}

private fun readClipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount <= 0) return null
    return clip.getItemAt(0)?.coerceToText(context)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
}

@Composable
private fun IosIconBadge(icon: ImageVector, background: Color) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun IosNavigationRow(
    icon: ImageVector,
    iconBg: Color,
    title: String,
    subtitle: String,
    statusText: String,
    statusColor: Color,
    onClick: () -> Unit
) {
    val colors = LocalIosColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IosIconBadge(icon = icon, background = iconBg)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.labelPrimary
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = colors.labelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(statusColor.copy(alpha = 0.14f))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = statusText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = statusColor
            )
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.labelSecondary
        )
    }
}

@Composable
private fun IosActionRow(
    icon: ImageVector,
    iconBg: Color,
    title: String,
    subtitle: String,
    enabled: Boolean,
    isLoading: Boolean = false,
    onClick: () -> Unit
) {
    val colors = LocalIosColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IosIconBadge(
            icon = icon,
            background = if (enabled) iconBg else iconBg.copy(alpha = 0.35f)
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) colors.labelPrimary else colors.labelSecondary
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = colors.labelSecondary
            )
        }
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = colors.systemBlue
            )
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = if (enabled) colors.labelSecondary else colors.separator
            )
        }
    }
}

@Composable
private fun IosStatItem(label: String, count: Int, accent: Color) {
    val colors = LocalIosColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = count.toString(),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = if (count > 0) accent else colors.labelSecondary
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            color = colors.labelSecondary
        )
    }
}
