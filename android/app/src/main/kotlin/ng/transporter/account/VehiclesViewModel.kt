package ng.transporter.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.Vehicle
import ng.transporter.network.TransporterApi
import ng.transporter.network.orThrow
import ng.transporter.network.userMessage
import javax.inject.Inject

data class VehiclesState(
    /** Null until loaded. The first is the one trips use. */
    val vehicles: List<Vehicle>? = null,
    val loadError: String? = null,
    /** The id of the vehicle being deleted. */
    val deleting: String? = null,
    val error: String? = null,
)

/** A driver's vehicles: GET /v1/driver/vehicles, and DELETE one. Vehicles are never edited. */
@HiltViewModel
class VehiclesViewModel @Inject constructor(private val api: TransporterApi) : ViewModel() {
    private val _state = MutableStateFlow(VehiclesState())
    val state: StateFlow<VehiclesState> = _state

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loadError = null) }
            try {
                val list = api.vehicles().vehicles
                _state.update { it.copy(vehicles = list) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadError = e.userMessage()) }
            }
        }
    }

    fun delete(id: String) {
        if (_state.value.deleting != null) return
        _state.update { it.copy(deleting = id, error = null) }
        viewModelScope.launch {
            try {
                api.deleteVehicle(id).orThrow()
                _state.update { s -> s.copy(vehicles = s.vehicles?.filterNot { it.id == id }) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage()) }
            } finally {
                _state.update { it.copy(deleting = null) }
            }
        }
    }
}

/** "Silver Toyota Corolla", for a vehicle's title. */
internal fun vehicleName(v: Vehicle): String = listOf(v.vehicleColor, v.vehicleMake, v.vehicleModel).filter { it.isNotBlank() }.joinToString(" ")

/** "ABC 123 XY, 4 seats". */
internal fun vehicleFacts(v: Vehicle): String = listOf(v.plateNumber, if (v.seats == 1) "1 seat" else "${v.seats} seats").filter { it.isNotBlank() }.joinToString(", ")
