package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.example.BuildConfig
import com.example.config.StoreConfig
import com.example.service.AutoInstallAccessibilityService
import com.example.service.AutoInstallCoordinator
import java.io.File

data class InstalledAppInfo(
    val packageName: String,
    val versionName: String,
    val versionCode: Long
)

/**
 * Reliable Android PackageManager helper for detecting installed apps, checking updates,
 * launching apps, requesting uninstall, and launching the native APK PackageInstaller.
 */
object InstalledAppManager {

    fun getInstalledAppInfo(context: Context, packageName: String): InstalledAppInfo? {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return null

        if (pkg.equals(context.packageName, ignoreCase = true) ||
            pkg.equals(BuildConfig.APPLICATION_ID, ignoreCase = true)
        ) {
            return InstalledAppInfo(
                packageName = context.packageName,
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE.toLong()
            )
        }

        return runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(pkg, 0)
            }
            InstalledAppInfo(
                packageName = pkg,
                versionName = info.versionName.orEmpty(),
                versionCode = PackageInfoCompat.getLongVersionCode(info)
            )
        }.getOrNull()
    }

    fun resolvePackageNameFromApk(context: Context, localFilePath: String): String? {
        if (localFilePath.isBlank()) return null
        val file = File(localFilePath)
        if (!file.exists()) return null
        return runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
            }
            info?.packageName?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /**
     * Compares installed vs remote versions accurately without false positives from synthetic
     * GitHub monotonic versionCodes when versionName is already identical.
     */
    fun isUpdateAvailable(
        installedVersionName: String,
        installedVersionCode: Long,
        remoteVersionName: String,
        remoteVersionCode: Long
    ): Boolean {
        val cleanInstalled = installedVersionName.trim()
        val cleanRemote = remoteVersionName.trim()
        if (cleanInstalled.isNotBlank() && cleanRemote.isNotBlank()) {
            val semCmp = StoreConfig.compareSemanticVersions(cleanRemote, cleanInstalled)
            if (semCmp > 0) return true
            if (semCmp < 0) return false
            // Semantic versions are equal: avoid false positive when remoteVersionCode is derived from GitHub tag
            val derivedFromTag = GitHubRepoFetcher.deriveMonotonicVersionCode(cleanRemote)
            if (remoteVersionCode == derivedFromTag && installedVersionCode < 10_000L) {
                return false
            }
            return remoteVersionCode > installedVersionCode
        }
        return remoteVersionCode > installedVersionCode
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun openUnknownAppSourcesSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            runCatching {
                val fallback = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
                true
            }.getOrDefault(false)
        }
    }

    /**
     * Launches Android's native PackageInstaller directly for a downloaded APK file.
     * On Android 8+, checks canRequestPackageInstalls() first and directs the user to enable
     * "Install unknown apps" if not yet granted (preventing silent launch failures).
     */
    fun launchApkInstaller(
        context: Context,
        localFilePath: String,
        expectedPackageName: String = "",
        armAutoInstall: Boolean = false,
        onPermissionRequired: () -> Unit = {},
        onError: (String) -> Unit
    ): Boolean {
        val file = File(localFilePath)
        if (!file.exists()) {
            onError("ملف التثبيت غير موجود على الجهاز — يمكنك إعادة تنزيله.")
            return false
        }

        if (!canRequestPackageInstalls(context)) {
            openUnknownAppSourcesSettings(context)
            onPermissionRequired()
            return false
        }

        val resolvedPkg = expectedPackageName.ifBlank {
            resolvePackageNameFromApk(context, localFilePath).orEmpty()
        }
        if (resolvedPkg.isNotBlank()) {
            AutoInstallCoordinator.trackDownloadedApkForPackage(resolvedPkg, localFilePath)
        }

        return try {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )

            if (armAutoInstall && AutoInstallAccessibilityService.isServiceEnabled(context)) {
                AutoInstallCoordinator.armAutoInstallWindow()
            }

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                putExtra(Intent.EXTRA_RETURN_RESULT, false)
            }
            context.startActivity(installIntent)
            true
        } catch (e: Exception) {
            AutoInstallCoordinator.disarm()
            onError("تعذر فتح مثبّت التطبيقات: ${e.localizedMessage ?: ""}")
            false
        }
    }

    fun openInstalledApp(
        context: Context,
        packageName: String,
        onError: (String) -> Unit
    ): Boolean {
        val pkg = packageName.trim()
        if (pkg.isBlank()) {
            onError("تعذر تحديد معرّف التطبيق لفتحه.")
            return false
        }
        if (pkg.equals(context.packageName, ignoreCase = true)) {
            onError("التطبيق مفتوح حالياً.")
            return true
        }
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
        if (launchIntent == null) {
            onError("لا يمكن فتح هذا التطبيق مباشرة من الواجهة.")
            return false
        }
        return try {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            true
        } catch (e: Exception) {
            onError("تعذر فتح التطبيق: ${e.localizedMessage ?: ""}")
            false
        }
    }

    fun requestUninstallApp(
        context: Context,
        packageName: String,
        onError: (String) -> Unit
    ): Boolean {
        val pkg = packageName.trim()
        if (pkg.isBlank()) {
            onError("تعذر تحديد معرّف التطبيق لإلغاء تثبيته.")
            return false
        }
        return try {
            val uninstallIntent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(uninstallIntent)
            true
        } catch (e: Exception) {
            onError("تعذر فتح شاشة إلغاء التثبيت: ${e.localizedMessage ?: ""}")
            false
        }
    }
}
