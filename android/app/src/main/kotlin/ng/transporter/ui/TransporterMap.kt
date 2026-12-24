package ng.transporter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import ng.transporter.app.BuildConfig
import ng.transporter.network.MapChoice
import ng.transporter.network.MapKind
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import ng.transporter.model.LatLng
import ng.transporter.model.PickupPoint
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng as MlLatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.backgroundColor
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.pow

// OpenFreeMap Positron: a clean, light basemap that lets our overlays stand out.
private const val STYLE_URL = "https://tiles.openfreemap.org/styles/positron"
private const val NIGHT_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"
private const val PLACES_LAYER = "places-art"

/** MapLibre draws the world 512 wide at zoom 0. */
private const val MAPLIBRE_TILE = 512.0
private val LOKOJA = MlLatLng(7.8023, 6.7429)

/**
 * Shows map points (green dots, selected ones larger), the driver's live
 * position (blue dot), and an optional trip rendition: the origin (blue dot),
 * the destination (red dot) and the route line between them (the real road
 * route geometry when [route] is given, otherwise a straight line). The
 * camera fits the whole route. Points are layers, not views, so this stays
 * smooth on cheap phones.
 *
 * The default MapLibre attribution/logo controls are turned off; a small
 * manual credit ([MapCredit], a small ⓘ that shows "© OpenStreetMap contributors") sits in the bottom-right corner
 * of the map, as OSM's licence requires.
 *
 * This draws Google's map while [MapChoice] says GOOGLE and MapLibre's (this
 * file's own map, with the OSM notice) while it says OPEN, and moves from one to
 * the other by itself if the choice changes while a screen is open.
 */
@Composable
fun TransporterMap(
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
    // Google first, OpenFreeMap as the fallback; MapChoice switches between them while the app runs.
    val choice = LocalMapChoice.current
    val kinds = remember(choice) { choice?.current ?: MutableStateFlow(if (buildPrefersGoogle()) MapKind.GOOGLE else MapKind.OPEN) }
    val kind by kinds.collectAsState()
    if (kind == MapKind.GOOGLE) {
        GoogleTransporterMap(points, modifier, selectedIds, driver, center, routeOrigin, routeDestination, route, requestedOrigin, requestedDestination, alternativeRoutes, selectedRouteIndex, look, overlay, onPlace, onSettled)
    } else {
        MapLibreTransporterMap(points, modifier, selectedIds, driver, center, routeOrigin, routeDestination, route, requestedOrigin, requestedDestination, alternativeRoutes, selectedRouteIndex, look, overlay, onPlace, onSettled)
    }
}

/** What the app map does when nothing has been provided (previews, the debug map test): the build's own preference. */
fun buildPrefersGoogle(): Boolean = BuildConfig.GOOGLE_MAPS_API_KEY.isNotBlank()

/** The map choice shared by the whole app, provided by MainActivity. Null means "use the build's preference". */
val LocalMapChoice = staticCompositionLocalOf<MapChoice?> { null }

