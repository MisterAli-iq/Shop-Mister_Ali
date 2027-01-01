package com.example.data

import android.net.Uri
import com.example.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

data class GitHubRepoRef(
    val owner: String,
    val repo: String
) {
    val canonicalUrl: String get() = "https://github.com/$owner/$repo"
    val fullName: String get() = "$owner/$repo"
}

data class GitHubRepoAppInfo(
    val repoRef: GitHubRepoRef,
    val appName: String,
    val description: String,
    val packageName: String,
    val iconUrl: String,
    val versionName: String,
    val versionCode: Long,
    val releaseTitle: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val releasePageUrl: String
)

/**
 * Parses GitHub repository links and fetches complete Android app metadata, icon,
 * and latest GitHub Release APK info for publishing and live automatic updates.
 */
object GitHubRepoFetcher {

    private val validSegmentRegex = Regex("^[a-zA-Z0-9._\\-]{1,100}$")
    private val appNameXmlRegex = Regex("<string\\s+name=[\"']app_name[\"'][^>]*>([^<]+)</string>")
    private val appIdGradleRegex = Regex("applicationId\\s*[= ]\\s*[\"']([a-zA-Z0-9._]+)[\"']")
    private val versionCodeGradleRegex = Regex("versionCode\\s*[= ]\\s*(\\d+)")

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val fastProbeClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Parses inputs like:
     * - https://github.com/MisterAli-iq/MrAliStore
     * - https://github.com/MisterAli-iq/MrAliStore/releases/latest
     * - https://github.com/MisterAli-iq/MrAliStore/releases/download/v1.0/app.apk
     * - github.com/MisterAli-iq/MrAliStore.git
     * - MisterAli-iq/MrAliStore
     */
    fun parseGitHubRepo(rawInput: String): GitHubRepoRef? {
        val cleaned = rawInput
            .replace(Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]"), "")
            .trim()
        if (cleaned.isBlank()) return null

        val normalized = when {
            cleaned.startsWith("https://", ignoreCase = true) -> cleaned
            cleaned.startsWith("http://", ignoreCase = true) -> "https://${cleaned.removePrefix("http://")}"
            cleaned.startsWith("github.com/", ignoreCase = true) -> "https://$cleaned"
            cleaned.startsWith("www.github.com/", ignoreCase = true) -> "https://$cleaned"
            !cleaned.contains("://") && cleaned.count { it == '/' } >= 1 && !cleaned.contains(' ') -> {
                "https://github.com/$cleaned"
            }
            else -> return null
        }

        val uri = runCatching { Uri.parse(normalized) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.US) ?: return null
        if (host != "github.com" && host != "www.github.com" && host != "api.github.com") {
            return null
        }

        val segments = uri.pathSegments.orEmpty()
        val (ownerRaw, repoRaw) = if (host == "api.github.com") {
            if (segments.size < 3 || !segments[0].equals("repos", ignoreCase = true)) return null
            segments[1] to segments[2]
        } else {
            if (segments.size < 2) return null
            segments[0] to segments[1]
        }

        val owner = ownerRaw.trim()
        val repo = repoRaw.trim().removeSuffix(".git")
        if (owner.isBlank() || repo.isBlank()) return null
        if (owner == "." || owner == ".." || repo == "." || repo == "..") return null
        if (!validSegmentRegex.matches(owner) || !validSegmentRegex.matches(repo)) return null

        return GitHubRepoRef(owner = owner, repo = repo)
    }

