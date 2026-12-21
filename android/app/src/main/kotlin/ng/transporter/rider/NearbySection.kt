package ng.transporter.rider

import ng.transporter.ui.Motion
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import ng.transporter.model.NearbyTrip
import ng.transporter.model.formatDistance
import ng.transporter.model.formatNaira
import ng.transporter.model.formatTripWhen
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.TType

/** "Trips near you": journeys whose road passes the rider, or how to make it work. */
@Composable
fun NearbySection(
    nearby: NearbyState,
    access: LocationAccess,
    onRetry: () -> Unit,
    onLookFurther: () -> Unit,
    onChoose: (NearbyTrip) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        SectionTitle("Trips near you")
        when {
            access.status == LocationStatus.NEEDS_PERMISSION -> SoftPanel(
                Art.Pin, "Who's driving past you?", "Turn on location to see rides that pass close by.", "Turn on location", access.resolve, floating = true,
            )
            access.status == LocationStatus.BLOCKED -> SoftPanel(
                Art.Pin, "Who's driving past you?",
                "Location is blocked for Transporter. Allow it in settings to see rides that pass close by.", "Open settings", access.resolve, floating = true,
            )
            access.status == LocationStatus.DEVICE_OFF -> SoftPanel(
                Art.Pin, "Who's driving past you?",
                "Location is switched off on your phone. Switch it on to see rides that pass close by.", "Turn on location", access.resolve, floating = true,
            )
            access.status == LocationStatus.NOT_FOUND -> SoftPanel(
                Art.Pin, "We can't find you yet", "Your phone hasn't worked out where it is. Give it a moment, then try again.", "Try again", access.resolve,
            )
            nearby.status == NearbyStatus.ERROR -> SoftPanel(
                Art.Quiet, "We couldn't check", nearby.error.orEmpty(), "Try again", onRetry,
            )
            nearby.status == NearbyStatus.NONE && nearby.canLookFurther -> SoftPanel(
                Art.Quiet, "Quiet around here",
                "Nobody is driving within ${nearby.radiusKm} km of you this week. Try a bigger area, or search a route above.", "Look further away", onLookFurther,
            )
            nearby.status == NearbyStatus.NONE -> SoftPanel(
                Art.Quiet, "Quiet around here", "Nobody is driving within ${nearby.radiusKm} km of you this week. Search a route above instead.",
            )
            nearby.status == NearbyStatus.FOUND -> nearby.trips.forEach { trip -> NearbyRow(trip) { onChoose(trip) } }
            else -> repeat(2) { NearbySkeleton() }
        }
    }
}

@Composable
private fun NearbyRow(trip: NearbyTrip, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.panel)).background(TColor.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = TSize.rowMinHeight)
            .padding(horizontal = TSpace.sm, vertical = TSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        // The API doesn't say what kind of vehicle it is, so every row shows a car.
        ArtImage(Art.Car, Modifier.width(TSize.rowArtWidth).height(TSize.rowArtHeight))
        Column(Modifier.weight(1f)) {
            Text(routeText(trip.from.label, trip.to.label), style = TText.bodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(formatTripWhen(trip.departureAt), style = TText.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Passes ${formatDistance(trip.distanceFromUserM)} from you", style = TText.caption, maxLines = 2)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(formatNaira(trip.contributionKobo), style = TText.bodyStrong.copy(fontWeight = TType.price.weight))
            Text("${trip.seatsLeft} left", style = TText.caption)
        }
    }
}

@Composable
private fun NearbySkeleton() {
    Row(
        Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.panel))
            .heightIn(min = TSize.rowMinHeight).padding(horizontal = TSpace.sm, vertical = TSpace.xs).testTag("nearby_skeleton"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        SkeletonBlock(Modifier.width(TSize.rowArtWidth).height(TSize.rowArtHeight))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            SkeletonBlock(Modifier.fillMaxWidth(0.8f).height(TSpace.md))
            SkeletonBlock(Modifier.fillMaxWidth(0.5f).height(TSpace.sm))
        }
    }
}

/** A friendly panel for "nothing here" and "turn this on": picture, a line, one button. */
@Composable
fun SoftPanel(
    art: Art,
    title: String,
    message: String,
    action: String? = null,
    onAction: () -> Unit = {},
    floating: Boolean = false,
    background: androidx.compose.ui.graphics.Color = TColor.leafSurface,
    /** A small picture, for lists that share the screen with a map and a keyboard. */
    small: Boolean = false,
) {
    Column(
        Modifier.fillMaxWidth().background(background, RoundedCornerShape(TRadius.panel)).padding(TSpace.screen),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        val drift = if (floating) floatOffset() else 0f
        ArtImage(
            art,
            Modifier.graphicsLayer { translationY = -drift * TMotion.Distance.float.toPx() }
                .height(if (small || art == Art.Pin) TSize.emptyPinHeight else TSize.emptyArtHeight).width(TSize.emptyArtWidth),
        )
        Text(title, style = TText.price, textAlign = TextAlign.Center)
        Text(message, style = TText.body.copy(color = TColor.textMuted), textAlign = TextAlign.Center)
        if (action != null) {
            Box(
                Modifier.padding(top = TSpace.xxs).clip(RoundedCornerShape(TRadius.raised)).background(TColor.background)
                    .clickable(role = Role.Button, onClick = onAction)
                    .heightIn(min = TTouch.primaryButton).padding(horizontal = TSpace.screen),
                contentAlignment = Alignment.Center,
            ) { Text(action, style = TText.bodyStrong.copy(color = TColor.primaryDeep)) }
        }
    }
}

/** 0 to 1 and back, slowly, for artwork that floats. Always 0 with reduced motion. */
@Composable
fun floatOffset(): Float {
    if (LocalReducedMotion.current) return 0f
    val lift by rememberInfiniteTransition(label = "float").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(TMotion.Duration.float, easing = Motion.inOutCubic), RepeatMode.Reverse),
        label = "floatLift",
    )
    return lift
}
