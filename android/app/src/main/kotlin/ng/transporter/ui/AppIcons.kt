package ng.transporter.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale

/** Small stroke icons drawn in a 24x24 grid (no icon-pack dependency). */
enum class AppIcon {
    Home, Trips, Profile, Search, Calendar, Seats, Swap, ChevronDown, ChevronLeft, ChevronRight,
    Bell, Car, Clock, Pin, SteeringWheel, Plus, Minus, Close, Check,
}

@Composable
fun AppIcon(icon: AppIcon, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 24f
        scale(scaleX = u, scaleY = u, pivot = Offset.Zero) {
            val stroke = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun path(build: Path.() -> Unit) = drawPath(Path().apply(build), tint, style = stroke)
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
                drawLine(tint, Offset(x1, y1), Offset(x2, y2), strokeWidth = 2f, cap = StrokeCap.Round)
            fun circle(cx: Float, cy: Float, r: Float, fill: Boolean = false) {
                if (fill) drawCircle(tint, r, Offset(cx, cy))
                else drawCircle(tint, r, Offset(cx, cy), style = stroke)
            }
            when (icon) {
                AppIcon.Home -> {
                    path { moveTo(3f, 11f); lineTo(12f, 3f); lineTo(21f, 11f) }
                    path { moveTo(5f, 10f); lineTo(5f, 21f); lineTo(19f, 21f); lineTo(19f, 10f) }
                }
                AppIcon.Trips -> {
                    path {
                        moveTo(7f, 5f); lineTo(17f, 5f)
                        quadraticTo(20f, 5f, 20f, 8f); lineTo(20f, 16f)
                        quadraticTo(20f, 19f, 17f, 19f); lineTo(7f, 19f)
                        quadraticTo(4f, 19f, 4f, 16f); lineTo(4f, 8f)
                        quadraticTo(4f, 5f, 7f, 5f); close()
                    }
                    line(8f, 10f, 16f, 10f)
                    line(8f, 14f, 13f, 14f)
                }
                AppIcon.Profile -> {
                    circle(12f, 8f, 4f)
                    path { moveTo(4f, 21f); quadraticTo(4f, 15.5f, 12f, 15.5f); quadraticTo(20f, 15.5f, 20f, 21f) }
                }
                AppIcon.Search -> {
                    circle(11f, 11f, 7f)
                    line(16.5f, 16.5f, 21f, 21f)
                }
                AppIcon.Calendar -> {
                    path {
                        moveTo(6f, 5f); lineTo(18f, 5f)
                        quadraticTo(20f, 5f, 20f, 7f); lineTo(20f, 18f)
                        quadraticTo(20f, 20f, 18f, 20f); lineTo(6f, 20f)
                        quadraticTo(4f, 20f, 4f, 18f); lineTo(4f, 7f)
                        quadraticTo(4f, 5f, 6f, 5f); close()
                    }
                    line(4f, 10f, 20f, 10f)
                    line(8f, 3f, 8f, 7f)
                    line(16f, 3f, 16f, 7f)
                }
                AppIcon.Seats -> {
                    circle(12f, 8f, 4f)
                    path { moveTo(4f, 21f); quadraticTo(4f, 15.5f, 12f, 15.5f); quadraticTo(20f, 15.5f, 20f, 21f) }
                }
                AppIcon.Swap -> {
                    line(8f, 4f, 8f, 20f); path { moveTo(4.5f, 16.5f); lineTo(8f, 20f); lineTo(11.5f, 16.5f) }
                    line(16f, 20f, 16f, 4f); path { moveTo(12.5f, 7.5f); lineTo(16f, 4f); lineTo(19.5f, 7.5f) }
                }
                AppIcon.ChevronDown -> path { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }
                AppIcon.ChevronLeft -> path { moveTo(15f, 6f); lineTo(9f, 12f); lineTo(15f, 18f) }
                AppIcon.ChevronRight -> path { moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f) }
                AppIcon.SteeringWheel -> {
                    circle(12f, 12f, 9f)
                    circle(12f, 12f, 2.5f)
                    line(9.59f, 12.65f, 3.31f, 14.33f)
                    line(14.41f, 12.65f, 20.69f, 14.33f)
                    line(12f, 14.5f, 12f, 21f)
                }
                AppIcon.Plus -> {
                    line(12f, 5f, 12f, 19f)
                    line(5f, 12f, 19f, 12f)
                }
                AppIcon.Minus -> line(5f, 12f, 19f, 12f)
                AppIcon.Close -> {
                    line(6f, 6f, 18f, 18f)
                    line(18f, 6f, 6f, 18f)
                }
                AppIcon.Check -> path { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7.5f) }
                AppIcon.Bell -> {
                    path {
                        moveTo(6f, 10f); quadraticTo(6f, 4f, 12f, 4f); quadraticTo(18f, 4f, 18f, 10f)
                        lineTo(18f, 14f); lineTo(20f, 17f); lineTo(4f, 17f); lineTo(6f, 14f); close()
                    }
                    path { moveTo(10f, 20f); quadraticTo(12f, 22f, 14f, 20f) }
                }
                AppIcon.Car -> {
                    path { moveTo(5f, 11f); lineTo(6.5f, 6.5f); quadraticTo(7f, 5f, 8.4f, 5f); lineTo(15.6f, 5f); quadraticTo(17f, 5f, 17.5f, 6.5f); lineTo(19f, 11f) }
                    path { moveTo(5f, 11f); lineTo(19f, 11f); quadraticTo(21f, 11f, 21f, 13f); lineTo(21f, 16f); lineTo(3f, 16f); lineTo(3f, 13f); quadraticTo(3f, 11f, 5f, 11f); close() }
                    circle(7f, 17.5f, 1.6f)
                    circle(17f, 17.5f, 1.6f)
                }
                AppIcon.Clock -> {
                    circle(12f, 12f, 9f)
                    path { moveTo(12f, 7f); lineTo(12f, 12f); lineTo(15f, 14f) }
                }
                AppIcon.Pin -> {
                    path {
                        moveTo(12f, 21f); quadraticTo(19f, 15.5f, 19f, 10f)
                        quadraticTo(19f, 3f, 12f, 3f); quadraticTo(5f, 3f, 5f, 10f)
                        quadraticTo(5f, 15.5f, 12f, 21f); close()
                    }
                    circle(12f, 10f, 2.5f)
                }
            }
        }
    }
}
