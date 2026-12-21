package ng.transporter.rider

import androidx.compose.ui.semantics.Role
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import ng.transporter.model.PassengerBooking
import ng.transporter.model.formatTripWhen
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.Avatar
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.TType

/** A section title on the home sheet, with an optional link on the right. */
@Composable
fun SectionTitle(text: String, link: String? = null, onLink: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = TText.price, modifier = Modifier.weight(1f).semantics { heading() })
        if (link != null) {
            Box(
                Modifier.clip(RoundedCornerShape(TRadius.pill)).clickable(onClick = onLink)
                    .heightIn(min = TTouch.min).padding(horizontal = TSpace.xs),
                contentAlignment = Alignment.Center,
            ) { Text(link, style = TText.bodyStrong.copy(color = TColor.primary)) }
        }
    }
}

/** The rider's next seat as a paper ticket. Drivers never see this design. */
@Composable
fun NextTripTicket(b: PassengerBooking, onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.panel)).background(TColor.skyTint)
            .clickable(role = Role.Button, onClickLabel = "Open your booking", onClick = onOpen),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = TSpace.md, top = TSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.hair)) {
                Text(formatTripWhen(b.board.at), style = TText.caption)
                Text(
                    routeText(b.board.city.ifBlank { b.board.name }, b.alight.city.ifBlank { b.alight.name }),
                    style = TText.lead.copy(fontWeight = TType.price.weight),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (b.board.name.isNotBlank()) Text("Meet at ${b.board.name}", style = TText.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            ArtImage(Art.place(b.alight.city.ifBlank { b.alight.name }), Modifier.width(TSize.ticketArtWidth).height(TSize.ticketArtHeight))
        }
        Perforation()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = TSpace.md).padding(bottom = TSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
        ) {
            Avatar(b.driver.photo, b.driver.initials, TColor.primary, TColor.onPrimary)
            Column(Modifier.weight(1f)) {
                Text(b.driver.name, style = TText.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (b.driver.vehicle.isNotBlank()) Text(b.driver.vehicle, style = TText.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (b.status == "confirmed") {
                SoftBadge(b.statusLabel, AppIcon.CheckCircle, TColor.leafTint, TColor.leafInk)
            } else {
                SoftBadge(
                    when (b.status) {
                        "approved" -> "Pay now"
                        "pending" -> "Waiting"
                        else -> b.statusLabel
                    },
                    null, TColor.background, TColor.primaryDeep,
                )
            }
        }
    }
}

fun routeText(from: String, to: String): String = listOf(from, to).filter { it.isNotBlank() }.joinToString(" to ")

@Composable
fun Initials(text: String, background: Color, ink: Color, modifier: Modifier = Modifier.size(TSize.avatar)) {
    Box(modifier.background(background, CircleShape), contentAlignment = Alignment.Center) {
        Text(text.ifBlank { "?" }, style = TText.caption.copy(color = ink, fontWeight = TType.price.weight), maxLines = 1)
    }
}

/** A small filled label. The words carry the meaning; the icon and colour only help. */
@Composable
fun SoftBadge(text: String, icon: AppIcon?, background: Color, ink: Color) {
    Row(
        Modifier.background(background, CircleShape).padding(horizontal = TSpace.xs, vertical = TSpace.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.xxs),
    ) {
        if (icon != null) AppIcon(icon, tint = ink, modifier = Modifier.size(TSize.iconSmall))
        Text(text, style = TText.caption.copy(color = ink, fontWeight = TType.bodyStrong.weight), maxLines = 1)
    }
}

/** The tear line: a notch bitten out of each side with dashes between them. */
@Composable
private fun Perforation() {
    Box(
        Modifier.fillMaxWidth().height(TSize.ticketNotch).drawBehind {
            val notch = size.height / 2
            drawCircle(TColor.background, notch, Offset(0f, notch))
            drawCircle(TColor.background, notch, Offset(size.width, notch))
            val dash = TSpace.xs.toPx()
            drawLine(
                TColor.primary.copy(alpha = 0.3f), Offset(notch + dash, notch), Offset(size.width - notch - dash, notch),
                strokeWidth = TSize.outline.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
            )
        },
    )
}
