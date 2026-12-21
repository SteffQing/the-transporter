package ng.transporter.booking

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ng.transporter.ui.AppIcon
import ng.transporter.ui.TColor
import ng.transporter.ui.TSize
import ng.transporter.ui.TTouch

/** Five stars. Read only when [onPick] is null. */
@Composable
fun Stars(stars: Int, onPick: ((Int) -> Unit)?, modifier: Modifier = Modifier) {
    val group = if (onPick == null) modifier.semantics(mergeDescendants = true) { contentDescription = starsLabel(stars) } else modifier.selectableGroup()
    Row(group) {
        (1..5).forEach { n ->
            Box(
                Modifier.size(TTouch.min).clip(CircleShape).then(
                    if (onPick == null) Modifier
                    else Modifier.selectable(selected = n == stars, role = Role.RadioButton) { onPick(n) }
                        .semantics { contentDescription = starsLabel(n) },
                ),
                contentAlignment = Alignment.Center,
            ) { AppIcon(AppIcon.Star, tint = if (n <= stars) TColor.sun else TColor.border, modifier = Modifier.size(TSize.avatar)) }
        }
    }
}

private fun starsLabel(n: Int) = if (n == 1) "1 star" else "$n stars"
