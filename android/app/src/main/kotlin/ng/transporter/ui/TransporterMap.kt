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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import ng.transporter.model.LatLng
import ng.transporter.model.PickupPoint
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng as MlLatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

// OpenFreeMap Positron: a clean, light basemap that lets our overlays stand out.
private const val STYLE_URL = "https://tiles.openfreemap.org/styles/positron"
private const val ATTRIBUTION = "© OpenStreetMap contributors"
private val LOKOJA = MlLatLng(7.8023, 6.7429)

/**
 * Shows map points (green dots, selected ones larger) and, optionally, the
 * driver's live position (blue dot). Points are layers, not views, so this
 * stays smooth on cheap phones.
 *
 * The default MapLibre attribution/logo controls are turned off; a small
 * manual "© OpenStreetMap contributors" notice sits in the bottom-right corner
 * of the map, as OSM's licence requires.
 */
@Composable
fun TransporterMap(
    points: List<PickupPoint>,
    modifier: Modifier = Modifier,
    selectedIds: Set<Long> = emptySet(),
    driver: LatLng? = null,
    center: LatLng? = null,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context)
    }
    val holder = remember { MapHolder() }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_CREATE -> mapView.onCreate(null)
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    Box(modifier) {
        AndroidView(factory = {
            mapView.apply {
                getMapAsync { map ->
                    map.uiSettings.setAttributionEnabled(false)
                    map.uiSettings.setLogoEnabled(false)
                    val start = center?.let { MlLatLng(it.lat, it.lng) } ?: LOKOJA
                    map.cameraPosition = CameraPosition.Builder().target(start).zoom(12.5).build()
                    map.setStyle(Style.Builder().fromUri(STYLE_URL)) { style ->
                        style.addSource(GeoJsonSource("points"))
                        style.addSource(GeoJsonSource("driver"))
                        style.addLayer(CircleLayer("points-layer", "points").withProperties(
                            circleRadius(7f), circleColor(TColor.mapPoint.toArgb()),
                            circleStrokeColor(TColor.onPrimary.toArgb()), circleStrokeWidth(2f),
                        ))
                        style.addLayer(CircleLayer("driver-layer", "driver").withProperties(
                            circleRadius(9f), circleColor(TColor.mapDriver.toArgb()),
                            circleStrokeColor(TColor.onPrimary.toArgb()), circleStrokeWidth(3f),
                        ))
                        holder.map = map
                        holder.render()
                    }
                }
            }
        }, modifier = Modifier.fillMaxSize())

        Text(
            ATTRIBUTION,
            style = TText.caption.copy(color = TColor.text.copy(alpha = 0.7f)),
            modifier = Modifier.align(Alignment.BottomEnd)
                .padding(TSpace.xs)
                .background(TColor.background.copy(alpha = 0.72f), RoundedCornerShape(TRadius.button))
                .padding(horizontal = TSpace.xs, vertical = TSpace.xs / 2),
        )
    }

    LaunchedEffect(points, selectedIds, driver, center) {
        holder.points = points
        holder.selected = selectedIds
        holder.driver = driver
        holder.center = center
        holder.render()
    }
}

private class MapHolder {
    var map: MapLibreMap? = null
    var points: List<PickupPoint> = emptyList()
    var selected: Set<Long> = emptySet()
    var driver: LatLng? = null
    var center: LatLng? = null
    private var cameraCenter: LatLng? = null

    fun render() {
        val style = map?.style ?: return
        center?.let { c ->
            if (c != cameraCenter) {
                cameraCenter = c
                map?.animateCamera(CameraUpdateFactory.newLatLngZoom(MlLatLng(c.lat, c.lng), 12.5))
            }
        }
        val shown = if (selected.isEmpty()) points else points.filter { it.id in selected }
        style.getSourceAs<GeoJsonSource>("points")?.setGeoJson(
            FeatureCollection.fromFeatures(shown.map { Feature.fromGeometry(Point.fromLngLat(it.lng, it.lat)) })
        )
        style.getSourceAs<GeoJsonSource>("driver")?.setGeoJson(
            FeatureCollection.fromFeatures(listOfNotNull(driver?.let { Feature.fromGeometry(Point.fromLngLat(it.lng, it.lat)) }))
        )
    }
}
