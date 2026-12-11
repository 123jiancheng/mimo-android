package com.mimo.journal

import android.app.Application
import androidx.room.Room
import com.mimo.journal.data.JournalDatabase
import com.mimo.journal.data.JournalRepository
import com.mimo.journal.data.KeystoreJournalCipher
import com.mimo.journal.data.SettingsStore
import com.mimo.journal.data.migrateJournal1To2

class MimoApplication : Application() {
    private val databaseName = "journal.db"
    internal val settings by lazy { SettingsStore(this) }
    private fun openDatabase() = Room.databaseBuilder(this, JournalDatabase::class.java, databaseName)
        .addMigrations(migrateJournal1To2).build()

    internal val repository by lazy {
        JournalRepository(openDatabase(), KeystoreJournalCipher(), recreateDatabase = {
            val filesDeleted = runCatching {
                deleteDatabase(databaseName)
                val file = getDatabasePath(databaseName)
                listOf("", "-wal", "-shm", "-journal").none { file.resolveSibling(file.name + it).exists() }
            }.getOrDefault(false)
            openDatabase() to filesDeleted
        })
    }
}
