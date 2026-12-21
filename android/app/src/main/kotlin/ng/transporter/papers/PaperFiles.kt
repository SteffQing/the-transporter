package ng.transporter.papers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt

/** The server takes at most 5 MB a file. */
const val MAX_PAPER_BYTES = 5L * 1024 * 1024

/** The long edge of a shrunk photo, in pixels. */
const val MAX_IMAGE_EDGE = 1600

private const val START_QUALITY = 82
private const val MIN_QUALITY = 34
private const val QUALITY_STEP = 12

/** A phone photo can be big before we shrink it, but not endless. */
private const val MAX_RAW_BYTES = 40L * 1024 * 1024
private const val COPY_BUFFER = 16 * 1024
private const val NAME_LIMIT = 60

const val MSG_OVER_SIZE = "That file is over 5 MB. Choose a smaller one."
const val MSG_UNREADABLE = "We couldn't read that file. Try another one."
const val MSG_PHOTO_NOT_SAVED = "That photo didn't save. Try again."
const val MSG_NO_PDF_HERE = "Choose a photo here, not a PDF."
const val MSG_NO_MEMORY = "That photo is too big for this phone. Choose a smaller one."

/** A copy of something the person picked, kept in the app's cache until the server has it. */
data class PaperFile(val path: String, val name: String, val isPdf: Boolean)

sealed interface PaperImport {
    data class Added(val file: PaperFile) : PaperImport
    data class Refused(val message: String) : PaperImport
}

/**
 * Copies of identity documents. They live only in the app's cache, are never
 * logged, and are deleted once the server has them. [scope] ("licence" or
 * "vehicle") keeps one screen from clearing the other's files.
 */
interface PaperFiles {
    /** An empty JPEG for the camera app to write into. */
    fun newCaptureFile(scope: String): File

    /** Copies a picked file into the cache. Photos are shrunk, PDFs are kept as they are. */
    suspend fun importUri(scope: String, slot: String, uri: Uri, allowPdf: Boolean): PaperImport

    /** Shrinks a photo the camera wrote into [newCaptureFile]. */
    suspend fun importCapture(scope: String, slot: String, file: File): PaperImport

    /** True when [path] is one of our copies and is still there. */
    fun owns(path: String): Boolean

    fun delete(path: String)

    /** Removes every copy made for [scope]. */
    fun clear(scope: String)
}

