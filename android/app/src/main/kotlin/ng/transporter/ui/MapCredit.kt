package ng.transporter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** OpenStreetMap's licence asks for this credit wherever its map data is shown. */
const val MAP_CREDIT = "© OpenStreetMap contributors"

/**
 * The map credit, folded into a small ⓘ that shows the words when tapped
 * (and hides them on a second tap). The credit stays one tap away, as the
 * licence allows on small screens.
 */
@Composable
fun MapCredit(modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier.clip(RoundedCornerShape(TRadius.pill))
            .background(TColor.background.copy(alpha = 0.72f))
            .clickable(role = Role.Button, onClickLabel = if (open) "Hide map credit" else "Show map credit") { open = !open }
            .semantics { contentDescription = if (open) MAP_CREDIT else "Map credit" }
            .padding(TSpace.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.xxs),
    ) {
        AppIcon(AppIcon.Info, tint = TColor.textMuted, modifier = Modifier.size(TSize.iconSmall))
        if (open) Text(MAP_CREDIT, style = TText.caption, modifier = Modifier.padding(end = TSpace.xxs))
    }
}
