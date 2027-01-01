package com.example.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import com.example.config.StoreConfig

/**
 * Checks whether favorited apps that are installed on this device have a newer version available
 * (using zero-permission local download records + safe getPackageInfo lookup) and posts a system
 * notification tapping directly into the app's detail page.
 */
object FavoriteUpdateNotifier {

    private const val CHANNEL_ID = "favorite_app_updates"
    private const val CHANNEL_NAME = "تحديثات التطبيقات المفضلة"
    private const val CHANNEL_DESC = "إشعارات فورية عند توفر تحديث جديد لتطبيق مثبّت ضمن المفضلة"

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Determines if the user has this app installed on their device and an update is available.
     * Checks both Android's PackageManager (for visible/self packages) and the store's local download record.
     */
    fun isInstalledAndHasUpdate(
        context: Context,
        app: StoreApp,
        localRecord: LocalDownloadRecord?
    ): Boolean {
        // 1. Check self-app directly
        if (app.storeSelfApp || app.packageName.equals(BuildConfig.APPLICATION_ID, ignoreCase = true)) {
            return app.latestVersionCode > BuildConfig.VERSION_CODE.toLong() ||
                StoreConfig.compareSemanticVersions(app.latestVersionName, BuildConfig.VERSION_NAME) > 0
        }

        // 2. Check installed package directly if packageName is known & visible
        if (app.packageName.isNotBlank()) {
            val installedInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getPackageInfo(
                        app.packageName,
                        PackageManager.PackageInfoFlags.of(0L)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageInfo(app.packageName, 0)
                }
            }.getOrNull()

            if (installedInfo != null) {
                val installedCode = PackageInfoCompat.getLongVersionCode(installedInfo)
                val installedVerName = installedInfo.versionName.orEmpty()
                return app.latestVersionCode > installedCode ||
                    (installedVerName.isNotBlank() &&
                        StoreConfig.compareSemanticVersions(app.latestVersionName, installedVerName) > 0)
            }
        }

        // 3. Fallback to verified store download/install history on this device
        if (localRecord != null) {
            return app.latestVersionCode > localRecord.versionCode ||
                StoreConfig.compareSemanticVersions(app.latestVersionName, localRecord.versionName) > 0
        }

        return false
    }

    fun updateNotificationKey(app: StoreApp): String =
        "${app.id}_${app.latestVersionCode}_${app.latestVersionName}"

    fun postFavoriteUpdateNotification(context: Context, app: StoreApp): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannel(context)

        val deepLinkIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(StoreConfig.appDeepLinkUrl(app.id)),
            context,
            MainActivity::class.java
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            app.id.hashCode(),
            deepLinkIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_update)
            .setContentTitle("تحديث جديد لتطبيق ${app.name}")
            .setContentText("الإصدار ${app.latestVersionName} متوفر الآن في متجر مستر علي — اضغط للتحديث")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "يتوفر إصدار جديد (${app.latestVersionName}) من تطبيقك المفضّل «${app.name}». اضغط لفتح صفحة التطبيق وتحديثه مباشرة."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(app.id.hashCode(), notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = CHANNEL_DESC
                }
                manager.createNotificationChannel(channel)
            }
        }
    }
}
