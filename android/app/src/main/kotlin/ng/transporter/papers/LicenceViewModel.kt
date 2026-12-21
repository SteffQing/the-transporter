package ng.transporter.papers

import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import ng.transporter.network.TransporterApi
import ng.transporter.network.VerificationCheck
import okhttp3.MultipartBody
import java.time.DateTimeException
import java.time.LocalDate
import java.time.Period
import javax.inject.Inject

/** The rules for the licence form, kept apart so they are easy to test. */
object LicenceRules {
    const val NUMBER = "number"
    const val DAY = "day"
    const val MONTH = "month"
    const val YEAR = "year"
    const val MIN_AGE = 18
    const val MAX_AGE = 100
    private const val NUMBER_LIMIT = 30

    /** A real date of birth that makes the person 18 to 100, or null. */
    fun birthDate(day: String, month: String, year: String, today: LocalDate = LocalDate.now()): LocalDate? {
        if (year.length != 4) return null
        val d = day.toIntOrNull() ?: return null
        val m = month.toIntOrNull() ?: return null
        val y = year.toIntOrNull() ?: return null
        val date = try {
            LocalDate.of(y, m, d)
        } catch (e: DateTimeException) {
            return null
        }
        return date.takeIf { Period.between(it, today).years in MIN_AGE..MAX_AGE }
    }

    fun birthDate(s: PapersState): LocalDate? = birthDate(s.field(DAY), s.field(MONTH), s.field(YEAR))

    /** Shown once the year looks finished and the date still isn't one. */
    fun showDateError(s: PapersState): Boolean = s.field(YEAR).length == 4 && birthDate(s) == null

    fun cleanNumber(raw: String): String =
        raw.uppercase().filter { it.isLetterOrDigit() || it == '-' || it == '/' || it == ' ' }.take(NUMBER_LIMIT)
}

@HiltViewModel
class LicenceViewModel @Inject constructor(
    api: TransporterApi,
    files: PaperFiles,
    handle: SavedStateHandle,
) : PapersViewModel(api, files, handle, "licence", listOf(PaperSlot.Licence), listOf(LicenceRules.NUMBER, LicenceRules.DAY, LicenceRules.MONTH, LicenceRules.YEAR)) {
    init {
        load()
    }

    override fun clean(key: String, value: String): String = when (key) {
        LicenceRules.NUMBER -> LicenceRules.cleanNumber(value)
        LicenceRules.DAY, LicenceRules.MONTH -> value.filter(Char::isDigit).take(2)
        LicenceRules.YEAR -> value.filter(Char::isDigit).take(4)
        else -> value
    }

    override fun canSend(s: PapersState): Boolean =
        s.phase == PapersPhase.Form && s.busy.isEmpty() &&
            s.field(LicenceRules.NUMBER).isNotBlank() &&
            LicenceRules.birthDate(s) != null &&
            s.files.containsKey(PaperSlot.Licence)

    override fun textParts(s: PapersState): List<MultipartBody.Part> = listOf(
        MultipartBody.Part.createFormData("licence_number", s.field(LicenceRules.NUMBER).trim()),
        MultipartBody.Part.createFormData("date_of_birth", LicenceRules.birthDate(s).toString()),
    )

    override suspend fun submitParts(parts: List<MultipartBody.Part>): VerificationCheck = api.submitLicence(parts)
}
