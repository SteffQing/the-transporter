package ng.transporter.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.min
import kotlin.math.abs

/** How much of the screen the road takes: all three share one bottom edge, where the sheet begins. */
fun roadHeight(screen: Dp, share: Float): Dp = min(screen * share, TSize.roadMaxHeight)

/**
 * One long road, three screens wide, with the car on it. [position] (0 to 2)
 * says how far along we are and [leaving] (0 to 1) drives the car off the
 * edge. [lift] raises the ground, in pixels, but not the sun. All three are
 * read while drawing, so moving costs no recomposition.
 */
@Composable
fun RoadScene(position: () -> Float, modifier: Modifier = Modifier, leaving: () -> Float = { 0f }, lift: () -> Float = { 0f }) {
    BoxWithConstraints(modifier.fillMaxWidth().clipToBounds().background(verticalGradientBrush(TGradient.skyDay))) {
        val screen = maxWidth
        Box(
            Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = TSize.skyOrbTop, end = TSize.skyOrbEnd).size(TSize.skyOrb).background(TColor.sceneSun, CircleShape),
        )
        Image(
            painterResource(Art.Trip.res),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.align(Alignment.BottomStart)
                .wrapContentSize(Alignment.BottomStart, unbounded = true)
                .graphicsLayer {
                    translationX = -position() * screen.toPx()
                    translationY = -lift()
                }
                .size(width = screen * ROAD_SCREENS, height = screen * TArt.roadPanorama),
        )
        ArtImage(
            Art.TripCar,
            Modifier.align(Alignment.BottomStart).padding(start = screen * TArt.roadCarLeft)
                .graphicsLayer {
                    // The road runs a little lower towards the end of the picture.
                    val up = TArt.roadCarUp + (TArt.roadCarUpEnd - TArt.roadCarUp) * (position() / (ROAD_SCREENS - 1))
                    translationY = -up * screen.toPx() - lift()
                    // It pulls up short of the two riders at the middle stop, never in front of them.
                    val stop = TArt.roadCarStop * (1f - abs(position() - ROAD_MIDDLE)).coerceAtLeast(0f)
                    translationX = (leaving() - stop) * screen.toPx()
                }
                .width(screen * TArt.roadCarWidth).height(screen * TArt.roadCarHeight),
        )
    }
}

private const val ROAD_SCREENS = 3
private const val ROAD_MIDDLE = 1f

/** Where the last page of the intro stops, and where sign up stays parked. */
const val ROAD_END = 2f

/** The road along the top and the white sheet over its lower edge, without anything on it. */
@Composable
fun RoadBackdrop(position: () -> Float, share: Float, leaving: () -> Float = { 0f }) {
    BoxWithConstraints(Modifier.fillMaxSize().background(TColor.background)) {
        val road = roadHeight(maxHeight, share)
        RoadScene(position, Modifier.height(road), leaving)
        Box(
            Modifier.fillMaxSize().padding(top = road - TSize.sheetTop)
                .background(TColor.background, RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet)),
        )
    }
}

/**
 * Every step of joining and signing in: the parked road on top, the step on a
 * white sheet, and its buttons held at the bottom, above the keyboard.
 */
@Composable
fun RoadScreen(
    onBack: (() -> Unit)? = null,
    position: Float = ROAD_END,
    centred: Boolean = false,
    footer: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(TColor.background)) {
        RoadBackdrop({ position }, TArt.roadLow)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val top = roadHeight(maxHeight, TArt.roadLow) - TSize.sheetTop
            Column(
                Modifier.fillMaxSize().imePadding()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                Spacer(Modifier.height(top))
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = TSpace.screen, vertical = TSpace.lg),
                    horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(TSpace.sm),
                    content = content,
                )
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = TSpace.screen).padding(bottom = TSpace.sm),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(TSpace.xxs),
                    content = footer,
                )
            }
        }
        if (onBack != null) RoadBack(onBack)
    }
}

@Composable
fun RoadBack(onBack: () -> Unit) {
    BackButton(
        onBack,
        Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(start = TSpace.md, top = TSpace.xs)
            .shadow(TSize.shadowSmall, CircleShape),
    )
}
