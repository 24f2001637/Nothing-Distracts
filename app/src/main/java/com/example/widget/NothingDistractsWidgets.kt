package com.example.widget

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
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

/**
 * Single-tap background ActionCallback: toggles notification blocking directly from either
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

        // Provide concise honest feedback if toggle could not complete (never simulate success)
        if (result.isTotalFailure || result.engineUsed == ControlEngineType.NONE) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, result.summaryMessage, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

object WidgetUpdater {
    suspend fun updateAllWidgets(context: Context) {
        try {
            NothingDistractsSmallWidget().updateAll(context.applicationContext)
            NothingDistractsLargeWidget().updateAll(context.applicationContext)
        } catch (_: Throwable) {
            // Safe guard for unit tests or systems without AppWidgetManager
        }
    }
}

/**
 * Responsive 1x1 Nothing OS Home Screen Widget.
 * - Bell icon when notifications are enabled
 * - Crossed-out bell icon + Nothing Red (#D71920) container when blocking is active
 * - Single-tap toggle without launching the app
 */
class NothingDistractsSmallWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = SettingsRepository.getInstance(context).currentState()
        val isSilenced = state.isSilenced

        provideContent {
            SmallWidgetContent(isSilenced = isSilenced)
        }
    }

    @Composable
    private fun SmallWidgetContent(isSilenced: Boolean) {
        val bgRes = if (isSilenced) R.drawable.widget_bg_silenced else R.drawable.widget_bg_allowed
        val iconRes = if (isSilenced) R.drawable.ic_bell_silenced else R.drawable.ic_bell_active
        val contentDesc = if (isSilenced) {
            "Notifications silenced. Tap to restore."
        } else {
            "Notifications allowed. Tap to silence."
        }

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ImageProvider(bgRes))
                .clickable(actionRunCallback<ToggleNotificationsActionCallback>())
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(iconRes),
                contentDescription = contentDesc,
                colorFilter = ColorFilter.tint(ColorProvider(Color.White)),
                modifier = GlanceModifier.size(30.dp)
            )
        }
    }
}

class NothingDistractsSmallWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NothingDistractsSmallWidget()
}

/**
 * Responsive 2x2 Nothing OS Home Screen Widget.
 * - Single-tap notification toggle without opening the app
 * - Displays bell / crossed-out bell icon, Nothing Red accent when silenced,
 *   active profile name, and exact number of controlled applications
 */
class NothingDistractsLargeWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = SettingsRepository.getInstance(context).currentState()
        val isSilenced = state.isSilenced
        val controlledCount = state.selectedPackages.size
        val profileName = state.activeProfile?.name?.uppercase() ?: "SOCIAL MEDIA"
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        provideContent {
            LargeWidgetContent(
                isSilenced = isSilenced,
                controlledCount = controlledCount,
                profileName = profileName,
                openAppIntent = openAppIntent
            )
        }
    }

    @Composable
    private fun LargeWidgetContent(
        isSilenced: Boolean,
        controlledCount: Int,
        profileName: String,
        openAppIntent: Intent
    ) {
        val bgRes = if (isSilenced) R.drawable.widget_bg_silenced else R.drawable.widget_bg_allowed
        val iconRes = if (isSilenced) R.drawable.ic_bell_silenced else R.drawable.ic_bell_active
        val primaryInk = ColorProvider(Color.White)
        val secondaryInk = ColorProvider(
            if (isSilenced) Color(0xFFE8D5D6) else Color(0xFF9A9AA0)
        )

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ImageProvider(bgRes))
                .clickable(actionRunCallback<ToggleNotificationsActionCallback>())
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalAlignment = Alignment.Start
        ) {
            // Top Row: Bell Icon + Controlled App Count
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    provider = ImageProvider(iconRes),
                    contentDescription = if (isSilenced) "Notifications silenced" else "Notifications allowed",
                    colorFilter = ColorFilter.tint(primaryInk),
                    modifier = GlanceModifier.size(30.dp)
                )
                Spacer(modifier = GlanceModifier.defaultWeight())
                Text(
                    text = String.format("%02d", controlledCount),
                    style = TextStyle(
                        color = primaryInk,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                )
            }

            Spacer(modifier = GlanceModifier.defaultWeight())

            // Status Headline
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

            // Footer: Controlled Apps Count & Profile (tap footer to open app if needed)
            Text(
                text = "$controlledCount APPS • $profileName",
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

class NothingDistractsLargeWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NothingDistractsLargeWidget()
}
