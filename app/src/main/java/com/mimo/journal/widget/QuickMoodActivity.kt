package com.mimo.journal.widget

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.glance.appwidget.updateAll
import com.mimo.journal.MimoActivity
import com.mimo.journal.MimoApplication
import com.mimo.journal.data.newId
import com.mimo.journal.domain.Mood
import com.mimo.journal.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class QuickMoodActivity : ComponentActivity() {
    private val app get() = application as MimoApplication
    private var savedEntry by mutableStateOf<String?>(null)
    private var mood by mutableStateOf<Mood?>(null)
    private var feedbackUntil by mutableLongStateOf(0L)
    private var ready by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private lateinit var request: String
    private var settingsCheck: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        request = savedInstanceState?.getString("request") ?: newId()
        savedEntry = savedInstanceState?.getString("entry")
        mood = savedInstanceState?.getString("mood")?.let(Mood::valueOf)
        feedbackUntil = savedInstanceState?.getLong("face-until") ?: 0L
        setContent {
            MimoTheme {
                val face by produceState<Mood?>(null, feedbackUntil) {
                    val timeLeft = feedbackUntil - SystemClock.elapsedRealtime()
                    if (timeLeft > 0) {
                        value = mood
                        delay(timeLeft)
                    }
                    value = null
                }
                val panelColor by animateColorAsState(
                    if (savedEntry == null) Panel else lerp(Panel, Color(moodBackdrop(mood)), .65f),
                    label = "mood panel color"
                )
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .34f))
                    .safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.Center) {
                    Surface(Modifier.widthIn(max = 440.dp).fillMaxWidth(), shape = CardShape,
                        color = panelColor, contentColor = Ink) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Doll(face, Modifier.fillMaxWidth().height(94.dp), animated = true)
                            val entry = savedEntry
                            when {
                                entry != null && ready -> {
                                    Titled("已记录", mood?.label)
                                    Action("想聊一聊", Modifier.fillMaxWidth(), icon = "chat") { openJournal(entry) }
                                    QuietAction("就到这里", Modifier.fillMaxWidth(), icon = "check", onClick = ::finish)
                                }
                                ready -> {
                                    Titled("此刻，是什么心情？")
                                    MoodChoices(isEnabled = { !busy && (mood == null || mood == it) }, onMood = ::save)
                                    if (busy) CircularProgressIndicator(Modifier.size(28.dp))
                                    if (failed) Text("记录失败，请重试", color = MaterialTheme.colorScheme.error)
                                    QuietAction("关闭", Modifier.fillMaxWidth(), !busy, onClick = ::finish)
                                }
                                else -> CircularProgressIndicator()
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        showing.value = true
        settingsCheck = lifecycleScope.launch {
            try {
                app.settings.flow.collect { settings ->
                    if (settings.lock || isDeviceLocked()) openJournal()
                    else ready = true
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                openJournal()
            }
        }
    }

    override fun onStop() {
        settingsCheck?.cancel()
        ready = false
        showing.value = false
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("request", request)
        outState.putString("entry", savedEntry)
        outState.putString("mood", mood?.name)
        outState.putLong("face-until", feedbackUntil)
        super.onSaveInstanceState(outState)
    }

    private fun isDeviceLocked() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun save(choice: Mood) {
        if (busy || !ready || savedEntry != null) return
        busy = true
        failed = false
        val selected = mood ?: choice.also { mood = it }
        lifecycleScope.launch {
            try {
                if (app.settings.flow.first().lock || isDeviceLocked()) {
                    openJournal()
                    return@launch
                }
                savedEntry = app.repository.saveMood(selected, request)
                feedbackUntil = SystemClock.elapsedRealtime() + MOOD_FACE_DURATION_MS
                FloatingDollService.showMoodFeedback(selected, feedbackUntil)
                runCatching { MimoWidget().updateAll(this@QuickMoodActivity) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    private fun openJournal(entry: String? = null) {
        if (isFinishing) return
        startActivity(Intent(this, MimoActivity::class.java)
            .setAction(if (entry == null) WIDGET_SOURCE else WIDGET_CONTINUE)
            .putExtra(WIDGET_ENTRY, entry)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    companion object {
        private val showing = MutableStateFlow(false)
        internal val visible = showing.asStateFlow()

        internal fun intent(context: Context) = Intent(context, QuickMoodActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        internal fun open(context: Context) {
            context.startActivity(intent(context))
        }
    }
}