class DevicePaperFiles(
    private val context: Context,
    private val io: CoroutineDispatcher,
) : PaperFiles {
    @Inject constructor(@ApplicationContext context: Context) : this(context, Dispatchers.IO)

    private val dir: File get() = File(context.cacheDir, "papers").apply { mkdirs() }

    override fun newCaptureFile(scope: String): File =
        File(dir, "$scope-capture-${UUID.randomUUID()}.jpg").also { it.createNewFile() }

    override suspend fun importUri(scope: String, slot: String, uri: Uri, allowPdf: Boolean): PaperImport =
        guarded { copyIn(scope, slot, uri, allowPdf) }

    override suspend fun importCapture(scope: String, slot: String, file: File): PaperImport = guarded {
        if (!inside(file) || file.length() == 0L) {
            file.delete()
            return@guarded PaperImport.Refused(MSG_PHOTO_NOT_SAVED)
        }
        val target = File(dir, "$scope-$slot-${UUID.randomUUID()}.jpg")
        try {
            if (PaperImages.shrink(file, target)) PaperImport.Added(PaperFile(target.path, "Photo", false))
            else { target.delete(); PaperImport.Refused(MSG_UNREADABLE) }
        } finally {
            file.delete()
        }
    }

    override fun owns(path: String): Boolean = inside(File(path)) && File(path).isFile

    override fun delete(path: String) {
        val f = File(path)
        if (inside(f)) f.delete()
    }

    override fun clear(scope: String) {
        dir.listFiles()?.filter { it.name.startsWith("$scope-") }?.forEach { it.delete() }
    }

    /** Never touches anything outside the papers folder of the cache. */
    private fun inside(f: File): Boolean = runCatching { f.canonicalFile.parentFile == dir.canonicalFile }.getOrDefault(false)

    private suspend fun guarded(block: () -> PaperImport): PaperImport = withContext(io) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            PaperImport.Refused(MSG_NO_MEMORY)
        } catch (e: Exception) {
            PaperImport.Refused(MSG_UNREADABLE)
        }
    }

    private fun copyIn(scope: String, slot: String, uri: Uri, allowPdf: Boolean): PaperImport {
        val raw = File(dir, "$scope-raw-${UUID.randomUUID()}")
        try {
            val opened = context.contentResolver.openInputStream(uri) ?: return PaperImport.Refused(MSG_UNREADABLE)
            val pdf = opened.use { stream ->
                val input = BufferedInputStream(stream)
                input.mark(PDF_MAGIC.size)
                val head = ByteArray(PDF_MAGIC.size)
                val n = input.read(head)
                input.reset()
                val isPdf = n == PDF_MAGIC.size && head.contentEquals(PDF_MAGIC)
                if (isPdf && !allowPdf) return PaperImport.Refused(MSG_NO_PDF_HERE)
                val limit = if (isPdf) MAX_PAPER_BYTES else MAX_RAW_BYTES
                val fits = raw.outputStream().use { out -> copyUpTo(input, out, limit) }
                if (!fits) return PaperImport.Refused(if (isPdf) MSG_OVER_SIZE else MSG_NO_MEMORY)
                isPdf
            }
            if (pdf) {
                val target = File(dir, "$scope-$slot-${UUID.randomUUID()}.pdf")
                if (!raw.renameTo(target)) return PaperImport.Refused(MSG_UNREADABLE)
                return PaperImport.Added(PaperFile(target.path, displayName(uri) ?: "Document.pdf", true))
            }
            val target = File(dir, "$scope-$slot-${UUID.randomUUID()}.jpg")
            return if (PaperImages.shrink(raw, target)) {
                PaperImport.Added(PaperFile(target.path, "Photo", false))
            } else {
                target.delete()
                PaperImport.Refused(MSG_UNREADABLE)
            }
        } finally {
            raw.delete()
        }
    }

    /** False when the input is longer than [limit] bytes. */
    private fun copyUpTo(input: InputStream, out: OutputStream, limit: Long): Boolean {
        val buffer = ByteArray(COPY_BUFFER)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return true
            total += n
            if (total > limit) return false
            out.write(buffer, 0, n)
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.substringAfterLast('/')?.trim()?.take(NAME_LIMIT)?.ifBlank { null } else null
        }
    }.getOrNull()

    private companion object {
        val PDF_MAGIC = "%PDF-".toByteArray()
    }
}

/** Photo work that needs no Context, so a test can run it on a small real bitmap. */
object PaperImages {
    /**
     * Writes [src] to [dst] as a JPEG whose long edge is at most [maxEdge], turned upright
     * by its EXIF orientation, and under [maxBytes]. False when it can't be read or won't fit.
     */
    fun shrink(src: File, dst: File, maxEdge: Int = MAX_IMAGE_EDGE, maxBytes: Long = MAX_PAPER_BYTES): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.path, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return false
        var sample = 1
        while (max(w, h) / (sample * 2) >= maxEdge) sample *= 2
        var bitmap = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return false
        val longEdge = max(bitmap.width, bitmap.height)
        if (longEdge > maxEdge) {
            val scale = maxEdge.toFloat() / longEdge
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                (bitmap.height * scale).roundToInt().coerceAtLeast(1),
                true,
            )
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }
        val orientation = runCatching {
            ExifInterface(src.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        bitmap = upright(bitmap, orientation)
        try {
            var quality = START_QUALITY
            while (true) {
                dst.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
                if (dst.length() <= maxBytes) return true
                if (quality <= MIN_QUALITY) return false
                quality -= QUALITY_STEP
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** Turns a bitmap the way its EXIF orientation says, so it shows upright everywhere. */
    fun upright(bitmap: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(-90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(-90f)
            else -> return bitmap
        }
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }

    /** A small copy for a tile, or null when the file can't be read. */
    fun thumbnail(path: String, maxEdge: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (e: OutOfMemoryError) {
        null
    }
}
