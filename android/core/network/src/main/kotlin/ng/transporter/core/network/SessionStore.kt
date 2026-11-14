package ng.transporter.core.network

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import ng.transporter.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "session")
private val SESSION = stringPreferencesKey("session")

/**
 * Keeps the signed-in session on disk.
 * TODO: encrypt the refresh token at rest (Android Keystore) before launch.
 */
@Singleton
class SessionStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    val session: Flow<Session?> = context.dataStore.data.map { prefs ->
        prefs[SESSION]?.let { runCatching { json.decodeFromString<Session>(it) }.getOrNull() }
    }

    /** Loading until the disk read finishes, so the app doesn't flash sign-in. */
    val state: Flow<SessionState> = session.map { SessionState.Ready(it) }

    suspend fun current(): Session? = session.first()

    suspend fun save(s: Session) {
        context.dataStore.edit { it[SESSION] = json.encodeToString(Session.serializer(), s) }
    }

    suspend fun clear() {
        context.dataStore.edit { it.remove(SESSION) }
    }
}

sealed interface SessionState {
    data object Loading : SessionState
    data class Ready(val session: Session?) : SessionState
}
