package ng.transporter.account

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.formatRideWhen
import ng.transporter.network.AppNotification
import ng.transporter.push.AskToNotify
import ng.transporter.push.routeFor
import ng.transporter.rider.SoftPanel
import ng.transporter.ui.Art
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/** Everything the app told them, whether or not their phone showed it. */
@Composable
fun NotificationsScreen(onBack: () -> Unit, onOpenRoute: (String) -> Unit, vm: NotificationsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val list = s.list
    AskToNotify()
    ScreenColumn {
        BackButton(onBack)
        Title("Notifications")
        when {
            list == null && s.error != null -> SoftPanel(Art.Quiet, "We couldn't open these", s.error.orEmpty(), "Try again", vm::load)
            list == null -> repeat(3) { SkeletonBlock(Modifier.fillMaxWidth().height(TSize.stepButton), RoundedCornerShape(TRadius.tile)) }
            list.isEmpty() -> SoftPanel(Art.Quiet, "Nothing new", "Seat answers, trip changes and money updates show up here.")
            else -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                if (s.error != null) item(key = "error") { ErrorText(s.error) }
                items(list, key = { it.id }) { n ->
                    val route = routeFor(n.type, n.bookingId, n.tripId)
                    NotificationRow(n, route?.let { { onOpenRoute(it) } })
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(n: AppNotification, onOpen: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.tile)).background(TColor.surface)
            .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier.semantics(mergeDescendants = true) {})
            .padding(TSpace.md),
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Column(Modifier.weight(1f)) {
            Text(n.title, style = TText.bodyStrong)
            Text(n.body, style = TText.body.copy(color = TColor.textMuted))
            Text(formatRideWhen(n.createdAt), style = TText.caption)
        }
        if (!n.read) Box(Modifier.align(Alignment.CenterVertically).size(TSpace.xs).background(TColor.coral, CircleShape).semantics { contentDescription = "New" })
    }
}
