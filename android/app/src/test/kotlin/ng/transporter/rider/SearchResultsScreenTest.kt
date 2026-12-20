package ng.transporter.rider

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.model.PlannedDriverCard
import ng.transporter.model.PlannedStop
import ng.transporter.model.SearchResult
import ng.transporter.model.SearchResultsResponse
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchResultsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun vm(api: FakeTransporterApi) = SearchResultsViewModel(
        SavedStateHandle(mapOf("from" to "Abuja", "to" to "Lokoja", "date" to "2026-12-21", "seats" to 1)),
        api,
    )

    private fun render(vm: SearchResultsViewModel, onBack: () -> Unit = {}) {
        compose.setContent { TransporterTheme { SearchResultsScreen(onBack = onBack, vm = vm) } }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun result(approval: String = "auto") = SearchResult(
        tripId = "t1",
        approval = approval,
        board = PlannedStop(seq = 1, name = "Jabi Park", city = "Abuja", at = "2026-12-21T07:30:00+01:00"),
        alight = PlannedStop(seq = 2, name = "Lokoja Main Market", city = "Lokoja", at = "2026-12-21T10:10:00+01:00"),
        driver = PlannedDriverCard(userId = "d1", name = "Adebayo O.", initials = "AO", vehicleColor = "Silver", vehicleModel = "Camry"),
        seatsLeft = 2,
        priceKobo = 750000,
    )

    @Test
    fun loading_showsSkeletonCards_thenResultsInTheProductPickerLayout() {
        val gate = CompletableDeferred<SearchResultsResponse>()
        val api = FakeTransporterApi()
        api.onSearchTrips = { _, _, _, _, _, _, _, _, _ -> gate.await() }
        render(vm(api))
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithTag("result_skeleton").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Select a trip").assertExists()
        compose.onNodeWithText("Abuja to Lokoja").assertExists()

        gate.complete(SearchResultsResponse(listOf(result("auto"))))
        waitForText("₦7,500")
        compose.onNodeWithText("Adebayo O. · 2 seats left").assertExists()
        compose.onNodeWithText("Instant approval").assertDoesNotExist()
        assertTrue(
            compose.onAllNodesWithText("AM", substring = true).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithText("PM", substring = true).fetchSemanticsNodes().isNotEmpty(),
        )
        assertTrue(compose.onAllNodesWithTag("result_skeleton").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun manualApproval_showsNoInstantBadge() {
        val api = FakeTransporterApi()
        api.onSearchTrips = { _, _, _, _, _, _, _, _, _ -> SearchResultsResponse(listOf(result("manual"))) }
        render(vm(api))
        waitForText("₦7,500")
        compose.onNodeWithText("Adebayo O. · 2 seats left").assertExists()
        compose.onNodeWithText("Instant approval").assertDoesNotExist()
    }

    @Test
    fun backAndClose_bothCallOnBack() {
        val api = FakeTransporterApi()
        api.onSearchTrips = { _, _, _, _, _, _, _, _, _ -> SearchResultsResponse(listOf(result())) }
        var backs = 0
        render(vm(api), onBack = { backs++ })
        waitForText("₦7,500")
        compose.onNodeWithText("Select a trip").assertExists()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun error_showsMessage_andTryAgainReloads() {
        var fail = true
        val api = FakeTransporterApi()
        api.onSearchTrips = { _, _, _, _, _, _, _, _, _ ->
            if (fail) throw IOException("offline") else SearchResultsResponse(listOf(result()))
        }
        render(vm(api))
        waitForText("No connection. Check your internet and try again.")
        fail = false
        compose.onNodeWithText("Try again").performClick()
        waitForText("₦7,500")
    }

    @Test
    fun emptyResult_showsNoTrips_andChangeSearchCallsOnBack() {
        val api = FakeTransporterApi()
        api.onSearchTrips = { _, _, _, _, _, _, _, _, _ -> SearchResultsResponse(emptyList()) }
        var backed = false
        render(vm(api), onBack = { backed = true })
        waitForText("No trips found for this route yet.")
        compose.onNodeWithText("Try another date or nearby town.").assertExists()
        compose.onNodeWithText("Change search").performClick()
        assertTrue(backed)
    }
}
