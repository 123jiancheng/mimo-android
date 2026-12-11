package com.mimo.journal.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mimo.journal.MimoViewModel
import com.mimo.journal.data.newId
import com.mimo.journal.domain.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayFormat = DateTimeFormatter.ofPattern("M月d日", Locale.SIMPLIFIED_CHINESE)
private val timeFormat = DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm", Locale.SIMPLIFIED_CHINESE)
private fun localTime(time: Long, zone: String) = Instant.ofEpochMilli(time).atZone(ZoneId.of(zone))
internal fun date(time: Long, zone: String) = localTime(time, zone).format(timeFormat)

@Composable
internal fun EntryUnavailable(journal: Result<List<Entry>>?) {
    PageColumn {
        when {
            journal == null -> CircularProgressIndicator()
            journal.isFailure -> Titled("暂时无法读取日记", "如果设备密钥已失效，可以在设置中清空本机记录后重新开始。")
            else -> Titled("这条记录已无法打开")
        }
    }
}

@Composable
internal fun JournalScreen(journal: Result<List<Entry>>?, query: String, updateSearch: (String) -> Unit,
    open: (String, String?) -> Unit
) {
    if (journal?.isSuccess != true) {
        EntryUnavailable(journal)
        return
    }
    val entries = journal.getOrThrow()
    val hits = remember(entries, query) { searchJournal(entries, query) }
    val focus = LocalFocusManager.current
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val compact = maxHeight < 240.dp
        Column(Modifier.widthIn(max = 590.dp).fillMaxSize().padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!compact) Titled("回看", "你留下的心情和心事")
            OutlinedTextField(query, updateSearch, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("搜索记录") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }), trailingIcon = {
                    if (query.isNotEmpty()) TextButton({ updateSearch("") }) { Text("清除") }
                })
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 14.dp)) {
                if (hits.isEmpty()) item {
                    Text(if (query.isBlank()) "还没有记录。" else "没有找到相关记录。", color = Muted)
                }
                itemsIndexed(hits, key = { _, item -> "${item.entry.id}:${item.field?.anchor.orEmpty()}" }) { index, hit ->
                    val time = localTime(hit.entry.time, hit.entry.zone)
                    val previousDay = hits.getOrNull(index - 1)?.entry
                        ?.let { localTime(it.time, it.zone).toLocalDate() }
                    if (query.isBlank() && time.toLocalDate() != previousDay) {
                        Text(time.format(dayFormat), Modifier.padding(bottom = 6.dp), color = Muted,
                            style = MaterialTheme.typography.labelLarge)
                    }
                    Glass(Modifier.clickable(role = Role.Button) { open(hit.entry.id, hit.field?.anchor) }) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            MoodOrb(hit.entry.mood)
                            Column(Modifier.weight(1f)) {
                                Text(hit.entry.mood.label, fontWeight = FontWeight.SemiBold)
                                Text(date(hit.entry.time, hit.entry.zone), color = Muted,
                                    style = MaterialTheme.typography.labelSmall)
                                hit.field?.let { Text("命中 · ${it.label}", color = Mint) }
                                val summary = hit.field?.text ?: hit.entry.fields().firstOrNull()?.text
                                if (!summary.isNullOrBlank()) Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DetailScreen(
    entry: Entry, anchor: String?, model: MimoViewModel, back: () -> Unit,
    openEcho: (String) -> Unit
) {
    val busy by model.busy.collectAsStateWithLifecycle()
    val fields = entry.fields()
    val list = rememberLazyListState()
    LaunchedEffect(anchor, fields) {
        val index = fields.indexOfFirst { it.anchor == anchor }
        if (index >= 0) list.scrollToItem(index + 1)
    }
    var dialog by remember { mutableStateOf("") }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        it?.let { uri -> model.export(entry.id, uri) }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 590.dp).fillMaxSize(), state = list, contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Glass(if (anchor == "mood") Modifier.border(3.dp, Brand, CardShape) else Modifier) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        MoodOrb(entry.mood)
                        Column { Titled(entry.mood.label, date(entry.time, entry.zone)) }
                    }
                }
            }
            itemsIndexed(fields, key = { _, field -> field.anchor }) { _, field ->
                Glass(if (field.anchor == anchor) Modifier.border(3.dp, Brand, CardShape) else Modifier) {
                    Quote(field.label, field.text)
                }
            }
            if (entry.receivedEchoes.isNotEmpty()) {
                item { Text("收到的回声", style = MaterialTheme.typography.titleMedium) }
                items(entry.receivedEchoes.sortedByDescending { it.time }, key = { "echo:${it.id}" }) { echo ->
                    Glass {
                        Text(date(echo.time, entry.zone), color = Muted)
                        QuietAction("查看回声来信", Modifier.fillMaxWidth(), !busy, icon = "mail") {
                            openEcho(echo.id)
                        }
                    }
                }
            }
            item {
                Glass {
                    QuietAction("更正心情", Modifier.fillMaxWidth(), !busy, icon = "edit") { dialog = "mood" }
                    if (entry.thought != null) {
                        QuietAction("编辑心事", Modifier.fillMaxWidth(), !busy, icon = "edit") { dialog = "thought" }
                    }
                    if (entry.experience.isNotBlank()) {
                        QuietAction("补一句后来", Modifier.fillMaxWidth(), !busy, icon = "add") { dialog = "follow" }
                    }
                }
            }
            item {
                Glass {
                    QuietAction("导出记录", Modifier.fillMaxWidth(), !busy, icon = "export") { dialog = "export" }
                    QuietAction("删除记录", Modifier.fillMaxWidth(), !busy, icon = "delete", destructive = true) {
                        dialog = "delete"
                    }
                }
            }
        }
    }
    when (dialog) {
        "mood" -> MimoDialog(onDismissRequest = { dialog = "" }, title = { Text("更正心情") },
            text = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Mood.entries.forEach { mood ->
                        QuietAction(mood.label, enabled = !busy) {
                            model.correctMood(entry, mood)
                            dialog = ""
                        }
                    }
                }
            }, confirmButton = { TextButton({ dialog = "" }) { Text("取消") } })
        "thought" -> EditThoughtDialog(entry, model, busy) { dialog = "" }
        "follow" -> FollowUpDialog(entry, model, busy) { dialog = "" }
        "export" -> Confirm("导出这条记录", exportNote, "选择保存位置", { dialog = "" }) {
            dialog = ""
            export.launch("mimo-record.json")
        }
        "delete" -> Confirm("删除这条记录？", "这条记录及相关内容会从本机移除。", "删除", { dialog = "" }) {
            model.delete(entry.id) { dialog = ""; back() }
        }
    }
}

