package ng.transporter.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path

/** The mark on its white disc, the same size as in the system splash (res/drawable/ic_splash.xml). */
@Composable
fun LogoDisc(modifier: Modifier = Modifier) {
    Box(modifier.size(TSize.logo).background(TColor.onPrimary, CircleShape), contentAlignment = Alignment.Center) {
        TransporterMark(Modifier.fillMaxSize(LOGO_FILL))
    }
}

private const val LOGO_FILL = 0.54f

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
