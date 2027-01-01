package com.example.service

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.IntentCompat
import com.example.data.InstalledAppManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

private const val INSTALLER_TAG = "InAppPackageInstaller"

sealed interface InAppInstallEvent {
    data class Succeeded(
        val appId: String,
        val downloadId: String,
        val appName: String,
        val packageName: String,
        val localFilePath: String
    ) : InAppInstallEvent

    data class Failed(
        val appId: String,
        val downloadId: String,
        val appName: String,
        val message: String,
        val isUserCancelled: Boolean = false
    ) : InAppInstallEvent
}

/**
 * Native Android PackageInstaller.Session engine so Mr. Ali Store installs and updates apps
 * directly inside the store instead of delegating to an external OEM package installer app.
 *
 * - On Android 12+ (API 31+), sets USER_ACTION_NOT_REQUIRED so updates to apps installed by
 *   Mr. Ali Store complete silently without any confirmation dialog.
 * - For first-time installs requiring system confirmation (STATUS_PENDING_USER_ACTION), launches
 *   the compact system dialog directly and—when auto-install is enabled—arms
 *   [AutoInstallAccessibilityService] to confirm installation automatically.
 */
object InAppPackageInstaller {

    internal const val EXTRA_APP_ID = "com.example.extra.APP_ID"
    internal const val EXTRA_DOWNLOAD_ID = "com.example.extra.DOWNLOAD_ID"
    internal const val EXTRA_APP_NAME = "com.example.extra.APP_NAME"
    internal const val EXTRA_TARGET_PACKAGE = "com.example.extra.TARGET_PACKAGE"
    internal const val EXTRA_APK_PATH = "com.example.extra.APK_PATH"
    internal const val EXTRA_ARM_AUTO_INSTALL = "com.example.extra.ARM_AUTO_INSTALL"

    private val _events = MutableSharedFlow<InAppInstallEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<InAppInstallEvent> = _events.asSharedFlow()

    private val _installingAppIds = MutableStateFlow<Set<String>>(emptySet())
    val installingAppIds: StateFlow<Set<String>> = _installingAppIds.asStateFlow()

    private val _installingDownloadIds = MutableStateFlow<Set<String>>(emptySet())
    val installingDownloadIds: StateFlow<Set<String>> = _installingDownloadIds.asStateFlow()

