package ng.transporter.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.DriverProfile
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
    /** Their one vehicle; null when they have none. */
    val vehicle: DriverProfile? = null,
    val loadError: String? = null,
    val deleting: Boolean = false,
    val error: String? = null,
)

/** The driver's one vehicle, from GET /v1/driver/me. It is never edited: DELETE it and add the new one. */
@HiltViewModel
class VehicleViewModel @Inject constructor(private val api: TransporterApi) : ViewModel() {
    private val _state = MutableStateFlow(VehicleState())
    val state: StateFlow<VehicleState> = _state

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loadError = null) }
            try {
                val d = api.driverMe().driver
                // Papers belong to the vehicle; a check that fails to load just leaves them unknown.
                val checks = runCatching { api.verification().checks }.getOrDefault(emptyList())
                val papers = papersFrom(d, checks).firstOrNull { it.kind == Paper.Kind.VEHICLE }
                val has = hasVehicle(d)
                _state.update { it.copy(loaded = true, vehicle = d.takeIf { has }, papers = papers.takeIf { has }) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadError = e.userMessage()) }
            }
        }
    }

    fun delete() {
        if (_state.value.deleting) return
        _state.update { it.copy(deleting = true, error = null) }
        viewModelScope.launch {
            try {
                api.deleteVehicle().orThrow()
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
