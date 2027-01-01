package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.config.StoreConfig
import android.os.Build
import com.example.data.AppScreenshot
import com.example.data.AppUpdateManager
import com.example.data.AppUpdateReleaseInfo
import com.example.data.AppVersion
import com.example.data.DeveloperAuthManager
import com.example.data.DownloadStatus
import com.example.data.FavoriteUpdateNotifier
import com.example.data.GitHubRepoFetcher
import com.example.data.InAppDownloadItem
import com.example.data.InstalledAppInfo
import com.example.data.InstalledAppManager
import com.example.data.LiveUpdateCheckResult
import com.example.data.LocalDownloadRecord
import com.example.data.LocalStorePreferences
import com.example.data.MediaAndApkProcessor
import com.example.data.SortOption
import com.example.data.StoreApp
import com.example.data.StoreModerator
import com.example.data.StoreRepository
import com.example.data.UiState
import com.example.data.UserStorePreferences
import com.example.service.AutoInstallAccessibilityService
import com.example.service.AutoInstallCoordinator
import com.example.service.InAppInstallEvent
import com.example.service.InAppPackageInstaller
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val VM_TAG = "StoreViewModel"

@OptIn(ExperimentalCoroutinesApi::class)
class StoreViewModel(
    private val repository: StoreRepository,
    private val localPrefs: LocalStorePreferences,
    private val databaseId: String
) : ViewModel() {

    val databaseIdValue: String get() = databaseId

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val userPreferences: StateFlow<UserStorePreferences> = localPrefs.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UserStorePreferences()
        )

    // Live GitHub Releases overlay for apps linked to a GitHub repository
    private val _liveGitHubReleases = MutableStateFlow<Map<String, AppUpdateReleaseInfo>>(emptyMap())
    private val lastRepoSyncMillis = mutableMapOf<String, Long>()
    private val autoPersistedRepoVersions = mutableSetOf<String>()

    private fun applyLiveReleaseIfNewer(app: StoreApp, live: AppUpdateReleaseInfo?): StoreApp {
        if (live == null || live.apkDownloadUrl.isBlank()) return app
        if (!AppUpdateManager.isRemoteVersionNewer(app.latestVersionName, live.versionName)) return app
        val derivedCode = maxOf(
            app.latestVersionCode + 1L,
            GitHubRepoFetcher.deriveMonotonicVersionCode(live.versionName)
        )
        return app.copy(
            latestVersionId = "gh_${live.tagName.replace(Regex("[^a-zA-Z0-9_-]"), "_")}",
            latestVersionName = live.versionName,
            latestVersionCode = derivedCode,
            latestApkUrl = live.apkDownloadUrl,
            latestApkStorageType = "url",
            latestApkFileName = live.apkFileName.ifBlank { "${app.name}-v${live.versionName}.apk" },
            latestApkSizeBytes = if (live.apkSizeBytes > 0L) live.apkSizeBytes else app.latestApkSizeBytes,
            latestReleaseNotes = live.changelog.ifBlank { app.latestReleaseNotes }
        )
    }

    private val rawPublishedAppsState: StateFlow<UiState<List<StoreApp>>> = repository.observePublishedApps()
        .map<List<StoreApp>, UiState<List<StoreApp>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(VM_TAG, "Error observing apps", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "تعذر تحميل التطبيقات من المتجر."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val appsState: StateFlow<UiState<List<StoreApp>>> = combine(
        rawPublishedAppsState,
        _liveGitHubReleases
    ) { state, liveMap ->
        when (state) {
            is UiState.Success -> {
                if (liveMap.isEmpty()) state
                else UiState.Success(state.data.map { app -> applyLiveReleaseIfNewer(app, liveMap[app.id]) })
            }
            else -> state
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = UiState.Loading
    )

    // Live Google Sign-In state from FirebaseAuth
    val currentUser: StateFlow<FirebaseUser?> = callbackFlow {
        val auth = Firebase.auth
        trySend(auth.currentUser)
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            trySend(firebaseAuth.currentUser)
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = Firebase.auth.currentUser
    )

    val isPrimaryOwner: StateFlow<Boolean> = currentUser
        .map { user -> DeveloperAuthManager.isPrimaryOwner(user) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = DeveloperAuthManager.isPrimaryOwner(Firebase.auth.currentUser)
        )

    val isApprovedModerator: StateFlow<Boolean> = currentUser
        .flatMapLatest { user ->
            if (user == null || DeveloperAuthManager.isPrimaryOwner(user)) {
                flowOf(false)
            } else {
                val verifiedEmail = DeveloperAuthManager.normalizedVerifiedEmail(user)
                if (verifiedEmail == null) flowOf(false)
                else repository.observeIsModerator(verifiedEmail)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = false
        )

    val canPublish: StateFlow<Boolean> = combine(
        isPrimaryOwner,
        isApprovedModerator
    ) { owner, mod -> owner || mod }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = DeveloperAuthManager.isPrimaryOwner(Firebase.auth.currentUser)
        )

    val moderatorsState: StateFlow<UiState<List<StoreModerator>>> = isPrimaryOwner
        .flatMapLatest { owner ->
            if (!owner) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeModerators()
                    .map<List<StoreModerator>, UiState<List<StoreModerator>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(VM_TAG, "Error observing moderators", rootError)
                        emit(UiState.Error(rootError.localizedMessage ?: "تعذر تحميل قائمة المشرفين."))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Success(emptyList())
        )

    val developerAppsState: StateFlow<UiState<List<StoreApp>>> = canPublish
        .flatMapLatest { authorized ->
            if (!authorized) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeAllAppsForDeveloper()
                    .map<List<StoreApp>, UiState<List<StoreApp>>> { list ->
                        UiState.Success(
                            list.sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                        )
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(VM_TAG, "Error observing publisher apps", rootError)
                        emit(UiState.Error(rootError.localizedMessage ?: "تعذر تحميل تطبيقات النشر."))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    private val _editingAppId = MutableStateFlow<String?>(null)
    val editingAppScreenshots: StateFlow<List<AppScreenshot>> = combine(
        canPublish,
        _editingAppId
    ) { authorized, appId -> authorized to appId }
        .flatMapLatest { (authorized, appId) ->
            if (!authorized || appId.isNullOrBlank()) flowOf(emptyList())
            else repository.observeScreenshots(appId, includeHidden = true).catch { emit(emptyList()) }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    private val _developerUploadProgress = MutableStateFlow<Pair<String, Float>?>(null)
    val developerUploadProgress: StateFlow<Pair<String, Float>?> = _developerUploadProgress.asStateFlow()

    private val _isDeveloperBusy = MutableStateFlow(false)
    val isDeveloperBusy: StateFlow<Boolean> = _isDeveloperBusy.asStateFlow()

    private val _favoritesOnly = MutableStateFlow(false)
    val favoritesOnly: StateFlow<Boolean> = _favoritesOnly.asStateFlow()

    val filteredPublicApps: StateFlow<UiState<List<StoreApp>>> = combine(
        appsState,
        searchQuery,
        userPreferences,
        favoritesOnly
    ) { state, query, prefs, onlyFavs ->
        when (state) {
            is UiState.Loading -> UiState.Loading
            is UiState.Error -> state
            is UiState.Success -> {
                val visibleApps = state.data.filter { app ->
                    app.published && (!onlyFavs || app.id in prefs.favoriteAppIds)
                }
                val q = query.trim().lowercase()
                val matched = visibleApps.filter { app ->
                    q.isEmpty() ||
                        app.name.lowercase().contains(q) ||
                        app.shortDescription.lowercase().contains(q) ||
                        app.fullDescription.lowercase().contains(q) ||
                        app.category.lowercase().contains(q) ||
                        app.packageName.lowercase().contains(q)
                }
                val sorted = when (prefs.selectedSort) {
                    SortOption.NEWEST -> matched.sortedByDescending {
                        it.createdAt ?: Timestamp(0, 0)
                    }
                    SortOption.MOST_DOWNLOADED -> matched.sortedWith(
                        compareByDescending<StoreApp> { it.downloadsCount }
                            .thenByDescending { it.createdAt ?: Timestamp(0, 0) }
                    )
                    SortOption.RECENTLY_UPDATED -> matched.sortedByDescending {
                        it.lastVersionAt ?: it.updatedAt ?: it.createdAt ?: Timestamp(0, 0)
                    }
                }
                UiState.Success(sorted)
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = UiState.Loading
    )

    val appsWithAvailableUpdates: StateFlow<List<Pair<StoreApp, LocalDownloadRecord>>> = combine(
        appsState,
        userPreferences
    ) { state, prefs ->
        if (state !is UiState.Success) return@combine emptyList()
        state.data.filter { it.published }.mapNotNull { app ->
            val rec = prefs.downloadedVersions[app.id] ?: return@mapNotNull null
            val hasNewer = app.latestVersionCode > rec.versionCode ||
                StoreConfig.compareSemanticVersions(app.latestVersionName, rec.versionName) > 0
            if (hasNewer) app to rec else null
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = emptyList()
    )

    val storeSelfUpdateApp: StateFlow<StoreApp?> = appsState
        .map { state ->
            if (state !is UiState.Success) return@map null
            val selfEntry = state.data.firstOrNull { app ->
                app.published && (
                    app.storeSelfApp ||
                        app.packageName.equals(BuildConfig.APPLICATION_ID, ignoreCase = true)
                    )
            } ?: return@map null
            val isNewer = selfEntry.latestVersionCode > BuildConfig.VERSION_CODE.toLong() ||
                StoreConfig.compareSemanticVersions(selfEntry.latestVersionName, BuildConfig.VERSION_NAME) > 0
            if (isNewer) selfEntry else null
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    private val _selectedAppId = MutableStateFlow<String?>(null)

    val selectedApp: StateFlow<StoreApp?> = combine(
        _selectedAppId.flatMapLatest { appId ->
            if (appId.isNullOrBlank()) flowOf(null)
            else repository.observeApp(appId).catch { emit(null) }
        },
        _liveGitHubReleases
    ) { app, liveMap ->
        app?.let { applyLiveReleaseIfNewer(it, liveMap[it.id]) }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = null
    )

    val selectedAppVersions: StateFlow<List<AppVersion>> = combine(
        _selectedAppId,
        _selectedAppId.flatMapLatest { appId ->
            if (appId.isNullOrBlank()) flowOf(emptyList())
            else repository.observeVersions(appId).catch { emit(emptyList()) }
        },
        _liveGitHubReleases
    ) { appId, versions, liveMap ->
        val live = appId?.let { liveMap[it] }
        if (live == null || live.apkDownloadUrl.isBlank()) {
            versions
        } else {
            val highestStored = versions.firstOrNull()
            val isNewer = highestStored == null ||
                AppUpdateManager.isRemoteVersionNewer(highestStored.versionName, live.versionName)
            if (!isNewer) {
                versions
            } else {
                val syntheticLatest = AppVersion(
                    id = "gh_${live.tagName.replace(Regex("[^a-zA-Z0-9_-]"), "_")}",
                    appPublished = true,
                    versionName = live.versionName,
                    versionCode = maxOf(
                        (highestStored?.versionCode ?: 0L) + 1L,
                        GitHubRepoFetcher.deriveMonotonicVersionCode(live.versionName)
                    ),
                    releaseNotes = live.changelog.ifBlank { "إصدار تلقائي جديد من مستودع GitHub" },
                    apkUrl = live.apkDownloadUrl,
                    storageType = "url",
                    fileName = live.apkFileName,
                    fileSizeBytes = live.apkSizeBytes,
                    chunksCount = 0L,
                    downloadsCount = 0L
                )
                listOf(syntheticLatest) + versions
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = emptyList()
    )

    val selectedAppScreenshots: StateFlow<List<AppScreenshot>> = _selectedAppId
        .flatMapLatest { appId ->
            if (appId.isNullOrBlank()) flowOf(emptyList())
            else repository.observeScreenshots(appId).catch { emit(emptyList()) }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    // Active in-app downloads keyed by downloadId ("${appId}_${versionId}")
    private val _activeDownloads = MutableStateFlow<Map<String, InAppDownloadItem>>(emptyMap())
    private val activeJobs = mutableMapOf<String, Job>()

    val allDownloads: StateFlow<List<InAppDownloadItem>> = combine(
        _activeDownloads,
        userPreferences
    ) { activeMap, prefs ->
        val activeList = activeMap.values.sortedByDescending { it.updatedAtMillis }
        val activeIds = activeMap.keys
        val historyList = prefs.downloadHistory.filterNot { it.id in activeIds }
        activeList + historyList
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = emptyList()
    )

    val activeProgressByVersionId: StateFlow<Map<String, Float>> = _activeDownloads
        .map { map ->
            map.values
                .filter { it.status == DownloadStatus.DOWNLOADING }
                .associate { it.versionId to it.progress }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyMap()
        )

    val activeDownloadCount: StateFlow<Int> = _activeDownloads
        .map { map -> map.values.count { it.status == DownloadStatus.DOWNLOADING } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = 0
        )

    private val _liveUpdateCheckState = MutableStateFlow<UiState<LiveUpdateCheckResult>?>(null)
    val liveUpdateCheckState: StateFlow<UiState<LiveUpdateCheckResult>?> = _liveUpdateCheckState.asStateFlow()

    // Live map of installed packages relevant to the store (keyed by packageName)
    private val _installedAppsMap = MutableStateFlow<Map<String, InstalledAppInfo>>(emptyMap())
    val installedAppsMap: StateFlow<Map<String, InstalledAppInfo>> = _installedAppsMap.asStateFlow()

    // Live in-app PackageInstaller session progress sets
    val installingAppIds: StateFlow<Set<String>> = InAppPackageInstaller.installingAppIds
    val installingDownloadIds: StateFlow<Set<String>> = InAppPackageInstaller.installingDownloadIds

    // Computed off the Main thread (Dispatchers.IO) so Compose scrolling NEVER calls File.exists()
    private val _existingDownloadIds = MutableStateFlow<Set<String>>(emptySet())
    val existingDownloadIds: StateFlow<Set<String>> = _existingDownloadIds.asStateFlow()

    private val _completedExistingApkByAppId = MutableStateFlow<Map<String, InAppDownloadItem>>(emptyMap())
    val completedExistingApkByAppId: StateFlow<Map<String, InAppDownloadItem>> = _completedExistingApkByAppId.asStateFlow()

    private var installEventsJob: Job? = null

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectSort(sortOption: SortOption) {
        viewModelScope.launch { localPrefs.setSelectedSort(sortOption) }
    }

    fun selectApp(appId: String?) {
        _selectedAppId.value = appId
        _liveUpdateCheckState.value = null
    }

    // --- INSTALLED APPS, AUTO-INSTALL & POST-INSTALL CLEANUP ---

    fun setAutoInstallEnabled(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setAutoInstallEnabled(enabled)
        }
    }

    fun setDeleteApkAfterInstall(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setDeleteApkAfterInstall(enabled)
        }
    }

    fun observeInstallEvents(context: Context) {
        if (installEventsJob?.isActive == true) return
        val appContext = context.applicationContext
        installEventsJob = viewModelScope.launch {
            InAppPackageInstaller.events.collect { event ->
                when (event) {
                    is InAppInstallEvent.Succeeded -> {
                        val pkg = event.packageName.trim()
                        if (pkg.isNotBlank()) {
                            onPackageEvent(appContext, pkg, isAddedOrReplaced = true)
                        } else {
                            refreshInstalledApps(appContext)
                        }
                        val label = event.appName.ifBlank { "التطبيق" }
                        _snackbarMessage.value = "تم تثبيت «$label» بنجاح ✓"
                    }
                    is InAppInstallEvent.Failed -> {
                        if (!event.isUserCancelled) {
                            _snackbarMessage.value = event.message
                        } else {
                            _snackbarMessage.value = event.message
                        }
                    }
                }
            }
        }
    }

    fun refreshLocalApkAvailability(history: List<InAppDownloadItem> = userPreferences.value.downloadHistory) {
        viewModelScope.launch {
            val (existingIds, byAppId) = withContext(Dispatchers.IO) {
                val ids = HashSet<String>()
                val latestByApp = LinkedHashMap<String, InAppDownloadItem>()
                val completed = history
                    .filter { it.status == DownloadStatus.COMPLETED && it.localFilePath.isNotBlank() }
                    .sortedBy { it.updatedAtMillis }
                for (item in completed) {
                    if (File(item.localFilePath).exists()) {
                        ids.add(item.id)
                        latestByApp[item.appId] = item
                    }
                }
                ids to latestByApp
            }
            _existingDownloadIds.value = existingIds
            _completedExistingApkByAppId.value = byAppId
        }
    }

    fun refreshInstalledApps(context: Context) {
        val appContext = context.applicationContext
        val apps = (appsState.value as? UiState.Success)?.data.orEmpty()
        val history = userPreferences.value.downloadHistory
        val deleteAfterInstall = userPreferences.value.deleteApkAfterInstall

        viewModelScope.launch {
            val scanResult = withContext(Dispatchers.IO) {
                val pkgSet = linkedSetOf<String>()
                pkgSet.add(appContext.packageName)
                apps.forEach { app ->
                    if (app.packageName.isNotBlank()) pkgSet.add(app.packageName.trim())
                }
                history.forEach { dl ->
                    if (dl.packageName.isNotBlank()) {
                        pkgSet.add(dl.packageName.trim())
                    } else if (dl.status == DownloadStatus.COMPLETED && dl.localFilePath.isNotBlank()) {
                        val resolved = InstalledAppManager.resolvePackageNameFromApk(appContext, dl.localFilePath)
                        if (!resolved.isNullOrBlank()) pkgSet.add(resolved)
                    }
                }
                val map = LinkedHashMap<String, InstalledAppInfo>()
                for (pkg in pkgSet) {
                    val info = InstalledAppManager.getInstalledAppInfo(appContext, pkg)
                    if (info != null) {
                        map[pkg] = info
                    }
                }
                map
            }
            _installedAppsMap.value = scanResult
            refreshLocalApkAvailability(history)

            if (deleteAfterInstall) {
                cleanupInstalledApksIfNeeded(appContext, scanResult, onlyPackage = null)
            }
        }
    }

    fun onPackageEvent(context: Context, packageName: String, isAddedOrReplaced: Boolean) {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return
        val appContext = context.applicationContext

        viewModelScope.launch {
            val updatedInfo = withContext(Dispatchers.IO) {
                InstalledAppManager.getInstalledAppInfo(appContext, pkg)
            }
            _installedAppsMap.update { current ->
                if (updatedInfo != null) current + (pkg to updatedInfo) else current - pkg
            }

            if (isAddedOrReplaced && updatedInfo != null) {
                AutoInstallCoordinator.disarm()
                val latestPrefs = runCatching { localPrefs.preferencesFlow.first() }.getOrDefault(userPreferences.value)
                if (latestPrefs.deleteApkAfterInstall) {
                    cleanupInstalledApksIfNeeded(
                        appContext = appContext,
                        installedMap = _installedAppsMap.value,
                        onlyPackage = pkg
                    )
                }
            }
            checkAndNotifyFavoriteUpdates(appContext)
        }
    }

    private suspend fun cleanupInstalledApksIfNeeded(
        appContext: Context,
        installedMap: Map<String, InstalledAppInfo>,
        onlyPackage: String?
    ) {
        val deletedFromTracker = mutableSetOf<String>()
        if (onlyPackage != null) {
            withContext(Dispatchers.IO) {
                deletedFromTracker.addAll(AutoInstallCoordinator.consumeAndDeleteTrackedApks(onlyPackage))
            }
        } else {
            withContext(Dispatchers.IO) {
                installedMap.keys.forEach { pkg ->
                    deletedFromTracker.addAll(AutoInstallCoordinator.consumeAndDeleteTrackedApks(pkg))
                }
            }
        }

        val appsById = (appsState.value as? UiState.Success)?.data?.associateBy { it.id }.orEmpty()
        val latestPrefs = runCatching { localPrefs.preferencesFlow.first() }.getOrDefault(userPreferences.value)
        val history = latestPrefs.downloadHistory
        var anyDeleted = deletedFromTracker.isNotEmpty()

        for (item in history) {
            if (item.status != DownloadStatus.COMPLETED) continue
            if (item.localFilePath.isBlank()) continue

            val resolvedPkg = item.packageName.ifBlank {
                appsById[item.appId]?.packageName.orEmpty().ifBlank {
                    withContext(Dispatchers.IO) {
                        InstalledAppManager.resolvePackageNameFromApk(appContext, item.localFilePath).orEmpty()
                    }
                }
            }
            if (resolvedPkg.isBlank()) continue
            if (onlyPackage != null && !resolvedPkg.equals(onlyPackage, ignoreCase = true)) continue

            val installed = installedMap[resolvedPkg] ?: continue
            val isApkStillNewer = InstalledAppManager.isUpdateAvailable(
                installedVersionName = installed.versionName,
                installedVersionCode = installed.versionCode,
                remoteVersionName = item.versionName,
                remoteVersionCode = item.versionCode
            )
            if (isApkStillNewer) continue

            val deletedNow = withContext(Dispatchers.IO) {
                val f = File(item.localFilePath)
                if (f.exists()) f.delete() else item.localFilePath in deletedFromTracker
            }
            if (deletedNow || item.localFilePath in deletedFromTracker) {
                anyDeleted = true
                localPrefs.upsertDownloadHistoryItem(
                    item.copy(
                        packageName = resolvedPkg,
                        localFilePath = "",
                        savedToPublicDownloads = false,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }

        if (anyDeleted) {
            refreshLocalApkAvailability()
            if (onlyPackage != null) {
                _snackbarMessage.value = "تم تثبيت التطبيق وحذف ملف APK تلقائياً ✓"
            }
        }
    }

    fun installDownloadedApk(
        context: Context,
        localFilePath: String,
        packageName: String = "",
        appId: String = "",
        downloadId: String = "",
        appName: String = ""
    ) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            val latestPrefs = runCatching { localPrefs.preferencesFlow.first() }.getOrDefault(userPreferences.value)
            InAppPackageInstaller.installApk(
                context = appContext,
                localFilePath = localFilePath,
                appId = appId,
                downloadId = downloadId,
                appName = appName,
                expectedPackageName = packageName,
                armAutoInstall = latestPrefs.autoInstallEnabled,
                onPermissionRequired = {
                    _snackbarMessage.value = "يرجى السماح بتثبيت التطبيقات من متجر مستر علي ثم الضغط على «تثبيت» مجدداً"
                },
                onError = { err ->
                    _snackbarMessage.value = err
                }
            )
        }
    }

    fun openInstalledApp(context: Context, packageName: String) {
        InstalledAppManager.openInstalledApp(
            context = context,
            packageName = packageName,
            onError = { err -> _snackbarMessage.value = err }
        )
    }

    fun uninstallApp(context: Context, packageName: String) {
        InstalledAppManager.requestUninstallApp(
            context = context,
            packageName = packageName,
            onError = { err -> _snackbarMessage.value = err }
        )
    }

    // --- FAVORITES & UPDATE NOTIFICATIONS ---

    fun toggleFavoritesOnly() {
        _favoritesOnly.update { !it }
    }

    fun clearFavoritesFilter() {
        _favoritesOnly.value = false
    }

    fun toggleFavorite(context: Context, app: StoreApp) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            val added = localPrefs.toggleFavoriteApp(app.id)
            _snackbarMessage.value = if (added) {
                "تمت إضافة «${app.name}» إلى المفضلة — سيصلك إشعار عند توفر تحديث"
            } else {
                "تمت إزالة «${app.name}» من المفضلة"
            }
            if (added) {
                checkAndNotifyFavoriteUpdates(appContext)
            }
        }
    }

    fun checkAndNotifyFavoriteUpdates(context: Context) {
        val appContext = context.applicationContext
        val apps = (appsState.value as? UiState.Success)?.data ?: return
        val prefs = userPreferences.value
        if (prefs.favoriteAppIds.isEmpty()) return

        viewModelScope.launch {
            for (app in apps) {
                if (!app.published || app.id !in prefs.favoriteAppIds) continue
                val localRec = prefs.downloadedVersions[app.id]
                val hasUpdate = FavoriteUpdateNotifier.isInstalledAndHasUpdate(
                    context = appContext,
                    app = app,
                    localRecord = localRec
                )
                if (!hasUpdate) continue

                val key = FavoriteUpdateNotifier.updateNotificationKey(app)
                if (key in prefs.notifiedFavoriteUpdateKeys) continue

                val posted = FavoriteUpdateNotifier.postFavoriteUpdateNotification(appContext, app)
                if (posted) {
                    localPrefs.markFavoriteUpdateNotified(key)
                }
            }
        }
    }

    // --- PUBLISHER & MODERATOR CONTROLS ---

    fun setEditingAppId(appId: String?) {
        _editingAppId.value = appId
    }

    fun addModerator(rawEmail: String) {
        if (_isDeveloperBusy.value) return
        viewModelScope.launch {
            _isDeveloperBusy.value = true
            val result = repository.addModerator(rawEmail)
            _isDeveloperBusy.value = false
            result.fold(
                onSuccess = { addedEmail ->
                    _snackbarMessage.value = "تمت إضافة المشرف ($addedEmail) بنجاح ✓"
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "تعذر إضافة المشرف."
                }
            )
        }
    }

    fun removeModerator(emailLower: String) {
        if (_isDeveloperBusy.value) return
        viewModelScope.launch {
            _isDeveloperBusy.value = true
            val result = repository.removeModerator(emailLower)
            _isDeveloperBusy.value = false
            result.fold(
                onSuccess = {
                    _snackbarMessage.value = "تمت إزالة صلاحية النشر من ($emailLower)"
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "تعذر إزالة المشرف."
                }
            )
        }
    }

    fun publishNewApp(
        context: Context,
        name: String,
        description: String,
        packageName: String,
        iconDataUri: String,
        versionName: String,
        versionCode: Long,
        apkUri: Uri?,
        directApkUrl: String,
        fileName: String,
        fileSizeBytes: Long,
        screenshotDataUris: List<String>,
        githubRepoUrl: String = "",
        releaseNotes: String = "",
        onSuccess: () -> Unit
    ) {
        if (_isDeveloperBusy.value) return
        val appContext = context.applicationContext
        viewModelScope.launch {
            _isDeveloperBusy.value = true
            _developerUploadProgress.value = "جاري تجهيز النشر..." to 0.04f
            val result = repository.publishNewApp(
                context = appContext,
                name = name,
                description = description,
                category = "تطبيقات",
                packageName = packageName,
                iconDataUri = iconDataUri,
                versionName = versionName,
                versionCode = versionCode,
                apkUri = apkUri,
                directApkUrl = directApkUrl,
                fileName = fileName,
                fileSizeBytes = fileSizeBytes,
                screenshotDataUris = screenshotDataUris,
                githubRepoUrl = githubRepoUrl,
                releaseNotes = releaseNotes,
                onProgress = { stage, frac ->
                    _developerUploadProgress.value = stage to frac
                }
            )
            _isDeveloperBusy.value = false
            _developerUploadProgress.value = null
            result.fold(
                onSuccess = {
                    _snackbarMessage.value = "تم نشر «$name» في المتجر بنجاح ✓"
                    onSuccess()
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "تعذر نشر التطبيق."
                }
            )
        }
    }

    fun saveAppEdits(
        app: StoreApp,
        name: String,
        description: String,
        iconDataUri: String,
        newScreenshotDataUris: List<String>,
        screenshotIdsToRemove: List<String>,
        githubRepoUrl: String? = null,
        onSuccess: () -> Unit
    ) {
        if (_isDeveloperBusy.value) return
        viewModelScope.launch {
            _isDeveloperBusy.value = true
            _developerUploadProgress.value = "جاري حفظ التعديلات..." to 0.2f
            val result = repository.updateAppDetails(
                app = app,
                name = name,
                description = description,
                iconDataUri = iconDataUri,
                newScreenshotDataUris = newScreenshotDataUris,
                screenshotIdsToRemove = screenshotIdsToRemove,
                githubRepoUrl = githubRepoUrl,
                onProgress = { stage, frac ->
                    _developerUploadProgress.value = stage to frac
                }
            )
            _isDeveloperBusy.value = false
            _developerUploadProgress.value = null
            result.fold(
                onSuccess = {
                    _snackbarMessage.value = "تم حفظ تعديلات «$name» ✓"
                    onSuccess()
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "تعذر حفظ التعديلات."
                }
            )
        }
    }

    fun publishAppVersionUpdate(
        context: Context,
        app: StoreApp,
        versionName: String,
        versionCode: Long,
        releaseNotes: String,
        apkUri: Uri?,
        directApkUrl: String,
        fileName: String,
        fileSizeBytes: Long,
        updatedIconDataUri: String?,
        githubRepoUrl: String? = null
    ) {
        if (_isDeveloperBusy.value) return
        val appContext = context.applicationContext
        viewModelScope.launch {
            _isDeveloperBusy.value = true
            _developerUploadProgress.value = "جاري رفع التحديث..." to 0.05f
            val result = repository.publishAppVersionUpdate(
                context = appContext,
                app = app,
                versionName = versionName,
                versionCode = versionCode,
                releaseNotes = releaseNotes,
                apkUri = apkUri,
                directApkUrl = directApkUrl,
                fileName = fileName,
                fileSizeBytes = fileSizeBytes,
                updatedIconDataUri = updatedIconDataUri,
                githubRepoUrl = githubRepoUrl,
                onProgress = { stage, frac ->
                    _developerUploadProgress.value = stage to frac
                }
            )
            _isDeveloperBusy.value = false
            _developerUploadProgress.value = null
            result.fold(
                onSuccess = {
                    _snackbarMessage.value = "تم نشر الإصدار $versionName لتطبيق «${app.name}» ✓"
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "تعذر نشر التحديث."
                }
            )
        }
    }

    fun toggleAppPublished(app: StoreApp) {
        if (_isDeveloperBusy.value) return
        viewModelScope.launch {
            _isDeveloperBusy.value = true
            val newState = !app.published
            val result = repository.setAppPublished(app.id, newState)
            _isDeveloperBusy.value = false
            result.fold(
                onSuccess = {
                    _snackbarMessage.value = if (newState) {
                        "تم إظهار «${app.name}» في المتجر ✓"
                    } else {
                        "تم إخفاء «${app.name}» من المتجر"
                    }
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "تعذر تغيير حالة الظهور."
                }
            )
        }
    }

    fun deleteApp(app: StoreApp) {
        if (_isDeveloperBusy.value) return
        viewModelScope.launch {
            _isDeveloperBusy.value = true
            val result = repository.deleteApp(app.id)
            _isDeveloperBusy.value = false
            result.fold(
                onSuccess = {
                    _snackbarMessage.value = "تم حذف «${app.name}» نهائياً"
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "تعذر حذف التطبيق."
                }
            )
        }
    }

    // --- LIVE UPDATE CHECK & IN-APP DOWNLOADS ---

    fun testLiveUpdateEndpoint(app: StoreApp) {
        val endpoint = StoreConfig.appUpdateCheckUrl(databaseId, app.id)
        val localVer = userPreferences.value.downloadedVersions[app.id]?.versionName
            ?: if (app.storeSelfApp || app.packageName == BuildConfig.APPLICATION_ID) BuildConfig.VERSION_NAME else ""
        viewModelScope.launch {
            _liveUpdateCheckState.value = UiState.Loading
            val res = MediaAndApkProcessor.checkUpdateFromEndpoint(endpoint, localVer, app.id)
            res.fold(
                onSuccess = { _liveUpdateCheckState.value = UiState.Success(it) },
                onFailure = { err ->
                    _liveUpdateCheckState.value = UiState.Error(
                        err.localizedMessage ?: "تعذر فحص رابط التحديث."
                    )
                }
            )
        }
    }

    /**
     * Automatically checks GitHub Releases for all store apps linked to a GitHub repository
     * (either via githubRepoUrl or a GitHub latestApkUrl). Updates live in-store state immediately
     * so users always download the newest APK inside the store, and persists to Firestore when
     * an authorized publisher is signed in.
     */
    fun syncGitHubLinkedApps(context: Context) {
        if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) return
        val apps = (rawPublishedAppsState.value as? UiState.Success)?.data ?: return
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        val syncCooldownMs = 10 * 60 * 1000L

        val candidates = apps.filter { app ->
            val repoCandidate = app.githubRepoUrl.ifBlank {
                if (app.latestApkStorageType == "url") app.latestApkUrl else ""
            }
            val parsed = GitHubRepoFetcher.parseGitHubRepo(repoCandidate)
            if (parsed == null) return@filter false
            val lastChecked = lastRepoSyncMillis[app.id] ?: 0L
            now - lastChecked >= syncCooldownMs
        }
        if (candidates.isEmpty()) return

        viewModelScope.launch {
            var anyUpdated = false
            for (app in candidates) {
                lastRepoSyncMillis[app.id] = System.currentTimeMillis()
                val repoSource = app.githubRepoUrl.ifBlank { app.latestApkUrl }
                val release = GitHubRepoFetcher.fetchLatestReleaseForRepo(repoSource).getOrNull()
                    ?: continue
                if (release.apkDownloadUrl.isBlank()) continue
                if (!AppUpdateManager.isRemoteVersionNewer(app.latestVersionName, release.versionName)) continue

                _liveGitHubReleases.update { it + (app.id to release) }
                anyUpdated = true

                val persistKey = "${app.id}:${release.versionName}"
                if (canPublish.value && persistKey !in autoPersistedRepoVersions) {
                    autoPersistedRepoVersions.add(persistKey)
                    val derivedCode = maxOf(
                        app.latestVersionCode + 1L,
                        GitHubRepoFetcher.deriveMonotonicVersionCode(release.versionName)
                    )
                    repository.publishAppVersionUpdate(
                        context = appContext,
                        app = app,
                        versionName = release.versionName,
                        versionCode = derivedCode,
                        releaseNotes = release.changelog.ifBlank { "تحديث تلقائي من مستودع GitHub (v${release.versionName})" },
                        apkUri = null,
                        directApkUrl = release.apkDownloadUrl,
                        fileName = release.apkFileName.ifBlank { "${app.name}-v${release.versionName}.apk" },
                        fileSizeBytes = release.apkSizeBytes,
                        updatedIconDataUri = null,
                        githubRepoUrl = GitHubRepoFetcher.parseGitHubRepo(repoSource)?.canonicalUrl,
                        onProgress = { _, _ -> }
                    )
                }
            }
            if (anyUpdated) {
                checkAndNotifyFavoriteUpdates(appContext)
            }
        }
    }

    /**
     * Downloads the store's own GitHub Release APK directly INSIDE the store's in-app download manager
     * rather than redirecting to an external browser.
     */
    fun downloadSelfUpdateInApp(context: Context, release: AppUpdateReleaseInfo) {
        if (release.apkDownloadUrl.isBlank()) {
            _snackbarMessage.value = "لا يوجد ملف APK مباشر في هذا الإصدار."
            return
        }
        val cleanVersion = release.versionName.ifBlank { "latest" }
        val safeVersionId = "self_${release.tagName.replace(Regex("[^a-zA-Z0-9_-]"), "_")}"
        startInAppDownload(
            context = context,
            appId = "store_self_update",
            appName = StoreConfig.STORE_NAME_AR,
            appIconUrl = "",
            packageName = BuildConfig.APPLICATION_ID,
            versionId = safeVersionId,
            versionName = cleanVersion,
            versionCode = GitHubRepoFetcher.deriveMonotonicVersionCode(cleanVersion),
            storageType = "url",
            apkUrl = release.apkDownloadUrl,
            fileName = release.apkFileName.ifBlank { "MrAliStore-v$cleanVersion.apk" },
            expectedSizeBytes = release.apkSizeBytes
        )
    }

    fun downloadVersion(
        context: Context,
        app: StoreApp,
        versionId: String,
        versionName: String,
        versionCode: Long,
        storageType: String,
        apkUrl: String,
        fileName: String,
        expectedSizeBytes: Long = app.latestApkSizeBytes
    ) {
        startInAppDownload(
            context = context,
            appId = app.id,
            appName = app.name,
            appIconUrl = app.iconUrl,
            packageName = app.packageName,
            versionId = versionId.ifBlank { "latest" },
            versionName = versionName,
            versionCode = versionCode,
            storageType = storageType,
            apkUrl = apkUrl,
            fileName = fileName.ifBlank { "${app.name}_v$versionName.apk" },
            expectedSizeBytes = expectedSizeBytes
        )
    }

    fun retryDownload(context: Context, item: InAppDownloadItem) {
        startInAppDownload(
            context = context,
            appId = item.appId,
            appName = item.appName,
            appIconUrl = item.appIconUrl,
            packageName = item.packageName,
            versionId = item.versionId,
            versionName = item.versionName,
            versionCode = item.versionCode,
            storageType = item.storageType,
            apkUrl = item.sourceUrl,
            fileName = item.fileName,
            expectedSizeBytes = item.totalBytes
        )
    }

    fun cancelDownload(downloadId: String) {
        activeJobs.remove(downloadId)?.cancel()
        val existing = _activeDownloads.value[downloadId] ?: return
        _activeDownloads.update { it - downloadId }
        viewModelScope.launch {
            localPrefs.upsertDownloadHistoryItem(
                existing.copy(
                    status = DownloadStatus.CANCELLED,
                    errorMessage = "تم إلغاء التنزيل",
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
        }
        _snackbarMessage.value = "تم إلغاء تنزيل ${existing.appName}"
    }

    fun deleteDownloadItem(item: InAppDownloadItem) {
        activeJobs.remove(item.id)?.cancel()
        _activeDownloads.update { it - item.id }
        _existingDownloadIds.update { it - item.id }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                MediaAndApkProcessor.deleteDownloadedFile(item.localFilePath)
            }
            localPrefs.removeDownloadHistoryItem(item.id)
            refreshLocalApkAvailability()
        }
        _snackbarMessage.value = "تم حذف ${item.fileName} من التنزيلات"
    }

    fun clearDownloadHistory() {
        val currentHistory = userPreferences.value.downloadHistory
        _existingDownloadIds.value = emptySet()
        _completedExistingApkByAppId.value = emptyMap()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                currentHistory.forEach { MediaAndApkProcessor.deleteDownloadedFile(it.localFilePath) }
            }
            localPrefs.clearCompletedHistory()
        }
        _snackbarMessage.value = "تم مسح سجل التنزيلات"
    }

    private fun startInAppDownload(
        context: Context,
        appId: String,
        appName: String,
        appIconUrl: String,
        packageName: String,
        versionId: String,
        versionName: String,
        versionCode: Long,
        storageType: String,
        apkUrl: String,
        fileName: String,
        expectedSizeBytes: Long
    ) {
        val appContext = context.applicationContext
        val downloadId = "${appId}_${versionId}"

        if (activeJobs[downloadId]?.isActive == true) {
            _snackbarMessage.value = "جاري تنزيل $appName حالياً داخل التطبيق..."
            return
        }

        val initialItem = InAppDownloadItem(
            id = downloadId,
            appId = appId,
            appName = appName,
            appIconUrl = appIconUrl,
            packageName = packageName.trim(),
            versionId = versionId,
            versionName = versionName,
            versionCode = versionCode,
            fileName = MediaAndApkProcessor.sanitizeApkFileName(fileName),
            totalBytes = expectedSizeBytes.coerceAtLeast(0L),
            progress = 0.02f,
            status = DownloadStatus.DOWNLOADING,
            storageType = storageType,
            sourceUrl = apkUrl,
            updatedAtMillis = System.currentTimeMillis()
        )

        _activeDownloads.update { it + (downloadId to initialItem) }
        _snackbarMessage.value = "بدأ تنزيل $appName داخل التطبيق — تابع التقدم من زر التنزيلات بالأعلى"

        val job = viewModelScope.launch {
            var lastUiProgressEmitMs = 0L
            try {
                val outcome = if (storageType == "chunks") {
                    MediaAndApkProcessor.saveChunkedApkInApp(
                        context = appContext,
                        fileName = initialItem.fileName
                    ) { outStream ->
                        repository.streamChunkedApkToOutput(
                            appId = appId,
                            versionId = versionId,
                            outputStream = outStream,
                            onProgress = { frac ->
                                val now = System.currentTimeMillis()
                                if (now - lastUiProgressEmitMs < 160L && frac < 0.99f) return@streamChunkedApkToOutput
                                lastUiProgressEmitMs = now
                                val estBytes = if (expectedSizeBytes > 0L) (expectedSizeBytes * frac).toLong() else 0L
                                _activeDownloads.update { map ->
                                    val cur = map[downloadId] ?: return@update map
                                    map + (downloadId to cur.copy(
                                        progress = frac.coerceIn(0.02f, 0.99f),
                                        downloadedBytes = estBytes,
                                        updatedAtMillis = now
                                    ))
                                }
                            }
                        )
                    }
                } else {
                    MediaAndApkProcessor.downloadApkInApp(
                        context = appContext,
                        rawUrl = apkUrl,
                        suggestedFileName = initialItem.fileName,
                        knownSizeBytes = expectedSizeBytes,
                        onProgress = { downloadedBytes, totalBytes, frac ->
                            val now = System.currentTimeMillis()
                            if (now - lastUiProgressEmitMs < 160L && frac < 0.99f) return@downloadApkInApp
                            lastUiProgressEmitMs = now
                            _activeDownloads.update { map ->
                                val cur = map[downloadId] ?: return@update map
                                map + (downloadId to cur.copy(
                                    downloadedBytes = downloadedBytes,
                                    totalBytes = if (totalBytes > 0L) totalBytes else cur.totalBytes,
                                    progress = frac,
                                    updatedAtMillis = now
                                ))
                            }
                        }
                    )
                }

                activeJobs.remove(downloadId)
                _activeDownloads.update { it - downloadId }

                when (outcome) {
                    is MediaAndApkProcessor.InAppDownloadOutcome.Success -> {
                        val resolvedPkg = packageName.trim().ifBlank {
                            withContext(Dispatchers.IO) {
                                InstalledAppManager.resolvePackageNameFromApk(appContext, outcome.localFilePath).orEmpty()
                            }
                        }
                        val doneItem = initialItem.copy(
                            packageName = resolvedPkg,
                            fileName = outcome.fileName,
                            localFilePath = outcome.localFilePath,
                            savedToPublicDownloads = outcome.savedToPublicDownloads,
                            downloadedBytes = outcome.sizeBytes,
                            totalBytes = outcome.sizeBytes,
                            progress = 1f,
                            status = DownloadStatus.COMPLETED,
                            errorMessage = null,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                        localPrefs.upsertDownloadHistoryItem(doneItem)
                        localPrefs.recordDownload(appId, versionName, versionCode)
                        _existingDownloadIds.update { it + doneItem.id }
                        _completedExistingApkByAppId.update { it + (appId to doneItem) }
                        if (resolvedPkg.isNotBlank()) {
                            AutoInstallCoordinator.trackDownloadedApkForPackage(resolvedPkg, outcome.localFilePath)
                        }

                        // Strictly 1 counted download per unique device per app (local + server-side transaction)
                        val freshPrefs = runCatching { localPrefs.preferencesFlow.first() }.getOrDefault(userPreferences.value)
                        if (appId != "store_self_update" && appId !in freshPrefs.countedDownloadAppIds) {
                            val deviceHash = localPrefs.getStableDeviceDownloadHash()
                            val safeVersionIdForCount = if (versionId.startsWith("gh_")) "latest" else versionId
                            val countResult = repository.recordUniqueDeviceDownload(
                                appId = appId,
                                versionId = safeVersionIdForCount,
                                deviceHash = deviceHash
                            )
                            if (countResult.isSuccess) {
                                localPrefs.markAppDownloadCounted(appId)
                            }
                        }

                        if (freshPrefs.autoInstallEnabled) {
                            _snackbarMessage.value = "اكتمل تنزيل $appName — جاري التثبيت التلقائي داخل المتجر..."
                            InAppPackageInstaller.installApk(
                                context = appContext,
                                localFilePath = outcome.localFilePath,
                                appId = appId,
                                downloadId = downloadId,
                                appName = appName,
                                expectedPackageName = resolvedPkg,
                                armAutoInstall = true,
                                onPermissionRequired = {
                                    _snackbarMessage.value = "يرجى السماح بتثبيت التطبيقات من متجر مستر علي ليعمل التثبيت التلقائي"
                                },
                                onError = { err -> _snackbarMessage.value = err }
                            )
                        } else {
                            _snackbarMessage.value = "اكتمل تنزيل $appName ✓ اضغط على «تثبيت» لتثبيته من داخل المتجر"
                        }
                    }

                    is MediaAndApkProcessor.InAppDownloadOutcome.Failure -> {
                        val failedItem = initialItem.copy(
                            status = DownloadStatus.FAILED,
                            errorMessage = outcome.message,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                        localPrefs.upsertDownloadHistoryItem(failedItem)
                        _snackbarMessage.value = outcome.message
                    }
                }
            } catch (ce: CancellationException) {
                activeJobs.remove(downloadId)
                _activeDownloads.update { it - downloadId }
                throw ce
            } catch (e: Exception) {
                activeJobs.remove(downloadId)
                _activeDownloads.update { it - downloadId }
                val failedItem = initialItem.copy(
                    status = DownloadStatus.FAILED,
                    errorMessage = e.localizedMessage ?: "تعذر إكمال التنزيل",
                    updatedAtMillis = System.currentTimeMillis()
                )
                localPrefs.upsertDownloadHistoryItem(failedItem)
                _snackbarMessage.value = failedItem.errorMessage
            }
        }
        activeJobs[downloadId] = job
    }
}