@Composable
private fun EditThoughtDialog(entry: Entry, model: MimoViewModel, busy: Boolean, dismiss: () -> Unit) {
    var text by remember { mutableStateOf(entry.thought.orEmpty()) }
    MimoDialog(onDismissRequest = dismiss, title = { Text("编辑心事") },
        text = { DiaryField(text, "心事", !busy) { text = it } },
        confirmButton = {
            TextButton({ model.editThought(entry, text, dismiss) }, enabled = !busy) { Text("保存") }
        }, dismissButton = { TextButton(dismiss) { Text("取消") } })
}

@Composable
private fun FollowUpDialog(entry: Entry, model: MimoViewModel, busy: Boolean, dismiss: () -> Unit) {
    val request = remember { newId() }
    var kind by remember { mutableStateOf(FollowKind.UNSURE) }
    var text by remember { mutableStateOf("") }
    MimoDialog(onDismissRequest = dismiss, title = { Text("补一句后来") },
        text = {
            Column(Modifier.verticalScrollForDialog(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FollowKind.entries.forEach {
                        FilterChip(kind == it, { kind = it }, { Text(it.label) }, enabled = !busy)
                    }
                }
                DiaryField(text, "后来发生了什么？（选填）", !busy) { text = it }
            }
        },
        confirmButton = {
            TextButton({ model.followUp(entry, request, kind, text, dismiss) },
                enabled = !busy && (text.isBlank() || text.canSave())) { Text("保存") }
        }, dismissButton = { TextButton(dismiss) { Text("取消") } })
}

@Composable
private fun Modifier.verticalScrollForDialog() =
    this.then(Modifier.heightIn(max = 300.dp)).verticalScroll(rememberScrollState())

internal const val exportNote = "导出的 JSON 可直接阅读。文件会保存到你选择的位置，请自行保管。"

@Composable
internal fun Confirm(title: String, body: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) {
    MimoDialog(onDismissRequest = dismiss, title = { Text(title) }, text = { Text(body) },
        confirmButton = { TextButton(confirm) { Text(action) } },
        dismissButton = { TextButton(dismiss) { Text("取消") } })
}
