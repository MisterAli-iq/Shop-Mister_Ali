package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class StoreApp(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val name: String = "",
    val category: String = "أدوات",
    val packageName: String = "",
    val shortDescription: String = "",
    val fullDescription: String = "",
    val features: List<String> = emptyList(),
    val iconUrl: String = "",
    val latestVersionId: String = "",
    val latestVersionName: String = "1.0.0",
    val latestVersionCode: Long = 1L,
    val latestApkUrl: String = "",
    val latestApkStorageType: String = "url",
    val latestApkFileName: String = "",
    val latestApkSizeBytes: Long = 0L,
    val latestReleaseNotes: String = "",
    val versionsCount: Long = 1L,
    val downloadsCount: Long = 0L,
    val published: Boolean = true,
    val storeSelfApp: Boolean = false,
    val githubRepoUrl: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    @ServerTimestamp val lastVersionAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppVersion(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val appPublished: Boolean = true,
    val versionName: String = "1.0.0",
    val versionCode: Long = 1L,
    val releaseNotes: String = "",
    val apkUrl: String = "",
    val storageType: String = "url",
    val fileName: String = "",
    val fileSizeBytes: Long = 0L,
    val chunksCount: Long = 0L,
    val downloadsCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppScreenshot(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val appPublished: Boolean = true,
    val imageUrl: String = "",
    val sortOrder: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ApkChunk(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val appPublished: Boolean = true,
    val chunkIndex: Long = 0L,
    val data: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

enum class SortOption(val labelAr: String) {
    NEWEST("الأحدث"),
    MOST_DOWNLOADED("الأكثر تحميلاً"),
    RECENTLY_UPDATED("آخر تحديث")
}

enum class DownloadStatus {
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class InAppDownloadItem(
    val id: String,
    val appId: String,
    val packageName: String = "",
    val appName: String,
    val appIconUrl: String,
    val versionId: String,
    val versionName: String,
    val versionCode: Long,
    val fileName: String,
    val localFilePath: String = "",
    val savedToPublicDownloads: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val progress: Float = 0f,
    val status: DownloadStatus = DownloadStatus.DOWNLOADING,
    val errorMessage: String? = null,
    val storageType: String = "url",
    val sourceUrl: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class LocalDownloadRecord(
    val appId: String,
    val versionName: String,
    val versionCode: Long,
    val downloadedAtMillis: Long
)

@Keep
@IgnoreExtraProperties
data class StoreModerator(
    @DocumentId val id: String = "",
    val email: String = "",
    val addedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

data class UserStorePreferences(
    val selectedCategory: String = "الكل",
    val selectedSort: SortOption = SortOption.NEWEST,
    val downloadedVersions: Map<String, LocalDownloadRecord> = emptyMap(),
    val downloadHistory: List<InAppDownloadItem> = emptyList(),
    val countedDownloadAppIds: Set<String> = emptySet(),
    val favoriteAppIds: Set<String> = emptySet(),
    val notifiedFavoriteUpdateKeys: Set<String> = emptySet(),
    val autoInstallEnabled: Boolean = false,
    val deleteApkAfterInstall: Boolean = false
)

data class LiveUpdateCheckResult(
    val latestVersionName: String,
    val latestVersionCode: Long,
    val hasUpdate: Boolean,
    val releaseNotes: String,
    val storePageUrl: String,
    val endpointUrl: String
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
