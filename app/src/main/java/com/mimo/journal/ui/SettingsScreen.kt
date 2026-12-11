package com.mimo.journal.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mimo.journal.MimoViewModel
import com.mimo.journal.data.Settings
import com.mimo.journal.widget.requestMimoWidget
import com.mimo.journal.widget.mimoWidgetCount
import com.mimo.journal.widget.widgetPinned
import com.mimo.journal.widget.FloatingDollService
import com.mimo.journal.widget.QuickMoodActivity
import com.mimo.journal.widget.canShowFloatingDoll
import kotlinx.coroutines.delay

@Composable
internal fun SettingsScreen(settings: Settings, busy: Boolean, model: MimoViewModel,
    authenticate: (() -> Unit) -> Unit
) {
    val context = LocalContext.current
    var dialog by rememberSaveable { mutableStateOf("") }
    var waitingForOverlay by rememberSaveable { mutableStateOf(false) }
    var visitedOverlaySettings by rememberSaveable { mutableStateOf(false) }
    var overlayReturned by remember { mutableStateOf(false) }
    val floating by FloatingDollService.running.collectAsStateWithLifecycle()
    val startFloating = {
        if (!FloatingDollService.start(context)) dialog = "float-unavailable"
    }
    val completePermission = { granted: Boolean ->
        if (waitingForOverlay) {
            waitingForOverlay = false
            visitedOverlaySettings = false
            overlayReturned = false
            if (granted) startFloating() else dialog = "float-unavailable"
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        if (waitingForOverlay) visitedOverlaySettings = true
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (waitingForOverlay && visitedOverlaySettings) overlayReturned = true
    }
    LaunchedEffect(overlayReturned) {
        if (!overlayReturned) return@LaunchedEffect
        // The settings screen can resume this activity before its permission update is visible.
        repeat(10) {
            delay(150)
            if (canShowFloatingDoll(context)) {
                completePermission(true)
                return@LaunchedEffect
            }
        }
        completePermission(false)
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        it?.let { uri -> model.export(null, uri) }
    }

    PageColumn {
        Glass {
            SettingToggle("回声来信", "发送后，在这台设备的其他记录里找相似的经历。", settings.echo, !busy) {
                if (it) dialog = "echo" else model.setEcho(false)
            }
            HorizontalDivider(color = Border, thickness = 2.dp)
            QuietAction("添加桌面娃娃", Modifier.fillMaxWidth(), !busy, icon = "add") {
                dialog = "widget"
            }
            SettingToggle("悬浮晴天娃娃", "开启后，娃娃也可能显示在其他应用上方。可随时关闭。", floating, !busy) {
                if (it) dialog = "float" else FloatingDollService.stop(context)
            }
            QuietAction("在应用内快速记录", Modifier.fillMaxWidth(), !busy, icon = "record") {
                QuickMoodActivity.open(context)
            }
            HorizontalDivider(color = Border, thickness = 2.dp)
            SettingToggle("应用锁", "使用设备锁解锁日记。", settings.lock, !busy) {
                val enable = it
                authenticate { model.setLock(enable) }
            }
        }
        Glass {
            QuietAction("导出记录", Modifier.fillMaxWidth(), !busy, icon = "export") { dialog = "export" }
            QuietAction("清空本机记录", Modifier.fillMaxWidth(), !busy, icon = "delete", destructive = true) { dialog = "clear" }
        }
    }
    when (dialog) {
        "echo" -> Confirm("开启回声来信？",
            "每次成功保存一条倾诉后，MIMO 会在此设备查找近 180 天的相似经历。你可以随时关闭。",
            "开启", { dialog = "" }) { model.setEcho(true); dialog = "" }
        "widget" -> FirstWidgetGuide { dialog = "" }
        "float" -> MimoDialog(
            onDismissRequest = { dialog = "" },
            icon = { MimoIcon("record", Brand) },
            title = { Text("让娃娃陪在屏幕上") },
            text = {
                Text(if (Build.VERSION.SDK_INT >= 30)
                    "点一下娃娃就能记心情。进入系统设置后，选择 MIMO 并允许显示在其他应用上方，返回就会开启。"
                else "点一下娃娃就能记心情。允许 MIMO 显示在其他应用上方，返回就会开启。")
            },
            confirmButton = {
                Action(if (canShowFloatingDoll(context)) "开启悬浮" else "去授权", icon = "settings") {
                    dialog = ""
                    if (canShowFloatingDoll(context)) startFloating()
                    else {
                        waitingForOverlay = true
                        val specific = Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}"))
                        runCatching { context.startActivity(specific) }
                            .recoverCatching {
                                context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION))
                            }
                            .onFailure {
                                Log.w("MimoDesktop", "Overlay settings unavailable: ${it.javaClass.simpleName}")
                                completePermission(false)
                            }
                    }
                }
            },
            dismissButton = { QuietAction("暂时不用") { dialog = "" } }
        )
        "float-unavailable" -> MimoDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("也可以在 MIMO 里点娃娃") },
            text = { Text("桌面悬浮还没开启。你可以直接用同一个心情面板。") },
            confirmButton = { Action("在应用内使用", icon = "record") {
                dialog = ""
                QuickMoodActivity.open(context)
            } },
            dismissButton = { QuietAction("暂时不用") { dialog = "" } }
        )
        "export" -> Confirm("导出记录", exportNote, "选择保存位置", { dialog = "" }) {
            dialog = ""
            export.launch("mimo-records.json")
        }
        "clear" -> Confirm("清空本机记录？", "所有心情、倾诉与补记将从本机移除。已导出的文件由你保管。",
            "清空", { dialog = "" }) { model.clear { dialog = "" } }
    }
}

