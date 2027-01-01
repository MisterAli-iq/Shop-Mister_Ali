package com.example.ui.screens

import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Publish
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.UploadFile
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.config.StoreConfig
import com.example.data.ApkInspector
import com.example.data.AppScreenshot
import com.example.data.GitHubRepoAppInfo
import com.example.data.GitHubRepoFetcher
import com.example.data.InspectedApkInfo
import com.example.data.MediaAndApkProcessor
import com.example.data.StoreApp
import com.example.ui.components.StoreAppIconImage
import com.example.ui.theme.SuccessContainer
import com.example.ui.theme.SuccessEmerald
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

private const val EDITOR_TAG = "DeveloperAppEditor"

/**
 * Simplified in-app Developer Publish & Edit Screen:
 * - Choose APK (unlimited size) -> automatically extracts App Icon, App Name, Version & Size
 * - App Name
 * - Description (+ optional Gemini AI generation)
 * - Optional Screenshots via zero-permission Android Photo Picker
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeveloperAppEditorScreen(
    editingApp: StoreApp?,
    existingScreenshots: List<AppScreenshot>,
    uploadProgress: Pair<String, Float>?,
    isBusy: Boolean,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onPublishNew: (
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
        githubRepoUrl: String,
        releaseNotes: String
    ) -> Unit,
    onSaveEdit: (
        app: StoreApp,
        name: String,
        description: String,
        iconDataUri: String,
        newScreenshotDataUris: List<String>,
        screenshotIdsToRemove: List<String>,
        githubRepoUrl: String
    ) -> Unit,
    onMessage: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEditMode = editingApp != null

    var name by remember(editingApp?.id) { mutableStateOf(editingApp?.name.orEmpty()) }
    var description by remember(editingApp?.id) {
        mutableStateOf(editingApp?.fullDescription?.ifBlank { editingApp.shortDescription }.orEmpty())
    }
    var iconDataUri by remember(editingApp?.id) { mutableStateOf(editingApp?.iconUrl.orEmpty()) }
    var packageName by remember(editingApp?.id) { mutableStateOf(editingApp?.packageName.orEmpty()) }
    var versionName by remember(editingApp?.id) { mutableStateOf(editingApp?.latestVersionName ?: "1.0.0") }
    var versionCode by remember(editingApp?.id) { mutableStateOf(editingApp?.latestVersionCode ?: 1L) }
    var releaseNotes by remember(editingApp?.id) { mutableStateOf(editingApp?.latestReleaseNotes.orEmpty()) }

    var useGitHubRepo by remember { mutableStateOf(false) }
    var repoUrlInput by remember(editingApp?.id) { mutableStateOf(editingApp?.githubRepoUrl.orEmpty()) }
    var fetchedRepoInfo by remember { mutableStateOf<GitHubRepoAppInfo?>(null) }
    var isFetchingRepo by remember { mutableStateOf(false) }
    var repoFetchError by remember { mutableStateOf<String?>(null) }
    var lastAutoFetchedCanonical by remember { mutableStateOf<String?>(null) }

    var inspectedApk by remember { mutableStateOf<InspectedApkInfo?>(null) }
    var isInspectingApk by remember { mutableStateOf(false) }
    var isGeneratingAi by remember { mutableStateOf(false) }
    var isProcessingImages by remember { mutableStateOf(false) }

    var newScreenshots by remember { mutableStateOf<List<String>>(emptyList()) }
    var removedExistingScreenshotIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val visibleExistingScreenshots = remember(existingScreenshots, removedExistingScreenshotIds) {
        existingScreenshots.filterNot { it.id in removedExistingScreenshotIds }
    }

    fun fetchFromGitHubRepo(inputUrl: String, showSuccessToast: Boolean = true) {
        if (isFetchingRepo) return
        val parsed = GitHubRepoFetcher.parseGitHubRepo(inputUrl)
        if (parsed == null) {
            repoFetchError = "يرجى إدخال رابط مستودع GitHub صحيح (مثال: https://github.com/user/repo)."
            return
        }
        isFetchingRepo = true
        repoFetchError = null
        lastAutoFetchedCanonical = parsed.canonicalUrl
        scope.launch {
            val res = GitHubRepoFetcher.fetchRepositoryAppInfo(inputUrl)
            isFetchingRepo = false
            res.fold(
                onSuccess = { info ->
                    fetchedRepoInfo = info
                    repoUrlInput = info.repoRef.canonicalUrl
                    name = info.appName
                    description = info.description
                    if (info.iconUrl.isNotBlank()) iconDataUri = info.iconUrl
                    if (info.packageName.isNotBlank()) packageName = info.packageName
                    versionName = info.versionName
                    versionCode = info.versionCode
                    releaseNotes = info.releaseNotes
                    if (showSuccessToast) {
                        onMessage("تم جلب معلومات التطبيق وآخر إصدار (v${info.versionName}) تلقائياً ✓")
                    }
                },
                onFailure = { err ->
                    fetchedRepoInfo = null
                    repoFetchError = err.localizedMessage ?: "تعذر جلب معلومات المستودع."
                }
            )
        }
    }

    // Automatically fetch repository metadata when a valid full GitHub repo URL is pasted/typed
    LaunchedEffect(repoUrlInput, useGitHubRepo, isEditMode) {
        if (isEditMode || !useGitHubRepo) return@LaunchedEffect
        val trimmed = repoUrlInput.trim()
        if (!trimmed.contains("github.com/", ignoreCase = true)) return@LaunchedEffect
        val parsed = GitHubRepoFetcher.parseGitHubRepo(trimmed) ?: return@LaunchedEffect
        if (parsed.canonicalUrl == lastAutoFetchedCanonical && fetchedRepoInfo != null) return@LaunchedEffect
        delay(650L)
        fetchFromGitHubRepo(trimmed, showSuccessToast = true)
    }

    // APK picker (OpenDocument — zero storage permissions, unlimited size)
    val apkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isInspectingApk = true
            scope.launch {
                val res = ApkInspector.inspectApkUri(context, uri)
                isInspectingApk = false
                res.fold(
                    onSuccess = { info ->
                        inspectedApk = info
                        if (name.isBlank() && info.appName.isNotBlank()) {
                            name = info.appName
                        }
                        if (info.iconDataUri.isNotBlank()) {
                            iconDataUri = info.iconDataUri
                        }
                        if (info.packageName.isNotBlank()) packageName = info.packageName
                        if (info.versionName.isNotBlank()) versionName = info.versionName
                        versionCode = info.versionCode
                        onMessage("تم استخراج بيانات وأيقونة التطبيق تلقائياً ✓")
                    },
                    onFailure = { err ->
                        onMessage(err.localizedMessage ?: "تعذر قراءة ملف APK")
                    }
                )
            }
        }
    }

    // Zero-permission Photo Picker for optional custom icon override
    val iconPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            isProcessingImages = true
            scope.launch {
                val res = ApkInspector.compressImageUriToDataUri(
                    context = context,
                    uri = uri,
                    maxDimension = 256,
                    maxEncodedChars = 160_000
                )
                isProcessingImages = false
                res.fold(
                    onSuccess = { iconDataUri = it },
                    onFailure = { onMessage("تعذر معالجة صورة الأيقونة.") }
                )
            }
        }
    }

    // Zero-permission Photo Picker for optional screenshots
    val screenshotsPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 8)
    ) { uris ->
        if (uris.isNotEmpty()) {
            isProcessingImages = true
            scope.launch {
                val compressed = mutableListOf<String>()
                for (uri in uris) {
                    val res = ApkInspector.compressImageUriToDataUri(
                        context = context,
                        uri = uri,
                        maxDimension = 960,
                        maxEncodedChars = 250_000
                    )
                    res.getOrNull()?.let { compressed.add(it) }
                }
                isProcessingImages = false
                if (compressed.isNotEmpty()) {
                    newScreenshots = (newScreenshots + compressed).take(10)
                }
            }
        }
    }

    fun generateDescriptionWithAi() {
        val currentName = name.trim()
        if (currentName.isBlank()) {
            onMessage("اكتب اسم التطبيق أو اختر ملف APK أولاً.")
            return
        }
        isGeneratingAi = true
        scope.launch {
            try {
                val model = Firebase.ai.generativeModel(
                    modelName = "gemini-3.5-flash-lite",
                    generationConfig = generationConfig {
                        thinkingConfig = thinkingConfig {
                            thinkingLevel = ThinkingLevel.MINIMAL
                        }
                        maxOutputTokens = 1024
                    }
                )
                val prompt = """
                    اكتب وصفاً عربياً احترافياً ومختصراً وواضحاً لتطبيق أندرويد في متجر تطبيقات.
                    اسم التطبيق: $currentName
                    ملاحظات إضافية من المطور: ${description.ifBlank { "لا توجد" }}
                    اجعل الوصف جذاباً ومنظماً بفقرة تعريفية قصيرة تليها نقاط لأبرز المميزات بدون استخدام رموز ماركداون معقدة.
                """.trimIndent()
                val response = withTimeout(25_000L) {
                    model.generateContent(prompt)
                }
                val generated = response.text?.trim().orEmpty()
                if (generated.isNotBlank()) {
                    description = generated
                } else {
                    onMessage("لم يتم توليد نص، جرّب مرة أخرى.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(EDITOR_TAG, "AI description generation failed", e)
                onMessage("تعذر توليد الوصف بالذكاء الاصطناعي: ${e.localizedMessage ?: ""}")
            } finally {
                isGeneratingAi = false
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (isEditMode) "تعديل التطبيق" else "نشر تطبيق جديد",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        enabled = !isBusy,
                        modifier = Modifier.testTag("editor_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع"
                        )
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (uploadProgress != null) {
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
                                fontWeight = FontWeight.Bold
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

                // 1. APK Picker or GitHub Repository Auto-Fetch
                if (!isEditMode) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "مصدر التطبيق (APK أو مستودع)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { useGitHubRepo = false },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = if (!useGitHubRepo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = if (!useGitHubRepo) Color.White else MaterialTheme.colorScheme.onSurface
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("editor_apk_mode_button")
                                ) {
                                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("رفع ملف APK", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                FilledTonalButton(
                                    onClick = { useGitHubRepo = true },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = if (useGitHubRepo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = if (useGitHubRepo) Color.White else MaterialTheme.colorScheme.onSurface
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("editor_repo_mode_button")
                                ) {
                                    Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("إضافة مستودع", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }

                            if (!useGitHubRepo) {
                                OutlinedButton(
                                    onClick = {
                                        apkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                                    },
                                    enabled = !isBusy && !isInspectingApk,
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(vertical = 14.dp, horizontal = 14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("editor_pick_apk_button")
                                ) {
                                    if (isInspectingApk) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Text("جاري قراءة الأيقونة وبيانات التطبيق...")
                                    } else {
                                        Icon(Icons.Filled.Android, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = inspectedApk?.let {
                                                "${it.fileName}  •  ${StoreConfig.formatFileSize(it.fileSizeBytes)}"
                                            } ?: "اختيار ملف APK (بدون قيود على الحجم)",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Text(
                                    text = "تُستخرج صورة التطبيق واسمه وإصداره تلقائياً بمجرد اختيار ملف APK.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                OutlinedTextField(
                                    value = repoUrlInput,
                                    onValueChange = {
                                        repoUrlInput = it
                                        repoFetchError = null
                                        if (fetchedRepoInfo != null &&
                                            GitHubRepoFetcher.parseGitHubRepo(it)?.canonicalUrl != fetchedRepoInfo?.repoRef?.canonicalUrl
                                        ) {
                                            fetchedRepoInfo = null
                                        }
                                    },
                                    label = { Text("رابط مستودع GitHub") },
                                    placeholder = { Text("https://github.com/user/repo") },
                                    singleLine = true,
                                    enabled = !isBusy && !isFetchingRepo,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("editor_repo_url_input")
                                )

                                FilledTonalButton(
                                    onClick = { fetchFromGitHubRepo(repoUrlInput, showSuccessToast = true) },
                                    enabled = !isBusy && !isFetchingRepo && repoUrlInput.isNotBlank(),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(vertical = 12.dp, horizontal = 14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("editor_fetch_repo_button")
                                ) {
                                    if (isFetchingRepo) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Text("جاري جلب معلومات التطبيق وآخر إصدار...")
                                    } else {
                                        Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("جلب معلومات التطبيق تلقائياً", fontWeight = FontWeight.Bold)
                                    }
                                }

                                if (!repoFetchError.isNullOrBlank()) {
                                    Text(
                                        text = repoFetchError!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }

                                val repoInfo = fetchedRepoInfo
                                if (repoInfo != null) {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = SuccessContainer,
                                        border = BorderStroke(1.dp, SuccessEmerald.copy(alpha = 0.4f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("editor_repo_fetched_card")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.CheckCircle,
                                                    contentDescription = null,
                                                    tint = SuccessEmerald,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = "تم ربط المستودع: ${repoInfo.repoRef.fullName}",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = SuccessEmerald,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            Text(
                                                text = "الإصدار: v${repoInfo.versionName}  •  ${repoInfo.apkFileName} (${StoreConfig.formatFileSize(repoInfo.apkSizeBytes)})",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "سيتم جلب التحديثات الجديدة تلقائياً من هذا المستودع والتنزيل مباشرة داخل المتجر.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "أضف رابط مستودع GitHub العام وسنجلب تلقائياً اسم التطبيق، الوصف، الأيقونة، وآخر إصدار APK مع مزامنة التحديثات والتنزيل داخل المتجر.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Edit mode: optional GitHub repo link for automatic updates
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "مستودع GitHub للتحديث التلقائي (اختياري)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedTextField(
                                value = repoUrlInput,
                                onValueChange = {
                                    repoUrlInput = it
                                    repoFetchError = null
                                },
                                label = { Text("رابط المستودع") },
                                placeholder = { Text("https://github.com/user/repo") },
                                singleLine = true,
                                enabled = !isBusy && !isFetchingRepo,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("editor_edit_repo_url_input")
                            )
                            if (repoUrlInput.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { fetchFromGitHubRepo(repoUrlInput, showSuccessToast = true) },
                                    enabled = !isBusy && !isFetchingRepo,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isFetchingRepo) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Text("جاري جلب البيانات...")
                                    } else {
                                        Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("تحديث البيانات من المستودع")
                                    }
                                }
                            }
                            if (!repoFetchError.isNullOrBlank()) {
                                Text(
                                    text = repoFetchError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                // 2. App Icon preview (auto-filled from APK) + Name + Description
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            StoreAppIconImage(
                                iconUrl = iconDataUri,
                                appName = name.ifBlank { "تطبيق" },
                                size = 68.dp,
                                cornerRadius = 18.dp
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "صورة التطبيق",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                OutlinedButton(
                                    onClick = {
                                        iconPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    enabled = !isBusy && !isProcessingImages,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("editor_pick_icon_button")
                                ) {
                                    Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (iconDataUri.isBlank()) "اختيار صورة" else "تغيير الصورة")
                                }
                            }
                        }

                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("اسم التطبيق") },
                            singleLine = true,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("editor_app_name_input")
                        )

                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("الوصف") },
                            minLines = 4,
                            maxLines = 8,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("editor_app_description_input")
                        )

                        FilledTonalButton(
                            onClick = { generateDescriptionWithAi() },
                            enabled = !isBusy && !isGeneratingAi && name.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("editor_ai_description_button")
                        ) {
                            if (isGeneratingAi) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("جاري توليد الوصف بالذكاء الاصطناعي...")
                            } else {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("توليد الوصف بالذكاء الاصطناعي")
                            }
                        }
                    }
                }

                // 3. Optional Screenshots inside the app
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "صور من داخل التطبيق (اختياري)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedButton(
                                onClick = {
                                    screenshotsPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                enabled = !isBusy && !isProcessingImages,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("editor_add_screenshots_button")
                            ) {
                                Icon(
                                    Icons.Filled.AddPhotoAlternate,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text("إضافة صور")
                            }
                        }

                        if (visibleExistingScreenshots.isNotEmpty() || newScreenshots.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                itemsIndexed(visibleExistingScreenshots, key = { _, s -> "ex_${s.id}" }) { _, shot ->
                                    ScreenshotThumbItem(
                                        imageSource = shot.imageUrl,
                                        onRemove = {
                                            removedExistingScreenshotIds = removedExistingScreenshotIds + shot.id
                                        }
                                    )
                                }
                                itemsIndexed(newScreenshots, key = { idx, _ -> "new_$idx" }) { idx, dataUri ->
                                    ScreenshotThumbItem(
                                        imageSource = dataUri,
                                        onRemove = {
                                            newScreenshots = newScreenshots.filterIndexed { i, _ -> i != idx }
                                        }
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "يمكنك نشر التطبيق بدون صور، أو إضافة لقطات شاشة لاحقاً في أي وقت.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 4. Primary Publish / Save CTA
                Button(
                    onClick = {
                        if (isEditMode && editingApp != null) {
                            if (name.isBlank()) {
                                onMessage("يرجى إدخال اسم التطبيق.")
                                return@Button
                            }
                            val normalizedRepo = GitHubRepoFetcher.parseGitHubRepo(repoUrlInput)?.canonicalUrl
                                ?: repoUrlInput.trim()
                            onSaveEdit(
                                editingApp,
                                name,
                                description,
                                iconDataUri,
                                newScreenshots,
                                removedExistingScreenshotIds.toList(),
                                normalizedRepo
                            )
                        } else if (useGitHubRepo) {
                            val info = fetchedRepoInfo
                            if (info == null) {
                                if (repoUrlInput.isBlank()) {
                                    onMessage("يرجى إدخال رابط مستودع GitHub أولاً.")
                                } else {
                                    fetchFromGitHubRepo(repoUrlInput, showSuccessToast = true)
                                }
                                return@Button
                            }
                            val finalName = name.trim().ifBlank { info.appName }
                            onPublishNew(
                                finalName,
                                description.ifBlank { info.description },
                                packageName.ifBlank { info.packageName },
                                iconDataUri.ifBlank { info.iconUrl },
                                versionName.ifBlank { info.versionName },
                                versionCode.coerceAtLeast(info.versionCode),
                                null,
                                info.apkDownloadUrl,
                                info.apkFileName,
                                info.apkSizeBytes,
                                newScreenshots,
                                info.repoRef.canonicalUrl,
                                releaseNotes.ifBlank { info.releaseNotes }
                            )
                        } else {
                            if (name.isBlank()) {
                                onMessage("يرجى إدخال اسم التطبيق.")
                                return@Button
                            }
                            if (inspectedApk == null) {
                                onMessage("يرجى اختيار ملف APK أو التبديل إلى إضافة مستودع.")
                                return@Button
                            }
                            onPublishNew(
                                name,
                                description,
                                packageName,
                                iconDataUri,
                                versionName,
                                versionCode,
                                inspectedApk?.uri,
                                "",
                                inspectedApk?.fileName ?: "${name.trim()}_v$versionName.apk",
                                inspectedApk?.fileSizeBytes ?: 0L,
                                newScreenshots,
                                "",
                                releaseNotes
                            )
                        }
                    },
                    enabled = !isBusy && !isInspectingApk && !isProcessingImages && !isFetchingRepo,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(vertical = 15.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_submit_button")
                ) {
                    Icon(
                        imageVector = if (isEditMode) Icons.Filled.Save else Icons.Filled.Publish,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isEditMode) "حفظ التعديلات" else "نشر التطبيق الآن",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ScreenshotThumbItem(
    imageSource: String,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val model = remember(imageSource) { MediaAndApkProcessor.toCoilModel(imageSource) }
    Box(
        modifier = Modifier
            .width(108.dp)
            .height(176.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context).data(model).crossfade(180).build(),
            contentDescription = "لقطة شاشة",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.65f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
        ) {
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "حذف الصورة",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
