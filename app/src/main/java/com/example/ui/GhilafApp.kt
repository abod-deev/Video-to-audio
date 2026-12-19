package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.domain.model.CoverChange
import com.example.domain.model.HistoryItem
import com.example.ui.components.FormatsInfoSheet
import com.example.ui.components.GhilafBrandMark
import com.example.ui.components.HistoryDetailSheet
import com.example.ui.components.ThemePickerDialog
import androidx.navigation.toRoute
import com.example.ui.navigation.CoverEditorRoute
import com.example.ui.navigation.FileDetailsRoute
import com.example.ui.navigation.HistoryRoute
import com.example.ui.navigation.HomeRoute
import com.example.ui.navigation.MetadataEditRoute
import com.example.ui.navigation.ProcessingRoute
import com.example.ui.navigation.QualitySettingsRoute
import com.example.ui.navigation.VideoCoverCropRoute
import com.example.ui.navigation.VideoHomeRoute
import com.example.ui.navigation.VideoItemConfigRoute
import com.example.ui.navigation.VideoProgressRoute
import com.example.ui.navigation.VideoResultsRoute
import com.example.ui.screens.CoverEditorScreen
import com.example.ui.screens.FileDetailsScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MetadataEditScreen
import com.example.ui.screens.ProcessingScreen
import com.example.ui.screens.QualitySettingsScreen
import com.example.video.service.VideoConversionService
import com.example.video.ui.VideoConversionProgressScreen
import com.example.video.ui.VideoConverterViewModel
import com.example.video.ui.VideoCoverCropScreen
import com.example.video.ui.VideoFramePickerSheet
import com.example.video.ui.VideoHomeScreen
import com.example.video.ui.VideoItemConfigScreen
import com.example.video.ui.VideoResultsScreen

private enum class AudioEditOrigin {
    HOME,
    HISTORY,
    VIDEO_RESULTS,
}

private class CreateAudioDocumentContract : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>): Intent {
        val (fileName, mimeType) = input
        return Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            putExtra(Intent.EXTRA_TITLE, fileName)
        }
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? {
        return if (resultCode == Activity.RESULT_OK) intent?.data else null
    }
}

private val AUDIO_MIME_TYPES = arrayOf(
    "audio/mpeg",
    "audio/mp4",
    "audio/x-m4a",
    "audio/m4a",
    "audio/flac",
    "audio/x-flac",
    "audio/ogg",
    "application/ogg",
    "audio/opus",
    "audio/*",
)

private val VIDEO_MIME_TYPES = arrayOf(
    "video/mp4",
    "video/x-matroska",
    "video/quicktime",
    "video/x-msvideo",
    "video/avi",
    "video/3gpp",
    "video/3gpp2",
    "video/webm",
    "video/x-flv",
    "video/mp2t",
    "video/*",
)

