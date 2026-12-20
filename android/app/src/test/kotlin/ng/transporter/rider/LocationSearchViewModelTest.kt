package ng.transporter.rider

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.LatLng
import ng.transporter.model.PlaceResult
import ng.transporter.model.PlaceSearchResponse
import ng.transporter.testing.FakeTransporterApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class LocationSearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun vm(field: LocationField = LocationField.FROM) =
        LocationSearchViewModel(SavedStateHandle(mapOf("field" to field.name)), api).apply { debounceMs = 300 }

    private fun place(name: String, state: String = "Kogi") = PlaceResult(name = name, state = state, lat = 7.8, lng = 6.7)

    @Test
    fun startsInTheGivenField_withNothingListed() = runTest(dispatcher) {
        var called = false
        api.onSearchPlaces = { _, _, _ -> called = true; PlaceSearchResponse() }
        val vm = vm(LocationField.TO)
        val s = vm.state.value
        assertEquals(LocationField.TO, s.field)
        assertEquals("Where to?", s.prompt)
        assertEquals("", s.query)
        assertTrue(s.tooShort)
        assertFalse(s.loading)
        assertTrue(s.results.isEmpty())
        runCurrent()
        assertFalse(called)
    }

    @Test
    fun typingLessThanTwoCharacters_doesNotSearch() = runTest(dispatcher) {
        var called = false
        api.onSearchPlaces = { _, _, _ -> called = true; PlaceSearchResponse() }
        val vm = vm()
        vm.onQueryChange(" l ")
        advanceTimeBy(1_000)
        runCurrent()
        assertFalse(called)
        assertFalse(vm.state.value.loading)
        assertTrue(vm.state.value.tooShort)
    }

    @Test
    fun typing_searchesAfterTheDebounce_withTheRiderLocation() = runTest(dispatcher) {
        var args: List<Any?>? = null
        api.onSearchPlaces = { q, lat, lng ->
            args = listOf(q, lat, lng)
            PlaceSearchResponse(listOf(place("Lokoja")))
        }
        val vm = vm()
        vm.setUserLocation(LatLng(7.8, 6.74))
        vm.onQueryChange("  lok ")
        assertEquals("Where from?", vm.state.value.prompt)
        assertTrue(vm.state.value.loading)
        advanceTimeBy(299)
        runCurrent()
        assertNull(args)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf<Any?>("lok", 7.8, 6.74), args)
        val s = vm.state.value
        assertFalse(s.loading)
        assertTrue(s.searched)
        assertEquals(listOf("Lokoja"), s.results.map { it.name })
    }

    @Test
    fun typingAgain_cancelsThePreviousSearch() = runTest(dispatcher) {
        val queries = mutableListOf<String>()
        api.onSearchPlaces = { q, _, _ ->
            queries += q
            PlaceSearchResponse(listOf(place("Result for $q", "FCT")))
        }
        val vm = vm()
        vm.onQueryChange("lok")
        advanceTimeBy(100)
        runCurrent()
        vm.onQueryChange("loko")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("loko"), queries)
        assertEquals(listOf("Result for loko"), vm.state.value.results.map { it.name })
    }

    @Test
    fun searchFailure_showsTheMessage_andRetryLoads() = runTest(dispatcher) {
        var fail = true
        api.onSearchPlaces = { _, _, _ ->
            if (fail) throw IOException("offline") else PlaceSearchResponse(listOf(place("Lokoja")))
        }
        val vm = vm()
        vm.debounceMs = 0
        vm.onQueryChange("lok")
        runCurrent()
        val failed = vm.state.value
        assertFalse(failed.loading)
        assertEquals("No connection. Check your internet and try again.", failed.error)
        assertTrue(failed.results.isEmpty())

        fail = false
        vm.retry()
        runCurrent()
        val loaded = vm.state.value
        assertNull(loaded.error)
        assertEquals(listOf("Lokoja"), loaded.results.map { it.name })
    }

    @Test
    fun choosingFrom_switchesToTo_andClearsTheQuery() = runTest(dispatcher) {
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(place("Lokoja"))) }
        val vm = vm(LocationField.FROM)
        vm.debounceMs = 0
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(place("Lokoja"))
        val s = vm.state.value
        assertEquals(LocationField.TO, s.field)
        assertEquals("Where to?", s.prompt)
        assertEquals("Lokoja", s.chosenFrom)
        assertEquals("", s.query)
        assertTrue(s.results.isEmpty())
        assertFalse(s.loading)
        assertNull(vm.done.value)
    }

    @Test
    fun choosingTo_finishesWithBothPlaces() = runTest(dispatcher) {
        api.onSearchPlaces = { q, _, _ ->
            PlaceSearchResponse(if (q == "lok") listOf(place("Lokoja")) else listOf(place("Abuja", "FCT")))
        }
        val vm = vm(LocationField.FROM)
        vm.debounceMs = 0
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(vm.state.value.results.first())
        vm.onQueryChange("abuj")
        runCurrent()
        vm.choose(vm.state.value.results.first())
        assertEquals(PickedLocations(from = "Lokoja", to = "Abuja"), vm.done.value)
    }

    @Test
    fun startedFromTo_choosingAResult_hasNoFrom() = runTest(dispatcher) {
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(place("Lokoja"))) }
        val vm = vm(LocationField.TO)
        vm.debounceMs = 0
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(place("Lokoja"))
        assertEquals(PickedLocations(from = null, to = "Lokoja"), vm.done.value)
    }

    @Test
    fun startedFromTo_withAnOrigin_showsItLikeYourRoute_andKeepsIt() = runTest(dispatcher) {
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(place("Lokoja"))) }
        val vm = LocationSearchViewModel(
            SavedStateHandle(mapOf("field" to LocationField.TO.name, "origin" to "Abuja")),
            api,
        ).apply { debounceMs = 0 }
        assertEquals("Abuja", vm.state.value.chosenFrom)
        assertEquals("Where to?", vm.state.value.prompt)
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(place("Lokoja"))
        assertEquals(PickedLocations(from = "Abuja", to = "Lokoja"), vm.done.value)
    }

    @Test
    fun clearQuery_emptiesTheField_andCancelsThePendingSearch() = runTest(dispatcher) {
        var called = false
        api.onSearchPlaces = { _, _, _ -> called = true; PlaceSearchResponse() }
        val vm = vm()
        vm.onQueryChange("lok")
        assertTrue(vm.state.value.loading)
        vm.clearQuery()
        val s = vm.state.value
        assertEquals("", s.query)
        assertFalse(s.loading)
        assertTrue(s.tooShort)
        advanceTimeBy(1_000)
        runCurrent()
        assertFalse(called)
    }
}
