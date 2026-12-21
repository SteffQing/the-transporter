package ng.transporter.papers

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.network.ConsentBody
import ng.transporter.network.LegalDocument
import ng.transporter.network.TransporterApi
import ng.transporter.network.VerificationCheck
import ng.transporter.network.apiProblem
import ng.transporter.network.userMessage
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import retrofit2.HttpException
import java.io.File

enum class PapersPhase { Loading, LoadError, Form, Sending, Checking, Approved }

data class PapersState(
    val phase: PapersPhase = PapersPhase.Loading,
    val loadError: String? = null,
    /** Set when a reviewer turned the last check down: their words, maybe blank. */
    val note: String? = null,
    val fields: Map<String, String> = emptyMap(),
    val files: Map<PaperSlot, PaperFile> = emptyMap(),
    /** Slots whose file is being copied and shrunk right now. */
    val busy: Set<PaperSlot> = emptySet(),
    val problems: Map<PaperSlot, String> = emptyMap(),
    /** The legal text waiting for a yes before the send goes again. */
    val consent: LegalDocument? = null,
    val agreeing: Boolean = false,
    val error: String? = null,
) {
    fun field(key: String): String = fields[key].orEmpty()
    val sending: Boolean get() = phase == PapersPhase.Sending
}

private const val KEY_PENDING_SLOT = "pending_slot"
private const val KEY_PENDING_CAMERA = "pending_camera"
private const val CONSENT_PREFIX = "consent_required:"
private const val HTTP_CONFLICT = 409
private const val MSG_NOT_THERE_ANYMORE = "That file is gone. Add it again."
private const val MSG_NO_CACHE = "We couldn't get ready for the camera. Try choosing from your phone."

/**
 * What the licence and the vehicle papers share: load the last check, keep the form
 * (also across the camera app killing ours), send it, ask for consent when the server
 * wants it, and delete the copies once the server has them.
 *
 * Typed fields, the copied file paths, the tile being filled and the pending camera
 * file live in the [SavedStateHandle]. Nothing here is ever logged.
 */
