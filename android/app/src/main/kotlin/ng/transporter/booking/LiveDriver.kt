package ng.transporter.booking

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import ng.transporter.model.FixState
import ng.transporter.model.LatLng
import ng.transporter.model.PassengerBooking
import ng.transporter.model.fixState
import ng.transporter.model.fixWords
import ng.transporter.ui.FixLine
import ng.transporter.ui.MapLook
import ng.transporter.ui.MapScene
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/**
 * Where the driver is while the passenger's trip is on. A fresh position is a live pin;
 * an old one is faint, with words saying since when nothing came; with no position at
 * all there is no pin, only the meeting point and words saying so.
 */
@Composable
internal fun LiveDriver(s: BookingState, b: PassengerBooking, nowMs: Long, map: @Composable (MapScene, Modifier) -> Unit) {
    val fix = s.driverFix
    val state = fixState(fix, nowMs, s.connected)
    val driver = b.driver.name.substringBefore(' ').ifBlank { "your driver" }
    val meet = b.board.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) }
    val shape = RoundedCornerShape(TRadius.tile)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
        Text("Where $driver is", style = TText.bodyStrong, modifier = Modifier.semantics { heading() })
        Box(Modifier.fillMaxWidth().height(TSize.liveMapHeight).clip(shape).background(TColor.mapGround)) {
            map(
                MapScene(
                    pickup = meet,
                    driver = fix?.position,
                    center = fix?.position ?: meet,
                    look = MapLook(living = true, driverDimmed = state != FixState.LIVE),
                ),
                Modifier.fillMaxSize(),
            )
            if (fix == null) {
                Text(
                    "No location yet",
                    style = TText.bodyStrong,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center)
                        .background(TColor.background, RoundedCornerShape(TRadius.panel))
                        .padding(horizontal = TSpace.md, vertical = TSpace.xs),
                )
            }
        }
        FixLine(state, fixWords(fix, nowMs, none = "We can't see $driver's car yet. It shows here once their phone sends it.", connected = s.connected))
    }
}
