package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.config.StoreConfig
import com.example.data.DownloadStatus
import com.example.data.InAppDownloadItem
import com.example.data.InstalledAppInfo
import com.example.data.InstalledAppManager
import com.example.data.MediaAndApkProcessor
import com.example.data.StoreApp
import com.example.ui.components.StoreAppIconImage
import com.example.ui.components.StoreFooterBanner
import com.example.ui.theme.ErrorContainerLight
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.SuccessContainer
import com.example.ui.theme.SuccessEmerald
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    downloads: List<InAppDownloadItem>,
    appsById: Map<String, StoreApp>,
    installedAppsMap: Map<String, InstalledAppInfo>,
    installingDownloadIds: Set<String>,
    existingDownloadIds: Set<String>,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onOpenApp: (String) -> Unit,
    onInstallApk: (InAppDownloadItem, String) -> Unit,
    onOpenInstalledApp: (String) -> Unit,
    onUpdateApp: (StoreApp) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (InAppDownloadItem) -> Unit,
    onDeleteItem: (InAppDownloadItem) -> Unit,
    onClearHistory: () -> Unit,
    onMessage: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val activeCount = downloads.count { it.status == DownloadStatus.DOWNLOADING }
    val completedCount = downloads.count { it.status == DownloadStatus.COMPLETED }
    val hasHistoryToClear = downloads.any { it.status != DownloadStatus.DOWNLOADING }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "التنزيلات",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("downloads_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع"
                        )
                    }
                },
                actions = {
                    if (hasHistoryToClear) {
                        TextButton(
                            onClick = onClearHistory,
                            modifier = Modifier.testTag("clear_downloads_history_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("مسح الكل")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (downloads.isNotEmpty()) {
                    item(key = "downloads_summary") {
                        DownloadsSummaryBanner(
                            activeCount = activeCount,
                            completedCount = completedCount,
                            totalCount = downloads.size
                        )
                    }

                    items(downloads, key = { it.id }) { item ->
                        val storeApp = appsById[item.appId]
                        val resolvedPkg = item.packageName.ifBlank { storeApp?.packageName.orEmpty() }
                        val installedInfo = resolvedPkg.takeIf { it.isNotBlank() }?.let { installedAppsMap[it] }
                        InAppDownloadCard(
                            item = item,
                            storeApp = storeApp,
                            installedInfo = installedInfo,
                            isInstalling = item.id in installingDownloadIds,
                            fileExists = item.id in existingDownloadIds,
                            onOpenApp = { onOpenApp(item.appId) },
                            onCancel = { onCancelDownload(item.id) },
                            onRetry = { onRetryDownload(item) },
                            onInstallApk = { onInstallApk(item, resolvedPkg) },
                            onOpenInstalledApp = {
                                installedInfo?.let { onOpenInstalledApp(it.packageName) }
                            },
                            onUpdateApp = {
                                storeApp?.let(onUpdateApp)
                            },
                            onShareApk = {
                                MediaAndApkProcessor.shareDownloadedApk(
                                    context = context,
                                    localFilePath = item.localFilePath,
                                    onError = onMessage
                                )
                            },
                            onDelete = { onDeleteItem(item) }
                        )
                    }
                } else {
                    item(key = "downloads_empty") {
                        EmptyDownloadsCard(onExploreStore = onBack)
                    }
                }

                item(key = "downloads_footer") {
                    StoreFooterBanner()
                }
            }
        }
    }
}

