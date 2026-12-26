package ru.bergen.amadeus

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.first

private val Context.settings by preferencesDataStore("settings")

internal class LocalRepository(private val context: Context) {
    private val selected = stringPreferencesKey("session_id")
    private val dark = booleanPreferencesKey("dark_mode")
    private val database = Room.databaseBuilder(context, Workspace::class.java, "workspace.db")
        .addCallback(object : RoomDatabase.Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                // No live stream survives process death. Never replay a paid request.
                db.execSQL("UPDATE turns SET status='interrupted' WHERE status='running'")
            }
        }).build()

    val dao get() = database.dao()

    suspend fun restore(): AppState {
        val settings = context.settings.data.first()
        val project = Project(LOCAL_PROJECT_ID, context.getString(R.string.local_project))
        val session = database.dao().restore(project, settings[selected], context.getString(R.string.chat))
        if (session.id != settings[selected]) context.settings.edit { it[selected] = session.id }
        return AppState(session, settings[dark] ?: true, turns = dao.history(session.id))
    }

    suspend fun saveDraft(id: String, text: String) {
        check(database.dao().updateDraft(id, text) == 1)
    }

    suspend fun saveTheme(enabled: Boolean) {
        context.settings.edit { it[dark] = enabled }
    }
}
