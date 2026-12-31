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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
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
import com.example.data.InspectedApkInfo
import com.example.data.MediaAndApkProcessor
import com.example.data.StoreApp
import com.example.ui.components.StoreAppIconImage
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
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
        screenshotDataUris: List<String>
    ) -> Unit,
    onSaveEdit: (
        app: StoreApp,
        name: String,
        description: String,
        iconDataUri: String,
        newScreenshotDataUris: List<String>,
        screenshotIdsToRemove: List<String>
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

    var useDirectLink by remember { mutableStateOf(false) }
    var directApkUrl by remember { mutableStateOf("") }
    var inspectedApk by remember { mutableStateOf<InspectedApkInfo?>(null) }
    var isInspectingApk by remember { mutableStateOf(false) }
    var isGeneratingAi by remember { mutableStateOf(false) }
    var isProcessingImages by remember { mutableStateOf(false) }

    var newScreenshots by remember { mutableStateOf<List<String>>(emptyList()) }
    var removedExistingScreenshotIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val visibleExistingScreenshots = remember(existingScreenshots, removedExistingScreenshotIds) {
        existingScreenshots.filterNot { it.id in removedExistingScreenshotIds }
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

                // 1. APK Picker (only for publishing new app — auto extracts icon, name & version)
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
                                text = "ملف التطبيق (APK)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { useDirectLink = false },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = if (!useDirectLink) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = if (!useDirectLink) Color.White else MaterialTheme.colorScheme.onSurface
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("رفع ملف APK")
                                }
                                FilledTonalButton(
                                    onClick = { useDirectLink = true },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = if (useDirectLink) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = if (useDirectLink) Color.White else MaterialTheme.colorScheme.onSurface
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("رابط مباشر")
                                }
                            }

                            if (!useDirectLink) {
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
                                    value = directApkUrl,
                                    onValueChange = { directApkUrl = it },
                                    label = { Text("رابط تحميل APK المباشر") },
                                    singleLine = true,
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("editor_direct_url_input")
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
                        if (name.isBlank()) {
                            onMessage("يرجى إدخال اسم التطبيق.")
                            return@Button
                        }
                        if (isEditMode && editingApp != null) {
                            onSaveEdit(
                                editingApp,
                                name,
                                description,
                                iconDataUri,
                                newScreenshots,
                                removedExistingScreenshotIds.toList()
                            )
                        } else {
                            if (!useDirectLink && inspectedApk == null) {
                                onMessage("يرجى اختيار ملف APK أو التبديل إلى رابط مباشر.")
                                return@Button
                            }
                            if (useDirectLink && directApkUrl.isBlank()) {
                                onMessage("يرجى إدخال رابط APK المباشر.")
                                return@Button
                            }
                            onPublishNew(
                                name,
                                description,
                                packageName,
                                iconDataUri,
                                versionName,
                                versionCode,
                                if (useDirectLink) null else inspectedApk?.uri,
                                if (useDirectLink) directApkUrl else "",
                                inspectedApk?.fileName ?: "${name.trim()}_v$versionName.apk",
                                inspectedApk?.fileSizeBytes ?: 0L,
                                newScreenshots
                            )
                        }
                    },
                    enabled = !isBusy && !isInspectingApk && !isProcessingImages,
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
