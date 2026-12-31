package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.example.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Metadata extracted from the latest published GitHub Release.
 */
data class AppUpdateReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val changelog: String,
    val publishedAtIso: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val releasePageUrl: String
)

/**
 * UI state machine for checking in-app updates from GitHub Releases.
 */
sealed interface AppUpdateCheckState {
    data object Idle : AppUpdateCheckState
    data object Checking : AppUpdateCheckState
    data class UpToDate(
        val currentVersionName: String,
        val checkedAtMillis: Long
    ) : AppUpdateCheckState

    data class UpdateAvailable(
        val currentVersionName: String,
        val release: AppUpdateReleaseInfo,
        val checkedAtMillis: Long
    ) : AppUpdateCheckState

    data class Error(
        val message: String,
        val releasesPageUrl: String = AppUpdateManager.RELEASES_PAGE_URL,
        val checkedAtMillis: Long = System.currentTimeMillis()
    ) : AppUpdateCheckState
}

/**
 * Checks GitHub Releases for newer APK versions, caches results & preferences in SharedPreferences,
 * compares semantic versions numerically, and opens download/release links safely via ACTION_VIEW.
 */
object AppUpdateManager {

    const val GITHUB_OWNER = "MisterAli-iq"
    const val GITHUB_REPO = "MrAliStore"
    const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    const val RELEASES_PAGE_URL =
        "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases"

    private const val PREFS_NAME = "mr_ali_app_update_prefs"
    private const val KEY_AUTO_CHECK_ENABLED = "auto_check_enabled"
    private const val KEY_LAST_CHECKED_AT = "last_checked_at_millis"
    private const val KEY_LAST_SUCCESS_JSON = "last_success_release_json"
    private const val AUTO_CHECK_INTERVAL_MILLIS = 30L * 60L * 1000L // 30 minutes

    private val allowedHttpsHosts = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val _state = MutableStateFlow<AppUpdateCheckState>(AppUpdateCheckState.Idle)
    val state: StateFlow<AppUpdateCheckState> = _state.asStateFlow()

    private val _autoCheckEnabled = MutableStateFlow(true)
    val autoCheckEnabled: StateFlow<Boolean> = _autoCheckEnabled.asStateFlow()

    private val _lastCheckedAtMillis = MutableStateFlow(0L)
    val lastCheckedAtMillis: StateFlow<Long> = _lastCheckedAtMillis.asStateFlow()

    @Volatile
    private var initializedFromPrefs = false

    fun initialize(context: Context, currentVersionName: String = BuildConfig.VERSION_NAME) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _autoCheckEnabled.value = prefs.getBoolean(KEY_AUTO_CHECK_ENABLED, true)
        val lastChecked = prefs.getLong(KEY_LAST_CHECKED_AT, 0L)
        _lastCheckedAtMillis.value = lastChecked

