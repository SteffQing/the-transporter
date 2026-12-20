package ng.transporter.auth

import androidx.credentials.exceptions.CreateCredentialInterruptedException
import androidx.credentials.exceptions.CreateCredentialNoCreateOptionException
import androidx.credentials.exceptions.CreateCredentialProviderConfigurationException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.CreateCredentialUnsupportedException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import org.junit.Assert.assertEquals
import org.junit.Test

/** Credential Manager failures must become messages the user can act on (never stuck or generic). */
class PasskeyErrorsTest {
    @Test
    fun createWithoutAProvider_explainsAndOffersTheEmailCode() {
        val expected = "This phone can't create passkeys. You can still sign in with your email code."
        assertEquals(expected, passkeyCreateErrorMessage(CreateCredentialProviderConfigurationException()))
        assertEquals(expected, passkeyCreateErrorMessage(CreateCredentialUnsupportedException()))
        assertEquals(expected, passkeyCreateErrorMessage(CreateCredentialNoCreateOptionException()))
    }

    @Test
    fun createInterrupted_asksToTryAgain() {
        assertEquals(
            "Passkey setup was interrupted. Please try again.",
            passkeyCreateErrorMessage(CreateCredentialInterruptedException()),
        )
    }

    @Test
    fun createUnknown_fallsBackToUnavailable() {
        assertEquals(PASSKEYS_UNAVAILABLE, passkeyCreateErrorMessage(CreateCredentialUnknownException()))
    }

    @Test
    fun signInOnUnsupportedProvider_offersTheEmailCode() {
        assertEquals(PASSKEYS_UNAVAILABLE, passkeySignInErrorMessage(GetCredentialProviderConfigurationException()))
        assertEquals(PASSKEYS_UNAVAILABLE, passkeySignInErrorMessage(GetCredentialUnsupportedException()))
        assertEquals(PASSKEYS_UNAVAILABLE, passkeySignInErrorMessage(GetCredentialUnknownException()))
    }

    @Test
    fun signInInterrupted_asksToTryAgain() {
        assertEquals(
            "Passkey sign-in was interrupted. Please try again.",
            passkeySignInErrorMessage(GetCredentialInterruptedException()),
        )
    }
}
