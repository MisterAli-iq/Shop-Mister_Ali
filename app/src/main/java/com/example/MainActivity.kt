package com.example

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Publish
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.config.StoreConfig
import com.example.data.AppUpdateManager
import com.example.data.DeveloperAuthManager
import com.example.data.DownloadStatus
import com.example.data.FavoriteUpdateNotifier
import com.example.data.LocalStorePreferences
import com.example.data.StoreApp
import com.example.data.StoreRepository
import com.example.data.UiState
import com.example.data.configureAppCheck
import com.example.ui.screens.AppDetailScreen
import com.example.ui.screens.DeveloperAppEditorScreen
import com.example.ui.screens.DeveloperDashboardScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StorefrontScreen
import com.example.ui.theme.MrAliStoreTheme
import com.example.viewmodel.StoreViewModel
import com.google.firebase.firestore.FirebaseFirestore

sealed interface StoreRoute {
    data object Storefront : StoreRoute
    data class AppDetail(val appId: String) : StoreRoute
    data object Downloads : StoreRoute
    data object Settings : StoreRoute
    data object DeveloperDashboard : StoreRoute
    data class DeveloperEditor(val editingAppId: String? = null) : StoreRoute
}

class MainActivity : ComponentActivity() {

    private var deepLinkAppIdState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure App Check with launch intent BEFORE any UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        extractDeepLinkAppId(intent)?.let { deepLinkAppIdState.value = it }

