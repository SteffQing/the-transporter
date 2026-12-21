package ng.transporter.booking

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.PassengerBooking
import ng.transporter.model.PayTo
import ng.transporter.model.ServerEvent
import ng.transporter.network.CancelBody
import ng.transporter.network.RateBody
import ng.transporter.network.RealtimeClient
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import retrofit2.HttpException
import javax.inject.Inject

/** What the screen is about. Every one of them comes from the server, never from a guess here. */
enum class BookingStep { WAITING, PAY, CHECKING, PART_PAID, PAID, DECLINED, EXPIRED, TIME_UP, CANCELLED, OVER }

/** Still going: these can be cancelled while the trip hasn't started. */
private val OPEN = setOf("pending", "approved", "confirmed")

data class BookingState(
    val loading: Boolean = true,
    val booking: PassengerBooking? = null,
    val loadError: String? = null,
    val payTo: PayTo? = null,
    val payError: String? = null,
    /** They said they sent it. The bank decides whether it arrived. */
    val saidSent: Boolean = false,
    val cancelling: Boolean = false,
    val cancelError: String? = null,
    val rating: Boolean = false,
    val rateError: String? = null,
) {
    val step: BookingStep
        get() = when (booking?.status) {
            "approved" -> {
                val got = payTo?.receivedKobo ?: 0
                when {
                    got > 0 && !saidSent -> BookingStep.PART_PAID
                    saidSent -> BookingStep.CHECKING
                    else -> BookingStep.PAY
                }
            }
            "confirmed" -> BookingStep.PAID
            "declined" -> BookingStep.DECLINED
            "expired" -> BookingStep.EXPIRED
            "released" -> BookingStep.TIME_UP
            "cancelled" -> BookingStep.CANCELLED
            "completed", "no_show" -> BookingStep.OVER
            else -> BookingStep.WAITING
        }

    /** Once the car has left it can't be cancelled any more. */
    val canCancel: Boolean
        get() = booking?.status in OPEN && booking?.tripStatus == "published"
    val payBy: String get() = payTo?.expiresAt?.ifBlank { null } ?: booking?.payBy.orEmpty()
}

/** One booking, from asking to the boarding code, kept true by events and by looking again. */
@HiltViewModel
class BookingViewModel @Inject constructor(
    private val handle: SavedStateHandle,
    private val api: TransporterApi,
    realtime: RealtimeClient,
) : ViewModel() {
    private val id = handle.get<String>("id").orEmpty()
    private val _state = MutableStateFlow(BookingState(saidSent = handle.get<Boolean>(SAID_SENT) ?: false))
    val state: StateFlow<BookingState> = _state
    private var job: Job? = null

    init {
        refresh()
        viewModelScope.launch {
            realtime.events.collect { e ->
                val ours = when (e) {
                    is ServerEvent.BookingChanged -> e.bookingId == id
                    is ServerEvent.PlannedTripChanged -> e.tripId == _state.value.booking?.tripId
                    else -> false
                }
                if (ours) refresh(force = true)
            }
        }
    }

    /** Events aren't replayed after a lost connection, so the screen also asks when it returns and while waiting. */
    fun refresh(force: Boolean = false) {
        if (job?.isActive == true) {
            if (!force) return
            job?.cancel()
        }
        job = viewModelScope.launch {
            _state.update { it.copy(loading = it.booking == null, loadError = null) }
            try {
                val booking = api.booking(id)
                _state.update { it.copy(loading = false, booking = booking, cancelError = it.cancelError.takeIf { _ -> booking.status in OPEN }) }
                if (booking.status == "approved") loadAccount()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // With something on screen a failed look is quiet; the next one is seconds away.
                _state.update { it.copy(loading = false, loadError = if (it.booking == null) e.userMessage() else null) }
            }
        }
    }

    private suspend fun loadAccount() {
        try {
            val payTo = api.payBooking(id).payTo
            val more = payTo.receivedKobo > (_state.value.payTo?.receivedKobo ?: 0)
            // Something came but not everything: that is the answer they were waiting for.
            if (more) setSaidSent(false)
            _state.update { it.copy(payTo = payTo, payError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Refused means it was paid or released a moment ago: the booking knows which.
            if (e is HttpException && e.code() == CONFLICT) {
                val booking = api.booking(id)
                _state.update { it.copy(booking = booking) }
                if (booking.status != "approved") return
            }
            _state.update { it.copy(payError = if (it.payTo == null) e.userMessage() else null) }
        }
    }

    fun sent() {
        setSaidSent(true)
        refresh()
    }

    fun showAccountAgain() = setSaidSent(false)

    private fun setSaidSent(value: Boolean) {
        handle[SAID_SENT] = value
        _state.update { it.copy(saidSent = value) }
    }

    fun cancel() {
        if (!_state.value.canCancel || _state.value.cancelling) return
        _state.update { it.copy(cancelling = true, cancelError = null) }
        viewModelScope.launch {
            try {
                api.cancelBooking(id, CancelBody(refundKobo = _state.value.booking?.cancelRefundKobo))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(cancelError = e.userMessage()) }
            }
            // Either way the server says how it ended, also when only the answer was lost.
            _state.update { it.copy(cancelling = false) }
            refresh(force = true)
        }
    }

    fun rate(stars: Int) {
        val b = _state.value.booking ?: return
        if (b.myRating != null || _state.value.rating) return
        _state.update { it.copy(rating = true, rateError = null) }
        viewModelScope.launch {
            try {
                api.rate(id, RateBody(stars))
                _state.update { it.copy(rating = false, booking = it.booking?.copy(myRating = stars)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(rating = false, rateError = e.userMessage()) }
                refresh() // it may have been saved, with only the answer lost
            }
        }
    }

    private companion object {
        const val SAID_SENT = "said_sent"
        const val CONFLICT = 409
    }
}
