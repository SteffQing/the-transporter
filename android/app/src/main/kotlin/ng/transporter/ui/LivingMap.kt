package ng.transporter.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ng.transporter.model.LatLng
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh

/** How a map is dressed. The default is the plain map the older screens use. */
@Immutable
data class MapLook(
    /** Green ground, 3D pins and the car instead of dots. */
    val living: Boolean = false,
    /** A car driving along the route in a loop. */
    val vehicle: Boolean = false,
    val night: Boolean = false,
    /** Parts of the map covered by a back button or a sheet: kept clear of the route and the credits. */
    val topInset: Dp = 0.dp,
    val bottomInset: Dp = 0.dp,
    /** The driver's position is old or the connection is down: the driver's pin is drawn faint, never as if live. */
    val driverDimmed: Boolean = false,
)

/** Everything a redesigned screen puts on its map. Screens take a slot of this, so tests never load a map. */
@Immutable
data class MapScene(
    val route: List<LatLng> = emptyList(),
    val pickup: LatLng? = null,
    val dropoff: LatLng? = null,
    val requestedOrigin: LatLng? = null,
    val requestedDestination: LatLng? = null,
    val driver: LatLng? = null,
    val center: LatLng? = null,
    val overlay: MapOverlay = MapOverlay(),
    val look: MapLook = MapLook(living = true),
)

/** What a search puts on the map: where the person is, and the places found, numbered like the list. */
@Immutable
data class MapOverlay(
    val me: LatLng? = null,
    val places: List<LatLng> = emptyList(),
    /** How far from the start a pick-up may be: a soft ring, so the passenger sees the search area. */
    val reach: MapReach? = null,
)

/** A circle of [radiusM] metres around [center]. */
@Immutable
data class MapReach(val center: LatLng, val radiusM: Int)

/** The ring of [reach] as points, for maps that draw it as a shape. Closed: the last point is the first. */
fun reachRing(reach: MapReach, steps: Int = 72): List<LatLng> {
    val lat = Math.toRadians(reach.center.lat)
    val dLat = reach.radiusM / 111_320.0
    val dLng = dLat / kotlin.math.cos(lat).coerceAtLeast(0.01)
    return (0..steps).map { i ->
        val a = 2 * Math.PI * (i % steps) / steps
        LatLng(reach.center.lat + dLat * kotlin.math.sin(a), reach.center.lng + dLng * kotlin.math.cos(a))
    }
}

@Composable
fun LivingMap(
    scene: MapScene,
    modifier: Modifier = Modifier,
    /** A numbered pin was tapped: its position in [MapOverlay.places]. */
    onPlace: (Int) -> Unit = {},
    /** The map stopped moving with this point in its middle. */
    onSettled: (LatLng) -> Unit = {},
) {
    TransporterMap(
        points = emptyList(),
        modifier = modifier,
        driver = scene.driver,
        center = scene.center,
        routeOrigin = scene.pickup,
        routeDestination = scene.dropoff,
        route = scene.route,
        requestedOrigin = scene.requestedOrigin,
        requestedDestination = scene.requestedDestination,
        overlay = scene.overlay,
        onPlace = onPlace,
        onSettled = onSettled,
        look = scene.look,
    )
}

/** Room in px (left, top, right, bottom) so pins are never cut off or under a sheet. */
internal fun MapLook.fitPadding(density: Density): IntArray = with(density) {
    val side = TSize.mapPadding.roundToPx()
    intArrayOf(side, (topInset + TSize.mapPadding).roundToPx(), side, (bottomInset + TSize.mapPadding).roundToPx())
}

/** Artwork at the pixel width it has on the map. */
internal fun mapArt(context: Context, art: Art, widthPx: Int): Bitmap {
    val options = BitmapFactory.Options().apply { inScaled = false }
    val source = BitmapFactory.decodeResource(context.resources, art.res, options)
    return Bitmap.createScaledBitmap(source, widthPx, (source.height * widthPx / source.width.toFloat()).roundToInt(), true)
        .apply { density = context.resources.displayMetrics.densityDpi }
}

/** A blue disc with a white edge: the number of a search result, or nothing for "you are here". */
internal fun discBitmap(number: Int?, sizePx: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val middle = sizePx / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = TColor.onPrimary.toArgb()
    canvas.drawCircle(middle, middle, middle, paint)
    paint.color = TColor.primary.toArgb()
    canvas.drawCircle(middle, middle, middle * TArt.discFill, paint)
    if (number != null) {
        paint.color = TColor.onPrimary.toArgb()
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        paint.textSize = middle
        canvas.drawText("$number", middle, middle - (paint.ascent() + paint.descent()) / 2f, paint)
    }
    return bitmap
}

/**
 * Moves pins that would cover each other apart, by at least [gap] on the
 * screen, so every number can be read and tapped. [worldSize] is the width of
 * the whole world at the map's zoom, in the same unit as [gap]. Run again when
 * the zoom changes: the closer the look, the nearer each pin is to its place.
 */
