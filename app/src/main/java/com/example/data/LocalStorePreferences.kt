package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

private val Context.storePrefsDataStore by preferencesDataStore(name = "mr_ali_store_prefs")

class LocalStorePreferences(private val context: Context) {

    private val keySelectedCategory = stringPreferencesKey("selected_category")
    private val keySelectedSort = stringPreferencesKey("selected_sort")
    private val keyDownloadedVersionsJson = stringPreferencesKey("downloaded_versions_json")
    private val keyDownloadHistoryJson = stringPreferencesKey("download_history_json")
    private val keyCountedAppIds = stringSetPreferencesKey("counted_download_app_ids")
    private val keyFallbackDeviceId = stringPreferencesKey("fallback_device_install_id")
    private val keyFavoriteAppIds = stringSetPreferencesKey("favorite_app_ids")
    private val keyNotifiedFavoriteUpdates = stringSetPreferencesKey("notified_favorite_updates")
    private val keyAutoInstallEnabled = booleanPreferencesKey("auto_install_enabled")
    private val keyDeleteApkAfterInstall = booleanPreferencesKey("delete_apk_after_install")

    val preferencesFlow: Flow<UserStorePreferences> = context.storePrefsDataStore.data
        .map { prefs ->
            val category = prefs[keySelectedCategory] ?: "الكل"
            val sortName = prefs[keySelectedSort] ?: SortOption.NEWEST.name
            val sort = SortOption.entries.firstOrNull { it.name == sortName } ?: SortOption.NEWEST
            val downloadsJson = prefs[keyDownloadedVersionsJson].orEmpty()
            val records = parseDownloadRecords(downloadsJson)
            val history = parseDownloadHistory(prefs[keyDownloadHistoryJson].orEmpty())
            val countedIds = prefs[keyCountedAppIds] ?: emptySet()
            val favoriteIds = prefs[keyFavoriteAppIds] ?: emptySet()
            val notifiedKeys = prefs[keyNotifiedFavoriteUpdates] ?: emptySet()
            val autoInstall = prefs[keyAutoInstallEnabled] ?: false
            val deleteAfterInstall = prefs[keyDeleteApkAfterInstall] ?: false
            UserStorePreferences(
                selectedCategory = category,
                selectedSort = sort,
                downloadedVersions = records,
                downloadHistory = history,
                countedDownloadAppIds = countedIds,
                favoriteAppIds = favoriteIds,
                notifiedFavoriteUpdateKeys = notifiedKeys,
                autoInstallEnabled = autoInstall,
                deleteApkAfterInstall = deleteAfterInstall
            )
        }
        .catch {
            emit(UserStorePreferences())
        }

    /**
     * Produces a stable, privacy-preserving SHA-256 hash representing this device so each device
     * counts strictly once per app (even after clearing app data or reinstalling).
     */
    @SuppressLint("HardwareIds")
    suspend fun getStableDeviceDownloadHash(): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()?.trim().orEmpty()

