package ng.transporter.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.LatLng as GoogleLatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions
import ng.transporter.model.LatLng
import ng.transporter.model.PickupPoint

@Composable
internal fun GoogleTransporterMap(
    points: List<PickupPoint>,
    modifier: Modifier = Modifier,
    selectedIds: Set<Long> = emptySet(),
    driver: LatLng? = null,
    center: LatLng? = null,
    routeOrigin: LatLng? = null,
    routeDestination: LatLng? = null,
    route: List<LatLng> = emptyList(),
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val mapView = remember(context) { MapView(context).apply { onCreate(null) } }
    var googleMap by remember { mutableStateOf<GoogleMap?>(null) }
    DisposableEffect(lifecycle, mapView) {
        // Compose can enter after the Activity has already reached STARTED/RESUMED.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }
    AndroidView(factory = {
        mapView.apply {
            getMapAsync { map ->
                googleMap = map
                map.uiSettings.isMapToolbarEnabled = false
                map.uiSettings.isCompassEnabled = true
                renderGoogleMap(map, points, selectedIds, driver, center, routeOrigin, routeDestination, route)
            }
        }
    }, modifier = modifier.fillMaxSize())
    LaunchedEffect(points, selectedIds, driver, center, routeOrigin, routeDestination, route) {
        googleMap?.let { renderGoogleMap(it, points, selectedIds, driver, center, routeOrigin, routeDestination, route) }
    }
}

private fun renderGoogleMap(
    map: GoogleMap, points: List<PickupPoint>, selectedIds: Set<Long>, driver: LatLng?,
    center: LatLng?, origin: LatLng?, destination: LatLng?, route: List<LatLng>,
) {
    map.clear()
    driver?.let { map.addMarker(MarkerOptions().position(GoogleLatLng(it.lat,it.lng)).title("Driver")) }
    origin?.let { map.addMarker(MarkerOptions().position(GoogleLatLng(it.lat,it.lng)).title("From")) }
    destination?.let { map.addMarker(MarkerOptions().position(GoogleLatLng(it.lat,it.lng)).title("To")) }
    val shown = if (selectedIds.isEmpty()) points else points.filter { it.id in selectedIds }
    shown.forEach { map.addMarker(MarkerOptions().position(GoogleLatLng(it.lat,it.lng)).title("Pickup point")) }
    if (route.size >= 2) map.addPolyline(PolylineOptions().addAll(route.map { GoogleLatLng(it.lat,it.lng) }).width(6f))
    if (origin != null && destination != null) {
        val all = (listOf(origin,destination) + route).map { GoogleLatLng(it.lat,it.lng) }
        if (all.size >= 2) map.animateCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.builder().also { b -> all.forEach(b::include) }.build(), 140))
    } else if (center != null) map.animateCamera(CameraUpdateFactory.newLatLngZoom(GoogleLatLng(center.lat,center.lng), 12.5f))
}
