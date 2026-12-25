package ng.transporter.ui

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.testing.FakeTransporterApi
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AvatarTest {
    @get:Rule val compose = createComposeRule()
    private val api = FakeTransporterApi()
    private val download = CompletableDeferred<ResponseBody>()

    private fun show(photo: String?) {
        api.onPhoto = { download.await() }
        val photos = Photos(api)
        compose.setContent {
            TransporterTheme {
                CompositionLocalProvider(LocalPhotos provides photos) {
                    Avatar(photo, "TA", TColor.primaryTint, TColor.primary)
                }
            }
        }
    }

    private fun png(): ResponseBody {
        val out = ByteArrayOutputStream()
        Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray().toResponseBody()
    }

    @Test
    fun aPhotoThatExists_showsLoading_neverTheInitials_thenThePhoto() {
        show("me.jpg")
        compose.onNodeWithTag(AVATAR_LOADING_TAG).assertExists()
        compose.onNodeWithText("TA").assertDoesNotExist()
        download.complete(png())
        compose.waitUntil(4_000) { compose.onAllNodesWithTagExists(AVATAR_LOADING_TAG).not() }
        compose.onNodeWithText("TA").assertDoesNotExist()
    }

    @Test
    fun aPhotoThatCantLoad_fallsBackToTheInitials() {
        show("me.jpg")
        compose.onNodeWithTag(AVATAR_LOADING_TAG).assertExists()
        download.completeExceptionally(IOException("offline"))
        compose.waitUntil(4_000) { compose.onAllNodesWithTagExists(AVATAR_LOADING_TAG).not() }
        compose.onNodeWithText("TA").assertExists()
    }

    @Test
    fun noPhoto_showsTheInitialsStraightAway() {
        show(null)
        compose.onNodeWithText("TA").assertExists()
        compose.onNodeWithTag(AVATAR_LOADING_TAG).assertDoesNotExist()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagExists(tag: String): Boolean =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
}
