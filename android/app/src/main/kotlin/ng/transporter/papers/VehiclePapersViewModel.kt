package ng.transporter.papers

import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import ng.transporter.network.TransporterApi
import ng.transporter.network.VerificationCheck
import okhttp3.MultipartBody
import javax.inject.Inject

object VehicleRules {
    const val PLATE = "plate"
    const val POLICY = "policy"
    private const val PLATE_LIMIT = 12
    private const val POLICY_LIMIT = 40

    /** The four photos of the car, then the two papers. */
    val carPhotos = listOf(PaperSlot.Front, PaperSlot.Back, PaperSlot.Side, PaperSlot.Inside)
    val papers = listOf(PaperSlot.Insurance, PaperSlot.Ownership)
    val all = carPhotos + papers

    fun cleanPlate(raw: String): String =
        raw.uppercase().filter { it.isLetterOrDigit() || it == '-' || it == ' ' }.take(PLATE_LIMIT)

    fun cleanPolicy(raw: String): String = raw.take(POLICY_LIMIT)

    fun added(s: PapersState): Int = all.count { s.files.containsKey(it) }
}

@HiltViewModel
class VehiclePapersViewModel @Inject constructor(
    api: TransporterApi,
    files: PaperFiles,
    handle: SavedStateHandle,
) : PapersViewModel(api, files, handle, "vehicle", VehicleRules.all, listOf(VehicleRules.PLATE, VehicleRules.POLICY)) {
    init {
        load()
    }

    override fun clean(key: String, value: String): String = when (key) {
        VehicleRules.PLATE -> VehicleRules.cleanPlate(value)
        VehicleRules.POLICY -> VehicleRules.cleanPolicy(value)
        else -> value
    }

    override fun canSend(s: PapersState): Boolean =
        s.phase == PapersPhase.Form && s.busy.isEmpty() &&
            s.field(VehicleRules.PLATE).isNotBlank() &&
            VehicleRules.added(s) == VehicleRules.all.size

    override fun textParts(s: PapersState): List<MultipartBody.Part> = buildList {
        add(MultipartBody.Part.createFormData("plate_number", s.field(VehicleRules.PLATE).trim()))
        val policy = s.field(VehicleRules.POLICY).trim()
        if (policy.isNotEmpty()) add(MultipartBody.Part.createFormData("insurance_policy", policy))
    }

    override suspend fun submitParts(parts: List<MultipartBody.Part>): VerificationCheck = api.submitVehiclePapers(parts)

    /** The car we already know about, so the plate is only typed again when it changed. */
    override suspend fun prefill() {
        if (state.value.field(VehicleRules.PLATE).isNotBlank()) return
        val plate = try {
            api.driverMe().driver.plateNumber
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        if (plate.isNotBlank() && state.value.field(VehicleRules.PLATE).isBlank()) setField(VehicleRules.PLATE, plate)
    }
}