@Composable
private fun DownloadsSummaryBanner(
    activeCount: Int,
    completedCount: Int,
    totalCount: Int
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = if (activeCount > 0) {
                            "جاري تنزيل $activeCount تطبيق داخل المتجر"
                        } else {
                            "مدير التنزيلات داخل التطبيق"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "مكتمل: $completedCount  •  الإجمالي: $totalCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun InAppDownloadCard(
    item: InAppDownloadItem,
    storeApp: StoreApp?,
    installedInfo: InstalledAppInfo?,
    isInstalling: Boolean,
    fileExists: Boolean,
    onOpenApp: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onInstallApk: () -> Unit,
    onOpenInstalledApp: () -> Unit,
    onUpdateApp: () -> Unit,
    onShareApk: () -> Unit,
    onDelete: () -> Unit
) {
    val apkNewerThanInstalled = installedInfo == null || InstalledAppManager.isUpdateAvailable(
        installedVersionName = installedInfo.versionName,
        installedVersionCode = installedInfo.versionCode,
        remoteVersionName = item.versionName,
        remoteVersionCode = item.versionCode
    )
    val hasStoreUpdate = installedInfo != null && storeApp != null && InstalledAppManager.isUpdateAvailable(
        installedVersionName = installedInfo.versionName,
        installedVersionCode = installedInfo.versionCode,
        remoteVersionName = storeApp.latestVersionName,
        remoteVersionCode = storeApp.latestVersionCode
    )

    val (statusLabel, statusBg, statusFg, statusIcon) = when (item.status) {
        DownloadStatus.DOWNLOADING -> QuadStatus(
            label = "جاري التنزيل",
            bg = MaterialTheme.colorScheme.secondaryContainer,
            fg = MaterialTheme.colorScheme.primary,
            icon = Icons.Filled.Download
        )
        DownloadStatus.COMPLETED -> when {
            fileExists && apkNewerThanInstalled -> QuadStatus(
                label = "جاهز للتثبيت",
                bg = SuccessContainer,
                fg = SuccessEmerald,
                icon = Icons.Filled.InstallMobile
            )
            hasStoreUpdate -> QuadStatus(
                label = "تحديث متوفر",
                bg = WarningContainer,
                fg = Color(0xFF92400E),
                icon = Icons.Filled.SystemUpdate
            )
            installedInfo != null -> QuadStatus(
                label = "مثبّت",
                bg = SuccessContainer,
                fg = SuccessEmerald,
                icon = Icons.Filled.CheckCircle
            )
            else -> QuadStatus(
                label = "مكتمل",
                bg = SuccessContainer,
                fg = SuccessEmerald,
                icon = Icons.Filled.CheckCircle
            )
        }
        DownloadStatus.FAILED -> QuadStatus(
            label = "فشل التنزيل",
            bg = ErrorContainerLight,
            fg = ErrorCrimson,
            icon = Icons.Filled.ErrorOutline
        )
        DownloadStatus.CANCELLED -> QuadStatus(
            label = "ملغي",
            bg = WarningContainer,
            fg = WarningAmber,
            icon = Icons.Filled.Cancel
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("download_item_card_${item.id}"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (item.status == DownloadStatus.DOWNLOADING) 1.5.dp else 1.dp,
            color = if (item.status == DownloadStatus.DOWNLOADING) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        shadowElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header: App icon, name, version, status pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenApp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StoreAppIconImage(
                    iconUrl = item.appIconUrl,
                    appName = item.appName,
                    size = 52.dp,
                    cornerRadius = 14.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = item.appName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "الإصدار ${item.versionName}  •  ${item.fileName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = statusBg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = null,
                            tint = statusFg,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusFg,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            when (item.status) {
                DownloadStatus.DOWNLOADING -> {
                    val clamped = item.progress.coerceIn(0f, 1f)
                    val percent = (clamped * 100).toInt()
                    val progressDetail = if (item.totalBytes > 0L) {
                        "${StoreConfig.formatFileSize(item.downloadedBytes)} / ${StoreConfig.formatFileSize(item.totalBytes)}  •  $percent%"
                    } else if (item.downloadedBytes > 0L) {
                        "تم تنزيل ${StoreConfig.formatFileSize(item.downloadedBytes)}  •  $percent%"
                    } else {
                        "جاري الاتصال بالخادم... $percent%"
                    }

                    LinearProgressIndicator(
                        progress = { clamped },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = progressDetail,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlinedButton(
                            onClick = onCancel,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("cancel_download_${item.id}")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إلغاء")
                        }
                    }
                }

                DownloadStatus.COMPLETED -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val sizeText = StoreConfig.formatFileSize(item.totalBytes.takeIf { it > 0L } ?: item.downloadedBytes)
                        val locationText = when {
                            !fileExists && installedInfo != null -> "تم تثبيت التطبيق وحذف ملف APK"
                            item.savedToPublicDownloads -> "محفوظ في مجلد التنزيلات"
                            fileExists -> "محفوظ داخل التطبيق"
                            else -> "الملف غير موجود على الجهاز"
                        }
                        Text(
                            text = "$sizeText  •  $locationText",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when {
                            isInstalling -> {
                                Button(
                                    onClick = {},
                                    enabled = false,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SuccessEmerald,
                                        contentColor = Color.White,
                                        disabledContainerColor = SuccessEmerald.copy(alpha = 0.75f),
                                        disabledContentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("install_download_${item.id}")
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("جاري التثبيت...", fontWeight = FontWeight.Bold)
                                }
                            }

                            fileExists && apkNewerThanInstalled -> {
                                Button(
                                    onClick = onInstallApk,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SuccessEmerald,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("install_download_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.InstallMobile,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("تثبيت", fontWeight = FontWeight.Bold)
                                }
                                IconButton(
                                    onClick = onShareApk,
                                    modifier = Modifier.testTag("share_download_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Share,
                                        contentDescription = "مشاركة الملف",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            hasStoreUpdate && storeApp != null -> {
                                Button(
                                    onClick = onUpdateApp,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = WarningAmber,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("update_download_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.SystemUpdate,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("تحديث", fontWeight = FontWeight.Bold)
                                }
                            }

                            installedInfo != null -> {
                                Button(
                                    onClick = onOpenInstalledApp,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SuccessEmerald,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("open_installed_download_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("فتح", fontWeight = FontWeight.Bold)
                                }
                                if (fileExists) {
                                    IconButton(
                                        onClick = onShareApk,
                                        modifier = Modifier.testTag("share_download_${item.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Share,
                                            contentDescription = "مشاركة الملف",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }

                            else -> {
                                FilledTonalButton(
                                    onClick = onRetry,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("redownload_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("إعادة التنزيل")
                                }
                            }
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_download_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "حذف من التنزيلات",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                DownloadStatus.FAILED,
                DownloadStatus.CANCELLED -> {
                    if (!item.errorMessage.isNullOrBlank()) {
                        Text(
                            text = item.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (item.status == DownloadStatus.FAILED) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onRetry,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("retry_download_${item.id}")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("إعادة المحاولة")
                        }

                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_download_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "حذف من التنزيلات",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDownloadsCard(
    onExploreStore: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(68.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.DownloadDone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
            Text(
                text = "لا توجد تنزيلات حتى الآن",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = "عند الضغط على زر التحميل لأي تطبيق في المتجر، سيبدأ التنزيل مباشرة داخل التطبيق ويمكنك متابعته وفتحه من هنا.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onExploreStore,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("downloads_back_to_store_button")
            ) {
                Text("تصفح التطبيقات")
            }
        }
    }
}

private data class QuadStatus(
    val label: String,
    val bg: Color,
    val fg: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)