@Composable
fun GhilafApp(
    viewModel: StudioViewModel,
    videoViewModel: VideoConverterViewModel,
    pendingVideoDestination: String? = null,
    onConsumeVideoDestination: () -> Unit = {},
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val qualitySettings by viewModel.qualitySettings.collectAsStateWithLifecycle()
    val allHistory by viewModel.allHistory.collectAsStateWithLifecycle()
    val recentHistory by viewModel.recentHistory.collectAsStateWithLifecycle()

    val videoUiState by videoViewModel.uiState.collectAsStateWithLifecycle()
    val videoQueue by videoViewModel.queue.collectAsStateWithLifecycle()
    val videoBatchState by videoViewModel.batchState.collectAsStateWithLifecycle()
    val videoSaveFolder by videoViewModel.saveFolder.collectAsStateWithLifecycle()

    var showThemeDialog by remember { mutableStateOf(false) }
    var showFormatsSheet by remember { mutableStateOf(false) }
    var selectedHistoryItem by remember { mutableStateOf<HistoryItem?>(null) }
    var videoCoverTargetItemId by remember { mutableStateOf<String?>(null) }
    var pendingStartAfterFolder by remember { mutableStateOf(false) }
    var pendingStartAfterNotif by remember { mutableStateOf(false) }
    var askedNotifPermission by remember { mutableStateOf(false) }
    var audioEditOrigin by remember { mutableStateOf(AudioEditOrigin.HOME) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(Unit) {
        videoViewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(pendingVideoDestination) {
        when (pendingVideoDestination) {
            VideoConversionService.DEST_PROGRESS -> {
                navController.navigate(VideoHomeRoute) {
                    popUpTo<HomeRoute> { inclusive = false }
                    launchSingleTop = true
                }
                navController.navigate(VideoProgressRoute) { launchSingleTop = true }
                onConsumeVideoDestination()
            }
            VideoConversionService.DEST_RESULTS -> {
                navController.navigate(VideoHomeRoute) {
                    popUpTo<HomeRoute> { inclusive = false }
                    launchSingleTop = true
                }
                navController.navigate(VideoResultsRoute) { launchSingleTop = true }
                onConsumeVideoDestination()
            }
        }
    }

    val openDetailsFromOrigin: (AudioEditOrigin) -> Unit = { origin ->
        audioEditOrigin = origin
        val current = navController.currentBackStackEntry?.destination
        when {
            current?.hasRoute<FileDetailsRoute>() == true -> Unit
            current?.hasRoute<ProcessingRoute>() == true -> {
                navController.navigate(FileDetailsRoute) {
                    popUpTo<FileDetailsRoute> { inclusive = true }
                    launchSingleTop = true
                }
            }
            origin == AudioEditOrigin.VIDEO_RESULTS -> {
                navController.navigate(FileDetailsRoute) {
                    popUpTo<VideoResultsRoute> { inclusive = false }
                    launchSingleTop = true
                }
            }
            origin == AudioEditOrigin.HISTORY -> {
                navController.navigate(FileDetailsRoute) {
                    popUpTo<HistoryRoute> { inclusive = false }
                    launchSingleTop = true
                }
            }
            else -> {
                navController.navigate(FileDetailsRoute) {
                    popUpTo<HomeRoute> { inclusive = false }
                    launchSingleTop = true
                }
            }
        }
    }

    val exitAfterSaveToOrigin: () -> Unit = {
        viewModel.clearSession()
        val popped = navController.popBackStack<FileDetailsRoute>(inclusive = true)
        if (!popped) {
            navController.popBackStack<HomeRoute>(inclusive = false)
        }
    }

    var pendingPickOrigin by remember { mutableStateOf(AudioEditOrigin.HOME) }

    val pickAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.openAudioUri(uri, onLoaded = { openDetailsFromOrigin(pendingPickOrigin) })
        }
    }

    val createCopyLauncher = rememberLauncherForActivityResult(
        contract = CreateAudioDocumentContract(),
    ) { uri ->
        if (uri != null) {
            viewModel.startSaveCopy(uri) {
                navController.navigate(ProcessingRoute) {
                    launchSingleTop = true
                }
            }
        }
    }

    val pickGalleryImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.loadCoverImageUri(uri)
        }
    }

    val pickFileImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.loadCoverImageUri(uri)
        }
    }

    val launchAudioPicker: () -> Unit = {
        val current = navController.currentBackStackEntry?.destination
        pendingPickOrigin = when {
            current?.hasRoute<HistoryRoute>() == true -> AudioEditOrigin.HISTORY
            current?.hasRoute<VideoResultsRoute>() == true -> AudioEditOrigin.VIDEO_RESULTS
            current?.hasRoute<ProcessingRoute>() == true || current?.hasRoute<FileDetailsRoute>() == true -> audioEditOrigin
            else -> AudioEditOrigin.HOME
        }
        pickAudioLauncher.launch(AUDIO_MIME_TYPES)
    }

    val startVideoServiceAndNavigate: () -> Unit = {
        if (videoViewModel.hasConvertiblePendingItems()) {
            VideoConversionService.start(context)
            navController.navigate(VideoProgressRoute) {
                popUpTo<VideoHomeRoute> { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        if (pendingStartAfterNotif) {
            pendingStartAfterNotif = false
            startVideoServiceAndNavigate()
        }
    }

    val pickSaveFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            videoViewModel.setSaveFolder(treeUri)
            if (pendingStartAfterFolder) {
                pendingStartAfterFolder = false
                startVideoServiceAndNavigate()
            }
        } else {
            pendingStartAfterFolder = false
        }
    }

    val requestStartVideoConversion: () -> Unit = {
        when {
            !videoViewModel.hasConvertiblePendingItems() -> Unit
            videoViewModel.requiresExplicitFolderPicker() -> {
                pendingStartAfterFolder = true
                videoViewModel.emitMessage(context.getString(R.string.video_error_folder_required))
                pickSaveFolderLauncher.launch(null)
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !askedNotifPermission &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED -> {
                askedNotifPermission = true
                pendingStartAfterNotif = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            else -> startVideoServiceAndNavigate()
        }
    }

    val pickVideosLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            videoViewModel.addVideoUris(uris)
        }
    }

    val pickVideoCoverGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val targetId = videoCoverTargetItemId
        if (uri != null && targetId != null) {
            videoViewModel.setCoverFromGalleryUri(targetId, uri)
        }
    }

    val pickVideoCoverFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val targetId = videoCoverTargetItemId
        if (uri != null && targetId != null) {
            videoViewModel.setCoverFromGalleryUri(targetId, uri)
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val isHomeSelected = destination?.hasRoute<HomeRoute>() == true || destination == null
    val isHistorySelected = destination?.hasRoute<HistoryRoute>() == true
    val showTopLevelNav = isHomeSelected || isHistorySelected

    val selectTopLevelTab: (Any) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (showTopLevelNav && !useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        NavigationBarItem(
                            selected = isHomeSelected,
                            onClick = { selectTopLevelTab(HomeRoute) },
                            icon = {
                                Icon(
                                    imageVector = if (isHomeSelected) Icons.Rounded.Home else Icons.Outlined.Home,
                                    contentDescription = stringResource(R.string.nav_home),
                                )
                            },
                            label = { Text(stringResource(R.string.nav_home)) },
                            modifier = Modifier.testTag("nav_home_item"),
                        )
                        NavigationBarItem(
                            selected = isHistorySelected,
                            onClick = { selectTopLevelTab(HistoryRoute) },
                            icon = {
                                Icon(
                                    imageVector = if (isHistorySelected) Icons.Rounded.History else Icons.Outlined.History,
                                    contentDescription = stringResource(R.string.nav_history),
                                )
                            },
                            label = { Text(stringResource(R.string.nav_history)) },
                            modifier = Modifier.testTag("nav_history_item"),
                        )
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (showTopLevelNav && useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Spacer(modifier = Modifier.height(16.dp))
                        GhilafBrandMark(size = 32.dp)
                        Spacer(modifier = Modifier.height(24.dp))
                        NavigationRailItem(
                            selected = isHomeSelected,
                            onClick = { selectTopLevelTab(HomeRoute) },
                            icon = {
                                Icon(
                                    imageVector = if (isHomeSelected) Icons.Rounded.Home else Icons.Outlined.Home,
                                    contentDescription = stringResource(R.string.nav_home),
                                )
                            },
                            label = { Text(stringResource(R.string.nav_home)) },
                            modifier = Modifier.testTag("rail_home_item"),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        NavigationRailItem(
                            selected = isHistorySelected,
                            onClick = { selectTopLevelTab(HistoryRoute) },
                            icon = {
                                Icon(
                                    imageVector = if (isHistorySelected) Icons.Rounded.History else Icons.Outlined.History,
                                    contentDescription = stringResource(R.string.nav_history),
                                )
                            },
                            label = { Text(stringResource(R.string.nav_history)) },
                            modifier = Modifier.testTag("rail_history_item"),
                        )
                    }
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = HomeRoute,
                        enterTransition = {
                            fadeIn(tween(220)) + slideIntoContainer(
                                towards = AnimatedContentTransitionScope.SlideDirection.Start,
                                initialOffset = { it / 10 },
                                animationSpec = tween(240),
                            )
                        },
                        exitTransition = {
                            fadeOut(tween(180))
                        },
                        popEnterTransition = {
                            fadeIn(tween(200))
                        },
                        popExitTransition = {
                            fadeOut(tween(180)) + slideOutOfContainer(
                                towards = AnimatedContentTransitionScope.SlideDirection.End,
                                targetOffset = { it / 10 },
                                animationSpec = tween(220),
                            )
                        },
                    ) {
                        composable<HomeRoute> {
                            HomeScreen(
                                themeMode = themeMode,
                                isLoadingAudio = uiState.isLoadingAudio,
                                recentHistory = recentHistory,
                                onPickAudio = launchAudioPicker,
                                onOpenThemePicker = { showThemeDialog = true },
                                onOpenFormatsInfo = { showFormatsSheet = true },
                                onViewAllHistory = { selectTopLevelTab(HistoryRoute) },
                                onHistoryItemClick = { selectedHistoryItem = it },
                                isVideoConversionRunning = videoBatchState.isRunning,
                                onOpenVideoConverter = {
                                    navController.navigate(VideoHomeRoute) {
                                        launchSingleTop = true
                                    }
                                },
                                onOpenQualitySettings = {
                                    navController.navigate(QualitySettingsRoute) {
                                        launchSingleTop = true
                                    }
                                },
                            )
                        }

                        composable<QualitySettingsRoute> {
                            QualitySettingsScreen(
                                settings = qualitySettings,
                                onBack = { navController.popBackStack() },
                                onSelectFormat = viewModel::setDefaultOutputFormat,
                                onTogglePreserveOriginalCodec = viewModel::setPreserveOriginalCodec,
                                onSelectMp3Bitrate = viewModel::setDefaultMp3Bitrate,
                                onSelectM4aBitrate = viewModel::setDefaultM4aBitrate,
                                onSelectCoverSize = viewModel::setDefaultCoverSize,
                                onSelectJpegQuality = viewModel::setDefaultJpegQuality,
                                onToggleCreateCompressedCopy = viewModel::setCreateCompressedCopy,
                                onSelectAspectRatio = viewModel::setDefaultAspectRatio,
                                onSelectFitMode = viewModel::setDefaultFitMode,
                            )
                        }

                        composable<HistoryRoute> {
                            HistoryScreen(
                                items = allHistory,
                                onItemClick = { selectedHistoryItem = it },
                                onDeleteItem = viewModel::deleteHistoryItem,
                                onClearAll = viewModel::clearAllHistory,
                            )
                        }

                        composable<FileDetailsRoute> {
                            if (uiState.currentFile == null) {
                                LaunchedEffect(Unit) {
                                    navController.popBackStack<HomeRoute>(inclusive = false)
                                }
                            } else {
                                FileDetailsScreen(
                                    uiState = uiState,
                                    onBack = {
                                        viewModel.clearSession()
                                        navController.popBackStack()
                                    },
                                    onPickAnotherFile = launchAudioPicker,
                                    onOpenCoverEditor = {
                                        navController.navigate(CoverEditorRoute) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onRemoveCover = viewModel::stageRemoveCover,
                                    onUndoCoverChange = viewModel::undoCoverChange,
                                    onOpenMetadataEdit = {
                                        navController.navigate(MetadataEditRoute) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onSaveAsCopy = {
                                        createCopyLauncher.launch(
                                            viewModel.suggestedCopyName() to viewModel.currentFileMimeType(),
                                        )
                                    },
                                    onConfirmOverwrite = {
                                        viewModel.startOverwriteOriginal {
                                            navController.navigate(ProcessingRoute) {
                                                launchSingleTop = true
                                            }
                                        }
                                    },
                                )
                            }
                        }

                        composable<CoverEditorRoute> {
                            val file = uiState.currentFile
                            if (file == null) {
                                LaunchedEffect(Unit) {
                                    navController.popBackStack<HomeRoute>(inclusive = false)
                                }
                            } else {
                                CoverEditorScreen(
                                    editorState = uiState.coverEditor,
                                    existingCoverBitmap = uiState.existingCoverBitmap,
                                    trackTitle = uiState.editedMetadata.title.ifBlank {
                                        file.displayName.substringBeforeLast('.')
                                    },
                                    trackArtist = uiState.editedMetadata.artist,
                                    trackAlbum = uiState.editedMetadata.album,
                                    durationMs = file.durationMs,
                                    onBack = { navController.popBackStack() },
                                    onPickFromGallery = {
                                        pickGalleryImageLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                                    onPickFromFiles = {
                                        pickFileImageLauncher.launch(arrayOf("image/*"))
                                    },
                                    onEditExistingCover = viewModel::loadExistingCoverIntoEditor,
                                    onTransformChange = viewModel::updateCropTransform,
                                    onRotate = viewModel::rotateCoverImage,
                                    onResetCrop = viewModel::resetCropTransform,
                                    onSelectOutputSize = viewModel::setOutputSize,
                                    onSelectOutputFormat = viewModel::setOutputFormat,
                                    onSelectJpegQuality = viewModel::setJpegQuality,
                                    onApply = {
                                        viewModel.applyCroppedCover {
                                            navController.popBackStack()
                                        }
                                    },
                                    onDiscard = viewModel::restoreCoverEditor,
                                )
                            }
                        }

                        composable<MetadataEditRoute> {
                            val file = uiState.currentFile
                            if (file == null) {
                                LaunchedEffect(Unit) {
                                    navController.popBackStack<HomeRoute>(inclusive = false)
                                }
                            } else {
                                val previewBmp = when (uiState.coverChange) {
                                    is CoverChange.Replace -> uiState.stagedCoverBitmap
                                    CoverChange.Remove -> null
                                    CoverChange.Unchanged -> uiState.existingCoverBitmap
                                }
                                MetadataEditScreen(
                                    displayName = file.displayName,
                                    formatLabel = file.format.label,
                                    originalMetadata = file.metadata,
                                    currentMetadata = uiState.editedMetadata,
                                    previewBitmap = previewBmp,
                                    onBack = { navController.popBackStack() },
                                    onSaveMetadata = { updated ->
                                        viewModel.applyMetadataEdits(updated)
                                        navController.popBackStack()
                                    },
                                )
                            }
                        }

                        composable<ProcessingRoute> {
                            ProcessingScreen(
                                outcome = uiState.processingOutcome,
                                onBackToDetails = { navController.popBackStack() },
                                onRetry = viewModel::retryLastSave,
                                onShareFile = { uriStr, mimeType ->
                                    val launched = runCatching {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = mimeType
                                            putExtra(Intent.EXTRA_STREAM, Uri.parse(uriStr))
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(
                                                shareIntent,
                                                context.getString(R.string.processing_share_chooser),
                                            ),
                                        )
                                    }.isSuccess
                                    if (!launched) {
                                        viewModel.emitMessage(context.getString(R.string.error_share_failed))
                                    }
                                },
                                onViewUpdatedDetails = {
                                    viewModel.reloadVerifiedFileIntoDetails {
                                        navController.popBackStack<ProcessingRoute>(inclusive = true)
                                    }
                                },
                                onPickAnotherFile = launchAudioPicker,
                                onGoHome = {
                                    viewModel.clearSession()
                                    navController.popBackStack<HomeRoute>(inclusive = false)
                                },
                                onBackAfterSuccess = exitAfterSaveToOrigin,
                            )
                        }

                        composable<VideoHomeRoute> {
                            VideoHomeScreen(
                                uiState = videoUiState,
                                queue = videoQueue,
                                batchState = videoBatchState,
                                saveFolder = videoSaveFolder,
                                onBack = { navController.popBackStack() },
                                onPickVideos = { pickVideosLauncher.launch(VIDEO_MIME_TYPES) },
                                onOpenItemConfig = { itemId ->
                                    navController.navigate(VideoItemConfigRoute(itemId)) {
                                        launchSingleTop = true
                                    }
                                },
                                onRemoveItem = videoViewModel::removeItem,
                                onClearQueue = videoViewModel::clearQueue,
                                onPickSaveFolder = { pickSaveFolderLauncher.launch(null) },
                                onResetSaveFolder = videoViewModel::clearSaveFolder,
                                onSelectFormat = videoViewModel::setGlobalFormat,
                                onSelectBitrate = videoViewModel::setGlobalBitrate,
                                onSelectM4aBitrate = videoViewModel::setGlobalM4aBitrate,
                                onToggleStreamCopy = { enabled ->
                                    videoViewModel.setGlobalExtractionMode(
                                        if (enabled) com.example.video.model.ExtractionMode.STREAM_COPY
                                        else com.example.video.model.ExtractionMode.RE_ENCODE,
                                    )
                                },
                                onStartConversion = requestStartVideoConversion,
                                onOpenProgress = {
                                    navController.navigate(VideoProgressRoute) { launchSingleTop = true }
                                },
                                onOpenResults = {
                                    navController.navigate(VideoResultsRoute) { launchSingleTop = true }
                                },
                            )
                        }

                        composable<VideoItemConfigRoute> { entry ->
                            val route = entry.toRoute<VideoItemConfigRoute>()
                            val item = videoQueue.firstOrNull { it.id == route.itemId }
                            if (item == null) {
                                LaunchedEffect(Unit) { navController.popBackStack() }
                            } else {
                                VideoItemConfigScreen(
                                    item = item,
                                    canConvertDirectly = videoQueue.size == 1 && !videoBatchState.isRunning,
                                    onBack = { navController.popBackStack() },
                                    onCaptureFrame = { ts ->
                                        videoViewModel.captureCurrentFrameAsCover(item.id, ts)
                                    },
                                    onUseOriginalThumbnail = {
                                        videoViewModel.setCoverUseOriginalThumbnail(item.id)
                                    },
                                    onOpenFramePicker = {
                                        videoViewModel.openFramePicker(item.id)
                                    },
                                    onPickCoverGallery = {
                                        videoCoverTargetItemId = item.id
                                        pickVideoCoverGalleryLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                                    onPickCoverFiles = {
                                        videoCoverTargetItemId = item.id
                                        pickVideoCoverFileLauncher.launch(arrayOf("image/*"))
                                    },
                                    onSetCoverNone = { videoViewModel.setCoverNone(item.id) },
                                    onOpenCrop = {
                                        navController.navigate(VideoCoverCropRoute(item.id, startInPreview = false)) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onOpenPreview = {
                                        navController.navigate(VideoCoverCropRoute(item.id, startInPreview = true)) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onTrimChange = { start, end ->
                                        videoViewModel.updateItemTrim(item.id, start, end)
                                    },
                                    onResetTrim = { videoViewModel.resetItemTrim(item.id) },
                                    onOutputFileNameChange = { name ->
                                        videoViewModel.updateItemOutputFileName(item.id, name)
                                    },
                                    onMetadataChange = { meta ->
                                        videoViewModel.updateItemMetadata(item.id, meta)
                                    },
                                    onSelectFormat = { fmt ->
                                        videoViewModel.updateItemFormat(item.id, fmt)
                                    },
                                    onSelectBitrate = { br ->
                                        videoViewModel.updateItemBitrate(item.id, br)
                                    },
                                    onSelectM4aBitrate = { br ->
                                        videoViewModel.updateItemM4aBitrate(item.id, br)
                                    },
                                    onToggleStreamCopy = { enabled ->
                                        videoViewModel.updateItemExtractionMode(
                                            item.id,
                                            if (enabled) com.example.video.model.ExtractionMode.STREAM_COPY
                                            else com.example.video.model.ExtractionMode.RE_ENCODE,
                                        )
                                    },
                                    onConvertNow = {
                                        requestStartVideoConversion()
                                    },
                                )
                            }
                        }

                        composable<VideoCoverCropRoute> { entry ->
                            val route = entry.toRoute<VideoCoverCropRoute>()
                            val item = videoQueue.firstOrNull { it.id == route.itemId }
                            if (item == null) {
                                LaunchedEffect(Unit) { navController.popBackStack() }
                            } else {
                                VideoCoverCropScreen(
                                    item = item,
                                    startInPreview = route.startInPreview,
                                    isApplying = videoUiState.isApplyingCover,
                                    onBack = { navController.popBackStack() },
                                    onPickFromGallery = {
                                        videoCoverTargetItemId = item.id
                                        pickVideoCoverGalleryLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                                    onPickFromFiles = {
                                        videoCoverTargetItemId = item.id
                                        pickVideoCoverFileLauncher.launch(arrayOf("image/*"))
                                    },
                                    onApply = { transform, rot, size, fmt, jpegQ ->
                                        videoViewModel.applyCoverCrop(
                                            itemId = item.id,
                                            transform = transform,
                                            rotationDegrees = rot,
                                            outputSize = size,
                                            outputFormat = fmt,
                                            jpegQuality = jpegQ,
                                            onApplied = { navController.popBackStack() },
                                        )
                                    },
                                )
                            }
                        }

                        composable<VideoProgressRoute> {
                            VideoConversionProgressScreen(
                                queue = videoQueue,
                                batchState = videoBatchState,
                                onBack = { navController.popBackStack() },
                                onCancel = { VideoConversionService.cancel(context) },
                                onOpenResults = {
                                    navController.navigate(VideoResultsRoute) {
                                        popUpTo<VideoProgressRoute> { inclusive = true }
                                        launchSingleTop = true
                                    }
                                },
                            )
                        }

                        composable<VideoResultsRoute> {
                            VideoResultsScreen(
                                batchState = videoBatchState,
                                onBack = { navController.popBackStack() },
                                onShare = { result ->
                                    val launched = runCatching {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = result.format.mimeType
                                            putExtra(Intent.EXTRA_STREAM, Uri.parse(result.outputUriString))
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(
                                                shareIntent,
                                                context.getString(R.string.processing_share_chooser),
                                            ),
                                        )
                                    }.isSuccess
                                    if (!launched) {
                                        videoViewModel.emitMessage(context.getString(R.string.error_share_failed))
                                    }
                                },
                                onOpenLocation = { result ->
                                    val folderUri = result.parentFolderUriString?.let { Uri.parse(it) }
                                    val opened = runCatching {
                                        val targetUri = if (folderUri != null) {
                                            val docId = DocumentsContract.getTreeDocumentId(folderUri)
                                            DocumentsContract.buildDocumentUriUsingTree(folderUri, docId)
                                        } else {
                                            DocumentsContract.buildDocumentUri(
                                                "com.android.externalstorage.documents",
                                                "primary:Music/Ghilaf",
                                            )
                                        }
                                        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(targetUri, DocumentsContract.Document.MIME_TYPE_DIR)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(viewIntent)
                                    }.isSuccess
                                    if (!opened) {
                                        val msg = videoSaveFolder.displayName
                                            ?.takeIf { result.parentFolderUriString != null && it.isNotBlank() }
                                            ?.let { context.getString(R.string.video_location_saved_folder, it) }
                                            ?: context.getString(R.string.video_location_saved_default)
                                        videoViewModel.emitMessage(msg)
                                    }
                                },
                                onEditCover = { result ->
                                    viewModel.openAudioUri(
                                        uri = Uri.parse(result.outputUriString),
                                        onLoaded = { openDetailsFromOrigin(AudioEditOrigin.VIDEO_RESULTS) },
                                    )
                                },
                                onPlaybackError = videoViewModel::emitMessage,
                                onConvertMore = {
                                    videoViewModel.clearQueue()
                                    navController.popBackStack<VideoHomeRoute>(inclusive = false)
                                },
                                onGoHome = {
                                    navController.popBackStack<HomeRoute>(inclusive = false)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showThemeDialog) {
        ThemePickerDialog(
            currentMode = themeMode,
            onSelect = { mode ->
                viewModel.setThemeMode(mode)
                showThemeDialog = false
            },
            onDismiss = { showThemeDialog = false },
        )
    }

    if (showFormatsSheet) {
        FormatsInfoSheet(onDismiss = { showFormatsSheet = false })
    }

    selectedHistoryItem?.let { item ->
        HistoryDetailSheet(
            item = item,
            onDismiss = { selectedHistoryItem = null },
            onReopen = {
                selectedHistoryItem = null
                val origin = if (isHistorySelected) AudioEditOrigin.HISTORY else AudioEditOrigin.HOME
                viewModel.reopenHistoryItem(item, onLoaded = { openDetailsFromOrigin(origin) })
            },
            onDelete = {
                selectedHistoryItem = null
                viewModel.deleteHistoryItem(item.id)
            },
        )
    }

    val framePicker = videoUiState.framePicker
    if (framePicker.isOpen) {
        val targetItem = framePicker.itemId?.let { id -> videoQueue.firstOrNull { it.id == id } }
        if (targetItem != null) {
            VideoFramePickerSheet(
                state = framePicker,
                durationMs = targetItem.durationMs,
                onTimestampDrag = videoViewModel::updateFramePickerTimestamp,
                onRequestFrame = videoViewModel::requestFramePickerPreview,
                onConfirm = videoViewModel::confirmFramePickerSelection,
                onDismiss = { videoViewModel.closeFramePicker() },
            )
        }
    }
}
