package ng.transporter.papers

import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import ng.transporter.network.TransporterApi
import ng.transporter.network.VerificationCheck
import okhttp3.MultipartBody
import javax.inject.Inject

const val NIN_FIELD = "nin"
private const val NIN_LENGTH = 11

/** The ID check when people review it: the NIN, its slip and a selfie. */
@HiltViewModel
class NinViewModel @Inject constructor(
    api: TransporterApi,
    files: PaperFiles,
    handle: SavedStateHandle,
) : PapersViewModel(api, files, handle, "nin", listOf(PaperSlot.NinSlip, PaperSlot.Selfie), listOf(NIN_FIELD)) {
    init {
        load()
    }

    override fun clean(key: String, value: String): String = value.filter(Char::isDigit).take(NIN_LENGTH)

    override fun canSend(s: PapersState): Boolean =
        s.phase == PapersPhase.Form && s.busy.isEmpty() && s.field(NIN_FIELD).length == NIN_LENGTH &&
            s.files.containsKey(PaperSlot.NinSlip) && s.files.containsKey(PaperSlot.Selfie)

    override fun textParts(s: PapersState): List<MultipartBody.Part> =
        listOf(MultipartBody.Part.createFormData("nin", s.field(NIN_FIELD)))

    override suspend fun submitParts(parts: List<MultipartBody.Part>): VerificationCheck = api.submitNin(parts)
}