internal fun spreadPins(places: List<LatLng>, worldSize: Double, gap: Double): List<LatLng> {
    if (places.size < 2) return places
    val x = DoubleArray(places.size) { (places[it].lng + 180) / 360 * worldSize }
    val y = DoubleArray(places.size) {
        val sin = sin(Math.toRadians(places[it].lat))
        (0.5 - ln((1 + sin) / (1 - sin)) / (4 * PI)) * worldSize
    }
    var moved = true
    var rounds = 0
    while (moved && rounds++ < SPREAD_ROUNDS) {
        moved = false
        for (i in 1 until places.size) for (j in 0 until i) {
            var dx = x[i] - x[j]
            val dy = y[i] - y[j]
            var distance = hypot(dx, dy)
            if (distance >= gap - SPREAD_SLACK) continue
            if (distance < SPREAD_SLACK) { // the same spot: any direction will do
                dx = SPREAD_SLACK
                distance = SPREAD_SLACK
            }
            val push = (gap - distance) / 2 / distance
            x[i] += dx * push; x[j] -= dx * push
            y[i] += dy * push; y[j] -= dy * push
            moved = true
        }
    }
    return places.indices.map {
        LatLng(Math.toDegrees(atan(sinh(PI * (1 - 2 * y[it] / worldSize)))), x[it] / worldSize * 360 - 180)
    }
}

/** Results past this many stay in the list only: more numbers than this can't be told apart on a phone. */
const val MAX_NUMBERED_PINS = 8

/** Corners around the places, with enough ground that a single one isn't shown from a rooftop. */
internal fun roomAround(places: List<LatLng>): List<LatLng> {
    val south = places.minOf { it.lat } - PLACE_ROOM
    val north = places.maxOf { it.lat } + PLACE_ROOM
    return listOf(LatLng(south, places.minOf { it.lng } - PLACE_ROOM), LatLng(north, places.maxOf { it.lng } + PLACE_ROOM))
}

private const val PLACE_ROOM = 0.02 // degrees, about 2 km

private const val SPREAD_ROUNDS = 80
private const val SPREAD_SLACK = 0.01

/** Finds the point a given share of the way along a road. */
class RoutePath(private val points: List<LatLng>) {
    // Distance from the start to each point. Flat-earth is close enough to place a picture.
    private val lengths = DoubleArray(points.size).also { out ->
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            out[i] = out[i - 1] + hypot((b.lng - a.lng) * cos(Math.toRadians(a.lat)), b.lat - a.lat)
        }
    }

    fun at(share: Float): LatLng? {
        if (points.isEmpty()) return null
        val total = lengths.last()
        val target = total * share.coerceIn(0f, 1f)
        val next = lengths.indexOfFirst { it >= target }.coerceAtLeast(1)
        if (total == 0.0 || points.size < 2) return points.first()
        val a = points[next - 1]
        val b = points[next]
        val step = lengths[next] - lengths[next - 1]
        val t = if (step == 0.0) 0.0 else (target - lengths[next - 1]) / step
        return LatLng(a.lat + (b.lat - a.lat) * t, a.lng + (b.lng - a.lng) * t)
    }
}

// A map marker looks smooth at half the screen's frame rate and costs a cheap phone half as much.
private const val FRAME_GAP_MS = 32L
private const val STILL_SHARE = 0.45f

/** Moves something along [route] in a loop until cancelled; with reduced motion it just parks it there. */
internal suspend fun driveAlong(route: List<LatLng>, reduced: Boolean, show: (LatLng) -> Unit) {
    if (route.size < 2) return
    val path = RoutePath(route)
    if (reduced) {
        path.at(STILL_SHARE)?.let(show)
        return
    }
    var start = -1L
    var shown = 0L
    while (true) {
        withInfiniteAnimationFrameMillis { now ->
            if (start < 0) start = now
            if (now - shown >= FRAME_GAP_MS) {
                shown = now
                val share = ((now - start) % TMotion.Duration.journey) / TMotion.Duration.journey.toFloat()
                path.at(Motion.inOutCubic.transform(share))?.let(show)
            }
        }
    }
}

private fun Color.css() = "#%06X".format(toArgb() and 0xFFFFFF)

/** The same green (or night) ground for Google's map, built from the tokens. */
internal fun googleMapStyle(night: Boolean): String {
    fun rule(feature: String, element: String, color: Color) =
        """{"featureType":"$feature","elementType":"$element","stylers":[{"color":"${color.css()}"}]}"""
    return if (night) {
        listOf(
            rule("all", "geometry", TColor.mapGroundNight),
            rule("all", "labels.text.fill", TColor.roadMuted),
            rule("all", "labels.text.stroke", TColor.mapGroundNight),
            rule("road", "geometry", TColor.mapRoadNight),
            rule("water", "geometry", TColor.mapWaterNight),
        )
    } else {
        listOf(
            rule("landscape", "geometry", TColor.mapGround),
            rule("poi.park", "geometry", TColor.mapPark),
            rule("road", "geometry.fill", TColor.background),
            rule("water", "geometry", TColor.mapWater),
        )
    }.joinToString(",", "[", "]")
}

/** The pick-up reach is a hint, not a fence: a faint fill and a soft edge in the primary colour. */
internal const val REACH_FILL_ALPHA = 0.08f
internal const val REACH_EDGE_ALPHA = 0.45f
