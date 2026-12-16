package com.tunebridge.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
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

@Composable
private fun TuneBridgeRoot(
    viewModel: MainViewModel,
    onExportText: (String) -> Unit,
    resolveFileName: (android.net.Uri) -> String
) {
    val uiState by viewModel.uiState.collectAsState()
    val runtimeState by viewModel.runtimeState.collectAsState()
    val tracks by viewModel.tracks.collectAsState()

    var currentScreen by remember { mutableStateOf<Screen>(Screen.Dashboard) }
    val context = androidx.compose.ui.platform.LocalContext.current

    BackHandler(enabled = currentScreen != Screen.Dashboard) {
        currentScreen = Screen.Dashboard
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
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

    // 类 iOS 左右推入/推出平滑转场动画；进入含 WebView 的授权页时禁用 alpha 混合防止部分机型渲染白屏
    AnimatedContent(
        targetState = currentScreen,
        transitionSpec = {
            val involvesWebView = targetState is Screen.Auth || initialState is Screen.Auth
            val isPush = targetState != Screen.Dashboard
            val spec = tween<androidx.compose.ui.unit.IntOffset>(
                durationMillis = 260,
                easing = FastOutSlowInEasing
            )
            when {
                involvesWebView && isPush -> {
                    slideInHorizontally(animationSpec = spec) { it }
                        .togetherWith(slideOutHorizontally(animationSpec = spec) { -it / 3 })
                }
                involvesWebView -> {
                    slideInHorizontally(animationSpec = spec) { -it / 3 }
                        .togetherWith(slideOutHorizontally(animationSpec = spec) { it })
                }
                isPush -> {
                    (slideInHorizontally(animationSpec = spec) { it } + fadeIn(tween(220)))
                        .togetherWith(slideOutHorizontally(animationSpec = spec) { -it / 3 } + fadeOut(tween(200)))
                }
                else -> {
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
                    onStartMigration = viewModel::startMigration,
                    onStopMigration = viewModel::stopMigration,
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
                    onBack = { currentScreen = Screen.Dashboard },
                    onQqCaptured = viewModel::onQqCredentialsCaptured,
                    onAppleCaptured = viewModel::onAppleCredentialsCaptured
                )
            }
        }
    }
}