@Composable
private fun MapLibreTransporterMap(
    points: List<PickupPoint>,
    modifier: Modifier,
    selectedIds: Set<Long>,
    driver: LatLng?,
    center: LatLng?,
    routeOrigin: LatLng?,
    routeDestination: LatLng?,
    route: List<LatLng>,
    requestedOrigin: LatLng?,
    requestedDestination: LatLng?,
    alternativeRoutes: List<List<LatLng>>,
    selectedRouteIndex: Int,
    look: MapLook,
    overlay: MapOverlay,
    onPlace: (Int) -> Unit,
    onSettled: (LatLng) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember(context) {
        MapLibre.getInstance(context)
        // Compose can enter after the Activity's ON_CREATE event has already fired.
        // MapView must receive onCreate before getMapAsync is called.
        MapView(context).also { it.onCreate(null) }
    }
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val holder = remember { MapHolder() }
    val placeTapped by rememberUpdatedState(onPlace)
    val settled by rememberUpdatedState(onSettled)
    holder.fitPadding = if (look.living) look.fitPadding(density) else null
    var mapStatus by remember(mapView) { mutableStateOf("Map loading") }

    DisposableEffect(lifecycle) {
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

        // LifecycleRegistry dispatches the host's current state to a newly
        // registered observer. Do not manually replay START/RESUME here: doing
        // so double-starts MapView when Compose enters after Activity.onResume.
        onDispose {
            lifecycle.removeObserver(observer)
            // A screen can leave composition while its Activity is still resumed.
            // Release the native view even when the host lifecycle has not stopped.
            if (lifecycle.currentState != Lifecycle.State.DESTROYED) {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
                mapView.onDestroy()
            }
        }
    }

    Box(modifier.semantics { contentDescription = mapStatus }) {
        AndroidView(factory = {
            mapView.apply {
                getMapAsync { map ->
                    map.uiSettings.setAttributionEnabled(false)
                    map.uiSettings.setLogoEnabled(false)
                    val start = routeOrigin?.let { MlLatLng(it.lat, it.lng) }
                        ?: center?.let { MlLatLng(it.lat, it.lng) }
                        ?: LOKOJA
                    map.cameraPosition = CameraPosition.Builder().target(start).zoom(12.5).build()
                    map.setStyle(Style.Builder().fromUri(if (look.night) NIGHT_STYLE_URL else STYLE_URL)) { style ->
                        mapStatus = "Map loaded"
                        if (look.living && !look.night) {
                            (style.getLayer("background") as? BackgroundLayer)?.setProperties(backgroundColor(TColor.mapGround.toArgb()))
                            (style.getLayer("water") as? FillLayer)?.setProperties(fillColor(TColor.mapWater.toArgb()))
                        }
                        style.addSource(GeoJsonSource("reach"))
                        style.addSource(GeoJsonSource("route"))
                        style.addSource(GeoJsonSource("alternative-routes"))
                        style.addSource(GeoJsonSource("route-origin"))
                        style.addSource(GeoJsonSource("route-destination"))
                        style.addSource(GeoJsonSource("requested-origin"))
                        style.addSource(GeoJsonSource("requested-destination"))
                        style.addSource(GeoJsonSource("points"))
                        style.addSource(GeoJsonSource("driver"))
                        style.addSource(GeoJsonSource("vehicle"))
                        style.addSource(GeoJsonSource("me"))
                        style.addSource(GeoJsonSource("places"))
                        // The pick-up reach sits under the routes: a faint fill and a soft edge.
                        style.addLayer(FillLayer("reach-fill", "reach").withProperties(fillColor(TColor.primary.copy(alpha = REACH_FILL_ALPHA).toArgb())))
                        style.addLayer(LineLayer("reach-edge", "reach").withProperties(
                            lineColor(TColor.primary.copy(alpha = REACH_EDGE_ALPHA).toArgb()), lineWidth(TSize.outline.value),
                        ))
                        style.addLayer(LineLayer("alternative-routes-layer", "alternative-routes").withProperties(
                            lineColor(TColor.textMuted.toArgb()), lineWidth(TSize.routeAlternative.value), lineOpacity(0.6f),
                            lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
                        ))
                        // A light outline under the chosen route so it stands out from the roads.
                        style.addLayer(LineLayer("route-casing-layer", "route").withProperties(
                            lineColor(TColor.onPrimary.toArgb()), lineWidth(TSize.routeCasing.value), lineOpacity(0.95f),
                            lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
                        ))
                        style.addLayer(LineLayer("route-layer", "route").withProperties(
                            lineColor((if (look.night) TColor.routeNight else TColor.primary).toArgb()), lineWidth(TSize.routeLine.value), lineOpacity(1f),
                            lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
                        ))
                        if (!look.living) style.addLayer(CircleLayer("route-origin-layer", "route-origin").withProperties(
                            circleRadius(8f), circleColor(TColor.mapDriver.toArgb()),
                            circleStrokeColor(TColor.onPrimary.toArgb()), circleStrokeWidth(3f),
                        ))
                        if (!look.living) style.addLayer(CircleLayer("route-destination-layer", "route-destination").withProperties(
                            circleRadius(8f), circleColor(TColor.danger.toArgb()),
                            circleStrokeColor(TColor.onPrimary.toArgb()), circleStrokeWidth(3f),
                        ))
                        style.addLayer(CircleLayer("requested-origin-layer", "requested-origin").withProperties(
                            circleRadius(5f), circleColor(TColor.textMuted.toArgb()),
                            circleStrokeColor(TColor.onPrimary.toArgb()), circleStrokeWidth(2f),
                        ))
                        style.addLayer(CircleLayer("requested-destination-layer", "requested-destination").withProperties(
                            circleRadius(5f), circleColor(TColor.textMuted.toArgb()),
                            circleStrokeColor(TColor.onPrimary.toArgb()), circleStrokeWidth(2f),
                        ))
                        style.addLayer(CircleLayer("points-layer", "points").withProperties(
                            circleRadius(7f), circleColor(TColor.mapPoint.toArgb()),
                            circleStrokeColor(TColor.onPrimary.toArgb()), circleStrokeWidth(2f),
                        ))
                        if (!look.living) style.addLayer(CircleLayer("driver-layer", "driver").withProperties(
                            circleRadius(9f), circleColor(TColor.mapDriver.toArgb()),
                            circleStrokeColor(TColor.onPrimary.toArgb()), circleStrokeWidth(3f),
                        ))
                        if (look.living) {
                            fun art(source: String, art: Art, width: Dp) {
                                style.addImage(source, mapArt(context, art, with(density) { width.roundToPx() }))
                                style.addLayer(SymbolLayer("$source-art", source).withProperties(
                                    iconImage(source), iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                                    iconAllowOverlap(true), iconIgnorePlacement(true),
                                ))
                            }
                            art("route-destination", Art.PinGo, TSize.mapPinWidth)
                            art("vehicle", Art.Car, TSize.mapVehicleWidth)
                            art("route-origin", Art.Pin, TSize.mapPinWidth)
                            art("driver", Art.Away, TSize.mapVehicleWidth)
                            style.addImage("me", discBitmap(null, with(density) { TSize.mapMe.roundToPx() }))
                            style.addLayer(SymbolLayer("me-art", "me").withProperties(
                                iconImage("me"), iconAllowOverlap(true), iconIgnorePlacement(true),
                            ))
                            repeat(MAX_NUMBERED_PINS) { i ->
                                style.addImage("place-$i", discBitmap(i + 1, with(density) { TSize.mapNumber.roundToPx() }))
                            }
                            style.addLayer(SymbolLayer(PLACES_LAYER, "places").withProperties(
                                iconImage(Expression.get("icon")), iconAllowOverlap(true), iconIgnorePlacement(true),
                            ))
                            map.addOnMapClickListener { at ->
                                val hit = map.queryRenderedFeatures(map.projection.toScreenLocation(at), PLACES_LAYER)
                                    .firstOrNull()?.getNumberProperty("n")?.toInt()
                                if (hit != null) placeTapped(hit)
                                hit != null
                            }
                            map.addOnCameraIdleListener {
                                holder.renderPlaces()
                                map.cameraPosition.target?.let { settled(LatLng(it.latitude, it.longitude)) }
                            }
                        }
                        holder.map = map
                        holder.render()
                    }
                }
            }
        }, modifier = Modifier.fillMaxSize())

        MapCredit(Modifier.align(Alignment.BottomEnd).padding(bottom = look.bottomInset).padding(TSpace.xs))
    }

    LaunchedEffect(points, selectedIds, driver, center, routeOrigin, routeDestination, route, requestedOrigin, requestedDestination, alternativeRoutes, selectedRouteIndex, look, overlay, mapStatus) {
        holder.overlay = overlay
        holder.points = points
        holder.selected = selectedIds
        holder.driver = driver
        holder.center = center
        holder.routeOrigin = routeOrigin
        holder.routeDestination = routeDestination
        holder.route = route
        holder.requestedOrigin = requestedOrigin
        holder.requestedDestination = requestedDestination
        holder.alternativeRoutes = alternativeRoutes
        holder.selectedRouteIndex = selectedRouteIndex
        holder.render()
        // An old position is drawn faint, never as if live.
        val driverAlpha = if (look.driverDimmed) TArt.staleAlpha else 1f
        holder.map?.style?.let { style ->
            style.getLayer("driver-art")?.setProperties(iconOpacity(driverAlpha))
            style.getLayer("driver-layer")?.setProperties(circleOpacity(driverAlpha))
        }
        holder.showVehicle(null)
        if (look.vehicle) driveAlong(route, reduced, holder::showVehicle)
    }
}

