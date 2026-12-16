package com.tunebridge.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tunebridge.app.domain.model.MigrationDirection
import com.tunebridge.app.ui.AuthPlatform
import com.tunebridge.app.ui.DashboardScreen
import com.tunebridge.app.ui.MainViewModel
import com.tunebridge.app.ui.ReviewScreen
import com.tunebridge.app.ui.WebViewAuthScreen
import com.tunebridge.app.ui.theme.TuneBridgeIosTheme

private sealed interface Screen {
    data object Dashboard : Screen
    data object Review : Screen
    data class Auth(val platform: AuthPlatform) : Screen
}

private val ScreenSaver = Saver<Screen, String>(
    save = { screen ->
        when (screen) {
            Screen.Dashboard -> "dashboard"
            Screen.Review -> "review"
            is Screen.Auth -> "auth:${screen.platform.name}"
        }
    },
    restore = { key ->
        when {
            key == "review" -> Screen.Review
            key.startsWith("auth:") -> {
                val platformName = key.removePrefix("auth:")
                val platform = runCatching { AuthPlatform.valueOf(platformName) }
                    .getOrDefault(AuthPlatform.QQ_MUSIC)
                Screen.Auth(platform)
            }
            else -> Screen.Dashboard
        }
    }
)

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            TuneBridgeIosTheme {
                TuneBridgeRoot(
                    viewModel = viewModel,
                    onExportText = { reportText ->
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "TuneBridge 未匹配曲目清单")
                            putExtra(Intent.EXTRA_TEXT, reportText)
                        }
                        startActivity(Intent.createChooser(shareIntent, "导出清单"))
                    },
                    onOpenNotificationSettings = { openAppNotificationSettings(this) },
                    resolveFileName = { uri ->
                        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else ""
                        } ?: ""
                    }
                )
            }
        }
    }
}

private fun hasNotificationPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
}

private fun openAppNotificationSettings(context: Context) {
    val notifIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val opened = runCatching {
        context.startActivity(notifIntent)
    }.isSuccess
    if (!opened) {
        runCatching {
            val detailsIntent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(detailsIntent)
        }
    }
}

