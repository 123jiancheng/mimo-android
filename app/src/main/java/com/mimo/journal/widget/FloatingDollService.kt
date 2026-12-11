package com.mimo.journal.widget

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.mimo.journal.MimoActivity
import com.mimo.journal.MimoApplication
import com.mimo.journal.R
import com.mimo.journal.domain.Mood
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal fun canShowFloatingDoll(context: Context): Boolean {
    if (Settings.canDrawOverlays(context)) return true
    if (Build.VERSION.SDK_INT != Build.VERSION_CODES.O) return false
    // Android 8.0 can return a stale result after the system grants the overlay app-op.
    return context.getSystemService(AppOpsManager::class.java).checkOpNoThrow(
        AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, Process.myUid(), context.packageName
    ) == AppOpsManager.MODE_ALLOWED
}

internal const val MOOD_FACE_DURATION_MS = 3_000L

class FloatingDollService : Service() {
    private data class FacePulse(val mood: Mood, val expiresAt: Long)

    internal companion object {
        private const val CHANNEL = "floating-doll"
        private const val STOP = "com.mimo.journal.STOP_FLOATING_DOLL"
        val running = MutableStateFlow(false)
        val appVisible = MutableStateFlow(false)
        private val facePulse = MutableStateFlow<FacePulse?>(null)

        fun showMoodFeedback(mood: Mood, expiresAt: Long) {
            if (running.value) facePulse.value = FacePulse(mood, expiresAt)
        }

        fun start(context: Context): Boolean = runCatching {
            ContextCompat.startForegroundService(context, Intent(context, FloatingDollService::class.java))
            context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            Log.w("MimoDesktop", "Floating start failed: ${it.javaClass.simpleName}")
        }.isSuccess

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingDollService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val manager by lazy {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val windowContext = if (Build.VERSION.SDK_INT >= 30 && display != null) {
            createDisplayContext(display)
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else this
        windowContext.getSystemService(WindowManager::class.java)
    }
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val ops by lazy { getSystemService(AppOpsManager::class.java) }
    private val app get() = application as MimoApplication
    private var shown: View? = null
    private var motion: ObjectAnimator? = null
    private var x: Int? = null
    private var y: Int? = null
    private var tintMood: Mood? = null
    private var faceMood: Mood? = null
    private var screenOn = true
    private var started = false

    private val permissionWatcher = AppOpsManager.OnOpChangedListener { _, _ ->
        scope.launch { if (!canShowFloatingDoll(this@FloatingDollService)) stopSelf() }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOn = intent.action != Intent.ACTION_SCREEN_OFF
            refreshVisibility()
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP || !canShowFloatingDoll(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (started) return START_NOT_STICKY
        startNotification()
        started = true
        running.value = true
        ops.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, permissionWatcher)
        val filters = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filters, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            combine(appVisible, QuickMoodActivity.visible, app.settings.flow, app.repository.latestMoodFlow, facePulse) {
                _, _, settings, latest, pulse ->
                latest.takeUnless { settings.lock } to pulse?.mood.takeUnless { settings.lock }
            }.collect { (tint, face) ->
                if (tintMood != tint || faceMood != face) removeWindow()
                tintMood = tint
                faceMood = face
                refreshVisibility()
            }
        }
        scope.launch {
            facePulse.collectLatest { pulse ->
                if (pulse != null) {
                    delay((pulse.expiresAt - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                    facePulse.compareAndSet(pulse, null)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startNotification() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "悬浮晴天娃娃", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(this, 0, Intent(this, FloatingDollService::class.java).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val note = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.mimo_mark)
            .setContentTitle("晴天娃娃正在悬浮")
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(R.drawable.mimo_mark, "收起娃娃", stop)
            .build()
        ServiceCompat.startForeground(this, 31, note,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
    }

    private fun refreshVisibility() {
        if (!canShowFloatingDoll(this)) {
            stopSelf()
        } else if (!screenOn || appVisible.value || QuickMoodActivity.visible.value || keyguard.isKeyguardLocked) {
            removeWindow()
        } else if (shown == null) {
            mascot()
        }
    }

    private fun mascot() {
        val size = dp(76)
        val layout = layoutParams(size, size)
        val frame = FrameLayout(this).apply {
            contentDescription = "晴天娃娃，点一下记心情"
            setOnClickListener { QuickMoodActivity.open(this@FloatingDollService) }
            setOnLongClickListener { stopSelf(); true }
        }
        val image = ImageView(this).apply {
            setImageBitmap(mascotBitmap(this@FloatingDollService, faceMood))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(moodBackdrop(tintMood))
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        frame.addView(image, FrameLayout.LayoutParams(dp(66), dp(66), Gravity.CENTER))
        bindDrag(frame, layout)
        if (attach(frame, layout) && ValueAnimator.areAnimatorsEnabled()) {
            motion = ObjectAnimator.ofFloat(image, View.TRANSLATION_Y, 0f, -dp(4).toFloat()).apply {
                duration = 1700
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }
    }

    private fun bindDrag(view: View, params: WindowManager.LayoutParams) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var held = false
        val hold = Runnable { held = true; view.performLongClick() }
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    held = false
                    view.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop) {
                        moved = true
                        view.removeCallbacks(hold)
                    }
                    if (moved && !held && shown == view) {
                        val (w, h) = screenSize()
                        params.x = (startX + dx.roundToInt()).coerceIn(0, (w - params.width).coerceAtLeast(0))
                        params.y = (startY + dy.roundToInt()).coerceIn(0, (h - params.height - dp(32)).coerceAtLeast(0))
                        x = params.x
                        y = params.y
                        manager.updateViewLayout(view, params)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    view.removeCallbacks(hold)
                    if (!moved && !held) view.performClick()
                }
                MotionEvent.ACTION_CANCEL -> view.removeCallbacks(hold)
            }
            true
        }
    }

    private fun attach(view: View, params: WindowManager.LayoutParams): Boolean {
        removeWindow()
        if (!canShowFloatingDoll(this)) {
            stopSelf()
            return false
        }
        return try {
            manager.addView(view, params)
            shown = view
            true
        } catch (_: RuntimeException) {
            stopSelf()
            false
        }
    }

    private fun removeWindow() {
        motion?.cancel()
        motion = null
        shown?.let { manager.removeViewImmediate(it) }
        shown = null
    }

    private fun layoutParams(width: Int, height: Int): WindowManager.LayoutParams {
        val (w, h) = screenSize()
        return WindowManager.LayoutParams(width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT).apply {
            title = "MIMO floating doll"
            gravity = Gravity.TOP or Gravity.LEFT
            x = (this@FloatingDollService.x ?: (w - width - dp(8))).coerceIn(0, (w - width).coerceAtLeast(0))
            y = (this@FloatingDollService.y ?: h / 3).coerceIn(0, (h - height - dp(32)).coerceAtLeast(0))
        }
    }

    @Suppress("DEPRECATION")
    private fun screenSize(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= 30) {
            val bounds = manager.currentWindowMetrics.bounds
            return bounds.width() to bounds.height()
        }
        val size = android.graphics.Point()
        manager.defaultDisplay.getSize(size)
        return size.x to size.y
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        removeWindow()
        refreshVisibility()
    }

    override fun onDestroy() {
        if (started) {
            unregisterReceiver(screenReceiver)
            ops.stopWatchingMode(permissionWatcher)
        }
        scope.cancel()
        removeWindow()
        running.value = false
        facePulse.value = null
        super.onDestroy()
    }
}
