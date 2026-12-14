package com.example.widget

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.MainActivity
import com.example.NothingDistractsApp
import com.example.R
import com.example.data.SettingsRepository
import com.example.model.ControlEngineType
import com.example.worker.FocusTimerScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val WIDGET_KEY_IS_SILENCED = booleanPreferencesKey("widget_is_silenced")
private val WIDGET_KEY_CONTROLLED_COUNT = intPreferencesKey("widget_controlled_count")
private val WIDGET_KEY_PROFILE_NAME = stringPreferencesKey("widget_profile_name")
private val WIDGET_KEY_SYNC_TICK = longPreferencesKey("widget_sync_tick")

private val WidgetObsidianBg = Color(0xFF161618)
private val WidgetNothingRedBg = Color(0xFFD71920)

/**
 * Single-tap background ActionCallback: toggles notification silencing directly from either
 * the 1x1 or 2x2 home screen widget WITHOUT opening the application.
 */
class ToggleNotificationsActionCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val app = context.applicationContext as? NothingDistractsApp ?: return
        val wasSilenced = app.settingsRepository.currentState().isSilenced
        val result = withContext(Dispatchers.IO) {
            app.controlEngine.toggleBlocking()
        }

        if (wasSilenced && !app.settingsRepository.currentState().isSilenced) {
            FocusTimerScheduler.cancel(context)
            app.settingsRepository.setFocusTimerEnd(null)
        }

        WidgetUpdater.updateAllWidgets(context)

        if (result.isTotalFailure || result.engineUsed == ControlEngineType.NONE) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, result.summaryMessage, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/**
 * Synchronizes Glance's per-widget Preferences state AND triggers an immediate RemoteViews
 * push for every placed 1x1 and 2x2 widget so background colors, icons, and counts always
 * flip instantaneously whether toggled from the widget or inside the app.
 */
object WidgetUpdater {
    suspend fun updateAllWidgets(context: Context) {
        try {
            val appContext = context.applicationContext
            val state = SettingsRepository.getInstance(appContext).currentState()
            val isSilenced = state.isSilenced
            val count = state.selectedPackages.size
            val profile = state.activeProfile?.name?.uppercase() ?: "SOCIAL MEDIA"
            val syncTick = System.nanoTime()

            val manager = GlanceAppWidgetManager(appContext)

            val smallWidget = NothingDistractsSmallWidget()
            manager.getGlanceIds(NothingDistractsSmallWidget::class.java).forEach { id ->
                updateAppWidgetState(appContext, PreferencesGlanceStateDefinition, id) { prefs ->
                    prefs.toMutablePreferences().apply {
                        this[WIDGET_KEY_IS_SILENCED] = isSilenced
                        this[WIDGET_KEY_CONTROLLED_COUNT] = count
                        this[WIDGET_KEY_PROFILE_NAME] = profile
                        this[WIDGET_KEY_SYNC_TICK] = syncTick
                    }
                }
                smallWidget.update(appContext, id)
            }

            val largeWidget = NothingDistractsLargeWidget()
            manager.getGlanceIds(NothingDistractsLargeWidget::class.java).forEach { id ->
                updateAppWidgetState(appContext, PreferencesGlanceStateDefinition, id) { prefs ->
                    prefs.toMutablePreferences().apply {
                        this[WIDGET_KEY_IS_SILENCED] = isSilenced
                        this[WIDGET_KEY_CONTROLLED_COUNT] = count
                        this[WIDGET_KEY_PROFILE_NAME] = profile
                        this[WIDGET_KEY_SYNC_TICK] = syncTick
                    }
                }
                largeWidget.update(appContext, id)
            }
        } catch (_: Throwable) {
            // Safe guard for unit tests or headless environments without AppWidgetManager
        }
    }
}

/**
 * Responsive 1x1 Nothing OS Hardware Toggle Widget.
 * - Live reactive state via SettingsRepository Flow + Glance Preferences sync tick
 * - Guaranteed instant color flip between Matte Obsidian (#161618) and Nothing Red (#D71920)
 * - 16-dot Nothing OS radial LED ring framing a crisp monochrome bell / crossed-out bell
 */
class NothingDistractsSmallWidget : GlanceAppWidget() {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = SettingsRepository.getInstance(context)
        val initial = repo.currentState()

        provideContent {
            val liveState by repo.stateFlow.collectAsState(initial = initial)
            // Read Glance state so explicit WidgetUpdater ticks always invalidate RemoteViews
            val glancePrefs = currentState<Preferences>()
            val syncTick = glancePrefs[WIDGET_KEY_SYNC_TICK] ?: 0L
            val isSilenced = liveState.isSilenced

            SmallWidgetContent(
                isSilenced = isSilenced,
                syncTick = syncTick
            )
        }
    }

    @Composable
    private fun SmallWidgetContent(
        isSilenced: Boolean,
        @Suppress("UNUSED_PARAMETER") syncTick: Long
    ) {
        val bgColor = if (isSilenced) WidgetNothingRedBg else WidgetObsidianBg
        val bgRes = if (isSilenced) R.drawable.widget_bg_silenced else R.drawable.widget_bg_allowed
        val iconRes = if (isSilenced) R.drawable.ic_bell_silenced else R.drawable.ic_bell_active
        val ringTint = ColorProvider(
            if (isSilenced) Color(0x99FFFFFF) else Color(0x3DFFFFFF)
        )
        val contentDesc = if (isSilenced) {
            "Notifications silenced. Tap to restore."
        } else {
            "Notifications allowed. Tap to silence."
        }

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .appWidgetBackground()
                .cornerRadius(28.dp)
                .background(ColorProvider(bgColor))
                .clickable(actionRunCallback<ToggleNotificationsActionCallback>()),
            contentAlignment = Alignment.Center
        ) {
            // Explicit Image layer guarantees launcher RemoteViews repaints background + machined rim
            Image(
                provider = ImageProvider(bgRes),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = GlanceModifier.fillMaxSize()
            )

            // Signature Nothing OS 16-dot radial LED ring
            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .padding(7.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_dot_ring),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(ringTint),
                    contentScale = ContentScale.Fit,
                    modifier = GlanceModifier.fillMaxSize()
                )

                // Crisp centered monochrome bell / crossed-out bell
                Image(
                    provider = ImageProvider(iconRes),
                    contentDescription = contentDesc,
                    colorFilter = ColorFilter.tint(ColorProvider(Color.White)),
                    modifier = GlanceModifier.size(26.dp)
                )
            }
        }
    }
}

class NothingDistractsSmallWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NothingDistractsSmallWidget()
}

/**
 * Responsive 2x2 Nothing OS Status & Toggle Widget.
 * - Guaranteed instant color flip between Matte Obsidian (#161618) and Nothing Red (#D71920)
 * - Circular hardware icon badge, bold controlled app counter, horizontal dot-matrix divider,
 *   and clear status/profile footer
 * - Single-tap anywhere toggles immediately without opening the app; tapping footer opens app
 */
class NothingDistractsLargeWidget : GlanceAppWidget() {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = SettingsRepository.getInstance(context)
        val initial = repo.currentState()
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        provideContent {
            val liveState by repo.stateFlow.collectAsState(initial = initial)
            // Read Glance state so explicit WidgetUpdater ticks always invalidate RemoteViews
            val glancePrefs = currentState<Preferences>()
            val syncTick = glancePrefs[WIDGET_KEY_SYNC_TICK] ?: 0L
            val isSilenced = liveState.isSilenced
            val controlledCount = liveState.selectedPackages.size
            val profileName = liveState.activeProfile?.name?.uppercase() ?: "SOCIAL MEDIA"

            LargeWidgetContent(
                isSilenced = isSilenced,
                controlledCount = controlledCount,
                profileName = profileName,
                openAppIntent = openAppIntent,
                syncTick = syncTick
            )
        }
    }

    @Composable
    private fun LargeWidgetContent(
        isSilenced: Boolean,
        controlledCount: Int,
        profileName: String,
        openAppIntent: Intent,
        @Suppress("UNUSED_PARAMETER") syncTick: Long
    ) {
        val bgColor = if (isSilenced) WidgetNothingRedBg else WidgetObsidianBg
        val bgRes = if (isSilenced) R.drawable.widget_bg_silenced else R.drawable.widget_bg_allowed
        val badgeRes = if (isSilenced) R.drawable.widget_badge_silenced else R.drawable.widget_badge_allowed
        val iconRes = if (isSilenced) R.drawable.ic_bell_silenced else R.drawable.ic_bell_active
        val primaryInk = ColorProvider(Color.White)
        val secondaryInk = ColorProvider(
            if (isSilenced) Color(0xE0FCE4E5) else Color(0xFF8E8E94)
        )
        val dividerTint = ColorProvider(
            if (isSilenced) Color(0x66FFFFFF) else Color(0x2EFFFFFF)
        )

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .appWidgetBackground()
                .cornerRadius(28.dp)
                .background(ColorProvider(bgColor))
                .clickable(actionRunCallback<ToggleNotificationsActionCallback>())
        ) {
            // Explicit Image layer guarantees launcher RemoteViews repaints background + machined rim
            Image(
                provider = ImageProvider(bgRes),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = GlanceModifier.fillMaxSize()
            )

            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalAlignment = Alignment.Top,
                horizontalAlignment = Alignment.Start
            ) {
                // Top Row: Circular Hardware Bell Badge + Bold Controlled App Count
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = GlanceModifier.size(42.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            provider = ImageProvider(badgeRes),
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = GlanceModifier.fillMaxSize()
                        )
                        Image(
                            provider = ImageProvider(iconRes),
                            contentDescription = if (isSilenced) "Notifications silenced" else "Notifications allowed",
                            colorFilter = ColorFilter.tint(primaryInk),
                            modifier = GlanceModifier.size(21.dp)
                        )
                    }

                    Spacer(modifier = GlanceModifier.defaultWeight())

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = String.format("%02d", controlledCount),
                            style = TextStyle(
                                color = primaryInk,
                                fontSize = 25.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        )
                        Text(
                            text = "APPS",
                            style = TextStyle(
                                color = secondaryInk,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        )
                    }
                }

                Spacer(modifier = GlanceModifier.defaultWeight())

                // Signature Nothing OS Horizontal Dot-Matrix Divider
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_dot_divider),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(dividerTint),
                    contentScale = ContentScale.FillBounds,
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .height(5.dp)
                )

                Spacer(modifier = GlanceModifier.height(10.dp))

                // Crisp Status Headline
                Text(
                    text = if (isSilenced) "SILENCED" else "ALLOWED",
                    style = TextStyle(
                        color = primaryInk,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    maxLines = 1
                )

                Spacer(modifier = GlanceModifier.height(2.dp))

                // Profile Footer (tapping footer opens app to edit selection)
                Text(
                    text = profileName,
                    style = TextStyle(
                        color = secondaryInk,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.clickable(actionStartActivity(openAppIntent))
                )
            }
        }
    }
}

class NothingDistractsLargeWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NothingDistractsLargeWidget()
}
