package com.mimo.journal

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.mimo.journal.data.*
import com.mimo.journal.domain.*
import com.mimo.journal.widget.MimoWidget
import com.mimo.journal.widget.widgetPinned
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class Letter(
    val ref: EchoRef?, val triggerTurnId: String?, val opened: Boolean = false, val archiveEntryId: String? = null
)

internal sealed interface Reading {
    data class Front(val words: String?, val example: Boolean) : Reading
    data class Back(val source: EchoSource, val example: Boolean) : Reading
}

internal class MimoViewModel(
    private val app: Application,
    private val savedState: SavedStateHandle
) : AndroidViewModel(app) {
    private val mimo = app as MimoApplication
    private val repo = mimo.repository
    private val settingsStore = mimo.settings
    private val example = EchoSource(
        "", 0, "UTC", "上次评审，有人说我没讲清楚结论。我觉得自己干什么都不行。",
        "先问清具体哪里要改。", "我把结论放到了第一页。第二次评审通过了。", null
    )
    private var sessionId: String?
        get() = savedState["conversation-id"]
        set(value) { savedState["conversation-id"] = value }
    private var letterIssued: Boolean
        get() = savedState["letter-issued"] ?: false
        set(value) { savedState["letter-issued"] = value }
    private var sendId: String? = null

    val settings = settingsStore.flow.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val journal = repo.entries.map { Result.success(it) }
        .retryWhen { error, _ ->
            if (error is CancellationException) return@retryWhen false
            emit(Result.failure(error))
            kotlinx.coroutines.delay(1500)
            true
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val busy = MutableStateFlow(false)
    val notice = MutableStateFlow<String?>(null)
    val draft = MutableStateFlow("")
    val letter = MutableStateFlow<Letter?>(null)
    val reading = MutableStateFlow<Reading?>(null)
    val support = MutableStateFlow(false)
    val widgetGreeting = MutableStateFlow(0)
    val widgetEntry = MutableStateFlow<String?>(null)
    val savedEntryId = savedState.getStateFlow<String?>("saved-entry", null)

    init {
        viewModelScope.launch {
            settingsStore.flow.collect { if (!it.echo && letter.value?.ref != null) closeLetter() }
        }
        viewModelScope.launch { refreshWidget() }
        viewModelScope.launch { widgetPinned.collect { notice.value = app.getString(R.string.widget_added) } }
    }

    fun saveMood(mood: Mood) = write {
        if (savedEntryId.value != null) return@write
        val pendingMood = savedState.get<String>("mood-name")?.let(Mood::valueOf) ?: mood
        val requestId = savedState.get<String>("mood-request") ?: newId().also {
            savedState["mood-request"] = it
            savedState["mood-name"] = mood.name
        }
        val id = repo.saveMood(pendingMood, requestId)
        begin(id)
        savedState["saved-entry"] = id
        refreshWidget()
    }

    fun acknowledgeMood(id: String) {
        if (savedEntryId.value != id) return
        savedState["saved-entry"] = null
        savedState.remove<String>("mood-request")
        savedState.remove<String>("mood-name")
    }

    fun begin(id: String) {
        if (sessionId == id) return
        sessionId = id
        letterIssued = false
        sendId = null
        draft.value = ""
        support.value = false
        closeLetter()
    }

    fun leave() {
        sessionId = null
        draft.value = ""
        closeLetter()
    }

    fun send(id: String) = write {
        val text = draft.value
        if (!text.canSave() || id != sessionId) return@write
        val request = sendId ?: newId().also { sendId = it }
        val current = repo.send(id, request, text)
        val viewing = id == sessionId
        if (viewing) {
            sendId = null
            if (draft.value == text) draft.value = ""
        }
        if (EchoMatcher.isRisk(current.experience)) {
            Log.d("MimoEcho", "skipped: risk")
            if (viewing) {
                support.value = true
                closeLetter()
            }
            return@write
        }
        if ((viewing && letterIssued) || current.receivedEchoes.isNotEmpty()) {
            Log.d("MimoEcho", "skipped: already delivered")
            return@write
        }
        if (!settingsStore.flow.first().echo) {
            Log.d("MimoEcho", "skipped: disabled")
            return@write
        }
        try {
            val found = repo.match(current, text) ?: return@write
            if (!settingsStore.flow.first().echo) {
                Log.d("MimoEcho", "skipped: disabled before delivery")
                return@write
            }
            if (repo.recordEcho(id, request, found)) {
                Log.d("MimoEcho", "delivered: saved to history")
                if (id == sessionId) {
                    letterIssued = true
                    letter.value = Letter(found, request)
                }
            } else {
                Log.d("MimoEcho", "skipped: source changed or letter already saved")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            Log.w("MimoEcho", "failed: match or delivery storage")
            if (id == sessionId) notice.value = "原话已保存，这次未能送出来信。"
        }
    }

    fun editDraft(text: String) {
        if (draft.value != text) sendId = null
        draft.value = text
    }

    fun openLetter() = write {
        val pending = letter.value ?: return@write
        val source = checkLetter(pending)
        if (source == null) {
            closeLetter()
            notice.value = "这封来信已无法打开。"
            return@write
        }
        reading.value = Reading.Front(source.words, pending.ref == null)
        letter.value = pending.copy(opened = true)
    }

    fun openSavedLetter(entryId: String, receiptId: String) = write {
        if (!settingsStore.flow.first().echo) {
            notice.value = "在设置开启回声来信后即可查看。"
            return@write
        }
        val ref = repo.savedEcho(entryId, receiptId)
        val source = ref?.let { repo.resolve(it, archived = true) }
        if (ref == null || source == null) {
            notice.value = "这封来信的原记录已变更或删除。"
            return@write
        }
        letter.value = Letter(ref, null, opened = true, archiveEntryId = entryId)
        reading.value = Reading.Front(source.words, false)
    }

    fun flipLetter() = write {
        val pending = letter.value ?: return@write
        val page = reading.value ?: return@write
        val source = checkLetter(pending)
        if (source == null) {
            closeLetter()
            notice.value = "这封来信已无法打开。"
        } else {
            reading.value = when (page) {
                is Reading.Front -> Reading.Back(source, page.example)
                is Reading.Back -> Reading.Front(source.words, page.example)
            }
        }
    }

    private suspend fun checkLetter(pending: Letter): EchoSource? {
        val ref = pending.ref ?: return example
        val active = sessionId
        if (active == null && pending.archiveEntryId == null) return null
        if (!settingsStore.flow.first().echo || support.value) return null
        val source = repo.resolve(ref, archived = pending.archiveEntryId != null)
        return source?.takeIf { active == sessionId && letter.value == pending &&
            settingsStore.flow.first().echo && !support.value }
    }

    fun startExample() {
        letter.value = Letter(null, null)
        reading.value = null
    }

    fun closeLetter() {
        letter.value = null
        reading.value = null
    }

    fun exitReading() {
        if (letter.value?.archiveEntryId != null) closeLetter()
        reading.value = null
    }

    fun savePerspective(id: String, request: String, words: String, turns: List<String>, onSaved: () -> Unit) =
        write {
            repo.savePerspective(id, request, words, turns)
            if (id == sessionId && EchoMatcher.isRisk(words)) {
                support.value = true
                closeLetter()
            }
            onSaved()
        }

    fun followUp(entry: Entry, request: String, kind: FollowKind, words: String, onSaved: () -> Unit) =
        write { repo.saveFollowUp(entry.id, request, kind, words, entry.revision); onSaved() }

    fun saveInsight(request: String, words: String, onSaved: () -> Unit) = write {
        val pending = letter.value ?: return@write
        val id = pending.archiveEntryId ?: sessionId ?: return@write
        if (checkLetter(pending) == null) { closeLetter(); return@write }
        repo.saveInsight(id, request, words)
        onSaved()
    }

    fun correctMood(entry: Entry, mood: Mood) = write {
        repo.updateMood(entry.id, mood, entry.revision)
        refreshWidget()
    }

    fun editThought(entry: Entry, text: String, onSaved: () -> Unit) =
        write { repo.updateThought(entry.id, text, entry.revision); onSaved() }

    fun delete(id: String, onSaved: () -> Unit) = write {
        repo.delete(id)
        if (sessionId == id) leave()
        if (letter.value?.ref?.entryId == id) closeLetter()
        onSaved()
        refreshWidget()
    }

    fun export(id: String?, uri: Uri) = write {
        val json = repo.export(id)
        withContext(Dispatchers.IO) {
            checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                it.write(json)
            }
        }
        notice.value = "记录已导出。"
    }

    fun clear(onSaved: () -> Unit) = write {
        repo.clear()
        leave()
        savedState.remove<String>("mood-request")
        savedState.remove<String>("mood-name")
        savedState["saved-entry"] = null
        onSaved()
        refreshWidget()
    }

    fun setEcho(enabled: Boolean) = write {
        settingsStore.setEcho(enabled)
        if (!enabled) closeLetter()
    }

    fun markWidgetGuideSeen() = write { settingsStore.markWidgetGuideSeen() }

    fun setLock(enabled: Boolean) = write { settingsStore.setLock(enabled); refreshWidget() }

    private fun write(action: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                notice.value = "这次操作没有完成，请重试。"
            } finally {
                busy.value = false
            }
        }
    }

    private suspend fun refreshWidget() {
        try {
            MimoWidget().updateAll(app)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A launcher refresh must not roll back a journal write.
        }
    }
}
