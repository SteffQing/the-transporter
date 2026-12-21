package ng.transporter.money

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.Bank
import ng.transporter.model.BankAccount
import ng.transporter.model.readyKobo
import ng.transporter.network.BankAccountBody
import ng.transporter.network.TransporterApi
import ng.transporter.network.apiProblem
import ng.transporter.network.userMessage
import javax.inject.Inject

const val ACCOUNT_DIGITS = 10
const val MSG_SAVED = "Saved."
const val MSG_SAVED_AND_PAYING = "Saved. Anything waiting for you is on its way."
const val MSG_SAVED_CAN_WITHDRAW = "Saved. You can withdraw your money from Refunds and payouts."

data class BankAccountState(
    val loading: Boolean = true,
    val loadError: String? = null,
    val banks: List<Bank> = emptyList(),
    val saved: BankAccount? = null,
    /** True while the form is shown over (or instead of) the saved account. */
    val editing: Boolean = false,
    val bank: Bank? = null,
    /** Held in memory only: never in saved state, never logged, cleared once saved. */
    val number: String = "",
    val saving: Boolean = false,
    /** Under the account number: a name that doesn't match, or a number the bank doesn't know. */
    val numberError: String? = null,
    val error: String? = null,
    /** "Saved." once an account was just saved, with a second line when money was waiting. */
    val confirmation: String? = null,
) {
    val showForm: Boolean get() = !loading && loadError == null && (saved == null || editing)
    val canSave: Boolean get() = bank != null && number.length == ACCOUNT_DIGITS && !saving
}

@HiltViewModel
class BankAccountViewModel @Inject constructor(private val api: TransporterApi) : ViewModel() {
    private val _state = MutableStateFlow(BankAccountState())
    val state: StateFlow<BankAccountState> = _state

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, loadError = null) }
            try {
                val banks = api.banks().banks
                val account = api.bankAccount().bankAccount
                _state.update { it.copy(loading = false, banks = banks, saved = account) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, loadError = e.userMessage()) }
            }
        }
    }

    fun pickBank(bank: Bank) {
        _state.update { it.copy(bank = bank, numberError = null, error = null) }
    }

    fun setNumber(raw: String) {
        _state.update { it.copy(number = raw.filter(Char::isDigit).take(ACCOUNT_DIGITS), numberError = null, error = null) }
    }

    fun change() {
        _state.update { it.copy(editing = true, confirmation = null, bank = null, number = "", numberError = null, error = null) }
    }

    fun save() {
        val s = _state.value
        val bank = s.bank
        if (!s.canSave || bank == null) return
        _state.update { it.copy(saving = true, numberError = null, error = null) }
        viewModelScope.launch {
            // Asked before saving: an older server sends what waited for an account as soon as there is one.
            val before = try {
                api.transfers().transfers
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            try {
                val saved = api.saveBankAccount(BankAccountBody(bank.code, s.number)).bankAccount
                _state.update {
                    it.copy(
                        saving = false, saved = saved ?: it.saved, editing = false, bank = null, number = "",
                        confirmation = when {
                            before.any { it.status == "needs_account" } -> MSG_SAVED_AND_PAYING
                            before.readyKobo > 0 -> MSG_SAVED_CAN_WITHDRAW
                            else -> MSG_SAVED
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The body can be read once, so the problem is read here and never userMessage() after it.
                val problem = e.apiProblem()
                val underNumber = problem != null &&
                    (problem.code == "name_mismatch" || problem.message.startsWith("that account number"))
                _state.update {
                    when {
                        underNumber -> it.copy(saving = false, numberError = problem?.message)
                        problem != null -> it.copy(saving = false, error = problem.message)
                        else -> it.copy(saving = false, error = e.userMessage())
                    }
                }
            }
        }
    }
}
