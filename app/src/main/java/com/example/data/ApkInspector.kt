package com.example.data

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

data class InspectedApkInfo(
    val uri: Uri,
    val fileName: String,
    val fileSizeBytes: Long,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val iconDataUri: String
)

object ApkInspector {

    /**
     * Inspects a user-selected APK file (of any size) via PackageManager without loading the entire
     * APK into RAM, extracting its embedded icon, label, package name, version name, and version code.
     */
    suspend fun inspectApkUri(context: Context, uri: Uri): Result<InspectedApkInfo> = withContext(Dispatchers.IO) {
        var tempApk: File? = null
        try {
            val resolver = context.contentResolver
            var displayName = "app.apk"
            var reportedSize = 0L
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) {
                            displayName = cursor.getString(nameIdx).orEmpty().ifBlank { "app.apk" }
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            reportedSize = cursor.getLong(sizeIdx)
                        }
                    }
                }

            // Copy to a temporary file so PackageManager.getPackageArchiveInfo can parse the APK manifest & icon
            val cacheDir = File(context.cacheDir, "apk_inspect").apply { if (!exists()) mkdirs() }
            tempApk = File(cacheDir, "inspect_${System.currentTimeMillis()}.apk")
            var copiedBytes = 0L
            resolver.openInputStream(uri)?.use { input ->
                tempApk.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) {
                        out.write(buf, 0, n)
                        copiedBytes += n
                    }
                }
            } ?: return@withContext Result.failure(IllegalStateException("تعذر قراءة ملف APK المختار."))

            val finalSize = if (copiedBytes > 0L) copiedBytes else reportedSize
            val pm = context.packageManager
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(tempApk.absolutePath, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(tempApk.absolutePath, 0)
            }

            var appName = displayName.removeSuffix(".apk").replace('_', ' ').trim()
            var packageName = ""
            var versionName = "1.0.0"
            var versionCode = 1L
            var iconDataUri = ""

            if (archiveInfo != null) {
                packageName = archiveInfo.packageName.orEmpty()
                versionName = archiveInfo.versionName?.takeIf { it.isNotBlank() } ?: "1.0.0"
                versionCode = PackageInfoCompat.getLongVersionCode(archiveInfo).coerceAtLeast(1L)

                archiveInfo.applicationInfo?.let { appInfo ->
                    appInfo.sourceDir = tempApk.absolutePath
                    appInfo.publicSourceDir = tempApk.absolutePath
                    val label = runCatching { appInfo.loadLabel(pm).toString().trim() }.getOrNull()
                    if (!label.isNullOrBlank()) {
                        appName = label
                    }
                    val drawable = runCatching { appInfo.loadIcon(pm) }.getOrNull()
                    if (drawable != null) {
                        iconDataUri = drawableToCompactDataUri(drawable, targetSizePx = 192, maxBytes = 140_000)
                    }
                }
            }

            Result.success(
                InspectedApkInfo(
                    uri = uri,
                    fileName = MediaAndApkProcessor.sanitizeApkFileName(displayName),
                    fileSizeBytes = finalSize,
                    appName = appName.take(100),
                    packageName = packageName.take(160),
                    versionName = versionName.take(40),
                    versionCode = versionCode,
                    iconDataUri = iconDataUri
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { tempApk?.delete() }
        }
    }

    /**
     * Compresses an image selected via the zero-permission Android Photo Picker into a compact
     * Base64 data URI fitting cleanly within Firestore document rules.
     */
    suspend fun compressImageUriToDataUri(
        context: Context,
        uri: Uri,
        maxDimension: Int = 960,
        maxEncodedChars: Int = 240_000
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
                return@withContext Result.failure(IllegalArgumentException("تعذر قراءة الصورة المختارة."))
            }

            var sampleSize = 1
            while ((boundsOpts.outWidth / sampleSize) > maxDimension * 2 ||
                (boundsOpts.outHeight / sampleSize) > maxDimension * 2
            ) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val rawBitmap = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return@withContext Result.failure(IllegalArgumentException("تعذر فتح الصورة."))

            val scaled = scaleBitmapDown(rawBitmap, maxDimension)
            if (scaled !== rawBitmap) rawBitmap.recycle()

            val dataUri = encodeBitmapUnderLimit(scaled, maxEncodedChars)
            scaled.recycle()
            Result.success(dataUri)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun drawableToCompactDataUri(drawable: Drawable, targetSizePx: Int, maxBytes: Int): String {
        val bitmap = if (drawable is BitmapDrawable && drawable.bitmap != null) {
            scaleBitmapDown(drawable.bitmap, targetSizePx)
        } else {
            val w = drawable.intrinsicWidth.takeIf { it in 32..targetSizePx } ?: targetSizePx
            val h = drawable.intrinsicHeight.takeIf { it in 32..targetSizePx } ?: targetSizePx
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
            }
        }
        return try {
            // Try PNG first to preserve transparent rounded icon edges
            val pngOut = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, pngOut)
            val pngBytes = pngOut.toByteArray()
            val pngB64 = Base64.encodeToString(pngBytes, Base64.NO_WRAP)
            val pngUri = "data:image/png;base64,$pngB64"
            if (pngUri.length <= maxBytes) {
                pngUri
            } else {
                encodeBitmapUnderLimit(bitmap, maxBytes)
            }
        } finally {
            if (drawable !is BitmapDrawable || drawable.bitmap !== bitmap) {
                bitmap.recycle()
            }
        }
    }

    private fun scaleBitmapDown(source: Bitmap, maxDimension: Int): Bitmap {
        val maxSide = maxOf(source.width, source.height)
        if (maxSide <= maxDimension) return source
        val ratio = maxDimension.toFloat() / maxSide.toFloat()
        val newW = (source.width * ratio).toInt().coerceAtLeast(1)
        val newH = (source.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, newW, newH, true)
    }

    private fun encodeBitmapUnderLimit(bitmap: Bitmap, maxEncodedChars: Int): String {
        var quality = 84
        var current = bitmap
        while (quality >= 36) {
            val out = ByteArrayOutputStream()
            current.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            val uri = "data:image/jpeg;base64,$b64"
            if (uri.length <= maxEncodedChars) {
                if (current !== bitmap) current.recycle()
                return uri
            }
            quality -= 12
        }
        val smaller = scaleBitmapDown(bitmap, 480)
        val out = ByteArrayOutputStream()
        smaller.compress(Bitmap.CompressFormat.JPEG, 60, out)
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        if (smaller !== bitmap) smaller.recycle()
        return "data:image/jpeg;base64,$b64"
    }
}
