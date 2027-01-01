package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.R
import com.example.config.StoreConfig
import com.example.data.AppUpdateManager
import com.example.data.AppUpdateReleaseInfo
import com.example.data.DeveloperAuthManager
import com.example.ui.components.StoreFooterBanner
import com.example.ui.theme.SuccessContainer
import com.example.ui.theme.SuccessEmerald
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentUser: FirebaseUser?,
    canPublish: Boolean,
    downloadsCount: Int,
    activeDownloadCount: Int,
    autoInstallEnabled: Boolean,
    deleteApkAfterInstall: Boolean,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    onToggleAutoInstall: (Boolean) -> Unit,
    onToggleDeleteAfterInstall: (Boolean) -> Unit,
    onDownloadSelfUpdate: (AppUpdateReleaseInfo) -> Unit,
    onAuthMessage: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isAuthLoading by remember { mutableStateOf(false) }

    val updateState by AppUpdateManager.state.collectAsStateWithLifecycle()
    val autoCheckEnabled by AppUpdateManager.autoCheckEnabled.collectAsStateWithLifecycle()
    val lastCheckedAtMillis by AppUpdateManager.lastCheckedAtMillis.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        AppUpdateManager.initialize(context)
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "الإعدادات",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 800.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Account & Google Sign-In Card
                item(key = "settings_account_card") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.size(52.dp)
                                ) {
                                    val photoUrl = currentUser?.photoUrl?.toString()
                                    if (!photoUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = photoUrl,
                                            contentDescription = "صورة الحساب",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(CircleShape)
                                        )
                                    } else {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Filled.AccountCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(30.dp)
                                            )
                                        }
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = if (currentUser != null) {
                                            currentUser.displayName?.takeIf { it.isNotBlank() } ?: "حساب Google"
                                        } else {
                                            "تسجيل الدخول للتطبيق"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = currentUser?.email?.takeIf { it.isNotBlank() }
                                            ?: "سجّل الدخول بحساب Google لإدارة حسابك في المتجر",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (currentUser != null && canPublish) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = SuccessContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.VerifiedUser,
                                            contentDescription = null,
                                            tint = SuccessEmerald,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "صلاحية النشر في المتجر مفعّلة لهذا الحساب — يظهر زر النشر في الواجهة الرئيسية.",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = SuccessEmerald,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }

                            if (currentUser == null) {
                                Button(
                                    onClick = {
                                        if (isAuthLoading) return@Button
                                        isAuthLoading = true
                                        DeveloperAuthManager.launchInteractiveGoogleSignIn(
                                            context = context,
                                            credentialManager = credentialManager,
                                            scope = scope,
                                            onSignedIn = { signedInUser ->
                                                isAuthLoading = false
                                                val display = signedInUser.displayName?.takeIf { it.isNotBlank() }
                                                    ?: signedInUser.email.orEmpty()
                                                onAuthMessage("تم تسجيل الدخول بنجاح ($display) ✓")
                                            },
                                            onError = { err ->
                                                isAuthLoading = false
                                                onAuthMessage(err)
                                            },
                                            onCancelled = {
                                                isAuthLoading = false
                                            }
                                        )
                                    },
                                    enabled = !isAuthLoading,
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(vertical = 13.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_google_signin_button")
                                ) {
                                    if (isAuthLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Login,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (isAuthLoading) "جاري تسجيل الدخول..." else "تسجيل الدخول بحساب Google",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        if (isAuthLoading) return@OutlinedButton
                                        isAuthLoading = true
                                        DeveloperAuthManager.signOut(
                                            credentialManager = credentialManager,
                                            scope = scope,
                                            onComplete = {
                                                isAuthLoading = false
                                                onAuthMessage("تم تسجيل الخروج من الحساب.")
                                            }
                                        )
                                    },
                                    enabled = !isAuthLoading,
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(vertical = 12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_signout_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Logout,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "تسجيل الخروج",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Downloads quick access
                item(key = "settings_downloads_row") {
                    Surface(
                        onClick = onOpenDownloads,
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_downloads_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Download,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "إدارة التنزيلات",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (activeDownloadCount > 0) {
                                        "جاري تنزيل $activeDownloadCount تطبيق حالياً"
                                    } else {
                                        "إجمالي العناصر في السجل: $downloadsCount"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 3. Auto-Install after Download & Auto-Delete APK section
                item(key = "settings_auto_install_section") {
                    SettingsAutoInstallSection(
                        autoInstallEnabled = autoInstallEnabled,
                        deleteApkAfterInstall = deleteApkAfterInstall,
                        onToggleAutoInstall = onToggleAutoInstall,
                        onToggleDeleteAfterInstall = onToggleDeleteAfterInstall,
                        onMessage = onAuthMessage
                    )
                }

                // 4. App Updates Section (collapsed by default)
                item(key = "settings_updates_section") {
                    SettingsUpdatesSection(
                        updateState = updateState,
                        autoCheckEnabled = autoCheckEnabled,
                        lastCheckedAtMillis = lastCheckedAtMillis,
                        onCheckNow = {
                            scope.launch {
                                AppUpdateManager.checkForUpdates(context)
                            }
                        },
                        onDownloadUpdate = { release ->
                            onDownloadSelfUpdate(release)
                        },
                        onOpenReleasesPage = { url ->
                            val opened = AppUpdateManager.openExternalUrlSafely(context, url)
                            if (!opened) {
                                onAuthMessage("تعذر فتح صفحة الإصدارات في المتصفح.")
                            }
                        },
                        onToggleAutoCheck = { enabled ->
                            AppUpdateManager.setAutoCheckEnabled(context, enabled)
                        }
                    )
                }

                // 4. About App Section ("حول التطبيق") — AA button removed
                item(key = "settings_about_card") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "حول التطبيق",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color(0xFF0480BE),
                                    shadowElevation = 2.dp,
                                    modifier = Modifier.size(60.dp)
                                ) {
                                    AsyncImage(
                                        model = R.drawable.ic_store_icon_clean,
                                        contentDescription = StoreConfig.STORE_NAME_AR,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = StoreConfig.STORE_NAME_AR,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "الإصدار ${BuildConfig.VERSION_NAME}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Verified,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = StoreConfig.STORE_FOOTER_SIGNATURE,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            Text(
                                text = "متجر رسمي لتصفح وتحميل التطبيقات وتحديثاتها مباشرة داخل التطبيق بسهولة وأمان.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                item(key = "settings_footer") {
                    Spacer(Modifier.size(4.dp))
                    StoreFooterBanner()
                }
            }
        }
    }
}
