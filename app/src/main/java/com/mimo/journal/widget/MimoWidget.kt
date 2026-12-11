package com.mimo.journal.widget

import android.animation.ValueAnimator
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.currentState
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.mimo.journal.MimoActivity
import com.mimo.journal.MimoApplication
import com.mimo.journal.R
import com.mimo.journal.domain.Mood
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow

internal const val WIDGET_SOURCE = "com.mimo.journal.WIDGET_RECORD"

private val widgetMood = ActionParameters.Key<String>("mood")
private val widgetRequest = ActionParameters.Key<String>("request")
internal const val WIDGET_CONTINUE = "com.mimo.journal.WIDGET_CONTINUE"
internal const val WIDGET_ENTRY = "widget-entry-id"

private val lastSaved = stringPreferencesKey("last_saved")
private val nextRequest = stringPreferencesKey("next_request")

internal fun mimoWidgetCount(context: Context): Int =
    AppWidgetManager.getInstance(context)
        .getAppWidgetIds(ComponentName(context, MimoWidgetReceiver::class.java)).size

internal fun hasMimoWidget(context: Context): Boolean = mimoWidgetCount(context) > 0

internal fun requestMimoWidget(context: Context): Boolean = runCatching {
    val manager = AppWidgetManager.getInstance(context)
    if (!manager.isRequestPinAppWidgetSupported) return false
    val confirmed = PendingIntent.getBroadcast(context, 0,
        Intent(context, MimoWidgetPinnedReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
    manager.requestPinAppWidget(ComponentName(context, MimoWidgetReceiver::class.java), null, confirmed)
}.getOrDefault(false)

internal val widgetPinned = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
private val widgetWriteFailed = booleanPreferencesKey("widget_write_failed")

class MimoWidgetPinnedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                runCatching { MimoWidget().updateAll(context.applicationContext) }
                if (hasMimoWidget(context)) widgetPinned.tryEmit(Unit)
            } finally {
                pending.finish()
            }
        }
    }
}

private fun recordIntent(context: Context) =
    Intent(context, MimoActivity::class.java).setAction(WIDGET_SOURCE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

class MimoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = MimoWidget()
}

class MimoWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as MimoApplication
        val initialSettings = app.settings.flow.first()
        val request = UUID.randomUUID().toString()
        provideContent {
            val currentRequest = currentState<Preferences>()[nextRequest] ?: request
            val settings by app.settings.flow.collectAsState(initialSettings)
            val mood = if (!settings.lock) {
                val latest by remember(app) { app.repository.latestMoodFlow.catch { emit(null) } }
                    .collectAsState(null)
                latest
            } else null
            val state = currentState<Preferences>()
            WidgetContent(context, mood, settings.lock,
                currentRequest, state[lastSaved], state[widgetWriteFailed] == true)
        }
    }

    @Composable
    private fun WidgetContent(context: Context, mood: Mood?, locked: Boolean, request: String,
        savedId: String?, writeFailed: Boolean) {
        val open = actionStartActivity(recordIntent(context))
        val background = ColorProvider(Color(moodBackdrop(mood)))
        val size = LocalSize.current
        val minButtonWidth = maxOf(48f, 41f * context.resources.configuration.fontScale)
        val hasRoomForMoods = size.width >= (16f + 5 * minButtonWidth).dp && size.height >= 108.dp
        if (locked || !hasRoomForMoods) {
            val compactOpen = if (locked) open else actionStartActivity(QuickMoodActivity.intent(context))
            Box(
                modifier = GlanceModifier.fillMaxSize().background(background).clickable(compactOpen),
                contentAlignment = Alignment.Center
            ) {
                WidgetMascot(context, mood, GlanceModifier.fillMaxSize().padding(6.dp))
            }
            return
        }
        Column(GlanceModifier.fillMaxSize().background(background).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(GlanceModifier.size(52.dp).clickable(open)) {
                    WidgetMascot(context, mood, GlanceModifier.fillMaxSize())
                }
                if (writeFailed) {
                    Text("没记下来，再点一次", modifier = GlanceModifier.padding(horizontal = 8.dp),
                        style = TextStyle(color = ColorProvider(Color(0xFFFFF8FC)), fontSize = 13.sp))
                } else if (savedId != null) {
                    val continueIntent = recordIntent(context).setAction(WIDGET_CONTINUE)
                        .setData(Uri.fromParts("mimo-widget", savedId, null))
                        .putExtra(WIDGET_ENTRY, savedId)
                    Box(GlanceModifier.height(48.dp).padding(horizontal = 8.dp)
                        .clickable(actionStartActivity(continueIntent)), contentAlignment = Alignment.Center) {
                        Text("想聊一聊", style = TextStyle(
                            color = ColorProvider(Color(0xFFFFF8FC)),
                            fontSize = 13.sp
                        ))
                    }
                }
            }
            Row(GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Mood.entries.forEach { mood ->
                    Box(
                        GlanceModifier.defaultWeight().height(48.dp)
                            .clickable(actionRunCallback<RecordWidgetMood>(actionParametersOf(
                                widgetMood to mood.name, widgetRequest to request
                            ))),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(mood.label, style = TextStyle(
                            color = ColorProvider(Color(0xFFFFF8FC)),
                            fontSize = 13.sp
                        ))
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetMascot(context: Context, mood: Mood?, modifier: GlanceModifier) {
    val mascot = remember(context, mood) { mascotBitmap(context, mood) }
    if (ValueAnimator.areAnimatorsEnabled()) {
        val views = RemoteViews(context.packageName, R.layout.widget_mascot_motion).apply {
            setImageViewBitmap(R.id.widget_mascot_high, mascot)
            setImageViewBitmap(R.id.widget_mascot_low, mascot)
        }
        AndroidRemoteViews(views, modifier)
    } else {
        Image(ImageProvider(mascot), context.getString(R.string.widget_description),
            modifier, contentScale = ContentScale.Fit)
    }
}

class RecordWidgetMood : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val mood = Mood.entries.find { it.name == parameters[widgetMood] } ?: return
        val request = parameters[widgetRequest] ?: return
        val app = context.applicationContext as MimoApplication
        val saved = try {
            if (app.settings.flow.first().lock) return
            app.repository.saveMood(mood, request)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        updateAppWidgetState(context, glanceId) { preferences ->
            preferences[widgetWriteFailed] = saved == null
            if (saved != null && (preferences[nextRequest] == null || preferences[nextRequest] == request)) {
                preferences[lastSaved] = saved
                preferences[nextRequest] = UUID.randomUUID().toString()
            }
        }
        MimoWidget().updateAll(context)
    }
}
