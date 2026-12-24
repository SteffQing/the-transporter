package ng.transporter.account

import ng.transporter.model.User
import ng.transporter.network.TransporterApi
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File

/** Where a picked profile photo waits, on this phone, until Save. */
internal const val FACE_SCOPE = "face"

/** Sends a photo already copied onto the phone as the profile photo. */
internal suspend fun uploadFace(api: TransporterApi, path: String): User =
    api.setPhoto(MultipartBody.Part.createFormData("photo", "photo.jpg", File(path).asRequestBody("image/jpeg".toMediaType())))