    suspend fun installApk(
        context: Context,
        localFilePath: String,
        appId: String = "",
        downloadId: String = "",
        appName: String = "",
        expectedPackageName: String = "",
        armAutoInstall: Boolean = false,
        onPermissionRequired: () -> Unit = {},
        onError: (String) -> Unit = {}
    ): Boolean {
        val appContext = context.applicationContext
        val file = File(localFilePath)
        if (!file.exists() || file.length() <= 0L) {
            onError("ملف التثبيت غير موجود على الجهاز — يمكنك إعادة تنزيله.")
            return false
        }

        if (!InstalledAppManager.canRequestPackageInstalls(appContext)) {
            InstalledAppManager.openUnknownAppSourcesSettings(appContext)
            onPermissionRequired()
            return false
        }

        val resolvedPkg = expectedPackageName.trim().ifBlank {
            withContext(Dispatchers.IO) {
                InstalledAppManager.resolvePackageNameFromApk(appContext, localFilePath).orEmpty()
            }
        }
        if (resolvedPkg.isNotBlank()) {
            AutoInstallCoordinator.trackDownloadedApkForPackage(resolvedPkg, localFilePath)
        }

        markInstalling(appId = appId, downloadId = downloadId, active = true)

        return withContext(Dispatchers.IO) {
            var session: PackageInstaller.Session? = null
            var sessionId = -1
            val packageInstaller = appContext.packageManager.packageInstaller
            try {
                val params = PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL
                ).apply {
                    setSize(file.length())
                    if (resolvedPkg.isNotBlank()) {
                        setAppPackageName(resolvedPkg)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        setInstallReason(PackageManager.INSTALL_REASON_USER)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        setRequestUpdateOwnership(true)
                    }
                }

                sessionId = packageInstaller.createSession(params)
                session = packageInstaller.openSession(sessionId)

                FileInputStream(file).use { input ->
                    session.openWrite("base.apk", 0L, file.length()).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } >= 0) {
                            if (read > 0) {
                                output.write(buffer, 0, read)
                            }
                        }
                        session.fsync(output)
                    }
                }

                val callbackIntent = Intent(appContext, PackageInstallResultReceiver::class.java).apply {
                    putExtra(EXTRA_APP_ID, appId)
                    putExtra(EXTRA_DOWNLOAD_ID, downloadId)
                    putExtra(EXTRA_APP_NAME, appName)
                    putExtra(EXTRA_TARGET_PACKAGE, resolvedPkg)
                    putExtra(EXTRA_APK_PATH, localFilePath)
                    putExtra(EXTRA_ARM_AUTO_INSTALL, armAutoInstall)
                }

                val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    appContext,
                    sessionId,
                    callbackIntent,
                    piFlags
                )

                if (armAutoInstall) {
                    AutoInstallCoordinator.armAutoInstallWindow(expectedPackageName = resolvedPkg)
                }

                session.commit(pendingIntent.intentSender)
                session.close()
                session = null
                true
            } catch (e: Exception) {
                Log.w(INSTALLER_TAG, "PackageInstaller session failed", e)
                runCatching { session?.abandon() }
                runCatching { session?.close() }
                if (sessionId >= 0) {
                    runCatching { packageInstaller.abandonSession(sessionId) }
                }
                markInstalling(appId = appId, downloadId = downloadId, active = false)
                AutoInstallCoordinator.disarm()
                withContext(Dispatchers.Main) {
                    onError("تعذر بدء التثبيت داخل المتجر: ${e.localizedMessage ?: ""}")
                }
                false
            }
        }
    }

    internal fun markInstalling(appId: String, downloadId: String, active: Boolean) {
        if (appId.isNotBlank()) {
            _installingAppIds.update { if (active) it + appId else it - appId }
        }
        if (downloadId.isNotBlank()) {
            _installingDownloadIds.update { if (active) it + downloadId else it - downloadId }
        }
    }

    internal fun emitEvent(event: InAppInstallEvent) {
        _events.tryEmit(event)
    }
}

class PackageInstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        val appId = intent.getStringExtra(InAppPackageInstaller.EXTRA_APP_ID).orEmpty()
        val downloadId = intent.getStringExtra(InAppPackageInstaller.EXTRA_DOWNLOAD_ID).orEmpty()
        val appName = intent.getStringExtra(InAppPackageInstaller.EXTRA_APP_NAME).orEmpty()
        val targetPkg = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME)
            ?.takeIf { it.isNotBlank() }
            ?: intent.getStringExtra(InAppPackageInstaller.EXTRA_TARGET_PACKAGE).orEmpty()
        val apkPath = intent.getStringExtra(InAppPackageInstaller.EXTRA_APK_PATH).orEmpty()
        val armAutoInstall = intent.getBooleanExtra(InAppPackageInstaller.EXTRA_ARM_AUTO_INSTALL, false)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = IntentCompat.getParcelableExtra(
                    intent,
                    Intent.EXTRA_INTENT,
                    Intent::class.java
                )
                if (confirmIntent != null) {
                    if (armAutoInstall) {
                        AutoInstallCoordinator.armAutoInstallWindow(expectedPackageName = targetPkg)
                    }
                    try {
                        confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(confirmIntent)
                        if (armAutoInstall) {
                            AutoInstallAccessibilityService.triggerScanNow()
                        }
                    } catch (e: Exception) {
                        Log.w(INSTALLER_TAG, "Failed to launch PackageInstaller confirmation dialog", e)
                        InAppPackageInstaller.markInstalling(appId, downloadId, active = false)
                        AutoInstallCoordinator.disarm()
                        InAppPackageInstaller.emitEvent(
                            InAppInstallEvent.Failed(
                                appId = appId,
                                downloadId = downloadId,
                                appName = appName,
                                message = "تعذر فتح نافذة تأكيد التثبيت: ${e.localizedMessage ?: ""}"
                            )
                        )
                    }
                } else {
                    InAppPackageInstaller.markInstalling(appId, downloadId, active = false)
                    AutoInstallCoordinator.disarm()
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                InAppPackageInstaller.markInstalling(appId, downloadId, active = false)
                AutoInstallCoordinator.disarm()
                InAppPackageInstaller.emitEvent(
                    InAppInstallEvent.Succeeded(
                        appId = appId,
                        downloadId = downloadId,
                        appName = appName,
                        packageName = targetPkg,
                        localFilePath = apkPath
                    )
                )
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                InAppPackageInstaller.markInstalling(appId, downloadId, active = false)
                AutoInstallCoordinator.disarm()
                InAppPackageInstaller.emitEvent(
                    InAppInstallEvent.Failed(
                        appId = appId,
                        downloadId = downloadId,
                        appName = appName,
                        message = "تم إلغاء تثبيت ${appName.ifBlank { "التطبيق" }}",
                        isUserCancelled = true
                    )
                )
            }

            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                InAppPackageInstaller.markInstalling(appId, downloadId, active = false)
                AutoInstallCoordinator.disarm()
                InAppPackageInstaller.emitEvent(
                    InAppInstallEvent.Failed(
                        appId = appId,
                        downloadId = downloadId,
                        appName = appName,
                        message = "تعذر التثبيت بسبب تعارض بالتوقيع مع نسخة مثبتة — قم بإلغاء تثبيت النسخة السابقة أولاً"
                    )
                )
            }

            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                InAppPackageInstaller.markInstalling(appId, downloadId, active = false)
                AutoInstallCoordinator.disarm()
                InAppPackageInstaller.emitEvent(
                    InAppInstallEvent.Failed(
                        appId = appId,
                        downloadId = downloadId,
                        appName = appName,
                        message = "مساحة التخزين غير كافية لتثبيت التطبيق"
                    )
                )
            }

            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                InAppPackageInstaller.markInstalling(appId, downloadId, active = false)
                AutoInstallCoordinator.disarm()
                InAppPackageInstaller.emitEvent(
                    InAppInstallEvent.Failed(
                        appId = appId,
                        downloadId = downloadId,
                        appName = appName,
                        message = "هذا الإصدار غير متوافق مع جهازك"
                    )
                )
            }

            PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                InAppPackageInstaller.markInstalling(appId, downloadId, active = false)
                AutoInstallCoordinator.disarm()
                InAppPackageInstaller.emitEvent(
                    InAppInstallEvent.Failed(
                        appId = appId,
                        downloadId = downloadId,
                        appName = appName,
                        message = "تم حظر التثبيت من قبل إعدادات الأمان في الجهاز"
                    )
                )
            }

            PackageInstaller.STATUS_FAILURE_INVALID -> {
                InAppPackageInstaller.markInstalling(appId, downloadId, active = false)
                AutoInstallCoordinator.disarm()
                InAppPackageInstaller.emitEvent(
                    InAppInstallEvent.Failed(
                        appId = appId,
                        downloadId = downloadId,
                        appName = appName,
                        message = "ملف APK غير صالح أو تالف — جرّب إعادة تنزيله"
                    )
                )
            }

            else -> {
                InAppPackageInstaller.markInstalling(appId, downloadId, active = false)
                AutoInstallCoordinator.disarm()
                val details = statusMessage.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                InAppPackageInstaller.emitEvent(
                    InAppInstallEvent.Failed(
                        appId = appId,
                        downloadId = downloadId,
                        appName = appName,
                        message = "تعذر إكمال التثبيت$details"
                    )
                )
            }
        }
    }
}
