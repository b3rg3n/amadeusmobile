package ru.bergen.amadeus

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import androidx.room.withTransaction
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.first

private val Context.settings by preferencesDataStore("settings")

internal class LocalRepository(private val context: Context, owner: String) {
    private val selected = stringPreferencesKey(owner + "session_id")
    private val dark = booleanPreferencesKey("dark_mode")
    val database = Room.databaseBuilder(context, Workspace::class.java, owner + "workspace.db")
        .addCallback(object : RoomDatabase.Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                // No live stream survives process death. Never replay a paid request.
                db.execSQL("UPDATE turns SET status='interrupted' WHERE status='running'")
            }
        }).build()

    val dao get() = database.dao()

    suspend fun restore(): AppState {
        val settings = context.settings.data.first()
        return open { settings[selected] }.copy(darkMode = settings[dark] ?: true)
    }

    // Resolve the replacement for a deleted chat in the same transaction.
    suspend fun open(change: suspend WorkspaceDao.() -> String?): AppState {
        val result = database.withTransaction {
            val project = Project(LOCAL_PROJECT_ID, context.getString(R.string.local_project))
            val session = dao.restore(project, dao.change(), context.getString(R.string.chat))
            val turns = dao.history(session.id)
            val resolved = if (session.titleSource == null && turns.isNotEmpty()) {
                session.withTurn(turns.first()).copy(updatedAt = session.updatedAt,
                    providerId = turns.last().providerId, modelId = turns.last().modelId).also { dao.update(it) }
            } else session
            AppState(session = resolved, turns = turns, choices = dao.choices(session.id))
        }
        return try {
            context.settings.edit { it[selected] = requireNotNull(result.session).id }
            result
        } catch (_: java.io.IOException) {
            result.copy(storageError = true)
        }
    }

    suspend fun saveDraft(id: String, text: String) {
        check(database.dao().updateDraft(id, text) == 1)
    }

    suspend fun saveTheme(enabled: Boolean) {
        context.settings.edit { it[dark] = enabled }
    }
}