private class MapHolder {
    var map: MapLibreMap? = null
    var points: List<PickupPoint> = emptyList()
    var selected: Set<Long> = emptySet()
    var driver: LatLng? = null
    var center: LatLng? = null
    var routeOrigin: LatLng? = null
    var routeDestination: LatLng? = null
    var route: List<LatLng> = emptyList()
    var alternativeRoutes: List<List<LatLng>> = emptyList()
    var selectedRouteIndex: Int = 0
    var requestedOrigin: LatLng? = null
    var requestedDestination: LatLng? = null
    var overlay: MapOverlay = MapOverlay()
    private var cameraPlaces: Any? = null
    private var cameraCenter: LatLng? = null
    private var cameraReach: Int? = null
    private var cameraRoute: Any? = null

    /** Left, top, right, bottom room (px) kept clear when fitting a route; null for the plain maps. */
    var fitPadding: IntArray? = null

    fun showVehicle(at: LatLng?) {
        map?.style?.getSourceAs<GeoJsonSource>("vehicle")?.setGeoJson(pointsFeature(at))
    }

    /** Zoom decides how far apart the numbers have to stand, so this runs again after every move. */
    fun renderPlaces() {
        val map = map ?: return
        val source = map.style?.getSourceAs<GeoJsonSource>("places") ?: return
        val world = MAPLIBRE_TILE * 2.0.pow(map.cameraPosition.zoom)
        val at = spreadPins(overlay.places, world, TSize.mapNumber.value.toDouble())
        source.setGeoJson(
            FeatureCollection.fromFeatures(
                at.mapIndexed { i, p ->
                    Feature.fromGeometry(Point.fromLngLat(p.lng, p.lat)).apply {
                        addStringProperty("icon", "place-$i")
                        addNumberProperty("n", i)
                    }
                },
            ),
        )
    }

