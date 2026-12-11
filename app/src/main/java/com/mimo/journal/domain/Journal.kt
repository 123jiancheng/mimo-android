package com.mimo.journal.domain

enum class Mood(val label: String, val color: Long) {
    TIRED("累", 0xFFB0BBF7),
    ANNOYED("烦", 0xFFF1AEAE),
    EMPTY("空落落", 0xFFB9B1CF),
    OKAY("还行", 0xFFA9DDCA),
    UNCLEAR("说不清", 0xFFDDC0F0)
}

val perspectivePrompt = "把那时的自己想成一位朋友。你想对这位朋友说些什么？"
val supportMessage = "如果你或他人眼下可能受到伤害，请先联系一位可信任的人，告诉对方你需要帮助。情况紧急时，请联系当地紧急服务。"

enum class FollowKind(val label: String) {
    PROGRESS("有进展"), SAME("无变化"), UNSURE("说不清")
}

data class Turn(val id: String, val time: Long, val text: String, val reply: String?)
data class Perspective(
    val id: String, val time: Long, val text: String, val experience: String, val turnIds: List<String>
)
data class FollowUp(val id: String, val time: Long, val kind: FollowKind, val text: String)
data class Insight(val id: String, val time: Long, val text: String)

data class ReceivedEcho(val id: String, val time: Long, val triggerTurnId: String)

data class Entry(
    val id: String,
    val mood: Mood,
    val time: Long,
    val zone: String,
    val revision: Int,
    val thought: String?,
    val turns: List<Turn>,
    val perspectives: List<Perspective>,
    val followUps: List<FollowUp>,
    val insights: List<Insight>,
    val receivedEchoes: List<ReceivedEcho> = emptyList()
) {
    val experience: String
        get() = turns.takeIf { it.isNotEmpty() }?.joinToString("\n") { it.text } ?: thought.orEmpty()

    fun fields(): List<JournalField> = buildList {
        thought?.let { add(JournalField("thought", "心事", it)) }
        turns.forEach {
            add(JournalField("turn-${it.id}", "原始倾诉", it.text))
            it.reply?.let { reply -> add(JournalField("reply-${it.id}", "历史回复", reply)) }
        }
        perspectives.forEach { add(JournalField("perspective-${it.id}", "那时对自己说", it.text)) }
        followUps.forEach {
            add(JournalField("follow-${it.id}", "后来补记 · ${it.kind.label}", it.text))
        }
        insights.forEach { add(JournalField("insight-${it.id}", "留给自己", it.text)) }
    }
}

data class JournalField(val anchor: String, val label: String, val text: String)
data class SearchHit(val entry: Entry, val field: JournalField?)

fun searchJournal(entries: List<Entry>, query: String): List<SearchHit> {
    val term = query.trim()
    return entries.sortedByDescending { it.time }.flatMap { entry ->
        if (term.isEmpty()) {
            listOf(SearchHit(entry, null))
        } else {
            val labels = listOf(JournalField("mood", "心情", entry.mood.label)) + entry.fields()
            labels.filter { it.text.contains(term, ignoreCase = true) }.map { SearchHit(entry, it) }
        }
    }
}

fun String.canSave() = isNotBlank() && codePointCount(0, length) <= 500
