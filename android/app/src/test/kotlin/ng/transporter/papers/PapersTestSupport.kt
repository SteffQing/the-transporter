package ng.transporter.papers

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import ng.transporter.network.VerificationCheck
import okhttp3.MultipartBody
import okio.Buffer
import java.io.File

/**
 * PaperFiles on a temporary folder, with no photo work: every pick becomes a tiny real file.
 * Tests can say what the next pick gives, and read what was deleted or cleared.
 */
class FakePaperFiles(val dir: File) : PaperFiles {
    var next: PaperImport? = null
    val deleted = mutableListOf<String>()
    val cleared = mutableListOf<String>()
    private var counter = 0

    override fun newCaptureFile(scope: String): File = File(dir, "$scope-capture-${counter++}.jpg").also { it.writeBytes(ByteArray(4) { 1 }) }

    override suspend fun importUri(scope: String, slot: String, uri: Uri, allowPdf: Boolean): PaperImport =
        next ?: made(scope, slot, pdf = uri.toString().endsWith(".pdf"))

    override suspend fun importCapture(scope: String, slot: String, file: File): PaperImport {
        file.delete()
        return next ?: made(scope, slot, pdf = false)
    }

    private fun made(scope: String, slot: String, pdf: Boolean): PaperImport {
        val f = File(dir, "$scope-$slot-${counter++}.${if (pdf) "pdf" else "jpg"}")
        f.writeBytes(ByteArray(8) { 2 })
        return PaperImport.Added(PaperFile(f.path, if (pdf) "policy.pdf" else "Photo", pdf))
    }

    override fun owns(path: String): Boolean = File(path).isFile

    override fun delete(path: String) {
        deleted += path
        File(path).delete()
    }

    override fun clear(scope: String) {
        cleared += scope
        dir.listFiles()?.filter { it.name.startsWith("$scope-") }?.forEach { it.delete() }
    }

    fun filesLeft(): List<String> = dir.listFiles()?.map { it.name }.orEmpty()
}

/** Pickers that hand over a fixed answer instead of opening anything. */
@Composable
fun fakePickers(cb: PickerCallbacks): PaperPickers = remember {
    PaperPickers(
        takePhoto = { f ->
            f.writeBytes(ByteArray(4) { 1 })
            cb.onCamera(true)
        },
        chooseImage = { cb.onImage(Uri.parse("content://test/photo")) },
        choosePdf = { cb.onPdf(Uri.parse("content://test/policy.pdf")) },
    )
}

/** The multipart names of a request, in order. */
fun partNames(parts: List<MultipartBody.Part>): List<String> =
    parts.map { Regex("name=\"([^\"]+)\"").find(it.headers?.get("Content-Disposition").orEmpty())?.groupValues?.get(1).orEmpty() }

fun partText(parts: List<MultipartBody.Part>, name: String): String? {
    val i = partNames(parts).indexOf(name)
    if (i < 0) return null
    val buffer = Buffer()
    parts[i].body.writeTo(buffer)
    return buffer.readUtf8()
}

fun partFileName(parts: List<MultipartBody.Part>, name: String): String? {
    val i = partNames(parts).indexOf(name)
    if (i < 0) return null
    return Regex("filename=\"([^\"]+)\"").find(parts[i].headers?.get("Content-Disposition").orEmpty())?.groupValues?.get(1)
}

fun partType(parts: List<MultipartBody.Part>, name: String): String? {
    val i = partNames(parts).indexOf(name)
    return if (i < 0) null else parts[i].body.contentType()?.toString()
}

fun checkOf(kind: String, status: String, note: String = "") = VerificationCheck(id = 1, kind = kind, status = status, note = note)
