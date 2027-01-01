package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.InstalledAppManager
import com.example.service.AutoInstallAccessibilityService
import com.example.ui.theme.SuccessContainer
import com.example.ui.theme.SuccessEmerald
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningContainer

/**
 * Settings section for opt-in Automatic Installation after download (powered by Accessibility Service)
 * and the nested option to automatically delete the downloaded APK file after installation completes.
 */
@Composable
fun SettingsAutoInstallSection(
    autoInstallEnabled: Boolean,
    deleteApkAfterInstall: Boolean,
    onToggleAutoInstall: (Boolean) -> Unit,
    onToggleDeleteAfterInstall: (Boolean) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var accessibilityEnabled by remember {
        mutableStateOf(AutoInstallAccessibilityService.isServiceEnabled(context))
    }
    var canInstallUnknownApps by remember {
        mutableStateOf(InstalledAppManager.canRequestPackageInstalls(context))
    }

    // Re-check Accessibility & Unknown Sources permissions whenever the user returns from System Settings
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibilityEnabled = AutoInstallAccessibilityService.isServiceEnabled(context)
                canInstallUnknownApps = InstalledAppManager.canRequestPackageInstalls(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isFullyReady = autoInstallEnabled && accessibilityEnabled && canInstallUnknownApps
    val badgeText = when {
        isFullyReady -> "مفعّل وجاهز"
        autoInstallEnabled && !accessibilityEnabled -> "يتطلب إمكانية الوصول"
        autoInstallEnabled && !canInstallUnknownApps -> "يتطلب إذن التثبيت"
        else -> "غير مفعّل"
    }
    val badgeBg = when {
        isFullyReady -> SuccessContainer
        autoInstallEnabled -> WarningContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val badgeFg = when {
        isFullyReady -> SuccessEmerald
        autoInstallEnabled -> Color(0xFF92400E)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isFullyReady) 1.5.dp else 1.dp,
            color = if (isFullyReady) SuccessEmerald.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_auto_install_section")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row with icon, title, status pill, and master switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isFullyReady) SuccessContainer else MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.InstallMobile,
                            contentDescription = null,
                            tint = if (isFullyReady) SuccessEmerald else MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "التثبيت التلقائي بعد التنزيل",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = badgeBg
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp)
                        )
                    }
                }
                Switch(
                    checked = autoInstallEnabled,
                    onCheckedChange = { checked ->
                        onToggleAutoInstall(checked)
                        if (checked && !accessibilityEnabled) {
                            onMessage("لتشغيل التثبيت التلقائي، فعّل خدمة «متجر مستر علي» من إعدادات إمكانية الوصول")
                        }
                    },
                    modifier = Modifier.testTag("settings_auto_install_switch")
                )
            }

            Text(
                text = "يثبّت التطبيقات مباشرة عبر مثبّت المتجر الداخلي وتلقائياً فور اكتمال التنزيل بدون الحاجة للتثبيت اليدوي (تعمل التحديثات بصمت على أندرويد 12+ وتعمل التطبيقات الجديدة تلقائياً بعد تفعيل إمكانية الوصول).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Prerequisites status & activation buttons when auto-install is toggled ON
            AnimatedVisibility(
                visible = autoInstallEnabled,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // 1. Accessibility Service Card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (accessibilityEnabled) SuccessContainer else WarningContainer,
                        border = BorderStroke(
                            1.dp,
                            if (accessibilityEnabled) SuccessEmerald.copy(alpha = 0.4f) else WarningAmber.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (accessibilityEnabled) Icons.Filled.CheckCircle else Icons.Filled.AccessibilityNew,
                                    contentDescription = null,
                                    tint = if (accessibilityEnabled) SuccessEmerald else Color(0xFF92400E),
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (accessibilityEnabled) {
                                            "خدمة إمكانية الوصول مفعّلة ✓"
                                        } else {
                                            "مطلوب تفعيل إمكانية الوصول"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (accessibilityEnabled) SuccessEmerald else Color(0xFF92400E),
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (accessibilityEnabled) {
                                            "التثبيت التلقائي جاهز للعمل فور اكتمال أي تنزيل من المتجر."
                                        } else {
                                            "افتح إعدادات إمكانية الوصول ثم اختر «التثبيت التلقائي — متجر مستر علي» وقم بتفعيلها."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (!accessibilityEnabled) {
                                Button(
                                    onClick = {
                                        val opened = AutoInstallAccessibilityService.openAccessibilitySettings(context)
                                        if (!opened) {
                                            onMessage("تعذر فتح إعدادات إمكانية الوصول على هذا الجهاز.")
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(vertical = 10.dp, horizontal = 14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_open_accessibility_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AccessibilityNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "تفعيل من إمكانية الوصول",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    // 2. Unknown App Sources Permission Card (Android 8+)
                    if (!canInstallUnknownApps) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = WarningContainer,
                            border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.WarningAmber,
                                        contentDescription = null,
                                        tint = Color(0xFF92400E),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "مطلوب إذن تثبيت التطبيقات",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = Color(0xFF92400E),
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "اسمح لمتجر مستر علي بتثبيت التطبيقات ليعمل التثبيت اليدوي والتلقائي مباشرة.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                FilledTonalButton(
                                    onClick = {
                                        val opened = InstalledAppManager.openUnknownAppSourcesSettings(context)
                                        if (!opened) {
                                            onMessage("تعذر فتح إعدادات تثبيت التطبيقات.")
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_open_unknown_sources_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Security,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("السماح بتثبيت التطبيقات", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Nested option inside the feature: Auto-delete APK file after installation completes
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteSweep,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "حذف ملف التثبيت بعد تثبيته",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "حذف ملف APK تلقائياً فور اكتمال تثبيت التطبيق لتوفير المساحة",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = deleteApkAfterInstall,
                    onCheckedChange = onToggleDeleteAfterInstall,
                    modifier = Modifier.testTag("settings_delete_after_install_switch")
                )
            }
        }
    }
}
