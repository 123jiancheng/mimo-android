package com.mimo.journal.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mimo.journal.domain.FollowKind
import com.mimo.journal.domain.Mood
import com.mimo.journal.domain.searchJournal
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JournalRepositoryTest {
    private lateinit var db: JournalDatabase
    private lateinit var repo: JournalRepository

    private val cipher = object : JournalCipher {
        override fun encrypt(text: String, binding: String) = "$binding\n$text"
        override fun decrypt(value: String, binding: String): String {
            check(value.startsWith("$binding\n"))
            return value.removePrefix("$binding\n")
        }
        override fun removeKey() = Unit
    }

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, JournalDatabase::class.java
        ).build()
        repo = JournalRepository(db, cipher)
    }

    @After fun close() { db.close() }

    @Test fun concurrentSubmissionsAndDeleteAreConsistent() = runBlocking {
        val id = coroutineScope {
            val first = async { repo.saveMood(Mood.TIRED, "mood-request") }
            val second = async { repo.saveMood(Mood.TIRED, "mood-request") }
            first.await().also { assertEquals(it, second.await()) }
        }
        repo.send(id, "turn", "Alpha 让我重做")
        repo.send(id, "turn", "Alpha 让我重做")
        repo.savePerspective(id, "perspective", "先问清楚", listOf("turn"))
        val entry = repo.entries.first().single()
        assertEquals(1, entry.turns.size)
        assertEquals("turn-turn", searchJournal(listOf(entry), "alpha").single().field?.anchor)
        assertTrue(repo.export(id).contains("先问清楚"))
        repo.delete(id)
        assertTrue(repo.entries.first().isEmpty())
        assertFalse(repo.export(null).contains("先问清楚"))
    }

    @Test fun legacyReplyRemainsSearchableAndFollowUpCanStandAlone() = runBlocking {
        val old = repo.saveMood(Mood.ANNOYED, "old-request")
        repo.updateThought(old, "上次评审让我重做，我觉得自己不行", 0)
        val legacy = repo.entries.first().single()
        repo.saveFollowUp(old, "follow", FollowKind.PROGRESS, "后来问清要求，修改后通过", legacy.revision)
        val current = repo.saveMood(Mood.UNCLEAR, "current-request")
        val entry = repo.send(current, "new-turn", "领导又让我重做，我是不是不适合这份工作")
        val match = requireNotNull(repo.match(entry))
        val source = requireNotNull(repo.resolve(match))
        assertEquals("上次评审让我重做，我觉得自己不行", source.experience)
        assertEquals("后来问清要求，修改后通过", source.followUp)
        assertNull(source.words)

        db.journal().insert(TurnRow("old-turn", old, 0, 0,
            cipher.encrypt("原始倾诉", "$old:turn-old-turn"), cipher.encrypt("Legacy reply", "$old:reply-old-turn")))
        val hit = searchJournal(repo.entries.first(), "legacy").single()
        assertEquals("历史回复", hit.field?.label)
        repo.delete(old)
        assertNull(repo.resolve(match))
    }

    @Test fun bothEvidenceKindsUseTheSameRecordedExperience() = runBlocking {
        val old = repo.saveMood(Mood.ANNOYED, "old-request")
        val previous = repo.send(old, "previous-turn", "上次评审让我重做，我觉得自己不行")
        repo.savePerspective(old, "perspective", "先问清要改哪里", listOf("previous-turn"))
        repo.saveFollowUp(old, "follow", FollowKind.PROGRESS, "后来问清要求，修改后通过", previous.revision)
        val current = repo.saveMood(Mood.UNCLEAR, "current-request")
        val latest = repo.send(current, "new-turn", "领导又让我重做，我是不是不适合这份工作")
        val source = repo.match(latest)?.let { repo.resolve(it) }
        assertEquals("上次评审让我重做，我觉得自己不行", source?.experience)
        assertEquals("先问清要改哪里", source?.words)
        assertEquals("后来问清要求，修改后通过", source?.followUp)
    }

    @Test fun matchedLetterSurvivesRepositoryRecreationAndFollowsSourceDeletion() = runBlocking {
        val old = repo.saveMood(Mood.ANNOYED, "old-request")
        repo.send(old, "old-turn", "上次评审让我重做，我觉得自己不行")
        val current = repo.saveMood(Mood.UNCLEAR, "current-request")
        val message = "老板又让我返工，我是不是不适合这份工作"
        val first = repo.send(current, "first-turn", message)
        assertNotNull(repo.match(first, message))

        repo.savePerspective(old, "perspective", "先问清要改哪里", listOf("old-turn"))
        val second = repo.send(current, "trigger", message)
        val match = requireNotNull(repo.match(second, message))
        assertTrue(repo.recordEcho(current, "trigger", match))
        assertFalse(repo.recordEcho(current, "trigger", match))
        val reopened = JournalRepository(db, cipher)
        val receipt = reopened.entries.first().first { it.id == current }.receivedEchoes.single()
        assertEquals("trigger", receipt.triggerTurnId)
        val saved = requireNotNull(reopened.savedEcho(current, receipt.id))
        assertEquals("先问清要改哪里", reopened.resolve(saved, archived = true)?.words)
        repo.delete(old)
        assertNull(reopened.savedEcho(current, receipt.id))
    }

}
