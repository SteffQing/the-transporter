package ng.transporter.feature.auth

import android.app.Activity
import android.os.Build
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import ng.transporter.core.model.Session
import ng.transporter.core.network.TransporterApi
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject

/**
 * Passkeys through Android's Credential Manager. The server's options JSON
 * goes to the system UI as-is, and the system's answer goes back as-is.
 *
 * Needs a real https domain: Android only offers passkeys for a domain whose
 * /.well-known/assetlinks.json lists this app. See deploy/README.md.
 */
class Passkeys @Inject constructor(private val api: TransporterApi) {

    /** Shows the system sheet of saved passkeys; returns a session, or null if the user backed out. */
    suspend fun signIn(activity: Activity): Session? {
        val begin = api.passkeyLoginBegin()
        val request = GetCredentialRequest(listOf(GetPublicKeyCredentialOption(begin.options.toString())))
        val credential = try {
            CredentialManager.create(activity).getCredential(activity, request).credential
        } catch (_: GetCredentialCancellationException) {
            return null
        } catch (_: NoCredentialException) {
            throw PasskeyException("No passkey on this phone yet. Sign in with email, then add one.")
        }
        val json = (credential as? PublicKeyCredential)?.authenticationResponseJson
            ?: throw PasskeyException("Unexpected credential type")
        return api.passkeyLoginFinish(begin.ceremonyId, json.toRequestBody(JSON))
    }

    /** Creates a passkey for the signed-in user. Returns false if the user backed out. */
    suspend fun create(activity: Activity): Boolean {
        val begin = api.passkeyRegisterBegin()
        val response = try {
            CredentialManager.create(activity)
                .createCredential(activity, CreatePublicKeyCredentialRequest(begin.options.toString()))
        } catch (_: CreateCredentialCancellationException) {
            return false
        }
        val json = (response as CreatePublicKeyCredentialResponse).registrationResponseJson
        api.passkeyRegisterFinish(name = "${Build.MANUFACTURER} ${Build.MODEL}", credential = json.toRequestBody(JSON))
        return true
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}

class PasskeyException(message: String) : Exception(message)