    private fun showPlaces() {
        val placesKey = overlay.places to fitPadding?.toList()
        if (placesKey == cameraPlaces) return
        cameraPlaces = placesKey
        cameraCenter = null
        cameraRoute = null
        val room = fitPadding ?: return
        val bounds = LatLngBounds.Builder()
        roomAround(overlay.places).forEach { bounds.include(MlLatLng(it.lat, it.lng)) }
        map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds.build(), room[0], room[1], room[2], room[3]))
    }

    fun render() {
        val style = map?.style ?: return
        val origin = routeOrigin
        val destination = routeDestination
        if (origin != null && destination != null) {
            val routeKey = listOf(origin, destination, route, alternativeRoutes, fitPadding?.toList())
            if (cameraRoute != routeKey) {
                cameraRoute = routeKey
                // Fit the whole road route once it arrives, not just the two ends.
                val bounds = LatLngBounds.Builder()
                    .include(MlLatLng(origin.lat, origin.lng))
                    .include(MlLatLng(destination.lat, destination.lng))
                route.forEach { bounds.include(MlLatLng(it.lat, it.lng)) }
                overlay.reach?.let { r -> reachRing(r, steps = 4).forEach { bounds.include(MlLatLng(it.lat, it.lng)) } }
                alternativeRoutes.forEach { points -> points.forEach { bounds.include(MlLatLng(it.lat, it.lng)) } }
                requestedOrigin?.let { bounds.include(MlLatLng(it.lat, it.lng)) }
                requestedDestination?.let { bounds.include(MlLatLng(it.lat, it.lng)) }
                val room = fitPadding
                map?.animateCamera(
                    if (room == null) CameraUpdateFactory.newLatLngBounds(bounds.build(), 140)
                    else CameraUpdateFactory.newLatLngBounds(bounds.build(), room[0], room[1], room[2], room[3]),
                )
            }
        } else if (overlay.places.isNotEmpty()) {
            showPlaces()
        } else {
            cameraRoute = null
            cameraPlaces = null
            val reach = overlay.reach
            if (reach != null) {
                // No route yet: show the whole area a pick-up may come from.
                if (reach.center != cameraCenter || reach.radiusM != cameraReach) {
                    cameraCenter = reach.center
                    cameraReach = reach.radiusM
                    val bounds = LatLngBounds.Builder()
                    reachRing(reach, steps = 4).forEach { bounds.include(MlLatLng(it.lat, it.lng)) }
                    map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds.build(), 64))
                }
            } else             center?.let { c ->
                if (c != cameraCenter) {
                    cameraCenter = c
                    map?.animateCamera(CameraUpdateFactory.newLatLngZoom(MlLatLng(c.lat, c.lng), 12.5))
                }
            }
        }
        renderPlaces()
        style.getSourceAs<GeoJsonSource>("me")?.setGeoJson(pointsFeature(overlay.me))
        style.getSourceAs<GeoJsonSource>("reach")?.setGeoJson(
            FeatureCollection.fromFeatures(listOfNotNull(overlay.reach?.let { r ->
                Feature.fromGeometry(Polygon.fromLngLats(listOf(reachRing(r).map { Point.fromLngLat(it.lng, it.lat) })))
            })),
        )
        val shown = if (selected.isEmpty()) points else points.filter { it.id in selected }
        style.getSourceAs<GeoJsonSource>("points")?.setGeoJson(
            FeatureCollection.fromFeatures(shown.map { Feature.fromGeometry(Point.fromLngLat(it.lng, it.lat)) })
        )
        style.getSourceAs<GeoJsonSource>("driver")?.setGeoJson(
            FeatureCollection.fromFeatures(listOfNotNull(driver?.let { Feature.fromGeometry(Point.fromLngLat(it.lng, it.lat)) }))
        )
        style.getSourceAs<GeoJsonSource>("route-origin")?.setGeoJson(pointsFeature(origin))
        style.getSourceAs<GeoJsonSource>("route-destination")?.setGeoJson(pointsFeature(destination))
        style.getSourceAs<GeoJsonSource>("requested-origin")?.setGeoJson(pointsFeature(requestedOrigin))
        style.getSourceAs<GeoJsonSource>("requested-destination")?.setGeoJson(pointsFeature(requestedDestination))
        val alternativeFeatures = alternativeRoutes.mapIndexedNotNull { index, points ->
            if (index == selectedRouteIndex || points.size < 2) null
            else Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.lng, it.lat) }))
        }
        style.getSourceAs<GeoJsonSource>("alternative-routes")?.setGeoJson(
            FeatureCollection.fromFeatures(alternativeFeatures)
        )
        val line = if (route.size >= 2) route else listOfNotNull(origin, destination)
        val lineFeature = if (line.size >= 2) {
            listOf(Feature.fromGeometry(LineString.fromLngLats(line.map { Point.fromLngLat(it.lng, it.lat) })))
        } else {
            emptyList()
        }
        style.getSourceAs<GeoJsonSource>("route")?.setGeoJson(FeatureCollection.fromFeatures(lineFeature))
    }

    private fun pointsFeature(p: LatLng?): FeatureCollection =
        FeatureCollection.fromFeatures(listOfNotNull(p?.let { Feature.fromGeometry(Point.fromLngLat(it.lng, it.lat)) }))
}
