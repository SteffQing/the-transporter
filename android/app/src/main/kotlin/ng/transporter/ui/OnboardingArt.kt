package ng.transporter.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI

// Hand-built vector art for the onboarding screens, taken from the design
// exports. Every colour comes from Tokens.kt (design core).

/** The road-in-a-circle brand mark. */
@Composable
fun TransporterMark(
    modifier: Modifier = Modifier,
    mark: Color = TColor.primary,
    cutout: Color = TColor.onPrimary,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = mark,
            topLeft = Offset(w * 0.12f, h * 0.12f),
            size = Size(w * 0.76f, h * 0.11f),
            cornerRadius = CornerRadius(h * 0.055f),
        )
        val road = Path().apply {
            moveTo(w * 0.30f, h * 0.30f)
            lineTo(w * 0.70f, h * 0.30f)
            lineTo(w * 0.93f, h * 0.90f)
            lineTo(w * 0.07f, h * 0.90f)
            close()
        }
        drawPath(road, mark)
        val dashW = w * 0.09f
        for (y in listOf(0.40f, 0.56f, 0.73f)) {
            drawRoundRect(
                color = cutout,
                topLeft = Offset(w * 0.5f - dashW / 2f, h * y),
                size = Size(dashW, h * 0.11f),
                cornerRadius = CornerRadius(dashW / 2f),
            )
        }
    }
}

/**
 * Gradient check circle used on the Done screens. The checkmark draws over
 * `deliberate` (520ms) with `emphasized` (DESIGN.md §3.6); with reduced motion
 * it is drawn immediately.
 */
