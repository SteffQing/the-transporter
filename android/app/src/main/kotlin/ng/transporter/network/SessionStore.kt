package ng.transporter.network

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import ng.transporter.model.Session

internal val Context.sessionDataStore by preferencesDataStore(name = "session")
private val SESSION = stringPreferencesKey("session")

/**
 * Keeps the signed-in session on disk. An interface so tests can use an
 * in-memory store; the real one is DataStoreSessionStore, provided by NetworkModule.
 * TODO: encrypt the refresh token at rest (Android Keystore) before launch.
 */
interface SessionStore {
    val session: Flow<Session?>
    /** Ready as soon as the disk read finishes, so the app doesn't flash sign-in. */
    val state: Flow<SessionState>
    suspend fun current(): Session?
    suspend fun save(s: Session)
    suspend fun clear()
}

/** The real store: DataStore preferences on disk. */
class DataStoreSessionStore(private val dataStore: DataStore<Preferences>) : SessionStore {
    private val json = Json { ignoreUnknownKeys = true }

    override val session: Flow<Session?> = dataStore.data.map { prefs ->
        prefs[SESSION]?.let { runCatching { json.decodeFromString(Session.serializer(), it) }.getOrNull() }
    }

    override val state: Flow<SessionState> = session.map { SessionState.Ready(it) }

    override suspend fun current(): Session? = session.first()

    override suspend fun save(s: Session) {
        dataStore.edit { it[SESSION] = json.encodeToString(Session.serializer(), s) }
    }

    override suspend fun clear() {
        dataStore.edit { it.remove(SESSION) }
    }
}

sealed interface SessionState {
    data object Loading : SessionState
    data class Ready(val session: Session?) : SessionState
}
