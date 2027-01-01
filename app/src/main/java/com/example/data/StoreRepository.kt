package com.example.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.R
import com.example.config.StoreConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.util.UUID
import kotlin.coroutines.coroutineContext

class StoreRepository(
    private val db: FirebaseFirestore
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireSignedInPublisherUid(): String {
        val user = Firebase.auth.currentUser
        if (user == null || !user.isEmailVerified) {
            throw IllegalStateException("يلزم تسجيل الدخول بحساب Google مصرح له بالنشر.")
        }
        return user.uid
    }

    private fun requirePrimaryOwnerUid(): String {
        val user = Firebase.auth.currentUser
        if (user == null || !DeveloperAuthManager.isPrimaryOwner(user)) {
            throw IllegalStateException("هذه الصلاحية متاحة لحساب المالك الأساسي فقط.")
        }
        return user.uid
    }

    fun observePublishedApps(): Flow<List<StoreApp>> {
        val query = db.collection("apps").whereEqualTo("published", true)
        return query.snapshots()
            .map { snapshot ->
                snapshot.toObjects(StoreApp::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, "apps")
                }
                throw error
            }
    }

    /**
     * Observes all apps (published + hidden) exclusively when an authorized publisher is signed in.
     */
    fun observeAllAppsForDeveloper(): Flow<List<StoreApp>> = flow {
        val uid = requireSignedInPublisherUid()
        emitAll(
            db.collection("apps")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(StoreApp::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && Firebase.auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, "apps")
                    }
                    throw error
                }
        )
    }

    fun observeApp(appId: String): Flow<StoreApp?> {
        val docRef = db.collection("apps").document(appId)
        return docRef.snapshots()
            .map { snap ->
                if (snap.exists()) {
                    snap.toObject(StoreApp::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                } else null
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null) {
                    handleFirestoreError(exceptionToLog, OperationType.GET, "apps/$appId")
                }
                throw error
            }
    }

    fun observeVersions(appId: String, includeHidden: Boolean = false): Flow<List<AppVersion>> {
        val base = db.collection("apps").document(appId).collection("versions")
        val query = if (includeHidden && Firebase.auth.currentUser != null) {
            base
        } else {
            base.whereEqualTo("appPublished", true)
        }
        return query.snapshots()
            .map { snapshot ->
                snapshot.toObjects(AppVersion::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedWith(
                        compareByDescending<AppVersion> { it.versionCode }
                            .thenByDescending { it.createdAt?.seconds ?: 0L }
                    )
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, "apps/$appId/versions")
                }
                throw error
            }
    }

    fun observeScreenshots(appId: String, includeHidden: Boolean = false): Flow<List<AppScreenshot>> {
        val base = db.collection("apps").document(appId).collection("screenshots")
        val query = if (includeHidden && Firebase.auth.currentUser != null) {
            base
        } else {
            base.whereEqualTo("appPublished", true)
        }
        return query.snapshots()
            .map { snapshot ->
                snapshot.toObjects(AppScreenshot::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedBy { it.sortOrder }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, "apps/$appId/screenshots")
                }
                throw error
            }
    }

    /**
     * Atomically records strictly ONE download per unique deviceHash per app using a Firestore transaction
     * backed by /apps/{appId}/deviceDownloads/{deviceHash}.
     * Returns Result.success(true) if this device's download was newly counted, or Result.success(false)
     * if this device had already downloaded the app earlier (preventing duplicate/inflated counts).
     */
    suspend fun recordUniqueDeviceDownload(
        appId: String,
        versionId: String,
        deviceHash: String
    ): Result<Boolean> {
        if (appId.isBlank() || deviceHash.length < 16) {
            return Result.success(false)
        }
        val path = "apps/$appId/deviceDownloads/$deviceHash"
        return try {
            val countedNow = db.runTransaction { tx ->
                val appRef = db.collection("apps").document(appId)
                val receiptRef = appRef.collection("deviceDownloads").document(deviceHash)
                val existingReceipt = tx.get(receiptRef)
                if (existingReceipt.exists()) {
                    false
                } else {
                    val safeVersionId = versionId.ifBlank { "latest" }
                    tx.set(
                        receiptRef,
                        mapOf(
                            "deviceHash" to deviceHash,
                            "appPublished" to true,
                            "firstVersionId" to safeVersionId,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                    tx.update(appRef, "downloadsCount", FieldValue.increment(1L))
                    if (versionId.isNotBlank() && versionId != "latest") {
                        val verRef = appRef.collection("versions").document(versionId)
                        tx.update(verRef, "downloadsCount", FieldValue.increment(1L))
                    }
                    true
                }
            }.await()
            Result.success(countedNow)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Streams cloud-hosted APK chunks directly into the target OutputStream one chunk at a time,
     * supporting unlimited APK file sizes without buffering the full file in RAM.
     */
    suspend fun streamChunkedApkToOutput(
        appId: String,
        versionId: String,
        outputStream: OutputStream,
        onProgress: (Float) -> Unit
    ): Result<Unit> {
        return try {
            val versionDoc = db.collection("apps").document(appId)
                .collection("versions").document(versionId)
                .get()
                .await()
            val expectedChunks = (versionDoc.get("chunksCount") as? Number)?.toInt() ?: 0
            val chunksCol = db.collection("apps").document(appId)
                .collection("versions").document(versionId)
                .collection("chunks")

            if (expectedChunks > 0) {
                for (idx in 0 until expectedChunks) {
                    val snap = chunksCol.document("chunk_$idx").get().await()
                    val dataStr = snap.getString("data")
                        ?: return Result.failure(IllegalStateException("الجزء رقم ${idx + 1} من ملف APK غير متوفر."))
                    val decoded = Base64.decode(dataStr, Base64.DEFAULT)
                    outputStream.write(decoded)
                    onProgress((idx + 1).toFloat() / expectedChunks.toFloat())
                }
                outputStream.flush()
                Result.success(Unit)
            } else {
                val snap = chunksCol.whereEqualTo("appPublished", true).get().await()
                val chunks = snap.toObjects(ApkChunk::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedBy { it.chunkIndex }
                if (chunks.isEmpty()) {
                    return Result.failure(IllegalStateException("لم يتم العثور على ملف APK السحابي لهذا الإصدار."))
                }
                chunks.forEachIndexed { idx, chunk ->
                    val decoded = Base64.decode(chunk.data, Base64.DEFAULT)
                    outputStream.write(decoded)
                    onProgress((idx + 1).toFloat() / chunks.size.toFloat())
                }
                outputStream.flush()
                Result.success(Unit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "apps/$appId/versions/$versionId/chunks")
            Result.failure(e)
        }
    }

    // --- DEVELOPER PUBLISHING & MANAGEMENT MUTATIONS ---

    private fun newSafeId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(12)}"

    /**
     * Streams an APK file of unlimited size directly from ContentResolver into Firestore chunk docs
     * (450KB raw -> ~600KB Base64 per chunk, well below the 900KB rule limit).
     */
    private suspend fun uploadApkChunksFromUri(
        context: Context,
        ownerUid: String,
        appId: String,
        versionId: String,
        appPublished: Boolean,
        apkUri: Uri,
        expectedSizeBytes: Long,
        onProgress: (Float) -> Unit
    ): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val chunksCol = db.collection("apps").document(appId)
            .collection("versions").document(versionId)
            .collection("chunks")

        val chunkBuf = ByteArray(StoreConfig.CHUNK_RAW_BYTES)
        var chunkIndex = 0
        var totalBytesRead = 0L

        context.contentResolver.openInputStream(apkUri)?.use { input ->
            while (true) {
                coroutineContext.ensureActive()
                var offset = 0
                while (offset < chunkBuf.size) {
                    val read = input.read(chunkBuf, offset, chunkBuf.size - offset)
                    if (read == -1) break
                    offset += read
                }
                if (offset <= 0) break

                val slice = if (offset == chunkBuf.size) chunkBuf else chunkBuf.copyOf(offset)
                val b64 = Base64.encodeToString(slice, Base64.NO_WRAP)
                chunksCol.document("chunk_$chunkIndex").set(
                    mapOf(
                        "ownerId" to ownerUid,
                        "appPublished" to appPublished,
                        "chunkIndex" to chunkIndex.toLong(),
                        "data" to b64,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()

                totalBytesRead += offset
                chunkIndex++

                val frac = if (expectedSizeBytes > 0L) {
                    (totalBytesRead.toFloat() / expectedSizeBytes.toFloat()).coerceIn(0.05f, 0.92f)
                } else {
                    (0.1f + (chunkIndex % 10) * 0.08f).coerceAtMost(0.9f)
                }
                onProgress(frac)
            }
        } ?: throw IllegalStateException("تعذر فتح ملف APK للرفع.")

        if (chunkIndex == 0) {
            throw IllegalStateException("ملف APK المختار فارغ.")
        }
        chunkIndex to totalBytesRead
    }

    suspend fun publishNewApp(
        context: Context,
        name: String,
        description: String,
        category: String,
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
        onProgress: (stage: String, fraction: Float) -> Unit
    ): Result<String> {
        var docPath = "apps"
        return try {
            val ownerUid = requireSignedInPublisherUid()
            val cleanName = name.trim().take(100)
            require(cleanName.isNotBlank()) { "يرجى إدخال اسم التطبيق." }

            val cleanDesc = description.trim().take(6000)
            val shortDesc = cleanDesc.lineSequence().firstOrNull()?.take(280) ?: cleanDesc.take(280)
            val cleanVersionName = versionName.trim().ifBlank { "1.0.0" }.take(40)
            val safeVersionCode = versionCode.coerceAtLeast(1L)
            val isChunked = apkUri != null
            val normalizedUrl = if (isChunked) "" else MediaAndApkProcessor.normalizeDownloadUrl(directApkUrl).take(2000)
            if (!isChunked && normalizedUrl.isBlank()) {
                return Result.failure(IllegalArgumentException("يرجى اختيار ملف APK أو إضافة مستودع GitHub صالح."))
            }

            val cleanRepoUrl = githubRepoUrl.trim().take(500)
            val cleanNotes = releaseNotes.trim().ifBlank { "الإصدار الأول" }.take(3000)

            val safeFileName = MediaAndApkProcessor.sanitizeApkFileName(
                fileName.ifBlank { "${cleanName}_v$cleanVersionName.apk" }
            ).take(160)

            val appId = newSafeId("app")
            val versionId = newSafeId("ver")
            docPath = "apps/$appId"

            onProgress("جاري إنشاء سجل التطبيق...", 0.05f)
            val appRef = db.collection("apps").document(appId)
            val versionRef = appRef.collection("versions").document(versionId)

            appRef.set(
                mapOf(
                    "ownerId" to ownerUid,
                    "name" to cleanName,
                    "category" to category.ifBlank { "أدوات" }.take(60),
                    "packageName" to packageName.trim().take(160),
                    "shortDescription" to shortDesc,
                    "fullDescription" to cleanDesc,
                    "features" to emptyList<String>(),
                    "iconUrl" to iconDataUri.take(195_000),
                    "latestVersionId" to versionId,
                    "latestVersionName" to cleanVersionName,
                    "latestVersionCode" to safeVersionCode,
                    "latestApkUrl" to normalizedUrl,
                    "latestApkStorageType" to if (isChunked) "chunks" else "url",
                    "latestApkFileName" to safeFileName,
                    "latestApkSizeBytes" to fileSizeBytes.coerceAtLeast(0L),
                    "latestReleaseNotes" to cleanNotes,
                    "versionsCount" to 1L,
                    "downloadsCount" to 0L,
                    "published" to true,
                    "storeSelfApp" to false,
                    "githubRepoUrl" to cleanRepoUrl,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "lastVersionAt" to FieldValue.serverTimestamp()
                )
            ).await()

            versionRef.set(
                mapOf(
                    "ownerId" to ownerUid,
                    "appPublished" to true,
                    "versionName" to cleanVersionName,
                    "versionCode" to safeVersionCode,
                    "releaseNotes" to cleanNotes,
                    "apkUrl" to normalizedUrl,
                    "storageType" to if (isChunked) "chunks" else "url",
                    "fileName" to safeFileName,
                    "fileSizeBytes" to fileSizeBytes.coerceAtLeast(0L),
                    "chunksCount" to 0L,
                    "downloadsCount" to 0L,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()

            if (isChunked && apkUri != null) {
                onProgress("جاري رفع ملف APK...", 0.1f)
                val (chunksCount, actualBytes) = uploadApkChunksFromUri(
                    context = context,
                    ownerUid = ownerUid,
                    appId = appId,
                    versionId = versionId,
                    appPublished = true,
                    apkUri = apkUri,
                    expectedSizeBytes = fileSizeBytes,
                    onProgress = { frac ->
                        onProgress("جاري رفع ملف APK (${(frac * 100).toInt()}%)...", frac * 0.8f)
                    }
                )
                versionRef.update(
                    mapOf(
                        "chunksCount" to chunksCount.toLong(),
                        "fileSizeBytes" to actualBytes
                    )
                ).await()
                appRef.update(
                    mapOf(
                        "latestApkSizeBytes" to actualBytes,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            if (screenshotDataUris.isNotEmpty()) {
                val shotsCol = appRef.collection("screenshots")
                screenshotDataUris.take(10).forEachIndexed { idx, dataUri ->
                    coroutineContext.ensureActive()
                    onProgress(
                        "جاري رفع لقطات الشاشة (${idx + 1}/${screenshotDataUris.size})...",
                        0.82f + (0.16f * (idx + 1).toFloat() / screenshotDataUris.size.toFloat())
                    )
                    shotsCol.document(newSafeId("shot")).set(
                        mapOf(
                            "ownerId" to ownerUid,
                            "appPublished" to true,
                            "imageUrl" to dataUri.take(295_000),
                            "sortOrder" to idx.toLong(),
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            onProgress("تم نشر التطبيق بنجاح ✓", 1f)
            Result.success(appId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateAppDetails(
        app: StoreApp,
        name: String,
        description: String,
        iconDataUri: String,
        newScreenshotDataUris: List<String>,
        screenshotIdsToRemove: List<String>,
        githubRepoUrl: String? = null,
        onProgress: (stage: String, fraction: Float) -> Unit
    ): Result<Unit> {
        val docPath = "apps/${app.id}"
        return try {
            val ownerUid = requireSignedInPublisherUid()
            val cleanName = name.trim().take(100)
            require(cleanName.isNotBlank()) { "يرجى إدخال اسم التطبيق." }
            val cleanDesc = description.trim().take(6000)
            val shortDesc = cleanDesc.lineSequence().firstOrNull()?.take(280) ?: cleanDesc.take(280)

            onProgress("جاري حفظ التعديلات...", 0.25f)
            val appRef = db.collection("apps").document(app.id)
            val updateMap = mutableMapOf<String, Any>(
                "name" to cleanName,
                "shortDescription" to shortDesc,
                "fullDescription" to cleanDesc,
                "iconUrl" to iconDataUri.take(195_000),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (githubRepoUrl != null) {
                updateMap["githubRepoUrl"] = githubRepoUrl.trim().take(500)
            }
            appRef.update(updateMap).await()

            val shotsCol = appRef.collection("screenshots")
            screenshotIdsToRemove.forEach { shotId ->
                if (shotId.isNotBlank()) {
                    shotsCol.document(shotId).delete().await()
                }
            }

            if (newScreenshotDataUris.isNotEmpty()) {
                val existingSnap = shotsCol.get().await()
                val startOrder = existingSnap.size().toLong()
                newScreenshotDataUris.forEachIndexed { idx, dataUri ->
                    onProgress("جاري رفع الصور الجديدة...", 0.5f + 0.45f * ((idx + 1).toFloat() / newScreenshotDataUris.size))
                    shotsCol.document(newSafeId("shot")).set(
                        mapOf(
                            "ownerId" to ownerUid,
                            "appPublished" to app.published,
                            "imageUrl" to dataUri.take(295_000),
                            "sortOrder" to (startOrder + idx).coerceAtMost(50L),
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            onProgress("تم حفظ التعديلات بنجاح ✓", 1f)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun publishAppVersionUpdate(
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
        githubRepoUrl: String? = null,
        onProgress: (stage: String, fraction: Float) -> Unit
    ): Result<Unit> {
        val docPath = "apps/${app.id}/versions"
        return try {
            val ownerUid = requireSignedInPublisherUid()
            val cleanVerName = versionName.trim().ifBlank { "${app.latestVersionName}.1" }.take(40)
            val nextVerCode = maxOf(versionCode, app.latestVersionCode + 1L)
            val isChunked = apkUri != null
            val normalizedUrl = if (isChunked) "" else MediaAndApkProcessor.normalizeDownloadUrl(directApkUrl).take(2000)
            if (!isChunked && normalizedUrl.isBlank()) {
                return Result.failure(IllegalArgumentException("يرجى اختيار ملف APK الجديد أو إضافة مستودع GitHub صالح."))
            }

            val safeFileName = MediaAndApkProcessor.sanitizeApkFileName(
                fileName.ifBlank { "${app.name}_v$cleanVerName.apk" }
            ).take(160)
            val cleanNotes = releaseNotes.trim().ifBlank { "تحسينات وإصلاحات جديدة." }.take(3000)

            val versionId = newSafeId("ver")
            val appRef = db.collection("apps").document(app.id)
            val versionRef = appRef.collection("versions").document(versionId)

            onProgress("جاري إنشاء الإصدار الجديد...", 0.08f)
            versionRef.set(
                mapOf(
                    "ownerId" to ownerUid,
                    "appPublished" to app.published,
                    "versionName" to cleanVerName,
                    "versionCode" to nextVerCode,
                    "releaseNotes" to cleanNotes,
                    "apkUrl" to normalizedUrl,
                    "storageType" to if (isChunked) "chunks" else "url",
                    "fileName" to safeFileName,
                    "fileSizeBytes" to fileSizeBytes.coerceAtLeast(0L),
                    "chunksCount" to 0L,
                    "downloadsCount" to 0L,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()

            var finalSize = fileSizeBytes.coerceAtLeast(0L)
            if (isChunked && apkUri != null) {
                val (chunksCount, actualBytes) = uploadApkChunksFromUri(
                    context = context,
                    ownerUid = ownerUid,
                    appId = app.id,
                    versionId = versionId,
                    appPublished = app.published,
                    apkUri = apkUri,
                    expectedSizeBytes = fileSizeBytes,
                    onProgress = { frac ->
                        onProgress("جاري رفع ملف APK الجديد (${(frac * 100).toInt()}%)...", 0.1f + frac * 0.8f)
                    }
                )
                finalSize = actualBytes
                versionRef.update(
                    mapOf(
                        "chunksCount" to chunksCount.toLong(),
                        "fileSizeBytes" to actualBytes
                    )
                ).await()
            }

            onProgress("جاري تحديث بيانات التطبيق...", 0.94f)
            val updateFields = mutableMapOf<String, Any>(
                "latestVersionId" to versionId,
                "latestVersionName" to cleanVerName,
                "latestVersionCode" to nextVerCode,
                "latestApkUrl" to normalizedUrl,
                "latestApkStorageType" to if (isChunked) "chunks" else "url",
                "latestApkFileName" to safeFileName,
                "latestApkSizeBytes" to finalSize,
                "latestReleaseNotes" to cleanNotes,
                "versionsCount" to (app.versionsCount + 1L).coerceAtMost(500L),
                "updatedAt" to FieldValue.serverTimestamp(),
                "lastVersionAt" to FieldValue.serverTimestamp()
            )
            if (!updatedIconDataUri.isNullOrBlank()) {
                updateFields["iconUrl"] = updatedIconDataUri.take(195_000)
            }
            if (!githubRepoUrl.isNullOrBlank()) {
                updateFields["githubRepoUrl"] = githubRepoUrl.trim().take(500)
            }
            appRef.update(updateFields).await()

            onProgress("تم نشر التحديث بنجاح ✓", 1f)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setAppPublished(appId: String, published: Boolean): Result<Unit> {
        val docPath = "apps/$appId"
        return try {
            requireSignedInPublisherUid()
            val appRef = db.collection("apps").document(appId)
            appRef.update(
                mapOf(
                    "published" to published,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            // Sync appPublished flag to versions, chunks, and screenshots so visibility rules stay aligned
            val versionsSnap = appRef.collection("versions").get().await()
            for (vDoc in versionsSnap.documents) {
                vDoc.reference.update("appPublished", published).await()
                val chunksSnap = vDoc.reference.collection("chunks").get().await()
                for (cDoc in chunksSnap.documents) {
                    cDoc.reference.update("appPublished", published).await()
                }
            }
            val shotsSnap = appRef.collection("screenshots").get().await()
            for (sDoc in shotsSnap.documents) {
                sDoc.reference.update("appPublished", published).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteApp(appId: String): Result<Unit> {
        val docPath = "apps/$appId"
        return try {
            requireSignedInPublisherUid()
            val appRef = db.collection("apps").document(appId)

            val versionsSnap = appRef.collection("versions").get().await()
            for (vDoc in versionsSnap.documents) {
                val chunksSnap = vDoc.reference.collection("chunks").get().await()
                for (cDoc in chunksSnap.documents) {
                    cDoc.reference.delete().await()
                }
                vDoc.reference.delete().await()
            }
            val shotsSnap = appRef.collection("screenshots").get().await()
            for (sDoc in shotsSnap.documents) {
                sDoc.reference.delete().await()
            }
            val receiptsSnap = appRef.collection("deviceDownloads").get().await()
            for (rDoc in receiptsSnap.documents) {
                rDoc.reference.delete().await()
            }
            appRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- MODERATOR MANAGEMENT (PRIMARY OWNER ONLY) ---

    fun observeIsModerator(emailLower: String): Flow<Boolean> {
        val normalized = emailLower.trim().lowercase()
        if (normalized.isBlank()) return flow { emit(false) }
        return db.collection("moderators")
            .document(normalized)
            .snapshots()
            .map { snap -> snap.exists() }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (Firebase.auth.currentUser != null) {
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, "moderators/$normalized")
                    }
                }
                emit(false)
            }
    }

    fun observeModerators(): Flow<List<StoreModerator>> = flow {
        val uid = requirePrimaryOwnerUid()
        emitAll(
            db.collection("moderators")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(StoreModerator::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && Firebase.auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, "moderators")
                    }
                    throw error
                }
        )
    }

    suspend fun addModerator(rawEmail: String): Result<String> {
        val normalized = rawEmail.trim().lowercase()
        val emailRegex = Regex("^[a-z0-9._%+\\-]+@[a-z0-9.\\-]+\\.[a-z]{2,}$")
        if (normalized.length > 120 || !emailRegex.matches(normalized)) {
            return Result.failure(IllegalArgumentException("يرجى إدخال بريد إلكتروني صحيح."))
        }
        val docPath = "moderators/$normalized"
        return try {
            val uid = requirePrimaryOwnerUid()
            db.collection("moderators")
                .document(normalized)
                .set(
                    mapOf(
                        "email" to normalized,
                        "addedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(normalized)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeModerator(emailLower: String): Result<Unit> {
        val normalized = emailLower.trim().lowercase()
        if (normalized.isBlank()) return Result.success(Unit)
        val docPath = "moderators/$normalized"
        return try {
            requirePrimaryOwnerUid()
            db.collection("moderators").document(normalized).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
