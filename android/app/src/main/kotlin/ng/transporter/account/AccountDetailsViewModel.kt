package ng.transporter.account

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ng.transporter.model.User
import ng.transporter.network.TransporterApi
import ng.transporter.network.UpdateMeBody
import ng.transporter.network.userMessage
import ng.transporter.onboarding.OnboardingValidation
import ng.transporter.papers.PaperFiles
import ng.transporter.papers.PaperImport
import javax.inject.Inject

/** A photo change waiting for Save. */
sealed interface PhotoChange {
    /** A picked photo, already copied onto the phone. [preview] is null when it can't be drawn. */
    data class New(val path: String, val preview: ImageBitmap?) : PhotoChange
    data object Remove : PhotoChange
}

data class AccountDetailsState(
    val saved: User? = null,
    val name: String = "",
    val phone: String = "",
    /** The name was matched to their ID, so it can't be changed here. */
    val nameLocked: Boolean = false,
    val loadError: String? = null,
    val saving: Boolean = false,
    /** A picked photo is being copied onto the phone. */
    val photoBusy: Boolean = false,
    /** Nothing is sent until Save. */
    val pendingPhoto: PhotoChange? = null,
    val done: Boolean = false,
    val error: String? = null,
) {
    private val nameChanged: Boolean get() = !nameLocked && name.trim() != saved?.fullName
    private val cleanPhone: String? get() = OnboardingValidation.normalizePhone(phone)
    private val phoneChanged: Boolean get() = phone.trim() != saved?.phone.orEmpty() && cleanPhone != saved?.phone

    /** What the picture shows now: the waiting change, or what is saved. */
    val hasPhoto: Boolean
        get() = when (pendingPhoto) {
            is PhotoChange.New -> true
            PhotoChange.Remove -> false
            null -> saved?.photo != null
        }

    val canSave: Boolean
        get() = saved != null && !saving && !photoBusy && (nameChanged || phoneChanged || pendingPhoto != null) &&
            (!nameChanged || OnboardingValidation.isValidName(name)) && (!phoneChanged || cleanPhone != null)

    internal val hasDetailChanges: Boolean get() = nameChanged || phoneChanged

    /** Only what changed. */
    internal fun changes() = UpdateMeBody(name.trim().takeIf { nameChanged }, cleanPhone.takeIf { phoneChanged })
}

@HiltViewModel
class AccountDetailsViewModel @Inject constructor(private val api: TransporterApi, private val files: PaperFiles) : ViewModel() {
    private val _state = MutableStateFlow(AccountDetailsState())
    val state: StateFlow<AccountDetailsState> = _state

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loadError = null) }
            try {
                val me = api.me()
                val locked = api.verification().checks.any { it.kind == "nin" && it.status == "approved" }
                _state.update { it.copy(saved = me, name = me.fullName, phone = me.phone.orEmpty(), nameLocked = locked) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadError = e.userMessage()) }
            }
        }
    }

    fun setName(value: String) = _state.update { it.copy(name = value, done = false, error = null) }
    fun setPhone(value: String) = _state.update { it.copy(phone = value, done = false, error = null) }

    /** Copies the picked photo onto the phone and shows it. It is sent on Save. */
    fun setPhoto(uri: Uri?) {
        if (uri == null || _state.value.photoBusy) return // they closed the picker
        _state.update { it.copy(photoBusy = true, done = false, error = null) }
        viewModelScope.launch {
            try {
                when (val picked = files.importUri(FACE_SCOPE, "me", uri, allowPdf = false)) {
                    is PaperImport.Refused -> _state.update { it.copy(error = picked.message) }
                    is PaperImport.Added -> {
                        val preview = withContext(Dispatchers.IO) {
                            runCatching { BitmapFactory.decodeFile(picked.file.path)?.asImageBitmap() }.getOrNull()
                        }
                        _state.update { it.copy(pendingPhoto = PhotoChange.New(picked.file.path, preview)) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage()) }
            } finally {
                _state.update { it.copy(photoBusy = false) }
            }
        }
    }

    /** Takes the photo away on Save. A picked photo that was never saved is simply dropped. */
    fun removePhoto() {
        files.clear(FACE_SCOPE)
        _state.update {
            it.copy(pendingPhoto = if (it.saved?.photo != null) PhotoChange.Remove else null, done = false, error = null)
        }
    }

    /** The photo sheet was closed: an old photo error is not news any more. */
    fun clearError() = _state.update { it.copy(error = null) }

    /** Name and phone first, then the photo. What was saved stays saved if a later step fails. */
    fun save() {
        val s = _state.value
        if (!s.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                if (s.hasDetailChanges) {
                    val me = api.updateMe(s.changes())
                    _state.update { it.copy(saved = me, name = me.fullName, phone = me.phone.orEmpty()) }
                }
                when (val change = s.pendingPhoto) {
                    is PhotoChange.New -> uploadFace(api, change.path)
                    PhotoChange.Remove -> api.removePhoto()
                    null -> null
                }?.let { me -> _state.update { it.copy(saved = it.saved?.copy(photo = me.photo)) } }
                if (s.pendingPhoto != null) files.clear(FACE_SCOPE)
                _state.update { it.copy(pendingPhoto = null, saving = false, done = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = e.userMessage()) }
            }
        }
    }

    override fun onCleared() {
        files.clear(FACE_SCOPE) // a photo picked and never saved
    }
}
