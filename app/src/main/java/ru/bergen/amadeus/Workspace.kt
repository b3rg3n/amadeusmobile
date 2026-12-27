package ru.bergen.amadeus

import androidx.room.*
import java.util.UUID

const val LOCAL_PROJECT_ID = "00000000-0000-4000-8000-000000000000"

@Entity(tableName = "projects")
data class Project(
    @PrimaryKey val id: String,
    val name: String,
    val path: String? = null
)

@Entity(
    tableName = "sessions",
    foreignKeys = [ForeignKey(Project::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("projectId"), Index(value = ["syncKey"], unique = true)]
)
data class ChatSession(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val projectId: String = LOCAL_PROJECT_ID,
    val syncKey: String? = null,
    val title: String,
    val titleSource: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val providerId: String? = null,
    val modelId: String? = null,
    val draft: String = ""
)

@Entity(
    tableName = "preferences",
    primaryKeys = ["sessionId", "providerId"],
    foreignKeys = [ForeignKey(ChatSession::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)]
)
data class ProviderPreferences(
    val sessionId: String,
    val providerId: String,
    val modelId: String?,
    val mode: String?,
    val autoApproval: String?
)

// Desktop session.turns: a prompt and its (possibly partial) answer share a runId.
enum class RunStatus { running, done, cancelled, error, interrupted }

@Entity(
    tableName = "turns",
    foreignKeys = [ForeignKey(ChatSession::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["sessionId", "position"], unique = true)]
)
data class Turn(
    @PrimaryKey val runId: String = UUID.randomUUID().toString(),
    val sessionId: String,
    val position: Int,
    val providerId: String,
    val modelId: String,
    val prompt: String,
    val answer: String = "",
    val status: RunStatus = RunStatus.running,
    val error: String? = null,
    val inputTokens: Long? = null,
    val outputTokens: Long? = null
)

@Dao
abstract class WorkspaceDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun ensureProject(project: Project)

    @Update
    abstract suspend fun update(session: ChatSession)

    @Delete
    abstract suspend fun remove(session: ChatSession)

    @Query("SELECT * FROM sessions WHERE projectId=:project ORDER BY updatedAt DESC, rowid DESC")
    abstract fun sessions(project: String): kotlinx.coroutines.flow.Flow<List<ChatSession>>

    @Query("SELECT * FROM preferences WHERE sessionId=:id")
    abstract suspend fun choices(id: String): List<ProviderPreferences>

    @Insert
    abstract suspend fun insert(session: ChatSession)

    @Upsert
    abstract suspend fun save(preferences: ProviderPreferences)

    @Query("SELECT * FROM preferences WHERE sessionId=:sessionId AND providerId=:providerId")
    abstract suspend fun preferences(sessionId: String, providerId: String): ProviderPreferences?

    @Query("SELECT * FROM sessions WHERE id=:id")
    abstract suspend fun session(id: String): ChatSession?

    @Query("SELECT * FROM sessions WHERE projectId=:projectId ORDER BY updatedAt DESC, rowid DESC LIMIT 1")
    protected abstract suspend fun latest(projectId: String): ChatSession?

    @Transaction
    open suspend fun restore(project: Project, selected: String?, title: String): ChatSession {
        ensureProject(project)
        return selected?.let { session(it) } ?: latest(project.id)
            ?: ChatSession(projectId = project.id, title = title).also { insert(it) }
    }

    @Query("UPDATE sessions SET draft=:text WHERE id=:id")
    abstract suspend fun updateDraft(id: String, text: String): Int

    @Query("SELECT * FROM turns WHERE sessionId=:sessionId ORDER BY position")
    abstract suspend fun history(sessionId: String): List<Turn>

    @Query("SELECT runId FROM turns WHERE sessionId=:sessionId ORDER BY position DESC LIMIT 1")
    abstract suspend fun lastRunId(sessionId: String): String?

    @Insert
    abstract suspend fun insert(turn: Turn)

    @Transaction
    open suspend fun begin(turn: Turn, session: ChatSession) {
        insert(turn)
        save(ProviderPreferences(turn.sessionId, turn.providerId, turn.modelId, "agent", null))
        update(session)
    }

    @Update
    abstract suspend fun update(turn: Turn)
}

@Database(entities = [Project::class, ChatSession::class, ProviderPreferences::class, Turn::class], version = 1)
abstract class Workspace : RoomDatabase() {
    abstract fun dao(): WorkspaceDao
}
