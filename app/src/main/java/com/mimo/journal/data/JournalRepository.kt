package com.mimo.journal.data

import android.util.Log
import androidx.room.withTransaction
import com.mimo.journal.domain.*
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal fun newId() = UUID.randomUUID().toString()

internal data class EchoRef(
    val entryId: String, val perspectiveId: String?, val followUpId: String?, val revision: Int
)

internal data class EchoSource(
    val entryId: String, val time: Long, val zone: String, val experience: String,
    val words: String?, val followUp: String?, val followTime: Long?
)

internal class JournalRepository(
    initialDatabase: JournalDatabase,
    private val cipher: JournalCipher,
    private val clock: () -> Long = System::currentTimeMillis,
    private val recreateDatabase: (() -> Pair<JournalDatabase, Boolean>)? = null
) {
    private val databases = MutableStateFlow(initialDatabase)
    private val db get() = databases.value
    private val dao get() = db.journal()
    @OptIn(ExperimentalCoroutinesApi::class)
    val entries = databases.flatMapLatest { it.journal().observe() }
        .map { rows -> rows.map { it.decode() } }.flowOn(Dispatchers.IO)

    @OptIn(ExperimentalCoroutinesApi::class)
    val latestMoodFlow = databases.flatMapLatest { it.journal().observeLatestMood() }
        .map { it?.let(Mood::valueOf) }

    suspend fun saveMood(mood: Mood, requestId: String): String = db.withTransaction {
        dao.byRequest(requestId)?.id ?: EntryRow(
            newId(), requestId, mood.name, clock(), ZoneId.systemDefault().id
        ).also { dao.insert(it) }.id
    }

    suspend fun send(entryId: String, id: String, text: String): Entry = db.withTransaction {
        require(text.canSave())
        if (dao.turnId(id, entryId) == null) {
            val previous = requireNotNull(dao.bundle(entryId)).decode()
            val event = EchoMatcher.topic((previous.turns.map { it.text } + text).joinToString("\n"))
            dao.insert(TurnRow(id, entryId, clock(), dao.nextPosition(entryId), seal(entryId, "turn-$id", text)))
            dao.updateEvent(entryId, event?.let { seal(entryId, "event", it) })
        }
        requireNotNull(dao.bundle(entryId)).decode()
    }

    suspend fun savePerspective(entryId: String, id: String, words: String, turnIds: List<String>) =
        db.withTransaction {
            require(words.canSave())
            val entry = requireNotNull(dao.bundle(entryId)).decode()
            val turns = entry.turns.filter { it.id in turnIds }
            require(turns.isNotEmpty() && turns.map { it.id } == turnIds)
            val experience = turns.joinToString("\n") { it.text }
            dao.insert(PerspectiveRow(
                id, entryId, clock(), JSONArray(turnIds).toString(),
                seal(entryId, "experience-$id", experience), seal(entryId, "words-$id", words),
                perspectivePrompt, entry.mood.name,
                EchoMatcher.topic(experience)?.let { seal(entryId, "perspective-event-$id", it) }
            ))
            Unit
        }

    suspend fun saveFollowUp(
        entryId: String, id: String, kind: FollowKind, text: String, revision: Int
    ) = db.withTransaction {
        require(text.isBlank() || text.canSave())
        val bundle = requireNotNull(dao.bundle(entryId))
        if (bundle.followUps.none { it.id == id }) {
            check(bundle.entry.revision == revision)
            val experience = bundle.decode().experience
            dao.insert(FollowRow(id, entryId, clock(), kind.name,
                seal(entryId, "follow-$id", if (text.isBlank()) "" else text),
                seal(entryId, "linked-$id", experience)))
        }
        Unit
    }

    suspend fun saveInsight(entryId: String, id: String, text: String) = db.withTransaction {
        require(text.canSave())
        dao.insert(InsightRow(id, entryId, clock(), seal(entryId, "insight-$id", text)))
        Unit
    }

    suspend fun updateMood(id: String, mood: Mood, revision: Int) {
        check(dao.correctMood(id, mood.name, revision) == 1)
    }

    suspend fun updateThought(id: String, text: String, revision: Int) = db.withTransaction {
        require(text.isBlank() || text.canSave())
        val encrypted = text.takeIf { it.isNotBlank() }?.let { seal(id, "thought", it) }
        check(dao.updateThought(id, encrypted, revision) == 1)
    }

    suspend fun delete(id: String) = dao.delete(id)

    suspend fun clear() = withContext(NonCancellable + Dispatchers.IO) {
        db.withTransaction { dao.clear() }
        cipher.removeKey()
        recreateDatabase?.let { recreate ->
            db.close()
            val (replacement, filesDeleted) = recreate()
            databases.value = replacement
            check(filesDeleted)
        }
        Unit
    }

    suspend fun latestMood(): Mood? = dao.latestMood()?.let(Mood::valueOf)

    suspend fun match(current: Entry, latestMessage: String = current.experience): EchoRef? = withContext(Dispatchers.IO) {
        if (EchoMatcher.isRisk(current.experience)) return@withContext null
        val now = clock()
        val entries = dao.recent(now - 180L * 86_400_000L, now, current.id)
        val evidence = entries.flatMap { it.evidence() }
        val context = if (current.turns.lastOrNull()?.text == latestMessage) {
            current.turns.getOrNull(current.turns.lastIndex - 1)?.text.orEmpty()
        } else ""
        val result = EchoMatcher.evaluate(latestMessage, current.id, evidence, now, context, current.experience)
        Log.d("MimoEcho", "match result: ${result.status}")
        result.evidence?.let { matched ->
            val original = entries.first { it.entry.id == matched.entryId }.entry
            EchoRef(matched.entryId, matched.perspectiveId, matched.followUpId, original.revision)
        }
    }

    suspend fun recordEcho(entryId: String, turnId: String, ref: EchoRef): Boolean = db.withTransaction {
        if (entryId == ref.entryId || dao.turnId(turnId, entryId) == null || resolve(ref) == null) {
            return@withTransaction false
        }
        dao.insert(ReceivedEchoRow(
            turnId, entryId, ref.entryId, ref.perspectiveId, ref.followUpId, ref.revision, clock()
        )) != -1L
    }

    suspend fun savedEcho(entryId: String, receiptId: String): EchoRef? =
        dao.bundle(entryId)?.receivedEchoes?.firstOrNull { it.triggerTurnId == receiptId }?.let {
            EchoRef(it.sourceEntryId, it.perspectiveId, it.followUpId, it.sourceRevision)
        }

    suspend fun resolve(ref: EchoRef, archived: Boolean = false): EchoSource? = withContext(Dispatchers.IO) {
        val bundle = dao.bundle(ref.entryId) ?: return@withContext null
        if (bundle.entry.revision != ref.revision || (!archived && clock() - bundle.entry.time !in 0..(180L * 86_400_000))) {
            return@withContext null
        }
        val entry = bundle.decode()
        val perspective = entry.perspectives.find { it.id == ref.perspectiveId }
        val follow = entry.followUps.find { it.id == ref.followUpId }
        val experience = perspective?.experience ?: entry.experience
        val stillEligible = bundle.evidence().any {
            it.perspectiveId == ref.perspectiveId && it.followUpId == ref.followUpId
        }
        if (!stillEligible || experience.isBlank()) return@withContext null
        EchoSource(entry.id, perspective?.time ?: entry.time, entry.zone, experience,
            perspective?.text, follow?.text, follow?.time)
    }

    suspend fun export(entryId: String?): String = withContext(Dispatchers.IO) {
        val rows = if (entryId == null) dao.all() else listOf(requireNotNull(dao.bundle(entryId)))
        JSONObject().put("version", 1).put("entries", JSONArray(rows.map { bundle ->
            val entry = bundle.decode()
            JSONObject().put("id", entry.id).put("mood", entry.mood.label).put("time", entry.time)
                .put("zone", entry.zone).put("thought", entry.thought ?: JSONObject.NULL)
                .put("turns", JSONArray(entry.turns.map {
                    JSONObject().put("id", it.id).put("time", it.time).put("text", it.text)
                        .put("reply", it.reply ?: JSONObject.NULL)
                }))
                .put("perspectives", JSONArray(entry.perspectives.map { perspective ->
                    val row = bundle.perspectives.first { it.id == perspective.id }
                    JSONObject().put("id", row.id).put("time", row.time).put("text", perspective.text)
                        .put("experience", perspective.experience).put("turnIds", JSONArray(row.turnIds))
                        .put("prompt", row.prompt).put("mood", Mood.valueOf(row.mood).label)
                        .put("eventType", EchoMatcher.topic(perspective.experience) ?: JSONObject.NULL)
                }))
                .put("followUps", JSONArray(entry.followUps.map {
                    JSONObject().put("id", it.id).put("time", it.time).put("kind", it.kind.label).put("text", it.text)
                }))
                .put("receivedEchoes", JSONArray(entry.receivedEchoes.map {
                    JSONObject().put("id", it.id).put("time", it.time).put("triggerTurnId", it.triggerTurnId)
                }))
                .put("insights", JSONArray(entry.insights.map {
                    JSONObject().put("id", it.id).put("time", it.time).put("text", it.text)
                }))
        })).toString(2)
    }

    private fun EntryBundle.evidence(): List<EchoEvidence> {
        val item = decode()
        if (item.fields().any { EchoMatcher.isRisk(it.text) }) return emptyList()
        val related = followUps.filter { row ->
            EchoMatcher.hasRecordedOutcome(item.followUps.first { it.id == row.id }.text)
        }.sortedByDescending { it.time }
        fun followFor(experience: String) = related.firstOrNull {
            open(item.id, "linked-${it.id}", it.experienceCipher) == experience
        }?.id
        val perspectives = item.perspectives.asReversed().map {
            EchoEvidence(item.id, it.id, followFor(it.experience), item.time, it.experience)
        }
        val currentText = item.experience.takeIf { it.isNotBlank() }
        val original = currentText?.let {
            EchoEvidence(item.id, null, followFor(it), item.time, it)
        }
        return perspectives + listOfNotNull(original)
    }

    private fun EntryBundle.decode(): Entry {
        val id = entry.id
        return Entry(id, Mood.valueOf(entry.mood), entry.time, entry.zone, entry.revision,
            entry.thoughtCipher?.let { open(id, "thought", it) },
            turns.sortedBy { it.position }.map {
                Turn(it.id, it.time, open(id, "turn-${it.id}", it.userCipher),
                    it.replyCipher?.let { reply -> open(id, "reply-${it.id}", reply) })
            },
            perspectives.sortedBy { it.time }.map {
                val ids = JSONArray(it.turnIds)
                Perspective(it.id, it.time, open(id, "words-${it.id}", it.wordsCipher),
                    open(id, "experience-${it.id}", it.experienceCipher), List(ids.length(), ids::getString))
            },
            followUps.sortedBy { it.time }.map {
                FollowUp(it.id, it.time, FollowKind.valueOf(it.kind), open(id, "follow-${it.id}", it.textCipher))
            },
            insights.sortedBy { it.time }.map { Insight(it.id, it.time, open(id, "insight-${it.id}", it.textCipher)) },
            receivedEchoes.map { ReceivedEcho(it.triggerTurnId, it.time, it.triggerTurnId) }
        )
    }

    private fun seal(entryId: String, field: String, text: String) = cipher.encrypt(text, "$entryId:$field")
    private fun open(entryId: String, field: String, value: String) = cipher.decrypt(value, "$entryId:$field")
}
