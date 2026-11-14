package ng.transporter.rider.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.core.model.PickupPoint
import ng.transporter.core.model.Quote
import ng.transporter.core.model.VirtualAccount
import ng.transporter.core.network.RequestTripBody
import ng.transporter.core.network.TransporterApi
import ng.transporter.core.network.UpdateMeBody
import ng.transporter.core.network.userMessage
import javax.inject.Inject

data class HomeState(
    val points: List<PickupPoint> = emptyList(),
    val pickup: PickupPoint? = null,
    val dropoff: PickupPoint? = null,
    val seats: Int = 1,
    val payWithWallet: Boolean = true,
    val quote: Quote? = null,
    val balanceKobo: Long? = null,
    val fullName: String = "",
    val topUpAccount: VirtualAccount? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(private val api: TransporterApi) : ViewModel() {
    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state

    /** One-off: navigate to the trip screen. */
    private val _openTrip = Channel<String>(Channel.BUFFERED)
    val openTrip = _openTrip.receiveAsFlow()

    init { refresh() }

    fun refresh() = viewModelScope.launch {
        runCatching {
            // Resume an open trip if the app was closed mid-ride.
            api.trips().trips.firstOrNull { it.status.isOpen }?.let { _openTrip.send(it.id); return@launch }
            val points = api.pickupPoints().points
            val me = api.me()
            val wallet = api.wallet()
            _state.update { it.copy(points = points, fullName = me.fullName, balanceKobo = wallet.balanceKobo) }
        }.onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
    }

    fun selectPickup(p: PickupPoint) { _state.update { it.copy(pickup = p) }; requote() }
    fun selectDropoff(p: PickupPoint) { _state.update { it.copy(dropoff = p) }; requote() }
    fun setSeats(n: Int) { _state.update { it.copy(seats = n.coerceIn(1, 4)) }; requote() }
    fun setPayWithWallet(v: Boolean) = _state.update { it.copy(payWithWallet = v) }
    fun onName(v: String) = _state.update { it.copy(fullName = v) }

    private fun requote() {
        val s = _state.value
        val from = s.pickup ?: return
        val to = s.dropoff ?: return
        if (from.id == to.id) { _state.update { it.copy(quote = null, error = "Pickup and drop-off must differ") }; return }
        viewModelScope.launch {
            runCatching { api.quote(from.id, to.id, s.seats) }
                .onSuccess { q -> _state.update { it.copy(quote = q, error = null) } }
                .onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
        }
    }

    fun requestTrip() = action {
        val s = _state.value
        val trip = api.requestTrip(RequestTripBody(
            pickupPointId = s.pickup!!.id, dropoffPointId = s.dropoff!!.id, seats = s.seats,
            paymentMethod = if (s.payWithWallet) "wallet" else "cash",
        ))
        _openTrip.send(trip.id)
    }

    /** Shows the rider's personal account number to transfer into. */
    fun showTopUp() = action {
        if (_state.value.fullName.isNotBlank()) api.updateMe(UpdateMeBody(fullName = _state.value.fullName))
        val va = api.virtualAccount()
        _state.update { it.copy(topUpAccount = va) }
    }

    private fun action(block: suspend () -> Unit) = viewModelScope.launch {
        _state.update { it.copy(loading = true, error = null) }
        runCatching { block() }.onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
        _state.update { it.copy(loading = false) }
    }
}
