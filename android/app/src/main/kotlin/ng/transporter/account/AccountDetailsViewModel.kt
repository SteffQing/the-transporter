package ng.transporter.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.User
import ng.transporter.network.TransporterApi
import ng.transporter.network.UpdateMeBody
import ng.transporter.network.userMessage
import ng.transporter.onboarding.OnboardingValidation
import javax.inject.Inject

data class AccountDetailsState(
    val saved: User? = null,
    val name: String = "",
    val phone: String = "",
    /** The name was matched to their ID, so it can't be changed here. */
    val nameLocked: Boolean = false,
    val loadError: String? = null,
    val saving: Boolean = false,
    val done: Boolean = false,
    val error: String? = null,
) {
    private val nameChanged: Boolean get() = !nameLocked && name.trim() != saved?.fullName
    private val cleanPhone: String? get() = OnboardingValidation.normalizePhone(phone)
    private val phoneChanged: Boolean get() = phone.trim() != saved?.phone.orEmpty() && cleanPhone != saved?.phone

    val canSave: Boolean
        get() = saved != null && !saving && (nameChanged || phoneChanged) &&
            (!nameChanged || OnboardingValidation.isValidName(name)) && (!phoneChanged || cleanPhone != null)

    /** Only what changed. */
    internal fun changes() = UpdateMeBody(name.trim().takeIf { nameChanged }, cleanPhone.takeIf { phoneChanged })
}

@HiltViewModel
class AccountDetailsViewModel @Inject constructor(private val api: TransporterApi) : ViewModel() {
    private val _state = MutableStateFlow(AccountDetailsState())
    val state: StateFlow<AccountDetailsState> = _state

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loadError = null) }
            try {
                val me = api.me()
                val locked = api.verification().checks.any { it.kind == "nin" && it.status == "approved" }
                _state.update { it.copy(saved = me, name = me.fullName, phone = me.phone.orEmpty(), nameLocked = locked) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadError = e.userMessage()) }
            }
        }
    }

    fun setName(value: String) = _state.update { it.copy(name = value, done = false, error = null) }
    fun setPhone(value: String) = _state.update { it.copy(phone = value, done = false, error = null) }

    fun save() {
        val s = _state.value
        if (!s.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                val me = api.updateMe(s.changes())
                _state.update { it.copy(saved = me, name = me.fullName, phone = me.phone.orEmpty(), saving = false, done = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = e.userMessage()) }
            }
        }
    }
}