    /**
     * Fetches repository metadata, Android app name/icon/packageName (when present in repo),
     * and the latest non-draft GitHub Release APK asset.
     */
    suspend fun fetchRepositoryAppInfo(rawRepoInput: String): Result<GitHubRepoAppInfo> =
        withContext(Dispatchers.IO) {
            val repoRef = parseGitHubRepo(rawRepoInput)
                ?: return@withContext Result.failure(
                    IllegalArgumentException("يرجى إدخال رابط مستودع GitHub صحيح (مثال: https://github.com/user/repo).")
                )

            try {
                // 1. Fetch repository overview
                val repoJson = getGitHubApiJson("https://api.github.com/repos/${repoRef.owner}/${repoRef.repo}")
                    .getOrElse { return@withContext Result.failure(it) }

                val repoObj = JSONObject(repoJson)
                val repoName = repoObj.optString("name").trim().ifBlank { repoRef.repo }
                val repoDescription = repoObj.optString("description").trim()
                val defaultBranch = repoObj.optString("default_branch").trim().ifBlank { "main" }
                val ownerAvatarUrl = repoObj.optJSONObject("owner")?.optString("avatar_url").orEmpty().trim()

                // 2. Fetch latest published release (with fallback to releases list)
                val releaseInfo = fetchLatestReleaseInternal(repoRef)
                    .getOrElse { return@withContext Result.failure(it) }

                if (releaseInfo.apkDownloadUrl.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "تم العثور على الإصدار (${releaseInfo.tagName}) في المستودع، لكنه لا يحتوي على ملف APK مرفق بعد."
                        )
                    )
                }

                // 3. Opportunistically inspect Android project files in the repo for app name, packageName & icon
                val stringsXml = fetchRawTextOptional(
                    repoRef,
                    defaultBranch,
                    "app/src/main/res/values/strings.xml"
                )
                val extractedAppName = stringsXml?.let { xml ->
                    appNameXmlRegex.find(xml)?.groupValues?.getOrNull(1)?.trim()
                }.orEmpty()

                val gradleText = fetchRawTextOptional(repoRef, defaultBranch, "app/build.gradle.kts")
                    ?: fetchRawTextOptional(repoRef, defaultBranch, "app/build.gradle")
                val extractedPkg = gradleText?.let { text ->
                    appIdGradleRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
                }.orEmpty()
                val extractedGradleVerCode = gradleText?.let { text ->
                    versionCodeGradleRegex.find(text)?.groupValues?.getOrNull(1)?.toLongOrNull()
                }

                val iconCandidates = listOf(
                    "app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
                    "app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
                    "app/src/main/res/mipmap-xhdpi/ic_launcher.png",
                    "app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png",
                    "app/src/main/res/drawable/ic_store_icon_clean.png"
                )
                val resolvedIconUrl = iconCandidates.firstNotNullOfOrNull { path ->
                    val rawUrl = "https://raw.githubusercontent.com/${repoRef.owner}/${repoRef.repo}/$defaultBranch/$path"
                    if (urlExistsFast(rawUrl)) rawUrl else null
                } ?: ownerAvatarUrl

                val finalName = when {
                    extractedAppName.isNotBlank() && !extractedAppName.equals("My Application", ignoreCase = true) -> extractedAppName
                    releaseInfo.title.isNotBlank() -> releaseInfo.title
                        .replace(Regex("\\s*v?\\d+(\\.\\d+)+.*$", RegexOption.IGNORE_CASE), "")
                        .trim()
                        .ifBlank { repoName }
                    else -> repoName
                }

                val finalDescription = buildString {
                    if (repoDescription.isNotBlank()) {
                        append(repoDescription)
                    }
                    if (releaseInfo.changelog.isNotBlank()) {
                        if (isNotEmpty()) append("\n\n")
                        append(releaseInfo.changelog)
                    }
                }.trim().ifBlank { "تطبيق $finalName من مستودع ${repoRef.fullName}." }

                val derivedCode = deriveMonotonicVersionCode(releaseInfo.versionName)
                val finalVersionCode = maxOf(extractedGradleVerCode ?: 1L, derivedCode)

