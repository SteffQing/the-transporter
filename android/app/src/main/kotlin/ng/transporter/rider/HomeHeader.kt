package ng.transporter.rider

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.min
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.TArt
import ng.transporter.ui.TColor
import ng.transporter.ui.TGradient
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.verticalGradientBrush

/** It is dark by about seven and light again by about six across Nigeria, all year. */
fun isNight(hour: Int): Boolean = hour < 6 || hour >= 19

/** The scene behind the greeting: still artwork under a sky that follows the time of day. */
@Composable
fun HomeHeader(greeting: String, night: Boolean, driverMode: Boolean, onDriverMode: (Boolean) -> Unit, question: String = "Where to today?", canDrive: Boolean = true) {
    val reduced = LocalReducedMotion.current
    val ink = if (night) TColor.onPrimary else TColor.text
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .background(verticalGradientBrush(if (night) TGradient.skyNight else TGradient.skyDay))
            .testTag(if (night) "scene_night" else "scene_day"),
    ) {
        val artHeight = min(maxWidth, TSize.sceneMaxWidth) * TArt.sceneRatio
        Sky(night, Modifier.matchParentSize().windowInsetsPadding(WindowInsets.statusBars))
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(TSize.sceneGrass)
                .background(if (night) TColor.sceneGrassNight else TColor.sceneGrass),
        )
        ArtImage(
            Art.Home,
            Modifier.align(Alignment.BottomCenter).padding(bottom = TSize.sceneBottom).fillMaxWidth().height(artHeight),
            contentScale = ContentScale.Crop,
            colorFilter = if (night) nightFilter else null,
        )
        // The words set the height, so large text pushes the hills down instead of covering them.
        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = TSpace.screen)) {
            Spacer(Modifier.height(TSpace.md))
            // Only for someone who does both. Riders become drivers from Profile.
            if (canDrive) {
                RoleSwitch(driverMode, night, onDriverMode)
                Spacer(Modifier.height(TSpace.sm))
            }
            AnimatedContent(
                targetState = driverMode,
                transitionSpec = {
                    val shift = if (reduced) 0 else 1
                    val spec = if (reduced) TMotion.Duration.fast else TMotion.Duration.base
                    (fadeIn(tween(spec, easing = Motion.standard)) + slideInVertically(tween(spec, easing = Motion.standard)) { shift * it / HEADLINE_SHIFT }) togetherWith
                        fadeOut(tween(spec, easing = Motion.exit)) using SizeTransform(clip = false)
                },
                label = "homeHeadline",
            ) { driving ->
                Column {
                    Text(greeting, style = TText.body.copy(color = ink))
                    Text(if (driving) "Where are you driving?" else question, style = TText.heading.copy(color = ink))
                }
            }
            Spacer(Modifier.height(artHeight * TArt.sceneSolid + TSize.sceneBottom))
        }
    }
}

// The headline moves up by an eighth of its own height, about the 8dp of DESIGN.md's role switch.
private const val HEADLINE_SHIFT = 8

private val nightFilter: ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix().apply {
        setToSaturation(TArt.nightSaturation)
        timesAssign(ColorMatrix().apply { setToScale(TArt.nightBrightness, TArt.nightBrightness, TArt.nightBrightness, 1f) })
    },
)

@Composable
private fun Sky(night: Boolean, modifier: Modifier) {
    Box(modifier) {
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = TSize.skyOrbTop, end = TSize.skyOrbEnd).size(TSize.skyOrb)
                .background(if (night) TColor.sceneMoon else TColor.sceneSun, CircleShape),
        )
        if (night) {
            for ((x, y) in STARS) {
                Box(Modifier.align(biased(x, y)).size(TSize.star).background(TColor.onPrimary, CircleShape))
            }
        } else {
            for ((x, y) in CLOUDS) {
                Box(
                    Modifier.align(biased(x, y)).width(TSize.cloudWidth).height(TSize.cloudHeight)
                        .background(TColor.onPrimary.copy(alpha = 0.75f), CircleShape),
                )
            }
        }
    }
}

private fun biased(x: Float, y: Float) = androidx.compose.ui.BiasAlignment(x, y)

// Where the stars and clouds sit in the sky, from -1 (left, top) to 1 (right, bottom).
private val STARS = listOf(0.05f to -0.86f, 0.42f to -0.62f, 0.92f to -0.4f, -0.94f to -0.24f, 0.55f to -0.28f)
private val CLOUDS = listOf(0.94f to -0.34f, 0.5f to -0.2f)

/** Ride or Drive, always one tap apart. Anyone can look at Drive; publishing checks the driver. */
@Composable
private fun RoleSwitch(driverMode: Boolean, night: Boolean, onDriverMode: (Boolean) -> Unit) {
    val reduced = LocalReducedMotion.current
    val slide by animateFloatAsState(
        targetValue = if (driverMode) 1f else 0f,
        animationSpec = if (reduced) snap() else Motion.playful(),
        label = "roleThumb",
    )
    val half = (TSize.roleSwitchWidth - TSpace.xxs * 2) / 2
    Box(
        Modifier.width(TSize.roleSwitchWidth).heightIn(min = TSize.roleSwitchHeight)
            .background((if (night) TColor.onPrimary else TColor.text).copy(alpha = 0.18f), CircleShape)
            .padding(TSpace.xxs)
            .selectableGroup(),
    ) {
        Box(
            Modifier.matchParentSize().padding(end = half)
                .graphicsLayer { translationX = half.toPx() * slide }
                .shadow(TSize.shadowSmall, CircleShape)
                .background(TColor.background, CircleShape),
        )
        Row(Modifier.fillMaxWidth()) {
            RoleOption("Ride", Art.Suitcase, !driverMode, night, Modifier.weight(1f)) { onDriverMode(false) }
            RoleOption("Drive", Art.Wheel, driverMode, night, Modifier.weight(1f), turn = slide) { onDriverMode(true) }
        }
    }
}

@Composable
private fun RoleOption(
    label: String,
    art: Art,
    selected: Boolean,
    night: Boolean,
    modifier: Modifier,
    turn: Float = 0f,
    onSelect: () -> Unit,
) {
    Row(
        modifier.clip(RoundedCornerShape(TRadius.pill))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = TSize.roleSwitchHeight - TSpace.xxs * 2),
        horizontalArrangement = Arrangement.spacedBy(TSpace.xxs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtImage(art, Modifier.size(TSize.roleSwitchArt).graphicsLayer { rotationZ = turn * 180f })
        Text(label, style = TText.bodyStrong.copy(color = if (night && !selected) TColor.onPrimary else TColor.text), maxLines = 1)
    }
}
