package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates opt-in auto-install sessions and post-install APK cleanup safely.
 * The AccessibilityService ONLY performs clicks when an explicit armed window is active
 * (triggered directly by Mr. Ali Store's InAppPackageInstaller) and expires after 45s.
 */
object AutoInstallCoordinator {

    private const val ARMED_WINDOW_MS = 45_000L

    @Volatile
    private var armedUntilElapsedMs: Long = 0L

    @Volatile
    private var lastClickElapsedMs: Long = 0L

    @Volatile
    private var hasClickedInstallInSession: Boolean = false

    @Volatile
    private var activePackageName: String = ""

    private val pendingApkPathsByPackage = ConcurrentHashMap<String, MutableSet<String>>()

    fun armAutoInstallWindow(
        durationMs: Long = ARMED_WINDOW_MS,
        expectedPackageName: String = ""
    ) {
        armedUntilElapsedMs = SystemClock.elapsedRealtime() + durationMs
        hasClickedInstallInSession = false
        lastClickElapsedMs = 0L
        if (expectedPackageName.isNotBlank()) {
            activePackageName = expectedPackageName.trim()
        }
    }

    fun disarm() {
        armedUntilElapsedMs = 0L
        hasClickedInstallInSession = false
        activePackageName = ""
    }

    fun isArmed(): Boolean = SystemClock.elapsedRealtime() < armedUntilElapsedMs

    fun markInstallClicked() {
        hasClickedInstallInSession = true
    }

    fun hasClickedInstall(): Boolean = hasClickedInstallInSession

    fun shouldThrottleClick(minIntervalMs: Long = 500L): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastClickElapsedMs < minIntervalMs) return true
        lastClickElapsedMs = now
        return false
    }

    fun trackDownloadedApkForPackage(packageName: String, localFilePath: String) {
        val pkg = packageName.trim()
        val path = localFilePath.trim()
        if (pkg.isBlank() || path.isBlank()) return
        val set = pendingApkPathsByPackage.getOrPut(pkg) { ConcurrentHashMap.newKeySet() }
        set.add(path)
    }

    /**
     * Deletes tracked APK file(s) for [packageName] when "delete APK after install" is enabled.
     * Returns the list of file paths that were deleted.
     */
    fun consumeAndDeleteTrackedApks(packageName: String): List<String> {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return emptyList()
        val paths = pendingApkPathsByPackage.remove(pkg) ?: return emptyList()
        val deleted = mutableListOf<String>()
        for (path in paths) {
            runCatching {
                val f = File(path)
                if (f.exists() && f.delete()) {
                    deleted.add(path)
                }
            }
        }
        return deleted
    }
}

/**
 * AccessibilityService scoped exclusively to Android's system PackageInstaller confirmation dialogs.
 * Confirms Install / Update buttons automatically ONLY while [AutoInstallCoordinator.isArmed] is true.
 */
class AutoInstallAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pollAttempts = 0

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!AutoInstallCoordinator.isArmed() || pollAttempts >= MAX_POLL_ATTEMPTS) {
                pollAttempts = 0
                return
            }
            pollAttempts++
            scanInstallerWindowsAndClick()
            if (AutoInstallCoordinator.isArmed() && pollAttempts < MAX_POLL_ATTEMPTS) {
                mainHandler.postDelayed(this, POLL_INTERVAL_MS)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isServiceConnected = true
        activeInstanceRef = WeakReference(this)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        isServiceConnected = false
        activeInstanceRef = null
        mainHandler.removeCallbacks(pollRunnable)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isServiceConnected = false
        activeInstanceRef = null
        mainHandler.removeCallbacks(pollRunnable)
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !AutoInstallCoordinator.isArmed()) return
        val pkg = event.packageName?.toString()?.lowercase().orEmpty()
        if (pkg.isNotEmpty() && pkg !in ALLOWED_INSTALLER_PACKAGES) return

        scanInstallerWindowsAndClick()
        scheduleShortRetryPoll()
    }

    override fun onInterrupt() {
        mainHandler.removeCallbacks(pollRunnable)
        AutoInstallCoordinator.disarm()
    }

    internal fun triggerImmediateScan() {
        mainHandler.post {
            pollAttempts = 0
            scanInstallerWindowsAndClick()
            scheduleShortRetryPoll()
        }
    }

    private fun scheduleShortRetryPoll() {
        if (!AutoInstallCoordinator.isArmed()) return
        mainHandler.removeCallbacks(pollRunnable)
        mainHandler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
    }

    private fun scanInstallerWindowsAndClick() {
        if (!AutoInstallCoordinator.isArmed()) return

        // Collect candidate roots from BOTH interactive windows (for floating AlertDialogs) and rootInActiveWindow
        val candidateRoots = mutableListOf<AccessibilityNodeInfo>()
        runCatching {
            windows?.forEach { window ->
                val root = window?.root ?: return@forEach
                val pkg = root.packageName?.toString()?.lowercase().orEmpty()
                if (pkg in ALLOWED_INSTALLER_PACKAGES) {
                    candidateRoots.add(root)
                } else {
                    runCatching { root.recycle() }
                }
            }
        }
        if (candidateRoots.isEmpty()) {
            val activeRoot = rootInActiveWindow
            if (activeRoot != null) {
                val pkg = activeRoot.packageName?.toString()?.lowercase().orEmpty()
                if (pkg in ALLOWED_INSTALLER_PACKAGES) {
                    candidateRoots.add(activeRoot)
                } else {
                    runCatching { activeRoot.recycle() }
                }
            }
        }

        if (candidateRoots.isEmpty()) return

        try {
            for (root in candidateRoots) {
                // 1. Only look for Done ("تم" / "Done") AFTER we already clicked Install in this session
                if (AutoInstallCoordinator.hasClickedInstall() &&
                    findAndClickButton(root, DONE_RESOURCE_IDS, DONE_LABELS)
                ) {
                    AutoInstallCoordinator.disarm()
                    mainHandler.removeCallbacks(pollRunnable)
                    return
                }

                // 2. Click Install / Update / Continue / Install Anyway confirmation buttons
                if (!AutoInstallCoordinator.shouldThrottleClick()) {
                    if (findAndClickButton(root, INSTALL_RESOURCE_IDS, INSTALL_LABELS)) {
                        AutoInstallCoordinator.markInstallClicked()
                        return
                    }
                }
            }
        } finally {
            candidateRoots.forEach { node -> runCatching { node.recycle() } }
        }
    }

    private fun findAndClickButton(
        root: AccessibilityNodeInfo,
        resourceIds: List<String>,
        exactLabels: Set<String>
    ): Boolean {
        // Priority 1: Match by known system PackageInstaller button view IDs + safe label verification
        for (resId in resourceIds) {
            val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(resId) }.getOrNull().orEmpty()
            for (node in nodes) {
                val label = normalizeButtonLabel(node.text?.toString() ?: node.contentDescription?.toString())
                if (label.isNotEmpty() && label in exactLabels && clickNodeOrClickableParent(node)) {
                    return true
                }
            }
        }

        // Priority 2: Walk accessibility tree for any enabled button/clickable text matching exactLabels
        return traverseAndClickExactButton(root, exactLabels)
    }

    private fun traverseAndClickExactButton(
        node: AccessibilityNodeInfo?,
        exactLabels: Set<String>
    ): Boolean {
        if (node == null) return false
        val className = node.className?.toString().orEmpty()
        val isCandidate = className.contains("Button", ignoreCase = true) ||
            className.contains("TextView", ignoreCase = true) ||
            node.isClickable

        if (isCandidate && node.isEnabled) {
            val text = normalizeButtonLabel(node.text?.toString())
            val desc = normalizeButtonLabel(node.contentDescription?.toString())
            if ((text.isNotEmpty() && text in exactLabels) || (desc.isNotEmpty() && desc in exactLabels)) {
                if (clickNodeOrClickableParent(node)) return true
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val clicked = traverseAndClickExactButton(child, exactLabels)
            runCatching { child.recycle() }
            if (clicked) return true
        }
        return false
    }

    private fun clickNodeOrClickableParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 5) {
            if (current.isClickable && current.isEnabled) {
                if (current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
            current = current.parent
            depth++
        }
        return false
    }

    companion object {
        private const val POLL_INTERVAL_MS = 320L
        private const val MAX_POLL_ATTEMPTS = 45

        @Volatile
        private var isServiceConnected: Boolean = false

        @Volatile
        private var activeInstanceRef: WeakReference<AutoInstallAccessibilityService>? = null

        private val BIDI_AND_CONTROL_REGEX = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u061C\\uFEFF]")

        internal fun normalizeButtonLabel(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            return raw
                .replace(BIDI_AND_CONTROL_REGEX, "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .lowercase()
        }

        fun triggerScanNow() {
            activeInstanceRef?.get()?.triggerImmediateScan()
        }

        private val ALLOWED_INSTALLER_PACKAGES = setOf(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller",
            "com.miui.securitycenter",
            "com.huawei.packageinstaller",
            "com.huawei.appmarket",
            "com.hihonor.packageinstaller",
            "com.oplus.appdetail",
            "com.oplus.packageinstaller",
            "com.oppo.packageinstaller",
            "com.coloros.safecenter",
            "com.vivo.appstore",
            "com.bbk.appstore",
            "com.iqoo.secure",
            "com.transsion.packageinstaller",
            "com.transsion.appinstaller",
            "com.android.vending"
        )

        private val INSTALL_RESOURCE_IDS = listOf(
            "android:id/button1",
            "com.android.packageinstaller:id/ok_button",
            "com.google.android.packageinstaller:id/ok_button",
            "com.android.packageinstaller:id/install_button",
            "com.google.android.packageinstaller:id/install_button",
            "com.samsung.android.packageinstaller:id/ok_button",
            "com.miui.packageinstaller:id/install_button",
            "com.miui.packageinstaller:id/btn_install"
        )

        private val DONE_RESOURCE_IDS = listOf(
            "com.android.packageinstaller:id/done_button",
            "com.google.android.packageinstaller:id/done_button",
            "com.samsung.android.packageinstaller:id/done_button"
        )

        private val INSTALL_LABELS = setOf(
            "تثبيت",
            "التثبيت",
            "تثبيت الآن",
            "تثبيت التطبيق",
            "تحديث",
            "التحديث",
            "تحديث الآن",
            "تثبيت على أي حال",
            "تثبيت على أية حال",
            "متابعة",
            "متابعة التثبيت",
            "السماح",
            "سماح",
            "install",
            "install now",
            "update",
            "update now",
            "install anyway",
            "continue",
            "continue installing",
            "allow"
        )

        private val DONE_LABELS = setOf(
            "تم",
            "done"
        )

        fun isServiceEnabled(context: Context): Boolean {
            if (isServiceConnected) return true

            // Primary check: Android AccessibilityManager (works reliably across all OEMs & namespace/applicationId setups)
            val viaManager = runCatching {
                val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                    ?: return@runCatching false
                val enabledList = manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                val expectedClass = AutoInstallAccessibilityService::class.java.name
                enabledList.any { info ->
                    val si = info.resolveInfo?.serviceInfo ?: return@any false
                    si.packageName.equals(context.packageName, ignoreCase = true) &&
                        (si.name == expectedClass || si.name.endsWith(".AutoInstallAccessibilityService"))
                }
            }.getOrDefault(false)
            if (viaManager) return true

            // Secondary check: Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES (handles both short & full component strings)
            return runCatching {
                val expectedComponent = ComponentName(context, AutoInstallAccessibilityService::class.java)
                val enabledServices = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return false
                val splitter = TextUtils.SimpleStringSplitter(':')
                splitter.setString(enabledServices)
                while (splitter.hasNext()) {
                    val componentStr = splitter.next()
                    val parsed = ComponentName.unflattenFromString(componentStr)
                    if (parsed != null &&
                        parsed.packageName.equals(expectedComponent.packageName, ignoreCase = true) &&
                        (parsed.className == expectedComponent.className ||
                            parsed.className.endsWith(".AutoInstallAccessibilityService"))
                    ) {
                        return true
                    }
                }
                false
            }.getOrDefault(false)
        }

        fun openAccessibilitySettings(context: Context): Boolean {
            return runCatching {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }
}