@Composable
fun CheckCircleArt(modifier: Modifier = Modifier, diameter: Dp = 88.dp) {
    val reduced = LocalReducedMotion.current
    val draw = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) {
        if (reduced) draw.snapTo(1f)
        else draw.animateTo(1f, tween(durationMillis = TMotion.Duration.deliberate, easing = Motion.emphasized))
    }
    Box(
        modifier.size(diameter).background(TColor.primaryTint, CircleShape).padding(10.dp)
            .background(gradientBrush(TGradient.glow), CircleShape)
            .semantics { contentDescription = "Done" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(diameter * 0.42f)) {
            val path = Path().apply {
                moveTo(size.width * 0.05f, size.height * 0.55f)
                lineTo(size.width * 0.40f, size.height * 0.88f)
                lineTo(size.width * 0.95f, size.height * 0.15f)
            }
            if (draw.value > 0f) {
                val measure = PathMeasure()
                measure.setPath(path, false)
                val drawn = Path()
                measure.getSegment(0f, measure.length * draw.value, drawn, true)
                drawPath(
                    drawn, TColor.onPrimary,
                    style = Stroke(width = size.width * 0.14f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}

/** Map-grid illustration for intro slide 1. */
@Composable
fun IntroMapArt(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cols = listOf(0.02f to 0.30f, 0.34f to 0.62f, 0.66f to 0.98f)
        val rows = listOf(0.04f to 0.24f, 0.29f to 0.48f, 0.53f to 0.72f, 0.77f to 0.96f)
        cols.forEachIndexed { ci, (x0, x1) ->
            rows.forEachIndexed { ri, (y0, y1) ->
                if (!(ci == 1 && (ri == 1 || ri == 2))) {
                    drawRoundRect(
                        color = TColor.primaryTint,
                        topLeft = Offset(x0 * w, y0 * h),
                        size = Size((x1 - x0) * w, (y1 - y0) * h),
                        cornerRadius = CornerRadius(w * 0.03f),
                    )
                }
            }
        }
        val route = Path().apply {
            moveTo(w * 0.10f, h * 0.88f)
            cubicTo(w * 0.30f, h * 0.86f, w * 0.28f, h * 0.62f, w * 0.44f, h * 0.60f)
            cubicTo(w * 0.60f, h * 0.58f, w * 0.56f, h * 0.40f, w * 0.74f, h * 0.38f)
            cubicTo(w * 0.88f, h * 0.36f, w * 0.86f, h * 0.20f, w * 0.90f, h * 0.12f)
        }
        drawPath(route, TColor.primary, style = Stroke(width = w * 0.012f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        listOf(Offset(w * 0.10f, h * 0.88f), Offset(w * 0.90f, h * 0.12f)).forEach { p ->
            drawCircle(TColor.onPrimary, radius = w * 0.045f, center = p)
            drawCircle(TColor.primary, radius = w * 0.045f, center = p, style = Stroke(width = w * 0.010f))
            drawCircle(TColor.primary, radius = w * 0.014f, center = p)
        }
        val car = Offset(w * 0.42f, h * 0.62f)
        drawCircle(TColor.primary, radius = w * 0.06f, center = car)
        drawRoundRect(
            color = TColor.onPrimary,
            topLeft = Offset(car.x - w * 0.03f, car.y - w * 0.012f),
            size = Size(w * 0.06f, w * 0.026f),
            cornerRadius = CornerRadius(w * 0.008f),
        )
        listOf(Offset(w * 0.60f, h * 0.40f), Offset(w * 0.80f, h * 0.34f)).forEach { c ->
            drawCircle(TColor.onPrimary, radius = w * 0.05f, center = c)
            drawCircle(TColor.primary, radius = w * 0.05f, center = c, style = Stroke(width = w * 0.008f))
            drawCircle(TColor.primary, radius = w * 0.016f, center = Offset(c.x, c.y - w * 0.008f))
        }
    }
}

/** Pin (ride) or steering wheel (drive) icon in the role-choice rows. */
@Composable
fun RoleIcon(driving: Boolean, modifier: Modifier = Modifier) {
    val circle = if (driving) {
        Modifier.size(52.dp).background(TColor.surface, CircleShape)
    } else {
        Modifier.size(52.dp).background(gradientBrush(TGradient.glow), CircleShape)
    }
    Box(
        circle,
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(26.dp)) {
            val w = size.width
            val h = size.height
            val c = Offset(w / 2f, h / 2f)
            if (driving) {
                drawCircle(TColor.text, radius = w * 0.42f, center = c, style = Stroke(width = w * 0.08f))
                drawCircle(TColor.text, radius = w * 0.10f, center = c)
                for (angle in listOf(90.0, 210.0, 330.0)) {
                    val r = angle * PI / 180.0
                    drawLine(
                        TColor.text, start = c,
                        end = Offset(c.x + (w * 0.32f * cos(r)).toFloat(), c.y + (w * 0.32f * sin(r)).toFloat()),
                        strokeWidth = w * 0.08f, cap = StrokeCap.Round,
                    )
                }
            } else {
                val head = Offset(c.x, c.y - h * 0.14f)
                drawCircle(TColor.onPrimary, radius = w * 0.30f, center = head)
                val tip = Path().apply {
                    moveTo(c.x - w * 0.26f, c.y + h * 0.02f)
                    lineTo(c.x, c.y + h * 0.42f)
                    lineTo(c.x + w * 0.26f, c.y + h * 0.02f)
                    close()
                }
                drawPath(tip, TColor.onPrimary)
                drawCircle(TColor.primary, radius = w * 0.11f, center = head)
            }
        }
    }
}

/** Slide 3: the three trust highlights as cards. */
@Composable
fun TrustCardsArt(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        TrustCard("Verified ID", "Drivers confirm their NIN with a selfie", Tone.Success, "Verified") { IconCheck(it) }
        TrustCard("Share your trip live", "Loved ones can follow along", null, null) { IconShare(it) }
        TrustCard("Rated after every trip", "Drivers and riders rate each other", Tone.Primary, "4.9") { IconStar(it) }
    }
}

@Composable
private fun TrustCard(
    title: String,
    subtitle: String,
    badgeTone: Tone?,
    badge: String?,
    icon: @Composable (Modifier) -> Unit,
) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Box(
                Modifier.size(44.dp).background(TColor.primaryTint, CircleShape),
                contentAlignment = Alignment.Center,
            ) { icon(Modifier.size(22.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                    Text(title, style = TText.bodyStrong)
                    if (badge != null && badgeTone != null) Badge(badge, badgeTone)
                }
                Text(subtitle, style = TText.caption)
            }
        }
    }
}

@Composable
private fun IconCheck(modifier: Modifier) {
    Canvas(modifier) {
        drawCircle(TColor.success, radius = size.minDimension * 0.45f)
        val path = Path().apply {
            moveTo(size.width * 0.28f, size.height * 0.52f)
            lineTo(size.width * 0.44f, size.height * 0.68f)
            lineTo(size.width * 0.74f, size.height * 0.34f)
        }
        drawPath(path, TColor.onPrimary, style = Stroke(width = size.width * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun IconShare(modifier: Modifier) {
    Canvas(modifier) {
        val a = Offset(size.width * 0.25f, size.height * 0.5f)
        val b = Offset(size.width * 0.75f, size.height * 0.22f)
        val c = Offset(size.width * 0.75f, size.height * 0.78f)
        drawLine(TColor.primary, a, b, strokeWidth = size.width * 0.08f, cap = StrokeCap.Round)
        drawLine(TColor.primary, a, c, strokeWidth = size.width * 0.08f, cap = StrokeCap.Round)
        listOf(a, b, c).forEach { drawCircle(TColor.primary, radius = size.width * 0.13f, center = it) }
    }
}

@Composable
private fun IconStar(modifier: Modifier) {
    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outer = size.minDimension * 0.48f
        val inner = outer * 0.45f
        val path = Path()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outer else inner
            val angle = (-90.0 + i * 36.0) * PI / 180.0
            val x = cx + (r * cos(angle)).toFloat()
            val y = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, TColor.primary)
    }
}

/** Gradient ID card used on the driver ID-check screen. */
@Composable
fun IdCardArt(modifier: Modifier = Modifier) {
    Box(
        modifier.size(96.dp).background(TColor.primaryTint, RoundedCornerShape(24.dp))
            .border(1.5.dp, TColor.primary, RoundedCornerShape(24.dp))
            .padding(8.dp)
            .background(gradientBrush(TGradient.glow), RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(40.dp)) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                TColor.onPrimary, topLeft = Offset(w * 0.08f, h * 0.18f),
                size = Size(w * 0.84f, h * 0.64f), cornerRadius = CornerRadius(w * 0.08f),
                style = Stroke(width = w * 0.07f),
            )
            drawCircle(TColor.onPrimary, radius = w * 0.10f, center = Offset(w * 0.34f, h * 0.44f), style = Stroke(width = w * 0.06f))
            drawLine(TColor.onPrimary, Offset(w * 0.55f, h * 0.42f), Offset(w * 0.78f, h * 0.42f), strokeWidth = w * 0.06f, cap = StrokeCap.Round)
            drawLine(TColor.onPrimary, Offset(w * 0.55f, h * 0.58f), Offset(w * 0.72f, h * 0.58f), strokeWidth = w * 0.06f, cap = StrokeCap.Round)
        }
    }
}

/** Gradient circle with an envelope for the check-email screen. */
@Composable
fun EnvelopeArt(modifier: Modifier = Modifier, diameter: Dp = 72.dp) {
    Box(
        modifier.size(diameter).background(gradientBrush(TGradient.glow), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(diameter * 0.42f)) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                TColor.onPrimary, topLeft = Offset(w * 0.04f, h * 0.18f),
                size = Size(w * 0.92f, h * 0.64f), cornerRadius = CornerRadius(w * 0.08f),
                style = Stroke(width = w * 0.10f),
            )
            val flap = Path().apply {
                moveTo(w * 0.12f, h * 0.28f)
                lineTo(w * 0.50f, h * 0.58f)
                lineTo(w * 0.88f, h * 0.28f)
            }
            drawPath(flap, TColor.onPrimary, style = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Gradient circle with a key glyph for the passkey offer. */
@Composable
fun PasskeyArt(modifier: Modifier = Modifier, diameter: Dp = 88.dp) {
    Box(
        modifier.size(diameter).background(TColor.primaryTint, CircleShape).padding(10.dp)
            .background(gradientBrush(TGradient.glow), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(diameter * 0.42f)) {
            val w = size.width
            val h = size.height
            drawCircle(TColor.onPrimary, radius = w * 0.24f, center = Offset(w * 0.30f, h * 0.5f), style = Stroke(width = w * 0.12f))
            drawLine(TColor.onPrimary, Offset(w * 0.50f, h * 0.5f), Offset(w * 0.95f, h * 0.5f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
            drawLine(TColor.onPrimary, Offset(w * 0.72f, h * 0.5f), Offset(w * 0.72f, h * 0.72f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
            drawLine(TColor.onPrimary, Offset(w * 0.90f, h * 0.5f), Offset(w * 0.90f, h * 0.68f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
        }
    }
}