        if (!initializedFromPrefs && _state.value is AppUpdateCheckState.Idle) {
            val cachedJson = prefs.getString(KEY_LAST_SUCCESS_JSON, null)
            if (!cachedJson.isNullOrBlank()) {
                val parsed = parseReleaseJson(cachedJson)
                if (parsed != null) {
                    _state.value = evaluateReleaseState(
                        currentVersionName = currentVersionName,
                        release = parsed,
                        checkedAtMillis = lastChecked
                    )
                }
            }
            initializedFromPrefs = true
        }
    }

    fun isAutoCheckEnabled(context: Context): Boolean {
        val enabled = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_CHECK_ENABLED, true)
        _autoCheckEnabled.value = enabled
        return enabled
    }

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_CHECK_ENABLED, enabled)
            .apply()
        _autoCheckEnabled.value = enabled
    }

    fun getLastCheckedAtMillis(context: Context): Long {
        val ts = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_CHECKED_AT, 0L)
        _lastCheckedAtMillis.value = ts
        return ts
    }

    fun getLastSuccessfulReleaseJson(context: Context): String? =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_SUCCESS_JSON, null)

    /**
     * Quiet background auto-check, throttled to at most once every 30 minutes.
     * Automatically skipped inside Robolectric / JVM unit test environments.
     */
    suspend fun checkSilentlyIfDue(
        context: Context,
        currentVersionName: String = BuildConfig.VERSION_NAME
    ) {
        if (isRunningInTestEnvironment()) return
        val appContext = context.applicationContext
        initialize(appContext, currentVersionName)
        if (!isAutoCheckEnabled(appContext)) return

        val now = System.currentTimeMillis()
        val lastChecked = getLastCheckedAtMillis(appContext)
        if (lastChecked > 0L && (now - lastChecked) < AUTO_CHECK_INTERVAL_MILLIS) return

        checkForUpdates(
            context = appContext,
            currentVersionName = currentVersionName,
            silent = true
        )
    }

    /**
     * Fetches the latest GitHub Release on Dispatchers.IO and updates [state].
     */
    suspend fun checkForUpdates(
        context: Context,
        currentVersionName: String = BuildConfig.VERSION_NAME,
        silent: Boolean = false
    ): AppUpdateCheckState {
        val appContext = context.applicationContext
        initialize(appContext, currentVersionName)

        if (_state.value is AppUpdateCheckState.Checking) {
            return _state.value
        }

        val previousState = _state.value
        if (!silent) {
            _state.value = AppUpdateCheckState.Checking
        }

        val result = withContext(Dispatchers.IO) {
            fetchLatestReleaseState(
                appContext = appContext,
                currentVersionName = currentVersionName
            )
        }

        val finalState = if (silent && result is AppUpdateCheckState.Error) {
            // Keep prior quiet state during background auto-checks so users are not disturbed offline
            previousState
        } else {
            result
        }
        _state.value = finalState
        return finalState
    }

    private fun fetchLatestReleaseState(
        appContext: Context,
        currentVersionName: String
    ): AppUpdateCheckState {
        val now = System.currentTimeMillis()
        val request = Request.Builder()
            .url(LATEST_RELEASE_API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "MrAliStore-Android/$currentVersionName")
            .get()
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                val code = response.code
                val body = response.body?.string().orEmpty()

                when {
                    code == 404 -> AppUpdateCheckState.Error(
                        message = "لا توجد إصدارات منشورة بعد، أو أن المستودع ما زال خاصاً (Private) على GitHub.",
                        releasesPageUrl = RELEASES_PAGE_URL,
                        checkedAtMillis = now
                    )

                    code == 403 -> AppUpdateCheckState.Error(
                        message = "تم الوصول مؤقتاً إلى حد الفحص من GitHub. يرجى المحاولة بعد قليل أو فتح صفحة الإصدارات.",
                        releasesPageUrl = RELEASES_PAGE_URL,
                        checkedAtMillis = now
                    )

                    !response.isSuccessful -> AppUpdateCheckState.Error(
                        message = "تعذر التحقق من التحديثات حالياً (رمز الاستجابة: $code).",
                        releasesPageUrl = RELEASES_PAGE_URL,
                        checkedAtMillis = now
                    )

                    body.isBlank() -> AppUpdateCheckState.Error(
                        message = "استجابة فارغة من خادم التحديثات. حاول مرة أخرى لاحقاً.",
                        releasesPageUrl = RELEASES_PAGE_URL,
                        checkedAtMillis = now
                    )

                    else -> {
                        val release = parseReleaseJson(body)
                        saveCheckSuccess(appContext, now, body)
                        if (release == null) {
                            AppUpdateCheckState.UpToDate(
                                currentVersionName = currentVersionName,
                                checkedAtMillis = now
                            )
                        } else {
                            evaluateReleaseState(
                                currentVersionName = currentVersionName,
                                release = release,
                                checkedAtMillis = now
                            )
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: UnknownHostException) {
            AppUpdateCheckState.Error(
                message = "لا يوجد اتصال بالإنترنت. تحقق من الشبكة ثم أعد المحاولة.",
                releasesPageUrl = RELEASES_PAGE_URL,
                checkedAtMillis = now
            )
        } catch (_: SocketTimeoutException) {
            AppUpdateCheckState.Error(
                message = "انتهت مهلة الاتصال بخادم التحديثات. تحقق من الإنترنت وحاول مجدداً.",
                releasesPageUrl = RELEASES_PAGE_URL,
                checkedAtMillis = now
            )
        } catch (_: IOException) {
            AppUpdateCheckState.Error(
                message = "حدث خطأ في الاتصال بالإنترنت أثناء فحص التحديثات.",
                releasesPageUrl = RELEASES_PAGE_URL,
                checkedAtMillis = now
            )
        } catch (_: Exception) {
            AppUpdateCheckState.Error(
                message = "تعذر قراءة بيانات الإصدار الأحدث حالياً.",
                releasesPageUrl = RELEASES_PAGE_URL,
                checkedAtMillis = now
            )
        }
    }

    private fun saveCheckSuccess(context: Context, checkedAtMillis: Long, rawJson: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_CHECKED_AT, checkedAtMillis)
            .putString(KEY_LAST_SUCCESS_JSON, rawJson)
            .apply()
        _lastCheckedAtMillis.value = checkedAtMillis
    }

    internal fun evaluateReleaseState(
        currentVersionName: String,
        release: AppUpdateReleaseInfo,
        checkedAtMillis: Long
    ): AppUpdateCheckState {
        return if (isRemoteVersionNewer(currentVersionName, release.versionName)) {
            AppUpdateCheckState.UpdateAvailable(
                currentVersionName = currentVersionName,
                release = release,
                checkedAtMillis = checkedAtMillis
            )
        } else {
            AppUpdateCheckState.UpToDate(
                currentVersionName = currentVersionName,
                checkedAtMillis = checkedAtMillis
            )
        }
    }

    /**
     * Parses a GitHub Release JSON payload.
     * Ignores draft releases and selects the first `.apk` asset with a validated `https://` URL.
     */
    internal fun parseReleaseJson(rawJson: String): AppUpdateReleaseInfo? {
        return try {
            val obj = JSONObject(rawJson)
            if (obj.optBoolean("draft", false)) return null

            val tagName = obj.optString("tag_name").trim()
            if (tagName.isBlank()) return null

            val cleanVersion = normalizeVersionString(tagName)
            val title = obj.optString("name").trim().ifBlank { "الإصدار $cleanVersion" }
            val changelog = obj.optString("body").trim()
            val publishedAt = obj.optString("published_at").trim()
            val rawHtmlUrl = obj.optString("html_url").trim()
            val releasePageUrl = if (isAllowedGitHubHttpsUrl(rawHtmlUrl)) rawHtmlUrl else RELEASES_PAGE_URL

            var apkUrl = ""
            var apkName = ""
            var apkSize = 0L

            val assets = obj.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name").trim()
                    val downloadUrl = asset.optString("browser_download_url").trim()
                    if (name.lowercase(Locale.US).endsWith(".apk") &&
                        isAllowedGitHubHttpsUrl(downloadUrl)
                    ) {
                        apkUrl = downloadUrl
                        apkName = name
                        apkSize = asset.optLong("size", 0L).coerceAtLeast(0L)
                        break
                    }
                }
            }

            AppUpdateReleaseInfo(
                tagName = tagName,
                versionName = cleanVersion,
                title = title,
                changelog = changelog,
                publishedAtIso = publishedAt,
                apkDownloadUrl = apkUrl,
                apkFileName = apkName,
                apkSizeBytes = apkSize,
                releasePageUrl = releasePageUrl
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Strips leading `v`/`V` and compares semantic version parts numerically (e.g., 1.10 > 1.2).
     * Returns positive if [remote] > [current], negative if [remote] < [current], 0 if equal.
     */
    fun compareSemanticVersions(remote: String, current: String): Int {
        val remoteParts = extractNumericVersionParts(remote)
        val currentParts = extractNumericVersionParts(current)
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r.compareTo(c)
        }
        return 0
    }

    fun isRemoteVersionNewer(currentVersion: String, remoteVersion: String): Boolean =
        compareSemanticVersions(remote = remoteVersion, current = currentVersion) > 0

    fun normalizeVersionString(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("v", ignoreCase = true)) {
            trimmed.substring(1).trim()
        } else {
            trimmed
        }
    }

    private fun extractNumericVersionParts(raw: String): List<Int> {
        val stripped = normalizeVersionString(raw)
            .substringBefore('-')
            .substringBefore('+')
            .trim()
        if (stripped.isBlank()) return listOf(0)
        return stripped.split('.').map { segment ->
            segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    internal fun isAllowedGitHubHttpsUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        return host in allowedHttpsHosts || host.endsWith(".githubusercontent.com")
    }

    /**
     * Opens an APK download URL or GitHub Releases page safely using ACTION_VIEW without
     * requiring REQUEST_INSTALL_PACKAGES.
     */
    fun openExternalUrlSafely(context: Context, rawUrl: String): Boolean {
        val targetUrl = if (isAllowedGitHubHttpsUrl(rawUrl)) rawUrl.trim() else RELEASES_PAGE_URL
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun formatApkSize(bytes: Long): String {
        if (bytes <= 0L) return "غير محدد"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return when {
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$bytes B"
        }
    }

    fun formatRelativeLastCheckAr(
        checkedAtMillis: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        if (checkedAtMillis <= 0L) return "لم يتم الفحص بعد"
        val diffMillis = (nowMillis - checkedAtMillis).coerceAtLeast(0L)
        val minutes = diffMillis / (60L * 1000L)
        val hours = minutes / 60L
        val days = hours / 24L
        return when {
            minutes < 1L -> "الآن"
            minutes == 1L -> "منذ دقيقة واحدة"
            minutes == 2L -> "منذ دقيقتين"
            minutes in 3L..10L -> "منذ $minutes دقائق"
            minutes < 60L -> "منذ $minutes دقيقة"
            hours == 1L -> "منذ ساعة واحدة"
            hours == 2L -> "منذ ساعتين"
            hours in 3L..10L -> "منذ $hours ساعات"
            hours < 24L -> "منذ $hours ساعة"
            days == 1L -> "منذ يوم واحد"
            days == 2L -> "منذ يومين"
            days in 3L..10L -> "منذ $days أيام"
            else -> "منذ $days يوم"
        }
    }

    private fun isRunningInTestEnvironment(): Boolean {
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return true
        if (System.getProperty("robolectric.offline") != null) return true
        return runCatching {
            Class.forName("org.robolectric.Robolectric")
            true
        }.getOrDefault(false)
    }

    internal fun resetStateForTests() {
        initializedFromPrefs = false
        _state.value = AppUpdateCheckState.Idle
        _autoCheckEnabled.value = true
        _lastCheckedAtMillis.value = 0L
    }
}
