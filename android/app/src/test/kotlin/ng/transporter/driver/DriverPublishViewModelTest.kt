package ng.transporter.driver

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.RouteAlternativesResponse
import ng.transporter.model.RouteResponse
import ng.transporter.network.PublishTripBody
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.apiError
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DriverPublishViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private var routeCalls = 0
    private var published: PublishTripBody? = null

    private val changed = "The map service changed. Pick your route again."

    private fun road(provider: String) = RouteAlternativesResponse(
        listOf(
            RouteResponse(id = "$provider-1", provider = provider, distanceM = 120_000, durationS = 6_000),
            RouteResponse(id = "$provider-2", provider = provider, distanceM = 140_000, durationS = 7_200),
        ),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        api.onRouteAlternatives = { _, _, _, _ -> routeCalls++; road("google") }
        api.onPublishTrip = { body -> published = body; DriverPublishedTrip(id = "t9") }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.vm() = DriverPublishViewModel(
        SavedStateHandle(
            mapOf(
                "from" to "Jabi Park", "fromLat" to "9.07", "fromLng" to "7.42",
                "to" to "Lokoja", "toLat" to "7.8", "toLng" to "6.74",
            ),
        ),
        api,
    ).also { runCurrent() }

    @Test
    fun load_showsTheRoutes_andTheVehicleSeats() = runTest(dispatcher) {
        val s = vm().state.value
        assertFalse(s.loadingRoutes)
        assertEquals(2, s.routes.size)
        assertEquals(4, s.maxSeats)
        assertNull(s.error)
        assertEquals(1, routeCalls)
    }

    @Test
    fun load_failure_showsWhy() = runTest(dispatcher) {
        api.onRouteAlternatives = { _, _, _, _ -> throw IOException("offline") }
        val s = vm().state.value
        assertFalse(s.loadingRoutes)
        assertEquals("No connection. Check your internet and try again.", s.error)
    }

    @Test
    fun publish_sendsTheChosenRoute_andFinishes() = runTest(dispatcher) {
        val vm = vm()
        vm.selectRoute(1)
        vm.updateContribution("5000")
        vm.publish()
        runCurrent()

        assertEquals("google-2", published?.routeId)
        assertEquals(1, published?.routeIndex)
        assertEquals(500_000L, published?.contributionKobo)
        assertEquals("t9", vm.state.value.publishedTrip?.id)
        assertFalse(vm.state.value.publishing)
        assertNull(vm.state.value.error)
    }

    @Test
    fun publish_routeProviderChanged_showsTheMessage_andLoadsTheRoutesAgain() = runTest(dispatcher) {
        val vm = vm()
        vm.selectRoute(1)
        vm.updateContribution("5000")
        api.onPublishTrip = { throw apiError(409, changed, "route_provider_changed") }
        api.onRouteAlternatives = { _, _, _, _ -> routeCalls++; road("ors") }

        vm.publish()
        runCurrent()

        val s = vm.state.value
        assertEquals(changed, s.error)
        assertEquals(2, routeCalls)
        assertEquals(listOf("ors-1", "ors-2"), s.routes.map { it.id })
        // The driver has to pick again: nothing is chosen from the old list.
        assertEquals(0, s.selectedRouteIndex)
        assertFalse(s.publishing)
        assertFalse(s.loadingRoutes)
        assertNull(s.publishedTrip)
        assertNotNull(s.selectedRoute)
    }

    @Test
    fun publish_routeProviderChanged_clearsTheOldRoutesWhileTheNewOnesLoad() = runTest(dispatcher) {
        val vm = vm()
        vm.updateContribution("5000")
        api.onPublishTrip = { throw apiError(409, changed, "route_provider_changed") }
        val gate = CompletableDeferred<RouteAlternativesResponse>()
        api.onRouteAlternatives = { _, _, _, _ -> gate.await() }

        vm.publish()
        runCurrent()

        val loading = vm.state.value
        assertTrue(loading.loadingRoutes)
        assertEquals(changed, loading.error)
        assertTrue(loading.routes.isEmpty())
        assertFalse(loading.canPublish)

        gate.complete(road("ors"))
        runCurrent()
        assertEquals(2, vm.state.value.routes.size)
        assertEquals(changed, vm.state.value.error)
    }

    @Test
    fun publish_routeProviderChanged_thenReloadFails_showsTheConnectionProblem() = runTest(dispatcher) {
        val vm = vm()
        vm.updateContribution("5000")
        api.onPublishTrip = { throw apiError(409, changed, "route_provider_changed") }
        api.onRouteAlternatives = { _, _, _, _ -> throw IOException("offline") }

        vm.publish()
        runCurrent()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertTrue(vm.state.value.routes.isEmpty())
        assertFalse(vm.state.value.canPublish)
    }

    @Test
    fun publish_otherRefusal_showsTheServersWords_andKeepsTheRoutes() = runTest(dispatcher) {
        val vm = vm()
        vm.updateContribution("5000")
        api.onPublishTrip = { throw apiError(400, "Pick a later time.", "departure_in_past") }

        vm.publish()
        runCurrent()

        assertEquals("Pick a later time.", vm.state.value.error)
        assertEquals(1, routeCalls)
        assertEquals(2, vm.state.value.routes.size)
        assertFalse(vm.state.value.publishing)
    }

    @Test
    fun publish_offline_showsTheConnectionProblem() = runTest(dispatcher) {
        val vm = vm()
        vm.updateContribution("5000")
        api.onPublishTrip = { throw IOException("offline") }

        vm.publish()
        runCurrent()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
    }
}
