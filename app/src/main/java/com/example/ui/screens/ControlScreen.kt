package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ControlEngineType
import com.example.notification.NotificationBlockerService
import com.example.ui.components.NothingDotTab
import com.example.ui.components.NothingSectionLabel
import com.example.ui.components.NothingSegmentedCapsule
import com.example.ui.components.NothingStatusDot
import com.example.ui.components.formatCountdown
import com.example.ui.theme.NothingRed
import com.example.viewmodel.MainUiState
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class TimerOption {
    ALWAYS,
    MIN_15,
    MIN_30,
    HOUR_1,
    CUSTOM
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlScreen(
    uiState: MainUiState,
    onToggleSilence: () -> Unit,
    onSelectAlways: () -> Unit,
    onStartFocusTimer: (Int) -> Unit,
    onCancelFocusTimer: () -> Unit,
    onSwitchProfile: (String) -> Unit,
    onOpenApps: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenPermissionPrompt: () -> Unit,
    onDismissPermissionPrompt: () -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isSilenced = uiState.persisted.isSilenced
    val selectedCount = uiState.persisted.selectedPackages.size
    val profileName = uiState.persisted.activeProfile?.name?.uppercase() ?: "SOCIAL MEDIA"

    var pendingTimerMinutes by remember { mutableIntStateOf(0) }
    var showCustomTimerSheet by remember { mutableStateOf(false) }

    // Fade and scale in controls to match the splash exit transition
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        revealed = true
    }
    val heroAlpha by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "opening_alpha"
    )
    val heroScale by animateFloatAsState(
        targetValue = if (revealed) 1f else 0.90f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        label = "opening_scale"
    )
    val controlsTranslationY by animateFloatAsState(
        targetValue = if (revealed) 0f else 24f,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "opening_slide"
    )

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        if (pendingTimerMinutes > 0) {
            onStartFocusTimer(pendingTimerMinutes)
            pendingTimerMinutes = 0
        }
    }

    // Auto-dismiss status pill after 3.5s
    LaunchedEffect(uiState.transientBanner) {
        if (!uiState.transientBanner.isNullOrBlank()) {
            delay(3_500L)
            onDismissBanner()
        }
    }

    val startTimerWithOptionalNotification: (Int) -> Unit = { minutes ->
        if (minutes <= 0) {
            onCancelFocusTimer()
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingTimerMinutes = minutes
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onStartFocusTimer(minutes)
        }
    }

    // Determine which segment is active in the capsule
    val selectedTimerSegment: TimerOption? = when {
        uiState.focusRemainingSeconds > 0L -> when (uiState.activeTimerDurationMinutes) {
            15 -> TimerOption.MIN_15
            30 -> TimerOption.MIN_30
            60 -> TimerOption.HOUR_1
            else -> TimerOption.CUSTOM
        }
        isSilenced -> TimerOption.ALWAYS
        else -> null
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Minimalist Nothing OS Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(heroAlpha),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "NOTHING DISTRACTS",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable(role = Role.Button) {
                            if (uiState.isAnyEngineReady) onOpenSetup() else onOpenPermissionPrompt()
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                        .testTag("header_engine_badge"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    NothingStatusDot(
                        isActiveRed = isSilenced || !uiState.isAnyEngineReady,
                        isReadyMonochrome = uiState.isAnyEngineReady,
                        size = 6.dp
                    )
                    Text(
                        text = friendlyStatusBadge(uiState.activeEnginePreview, isSilenced),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Quiet one-tap permission prompt bar on first start
            AnimatedVisibility(
                visible = !uiState.isAnyEngineReady,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Row(
                    modifier = Modifier
                        .padding(top = 18.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable(onClick = onOpenPermissionPrompt)
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .testTag("missing_engine_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        NothingStatusDot(isActiveRed = true, size = 6.dp)
                        Text(
                            text = "Allow notification access to start",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "ALLOW",
                        style = MaterialTheme.typography.labelSmall,
                        color = NothingRed
                    )
                }
            }

            Spacer(modifier = Modifier.height(36.dp))

            // HERO: Open-Canvas Nothing OS Dot-Ring Hardware Dial with smooth launch reveal
            Box(
                modifier = Modifier.graphicsLayer {
                    alpha = heroAlpha
                    scaleX = heroScale
                    scaleY = heroScale
                }
            ) {
                NothingDotRingToggleDial(
                    isSilenced = isSilenced,
                    isBusy = uiState.isApplyingToggle,
                    onClick = onToggleSilence
                )
            }

            Spacer(modifier = Modifier.height(26.dp))

            // Crisp Dot-Matrix State Readout
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    alpha = heroAlpha
                    translationY = controlsTranslationY * 0.5f
                }
            ) {
                Text(
                    text = when {
                        uiState.isApplyingToggle -> stringResource(R.string.status_working)
                        isSilenced -> stringResource(R.string.status_silenced)
                        else -> stringResource(R.string.status_active)
                    },
                    style = MaterialTheme.typography.displayMedium,
                    color = if (isSilenced) NothingRed else MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.testTag("master_status_text")
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Quiet Interactive Count + Profile Line
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable(role = Role.Button, onClick = onOpenApps)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("controlled_count_pill"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (selectedCount == 0) {
                            "CHOOSE APPS TO SILENCE"
                        } else {
                            String.format("%02d APPS · %s", selectedCount, profileName)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Edit selected apps",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                }

                // Live Countdown Readout
                AnimatedVisibility(visible = uiState.focusRemainingSeconds > 0L) {
                    Text(
                        text = "RESTORES IN ${formatCountdown(uiState.focusRemainingSeconds)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = NothingRed,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .testTag("focus_countdown_text")
                    )
                }

                // Subtle Transient Status Message
                AnimatedVisibility(visible = !uiState.transientBanner.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .padding(top = 14.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                            .testTag("operation_status_banner"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = uiState.transientBanner.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        IconButton(onClick = onDismissBanner) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(36.dp))

            // Focus timer selector (ALWAYS · 15M · 30M · 1H · CUSTOM)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = heroAlpha
                        translationY = controlsTranslationY
                    }
            ) {
                NothingSectionLabel(
                    title = stringResource(R.string.label_focus_timer),
                    trailing = when {
                        uiState.focusRemainingSeconds > 0L -> formatCountdown(uiState.focusRemainingSeconds)
                        isSilenced -> "ALWAYS"
                        else -> null
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                NothingSegmentedCapsule(
                    options = listOf(
                        TimerOption.ALWAYS to "ALWAYS",
                        TimerOption.MIN_15 to "15M",
                        TimerOption.MIN_30 to "30M",
                        TimerOption.HOUR_1 to "1H",
                        TimerOption.CUSTOM to "CUSTOM"
                    ),
                    selectedOption = selectedTimerSegment,
                    useRedSelection = isSilenced,
                    onSelect = { option ->
                        when (option) {
                            TimerOption.ALWAYS -> onSelectAlways()
                            TimerOption.MIN_15 -> startTimerWithOptionalNotification(15)
                            TimerOption.MIN_30 -> startTimerWithOptionalNotification(30)
                            TimerOption.HOUR_1 -> startTimerWithOptionalNotification(60)
                            TimerOption.CUSTOM -> showCustomTimerSheet = true
                        }
                    }
                )

                // Profile switcher
                if (uiState.persisted.profiles.size > 1) {
                    Spacer(modifier = Modifier.height(24.dp))
                    NothingSectionLabel(title = stringResource(R.string.label_active_profile))
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        uiState.persisted.profiles.forEach { profile ->
                            val isSelected = profile.id == uiState.persisted.activeProfileId
                            NothingDotTab(
                                label = profile.name.uppercase(),
                                selected = isSelected,
                                useRedDot = isSilenced,
                                onClick = { onSwitchProfile(profile.id) },
                                modifier = Modifier.testTag("quick_profile_${profile.id}")
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    // Custom Focus Timer Bottom Sheet
    if (showCustomTimerSheet) {
        val initialCustomMins = uiState.activeTimerDurationMinutes
            ?.takeIf { it > 0 && it !in listOf(15, 30, 60) }
            ?: 45
        ModalBottomSheet(
            onDismissRequest = { showCustomTimerSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            CustomTimerSheetContent(
                initialTotalMinutes = initialCustomMins,
                onStart = { totalMinutes ->
                    showCustomTimerSheet = false
                    startTimerWithOptionalNotification(totalMinutes)
                },
                onSelectAlways = {
                    showCustomTimerSheet = false
                    onSelectAlways()
                }
            )
        }
    }

    // Native Nothing OS Bottom Sheet for first-start Notification Access
    if (uiState.showPermissionPrompt) {
        ModalBottomSheet(
            onDismissRequest = onDismissPermissionPrompt,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "NOTIFICATION ACCESS",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Allow Nothing Distracts to silence your chosen apps. Works offline; your messages are never read.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = {
                        context.startActivity(NotificationBlockerService.createSettingsIntent())
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NothingRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("allow_notification_access_button")
                ) {
                    Text(
                        text = "ALLOW ACCESS",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                TextButton(
                    onClick = onDismissPermissionPrompt,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "NOT NOW",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomTimerSheetContent(
    initialTotalMinutes: Int,
    onStart: (totalMinutes: Int) -> Unit,
    onSelectAlways: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var hours by remember(initialTotalMinutes) { mutableIntStateOf((initialTotalMinutes / 60).coerceIn(0, 23)) }
    var minutes by remember(initialTotalMinutes) { mutableIntStateOf((initialTotalMinutes % 60).coerceIn(0, 59)) }
    val totalMinutes = hours * 60 + minutes

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "CUSTOM TIMER",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            TextButton(
                onClick = onSelectAlways,
                modifier = Modifier.testTag("custom_timer_always_button")
            ) {
                Text(
                    text = "ALWAYS",
                    style = MaterialTheme.typography.labelMedium,
                    color = NothingRed
                )
            }
        }

        // Tactile Dot-Matrix Hours & Minutes Steppers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            DurationStepperColumn(
                label = "HOURS",
                value = hours,
                onDecrement = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    hours = if (hours > 0) hours - 1 else 23
                },
                onIncrement = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    hours = (hours + 1) % 24
                },
                tagPrefix = "custom_hours"
            )

            Text(
                text = ":",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 14.dp)
            )

            DurationStepperColumn(
                label = "MIN",
                value = minutes,
                onDecrement = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    minutes = if (minutes >= 5) minutes - 5 else 55
                },
                onIncrement = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    minutes = (minutes + 5) % 60
                },
                tagPrefix = "custom_minutes"
            )
        }

        // Quick preset jumps
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(5 to "5M", 45 to "45M", 90 to "1H 30M", 180 to "3H").forEach { (preset, label) ->
                val isSelected = totalMinutes == preset
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                        .clickable(role = Role.Button) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            hours = preset / 60
                            minutes = preset % 60
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) MaterialTheme.colorScheme.surface
                        else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Button(
            onClick = { onStart(totalMinutes) },
            enabled = totalMinutes > 0,
            colors = ButtonDefaults.buttonColors(
                containerColor = NothingRed,
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("start_custom_timer_button")
        ) {
            Text(
                text = if (totalMinutes > 0) "START TIMER" else "SET A DURATION",
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun DurationStepperColumn(
    label: String,
    value: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    tagPrefix: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(role = Role.Button, onClick = onDecrement)
                    .testTag("${tagPrefix}_dec"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "Decrease $label",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }

            Text(
                text = String.format("%02d", value),
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(role = Role.Button, onClick = onIncrement)
                    .testTag("${tagPrefix}_inc"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Increase $label",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun NothingDotRingToggleDial(
    isSilenced: Boolean,
    isBusy: Boolean,
    onClick: () -> Unit
) {
    val puckColor by animateColorAsState(
        targetValue = if (isSilenced) NothingRed else MaterialTheme.colorScheme.surface,
        label = "dial_puck_bg"
    )
    val iconColor by animateColorAsState(
        targetValue = if (isSilenced) Color.White else MaterialTheme.colorScheme.onSurface,
        label = "dial_icon_fg"
    )
    val dotColor by animateColorAsState(
        targetValue = if (isSilenced) {
            NothingRed
        } else {
            MaterialTheme.colorScheme.onBackground.copy(alpha = 0.22f)
        },
        label = "dial_ring_dots"
    )
    val scale by animateFloatAsState(
        targetValue = if (isBusy) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "dial_scale"
    )

    val accessibilityLabel = if (isSilenced) {
        stringResource(R.string.action_restore_all)
    } else {
        stringResource(R.string.action_silence_now)
    }

    val haptic = LocalHapticFeedback.current

    Box(
        modifier = Modifier
            .size(216.dp)
            .scale(scale),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val dotCount = 28
            val radius = (size.minDimension / 2f) - 6.dp.toPx()
            val dotRadius = if (isSilenced) 2.3.dp.toPx() else 1.8.dp.toPx()
            val cx = size.width / 2f
            val cy = size.height / 2f

            for (i in 0 until dotCount) {
                val angleRad = (2.0 * PI * i / dotCount) - (PI / 2.0)
                val x = cx + (radius * cos(angleRad)).toFloat()
                val y = cy + (radius * sin(angleRad)).toFloat()
                drawCircle(
                    color = dotColor,
                    radius = dotRadius,
                    center = Offset(x, y)
                )
            }
        }

        Box(
            modifier = Modifier
                .size(164.dp)
                .clip(CircleShape)
                .background(puckColor)
                .clickable(enabled = !isBusy, role = Role.Switch) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                }
                .semantics { contentDescription = accessibilityLabel }
                .testTag("master_toggle_button"),
            contentAlignment = Alignment.Center
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    color = iconColor,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(40.dp)
                )
            } else {
                Icon(
                    imageVector = if (isSilenced) {
                        Icons.Rounded.NotificationsOff
                    } else {
                        Icons.Rounded.Notifications
                    },
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(54.dp)
                )
            }
        }
    }
}

private fun friendlyStatusBadge(engine: ControlEngineType, isSilenced: Boolean): String = when {
    isSilenced -> "ACTIVE"
    engine != ControlEngineType.NONE -> "READY"
    else -> "ALLOW ACCESS"
}
