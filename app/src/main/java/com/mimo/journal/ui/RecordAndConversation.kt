package com.mimo.journal.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mimo.journal.MimoViewModel
import com.mimo.journal.Reading
import com.mimo.journal.data.newId
import com.mimo.journal.domain.*

@Composable
internal fun PageColumn(
    modifier: Modifier = Modifier,
    centered: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 590.dp).fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

@Composable
internal fun RecordScreen(busy: Boolean, greeting: Int, onMood: (Mood) -> Unit, onExample: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val heroHeight = (maxHeight * .48f).coerceIn(148.dp, 280.dp)
        PageColumn(centered = true) {
            Doll(null, Modifier.fillMaxWidth().height(heroHeight), animated = true, greeting = greeting)
            Text("此刻，是什么心情？", style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text("点一下就记下，想写再写。", color = Muted, textAlign = TextAlign.Center)
            MoodChoices(isEnabled = { !busy }, onMood = onMood)
            TextButton(onExample, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                MimoIcon("star", Brand, Modifier.padding(end = 5.dp))
                Text("试读一封来自过去的信")
            }
        }
    }
}

@Composable
internal fun MoodChoices(isEnabled: (Mood) -> Boolean, onMood: (Mood) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val (gap, touchWidth, diameter) = with(LocalDensity.current) {
            val count = Mood.entries.size
            val minTouch = 48.dp.roundToPx()
            val preferredGap = 8.dp.roundToPx()
            val roomBetweenTargets = constraints.maxWidth - count * minTouch
            val gapPx = if (roomBetweenTargets >= 0) {
                (roomBetweenTargets / (count - 1)).coerceAtMost(preferredGap)
            } else preferredGap
            val touchPx = ((constraints.maxWidth - (count - 1) * gapPx) / count)
                .coerceIn(minTouch, 56.dp.roundToPx())
            // In a narrow row, the extra visible gap comes from inside the touch targets.
            Triple(gapPx.toDp(), touchPx.toDp(), (touchPx - (preferredGap - gapPx)).toDp())
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Mood.entries.forEach { mood ->
                Column(Modifier.widthIn(min = touchWidth).clipClickable(isEnabled(mood)) { onMood(mood) }
                    .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    MoodOrb(mood, diameter = diameter)
                    Text(mood.label, color = Muted, style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private fun Modifier.clipClickable(enabled: Boolean, onClick: () -> Unit) =
    clickable(enabled = enabled, role = Role.Button, onClick = onClick)

@Composable
internal fun SavedScreen(mood: Mood, finish: () -> Unit, chat: () -> Unit) {
    PageColumn(centered = true) {
        Doll(mood, Modifier.fillMaxWidth().height(220.dp), animated = true)
        Titled("已记录", "此刻的心情 · ${mood.label}")
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            RoundAction("就到这里", "check", false, finish)
            RoundAction("想聊一聊", "chat", true, chat)
        }
    }
}

@Composable
private fun RoundAction(label: String, icon: String, featured: Boolean, onClick: () -> Unit) {
    Column(Modifier.clipClickable(true, onClick).padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(56.dp).background(if (featured) Brand else SurfaceTone, CircleShape),
            contentAlignment = Alignment.Center) {
            MimoIcon(icon, if (featured) MaterialTheme.colorScheme.onPrimary else Ink)
        }
        Text(label)
    }
}

@Composable
internal fun ConversationScreen(
    entry: Entry, model: MimoViewModel, finish: () -> Unit, flip: () -> Unit, open: () -> Unit
) {
    val text by model.draft.collectAsStateWithLifecycle()
    val letter by model.letter.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val support by model.support.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    val focus = LocalFocusManager.current
    val needsSupport = support || EchoMatcher.isRisk(entry.experience) ||
        entry.perspectives.any { EchoMatcher.isRisk(it.text) }
    LaunchedEffect(letter?.triggerTurnId) {
        if (letter?.triggerTurnId != null && letter?.opened == false) focus.clearFocus()
    }
    LaunchedEffect(entry.turns.size, letter?.triggerTurnId, needsSupport) {
        val total = 1 + entry.turns.size + if (needsSupport) 1 else 0
        if (total > 1) list.scrollToItem(total - 1)
    }
    if (!needsSupport && letter?.triggerTurnId != null && letter?.opened == false) {
        MimoDialog(
            onDismissRequest = { if (!busy) model.closeLetter() },
            icon = { MimoIcon("mail", Brand) },
            title = { Text("你收到一封来自过去的信") },
            text = { Text("那时候的你，也遇到过类似的事。") },
            confirmButton = { TextButton(open, enabled = !busy) { Text("拆开信封") } },
            dismissButton = { TextButton(model::closeLetter, enabled = !busy) { Text("先放一放") } }
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 590.dp).fillMaxSize()) {
            LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Doll(entry.mood, Modifier.size(44.dp).background(SurfaceTone, CircleShape))
                        Text("发生了什么？", modifier = Modifier.background(Panel, CardShape).padding(14.dp))
                    }
                }
                items(entry.turns, key = { it.id }) { turn ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(turn.text, Modifier.align(Alignment.End).widthIn(max = 375.dp)
                            .background(SurfaceTone, CardShape).padding(14.dp))
                    }
                }
                if (needsSupport) item { Glass { Text(supportMessage) } }
            }
            HorizontalDivider(color = Border, thickness = 2.dp)
            Column(Modifier.fillMaxWidth().background(Night).padding(horizontal = 16.dp, vertical = 6.dp)) {
                if (!needsSupport) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(text, { if (it.codePointCount(0, it.length) <= 500) model.editDraft(it) },
                            Modifier.weight(1f), enabled = !busy, minLines = 1, maxLines = 2,
                            placeholder = { Text("写一句就好…") },
                            shape = RoundedCornerShape(18.dp))
                        Action("发送", enabled = text.canSave() && !busy, icon = "send") { model.send(entry.id) }
                    }
                }
                if (entry.turns.isNotEmpty() && !needsSupport &&
                    entry.perspectives.none { it.turnIds == entry.turns.map(Turn::id) }) {
                    Text("像安慰朋友那样，给当时的自己留一句。", color = Muted,
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (entry.turns.isNotEmpty() && !needsSupport) {
                        TextButton(flip, enabled = !busy) { ActionLabel("翻一个面", "flip") }
                    }
                    TextButton(finish, enabled = !busy) { ActionLabel("就到这里", "check") }
                }
            }
        }
    }
}

