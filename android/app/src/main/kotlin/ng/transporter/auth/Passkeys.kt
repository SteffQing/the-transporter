package ng.transporter.auth

import android.app.Activity
import android.os.Build
import android.util.Log
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialInterruptedException
import androidx.credentials.exceptions.CreateCredentialNoCreateOptionException
import androidx.credentials.exceptions.CreateCredentialProviderConfigurationException
import androidx.credentials.exceptions.CreateCredentialUnsupportedException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import ng.transporter.model.Session
import ng.transporter.network.TransporterApi
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject

/**
 * Passkeys through Android's Credential Manager. The server's options JSON
 * goes to the system UI as-is, and the system's answer goes back as-is.
 *
 * Needs a real https domain: Android only offers passkeys for a domain whose
 * /.well-known/assetlinks.json lists this app. See deploy/README.md.
 *
 * Devices without a passkey provider (e.g. Xiaomi/MIUI without Google Play
 * services) either throw a provider exception or never answer the system call,
 * so every system prompt is bounded by [PROMPT_TIMEOUT_MS] and every Credential
 * Manager failure is translated into a [PasskeyException] the UI can show,
 * with the email code always offered as the fallback.
 */
open class Passkeys @Inject constructor(private val api: TransporterApi) {

    /** Shows the system sheet of saved passkeys; returns a session, or null if the user backed out. */
    open suspend fun signIn(activity: Activity): Session? {
        val begin = api.passkeyLoginBegin()
        // Only passkeys already on this phone. Otherwise a phone without one may offer to scan
        // another device, or never answer, instead of saying at once that there is none.
        val request = GetCredentialRequest(
            credentialOptions = listOf(GetPublicKeyCredentialOption(begin.options.toString())),
            preferImmediatelyAvailableCredentials = true,
        )
        val credential = try {
            withTimeoutOrNull(PROMPT_TIMEOUT_MS) {
                CredentialManager.create(activity).getCredential(activity, request).credential
            } ?: throw PasskeyException(SIGN_IN_TIMED_OUT)
        } catch (e: PasskeyException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            return null
        } catch (_: NoCredentialException) {
            throw PasskeyException(NO_PASSKEY_MESSAGE)
        } catch (e: GetCredentialException) {
            Log.w(TAG, "sign-in refused: ${e.type}", e)
            throw PasskeyException(passkeySignInErrorMessage(e))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw PasskeyException(PASSKEYS_UNAVAILABLE)
        }
        val json = (credential as? PublicKeyCredential)?.authenticationResponseJson
            ?: throw PasskeyException("Unexpected credential type")
        return api.passkeyLoginFinish(begin.ceremonyId, json.toRequestBody(JSON))
    }

    /** Creates a passkey for the signed-in user. Returns false if the user backed out. */
    open suspend fun create(activity: Activity): Boolean {
        val begin = api.passkeyRegisterBegin()
        val response = try {
            withTimeoutOrNull(PROMPT_TIMEOUT_MS) {
                CredentialManager.create(activity)
                    .createCredential(activity, CreatePublicKeyCredentialRequest(begin.options.toString()))
            } ?: throw PasskeyException(CREATE_TIMED_OUT)
        } catch (e: PasskeyException) {
            throw e
        } catch (_: CreateCredentialCancellationException) {
            return false
        } catch (e: CreateCredentialException) {
            Log.w(TAG, "create refused: ${e.type}", e)
            throw PasskeyException(passkeyCreateErrorMessage(e))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw PasskeyException(PASSKEYS_UNAVAILABLE)
        }
        val json = (response as? CreatePublicKeyCredentialResponse)?.registrationResponseJson
            ?: throw PasskeyException(PASSKEYS_UNAVAILABLE)
        api.passkeyRegisterFinish(name = "${Build.MANUFACTURER} ${Build.MODEL}", credential = json.toRequestBody(JSON))
        return true
    }

    private companion object {
        const val TAG = "Passkeys"
        val JSON = "application/json".toMediaType()

        /** How long the system passkey sheet may stay unanswered before we fail with a message. */
        const val PROMPT_TIMEOUT_MS = 30_000L
    }
}

/** Maps Credential Manager create failures to a message the user can act on. */
internal fun passkeyCreateErrorMessage(e: CreateCredentialException): String = when (e) {
    is CreateCredentialProviderConfigurationException -> CREATE_UNSUPPORTED
    is CreateCredentialUnsupportedException -> CREATE_UNSUPPORTED
    is CreateCredentialNoCreateOptionException -> CREATE_UNSUPPORTED
    is CreateCredentialInterruptedException -> "Passkey setup was interrupted. Please try again."
    else -> PASSKEYS_UNAVAILABLE
}

/** Maps Credential Manager sign-in failures to a message the user can act on. */
internal fun passkeySignInErrorMessage(e: GetCredentialException): String = when (e) {
    is GetCredentialProviderConfigurationException -> PASSKEYS_UNAVAILABLE
    is GetCredentialUnsupportedException -> PASSKEYS_UNAVAILABLE
    is GetCredentialInterruptedException -> "Passkey sign-in was interrupted. Please try again."
    else -> PASSKEYS_UNAVAILABLE
}

internal const val PASSKEYS_UNAVAILABLE =
    "Passkeys aren't available on this phone. You can still sign in with your email code."
internal const val CREATE_UNSUPPORTED =
    "This phone can't create passkeys. You can still sign in with your email code."
internal const val NO_PASSKEY_MESSAGE =
    "No passkey on this phone yet. Sign in with email, then add one."
internal const val CREATE_TIMED_OUT =
    "Passkey setup timed out. You can still use your email code."
internal const val SIGN_IN_TIMED_OUT =
    "Passkey sign-in timed out. Use your email code instead."

class PasskeyException(message: String) : Exception(message)