        val rawSeed = if (androidId.length >= 8 && androidId != "9774d56d682e549c") {
            "mrali_dev_dl_v1:$androidId"
        } else {
            val existingFallback = runCatching {
                context.storePrefsDataStore.data.first()[keyFallbackDeviceId]
            }.getOrNull()
            val fallbackId = if (!existingFallback.isNullOrBlank()) {
                existingFallback
            } else {
                UUID.randomUUID().toString().also { generated ->
                    context.storePrefsDataStore.edit { it[keyFallbackDeviceId] = generated }
                }
            }
            "mrali_dev_dl_v1:fb:$fallbackId"
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(rawSeed.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    suspend fun markAppDownloadCounted(appId: String) {
        if (appId.isBlank()) return
        context.storePrefsDataStore.edit { prefs ->
            val current = prefs[keyCountedAppIds] ?: emptySet()
            prefs[keyCountedAppIds] = current + appId
        }
    }

    /**
     * Toggles an app's favorite state and returns true if it is now favorited, false if removed.
     */
    suspend fun toggleFavoriteApp(appId: String): Boolean {
        if (appId.isBlank()) return false
        var nowFavorited = false
        context.storePrefsDataStore.edit { prefs ->
            val current = prefs[keyFavoriteAppIds] ?: emptySet()
            if (appId in current) {
                prefs[keyFavoriteAppIds] = current - appId
                nowFavorited = false
            } else {
                prefs[keyFavoriteAppIds] = current + appId
                nowFavorited = true
            }
        }
        return nowFavorited
    }

    suspend fun markFavoriteUpdateNotified(updateKey: String) {
        if (updateKey.isBlank()) return
        context.storePrefsDataStore.edit { prefs ->
            val current = prefs[keyNotifiedFavoriteUpdates] ?: emptySet()
            prefs[keyNotifiedFavoriteUpdates] = (current + updateKey).toList().takeLast(200).toSet()
        }
    }

    suspend fun setSelectedCategory(category: String) {
        context.storePrefsDataStore.edit { prefs ->
            prefs[keySelectedCategory] = category
        }
    }

    suspend fun setSelectedSort(sortOption: SortOption) {
        context.storePrefsDataStore.edit { prefs ->
            prefs[keySelectedSort] = sortOption.name
        }
    }

    suspend fun setAutoInstallEnabled(enabled: Boolean) {
        context.storePrefsDataStore.edit { prefs ->
            prefs[keyAutoInstallEnabled] = enabled
        }
    }

    suspend fun setDeleteApkAfterInstall(enabled: Boolean) {
        context.storePrefsDataStore.edit { prefs ->
            prefs[keyDeleteApkAfterInstall] = enabled
        }
    }

    suspend fun recordDownload(appId: String, versionName: String, versionCode: Long) {
        context.storePrefsDataStore.edit { prefs ->
            val currentMap = parseDownloadRecords(prefs[keyDownloadedVersionsJson].orEmpty()).toMutableMap()
            currentMap[appId] = LocalDownloadRecord(
                appId = appId,
                versionName = versionName,
                versionCode = versionCode,
                downloadedAtMillis = System.currentTimeMillis()
            )
            val root = JSONObject()
            currentMap.forEach { (id, rec) ->
                root.put(
                    id,
                    JSONObject().apply {
                        put("versionName", rec.versionName)
                        put("versionCode", rec.versionCode)
                        put("downloadedAtMillis", rec.downloadedAtMillis)
                    }
                )
            }
            prefs[keyDownloadedVersionsJson] = root.toString()
        }
    }

    suspend fun upsertDownloadHistoryItem(item: InAppDownloadItem) {
        context.storePrefsDataStore.edit { prefs ->
            val list = parseDownloadHistory(prefs[keyDownloadHistoryJson].orEmpty())
                .filterNot { it.id == item.id }
                .toMutableList()
            list.add(0, item)
            val trimmed = list.take(50)
            prefs[keyDownloadHistoryJson] = serializeDownloadHistory(trimmed)
        }
    }

    suspend fun removeDownloadHistoryItem(downloadId: String) {
        context.storePrefsDataStore.edit { prefs ->
            val list = parseDownloadHistory(prefs[keyDownloadHistoryJson].orEmpty())
                .filterNot { it.id == downloadId }
            prefs[keyDownloadHistoryJson] = serializeDownloadHistory(list)
        }
    }

    suspend fun clearCompletedHistory() {
        context.storePrefsDataStore.edit { prefs ->
            prefs[keyDownloadHistoryJson] = "[]"
        }
    }

    private fun serializeDownloadHistory(items: List<InAppDownloadItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("appId", item.appId)
                    put("packageName", item.packageName)
                    put("appName", item.appName)
                    // Avoid bloating DataStore with huge base64 strings if > 40KB; keep HTTPS icons
                    put("appIconUrl", if (item.appIconUrl.length <= 45_000) item.appIconUrl else "")
                    put("versionId", item.versionId)
                    put("versionName", item.versionName)
                    put("versionCode", item.versionCode)
                    put("fileName", item.fileName)
                    put("localFilePath", item.localFilePath)
                    put("savedToPublicDownloads", item.savedToPublicDownloads)
                    put("downloadedBytes", item.downloadedBytes)
                    put("totalBytes", item.totalBytes)
                    put("progress", item.progress.toDouble())
                    put("status", item.status.name)
                    put("errorMessage", item.errorMessage.orEmpty())
                    put("storageType", item.storageType)
                    put("sourceUrl", item.sourceUrl)
                    put("updatedAtMillis", item.updatedAtMillis)
                }
            )
        }
        return arr.toString()
    }

    private fun parseDownloadHistory(raw: String): List<InAppDownloadItem> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<InAppDownloadItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val statusName = obj.optString("status", DownloadStatus.COMPLETED.name)
                // Any interrupted DOWNLOADING entry from a previous process becomes CANCELLED
                val parsedStatus = DownloadStatus.entries.firstOrNull { it.name == statusName }
                    ?.let { if (it == DownloadStatus.DOWNLOADING) DownloadStatus.CANCELLED else it }
                    ?: DownloadStatus.COMPLETED
                result.add(
                    InAppDownloadItem(
                        id = obj.optString("id"),
                        appId = obj.optString("appId"),
                        packageName = obj.optString("packageName"),
                        appName = obj.optString("appName"),
                        appIconUrl = obj.optString("appIconUrl"),
                        versionId = obj.optString("versionId"),
                        versionName = obj.optString("versionName", "1.0.0"),
                        versionCode = obj.optLong("versionCode", 1L),
                        fileName = obj.optString("fileName"),
                        localFilePath = obj.optString("localFilePath"),
                        savedToPublicDownloads = obj.optBoolean("savedToPublicDownloads", false),
                        downloadedBytes = obj.optLong("downloadedBytes", 0L),
                        totalBytes = obj.optLong("totalBytes", 0L),
                        progress = obj.optDouble("progress", 0.0).toFloat(),
                        status = parsedStatus,
                        errorMessage = obj.optString("errorMessage").takeIf { it.isNotBlank() },
                        storageType = obj.optString("storageType", "url"),
                        sourceUrl = obj.optString("sourceUrl"),
                        updatedAtMillis = obj.optLong("updatedAtMillis", 0L)
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseDownloadRecords(raw: String): Map<String, LocalDownloadRecord> {
        if (raw.isBlank()) return emptyMap()
        return try {
            val root = JSONObject(raw)
            val map = mutableMapOf<String, LocalDownloadRecord>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val appId = keys.next()
                val obj = root.optJSONObject(appId) ?: continue
                map[appId] = LocalDownloadRecord(
                    appId = appId,
                    versionName = obj.optString("versionName", "1.0.0"),
                    versionCode = obj.optLong("versionCode", 1L),
                    downloadedAtMillis = obj.optLong("downloadedAtMillis", 0L)
                )
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }
}
