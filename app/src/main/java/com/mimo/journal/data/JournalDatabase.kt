package com.mimo.journal.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "entries", indices = [Index(value = ["requestId"], unique = true)])
data class EntryRow(
    @PrimaryKey val id: String,
    val requestId: String,
    val mood: String,
    val time: Long,
    val zone: String,
    val thoughtCipher: String? = null,
    val revision: Int = 0,
    val eventTypeCipher: String? = null
)

@Entity(
    tableName = "turns",
    foreignKeys = [ForeignKey(entity = EntryRow::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("entryId")]
)
data class TurnRow(
    @PrimaryKey val id: String, val entryId: String, val time: Long, val position: Int,
    val userCipher: String, val replyCipher: String? = null
)

@Entity(
    tableName = "perspectives",
    foreignKeys = [ForeignKey(entity = EntryRow::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("entryId")]
)
data class PerspectiveRow(
    @PrimaryKey val id: String, val entryId: String, val time: Long,
    val turnIds: String, val experienceCipher: String, val wordsCipher: String,
    val prompt: String, val mood: String, val eventTypeCipher: String?
)

@Entity(
    tableName = "follow_ups",
    foreignKeys = [ForeignKey(entity = EntryRow::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("entryId")]
)
data class FollowRow(
    @PrimaryKey val id: String, val entryId: String, val time: Long,
    val kind: String, val textCipher: String, val experienceCipher: String, val revision: Int = 0
)

@Entity(
    tableName = "insights",
    foreignKeys = [ForeignKey(entity = EntryRow::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("entryId")]
)
data class InsightRow(@PrimaryKey val id: String, val entryId: String, val time: Long, val textCipher: String)

@Entity(
    tableName = "received_echoes",
    foreignKeys = [
        ForeignKey(entity = EntryRow::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = EntryRow::class, parentColumns = ["id"], childColumns = ["sourceEntryId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index(value = ["entryId"], unique = true), Index("sourceEntryId")]
)
data class ReceivedEchoRow(
    @PrimaryKey val triggerTurnId: String, val entryId: String, val sourceEntryId: String,
    val perspectiveId: String?, val followUpId: String?, val sourceRevision: Int, val time: Long
)

internal val migrateJournal1To2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS received_echoes (
                triggerTurnId TEXT NOT NULL PRIMARY KEY, entryId TEXT NOT NULL,
                sourceEntryId TEXT NOT NULL, perspectiveId TEXT, followUpId TEXT,
                sourceRevision INTEGER NOT NULL, time INTEGER NOT NULL,
                FOREIGN KEY(entryId) REFERENCES entries(id) ON DELETE CASCADE,
                FOREIGN KEY(sourceEntryId) REFERENCES entries(id) ON DELETE CASCADE
            )
        """.trimIndent())
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_received_echoes_entryId ON received_echoes(entryId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_received_echoes_sourceEntryId ON received_echoes(sourceEntryId)")
    }
}

data class EntryBundle(
    @Embedded val entry: EntryRow,
    @Relation(parentColumn = "id", entityColumn = "entryId") val turns: List<TurnRow>,
    @Relation(parentColumn = "id", entityColumn = "entryId") val perspectives: List<PerspectiveRow>,
    @Relation(parentColumn = "id", entityColumn = "entryId") val followUps: List<FollowRow>,
    @Relation(parentColumn = "id", entityColumn = "entryId") val insights: List<InsightRow>,
    @Relation(parentColumn = "id", entityColumn = "entryId") val receivedEchoes: List<ReceivedEchoRow>
)

@Dao
interface JournalDao {
    @Transaction @Query("SELECT * FROM entries ORDER BY time DESC, rowid DESC")
    fun observe(): Flow<List<EntryBundle>>

    @Transaction @Query("SELECT * FROM entries ORDER BY time DESC, rowid DESC")
    suspend fun all(): List<EntryBundle>

    @Transaction @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun bundle(id: String): EntryBundle?

    @Transaction @Query("SELECT * FROM entries WHERE time BETWEEN :earliest AND :now AND id != :exclude")
    suspend fun recent(earliest: Long, now: Long, exclude: String): List<EntryBundle>

    @Query("SELECT * FROM entries WHERE requestId = :requestId")
    suspend fun byRequest(requestId: String): EntryRow?

    @Query("SELECT mood FROM entries ORDER BY time DESC, rowid DESC LIMIT 1")
    suspend fun latestMood(): String?

    @Query("SELECT mood FROM entries ORDER BY time DESC, rowid DESC LIMIT 1")
    fun observeLatestMood(): kotlinx.coroutines.flow.Flow<String?>

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(row: EntryRow): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(row: TurnRow): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(row: PerspectiveRow): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(row: FollowRow): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(row: InsightRow): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(row: ReceivedEchoRow): Long

    @Query("SELECT id FROM turns WHERE id = :id AND entryId = :entryId")
    suspend fun turnId(id: String, entryId: String): String?

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM turns WHERE entryId = :entryId")
    suspend fun nextPosition(entryId: String): Int

    @Query("UPDATE entries SET revision = revision + 1, eventTypeCipher = :event WHERE id = :id")
    suspend fun updateEvent(id: String, event: String?)

    @Query("UPDATE entries SET mood = :mood, revision = revision + 1 WHERE id = :id AND revision = :revision")
    suspend fun correctMood(id: String, mood: String, revision: Int): Int

    @Query("UPDATE entries SET thoughtCipher = :text, revision = revision + 1 WHERE id = :id AND revision = :revision")
    suspend fun updateThought(id: String, text: String?, revision: Int): Int

    @Query("DELETE FROM entries WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM entries")
    suspend fun clear()
}

@Database(
    entities = [EntryRow::class, TurnRow::class, PerspectiveRow::class, FollowRow::class, InsightRow::class, ReceivedEchoRow::class],
    version = 2,
    exportSchema = true
)
abstract class JournalDatabase : RoomDatabase() {
    abstract fun journal(): JournalDao
}
