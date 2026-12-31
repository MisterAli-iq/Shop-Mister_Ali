package com.example.config

import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

object StoreConfig {
    const val STORE_NAME_AR = "متجر مستر علي"
    const val STORE_FOOTER_SIGNATURE = "✪Mister Ali"
    const val STORE_WEB_URL = "https://ais-pre-gsdotfbizwx7fxjkjakxcz-526712232567.europe-west1.run.app"
    const val STORE_DEEP_LINK_SCHEME = "mralistore"
    const val FIREBASE_PROJECT_ID = "gen-lang-client-0209225700"

    const val CHUNK_RAW_BYTES = 450 * 1024

    val CATEGORIES = listOf(
        "الكل",
        "أدوات",
        "إنتاجية",
        "ألعاب",
        "وسائط",
        "تعليم",
        "تواصل",
        "تخصيص",
        "أعمال",
        "أخرى"
    )

    fun appDirectWebUrl(appId: String): String = "$STORE_WEB_URL/app/$appId"

    fun appDeepLinkUrl(appId: String): String = "$STORE_DEEP_LINK_SCHEME://app/$appId"

    fun appUpdateCheckUrl(databaseId: String, appId: String): String =
        "https://firestore.googleapis.com/v1/projects/$FIREBASE_PROJECT_ID/databases/$databaseId/documents/apps/$appId"

    fun compareSemanticVersions(v1: String, v2: String): Int {
        val parts1 = v1.trim().removePrefix("v").removePrefix("V")
            .split(".", "-", "_")
            .mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        val parts2 = v2.trim().removePrefix("v").removePrefix("V")
            .split(".", "-", "_")
            .mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        val maxLen = maxOf(parts1.size, parts2.size)
        for (i in 0 until maxLen) {
            val a = parts1.getOrElse(i) { 0 }
            val b = parts2.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return v1.trim().compareTo(v2.trim(), ignoreCase = true)
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "غير محدد"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatArabicDate(timestamp: Timestamp?): String {
        val date = timestamp?.toDate() ?: return "الآن"
        val formatter = SimpleDateFormat("yyyy/MM/dd", Locale.US)
        return formatter.format(date)
    }

    fun formatDownloadCount(count: Long): String = when {
        count >= 1_000_000 -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
        count >= 1_000 -> String.format(Locale.US, "%.1fK", count / 1_000.0)
        else -> count.toString()
    }
}