        setContent {
            MrAliStoreTheme(darkTheme = false) {
                MrAliStoreAppHost(
                    pendingDeepLinkAppId = deepLinkAppIdState.value,
                    onConsumeDeepLink = { deepLinkAppIdState.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractDeepLinkAppId(intent)?.let { deepLinkAppIdState.value = it }
    }

    private fun extractDeepLinkAppId(intent: Intent?): String? {
        val data = intent?.data ?: return null
        return when (data.scheme?.lowercase()) {
            StoreConfig.STORE_DEEP_LINK_SCHEME -> {
                if (data.host.equals("app", ignoreCase = true)) {
                    data.pathSegments.firstOrNull()?.takeIf { it.isNotBlank() }
                } else null
            }
            "https", "http" -> {
                val segments = data.pathSegments
                if (segments.size >= 2 && segments[0].equals("app", ignoreCase = true)) {
                    segments[1].takeIf { it.isNotBlank() }
                } else null
            }
            else -> null
        }
    }
}

@Composable
private fun MrAliStoreAppHost(
    pendingDeepLinkAppId: String?,
    onConsumeDeepLink: () -> Unit
) {
    val storeViewModel: StoreViewModel = viewModel(
        key = "public_storefront",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                StoreViewModel(
                    repository = StoreRepository(db),
                    localPrefs = LocalStorePreferences(app),
                    databaseId = databaseId
                )
            }
        }
    )

    StoreShell(
        viewModel = storeViewModel,
        pendingDeepLinkAppId = pendingDeepLinkAppId,
        onConsumeDeepLink = onConsumeDeepLink
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StoreShell(
    viewModel: StoreViewModel,
    pendingDeepLinkAppId: String?,
    onConsumeDeepLink: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val allAppsState by viewModel.appsState.collectAsStateWithLifecycle()
    val filteredPublicApps by viewModel.filteredPublicApps.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val userPrefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val favoritesOnly by viewModel.favoritesOnly.collectAsStateWithLifecycle()
    val installedAppsMap by viewModel.installedAppsMap.collectAsStateWithLifecycle()
    val installingAppIds by viewModel.installingAppIds.collectAsStateWithLifecycle()
    val installingDownloadIds by viewModel.installingDownloadIds.collectAsStateWithLifecycle()
    val existingDownloadIds by viewModel.existingDownloadIds.collectAsStateWithLifecycle()
    val completedApkByAppId by viewModel.completedExistingApkByAppId.collectAsStateWithLifecycle()
    val selectedApp by viewModel.selectedApp.collectAsStateWithLifecycle()
    val selectedAppVersions by viewModel.selectedAppVersions.collectAsStateWithLifecycle()
    val selectedAppScreenshots by viewModel.selectedAppScreenshots.collectAsStateWithLifecycle()
    val allDownloads by viewModel.allDownloads.collectAsStateWithLifecycle()
    val activeProgressByVersionId by viewModel.activeProgressByVersionId.collectAsStateWithLifecycle()
    val activeDownloadCount by viewModel.activeDownloadCount.collectAsStateWithLifecycle()
    val liveUpdateCheckState by viewModel.liveUpdateCheckState.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val isPrimaryOwner by viewModel.isPrimaryOwner.collectAsStateWithLifecycle()
    val canPublish by viewModel.canPublish.collectAsStateWithLifecycle()
    val moderatorsState by viewModel.moderatorsState.collectAsStateWithLifecycle()
    val developerAppsState by viewModel.developerAppsState.collectAsStateWithLifecycle()
    val editingAppScreenshots by viewModel.editingAppScreenshots.collectAsStateWithLifecycle()
    val developerUploadProgress by viewModel.developerUploadProgress.collectAsStateWithLifecycle()
    val isDeveloperBusy by viewModel.isDeveloperBusy.collectAsStateWithLifecycle()

    var currentRoute by remember { mutableStateOf<StoreRoute>(StoreRoute.Storefront) }
    var pendingFavoriteApp by remember { mutableStateOf<StoreApp?>(null) }

    // Runtime notification permission request on Android 13+ when favoriting an app
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingFavoriteApp
        pendingFavoriteApp = null
        if (pending != null) {
            viewModel.toggleFavorite(context, pending)
        }
        if (granted) {
            viewModel.checkAndNotifyFavoriteUpdates(context)
        }
    }

    val handleToggleFavorite: (StoreApp) -> Unit = { app ->
        val isAdding = app.id !in userPrefs.favoriteAppIds
        if (isAdding && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !FavoriteUpdateNotifier.hasNotificationPermission(context)
        ) {
            pendingFavoriteApp = app
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.toggleFavorite(context, app)
        }
    }

    // Silent Google Sign-In, quiet GitHub Releases check, and in-app PackageInstaller result listener
    LaunchedEffect(Unit) {
        viewModel.observeInstallEvents(context)
        DeveloperAuthManager.attemptSilentGoogleSignIn(
            context = context,
            credentialManager = credentialManager,
            scope = scope
        )
        AppUpdateManager.checkSilentlyIfDue(context)
    }

    // Listen for live app installs, updates, and uninstalls so buttons update immediately & auto-delete works
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                val pkg = intent.data?.schemeSpecificPart?.takeIf { it.isNotBlank() } ?: return
                val isAddedOrReplaced = action == Intent.ACTION_PACKAGE_ADDED || action == Intent.ACTION_PACKAGE_REPLACED
                viewModel.onPackageEvent(context, pkg, isAddedOrReplaced)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    // Refresh installed apps whenever returning to the store (e.g. after install/uninstall)
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshInstalledApps(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Refresh installed packages & sync GitHub Releases ONLY when app list or saved history changes (never on download progress ticks)
    LaunchedEffect(allAppsState, userPrefs.downloadHistory.size) {
        viewModel.refreshInstalledApps(context)
        if (allAppsState is UiState.Success) {
            viewModel.syncGitHubLinkedApps(context)
        }
    }

    LaunchedEffect(allAppsState, userPrefs.favoriteAppIds, installedAppsMap) {
        viewModel.checkAndNotifyFavoriteUpdates(context)
    }

    val appsById = remember(allAppsState) {
        (allAppsState as? UiState.Success)?.data?.associateBy { it.id }.orEmpty()
    }

    LaunchedEffect(pendingDeepLinkAppId) {
        if (!pendingDeepLinkAppId.isNullOrBlank()) {
            viewModel.selectApp(pendingDeepLinkAppId)
            currentRoute = StoreRoute.AppDetail(pendingDeepLinkAppId)
            onConsumeDeepLink()
        }
    }

    LaunchedEffect(snackbarMessage) {
        if (!snackbarMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(snackbarMessage!!)
            viewModel.consumeSnackbar()
        }
    }

    val navigateToAppDetail: (String) -> Unit = { appId ->
        viewModel.selectApp(appId)
        currentRoute = StoreRoute.AppDetail(appId)
    }

    val downloadLatestOf: (StoreApp) -> Unit = { app ->
        viewModel.downloadVersion(
            context = context,
            app = app,
            versionId = app.latestVersionId,
            versionName = app.latestVersionName,
            versionCode = app.latestVersionCode,
            storageType = app.latestApkStorageType,
            apkUrl = app.latestApkUrl,
            fileName = app.latestApkFileName,
            expectedSizeBytes = app.latestApkSizeBytes
        )
    }

    when (val route = currentRoute) {
        is StoreRoute.DeveloperDashboard -> {
            if (!canPublish) {
                currentRoute = StoreRoute.Storefront
            } else {
                DeveloperDashboardScreen(
                    appsState = developerAppsState,
                    isPrimaryOwner = isPrimaryOwner,
                    moderatorsState = moderatorsState,
                    uploadProgress = developerUploadProgress,
                    isBusy = isDeveloperBusy,
                    snackbarHostState = snackbarHostState,
                    onBack = { currentRoute = StoreRoute.Storefront },
                    onAddModerator = { email -> viewModel.addModerator(email) },
                    onRemoveModerator = { email -> viewModel.removeModerator(email) },
                    onPublishNewApp = {
                        viewModel.setEditingAppId(null)
                        currentRoute = StoreRoute.DeveloperEditor(editingAppId = null)
                    },
                    onEditApp = { app ->
                        viewModel.setEditingAppId(app.id)
                        currentRoute = StoreRoute.DeveloperEditor(editingAppId = app.id)
                    },
                    onTogglePublished = { app -> viewModel.toggleAppPublished(app) },
                    onDeleteApp = { app -> viewModel.deleteApp(app) },
                    onPublishUpdate = { app, verName, verCode, notes, apkUri, directUrl, fileName, fileSize, iconDataUri, repoUrl ->
                        viewModel.publishAppVersionUpdate(
                            context = context,
                            app = app,
                            versionName = verName,
                            versionCode = verCode,
                            releaseNotes = notes,
                            apkUri = apkUri,
                            directApkUrl = directUrl,
                            fileName = fileName,
                            fileSizeBytes = fileSize,
                            updatedIconDataUri = iconDataUri,
                            githubRepoUrl = repoUrl
                        )
                    }
                )
            }
        }

        is StoreRoute.DeveloperEditor -> {
            if (!canPublish) {
                currentRoute = StoreRoute.Storefront
            } else {
                val editingApp = route.editingAppId?.let { id ->
                    (developerAppsState as? UiState.Success)?.data?.firstOrNull { it.id == id }
                }
                DeveloperAppEditorScreen(
                    editingApp = editingApp,
                    existingScreenshots = if (editingApp != null) editingAppScreenshots else emptyList(),
                    uploadProgress = developerUploadProgress,
                    isBusy = isDeveloperBusy,
                    snackbarHostState = snackbarHostState,
                    onBack = {
                        viewModel.setEditingAppId(null)
                        currentRoute = StoreRoute.DeveloperDashboard
                    },
                    onPublishNew = { name, desc, pkg, iconUri, verName, verCode, apkUri, directUrl, fileName, fileSize, shots, repoUrl, notes ->
                        viewModel.publishNewApp(
                            context = context,
                            name = name,
                            description = desc,
                            packageName = pkg,
                            iconDataUri = iconUri,
                            versionName = verName,
                            versionCode = verCode,
                            apkUri = apkUri,
                            directApkUrl = directUrl,
                            fileName = fileName,
                            fileSizeBytes = fileSize,
                            screenshotDataUris = shots,
                            githubRepoUrl = repoUrl,
                            releaseNotes = notes,
                            onSuccess = {
                                viewModel.setEditingAppId(null)
                                currentRoute = StoreRoute.DeveloperDashboard
                            }
                        )
                    },
                    onSaveEdit = { app, name, desc, iconUri, newShots, removedIds, repoUrl ->
                        viewModel.saveAppEdits(
                            app = app,
                            name = name,
                            description = desc,
                            iconDataUri = iconUri,
                            newScreenshotDataUris = newShots,
                            screenshotIdsToRemove = removedIds,
                            githubRepoUrl = repoUrl,
                            onSuccess = {
                                viewModel.setEditingAppId(null)
                                currentRoute = StoreRoute.DeveloperDashboard
                            }
                        )
                    },
                    onMessage = { viewModel.showMessage(it) }
                )
            }
        }

        is StoreRoute.Settings -> {
            SettingsScreen(
                currentUser = currentUser,
                canPublish = canPublish,
                downloadsCount = allDownloads.size,
                activeDownloadCount = activeDownloadCount,
                autoInstallEnabled = userPrefs.autoInstallEnabled,
                deleteApkAfterInstall = userPrefs.deleteApkAfterInstall,
                snackbarHostState = snackbarHostState,
                onBack = { currentRoute = StoreRoute.Storefront },
                onOpenDownloads = { currentRoute = StoreRoute.Downloads },
                onToggleAutoInstall = { enabled -> viewModel.setAutoInstallEnabled(enabled) },
                onToggleDeleteAfterInstall = { enabled -> viewModel.setDeleteApkAfterInstall(enabled) },
                onDownloadSelfUpdate = { release ->
                    viewModel.downloadSelfUpdateInApp(context, release)
                    currentRoute = StoreRoute.Downloads
                },
                onAuthMessage = { viewModel.showMessage(it) }
            )
        }

        is StoreRoute.Downloads -> {
            DownloadsScreen(
                downloads = allDownloads,
                appsById = appsById,
                installedAppsMap = installedAppsMap,
                installingDownloadIds = installingDownloadIds,
                existingDownloadIds = existingDownloadIds,
                snackbarHostState = snackbarHostState,
                onBack = { currentRoute = StoreRoute.Storefront },
                onOpenApp = { appId -> navigateToAppDetail(appId) },
                onInstallApk = { item, pkg ->
                    viewModel.installDownloadedApk(
                        context = context,
                        localFilePath = item.localFilePath,
                        packageName = pkg,
                        appId = item.appId,
                        downloadId = item.id,
                        appName = item.appName
                    )
                },
                onOpenInstalledApp = { pkg -> viewModel.openInstalledApp(context, pkg) },
                onUpdateApp = downloadLatestOf,
                onCancelDownload = { downloadId -> viewModel.cancelDownload(downloadId) },
                onRetryDownload = { item -> viewModel.retryDownload(context, item) },
                onDeleteItem = { item -> viewModel.deleteDownloadItem(item) },
                onClearHistory = { viewModel.clearDownloadHistory() },
                onMessage = { viewModel.showMessage(it) }
            )
        }

        is StoreRoute.AppDetail -> {
            val detailApp = selectedApp?.takeIf { it.id == route.appId }
                ?: appsById[route.appId]
            val readyApkForDetail = completedApkByAppId[route.appId]
            val detailPkg = detailApp?.packageName?.trim().orEmpty()
                .ifBlank { readyApkForDetail?.packageName.orEmpty() }
            val installedDetailInfo = detailPkg.takeIf { it.isNotBlank() }?.let { installedAppsMap[it] }
            val completedDownloadsForAppByVersion = remember(userPrefs.downloadHistory, route.appId) {
                userPrefs.downloadHistory
                    .filter { it.appId == route.appId && it.status == DownloadStatus.COMPLETED && it.localFilePath.isNotBlank() }
                    .associateBy { it.versionId }
            }
            AppDetailScreen(
                app = detailApp,
                versions = selectedAppVersions,
                screenshots = selectedAppScreenshots,
                isFavorite = route.appId in userPrefs.favoriteAppIds,
                installedAppInfo = installedDetailInfo,
                readyToInstallDownload = readyApkForDetail,
                isInstalling = route.appId in installingAppIds,
                existingDownloadIds = existingDownloadIds,
                completedDownloadsByVersionId = completedDownloadsForAppByVersion,
                databaseId = viewModel.databaseIdValue,
                activeDownloadProgressMap = activeProgressByVersionId,
                activeDownloadCount = activeDownloadCount,
                totalDownloadCount = allDownloads.size,
                liveUpdateCheckState = liveUpdateCheckState,
                snackbarHostState = snackbarHostState,
                onBack = {
                    viewModel.selectApp(null)
                    currentRoute = StoreRoute.Storefront
                },
                onOpenDownloads = { currentRoute = StoreRoute.Downloads },
                onToggleFavorite = handleToggleFavorite,
                onDownloadLatest = downloadLatestOf,
                onDownloadVersion = { app, ver ->
                    viewModel.downloadVersion(
                        context = context,
                        app = app,
                        versionId = ver.id,
                        versionName = ver.versionName,
                        versionCode = ver.versionCode,
                        storageType = ver.storageType,
                        apkUrl = ver.apkUrl,
                        fileName = ver.fileName,
                        expectedSizeBytes = ver.fileSizeBytes
                    )
                },
                onOpenInstalledApp = { pkg -> viewModel.openInstalledApp(context, pkg) },
                onUninstallApp = { pkg -> viewModel.uninstallApp(context, pkg) },
                onInstallApk = { item ->
                    val pkg = item.packageName.ifBlank { detailPkg }
                    viewModel.installDownloadedApk(
                        context = context,
                        localFilePath = item.localFilePath,
                        packageName = pkg,
                        appId = item.appId,
                        downloadId = item.id,
                        appName = item.appName
                    )
                },
                onTestUpdateCheckEndpoint = { app -> viewModel.testLiveUpdateEndpoint(app) },
                onMessage = { viewModel.showMessage(it) }
            )
        }

        StoreRoute.Storefront -> {
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = StoreConfig.STORE_NAME_AR,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        actions = {
                            // Publish button next to Downloads — visible ONLY to primary owner or owner-approved moderators
                            if (canPublish) {
                                FilledTonalButton(
                                    onClick = { currentRoute = StoreRoute.DeveloperDashboard },
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier.testTag("topbar_publish_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Publish,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "نشر",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                            }

                            FilledTonalButton(
                                onClick = { currentRoute = StoreRoute.Downloads },
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (activeDownloadCount > 0) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    },
                                    contentColor = if (activeDownloadCount > 0) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    }
                                ),
                                modifier = Modifier.testTag("topbar_downloads_button")
                            ) {
                                if (activeDownloadCount > 0) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "التنزيلات",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                val badgeNumber = if (activeDownloadCount > 0) activeDownloadCount else allDownloads.size
                                if (badgeNumber > 0) {
                                    Spacer(Modifier.width(4.dp))
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = if (activeDownloadCount > 0) {
                                            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.22f)
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    ) {
                                        Text(
                                            text = if (badgeNumber > 99) "99+" else badgeNumber.toString(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = { currentRoute = StoreRoute.Settings },
                                modifier = Modifier.testTag("topbar_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Settings,
                                    contentDescription = "الإعدادات",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background
                        )
                    )
                }
            ) { innerPadding ->
                StorefrontScreen(
                    appsState = filteredPublicApps,
                    searchQuery = searchQuery,
                    selectedSort = userPrefs.selectedSort,
                    favoriteAppIds = userPrefs.favoriteAppIds,
                    favoritesOnly = favoritesOnly,
                    installedAppsMap = installedAppsMap,
                    completedApkByAppId = completedApkByAppId,
                    installingAppIds = installingAppIds,
                    activeDownloadProgressMap = activeProgressByVersionId,
                    onSearchChange = { viewModel.setSearchQuery(it) },
                    onSortSelect = { viewModel.selectSort(it) },
                    onToggleFavoritesOnly = { viewModel.toggleFavoritesOnly() },
                    onToggleFavorite = handleToggleFavorite,
                    onAppClick = { app -> navigateToAppDetail(app.id) },
                    onDownloadClick = downloadLatestOf,
                    onOpenInstalledApp = { pkg -> viewModel.openInstalledApp(context, pkg) },
                    onInstallApk = { item ->
                        val pkg = item.packageName.ifBlank { appsById[item.appId]?.packageName.orEmpty() }
                        viewModel.installDownloadedApk(
                            context = context,
                            localFilePath = item.localFilePath,
                            packageName = pkg,
                            appId = item.appId,
                            downloadId = item.id,
                            appName = item.appName
                        )
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                )
            }
        }
    }
}
