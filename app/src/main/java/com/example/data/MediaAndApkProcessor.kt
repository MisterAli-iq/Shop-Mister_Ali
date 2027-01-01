package com.example.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.util.LruCache
import androidx.core.content.FileProvider
import com.example.config.StoreConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

object MediaAndApkProcessor {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private class InMemoryCookieJar : CookieJar {
        private val store = mutableMapOf<String, MutableList<Cookie>>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val host = url.host
            val existing = store.getOrPut(host) { mutableListOf() }
            cookies.forEach { incoming ->
                existing.removeAll { it.name == incoming.name && it.path == incoming.path }
                existing.add(incoming)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            val result = mutableListOf<Cookie>()
            store.forEach { (host, list) ->
                if (url.host == host || url.host.endsWith(".$host")) {
                    result.addAll(list.filter { it.expiresAt > now })
                }
            }
            return result
        }
    }

    sealed interface InAppDownloadOutcome {
        data class Success(
            val localFilePath: String,
            val fileName: String,
            val sizeBytes: Long,
            val savedToPublicDownloads: Boolean
        ) : InAppDownloadOutcome

        data class Failure(
            val message: String,
            val canOpenExternally: Boolean = false
        ) : InAppDownloadOutcome
    }

    // Memory-bounded cache for decoded Base64 data-URI icons/screenshots so scrolling never re-decodes on Main thread
    private val decodedImageCache = object : LruCache<String, ByteArray>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }

    fun coilCacheKey(imageSource: String): String {
        if (imageSource.isBlank()) return ""
        if (!imageSource.startsWith("data:image", ignoreCase = true)) return imageSource
        val len = imageSource.length
        val head = imageSource.take(64)
        val tail = imageSource.takeLast(64)
        return "data_img_${len}_${head.hashCode()}_${tail.hashCode()}"
    }

    fun getCachedCoilModel(imageSource: String): Any? {
        if (imageSource.isBlank()) return null
        if (!imageSource.startsWith("data:image", ignoreCase = true)) return imageSource
        return decodedImageCache.get(coilCacheKey(imageSource))
    }

    fun toCoilModel(imageSource: String): Any? {
        if (imageSource.isBlank()) return null
        if (imageSource.startsWith("data:image", ignoreCase = true)) {
            val cacheKey = coilCacheKey(imageSource)
            decodedImageCache.get(cacheKey)?.let { return it }
            val commaIndex = imageSource.indexOf(',')
            if (commaIndex in 1 until imageSource.lastIndex) {
                return try {
                    val bytes = Base64.decode(imageSource.substring(commaIndex + 1), Base64.DEFAULT)
                    if (bytes.isNotEmpty() && bytes.size <= 2 * 1024 * 1024) {
                        decodedImageCache.put(cacheKey, bytes)
                    }
                    bytes
                } catch (_: Exception) {
                    null
                }
            }
            return null
        }
        return imageSource
    }

    suspend fun toCoilModelAsync(imageSource: String): Any? {
        if (imageSource.isBlank()) return null
        if (!imageSource.startsWith("data:image", ignoreCase = true)) return imageSource
        getCachedCoilModel(imageSource)?.let { return it }
        return withContext(Dispatchers.Default) {
            toCoilModel(imageSource)
        }
    }

    private fun appDownloadsDir(context: Context): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.cacheDir
        return File(base, "MrAliStore").apply { if (!exists()) mkdirs() }
    }

    fun sanitizeApkFileName(fileName: String): String =
        fileName
            .ifBlank { "mr_ali_app.apk" }
            .replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF]"), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }

    private fun uniqueLocalApkFile(context: Context, suggestedName: String): File {
        val dir = appDownloadsDir(context)
        val safe = sanitizeApkFileName(suggestedName)
        val base = safe.removeSuffix(".apk")
        var candidate = File(dir, safe)
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$counter.apk")
            counter++
        }
        return candidate
    }

    /**
     * Copies a completed local APK into the public Android Downloads folder via MediaStore (API 29+)
     * with zero storage permissions.
     */
    private fun copyToPublicDownloadsIfSupported(context: Context, sourceFile: File, displayName: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        val buf = ByteArray(32 * 1024)
                        var n: Int
                        while (input.read(buf).also { n = it } != -1) {
                            out.write(buf, 0, n)
                        }
                    }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } catch (_: Exception) {
                resolver.delete(uri, null, null)
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Streams cloud-chunked APK directly to an in-app Downloads file + exports to device Downloads.
     */
    suspend fun saveChunkedApkInApp(
        context: Context,
        fileName: String,
        streamWriter: suspend (OutputStream) -> Result<Unit>
    ): InAppDownloadOutcome = withContext(Dispatchers.IO) {
        val targetFile = uniqueLocalApkFile(context, fileName)
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")
        try {
            val writeResult = tempFile.outputStream().use { out ->
                streamWriter(out)
            }
            if (writeResult.isFailure) {
                tempFile.delete()
                return@withContext InAppDownloadOutcome.Failure(
                    writeResult.exceptionOrNull()?.localizedMessage ?: "تعذر حفظ ملف APK."
                )
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            val copiedPublic = copyToPublicDownloadsIfSupported(context, targetFile, targetFile.name)
            InAppDownloadOutcome.Success(
                localFilePath = targetFile.absolutePath,
                fileName = targetFile.name,
                sizeBytes = targetFile.length(),
                savedToPublicDownloads = copiedPublic
            )
        } catch (ce: CancellationException) {
            tempFile.delete()
            throw ce
        } catch (e: Exception) {
            tempFile.delete()
            InAppDownloadOutcome.Failure(e.localizedMessage ?: "حدث خطأ أثناء تنزيل الملف.")
        }
    }

    private val bidiControlRegex = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]")
    private val driveFileRegex = Regex("https?://drive\\.google\\.com/file/d/([a-zA-Z0-9_\\-]+)", RegexOption.IGNORE_CASE)
    private val driveOpenRegex = Regex("https?://drive\\.(?:google|usercontent\\.google)\\.com/(?:open|uc|download)\\?.*[?&]?id=([a-zA-Z0-9_\\-]+)", RegexOption.IGNORE_CASE)
    private val mediaFireDirectRegex = Regex("https?://download\\d+\\.mediafire\\.com/[^\"'\\s<>]+", RegexOption.IGNORE_CASE)
    private val driveFormActionRegex = Regex("<form[^>]+id=[\"']download-form[\"'][^>]+action=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val hiddenInputRegex = Regex("<input[^>]+type=[\"']hidden[\"'][^>]+name=[\"']([^\"']+)[\"'][^>]+value=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
    private val contentDispositionFilenameRegex = Regex("filename\\*?=(?:UTF-8''|\"?)([^\";\\r\\n]+)\"?", RegexOption.IGNORE_CASE)

    fun normalizeWebUrl(raw: String): String {
        val cleaned = raw.replace(bidiControlRegex, "").trim()
        if (cleaned.isBlank()) return ""
        return when {
            cleaned.startsWith("https://", ignoreCase = true) -> cleaned
            cleaned.startsWith("http://", ignoreCase = true) -> cleaned
            cleaned.startsWith("mralistore://", ignoreCase = true) -> cleaned
            else -> "https://$cleaned"
        }
    }

    fun normalizeDownloadUrl(raw: String): String {
        val url = normalizeWebUrl(raw)
        if (url.isBlank()) return ""

        // Modern Google Drive direct binary endpoint (bypasses virus scan HTML for large files)
        driveFileRegex.find(url)?.groupValues?.getOrNull(1)?.let { fileId ->
            return "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"
        }
        driveOpenRegex.find(url)?.groupValues?.getOrNull(1)?.let { fileId ->
            return "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"
        }

        if (url.contains("dropbox.com/", ignoreCase = true)) {
            return when {
                url.contains("dl=0", ignoreCase = true) -> url.replace("dl=0", "dl=1", ignoreCase = true)
                !url.contains("dl=1", ignoreCase = true) -> {
                    val sep = if ('?' in url) "&" else "?"
                    "${url}${sep}dl=1"
                }
                else -> url
            }
        }

        if (url.contains("github.com/", ignoreCase = true) && url.contains("/blob/", ignoreCase = true)) {
            return url
                .replace("https://github.com/", "https://raw.githubusercontent.com/", ignoreCase = true)
                .replace("/blob/", "/", ignoreCase = true)
        }

        return url
    }

    /**
     * Downloads an APK completely INSIDE the app with live byte/percentage progress,
     * resolving Google Drive confirmation forms, MediaFire direct links, Dropbox, GitHub, and standard HTTPS links.
     */
    suspend fun downloadApkInApp(
        context: Context,
        rawUrl: String,
        suggestedFileName: String,
        knownSizeBytes: Long = 0L,
        onProgress: (downloadedBytes: Long, totalBytes: Long, fraction: Float) -> Unit
    ): InAppDownloadOutcome = withContext(Dispatchers.IO) {
        val normalized = normalizeDownloadUrl(rawUrl)
        if (normalized.isBlank()) {
            return@withContext InAppDownloadOutcome.Failure("رابط التحميل فارغ أو غير صالح.")
        }

        if (normalized.startsWith(StoreConfig.STORE_WEB_URL, ignoreCase = true)) {
            return@withContext InAppDownloadOutcome.Failure(
                message = "لم يتم رفع ملف APK مباشر لهذا التطبيق بعد.",
                canOpenExternally = true
            )
        }

        val downloadClient = httpClient.newBuilder()
            .cookieJar(InMemoryCookieJar())
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .build()

        var currentUrl = normalized
        var attempts = 0
        val maxResolveSteps = 3
        val tempDir = appDownloadsDir(context)
        val tempFile = File(tempDir, "dl_${System.currentTimeMillis()}.apk.part")

        try {
            while (attempts < maxResolveSteps) {
                coroutineContext.ensureActive()
                attempts++

                val request = Request.Builder()
                    .url(currentUrl)
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    )
                    .header("Accept", "*/*")
                    .get()
                    .build()

                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext InAppDownloadOutcome.Failure(
                            message = "تعذر الاتصال برابط التحميل (رمز ${response.code}).",
                            canOpenExternally = true
                        )
                    }

                    val contentType = response.header("Content-Type").orEmpty().lowercase()
                    val contentDisposition = response.header("Content-Disposition").orEmpty()
                    val body = response.body ?: return@withContext InAppDownloadOutcome.Failure(
                        message = "الخادم أرجع استجابة فارغة.",
                        canOpenExternally = true
                    )

                    val isHtml = contentType.contains("text/html") || contentType.contains("application/xhtml")
                    if (isHtml) {
                        // Read small HTML response to see if it's a Google Drive or MediaFire intermediate page
                        val html = body.string()
                        val resolvedNext = resolveIntermediateDownloadHtml(currentUrl, html)
                        if (resolvedNext != null && resolvedNext != currentUrl) {
                            currentUrl = resolvedNext
                            return@use
                        }
                        return@withContext InAppDownloadOutcome.Failure(
                            message = "الرابط يشير إلى صفحة ويب وليس ملف APK مباشر. يمكنك فتحه بالمتصفح أو تعديل الرابط.",
                            canOpenExternally = true
                        )
                    }

                    // Stream binary response straight to local in-app file
                    val headerFileName = contentDispositionFilenameRegex.find(contentDisposition)
                        ?.groupValues?.getOrNull(1)
                        ?.trim()
                        ?.let { Uri.decode(it) }
                    val finalSuggestedName = headerFileName?.takeIf { it.isNotBlank() } ?: suggestedFileName
                    val targetFile = uniqueLocalApkFile(context, finalSuggestedName)

                    val contentLength = body.contentLength()
                    val expectedTotal = if (contentLength > 0L) contentLength else knownSizeBytes

                    onProgress(0L, expectedTotal, 0.02f)

                    var downloaded = 0L
                    var lastEmitTime = 0L
                    body.byteStream().use { input ->
                        tempFile.outputStream().use { out ->
                            val buffer = ByteArray(32 * 1024)
                            var bytesRead: Int
                            while (input.read(buffer).also { bytesRead = it } != -1) {
                                coroutineContext.ensureActive()
                                out.write(buffer, 0, bytesRead)
                                downloaded += bytesRead
                                val now = System.currentTimeMillis()
                                if (now - lastEmitTime >= 100L) {
                                    lastEmitTime = now
                                    val frac = if (expectedTotal > 0L) {
                                        (downloaded.toFloat() / expectedTotal.toFloat()).coerceIn(0.02f, 0.99f)
                                    } else {
                                        (0.08f + (downloaded % (5 * 1024 * 1024)).toFloat() / (5.5f * 1024 * 1024))
                                            .coerceIn(0.08f, 0.95f)
                                    }
                                    onProgress(downloaded, expectedTotal, frac)
                                }
                            }
                            out.flush()
                        }
                    }

                    if (downloaded <= 0L) {
                        tempFile.delete()
                        return@withContext InAppDownloadOutcome.Failure(
                            message = "الملف الذي تم تنزيله فارغ.",
                            canOpenExternally = true
                        )
                    }

                    if (!tempFile.renameTo(targetFile)) {
                        tempFile.copyTo(targetFile, overwrite = true)
                        tempFile.delete()
                    }

                    val copiedPublic = copyToPublicDownloadsIfSupported(context, targetFile, targetFile.name)
                    onProgress(downloaded, downloaded, 1f)
                    return@withContext InAppDownloadOutcome.Success(
                        localFilePath = targetFile.absolutePath,
                        fileName = targetFile.name,
                        sizeBytes = targetFile.length(),
                        savedToPublicDownloads = copiedPublic
                    )
                }
            }

            tempFile.delete()
            InAppDownloadOutcome.Failure(
                message = "تعذر استخراج رابط التحميل المباشر من الصفحة.",
                canOpenExternally = true
            )
        } catch (ce: CancellationException) {
            tempFile.delete()
            throw ce
        } catch (e: Exception) {
            tempFile.delete()
            InAppDownloadOutcome.Failure(
                message = "فشل التنزيل: ${e.localizedMessage ?: "تحقق من اتصال الإنترنت"}",
                canOpenExternally = true
            )
        }
    }

    private fun resolveIntermediateDownloadHtml(currentUrl: String, html: String): String? {
        // 1. Google Drive confirmation form (large files)
        if (currentUrl.contains("google.com", ignoreCase = true)) {
            val action = driveFormActionRegex.find(html)?.groupValues?.getOrNull(1)
            if (!action.isNullOrBlank()) {
                val uriBuilder = Uri.parse(action.replace("&amp;", "&")).buildUpon()
                hiddenInputRegex.findAll(html).forEach { match ->
                    val name = match.groupValues.getOrNull(1)
                    val value = match.groupValues.getOrNull(2)
                    if (!name.isNullOrBlank()) {
                        uriBuilder.appendQueryParameter(name, value.orEmpty())
                    }
                }
                return uriBuilder.build().toString()
            }
        }

        // 2. MediaFire direct download link inside HTML
        if (currentUrl.contains("mediafire.com", ignoreCase = true)) {
            val match = mediaFireDirectRegex.find(html)?.value
            if (!match.isNullOrBlank()) return match
        }

        return null
    }

    /**
     * Opens a downloaded APK file from the in-app Downloads screen via FileProvider.
     */
    fun openDownloadedApk(
        context: Context,
        localFilePath: String,
        onError: (String) -> Unit
    ) {
        InstalledAppManager.launchApkInstaller(
            context = context,
            localFilePath = localFilePath,
            onPermissionRequired = {
                onError("يرجى السماح بتثبيت التطبيقات من متجر مستر علي ثم الضغط على «تثبيت» مجدداً")
            },
            onError = onError
        )
    }

    /**
     * Shares a downloaded APK file via FileProvider.
     */
    fun shareDownloadedApk(
        context: Context,
        localFilePath: String,
        onError: (String) -> Unit
    ) {
        val file = File(localFilePath)
        if (!file.exists()) {
            onError("الملف غير موجود على الجهاز.")
            return
        }
        try {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(
                Intent.createChooser(shareIntent, "مشاركة ${file.name}")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            onError("تعذر مشاركة الملف: ${e.localizedMessage ?: ""}")
        }
    }

    fun deleteDownloadedFile(localFilePath: String) {
        if (localFilePath.isBlank()) return
        try {
            val file = File(localFilePath)
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }

    fun openUrlInExternalBrowser(
        context: Context,
        rawUrl: String,
        onError: (String) -> Unit = {}
    ): Boolean {
        val normalized = normalizeWebUrl(rawUrl)
        if (normalized.isBlank()) {
            onError("الرابط غير صالح أو فارغ")
            return false
        }
        val uri = try {
            Uri.parse(normalized)
        } catch (_: Exception) {
            onError("صيغة الرابط غير صحيحة")
            return false
        }

        return try {
            val pm = context.packageManager
            val browserProbe = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            val browserInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    browserProbe,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(browserProbe, PackageManager.MATCH_ALL)
            }

            val externalBrowsers = browserInfos
                .mapNotNull { it.activityInfo?.packageName }
                .distinct()
                .filter { it != context.packageName }

            val preferredPackage = externalBrowsers.firstOrNull { it == "com.android.chrome" }
                ?: externalBrowsers.firstOrNull { it.contains("browser", ignoreCase = true) }
                ?: externalBrowsers.firstOrNull()

            val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (preferredPackage != null) {
                    setPackage(preferredPackage)
                }
            }

            try {
                context.startActivity(viewIntent)
                true
            } catch (_: Exception) {
                val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(Intent.createChooser(fallbackIntent, "فتح الرابط عبر المتصفح"))
                true
            }
        } catch (e: Exception) {
            onError("لم يتم العثور على متصفح لفتح الرابط: ${e.localizedMessage ?: ""}")
            false
        }
    }

    suspend fun checkUpdateFromEndpoint(
        endpointUrl: String,
        currentInstalledVersionName: String,
        appId: String
    ): Result<LiveUpdateCheckResult> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(endpointUrl)
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("رمز الاستجابة: ${response.code}")
                    )
                }
                val root = JSONObject(bodyStr)
                val fields = root.optJSONObject("fields")
                    ?: return@withContext Result.failure(IllegalStateException("استجابة غير صالحة"))

                val latestVerName = fields.optJSONObject("latestVersionName")
                    ?.optString("stringValue", "1.0.0") ?: "1.0.0"
                val latestVerCode = fields.optJSONObject("latestVersionCode")
                    ?.optString("integerValue", "1")?.toLongOrNull() ?: 1L
                val notes = fields.optJSONObject("latestReleaseNotes")
                    ?.optString("stringValue", "") ?: ""

                val hasUpdate = if (currentInstalledVersionName.isBlank()) {
                    false
                } else {
                    StoreConfig.compareSemanticVersions(latestVerName, currentInstalledVersionName) > 0
                }

                Result.success(
                    LiveUpdateCheckResult(
                        latestVersionName = latestVerName,
                        latestVersionCode = latestVerCode,
                        hasUpdate = hasUpdate,
                        releaseNotes = notes,
                        storePageUrl = StoreConfig.appDirectWebUrl(appId),
                        endpointUrl = endpointUrl
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
