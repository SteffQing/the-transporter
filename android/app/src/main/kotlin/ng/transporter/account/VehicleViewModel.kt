package ng.transporter.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.DriverMe
import ng.transporter.model.DriverProfile
import ng.transporter.network.ResponseCache
import ng.transporter.network.VerificationCheck
import ng.transporter.network.VerificationStatus
import ng.transporter.rider.Saved
import ng.transporter.network.TransporterApi
import ng.transporter.network.orThrow
import ng.transporter.network.userMessage
import ng.transporter.rider.Paper
import ng.transporter.rider.papersFrom
import javax.inject.Inject

data class VehicleState(
    /** False until loaded. */
    val loaded: Boolean = false,
    /** Where its papers stand; null until loaded or when there is no vehicle. */
    val papers: Paper? = null,
    /** Where the driver's licence stands; it belongs to the driver, so it shows with or without a vehicle. */
    val licence: Paper? = null,
    /** Their one vehicle; null when they have none. */
    val vehicle: DriverProfile? = null,
    val loadError: String? = null,
    val deleting: Boolean = false,
    val error: String? = null,
)

/** The driver's one vehicle, from GET /v1/driver/me. It is never edited: DELETE it and add the new one. */
@HiltViewModel
class VehicleViewModel @Inject constructor(
    private val api: TransporterApi,
    private val cache: ResponseCache,
) : ViewModel() {
    // For tests that don't care about saved answers.
    constructor(api: TransporterApi) : this(api, ResponseCache.None)

    private val _state = MutableStateFlow(VehicleState())
    val state: StateFlow<VehicleState> = _state

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loadError = null) }
            // The vehicle rarely changes: draw the saved one at once (Home saves it too), then check.
            if (!_state.value.loaded) {
                cache.get(Saved.DRIVER, DriverMe.serializer())?.let { saved ->
                    show(saved.driver, cache.get(Saved.CHECKS, VerificationStatus.serializer())?.checks.orEmpty())
                }
            }
            try {
                val d = api.driverMe().also { cache.put(Saved.DRIVER, DriverMe.serializer(), it) }.driver
                // Papers belong to the vehicle; a check that fails to load just leaves them unknown.
                val checks = runCatching { api.verification().also { cache.put(Saved.CHECKS, VerificationStatus.serializer(), it) }.checks }
                    .getOrDefault(emptyList())
                show(d, checks)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadError = e.userMessage()) }
            }
        }
    }

    private fun show(d: DriverProfile, checks: List<VerificationCheck>) {
        val all = papersFrom(d, checks)
        val papers = all.firstOrNull { it.kind == Paper.Kind.VEHICLE }
        val licence = all.firstOrNull { it.kind == Paper.Kind.LICENCE }
        val has = hasVehicle(d)
        _state.update { it.copy(loaded = true, vehicle = d.takeIf { has }, papers = papers.takeIf { has }, licence = licence) }
    }

    fun delete() {
        if (_state.value.deleting) return
        _state.update { it.copy(deleting = true, error = null) }
        viewModelScope.launch {
            try {
                api.deleteVehicle().orThrow()
                // Forget the saved vehicle too, or it would flash back on the next open.
                _state.value.vehicle?.let { d ->
                    cache.put(Saved.DRIVER, DriverMe.serializer(), DriverMe(d.copy(vehicleMake = "", vehicleModel = "", vehicleColor = "", plateNumber = "")))
                }
                _state.update { it.copy(vehicle = null, papers = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage()) }
            } finally {
                _state.update { it.copy(deleting = false) }
            }
        }
    }
}

internal fun hasVehicle(d: DriverProfile): Boolean = d.plateNumber.isNotBlank() && d.vehicleMake.isNotBlank()

/** "Silver Toyota Corolla", for the vehicle's title. */
internal fun vehicleName(d: DriverProfile): String = listOf(d.vehicleColor, d.vehicleMake, d.vehicleModel).filter { it.isNotBlank() }.joinToString(" ")

/** "ABC 123 XY, 4 seats". */
internal fun vehicleFacts(d: DriverProfile): String = listOf(d.plateNumber, if (d.seats == 1) "1 seat" else "${d.seats} seats").filter { it.isNotBlank() }.joinToString(", ")
