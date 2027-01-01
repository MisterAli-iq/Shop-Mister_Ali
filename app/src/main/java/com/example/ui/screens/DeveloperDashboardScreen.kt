package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Publish
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.config.StoreConfig
import com.example.data.ApkInspector
import com.example.data.GitHubRepoAppInfo
import com.example.data.GitHubRepoFetcher
import com.example.data.InspectedApkInfo
import com.example.data.StoreApp
import com.example.data.StoreModerator
import com.example.data.UiState
import com.example.ui.components.StoreAppIconImage
import com.example.ui.theme.SuccessContainer
import com.example.ui.theme.SuccessEmerald
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningContainer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeveloperDashboardScreen(
    appsState: UiState<List<StoreApp>>,
    isPrimaryOwner: Boolean,
    moderatorsState: UiState<List<StoreModerator>>,
    uploadProgress: Pair<String, Float>?,
    isBusy: Boolean,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onAddModerator: (String) -> Unit,
    onRemoveModerator: (String) -> Unit,
    onPublishNewApp: () -> Unit,
    onEditApp: (StoreApp) -> Unit,
    onTogglePublished: (StoreApp) -> Unit,
    onDeleteApp: (StoreApp) -> Unit,
    onPublishUpdate: (
        app: StoreApp,
        versionName: String,
        versionCode: Long,
        releaseNotes: String,
        apkUri: Uri?,
        directApkUrl: String,
        fileName: String,
        fileSizeBytes: Long,
        updatedIconDataUri: String?,
        githubRepoUrl: String?
    ) -> Unit
) {
    BackHandler(onBack = onBack)

    var searchQuery by remember { mutableStateOf("") }
    var appPendingDelete by remember { mutableStateOf<StoreApp?>(null) }
    var appPendingUpdate by remember { mutableStateOf<StoreApp?>(null) }
    var showModeratorsDialog by remember { mutableStateOf(false) }

    val apps = (appsState as? UiState.Success)?.data.orEmpty()
    val publishedCount = apps.count { it.published }
    val hiddenCount = apps.count { !it.published }
    val totalUniqueDownloads = apps.sumOf { it.downloadsCount }

    val filteredApps = remember(apps, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) apps
        else apps.filter {
            it.name.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Publish,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "نشر التطبيقات",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("dev_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع للمتجر"
                        )
                    }
                },
                actions = {
                    if (isPrimaryOwner) {
                        FilledTonalButton(
                            onClick = { showModeratorsDialog = true },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .testTag("dev_manage_moderators_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GroupAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "إضافة مشرفين",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onPublishNewApp,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("نشر تطبيق جديد", fontWeight = FontWeight.Bold) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("dev_publish_fab")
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
                    .widthIn(max = 920.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Active upload progress banner
                if (uploadProgress != null) {
                    item(key = "dev_upload_progress") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = uploadProgress.first,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                LinearProgressIndicator(
                                    progress = { uploadProgress.second.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                            }
                        }
                    }
                }

                // Stats row
                item(key = "dev_stats") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DevStatTile("التطبيقات", apps.size.toString(), Modifier.weight(1f))
                        DevStatTile("المنشورة", publishedCount.toString(), Modifier.weight(1f))
                        DevStatTile("المخفية", hiddenCount.toString(), Modifier.weight(1f))
                        DevStatTile(
                            "التحميلات",
                            StoreConfig.formatDownloadCount(totalUniqueDownloads),
                            Modifier.weight(1f)
                        )
                    }
                }

                // Search bar
                item(key = "dev_search") {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("ابحث في تطبيقاتك المنشورة والمخفية...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dev_search_input")
                    )
                }

                when (appsState) {
                    is UiState.Loading -> {
                        item(key = "dev_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 40.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    }

                    is UiState.Error -> {
                        item(key = "dev_error") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = appsState.message,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    }

                    is UiState.Success -> {
                        if (filteredApps.isEmpty()) {
                            item(key = "dev_empty") {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = "لا توجد تطبيقات بعد",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "اضغط على زر «نشر تطبيق جديد» لإضافة أول تطبيق مباشرة من جهازك.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            items(filteredApps, key = { it.id }) { app ->
                                DeveloperAppManageCard(
                                    app = app,
                                    isBusy = isBusy,
                                    onUpdate = { appPendingUpdate = app },
                                    onEdit = { onEditApp(app) },
                                    onTogglePublished = { onTogglePublished(app) },
                                    onDelete = { appPendingDelete = app }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Delete confirmation dialog
    val toDelete = appPendingDelete
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { appPendingDelete = null },
            title = { Text("حذف التطبيق", fontWeight = FontWeight.Bold) },
            text = { Text("هل أنت متأكد من حذف «${toDelete.name}» مع كافة إصداراته ولقطات الشاشة نهائياً؟") },
            confirmButton = {
                Button(
                    onClick = {
                        appPendingDelete = null
                        onDeleteApp(toDelete)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_app_button")
                ) {
                    Text("حذف نهائي")
                }
            },
            dismissButton = {
                TextButton(onClick = { appPendingDelete = null }) {
                    Text("إلغاء")
                }
            }
        )
    }

    // Publish new version update dialog
    val toUpdate = appPendingUpdate
    if (toUpdate != null) {
        PublishVersionUpdateDialog(
            app = toUpdate,
            onDismiss = { appPendingUpdate = null },
            onSubmit = { versionName, versionCode, notes, apkUri, directUrl, fileName, fileSize, iconDataUri, repoUrl ->
                appPendingUpdate = null
                onPublishUpdate(
                    toUpdate,
                    versionName,
                    versionCode,
                    notes,
                    apkUri,
                    directUrl,
                    fileName,
                    fileSize,
                    iconDataUri,
                    repoUrl
                )
            }
        )
    }

    // Owner-only Moderators Management Dialog
    if (isPrimaryOwner && showModeratorsDialog) {
        ModeratorsManagementDialog(
            moderatorsState = moderatorsState,
            isBusy = isBusy,
            onDismiss = { showModeratorsDialog = false },
            onAddModerator = onAddModerator,
            onRemoveModerator = onRemoveModerator
        )
    }
}

@Composable
private fun ModeratorsManagementDialog(
    moderatorsState: UiState<List<StoreModerator>>,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onAddModerator: (String) -> Unit,
    onRemoveModerator: (String) -> Unit
) {
    var emailInput by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }
    val emailRegex = remember { Regex("^[a-z0-9._%+\\-]+@[a-z0-9.\\-]+\\.[a-z]{2,}$") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.GroupAdd,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text("إدارة المشرفين", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "أضف البريد الإلكتروني لحساب Google الذي ترغب بتمكينه من النشر وتحديث التطبيقات داخل المتجر:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = emailInput,
                    onValueChange = {
                        emailInput = it
                        validationError = null
                    },
                    label = { Text("البريد الإلكتروني للمشرف") },
                    placeholder = { Text("example@gmail.com") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_moderator_email_input")
                )

                if (!validationError.isNullOrBlank()) {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Button(
                    onClick = {
                        val cleaned = emailInput.trim().lowercase()
                        if (cleaned.length > 120 || !emailRegex.matches(cleaned)) {
                            validationError = "يرجى إدخال بريد إلكتروني صحيح."
                            return@Button
                        }
                        onAddModerator(cleaned)
                        emailInput = ""
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_moderator_submit_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("إضافة مشرف", fontWeight = FontWeight.Bold)
                }

                when (moderatorsState) {
                    is UiState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    }

                    is UiState.Error -> {
                        Text(
                            text = moderatorsState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    is UiState.Success -> {
                        val mods = moderatorsState.data
                        if (mods.isEmpty()) {
                            Text(
                                text = "لا يوجد مشرفون مضافون حالياً.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = "المشرفون المصرّح لهم (${mods.size}):",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                mods.forEach { mod ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = mod.email.ifBlank { mod.id },
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(
                                                onClick = { onRemoveModerator(mod.email.ifBlank { mod.id }) },
                                                enabled = !isBusy,
                                                modifier = Modifier.testTag("remove_moderator_${mod.email.ifBlank { mod.id }}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.PersonRemove,
                                                    contentDescription = "إزالة المشرف",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("إغلاق")
            }
        }
    )
}

@Composable
private fun DevStatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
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
private fun DeveloperAppManageCard(
    app: StoreApp,
    isBusy: Boolean,
    onUpdate: () -> Unit,
    onEdit: () -> Unit,
    onTogglePublished: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dev_app_card_${app.id}"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StoreAppIconImage(
                    iconUrl = app.iconUrl,
                    appName = app.name,
                    size = 56.dp,
                    cornerRadius = 15.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = app.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "v${app.latestVersionName}  •  ${StoreConfig.formatFileSize(app.latestApkSizeBytes)}  •  ${StoreConfig.formatDownloadCount(app.downloadsCount)} جهاز",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (app.published) SuccessContainer else WarningContainer
                ) {
                    Text(
                        text = if (app.published) "منشور" else "مخفي",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (app.published) SuccessEmerald else WarningAmber,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onUpdate,
                    enabled = !isBusy,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dev_update_app_${app.id}")
                ) {
                    Icon(Icons.Filled.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("تحديث", maxLines = 1)
                }

                OutlinedButton(
                    onClick = onEdit,
                    enabled = !isBusy,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dev_edit_app_${app.id}")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("تعديل", maxLines = 1)
                }

                IconButton(
                    onClick = onTogglePublished,
                    enabled = !isBusy,
                    modifier = Modifier.testTag("dev_toggle_publish_${app.id}")
                ) {
                    Icon(
                        imageVector = if (app.published) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (app.published) "إخفاء التطبيق" else "إظهار التطبيق",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                IconButton(
                    onClick = onDelete,
                    enabled = !isBusy,
                    modifier = Modifier.testTag("dev_delete_app_${app.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "حذف التطبيق",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun PublishVersionUpdateDialog(
    app: StoreApp,
    onDismiss: () -> Unit,
    onSubmit: (
        versionName: String,
        versionCode: Long,
        releaseNotes: String,
        apkUri: Uri?,
        directApkUrl: String,
        fileName: String,
        fileSizeBytes: Long,
        updatedIconDataUri: String?,
        githubRepoUrl: String?
    ) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var inspectedApk by remember { mutableStateOf<InspectedApkInfo?>(null) }
    var isInspecting by remember { mutableStateOf(false) }
    var useGitHubRepo by remember { mutableStateOf(app.githubRepoUrl.isNotBlank()) }
    var repoUrlInput by remember { mutableStateOf(app.githubRepoUrl) }
    var fetchedRepoInfo by remember { mutableStateOf<GitHubRepoAppInfo?>(null) }
    var isFetchingRepo by remember { mutableStateOf(false) }
    var versionName by remember { mutableStateOf("${app.latestVersionName}.1") }
    var versionCode by remember { mutableStateOf(app.latestVersionCode + 1L) }
    var releaseNotes by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    val apkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isInspecting = true
            errorText = null
            scope.launch {
                val res = ApkInspector.inspectApkUri(context, uri)
                isInspecting = false
                res.fold(
                    onSuccess = { info ->
                        inspectedApk = info
                        if (info.versionName.isNotBlank()) versionName = info.versionName
                        versionCode = maxOf(info.versionCode, app.latestVersionCode + 1L)
                    },
                    onFailure = { err ->
                        errorText = err.localizedMessage ?: "تعذر قراءة ملف APK"
                    }
                )
            }
        }
    }

    fun fetchRepoLatest() {
        if (isFetchingRepo) return
        if (repoUrlInput.isBlank()) {
            errorText = "يرجى إدخال رابط مستودع GitHub أولاً."
            return
        }
        isFetchingRepo = true
        errorText = null
        scope.launch {
            val res = GitHubRepoFetcher.fetchRepositoryAppInfo(repoUrlInput)
            isFetchingRepo = false
            res.fold(
                onSuccess = { info ->
                    fetchedRepoInfo = info
                    repoUrlInput = info.repoRef.canonicalUrl
                    versionName = info.versionName
                    versionCode = maxOf(info.versionCode, app.latestVersionCode + 1L)
                    if (info.releaseNotes.isNotBlank()) {
                        releaseNotes = info.releaseNotes
                    }
                },
                onFailure = { err ->
                    fetchedRepoInfo = null
                    errorText = err.localizedMessage ?: "تعذر جلب آخر إصدار من المستودع."
                }
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "تحديث «${app.name}»",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { useGitHubRepo = false },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (!useGitHubRepo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (!useGitHubRepo) Color.White else MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ملف APK", maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = { useGitHubRepo = true },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (useGitHubRepo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (useGitHubRepo) Color.White else MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إضافة مستودع", maxLines = 1)
                    }
                }

                if (!useGitHubRepo) {
                    OutlinedButton(
                        onClick = {
                            apkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                        },
                        enabled = !isInspecting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("update_pick_apk_button")
                    ) {
                        if (isInspecting) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("جاري فحص الملف...")
                        } else {
                            Icon(Icons.Filled.Android, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = inspectedApk?.let {
                                    "${it.fileName} (${StoreConfig.formatFileSize(it.fileSizeBytes)})"
                                } ?: "اختيار ملف APK الجديد (بدون حد للحجم)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = repoUrlInput,
                        onValueChange = {
                            repoUrlInput = it
                            errorText = null
                        },
                        label = { Text("رابط مستودع GitHub") },
                        placeholder = { Text("https://github.com/user/repo") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilledTonalButton(
                        onClick = { fetchRepoLatest() },
                        enabled = !isFetchingRepo && repoUrlInput.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("update_fetch_repo_button")
                    ) {
                        if (isFetchingRepo) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("جاري جلب أحدث إصدار...")
                        } else {
                            Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("جلب أحدث إصدار تلقائياً")
                        }
                    }
                    fetchedRepoInfo?.let { info ->
                        Text(
                            text = "تم العثور على v${info.versionName} • ${info.apkFileName} (${StoreConfig.formatFileSize(info.apkSizeBytes)}) ✓",
                            style = MaterialTheme.typography.labelSmall,
                            color = SuccessEmerald,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                OutlinedTextField(
                    value = versionName,
                    onValueChange = { versionName = it },
                    label = { Text("رقم الإصدار الجديد") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = releaseNotes,
                    onValueChange = { releaseNotes = it },
                    label = { Text("ما الجديد في هذا التحديث؟") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )

                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val apk = inspectedApk
                    val repoInfo = fetchedRepoInfo
                    if (!useGitHubRepo && apk == null) {
                        errorText = "يرجى اختيار ملف APK الجديد أولاً."
                        return@Button
                    }
                    if (useGitHubRepo && repoInfo == null) {
                        errorText = "يرجى الضغط على «جلب أحدث إصدار تلقائياً» من المستودع أولاً."
                        return@Button
                    }
                    onSubmit(
                        versionName,
                        versionCode,
                        releaseNotes,
                        if (useGitHubRepo) null else apk?.uri,
                        if (useGitHubRepo) repoInfo!!.apkDownloadUrl else "",
                        if (useGitHubRepo) repoInfo!!.apkFileName else (apk?.fileName ?: "${app.name}_v$versionName.apk"),
                        if (useGitHubRepo) repoInfo!!.apkSizeBytes else (apk?.fileSizeBytes ?: 0L),
                        if (useGitHubRepo) repoInfo?.iconUrl?.takeIf { it.isNotBlank() } else apk?.iconDataUri?.takeIf { it.isNotBlank() },
                        if (useGitHubRepo) repoInfo?.repoRef?.canonicalUrl else null
                    )
                },
                enabled = !isInspecting && !isFetchingRepo,
                modifier = Modifier.testTag("submit_version_update_button")
            ) {
                Text("نشر التحديث")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}