@Composable
private fun SettingToggle(label: String, detail: String, checked: Boolean, enabled: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(detail, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onChange, enabled = enabled)
    }
}


private enum class WidgetGuidePage { INTRO, WAITING, MANUAL, ADDED }

@Composable
internal fun FirstWidgetGuide(done: () -> Unit) {
    val context = LocalContext.current
    var page by rememberSaveable { mutableStateOf(WidgetGuidePage.INTRO) }
    var before by rememberSaveable { mutableIntStateOf(0) }

    val checkBinding = {
        if (page != WidgetGuidePage.INTRO && mimoWidgetCount(context) > before) {
            page = WidgetGuidePage.ADDED
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { checkBinding() }
    LaunchedEffect(Unit) { widgetPinned.collect { checkBinding() } }
    LaunchedEffect(page) {
        if (page == WidgetGuidePage.WAITING) {
            repeat(12) {
                checkBinding()
                if (page == WidgetGuidePage.ADDED) return@LaunchedEffect
                delay(500)
            }
            if (page == WidgetGuidePage.WAITING) page = WidgetGuidePage.MANUAL
        }
    }

    val openDesktop = {
        context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    val request = {
        before = mimoWidgetCount(context)
        page = if (requestMimoWidget(context)) WidgetGuidePage.WAITING else WidgetGuidePage.MANUAL
    }
    val (title, body) = when (page) {
        WidgetGuidePage.INTRO -> "把晴天娃娃放到桌面？" to
            "在桌面点娃娃就能记心情。小组件只占一小块位置，添加时请确认桌面弹出的提示。"
        WidgetGuidePage.WAITING -> "等桌面确认添加" to
            "请在桌面的提示里点「添加」。确认后，如果当前桌面页没看见，可以左右滑动找找。"
        WidgetGuidePage.MANUAL -> "到桌面放置晴天娃娃" to
            "长按桌面空白处，打开「小组件」或「桌面卡片」，找到 MIMO，再拖到有空位的桌面页。"
        WidgetGuidePage.ADDED -> "晴天娃娃已添加" to
            "去桌面看看。当前一页没看到时，可以左右滑动，确认它是不是放到了另一页。"
    }
    MimoDialog(
        onDismissRequest = done,
        icon = { MimoIcon(if (page == WidgetGuidePage.ADDED) "check" else "add", Brand) },
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            when (page) {
                WidgetGuidePage.INTRO -> Action("添加到桌面", icon = "add", onClick = request)
                WidgetGuidePage.WAITING -> Action("手动添加", icon = "add") { page = WidgetGuidePage.MANUAL }
                WidgetGuidePage.MANUAL, WidgetGuidePage.ADDED -> Action("去桌面看看", icon = "check") {
                    openDesktop()
                    done()
                }
            }
        },
        dismissButton = {
            QuietAction(if (page == WidgetGuidePage.ADDED) "完成" else "以后再说", onClick = done)
        }
    )
}
