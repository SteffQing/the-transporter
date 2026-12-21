package ng.transporter.papers

import android.graphics.Bitmap
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaperTileTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private fun show(file: PaperFile? = null, busy: Boolean = false, problem: String? = null, onChoose: () -> Unit = {}, onRemove: () -> Unit = {}) {
        compose.setContent {
            TransporterTheme {
                PaperTile(PaperSlot.Front, file, busy, problem, onChoose, onRemove, hint = "Keep the whole car in view")
            }
        }
    }

    private fun photo(): PaperFile {
        val f = File(tmp.root, "front.jpg")
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        return PaperFile(f.path, "Photo", false)
    }

    @Test
    fun anEmptyTile_showsItsLabel_andSaysNotAddedToTalkBack() {
        show()
        compose.onNodeWithText("Front").assertExists()
        compose.onNodeWithContentDescription("Front, not added").assertHasClickAction()
        compose.onNodeWithText("Keep the whole car in view").assertExists()
        compose.onNodeWithText("Change").assertDoesNotExist()
    }

    @Test
    fun tappingAnEmptyTile_asksToChoose() {
        var chose = 0
        show(onChoose = { chose++ })
        compose.onNodeWithContentDescription("Front, not added").performClick()
        assertEquals(1, chose)
    }

    @Test
    fun aFilledTile_saysAdded_andOffersChangeAndRemove() {
        var chose = 0
        var removed = 0
        show(photo(), onChoose = { chose++ }, onRemove = { removed++ })
        compose.onNodeWithContentDescription("Front, added").assertExists()
        compose.onNodeWithText("Change").performClick()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithContentDescription("Front, added").performClick()
        assertEquals(2, chose)
        assertEquals(1, removed)
    }

    @Test
    fun aPdfTile_showsTheFileName() {
        show(PaperFile("x.pdf", "policy.pdf", true))
        compose.onNodeWithText("policy.pdf").assertExists()
        compose.onNodeWithText("PDF").assertExists()
    }

    @Test
    fun aProblem_showsUnderTheTile_insteadOfTheHint() {
        show(problem = "That file is over 5 MB. Choose a smaller one.")
        compose.onNodeWithText("That file is over 5 MB. Choose a smaller one.").assertExists()
        compose.onNodeWithText("Keep the whole car in view").assertDoesNotExist()
    }

    @Test
    fun whileBusy_theTileCannotBeTapped() {
        var chose = 0
        show(busy = true, onChoose = { chose++ })
        compose.onNodeWithContentDescription("Front, not added").assertIsNotEnabled()
        assertFalse(chose > 0)
        assertTrue(chose == 0)
    }
}
