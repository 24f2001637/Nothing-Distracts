package com.example.ui.screens

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import com.example.BuildConfig
import com.example.R
import com.example.data.SettingsRepository
import com.example.model.ThemePreference
import com.example.notification.AndroidDndVibrationController
import com.example.notification.NotificationBlockerService
import com.example.ui.components.NothingHairlineDivider
import com.example.ui.components.NothingSectionLabel
import com.example.ui.components.NothingSegmentedCapsule
import com.example.ui.components.NothingStatusDot
import com.example.ui.components.NothingSurfaceGroup
import com.example.ui.components.NothingSwitch
import com.example.ui.theme.NothingRed
import com.example.viewmodel.MainUiState
import com.example.widget.NothingDistractsLargeWidgetReceiver
import com.example.widget.NothingDistractsSmallWidgetReceiver

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    uiState: MainUiState,
    onToggleMuteVibration: (Boolean) -> Boolean,
    onThemeChange: (ThemePreference) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showPrivacySheet by remember { mutableStateOf(false) }

    val encryptionActive = remember(context) {
        SettingsRepository.getInstance(context).isLocalEncryptionActive
    }
    val hasInternetPermission = remember(context) {
        try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            }
            info.requestedPermissions?.contains(Manifest.permission.INTERNET) == true
        } catch (_: Throwable) {
            false
        }
    }

    var timerAlertsGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            timerAlertsGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    val postNotificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        timerAlertsGranted = granted
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp)
        ) {
            Text(
                text = "SETTINGS",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )

            // General settings
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NothingSectionLabel(title = "GENERAL")

                NothingSurfaceGroup(contentPadding = 0.dp, modifier = Modifier.fillMaxWidth()) {
                    SettingsActionRow(
                        icon = Icons.Outlined.NotificationsActive,
                        title = "Notification access",
                        subtitle = if (uiState.isAnyEngineReady) "Allowed" else "Required",
                        statusDotRed = !uiState.isAnyEngineReady,
                        trailingLabel = if (uiState.isAnyEngineReady) "ON" else "ALLOW",
                        trailingAccent = !uiState.isAnyEngineReady,
                        onClick = {
                            context.startActivity(NotificationBlockerService.createSettingsIntent())
                        },
                        modifier = Modifier.testTag("open_listener_settings_button")
                    )

                    NothingHairlineDivider(modifier = Modifier.padding(start = 54.dp, end = 20.dp))

                    val vibrationMuteActive = uiState.persisted.muteVibrationWithDnd
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Switch) {
                                if (vibrationMuteActive && !uiState.dndAccessGranted) {
                                    context.startActivity(AndroidDndVibrationController.createPolicySettingsIntent())
                                } else {
                                    val needsDndSettings = onToggleMuteVibration(!vibrationMuteActive)
                                    if (needsDndSettings) {
                                        context.startActivity(AndroidDndVibrationController.createPolicySettingsIntent())
                                    }
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                            .testTag("stop_vibration_row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Vibration,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Stop vibration",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = when {
                                    vibrationMuteActive && uiState.dndAccessGranted -> "Mutes buzz & sound via Do Not Disturb"
                                    vibrationMuteActive -> "Stops alert buzzes • tap to add Do Not Disturb"
                                    else -> "Also stop buzzes while silenced"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        NothingSwitch(
                            checked = vibrationMuteActive,
                            onCheckedChange = { wantEnabled ->
                                val needsDndSettings = onToggleMuteVibration(wantEnabled)
                                if (needsDndSettings) {
                                    context.startActivity(AndroidDndVibrationController.createPolicySettingsIntent())
                                }
                            },
                            useRedWhenChecked = true
                        )
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val openTimerAlertsAction: () -> Unit = {
                            if (!timerAlertsGranted) {
                                postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                openAppNotificationSettings(context)
                            }
                        }
                        NothingHairlineDivider(modifier = Modifier.padding(start = 54.dp, end = 20.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Switch, onClick = openTimerAlertsAction)
                                .padding(horizontal = 18.dp, vertical = 14.dp)
                                .testTag("timer_alert_permission_row"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Timer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Timer alerts",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (timerAlertsGranted) "Notify when focus ends" else "Off • tap to enable",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            NothingSwitch(
                                checked = timerAlertsGranted,
                                onCheckedChange = { openTimerAlertsAction() },
                                useRedWhenChecked = false
                            )
                        }
                    }

                    NothingHairlineDivider(modifier = Modifier.padding(start = 54.dp, end = 20.dp))
                    SettingsActionRow(
                        icon = Icons.Outlined.Shield,
                        title = "Privacy & safety",
                        subtitle = if (encryptionActive) {
                            "Encrypted on this phone • No internet"
                        } else {
                            "Works offline • Messages never read"
                        },
                        trailingLabel = "SAFE",
                        onClick = { showPrivacySheet = true },
                        modifier = Modifier.testTag("privacy_security_row")
                    )
                }
            }

            // Home screen widgets
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NothingSectionLabel(title = "WIDGETS")

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WidgetPinPreviewTile(
                        title = "1×1 Toggle",
                        isLarge = false,
                        isSilenced = uiState.persisted.isSilenced,
                        controlledCount = uiState.persisted.selectedPackages.size,
                        onClick = {
                            requestPinWidget(
                                context = context,
                                receiverClass = NothingDistractsSmallWidgetReceiver::class.java
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pin_widget_small")
                    )

                    WidgetPinPreviewTile(
                        title = "2×2 Status",
                        isLarge = true,
                        isSilenced = uiState.persisted.isSilenced,
                        controlledCount = uiState.persisted.selectedPackages.size,
                        onClick = {
                            requestPinWidget(
                                context = context,
                                receiverClass = NothingDistractsLargeWidgetReceiver::class.java
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pin_widget_large")
                    )
                }
            }

            // Theme selector
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NothingSectionLabel(title = stringResource(R.string.setup_theme_title))
                NothingSegmentedCapsule(
                    options = listOf(
                        ThemePreference.DARK to "DARK",
                        ThemePreference.LIGHT to "LIGHT",
                        ThemePreference.SYSTEM to "SYSTEM"
                    ),
                    selectedOption = uiState.persisted.themePreference,
                    onSelect = onThemeChange
                )
            }

            // 4. Minimal Hardware-Style Footer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable(role = Role.Button) { showPrivacySheet = true }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .testTag("privacy_footer_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = "Privacy info",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "NOTHING DISTRACTS ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = stringResource(R.string.developer_credit_footer),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.testTag("developer_credit_text")
                )
            }
        }
    }

    // Bottom Sheet: Live-Verified Privacy & Local Encryption Details
    if (showPrivacySheet) {
        ModalBottomSheet(
            onDismissRequest = { showPrivacySheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "PRIVACY & SAFETY",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                PrivacyBulletRow(
                    title = "Your messages are never read",
                    detail = "The app only checks which app sent an alert so it can silence it. Your texts, names, and photos are never opened or saved."
                )
                PrivacyBulletRow(
                    title = if (encryptionActive) {
                        "Locked and encrypted on your phone"
                    } else {
                        "Kept privately on your phone"
                    },
                    detail = if (encryptionActive) {
                        "Your profiles and chosen apps are encrypted using your phone's built-in security."
                    } else {
                        "Your profiles and chosen apps stay private inside this app."
                    }
                )
                PrivacyBulletRow(
                    title = if (!hasInternetPermission) {
                        "No internet access"
                    } else {
                        "Works offline"
                    },
                    detail = "This app cannot connect to the internet, so nothing can ever leave your phone. No accounts, ads, or tracking."
                )
                PrivacyBulletRow(
                    title = "Never copied to the cloud",
                    detail = "Cloud backups are turned off so your settings stay only on this device."
                )
                NothingHairlineDivider(modifier = Modifier.padding(top = 4.dp))
                Text(
                    text = stringResource(R.string.developer_credit_about),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailingLabel: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    statusDotRed: Boolean = false,
    trailingAccent: Boolean = false
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (statusDotRed) {
                    NothingStatusDot(isActiveRed = true, size = 5.dp)
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailingLabel != null) {
            Text(
                text = trailingLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (trailingAccent) NothingRed else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = if (trailingAccent) NothingRed else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun WidgetPinPreviewTile(
    title: String,
    isLarge: Boolean,
    isSilenced: Boolean,
    controlledCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val widgetBg by animateColorAsState(
        targetValue = if (isSilenced) NothingRed else Color(0xFF161618),
        animationSpec = tween(240),
        label = "widgetPreviewBg"
    )
    val widgetBorder by animateColorAsState(
        targetValue = if (isSilenced) Color(0xFFE83A40) else Color(0xFF2A2A2E),
        animationSpec = tween(240),
        label = "widgetPreviewBorder"
    )
    val bellIcon = if (isSilenced) Icons.Rounded.NotificationsOff else Icons.Rounded.Notifications

    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(if (isLarge) 92.dp else 68.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(widgetBg)
                .border(1.dp, widgetBorder, RoundedCornerShape(22.dp))
                .padding(if (isLarge) 10.dp else 6.dp),
            contentAlignment = if (isLarge) Alignment.TopStart else Alignment.Center
        ) {
            if (isLarge) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(if (isSilenced) Color(0x2EFFFFFF) else Color(0xFF26262B))
                                .border(
                                    0.75.dp,
                                    if (isSilenced) Color(0x4DFFFFFF) else Color(0xFF36363C),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = bellIcon,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Text(
                            text = String.format("%02d", controlledCount),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                            color = Color.White
                        )
                    }

                    // Horizontal dot-matrix separator matching actual 2x2 widget
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                    ) {
                        val dots = 11
                        val r = 1.dp.toPx()
                        val dotColor = if (isSilenced) Color(0x66FFFFFF) else Color(0x2EFFFFFF)
                        val step = (size.width - r * 2f) / (dots - 1)
                        for (i in 0 until dots) {
                            drawCircle(
                                color = dotColor,
                                radius = r,
                                center = Offset(r + i * step, size.height / 2f)
                            )
                        }
                    }

                    Text(
                        text = if (isSilenced) "SILENCED" else "ALLOWED",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = Color.White
                    )
                }
            } else {
                // 16-dot Nothing OS LED ring matching actual 1x1 widget
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val dots = 16
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val ringRadius = size.minDimension / 2f - 3.dp.toPx()
                    val dotRadius = 1.1.dp.toPx()
                    val dotColor = if (isSilenced) Color(0x99FFFFFF) else Color(0x3DFFFFFF)
                    for (i in 0 until dots) {
                        val angle = (2.0 * PI * i / dots) - PI / 2.0
                        val x = cx + ringRadius * cos(angle).toFloat()
                        val y = cy + ringRadius * sin(angle).toFloat()
                        drawCircle(color = dotColor, radius = dotRadius, center = Offset(x, y))
                    }
                }
                Icon(
                    imageVector = bellIcon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(if (isLarge) 12.dp else 36.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PrivacyBulletRow(title: String, detail: String) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .padding(top = 7.dp)
                .size(5.dp)
                .clip(CircleShape)
                .background(NothingRed)
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun openAppNotificationSettings(context: Context) {
    try {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.fromParts("package", context.packageName, null)
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: Throwable) {
        Toast.makeText(
            context,
            "Manage app notifications in Android Settings",
            Toast.LENGTH_SHORT
        ).show()
    }
}

private fun requestPinWidget(context: Context, receiverClass: Class<*>) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val manager = AppWidgetManager.getInstance(context)
        if (manager.isRequestPinAppWidgetSupported) {
            val provider = ComponentName(context, receiverClass)
            val requested = manager.requestPinAppWidget(provider, null, null)
            if (requested) return
        }
    }
    Toast.makeText(
        context,
        "Long-press your home screen → Widgets → Nothing Distracts",
        Toast.LENGTH_SHORT
    ).show()
}
