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
import ng.transporter.model.Transfer
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

data class MoneyHistoryState(
    /** True only until the first answer; later reloads keep the list on screen. */
    val loading: Boolean = true,
    val error: String? = null,
    val transfers: List<Transfer> = emptyList(),
    val hasBankAccount: Boolean = false,
) {
    /** What is held back because there is nowhere to send it, in kobo. */
    val waitingKobo: Long get() = transfers.filter { it.status == "needs_account" }.sumOf { it.amountKobo }

    /** The card asking for bank details: only when something waits and no account is saved. */
    val needsBank: Boolean get() = waitingKobo > 0 && !hasBankAccount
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
                _state.update { it.copy(loading = false, transfers = transfers, hasBankAccount = bank != null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }
}
