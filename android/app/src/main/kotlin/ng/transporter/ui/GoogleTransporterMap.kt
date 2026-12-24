package ng.transporter.ui

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CircleOptions
import com.google.android.gms.maps.model.LatLng as GoogleLatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions
import ng.transporter.model.LatLng
import ng.transporter.model.PickupPoint
import kotlin.math.pow

private const val TAG = "TransporterMap"

/** Google draws the world 256 wide at zoom 0. */
private const val GOOGLE_TILE = 256.0
private val LOKOJA = GoogleLatLng(7.8023, 6.7429)

/**
 * Native Google Maps Android SDK renderer embedded in Compose through MapView.
 * The SDK reads its Android-restricted key from com.google.android.geo.API_KEY
 * in the merged manifest; no WebView or Maps JavaScript API is involved.
 */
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
    requestedOrigin: LatLng? = null,
    requestedDestination: LatLng? = null,
    alternativeRoutes: List<List<LatLng>> = emptyList(),
    selectedRouteIndex: Int = 0,
    look: MapLook = MapLook(),
    overlay: MapOverlay = MapOverlay(),
    onPlace: (Int) -> Unit = {},
    onSettled: (LatLng) -> Unit = {},
) {
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember(context) { MapView(context).also { it.onCreate(null) } }
    val placeTapped by rememberUpdatedState(onPlace)
    val settled by rememberUpdatedState(onSettled)
    val numbers = remember(mapView) { mutableListOf<Marker>() }
    var googleMap by remember(mapView) { mutableStateOf<GoogleMap?>(null) }
    var mapStatus by remember(mapView) { mutableStateOf("Map loading") }
    var loaded by remember(mapView) { mutableStateOf(false) }
    val choice = LocalMapChoice.current

    // With billing off or a bad key Google paints grey and never says it has loaded:
    // after a few seconds the app gives up on Google and shows the open map instead.
    LaunchedEffect(mapView, choice) {
        choice?.watchGoogleLoad { loaded }
    }

    DisposableEffect(mapView, lifecycle) {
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
        mapView.getMapAsync { map ->
            googleMap = map
            map.uiSettings.isMapToolbarEnabled = false
            map.uiSettings.isCompassEnabled = false
            map.uiSettings.isMyLocationButtonEnabled = false
            map.setOnMarkerClickListener { marker ->
                val number = marker.tag as? Int
                if (number != null) placeTapped(number)
                number != null
            }
            map.setOnMapLoadedCallback {
                mapStatus = "Map loaded"
                loaded = true
                choice?.googleLoaded()
                Log.i(TAG, "Google Maps Android SDK map loaded")
            }
        }
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState != Lifecycle.State.DESTROYED) {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
                mapView.onDestroy()
            }
            googleMap = null
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier.semantics { contentDescription = mapStatus })

    LaunchedEffect(googleMap, points, selectedIds, driver, center, routeOrigin, routeDestination, route, requestedOrigin, requestedDestination, alternativeRoutes, selectedRouteIndex, look, overlay) {
        val map = googleMap ?: return@LaunchedEffect
        map.clear()
        numbers.clear()
        if (look.living) {
            map.setMapStyle(MapStyleOptions(googleMapStyle(look.night)))
            // Also lifts Google's logo clear of the sheet, as its terms require.
            with(density) { map.setPadding(0, look.topInset.roundToPx(), 0, look.bottomInset.roundToPx()) }
        }
        val bounds = LatLngBounds.Builder()
        val driverAlpha = if (look.driverDimmed) TArt.staleAlpha else 1f
        var hasBounds = false

        fun artIcon(art: Art, width: Dp) = BitmapDescriptorFactory.fromBitmap(mapArt(context, art, with(density) { width.roundToPx() }))

        fun addArt(point: LatLng?, title: String, art: Art, width: Dp, alpha: Float = 1f) {
            if (point == null) return
            val at = GoogleLatLng(point.lat, point.lng)
            map.addMarker(MarkerOptions().position(at).title(title).icon(artIcon(art, width)).alpha(alpha))
            bounds.include(at)
            hasBounds = true
        }

        fun addMarker(point: GoogleLatLng?, title: String, hue: Float, alpha: Float = 1f) {
            if (point == null) return
            map.addMarker(
                MarkerOptions()
                    .position(point)
                    .title(title)
                    .icon(BitmapDescriptorFactory.defaultMarker(hue))
                    .alpha(alpha),
            )
            bounds.include(point)
            hasBounds = true
        }

        // The pick-up reach: a light ring under everything else, and in view.
        overlay.reach?.let { reach ->
            map.addCircle(
                CircleOptions()
                    .center(GoogleLatLng(reach.center.lat, reach.center.lng))
                    .radius(reach.radiusM.toDouble())
                    .fillColor(TColor.primary.copy(alpha = REACH_FILL_ALPHA).toArgb())
                    .strokeColor(TColor.primary.copy(alpha = REACH_EDGE_ALPHA).toArgb())
                    .strokeWidth(with(density) { TSize.outline.toPx() })
                    .zIndex(-1f),
            )
            reachRing(reach, steps = 4).forEach { bounds.include(GoogleLatLng(it.lat, it.lng)); hasBounds = true }
        }
        overlay.me?.let {
            map.addMarker(
                MarkerOptions().position(GoogleLatLng(it.lat, it.lng)).anchor(0.5f, 0.5f)
                    .icon(BitmapDescriptorFactory.fromBitmap(discBitmap(null, with(density) { TSize.mapMe.roundToPx() }))),
            )
        }
        overlay.places.forEachIndexed { i, place ->
            val icon = BitmapDescriptorFactory.fromBitmap(discBitmap(i + 1, with(density) { TSize.mapNumber.roundToPx() }))
            map.addMarker(MarkerOptions().position(GoogleLatLng(place.lat, place.lng)).anchor(0.5f, 0.5f).icon(icon))?.let {
                it.tag = i
                numbers += it
            }
        }
        if (overlay.places.isNotEmpty()) {
            roomAround(overlay.places).forEach { bounds.include(GoogleLatLng(it.lat, it.lng)) }
            hasBounds = true
        }
        fun spreadNumbers() {
            val world = GOOGLE_TILE * 2.0.pow(map.cameraPosition.zoom.toDouble())
            spreadPins(overlay.places, world, TSize.mapNumber.value.toDouble())
                .zip(numbers) { at, marker -> marker.position = GoogleLatLng(at.lat, at.lng) }
        }
        map.setOnCameraIdleListener {
            spreadNumbers()
            map.cameraPosition.target.let { settled(LatLng(it.latitude, it.longitude)) }
        }

        points.forEach { point ->
            if (selectedIds.isEmpty() || point.id in selectedIds) {
                addMarker(GoogleLatLng(point.lat, point.lng), "Pickup point", BitmapDescriptorFactory.HUE_GREEN)
            }
        }
        if (look.living) {
            addArt(routeDestination, "Drop-off", Art.PinGo, TSize.mapPinWidth)
            addArt(routeOrigin, "Pick-up", Art.Pin, TSize.mapPinWidth)
            addArt(driver, "Driver", Art.Away, TSize.mapVehicleWidth, driverAlpha)
        } else {
            addMarker(driver?.let { GoogleLatLng(it.lat, it.lng) }, "Driver", BitmapDescriptorFactory.HUE_AZURE, driverAlpha)
            addMarker(routeOrigin?.let { GoogleLatLng(it.lat, it.lng) }, "Route origin", BitmapDescriptorFactory.HUE_GREEN)
            addMarker(routeDestination?.let { GoogleLatLng(it.lat, it.lng) }, "Route destination", BitmapDescriptorFactory.HUE_RED)
        }
        addMarker(requestedOrigin?.let { GoogleLatLng(it.lat, it.lng) }, "Requested origin", BitmapDescriptorFactory.HUE_ORANGE)
        addMarker(requestedDestination?.let { GoogleLatLng(it.lat, it.lng) }, "Requested destination", BitmapDescriptorFactory.HUE_ORANGE)

        val alternativePoints = alternativeRoutes.mapIndexedNotNull { index, points ->
            if (index == selectedRouteIndex || points.size < 2) null
            else points.map { GoogleLatLng(it.lat, it.lng) }
        }
        alternativePoints.forEach { alternative ->
            map.addPolyline(
                PolylineOptions()
                    .addAll(alternative)
                    .color(TColor.textMuted.copy(alpha = 0.6f).toArgb())
                    .width(with(density) { TSize.routeAlternative.toPx() })
                    .zIndex(0f),
            )
            alternative.forEach { bounds.include(it); hasBounds = true }
        }

        val routePoints = route.map { GoogleLatLng(it.lat, it.lng) }
        if (routePoints.size >= 2) {
            // A light outline under the chosen route so it stands out from the roads.
            map.addPolyline(
                PolylineOptions()
                    .addAll(routePoints)
                    .color(TColor.onPrimary.toArgb())
                    .width(with(density) { TSize.routeCasing.toPx() })
                    .zIndex(1f),
            )
            map.addPolyline(
                PolylineOptions()
                    .addAll(routePoints)
                    .color((if (look.night) TColor.routeNight else TColor.primary).toArgb())
                    .width(with(density) { TSize.routeLine.toPx() })
                    .zIndex(2f),
            )
            routePoints.forEach { bounds.include(it); hasBounds = true }
        } else if (routeOrigin != null && routeDestination != null) {
            map.addPolyline(
                PolylineOptions()
                    .add(GoogleLatLng(routeOrigin.lat, routeOrigin.lng), GoogleLatLng(routeDestination.lat, routeDestination.lng))
                    .color((if (look.night) TColor.routeNight else TColor.primary).toArgb())
                    .width(with(density) { TSize.routeLine.toPx() })
                    .zIndex(2f),
            )
        }

        when {
            hasBounds -> {
                val built = bounds.build()
                if (built.northeast == built.southwest) {
                    map.moveCamera(CameraUpdateFactory.newLatLngZoom(built.center, 13f))
                } else {
                    // Google throws when a sheet or the keyboard leaves almost no room for the bounds.
                    runCatching { map.moveCamera(CameraUpdateFactory.newLatLngBounds(built, 64)) }
                        .onFailure { map.moveCamera(CameraUpdateFactory.newLatLngZoom(built.center, 10f)) }
                }
            }
            center != null -> map.moveCamera(CameraUpdateFactory.newLatLngZoom(GoogleLatLng(center.lat, center.lng), 12.5f))
            else -> map.moveCamera(CameraUpdateFactory.newLatLngZoom(LOKOJA, 12f))
        }

        spreadNumbers()

        if (look.vehicle && route.size >= 2) {
            val start = GoogleLatLng(route.first().lat, route.first().lng)
            val vehicle = map.addMarker(MarkerOptions().position(start).icon(artIcon(Art.Car, TSize.mapVehicleWidth)))
            driveAlong(route, reduced) { vehicle?.position = GoogleLatLng(it.lat, it.lng) }
        }
    }
}
