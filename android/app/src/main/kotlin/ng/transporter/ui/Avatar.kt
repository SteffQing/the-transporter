package ng.transporter.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ng.transporter.network.TransporterApi
import javax.inject.Inject
import javax.inject.Singleton

/** Profile photos. They are small and few, so the last ones seen stay in memory. */
@Singleton
class Photos @Inject constructor(private val api: TransporterApi) {
    private val seen = LruCache<String, ImageBitmap>(KEPT)

    fun ready(name: String): ImageBitmap? = seen.get(name)

    /** Null when it can't be loaded: initials are fine. */
    suspend fun load(name: String): ImageBitmap? = ready(name) ?: try {
        withContext(Dispatchers.IO) {
            val bytes = api.photo(name).use { it.bytes() }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }?.also { seen.put(name, it) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val KEPT = 24
    }
}

/** Set once at the top of the app. Null in tests and previews: everyone shows initials. */
val LocalPhotos = staticCompositionLocalOf<Photos?> { null }

/** Someone's photo, or their initials until it loads or when there is none. */
@Composable
fun Avatar(
    photo: String?,
    initials: String,
    background: Color,
    ink: Color,
    modifier: Modifier = Modifier.size(TSize.avatar),
    initialsStyle: TextStyle = TText.bodyStrong,
) {
    val photos = LocalPhotos.current
    val image by produceState(photo?.let { photos?.ready(it) }, photo) {
        value = photo?.let { photos?.load(it) }
    }
    Box(modifier.clip(CircleShape).background(background), contentAlignment = Alignment.Center) {
        val shown = image
        if (shown != null) {
            Image(shown, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        } else {
            Text(initials.ifBlank { "?" }, style = initialsStyle.copy(color = ink), maxLines = 1)
        }
    }
}

/** "Tunde Adeyemi" is TA. */
fun initialsOf(name: String): String =
    name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
