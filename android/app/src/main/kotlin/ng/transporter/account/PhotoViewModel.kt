package ng.transporter.account

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.User
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import ng.transporter.papers.PaperFiles
import ng.transporter.papers.PaperImport
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import javax.inject.Inject

/** Copies of a picked profile photo live under this name until the server has them. */
internal const val FACE_SCOPE = "face"

/**
 * Shrinks the picked photo and sends it. Null, with [refused] told why, when the
 * file can't be used; the copy is always deleted afterwards.
 */
internal suspend fun sendFace(api: TransporterApi, files: PaperFiles, uri: Uri, refused: (String) -> Unit): User? =
    when (val picked = files.importUri(FACE_SCOPE, "me", uri, allowPdf = false)) {
        is PaperImport.Refused -> {
            refused(picked.message)
            null
        }
        is PaperImport.Added -> try {
            val file = File(picked.file.path)
            api.setPhoto(MultipartBody.Part.createFormData("photo", "photo.jpg", file.asRequestBody("image/jpeg".toMediaType())))
        } finally {
            files.clear(FACE_SCOPE)
        }
    }

data class PhotoState(
    val busy: Boolean = false,
    val error: String? = null,
)

/** Sets or removes the profile photo for screens that only show it (Profile). */
@HiltViewModel
class PhotoViewModel @Inject constructor(
    private val api: TransporterApi,
    private val files: PaperFiles,
) : ViewModel() {
    private val _state = MutableStateFlow(PhotoState())
    val state: StateFlow<PhotoState> = _state

    private val _changed = Channel<User>(Channel.BUFFERED)

    /** The person as the server has them after a photo was saved or removed. */
    val changed: Flow<User> = _changed.receiveAsFlow()

    fun setPhoto(uri: Uri?) {
        if (uri == null) return // they closed the picker
        act { sendFace(api, files, uri) { message -> _state.update { it.copy(error = message) } } }
    }

    fun removePhoto() = act { api.removePhoto() }

    fun clearError() = _state.update { it.copy(error = null) }

    private fun act(block: suspend () -> User?) {
        if (_state.value.busy) return
        _state.update { PhotoState(busy = true) }
        viewModelScope.launch {
            try {
                block()?.let { _changed.send(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage()) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }
}
