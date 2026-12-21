package ng.transporter.papers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaperFilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var context: Context
    private lateinit var files: DevicePaperFiles
    private lateinit var papers: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        files = DevicePaperFiles(context, Dispatchers.Unconfined)
        papers = File(context.cacheDir, "papers")
    }

    private fun jpeg(name: String, width: Int, height: Int): File {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(40, 120, 200))
        val f = File(tmp.root, name)
        f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
        return f
    }

    private fun size(path: String): Pair<Int, Int> {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        return o.outWidth to o.outHeight
    }

    private fun bring(f: File, scope: String = "licence", allowPdf: Boolean = false) =
        runBlocking { files.importUri(scope, "licence", Uri.fromFile(f), allowPdf) }

    @Test
    fun aBigPhoto_isShrunkToTheLongEdge1600_inACopyInsideTheCache() {
        val result = bring(jpeg("big.jpg", 3200, 1800)) as PaperImport.Added
        assertEquals(1600 to 900, size(result.file.path))
        assertFalse(result.file.isPdf)
        assertTrue(File(result.file.path).length() < MAX_PAPER_BYTES)
        assertEquals(papers.canonicalFile, File(result.file.path).canonicalFile.parentFile)
        assertTrue(files.owns(result.file.path))
    }

    @Test
    fun aTallPhoto_isShrunkOnItsHeight() {
        val result = bring(jpeg("tall.jpg", 1000, 2400)) as PaperImport.Added
        assertEquals(667 to 1600, size(result.file.path))
    }

    @Test
    fun aSmallPhoto_keepsItsSize() {
        val result = bring(jpeg("small.jpg", 200, 100)) as PaperImport.Added
        assertEquals(200 to 100, size(result.file.path))
    }

    @Test
    fun anExifOrientation_turnsThePhotoUpright() {
        val source = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        val turned = PaperImages.upright(source, ExifInterface.ORIENTATION_ROTATE_90)
        assertEquals(100, turned.width)
        assertEquals(200, turned.height)
        val flipped = PaperImages.upright(Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888), ExifInterface.ORIENTATION_ROTATE_180)
        assertEquals(200 to 100, flipped.width to flipped.height)
        val sideways = PaperImages.upright(Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888), ExifInterface.ORIENTATION_ROTATE_270)
        assertEquals(100 to 200, sideways.width to sideways.height)
        val untouched = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        assertTrue(untouched === PaperImages.upright(untouched, ExifInterface.ORIENTATION_NORMAL))
    }

    @Test
    fun aThumbnail_isDecodedSmall() {
        val f = jpeg("thumb.jpg", 2000, 1000)
        val thumb = PaperImages.thumbnail(f.path, 360)
        assertNotNull(thumb)
        assertTrue(thumb!!.width <= 1000)
        assertTrue(thumb.width >= 360)
    }

    @Test
    fun aPdf_isCopiedAsItIs_whenPapersAllowIt() {
        val pdf = File(tmp.root, "policy.pdf").apply { writeBytes("%PDF-1.4 hello".toByteArray()) }
        val result = bring(pdf, "vehicle", allowPdf = true) as PaperImport.Added
        assertTrue(result.file.isPdf)
        assertTrue(result.file.path.endsWith(".pdf"))
        assertEquals("%PDF-1.4 hello", File(result.file.path).readText())
    }

    @Test
    fun aPdf_isRefused_whereOnlyPhotosGo() {
        val pdf = File(tmp.root, "policy.pdf").apply { writeBytes("%PDF-1.4 hello".toByteArray()) }
        val result = bring(pdf, allowPdf = false)
        assertEquals(PaperImport.Refused(MSG_NO_PDF_HERE), result)
        assertTrue(papers.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aPdfOver5MB_isRefused_andNothingIsKept() {
        val pdf = File(tmp.root, "big.pdf").apply {
            outputStream().use { out ->
                out.write("%PDF-1.4".toByteArray())
                out.write(ByteArray((MAX_PAPER_BYTES + 10).toInt()))
            }
        }
        val result = bring(pdf, "vehicle", allowPdf = true)
        assertEquals(PaperImport.Refused(MSG_OVER_SIZE), result)
        assertTrue(papers.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aFileThatIsNotAPicture_isRefusedWithAPlainMessage() {
        val junk = File(tmp.root, "junk.jpg").apply { writeBytes(ByteArray(500) { 7 }) }
        assertEquals(PaperImport.Refused(MSG_UNREADABLE), bring(junk))
        assertTrue(papers.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aFileThatCannotBeOpened_isRefusedWithAPlainMessage_notACrash() {
        val result = bring(File(tmp.root, "missing.jpg"))
        assertEquals(PaperImport.Refused(MSG_UNREADABLE), result)
    }

    @Test
    fun aCameraShot_isShrunk_andTheOriginalIsDeleted() {
        val target = files.newCaptureFile("licence")
        assertTrue(target.exists())
        jpeg("shot.jpg", 3000, 2000).copyTo(target, overwrite = true)
        val result = runBlocking { files.importCapture("licence", "licence", target) } as PaperImport.Added
        assertEquals(1600 to 1067, size(result.file.path))
        assertFalse(target.exists())
    }

    @Test
    fun anEmptyCameraShot_isRefused() {
        val target = files.newCaptureFile("licence")
        val result = runBlocking { files.importCapture("licence", "licence", target) }
        assertEquals(PaperImport.Refused(MSG_PHOTO_NOT_SAVED), result)
        assertFalse(target.exists())
    }

    @Test
    fun clearing_removesOnlyThatScopesCopies() {
        val a = bring(jpeg("a.jpg", 100, 100), "licence") as PaperImport.Added
        val b = bring(jpeg("b.jpg", 100, 100), "vehicle") as PaperImport.Added
        files.clear("licence")
        assertFalse(File(a.file.path).exists())
        assertTrue(File(b.file.path).exists())
    }

    @Test
    fun deleting_neverTouchesAFileOutsideThePapersFolder() {
        val outside = File(context.cacheDir, "keep.txt").apply { writeText("keep") }
        files.delete(outside.path)
        assertTrue(outside.exists())
        assertFalse(files.owns(outside.path))
        val elsewhere = File(tmp.root, "elsewhere.jpg").apply { writeBytes(ByteArray(3)) }
        files.delete(elsewhere.path)
        assertTrue(elsewhere.exists())
    }

    @Test
    fun deleting_removesACopy() {
        val a = bring(jpeg("a.jpg", 100, 100)) as PaperImport.Added
        files.delete(a.file.path)
        assertFalse(File(a.file.path).exists())
        assertFalse(files.owns(a.file.path))
    }

    @Test
    fun theRawCopy_isNeverLeftBehind() {
        bring(jpeg("a.jpg", 300, 300))
        assertTrue(papers.listFiles().orEmpty().none { it.name.contains("-raw-") })
    }
}
