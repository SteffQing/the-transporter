package ng.transporter.money

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.BankAccount
import ng.transporter.model.Transfer
import ng.transporter.model.readyKobo
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

data class MoneyHistoryState(
    /** True only until the first answer; later reloads keep the list on screen. */
    val loading: Boolean = true,
    val error: String? = null,
    val transfers: List<Transfer> = emptyList(),
    val bank: BankAccount? = null,
    val withdrawing: Boolean = false,
    val withdrawError: String? = null,
    /** How much was just sent on its way, until the next visit. */
    val withdrawnKobo: Long = 0,
) {
    val hasBankAccount: Boolean get() = bank != null
    val readyKobo: Long get() = transfers.readyKobo

    /** Why the last withdrawal came back, in the words of whoever checked it. */
    val sentBack: String? get() = transfers.firstOrNull { it.status == "ready" && !it.note.isNullOrBlank() }?.note

    /** Someone has to approve some of it first. Without that, it goes to the bank straight away. */
    val beingChecked: Boolean get() = transfers.any { it.status == "requested" }
    val canWithdraw: Boolean get() = readyKobo > 0 && hasBankAccount

    /** The card asking for bank details: only when something waits and no account is saved. */
    val needsBank: Boolean get() = readyKobo > 0 && !hasBankAccount
}

@HiltViewModel
class MoneyHistoryViewModel @Inject constructor(private val api: TransporterApi) : ViewModel() {
    private val _state = MutableStateFlow(MoneyHistoryState())
    val state: StateFlow<MoneyHistoryState> = _state

    private var job: Job? = null

    init {
        load()
    }

    /** First load, "Try again", and coming back to the screen (so it is right after adding a bank). */
    fun load() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            _state.update { if (it.transfers.isEmpty()) it.copy(loading = true, error = null) else it.copy(error = null) }
            try {
                val transfers = api.transfers().transfers
                val bank = api.bankAccount().bankAccount
                _state.update { it.copy(loading = false, transfers = transfers, bank = bank) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }

    /** Sends everything that is ready to the saved account. */
    fun withdraw() {
        val s = _state.value
        if (!s.canWithdraw || s.withdrawing) return
        // A reload that started earlier would bring back the old list.
        job?.cancel()
        _state.update { it.copy(withdrawing = true, withdrawError = null, withdrawnKobo = 0) }
        viewModelScope.launch {
            try {
                val sent = api.withdraw()
                _state.update { it.copy(withdrawing = false, transfers = sent.transfers, withdrawnKobo = sent.withdrawnKobo) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The answer may have been lost after the server acted, so the list is read again
                // instead of guessing. Asking twice is safe: money is ready only once.
                _state.update { it.copy(withdrawing = false, withdrawError = e.userMessage()) }
                load()
            }
        }
    }
}
