package com.example.ui.screens

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.R
import com.example.model.ThemePreference
import com.example.notification.FallbackNotificationBlockerService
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
    onThemeChange: (ThemePreference) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showPrivacySheet by remember { mutableStateOf(false) }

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

            // 1. Core Controls — Self-contained, zero external setup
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
                            context.startActivity(FallbackNotificationBlockerService.createSettingsIntent())
                        },
                        modifier = Modifier.testTag("open_listener_settings_button")
                    )

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        NothingHairlineDivider(modifier = Modifier.padding(start = 54.dp, end = 20.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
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
                                    text = "Notify when focus ends",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            NothingSwitch(
                                checked = timerAlertsGranted,
                                onCheckedChange = { wantEnabled ->
                                    if (wantEnabled && !timerAlertsGranted) {
                                        postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        Toast.makeText(
                                            context,
                                            "Manage app notifications in Android Settings",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                useRedWhenChecked = false
                            )
                        }
                    }
                }
            }

            // 2. Interactive Home Screen Widgets — Visual mini-previews with 1-tap pinning
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NothingSectionLabel(title = "WIDGETS")

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WidgetPinPreviewTile(
                        title = "1×1 Toggle",
                        isLarge = false,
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

            // 3. Appearance — Sleek Segmented Capsule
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
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { showPrivacySheet = true }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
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
            }
        }
    }

    // Bottom Sheet: Minimal Privacy Details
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
                    text = "PRIVACY",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                PrivacyBulletRow("No internet permission requested")
                PrivacyBulletRow("No accounts, ads, or analytics")
                PrivacyBulletRow("Notification text is never read or stored")
                PrivacyBulletRow("Unselected apps are never modified")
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
    controlledCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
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
                .size(if (isLarge) 84.dp else 64.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(if (isLarge) NothingRed else Color(0xFF1D1D20))
                .padding(12.dp),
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
                        Icon(
                            imageVector = Icons.Rounded.NotificationsOff,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = String.format("%02d", controlledCount),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                    Text(
                        text = "SILENCED",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Rounded.NotificationsOff,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(if (isLarge) 12.dp else 32.dp))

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
private fun PrivacyBulletRow(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(NothingRed)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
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