@Composable
internal fun PerspectiveScreen(entry: Entry, model: MimoViewModel, back: () -> Unit) {
    val ids = remember(entry.id) { entry.turns.map { it.id } }
    val request = remember(entry.id) { newId() }
    val busy by model.busy.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    var words by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<String?>(null) }
    PageColumn {
        val quote = saved ?: entry.perspectives.lastOrNull { it.turnIds == ids }?.text
        if (quote != null) {
            Glass { Text("已存好这封信", color = Mint); Text(quote) }
            if (EchoMatcher.isRisk(quote)) Glass { Text(supportMessage) }
        } else {
            Glass { Text(perspectivePrompt) }
            DiaryField(words, "写一句给那时候的自己", !busy) { words = it }
            Action("存下这封信", Modifier.fillMaxWidth(), words.canSave() && !busy && ids.isNotEmpty(), icon = "check") {
                model.savePerspective(entry.id, request, words, ids) { saved = words; focus.clearFocus() }
            }
        }
        QuietAction("返回倾诉", Modifier.fillMaxWidth(), !busy, icon = "back", onClick = back)
    }
}

@Composable
internal fun DiaryField(text: String, label: String, enabled: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(text, { if (it.codePointCount(0, it.length) <= 500) onChange(it) },
        modifier = Modifier.fillMaxWidth(), label = { Text(label) }, enabled = enabled,
        minLines = 3, maxLines = 7, shape = RoundedCornerShape(18.dp))
}

@Composable
internal fun LetterCard(example: Boolean, busy: Boolean, open: () -> Unit, dismiss: () -> Unit) {
    Glass {
        val envelope = Brand
        val onEnvelope = MaterialTheme.colorScheme.onPrimary
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(15.dp)) {
            Box(Modifier.size(55.dp, 42.dp).graphicsLayer { rotationZ = -7f }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    drawRoundRect(envelope, cornerRadius = CornerRadius(6.dp.toPx()))
                    drawPath(Path().apply { moveTo(0f, 4.dp.toPx()); lineTo(size.width, 4.dp.toPx())
                        lineTo(size.width / 2f, size.height * .62f); close() }, onEnvelope)
                }
                MimoIcon("star", onEnvelope, Modifier.size(15.dp))
            }
            Column {
                Text("一封回声来信", fontWeight = FontWeight.SemiBold)
                Text(if (example) "示例 · 看看一次评审之后发生了什么" else "有一段相似的经历 · 等你愿意时再看",
                    color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("拆开信封", enabled = !busy, icon = "mail", onClick = open)
            QuietAction(if (example) "返回" else "先放一放", enabled = !busy, icon = "back", onClick = dismiss)
        }
    }
}

@Composable
internal fun EchoScreen(model: MimoViewModel, back: () -> Unit, finish: () -> Unit) {
    val reading by model.reading.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    PageColumn {
        when (val page = reading) {
            is Reading.Front -> {
                if (page.example) Text("回声示例", color = Brand)
                Titled(if (page.words == null) "一封来自过去的信" else "那时候的你，留了一句话")
                Glass {
                    Text(page.words ?: "那一次，你只记下了发生的事。翻面可以看到当时的原话。",
                        style = MaterialTheme.typography.bodyLarge)
                }
                Action("翻面看当时发生了什么", Modifier.fillMaxWidth(), !busy, icon = "flip", onClick = model::flipLetter)
            }
            is Reading.Back -> {
                Titled("那时候，发生了什么？",
                    if (page.example) null else date(page.source.time, page.source.zone))
                Glass {
                    Text(page.source.experience, style = MaterialTheme.typography.bodyLarge)
                    page.source.followUp?.let {
                        HorizontalDivider(color = Border, thickness = 2.dp)
                        Quote("后来", it)
                    }
                }
                Action("读完了", Modifier.fillMaxWidth(), !busy, icon = "check", onClick = finish)
            }
            null -> {
                Titled("这封来信已无法打开")
                QuietAction("返回", icon = "back", onClick = back)
            }
        }
    }
}

@Composable
internal fun Quote(label: String, text: String) {
    Text(label, color = Mint, style = MaterialTheme.typography.labelMedium)
    if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyLarge)
}