abstract class PapersViewModel(
    protected val api: TransporterApi,
    protected val files: PaperFiles,
    private val handle: SavedStateHandle,
    /** "licence" or "vehicle": the check's kind, and the scope of the cached copies. */
    private val kind: String,
    private val slots: List<PaperSlot>,
    private val fieldKeys: List<String>,
) : ViewModel() {
    private val _state = MutableStateFlow(restore())
    val state: StateFlow<PapersState> = _state

    private var loadJob: Job? = null

    /** The text to show in a field, with the characters this field never takes removed. */
    protected abstract fun clean(key: String, value: String): String

    /** True when everything the server needs is in place. */
    abstract fun canSend(s: PapersState): Boolean

    protected abstract fun textParts(s: PapersState): List<MultipartBody.Part>

    /** Fills in what we already know once the form is going to be shown. */
    protected open suspend fun prefill() {}

    // ---- loading ----

    fun load() = startLoad(spinner = true)

    /** Back from another app: a check that was being reviewed may have an answer now. */
    fun onResume() {
        if (_state.value.phase == PapersPhase.Checking) startLoad(spinner = false)
    }

    private fun startLoad(spinner: Boolean) {
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            if (spinner) _state.update { it.copy(phase = PapersPhase.Loading, loadError = null) }
            try {
                show(api.verification().checks.firstOrNull { it.kind == kind })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (spinner) _state.update { it.copy(phase = PapersPhase.LoadError, loadError = e.userMessage()) }
            }
        }
    }

    private suspend fun show(check: VerificationCheck?) {
        when (check?.status) {
            "approved" -> done(PapersPhase.Approved)
            "submitted" -> done(PapersPhase.Checking)
            else -> {
                // Never sent, or turned down: the form, with the reviewer's words on top.
                _state.update { it.copy(phase = PapersPhase.Form, note = check?.takeIf { c -> c.status == "rejected" }?.note) }
                prefill()
            }
        }
    }

    /** The server has the papers (or has decided): our copies and typed numbers go. */
    private fun done(phase: PapersPhase) {
        files.clear(kind)
        forgetDraft()
        _state.update { it.copy(phase = phase, note = null, fields = emptyMap(), files = emptyMap(), busy = emptySet(), problems = emptyMap(), error = null) }
    }

    // ---- the form ----

    fun setField(key: String, value: String) {
        val cleaned = clean(key, value)
        handle[fieldKey(key)] = cleaned
        _state.update { it.copy(fields = it.fields + (key to cleaned), error = null) }
    }

    fun beginPick(slot: PaperSlot) {
        handle[KEY_PENDING_SLOT] = slot.name
    }

    /** The empty file the camera app should write into, or null when we can't make one. */
    fun beginCamera(slot: PaperSlot): File? {
        handle[KEY_PENDING_SLOT] = slot.name
        val target = try {
            files.newCaptureFile(kind)
        } catch (e: Exception) {
            problem(slot, MSG_NO_CACHE)
            return null
        }
        handle[KEY_PENDING_CAMERA] = target.path
        return target
    }

    /** A gallery or document pick came back; null when the person backed out. */
    fun onPicked(uri: Uri?) {
        val slot = takePendingSlot() ?: return
        if (uri == null) return
        add(slot) { files.importUri(kind, slot.key, uri, slot.allowsPdf) }
    }

    fun onCameraResult(saved: Boolean) {
        val slot = takePendingSlot()
        val path = handle.get<String>(KEY_PENDING_CAMERA)
        handle.remove<String>(KEY_PENDING_CAMERA)
        if (path == null) return
        if (!saved || slot == null) {
            files.delete(path)
            return
        }
        add(slot) { files.importCapture(kind, slot.key, File(path)) }
    }

    /** The picker or camera could not be opened at all. */
    fun onPickerProblem(message: String) {
        val slot = takePendingSlot()
        handle.get<String>(KEY_PENDING_CAMERA)?.let { files.delete(it) }
        handle.remove<String>(KEY_PENDING_CAMERA)
        if (slot != null) problem(slot, message)
    }

    fun removeFile(slot: PaperSlot) {
        _state.value.files[slot]?.let { files.delete(it.path) }
        forgetFile(slot)
        _state.update { it.copy(files = it.files - slot, problems = it.problems - slot, error = null) }
    }

    private fun add(slot: PaperSlot, import: suspend () -> PaperImport) {
        viewModelScope.launch {
            _state.update { it.copy(busy = it.busy + slot, problems = it.problems - slot, error = null) }
            val result = try {
                import()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PaperImport.Refused(MSG_UNREADABLE)
            }
            when (result) {
                is PaperImport.Added -> {
                    _state.value.files[slot]?.let { files.delete(it.path) }
                    handle[fileKey(slot)] = result.file.path
                    handle[nameKey(slot)] = result.file.name
                    _state.update { it.copy(files = it.files + (slot to result.file), busy = it.busy - slot) }
                }
                is PaperImport.Refused -> _state.update { it.copy(busy = it.busy - slot, problems = it.problems + (slot to result.message)) }
            }
        }
    }

    private fun problem(slot: PaperSlot, message: String) {
        _state.update { it.copy(problems = it.problems + (slot to message)) }
    }

    // ---- sending ----

    fun send() {
        viewModelScope.launch { submit() }
    }

    private suspend fun submit() {
        val s = _state.value
        if (!canSend(s)) return
        val gone = slots.filter { slot -> s.files[slot]?.let { !files.owns(it.path) } == true }
        if (gone.isNotEmpty()) {
            gone.forEach { forgetFile(it) }
            _state.update { st -> st.copy(files = st.files - gone.toSet(), problems = st.problems + gone.associateWith { MSG_NOT_THERE_ANYMORE }) }
            return
        }
        _state.update { it.copy(phase = PapersPhase.Sending, error = null) }
        try {
            val parts = textParts(s) + slots.mapNotNull { slot -> s.files[slot]?.let { filePart(slot, it) } }
            val check = submitParts(parts)
            done(if (check.status == "approved") PapersPhase.Approved else PapersPhase.Checking)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e)
        }
    }

    protected abstract suspend fun submitParts(parts: List<MultipartBody.Part>): VerificationCheck

    private suspend fun failed(e: Exception) {
        // The code is read before the body: the body can be read only once.
        if ((e as? HttpException)?.code() == HTTP_CONFLICT) {
            _state.update { it.copy(phase = PapersPhase.Form) }
            try {
                show(api.verification().checks.firstOrNull { it.kind == kind })
            } catch (inner: CancellationException) {
                throw inner
            } catch (inner: Exception) {
                done(PapersPhase.Checking)
            }
            return
        }
        val problem = e.apiProblem()
        when {
            problem != null && problem.code.startsWith(CONSENT_PREFIX) -> askConsent(problem.code.removePrefix(CONSENT_PREFIX))
            problem != null -> _state.update { it.copy(phase = PapersPhase.Form, error = problem.message) }
            else -> _state.update { it.copy(phase = PapersPhase.Form, error = e.userMessage()) }
        }
    }

    private suspend fun askConsent(document: String) {
        try {
            val doc = api.legalDocument(document)
            _state.update { it.copy(phase = PapersPhase.Form, consent = doc) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(phase = PapersPhase.Form, error = e.userMessage()) }
        }
    }

    /** "Agree and continue": record the yes, then send again. It may ask twice, once per document. */
    fun agree() {
        val doc = _state.value.consent ?: return
        if (_state.value.agreeing) return
        viewModelScope.launch {
            _state.update { it.copy(agreeing = true) }
            try {
                api.acceptConsent(ConsentBody(doc.document, doc.version))
                _state.update { it.copy(consent = null, agreeing = false) }
                submit()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(consent = null, agreeing = false, error = e.userMessage()) }
            }
        }
    }

    fun cancelConsent() {
        _state.update { it.copy(consent = null) }
    }

    private fun filePart(slot: PaperSlot, f: PaperFile): MultipartBody.Part {
        val type = if (f.isPdf) "application/pdf" else "image/jpeg"
        val ext = if (f.isPdf) "pdf" else "jpg"
        return MultipartBody.Part.createFormData(slot.part, "${slot.key}.$ext", File(f.path).asRequestBody(type.toMediaType()))
    }

    // ---- what survives the camera app killing ours ----

    private fun fieldKey(key: String) = "field:$key"
    private fun fileKey(slot: PaperSlot) = "file:${slot.name}"
    private fun nameKey(slot: PaperSlot) = "name:${slot.name}"

    private fun takePendingSlot(): PaperSlot? {
        val name = handle.get<String>(KEY_PENDING_SLOT)
        handle.remove<String>(KEY_PENDING_SLOT)
        return slots.firstOrNull { it.name == name }
    }

    private fun forgetFile(slot: PaperSlot) {
        handle.remove<String>(fileKey(slot))
        handle.remove<String>(nameKey(slot))
    }

    private fun forgetDraft() {
        slots.forEach { forgetFile(it) }
        fieldKeys.forEach { handle.remove<String>(fieldKey(it)) }
        handle.remove<String>(KEY_PENDING_SLOT)
        handle.remove<String>(KEY_PENDING_CAMERA)
    }

    private fun restore(): PapersState {
        val fields = fieldKeys.mapNotNull { key -> handle.get<String>(fieldKey(key))?.let { key to it } }.toMap()
        val restored = slots.mapNotNull { slot ->
            val path = handle.get<String>(fileKey(slot)) ?: return@mapNotNull null
            if (!files.owns(path)) {
                forgetFile(slot)
                return@mapNotNull null
            }
            slot to PaperFile(path, handle.get<String>(nameKey(slot)) ?: slot.label, path.endsWith(".pdf"))
        }.toMap()
        return PapersState(fields = fields, files = restored)
    }
}