@Composable
private fun TuneBridgeRoot(
    viewModel: MainViewModel,
    onExportText: (String) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    resolveFileName: (Uri) -> String
) {
    val uiState by viewModel.uiState.collectAsState()
    val runtimeState by viewModel.runtimeState.collectAsState()
    val tracks by viewModel.tracks.collectAsState()

    var currentScreen by rememberSaveable(stateSaver = ScreenSaver) {
        mutableStateOf<Screen>(Screen.Dashboard)
    }
    var pendingOpenShareLinkDialog by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val exitAuthToDashboard: (AuthPlatform) -> Unit = { platform ->
        viewModel.clearWebViewState(platform)
        currentScreen = Screen.Dashboard
    }

    BackHandler(enabled = currentScreen != Screen.Dashboard) {
        val screen = currentScreen
        if (screen is Screen.Auth) {
            exitAuthToDashboard(screen.platform)
        } else {
            currentScreen = Screen.Dashboard
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onNotificationPermissionChanged(granted)
    }

    // 返回前台时同步通知权限状态（用户从系统设置开启后自动消除轻量提示）
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onNotificationPermissionChanged(hasNotificationPermission(context))
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 仅在首次启动且未申请过通知权限时请求一次，配置变更与后续冷启动不再重复弹窗
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = hasNotificationPermission(context)
            viewModel.onNotificationPermissionChanged(granted)
            if (!granted && !viewModel.hasRequestedNotificationPermission()) {
                viewModel.markNotificationPermissionRequested()
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importFromFileUri(uri, resolveFileName(uri))
        }
    }

    // 进入/退出含 WebView 的授权页时禁用转场动画改为即时切换，避免与 WebView 表面合成争抢导致整屏白屏卡顿
    AnimatedContent(
        targetState = currentScreen,
        transitionSpec = {
            val involvesWebView = targetState is Screen.Auth || initialState is Screen.Auth
            if (involvesWebView) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                val isPush = targetState != Screen.Dashboard
                val spec = tween<androidx.compose.ui.unit.IntOffset>(
                    durationMillis = 260,
                    easing = FastOutSlowInEasing
                )
                if (isPush) {
                    (slideInHorizontally(animationSpec = spec) { it } + fadeIn(tween(220)))
                        .togetherWith(slideOutHorizontally(animationSpec = spec) { -it / 3 } + fadeOut(tween(200)))
                } else {
                    (slideInHorizontally(animationSpec = spec) { -it / 3 } + fadeIn(tween(220)))
                        .togetherWith(slideOutHorizontally(animationSpec = spec) { it } + fadeOut(tween(200)))
                }
            }
        },
        label = "iosNavigationTransition"
    ) { screen ->
        when (screen) {
            Screen.Dashboard -> {
                DashboardScreen(
                    uiState = uiState,
                    runtimeState = runtimeState,
                    tracks = tracks,
                    openShareLinkRequest = pendingOpenShareLinkDialog,
                    onShareLinkRequestConsumed = { pendingOpenShareLinkDialog = false },
                    onSelectDirection = viewModel::setDirection,
                    onLoginQq = { currentScreen = Screen.Auth(AuthPlatform.QQ_MUSIC) },
                    onLoginApple = { currentScreen = Screen.Auth(AuthPlatform.APPLE_MUSIC) },
                    onFetchQqLiked = viewModel::fetchQqLikedSongs,
                    onOpenApplePlaylistPicker = viewModel::openApplePlaylistPicker,
                    onSelectApplePlaylist = viewModel::fetchApplePlaylistSongs,
                    onDismissApplePlaylistPicker = viewModel::dismissApplePlaylistPicker,
                    onImportShareLink = viewModel::importFromShareLink,
                    onPickLocalFile = {
                        filePickerLauncher.launch(arrayOf("application/json", "text/csv", "text/plain", "*/*"))
                    },
                    onToggleCreatePlaylist = viewModel::setCreatePlaylist,
                    onStartMigration = {
                        viewModel.startMigration(hasNotificationPermission(context))
                    },
                    onStopMigration = viewModel::stopMigration,
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onDismissNotificationHint = viewModel::dismissNotificationPermissionHint,
                    onOpenReview = { currentScreen = Screen.Review },
                    onRetryFailed = viewModel::retryFailedTracks,
                    onClearCredentials = viewModel::clearAllCredentials,
                    onClearTracks = viewModel::clearTrackRecords,
                    onDismissBanner = { viewModel.setBanner(null) }
                )
            }
            Screen.Review -> {
                ReviewScreen(
                    tracks = tracks,
                    onBack = { currentScreen = Screen.Dashboard },
                    onConfirmCandidate = viewModel::confirmCandidateAndImport,
                    onExportReport = { onExportText(viewModel.buildUnmatchedReportText()) }
                )
            }
            is Screen.Auth -> {
                WebViewAuthScreen(
                    platform = screen.platform,
                    onBack = { exitAuthToDashboard(screen.platform) },
                    onFallbackToShareLink = {
                        viewModel.clearWebViewState(screen.platform)
                        if (!runtimeState.isRunning) {
                            viewModel.setDirection(MigrationDirection.QQ_TO_APPLE)
                        }
                        pendingOpenShareLinkDialog = true
                        currentScreen = Screen.Dashboard
                    },
                    onSaveWebViewState = { state -> viewModel.saveWebViewState(screen.platform, state) },
                    onConsumeWebViewState = { viewModel.consumeWebViewState(screen.platform) },
                    onQqCaptured = { creds ->
                        viewModel.clearWebViewState(screen.platform)
                        viewModel.onQqCredentialsCaptured(creds)
                    },
                    onAppleCaptured = { creds ->
                        viewModel.clearWebViewState(screen.platform)
                        viewModel.onAppleCredentialsCaptured(creds)
                    }
                )
            }
        }
    }
}