                Result.success(
                    GitHubRepoAppInfo(
                        repoRef = repoRef,
                        appName = finalName.take(100),
                        description = finalDescription.take(6000),
                        packageName = extractedPkg.take(160),
                        iconUrl = resolvedIconUrl,
                        versionName = releaseInfo.versionName.ifBlank { "1.0" },
                        versionCode = finalVersionCode,
                        releaseTitle = releaseInfo.title,
                        releaseNotes = releaseInfo.changelog.ifBlank { "الإصدار ${releaseInfo.versionName}" },
                        apkDownloadUrl = releaseInfo.apkDownloadUrl,
                        apkFileName = releaseInfo.apkFileName.ifBlank { "${repoRef.repo}-v${releaseInfo.versionName}.apk" },
                        apkSizeBytes = releaseInfo.apkSizeBytes,
                        releasePageUrl = releaseInfo.releasePageUrl
                    )
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: IOException) {
                Result.failure(IllegalStateException("تعذر الاتصال بـ GitHub. تحقق من الإنترنت وحاول مجدداً."))
            } catch (e: Exception) {
                Result.failure(IllegalStateException(e.localizedMessage ?: "تعذر جلب بيانات المستودع."))
            }
        }

    /**
     * Lightweight release-only check used for automatic live updates of repo-linked apps in the store.
     */
    suspend fun fetchLatestReleaseForRepo(rawRepoInput: String): Result<AppUpdateReleaseInfo> =
        withContext(Dispatchers.IO) {
            val repoRef = parseGitHubRepo(rawRepoInput)
                ?: return@withContext Result.failure(IllegalArgumentException("رابط مستودع غير صالح."))
            try {
                fetchLatestReleaseInternal(repoRef)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun fetchLatestReleaseInternal(repoRef: GitHubRepoRef): Result<AppUpdateReleaseInfo> {
        val latestUrl = "https://api.github.com/repos/${repoRef.owner}/${repoRef.repo}/releases/latest"
        val latestRes = getGitHubApiJson(latestUrl)
        if (latestRes.isSuccess) {
            val parsed = AppUpdateManager.parseReleaseJson(latestRes.getOrThrow())
            if (parsed != null) return Result.success(parsed)
        }

        // Fallback to releases list (covers prereleases or non-latest tagged releases)
        val listUrl = "https://api.github.com/repos/${repoRef.owner}/${repoRef.repo}/releases?per_page=5"
        val listRes = getGitHubApiJson(listUrl)
        if (listRes.isSuccess) {
            val arr = runCatching { JSONArray(listRes.getOrThrow()) }.getOrNull()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val parsed = AppUpdateManager.parseReleaseJson(item.toString())
                    if (parsed != null && parsed.apkDownloadUrl.isNotBlank()) {
                        return Result.success(parsed)
                    }
                }
            }
        }

        val err = latestRes.exceptionOrNull()
            ?: IllegalStateException("لا توجد إصدارات APK منشورة في هذا المستودع بعد.")
        return Result.failure(err)
    }

    private fun getGitHubApiJson(url: String): Result<String> {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "MrAliStore-Android/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        return client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            when {
                resp.isSuccessful -> Result.success(body)
                resp.code == 404 -> Result.failure(
                    IllegalStateException("لم يتم العثور على المستودع أو لا توجد إصدارات منشورة (تأكد أن المستودع عام Public).")
                )
                resp.code == 403 -> Result.failure(
                    IllegalStateException("تم الوصول مؤقتاً إلى حد الطلبات من GitHub. جرّب بعد قليل.")
                )
                else -> Result.failure(
                    IllegalStateException("تعذر قراءة بيانات المستودع من GitHub (رمز ${resp.code}).")
                )
            }
        }
    }

    private fun fetchRawTextOptional(repoRef: GitHubRepoRef, branch: String, path: String): String? {
        val url = "https://raw.githubusercontent.com/${repoRef.owner}/${repoRef.repo}/$branch/$path"
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "MrAliStore-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()
            fastProbeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null
                else resp.body?.string()?.take(24_000)
            }
        }.getOrNull()
    }

    private fun urlExistsFast(url: String): Boolean = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "MrAliStore-Android/${BuildConfig.VERSION_NAME}")
            .head()
            .build()
        fastProbeClient.newCall(req).execute().use { resp -> resp.isSuccessful }
    }.getOrDefault(false)

    fun deriveMonotonicVersionCode(versionName: String): Long {
        val clean = AppUpdateManager.normalizeVersionString(versionName)
            .substringBefore('-')
            .substringBefore('+')
        val parts = clean.split('.').map { seg ->
            seg.takeWhile { it.isDigit() }.toLongOrNull() ?: 0L
        }
        val major = parts.getOrElse(0) { 1L }.coerceIn(0L, 999L)
        val minor = parts.getOrElse(1) { 0L }.coerceIn(0L, 99L)
        val patch = parts.getOrElse(2) { 0L }.coerceIn(0L, 99L)
        val combined = major * 10000L + minor * 100L + patch
        return combined.coerceAtLeast(1L)
    }
}
