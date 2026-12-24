package ng.transporter.network

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The last answer to each screen's calls, kept on the phone so a screen can
 * draw at once and refresh quietly behind it (no skeleton on every open).
 * Answers are kept per signed-in person and wiped on sign-out. A missing or
 * unreadable entry is just a miss: the screen loads as it always did.
 */
interface ResponseCache {
    suspend fun <T> get(key: String, serializer: KSerializer<T>): T?
    suspend fun <T> put(key: String, serializer: KSerializer<T>, value: T)
    suspend fun clear()

    /** Keeps nothing: for tests and previews that don't care. */
    object None : ResponseCache {
        override suspend fun <T> get(key: String, serializer: KSerializer<T>): T? = null
        override suspend fun <T> put(key: String, serializer: KSerializer<T>, value: T) = Unit
        override suspend fun clear() = Unit
    }
}

/** Files in the app's private cache folder, plus a copy in memory for this run. */
class DiskResponseCache(
    context: Context,
    private val json: Json,
    private val sessions: SessionStore,
) : ResponseCache {
    private val dir = File(context.cacheDir, "responses")
    private val memory = ConcurrentHashMap<String, String>()

    private suspend fun fileKey(key: String): String? =
        sessions.current()?.userId?.let { user -> "${user.filter { it.isLetterOrDigit() || it == '-' }}-$key" }

    override suspend fun <T> get(key: String, serializer: KSerializer<T>): T? {
        val k = fileKey(key) ?: return null
        val text = memory[k] ?: withContext(Dispatchers.IO) {
            runCatching { File(dir, "$k.json").takeIf { it.isFile }?.readText() }.getOrNull()
        }?.also { memory[k] = it } ?: return null
        return runCatching { json.decodeFromString(serializer, text) }.getOrNull()
    }

    override suspend fun <T> put(key: String, serializer: KSerializer<T>, value: T) {
        val k = fileKey(key) ?: return
        val text = runCatching { json.encodeToString(serializer, value) }.getOrNull() ?: return
        memory[k] = text
        withContext(Dispatchers.IO) {
            runCatching {
                dir.mkdirs()
                val tmp = File(dir, "$k.json.tmp")
                tmp.writeText(text)
                tmp.renameTo(File(dir, "$k.json"))
            }
        }
    }

    override suspend fun clear() {
        memory.clear()
        withContext(Dispatchers.IO) { runCatching { dir.deleteRecursively() } }
    }
}
