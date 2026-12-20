package ng.transporter.network

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import ng.transporter.testing.testSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The real DataStore-backed store, against a throwaway file per test. */
class SessionStoreDataStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun newStore(): DataStoreSessionStore {
        val file = File(tmp.root, "session.preferences_pb")
        return DataStoreSessionStore(PreferenceDataStoreFactory.create(produceFile = { file }))
    }

    @Test
    fun startsEmpty_beforeAnySave() = runBlocking {
        val store = newStore()
        assertNull(store.current())
        assertEquals(SessionState.Ready(null), store.state.first())
    }

    @Test
    fun save_readsBackTheSession() = runBlocking {
        val store = newStore()
        val s = testSession(access = "a", refresh = "r", userId = "u9", role = "driver")
        store.save(s)
        assertEquals(s, store.current())
        assertEquals(SessionState.Ready(s), store.state.first())
    }

    @Test
    fun save_replacesThePreviousSession() = runBlocking {
        val store = newStore()
        store.save(testSession(access = "first"))
        val second = testSession(access = "second", role = "driver")
        store.save(second)
        assertEquals(second, store.current())
    }

    @Test
    fun clear_removesTheSession() = runBlocking {
        val store = newStore()
        store.save(testSession())
        store.clear()
        assertNull(store.current())
        assertEquals(SessionState.Ready(null), store.state.first())
    }
}
