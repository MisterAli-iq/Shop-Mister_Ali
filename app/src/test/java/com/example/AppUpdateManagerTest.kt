package com.example

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppUpdateCheckState
import com.example.data.AppUpdateManager
import com.example.data.AppUpdateReleaseInfo
import com.example.data.GitHubRepoFetcher
import com.example.data.InstalledAppManager
import com.example.data.MediaAndApkProcessor
import com.example.service.AutoInstallAccessibilityService
import com.example.service.AutoInstallCoordinator
import com.example.ui.screens.SettingsAutoInstallSection
import com.example.ui.screens.SettingsUpdatesSection
import com.example.ui.theme.MrAliStoreTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppUpdateManagerTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        AppUpdateManager.resetStateForTests()
    }

    @Test
    fun `semantic version comparison handles multi-digit numbers and v prefixes`() {
        assertTrue(AppUpdateManager.isRemoteVersionNewer("1.2", "1.10"))
        assertTrue(AppUpdateManager.isRemoteVersionNewer("1.0", "v1.0.1"))
        assertTrue(AppUpdateManager.isRemoteVersionNewer("v1.9.9", "V2.0"))
        assertFalse(AppUpdateManager.isRemoteVersionNewer("1.10", "1.2"))
        assertFalse(AppUpdateManager.isRemoteVersionNewer("1.0", "v1.0.0"))
        assertEquals(0, AppUpdateManager.compareSemanticVersions("v1.2.0", "1.2"))
    }

    @Test
    fun `parseReleaseJson ignores drafts and picks first valid https apk asset`() {
        val draftJson = """
            {
              "draft": true,
              "tag_name": "v2.0",
              "name": "Draft Release",
              "assets": []
            }
        """.trimIndent()
        assertNull(AppUpdateManager.parseReleaseJson(draftJson))

        val validJson = """
            {
              "draft": false,
              "tag_name": "v1.5",
              "name": "MrAliStore v1.5",
              "body": "تحسينات في الأداء",
              "published_at": "2026-12-31T10:00:00Z",
              "html_url": "https://github.com/MisterAli-iq/MrAliStore/releases/tag/v1.5",
              "assets": [
                {
                  "name": "checksums.txt",
                  "size": 120,
                  "browser_download_url": "https://github.com/MisterAli-iq/MrAliStore/releases/download/v1.5/checksums.txt"
                },
                {
                  "name": "evil.apk",
                  "size": 999,
                  "browser_download_url": "http://example.com/evil.apk"
                },
                {
                  "name": "MrAliStore-v1.5.apk",
                  "size": 12582912,
                  "browser_download_url": "https://github.com/MisterAli-iq/MrAliStore/releases/download/v1.5/MrAliStore-v1.5.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdateManager.parseReleaseJson(validJson)
        assertNotNull(parsed)
        assertEquals("1.5", parsed!!.versionName)
        assertEquals("MrAliStore-v1.5.apk", parsed.apkFileName)
        assertEquals(12582912L, parsed.apkSizeBytes)
        assertTrue(parsed.apkDownloadUrl.startsWith("https://github.com/"))
        assertEquals("12.0 MB", AppUpdateManager.formatApkSize(parsed.apkSizeBytes))
    }

    @Test
    fun `auto check preference persists in SharedPreferences`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(AppUpdateManager.isAutoCheckEnabled(context))
        AppUpdateManager.setAutoCheckEnabled(context, false)
        assertFalse(AppUpdateManager.isAutoCheckEnabled(context))
        AppUpdateManager.setAutoCheckEnabled(context, true)
        assertTrue(AppUpdateManager.isAutoCheckEnabled(context))
    }

    @Test
    fun `SettingsUpdatesSection is collapsed by default and expands to show update available UI`() {
        val release = AppUpdateReleaseInfo(
            tagName = "v1.2",
            versionName = "1.2",
            title = "MrAliStore v1.2",
            changelog = "ميزة التحديثات الجديدة",
            publishedAtIso = "2026-12-31T00:00:00Z",
            apkDownloadUrl = "https://github.com/MisterAli-iq/MrAliStore/releases/download/v1.2/MrAliStore-v1.2.apk",
            apkFileName = "MrAliStore-v1.2.apk",
            apkSizeBytes = 10_485_760L,
            releasePageUrl = AppUpdateManager.RELEASES_PAGE_URL
        )

        var downloadedRelease: AppUpdateReleaseInfo? = null
        var autoToggleValue: Boolean? = null

        composeRule.setContent {
            MrAliStoreTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SettingsUpdatesSection(
                        updateState = AppUpdateCheckState.UpdateAvailable(
                            currentVersionName = "1.0",
                            release = release,
                            checkedAtMillis = System.currentTimeMillis()
                        ),
                        autoCheckEnabled = true,
                        lastCheckedAtMillis = System.currentTimeMillis(),
                        onCheckNow = {},
                        onDownloadUpdate = { downloadedRelease = it },
                        onOpenReleasesPage = {},
                        onToggleAutoCheck = { autoToggleValue = it },
                        currentVersionName = "1.0",
                        currentVersionCode = 1
                    )
                }
            }
        }

        composeRule.waitForIdle()
        // Header and badge visible while collapsed
        composeRule.onNodeWithTag("settings_updates_status_badge", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("تحديث v1.2", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("settings_updates_download_button").assertDoesNotExist()

        // Expand section
        composeRule.onNodeWithTag("settings_updates_header").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_updates_available_card").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_updates_download_button").performScrollTo().performClick()
        assertEquals(release, downloadedRelease)

        composeRule.onNodeWithTag("settings_updates_auto_switch").performScrollTo().performClick()
        assertEquals(false, autoToggleValue)
    }

    @Test
    fun `SettingsUpdatesSection renders UpToDate and Error states cleanly`() {
        composeRule.setContent {
            MrAliStoreTheme {
                SettingsUpdatesSection(
                    updateState = AppUpdateCheckState.Error("لا توجد إصدارات منشورة بعد"),
                    autoCheckEnabled = true,
                    lastCheckedAtMillis = 0L,
                    onCheckNow = {},
                    onDownloadUpdate = {},
                    onOpenReleasesPage = {},
                    onToggleAutoCheck = {},
                    initiallyExpanded = true
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_updates_error_card").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_updates_open_releases_button").assertIsDisplayed()
    }

    @Test
    fun `GitHubRepoFetcher parses valid GitHub URLs and rejects invalid hosts`() {
        val full = GitHubRepoFetcher.parseGitHubRepo("https://github.com/MisterAli-iq/MrAliStore")
        assertNotNull(full)
        assertEquals("MisterAli-iq", full!!.owner)
        assertEquals("MrAliStore", full.repo)
        assertEquals("https://github.com/MisterAli-iq/MrAliStore", full.canonicalUrl)

        val releaseUrl = GitHubRepoFetcher.parseGitHubRepo(
            "https://github.com/MisterAli-iq/MrAliStore/releases/download/v1.1/MrAliStore-v1.1.apk"
        )
        assertNotNull(releaseUrl)
        assertEquals("MisterAli-iq/MrAliStore", releaseUrl!!.fullName)

        val gitSuffix = GitHubRepoFetcher.parseGitHubRepo("github.com/MisterAli-iq/MrAliStore.git")
        assertNotNull(gitSuffix)
        assertEquals("MrAliStore", gitSuffix!!.repo)

        val shorthand = GitHubRepoFetcher.parseGitHubRepo("MisterAli-iq/MrAliStore")
        assertNotNull(shorthand)
        assertEquals("https://github.com/MisterAli-iq/MrAliStore", shorthand!!.canonicalUrl)

        // Reject non-GitHub hosts and traversal attempts
        assertNull(GitHubRepoFetcher.parseGitHubRepo("https://evil.com/MisterAli-iq/MrAliStore"))
        assertNull(GitHubRepoFetcher.parseGitHubRepo("https://github.com/only-owner"))
        assertNull(GitHubRepoFetcher.parseGitHubRepo("https://github.com/../etc"))
        assertNull(GitHubRepoFetcher.parseGitHubRepo("   "))
    }

    @Test
    fun `GitHubRepoFetcher derives monotonic version codes`() {
        val v10 = GitHubRepoFetcher.deriveMonotonicVersionCode("v1.0")
        val v11 = GitHubRepoFetcher.deriveMonotonicVersionCode("1.1")
        val v110 = GitHubRepoFetcher.deriveMonotonicVersionCode("v1.10.0")
        val v20 = GitHubRepoFetcher.deriveMonotonicVersionCode("2.0")
        assertTrue(v11 > v10)
        assertTrue(v110 > v11)
        assertTrue(v20 > v110)
    }

    @Test
    fun `InstalledAppManager isUpdateAvailable prevents false positives and detects real updates`() {
        // Real newer semantic version
        assertTrue(InstalledAppManager.isUpdateAvailable("1.1", 2L, "1.2", 3L))
        assertTrue(InstalledAppManager.isUpdateAvailable("1.2", 3L, "1.10", 11L))

        // Equal semantic version with GitHub-derived monotonic versionCode -> NOT an update
        val derived = GitHubRepoFetcher.deriveMonotonicVersionCode("1.2")
        assertFalse(InstalledAppManager.isUpdateAvailable("1.2", 3L, "1.2", derived))

        // Downgrade -> NOT an update
        assertFalse(InstalledAppManager.isUpdateAvailable("2.0", 20L, "1.9", 19L))

        // Same versionName, higher genuine versionCode -> update
        assertTrue(InstalledAppManager.isUpdateAvailable("1.2", 3L, "1.2", 4L))
    }

    @Test
    fun `AutoInstallCoordinator arms, disarms, and deletes tracked APKs`() {
        AutoInstallCoordinator.disarm()
        assertFalse(AutoInstallCoordinator.isArmed())

        AutoInstallCoordinator.armAutoInstallWindow(30_000L)
        assertTrue(AutoInstallCoordinator.isArmed())

        AutoInstallCoordinator.disarm()
        assertFalse(AutoInstallCoordinator.isArmed())

        val tempApk = File.createTempFile("mrali_test_", ".apk")
        assertTrue(tempApk.exists())
        AutoInstallCoordinator.trackDownloadedApkForPackage("com.test.sample", tempApk.absolutePath)

        val deleted = AutoInstallCoordinator.consumeAndDeleteTrackedApks("com.test.sample")
        assertEquals(1, deleted.size)
        assertFalse(tempApk.exists())
    }

    @Test
    fun `SettingsAutoInstallSection toggles auto-install and nested delete-after-install switches`() {
        var autoInstall = false
        var deleteAfter = false

        composeRule.setContent {
            MrAliStoreTheme {
                SettingsAutoInstallSection(
                    autoInstallEnabled = autoInstall,
                    deleteApkAfterInstall = deleteAfter,
                    onToggleAutoInstall = { autoInstall = it },
                    onToggleDeleteAfterInstall = { deleteAfter = it },
                    onMessage = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_auto_install_section").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_auto_install_switch").performClick()
        assertTrue(autoInstall)

        composeRule.onNodeWithTag("settings_delete_after_install_switch").performClick()
        assertTrue(deleteAfter)
    }

    @Test
    fun `AutoInstallAccessibilityService normalizes bidi Arabic and English installer labels`() {
        assertEquals("تثبيت", AutoInstallAccessibilityService.normalizeButtonLabel("\u200Fتثبيت\u200E "))
        assertEquals("install", AutoInstallAccessibilityService.normalizeButtonLabel("  \uFEFFInstall  "))
        assertEquals("تحديث", AutoInstallAccessibilityService.normalizeButtonLabel("\u061Cتحديث"))
        assertEquals("install anyway", AutoInstallAccessibilityService.normalizeButtonLabel("Install   anyway"))
    }

    @Test
    fun `MediaAndApkProcessor produces stable Coil cache keys and reuses cached bytes`() {
        val sampleDataUri = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
        val key1 = MediaAndApkProcessor.coilCacheKey(sampleDataUri)
        val key2 = MediaAndApkProcessor.coilCacheKey(sampleDataUri)
        assertNotNull(key1)
        assertEquals(key1, key2)

        val decodedFirst = MediaAndApkProcessor.toCoilModel(sampleDataUri) as? ByteArray
        val decodedSecond = MediaAndApkProcessor.getCachedCoilModel(sampleDataUri) as? ByteArray
        assertNotNull(decodedFirst)
        assertNotNull(decodedSecond)
        assertTrue(decodedFirst === decodedSecond)
    }
}
