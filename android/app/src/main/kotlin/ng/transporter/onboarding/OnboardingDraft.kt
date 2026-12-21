package ng.transporter.onboarding

import android.content.Context
import javax.inject.Inject
import javax.inject.Singleton

/** Rules shared by the signup, login and driver-application forms. */
object OnboardingValidation {
    const val PRIVACY_DOCUMENT = "privacy_notice"
    const val IDENTITY_DOCUMENT = "identity_check"
    const val ROLE_RIDER = "rider"
    const val ROLE_DRIVER = "driver"

    private val EMAIL = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun isValidEmail(value: String): Boolean = EMAIL.matches(value.trim())

    fun isValidName(value: String): Boolean = value.trim().length in 2..80

    /** Turns "0803 123 4567" or "+234 803 123 4567" into the backend's +234XXXXXXXXXX, or null. */
    fun normalizePhone(raw: String): String? {
        val trimmed = raw.trim()
        val digits = trimmed.filter(Char::isDigit)
        return when {
            trimmed.startsWith("+234") && digits.length == 13 -> "+$digits"
            digits.length == 13 && digits.startsWith("234") -> "+$digits"
            digits.length == 11 && digits.startsWith("0") -> "+234${digits.drop(1)}"
            digits.length == 10 -> "+234$digits"
            else -> null
        }
    }

    fun firstName(fullName: String): String =
        fullName.trim().split(Regex("\\s+")).firstOrNull()?.takeIf { it.isNotBlank() } ?: "there"
}

/** Carries what the person typed through the multi-screen onboarding flow. */
@Singleton
class OnboardingDraft @Inject constructor() {
    var role: String = OnboardingValidation.ROLE_RIDER
    var fullName: String = ""
    var phone: String = ""
    var email: String = ""
    var privacyVersion: String? = null

    /** They joined a moment ago, so Home says welcome instead of good morning. Asking clears it. */
    private var joined = false
    fun markJoined() { joined = true }
    fun takeJoined(): Boolean = joined.also { joined = false }

    fun firstName(): String = OnboardingValidation.firstName(fullName)

    fun reset() {
        role = OnboardingValidation.ROLE_RIDER
        fullName = ""
        phone = ""
        email = ""
        privacyVersion = null
    }
}

/** Remembers that the intro carousel has been shown once. */
interface IntroStore {
    fun seen(): Boolean
    fun markSeen()
}

class PrefsIntroStore(context: Context) : IntroStore {
    private val prefs = context.getSharedPreferences("onboarding", Context.MODE_PRIVATE)
    override fun seen(): Boolean = prefs.getBoolean("intro_seen", false)
    override fun markSeen() {
        prefs.edit().putBoolean("intro_seen", true).apply()
    }
}
