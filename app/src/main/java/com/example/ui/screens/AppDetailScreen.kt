package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Api
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.example.config.StoreConfig
import com.example.data.AppScreenshot
import com.example.data.AppVersion
import com.example.data.InAppDownloadItem
import com.example.data.InstalledAppInfo
import com.example.data.InstalledAppManager
import com.example.data.LiveUpdateCheckResult
import com.example.data.MediaAndApkProcessor
import com.example.data.StoreApp
import com.example.data.UiState
import com.example.ui.components.StoreAppIconImage
import com.example.ui.components.StoreFooterBanner
import com.example.ui.components.UpdateAvailableBanner
import com.example.ui.components.copyTextToClipboard
import com.example.ui.components.openUrlInBrowser
import com.example.ui.components.shareTextLink
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.SuccessContainer
import com.example.ui.theme.SuccessEmerald
import com.example.ui.theme.WarningAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(
    app: StoreApp?,
    versions: List<AppVersion>,
    screenshots: List<AppScreenshot>,
    isFavorite: Boolean,
    installedAppInfo: InstalledAppInfo?,
    readyToInstallDownload: InAppDownloadItem?,
    isInstalling: Boolean,
    existingDownloadIds: Set<String>,
    completedDownloadsByVersionId: Map<String, InAppDownloadItem>,
    databaseId: String,
    activeDownloadProgressMap: Map<String, Float>,
    activeDownloadCount: Int,
    totalDownloadCount: Int,
    liveUpdateCheckState: UiState<LiveUpdateCheckResult>?,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    onToggleFavorite: (StoreApp) -> Unit,
    onDownloadLatest: (StoreApp) -> Unit,
    onDownloadVersion: (StoreApp, AppVersion) -> Unit,
    onOpenInstalledApp: (String) -> Unit,
    onUninstallApp: (String) -> Unit,
    onInstallApk: (InAppDownloadItem) -> Unit,
    onTestUpdateCheckEndpoint: (StoreApp) -> Unit,
    onMessage: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var galleryOpenIndex by remember { mutableStateOf<Int?>(null) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = app?.name ?: "تفاصيل التطبيق",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع"
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenDownloads,
                        modifier = Modifier.testTag("detail_downloads_button")
                    ) {
                        BadgedBox(
                            badge = {
                                val badgeCount = if (activeDownloadCount > 0) activeDownloadCount else totalDownloadCount
                                if (badgeCount > 0) {
                                    Badge(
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
                                    ) {
                                        Text(if (badgeCount > 99) "99+" else badgeCount.toString())
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Download,
                                contentDescription = "التنزيلات",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (app != null) {
                        val directLink = StoreConfig.appDirectWebUrl(app.id)
                        IconButton(
                            onClick = {
                                copyTextToClipboard(context, "رابط التطبيق", directLink, onMessage)
                            },
                            modifier = Modifier.testTag("detail_copy_link_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "نسخ رابط التطبيق")
                        }
                        IconButton(
                            onClick = {
                                shareTextLink(
                                    context,
                                    app.name,
                                    "حمّل تطبيق ${app.name} (الإصدار ${app.latestVersionName}) من متجر مستر علي:\n$directLink"
                                )
                            },
                            modifier = Modifier.testTag("detail_share_link_button")
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = "مشاركة رابط التطبيق")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        if (app == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        val hasInstalledUpdate = installedAppInfo != null && InstalledAppManager.isUpdateAvailable(
            installedVersionName = installedAppInfo.versionName,
            installedVersionCode = installedAppInfo.versionCode,
            remoteVersionName = app.latestVersionName,
            remoteVersionCode = app.latestVersionCode
        )
        val isApkReadyToInstall = readyToInstallDownload != null &&
            (installedAppInfo == null || InstalledAppManager.isUpdateAvailable(
                installedVersionName = installedAppInfo.versionName,
                installedVersionCode = installedAppInfo.versionCode,
                remoteVersionName = readyToInstallDownload.versionName,
                remoteVersionCode = readyToInstallDownload.versionCode
            ))
        val canUninstallInstalledApp = installedAppInfo != null &&
            !installedAppInfo.packageName.equals(context.packageName, ignoreCase = true)
        val directWebUrl = StoreConfig.appDirectWebUrl(app.id)
        val deepLinkUrl = StoreConfig.appDeepLinkUrl(app.id)
        val updateCheckEndpoint = StoreConfig.appUpdateCheckUrl(databaseId, app.id)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 880.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Update Alert Banner (inside the app page itself, only when this installed app has an update)
                if (hasInstalledUpdate) {
                    item(key = "update_banner") {
                        UpdateAvailableBanner(
                            title = "يوجد تحديث جديد",
                            appName = app.name,
                            newVersion = app.latestVersionName,
                            updateDate = StoreConfig.formatArabicDate(app.lastVersionAt ?: app.updatedAt),
                            installedVersion = installedAppInfo?.versionName,
                            onUpdateClick = {
                                if (isApkReadyToInstall && readyToInstallDownload != null) {
                                    onInstallApk(readyToInstallDownload)
                                } else {
                                    onDownloadLatest(app)
                                }
                            }
                        )
                    }
                }

                // 2. App Hero Header + Primary Download CTA
                item(key = "app_header") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                StoreAppIconImage(
                                    iconUrl = app.iconUrl,
                                    appName = app.name,
                                    size = 76.dp,
                                    cornerRadius = 20.dp
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = app.name,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                text = app.category,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                        if (app.githubRepoUrl.isNotBlank()) {
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = SuccessContainer
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.CloudSync,
                                                        contentDescription = null,
                                                        tint = SuccessEmerald,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                    Text(
                                                        text = "تحديث تلقائي",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = SuccessEmerald,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (app.shortDescription.isNotBlank()) {
                                        Text(
                                            text = app.shortDescription,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            // Key metrics row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DetailStatTile(
                                    icon = Icons.Filled.SystemUpdate,
                                    label = "أحدث إصدار",
                                    value = "v${app.latestVersionName}",
                                    modifier = Modifier.weight(1f)
                                )
                                DetailStatTile(
                                    icon = Icons.Filled.Storage,
                                    label = "الحجم",
                                    value = StoreConfig.formatFileSize(app.latestApkSizeBytes),
                                    modifier = Modifier.weight(1f)
                                )
                                DetailStatTile(
                                    icon = Icons.Filled.CloudDownload,
                                    label = "التحميلات",
                                    value = StoreConfig.formatDownloadCount(app.downloadsCount),
                                    modifier = Modifier.weight(1f)
                                )
                                DetailStatTile(
                                    icon = Icons.Filled.Schedule,
                                    label = "آخر تحديث",
                                    value = StoreConfig.formatArabicDate(app.lastVersionAt ?: app.updatedAt),
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            // Active download progress
                            val latestVersionKey = app.latestVersionId.ifBlank { "latest" }
                            val latestDownloadFraction = activeDownloadProgressMap[latestVersionKey]
                            val isDownloadingLatest = latestDownloadFraction != null
                            if (latestDownloadFraction != null) {
                                LinearProgressIndicator(
                                    progress = { latestDownloadFraction.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                            } else if (isInstalling) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                            }

                            // Primary State-Aware CTA Button + Favorite Button side by side
                            val primaryTag = when {
                                isInstalling -> "detail_install_apk_button"
                                isDownloadingLatest -> "detail_download_latest_button"
                                isApkReadyToInstall -> "detail_install_apk_button"
                                hasInstalledUpdate -> "detail_update_now_button"
                                installedAppInfo != null -> "detail_open_app_button"
                                else -> "detail_download_latest_button"
                            }
                            val primaryLabel = when {
                                isInstalling -> "جاري التثبيت داخل المتجر..."
                                latestDownloadFraction != null -> "جاري التنزيل... ${(latestDownloadFraction * 100).toInt()}%"
                                isApkReadyToInstall && readyToInstallDownload != null -> "تثبيت (${readyToInstallDownload.versionName})"
                                hasInstalledUpdate -> "تحديث الآن (${app.latestVersionName})"
                                installedAppInfo != null -> "فتح التطبيق"
                                else -> "تنزيل أحدث إصدار (${app.latestVersionName})"
                            }
                            val primaryIcon = when {
                                isInstalling -> Icons.Filled.InstallMobile
                                isDownloadingLatest -> Icons.Filled.Download
                                isApkReadyToInstall -> Icons.Filled.InstallMobile
                                hasInstalledUpdate -> Icons.Filled.SystemUpdate
                                installedAppInfo != null -> Icons.AutoMirrored.Filled.OpenInNew
                                else -> Icons.Filled.Download
                            }
                            val primaryColor = when {
                                isInstalling -> SuccessEmerald
                                isApkReadyToInstall -> SuccessEmerald
                                hasInstalledUpdate -> WarningAmber
                                installedAppInfo != null -> SuccessEmerald
                                else -> MaterialTheme.colorScheme.primary
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = {
                                        when {
                                            isApkReadyToInstall && readyToInstallDownload != null -> onInstallApk(readyToInstallDownload)
                                            hasInstalledUpdate -> onDownloadLatest(app)
                                            installedAppInfo != null -> onOpenInstalledApp(installedAppInfo.packageName)
                                            else -> onDownloadLatest(app)
                                        }
                                    },
                                    enabled = !isDownloadingLatest && !isInstalling,
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(vertical = 14.dp, horizontal = 12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = primaryColor,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag(primaryTag)
                                ) {
                                    if (isInstalling) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = Color.White
                                        )
                                    } else {
                                        Icon(primaryIcon, contentDescription = null)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = primaryLabel,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(
                                    onClick = { onToggleFavorite(app) },
                                    modifier = Modifier.testTag("detail_favorite_button")
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (isFavorite) Color(0xFFFEE2E2) else MaterialTheme.colorScheme.surfaceVariant,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isFavorite) Color(0xFFFCA5A5) else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier.size(46.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                                contentDescription = if (isFavorite) "إزالة من المفضلة" else "إضافة إلى المفضلة",
                                                tint = if (isFavorite) Color(0xFFDC2626) else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // Uninstall button when the app is installed on this device
                            if (canUninstallInstalledApp && installedAppInfo != null) {
                                OutlinedButton(
                                    onClick = { onUninstallApp(installedAppInfo.packageName) },
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, ErrorCrimson.copy(alpha = 0.65f)),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = ErrorCrimson
                                    ),
                                    contentPadding = PaddingValues(vertical = 12.dp, horizontal = 14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("detail_uninstall_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "إلغاء التثبيت",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            // Direct App Link Action Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        copyTextToClipboard(context, "رابط التطبيق المباشر", directWebUrl, onMessage)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("detail_copy_direct_link_btn")
                                ) {
                                    Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("نسخ رابط التطبيق", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { openUrlInBrowser(context, directWebUrl, onMessage) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("detail_open_browser_btn")
                                ) {
                                    Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("فتح في المتصفح", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                // 3. Swipeable & Zoomable Screenshots Gallery
                if (screenshots.isNotEmpty()) {
                    item(key = "screenshots_gallery") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "لقطات الشاشة (${screenshots.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ZoomIn,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "اضغط للتكبير والسحب",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(vertical = 4.dp)
                            ) {
                                itemsIndexed(screenshots, key = { _, s -> s.id }) { idx, shot ->
                                    val cacheKey = remember(shot.imageUrl) { MediaAndApkProcessor.coilCacheKey(shot.imageUrl) }
                                    val coilModel by produceState(
                                        initialValue = MediaAndApkProcessor.getCachedCoilModel(shot.imageUrl),
                                        key1 = cacheKey
                                    ) {
                                        if (value == null && shot.imageUrl.isNotBlank()) {
                                            value = MediaAndApkProcessor.toCoilModelAsync(shot.imageUrl)
                                        }
                                    }
                                    val thumbRequest = remember(context, coilModel, cacheKey) {
                                        coilModel?.let { data ->
                                            ImageRequest.Builder(context)
                                                .data(data)
                                                .memoryCacheKey("shot_${cacheKey}_350x600")
                                                .memoryCachePolicy(CachePolicy.ENABLED)
                                                .diskCachePolicy(CachePolicy.ENABLED)
                                                .size(350, 600)
                                                .precision(Precision.INEXACT)
                                                .crossfade(false)
                                                .build()
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .width(175.dp)
                                            .height(300.dp)
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .border(
                                                1.dp,
                                                MaterialTheme.colorScheme.outlineVariant,
                                                RoundedCornerShape(18.dp)
                                            )
                                            .clickable { galleryOpenIndex = idx }
                                            .testTag("screenshot_thumb_$idx")
                                    ) {
                                        if (thumbRequest != null) {
                                            AsyncImage(
                                                model = thumbRequest,
                                                contentDescription = "لقطة شاشة ${idx + 1}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Full Description & Features
                item(key = "description_section") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "عن التطبيق",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = app.fullDescription.ifBlank {
                                    app.shortDescription.ifBlank { "لا يوجد وصف إضافي حالياً." }
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            if (app.features.isNotEmpty()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text(
                                    text = "أهم المميزات",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    app.features.forEach { feat ->
                                        Row(
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .size(18.dp)
                                            )
                                            Text(
                                                text = feat,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. Version History & Changelog
                item(key = "versions_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "سجل الإصدارات والتحديثات (${versions.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (versions.isEmpty()) {
                    item(key = "versions_empty") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "الإصدار الحالي: ${app.latestVersionName}",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(versions, key = { it.id }) { ver ->
                        val isLatest = ver.id == app.latestVersionId
                        val versionDownloadFraction = activeDownloadProgressMap[ver.id]
                        val completedVersionApk = completedDownloadsByVersionId[ver.id]?.takeIf { dl ->
                            dl.id in existingDownloadIds
                        }
                        VersionHistoryCard(
                            version = ver,
                            isLatest = isLatest,
                            downloadFraction = versionDownloadFraction,
                            readyApk = completedVersionApk,
                            onDownload = { onDownloadVersion(app, ver) },
                            onInstallApk = { completedVersionApk?.let(onInstallApk) }
                        )
                    }
                }

                // 6. Per-App Update Check Link & Live Tester Card
                item(key = "update_check_api_card") {
                    UpdateCheckEndpointCard(
                        app = app,
                        updateCheckUrl = updateCheckEndpoint,
                        directWebUrl = directWebUrl,
                        deepLinkUrl = deepLinkUrl,
                        liveState = liveUpdateCheckState,
                        onTestLive = { onTestUpdateCheckEndpoint(app) },
                        onMessage = onMessage
                    )
                }

                // 7. Footer Signature
                item(key = "detail_footer") {
                    StoreFooterBanner()
                }
            }
        }
    }

    // Full-screen swipeable & pinch-to-zoom gallery lightbox
    val openIdx = galleryOpenIndex
    if (openIdx != null && screenshots.isNotEmpty()) {
        ZoomableScreenshotGalleryDialog(
            screenshots = screenshots,
            initialIndex = openIdx.coerceIn(0, screenshots.lastIndex),
            onDismiss = { galleryOpenIndex = null }
        )
    }
}

@Composable
private fun DetailStatTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun VersionHistoryCard(
    version: AppVersion,
    isLatest: Boolean,
    downloadFraction: Float?,
    readyApk: InAppDownloadItem?,
    onDownload: () -> Unit,
    onInstallApk: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isLatest) 1.5.dp else 1.dp,
            color = if (isLatest) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "الإصدار ${version.versionName}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (isLatest) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Text(
                                text = "الأحدث",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = StoreConfig.formatArabicDate(version.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (version.releaseNotes.isNotBlank()) {
                Text(
                    text = version.releaseNotes,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (downloadFraction != null) {
                LinearProgressIndicator(
                    progress = { downloadFraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "الحجم: ${StoreConfig.formatFileSize(version.fileSizeBytes)}  •  ${StoreConfig.formatDownloadCount(version.downloadsCount)} تحميل",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (readyApk != null && downloadFraction == null) {
                    Button(
                        onClick = onInstallApk,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SuccessEmerald,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("install_version_button_${version.id}")
                    ) {
                        Icon(Icons.Filled.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تثبيت", fontWeight = FontWeight.Bold)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onDownload,
                        enabled = downloadFraction == null,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("download_version_button_${version.id}")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (downloadFraction != null) "${(downloadFraction * 100).toInt()}%" else "تنزيل")
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateCheckEndpointCard(
    app: StoreApp,
    updateCheckUrl: String,
    directWebUrl: String,
    deepLinkUrl: String,
    liveState: UiState<LiveUpdateCheckResult>?,
    onTestLive: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Api,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "رابط فحص التحديث التلقائي داخل التطبيق",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "يمكن لتطبيق «${app.name}» الاستعلام من رابط JSON المباشر التالي للتحقق من وجود إصدار أحدث وتوجيه المستخدم لصفحة التحديث في المتجر:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = updateCheckUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        copyTextToClipboard(context, "رابط فحص التحديث", updateCheckUrl, onMessage)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("copy_update_check_url_button")
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("نسخ رابط الفحص", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = onTestLive,
                    enabled = liveState !is UiState.Loading,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("test_update_check_button")
                ) {
                    if (liveState is UiState.Loading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("اختبار الفحص", maxLines = 1)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "رابط فتح صفحة التطبيق مباشرة: $deepLinkUrl",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        copyTextToClipboard(
                            context,
                            "روابط التوجيه للتحديث",
                            "رابط فحص التحديث:\n$updateCheckUrl\n\nرابط صفحة التطبيق:\n$directWebUrl\n\nالرابط الداخلي:\n$deepLinkUrl",
                            onMessage
                        )
                    }
                ) {
                    Text("نسخ الكل")
                }
            }

            when (liveState) {
                is UiState.Success -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SuccessContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "استجابة فحص التحديث ناجحة ✓",
                                style = MaterialTheme.typography.labelMedium,
                                color = SuccessEmerald,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "أحدث إصدار بالمتجر: ${liveState.data.latestVersionName} (رمز ${liveState.data.latestVersionCode})",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = if (liveState.data.hasUpdate) "الحالة: يوجد تحديث جديد متاح!" else "الحالة: محدث لآخر إصدار.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                is UiState.Error -> {
                    Text(
                        text = liveState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun ZoomableScreenshotGalleryDialog(
    screenshots: List<AppScreenshot>,
    initialIndex: Int,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(initialPage = initialIndex, pageCount = { screenshots.size })

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val shot = screenshots[page]
                val coilModel = remember(shot.imageUrl) { MediaAndApkProcessor.toCoilModel(shot.imageUrl) }
                var scale by remember(page) { mutableFloatStateOf(1f) }
                var offset by remember(page) { mutableStateOf(Offset.Zero) }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(page) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newScale = (scale * zoom).coerceIn(1f, 4f)
                                scale = newScale
                                offset = if (newScale > 1f) {
                                    Offset(
                                        x = (offset.x + pan.x).coerceIn(-600f, 600f),
                                        y = (offset.y + pan.y).coerceIn(-600f, 600f)
                                    )
                                } else {
                                    Offset.Zero
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(coilModel)
                            .crossfade(200)
                            .build(),
                        contentDescription = "لقطة شاشة مكبّرة ${page + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            )
                    )
                }
            }

            // Top overlay bar with page count and close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 20.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${screenshots.size}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .testTag("close_gallery_lightbox_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "إغلاق المعرض",
                        tint = Color.White
                    )
                }
            }

            Text(
                text = "اسحب للتنقل بين الصور • قرّب بإصبعين للتكبير",
                color = Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp)
            )
        }
    }
}
