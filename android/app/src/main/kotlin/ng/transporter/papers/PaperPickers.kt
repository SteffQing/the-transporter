package ng.transporter.papers

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.File

const val MSG_NO_CAMERA = "No camera app found on this phone. Choose from your phone instead."
const val MSG_NO_FILES_APP = "We couldn't open your files. Try another way."

/** What the three ways of getting a file do. Screens take these as a slot so tests need no real picker. */
class PaperPickers(
    /** Asks the camera app to write a photo into this (empty) file. */
    val takePhoto: (File) -> Unit,
    val chooseImage: () -> Unit,
    val choosePdf: () -> Unit,
)

/** Where the answers of the pickers go. */
class PickerCallbacks(
    val onCamera: (Boolean) -> Unit,
    val onImage: (Uri?) -> Unit,
    val onPdf: (Uri?) -> Unit,
    val onProblem: (String) -> Unit,
)

/**
 * The real pickers. The camera writes through our FileProvider into the cache, so no
 * CAMERA permission is needed; the gallery picker needs none either.
 */
@Composable
fun rememberPaperPickers(callbacks: PickerCallbacks): PaperPickers {
    val context = LocalContext.current
    val latest = rememberUpdatedState(callbacks)
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { latest.value.onCamera(it) }
    val image = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { latest.value.onImage(it) }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { latest.value.onPdf(it) }
    return remember(camera, image, pdf, context) {
        PaperPickers(
            takePhoto = { file ->
                try {
                    camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", file))
                } catch (e: ActivityNotFoundException) {
                    latest.value.onProblem(MSG_NO_CAMERA)
                } catch (e: IllegalArgumentException) {
                    latest.value.onProblem(MSG_NO_CAMERA)
                }
            },
            chooseImage = {
                try {
                    image.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } catch (e: ActivityNotFoundException) {
                    latest.value.onProblem(MSG_NO_FILES_APP)
                }
            },
            choosePdf = {
                try {
                    pdf.launch(arrayOf("application/pdf"))
                } catch (e: ActivityNotFoundException) {
                    latest.value.onProblem(MSG_NO_FILES_APP)
                }
            },
        )
    }
}
