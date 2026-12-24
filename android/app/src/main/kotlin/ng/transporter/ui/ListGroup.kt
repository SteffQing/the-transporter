package ng.transporter.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize

/** A short label above a [ListGroup]. */
@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = TText.bodyStrong.copy(color = TColor.textMuted),
        modifier = modifier.padding(start = TSpace.xs, top = TSpace.xs).semantics { heading() },
    )
}

/**
 * Rows inside one rounded surface. The thin lines between them are the border
 * colour showing through the gaps, so every row must paint [TColor.surface]
 * itself: use [GroupRow] and [ExpandableRow], which do.
 */
@Composable
fun ListGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.tile)).background(TColor.border),
        verticalArrangement = Arrangement.spacedBy(TSize.hairline),
        content = content,
    )
}

/**
 * One line of a [ListGroup]: icon, title, a short line under it. With [onClick]
 * the whole row is the target and a chevron shows; without it the row is only information.
 */
@Composable
fun GroupRow(
    icon: AppIcon,
    title: String,
    modifier: Modifier = Modifier,
    line: String? = null,
    onClick: (() -> Unit)? = null,
    iconTint: Color = TColor.primary,
    iconBackground: Color = TColor.skyTint,
    titleColor: Color = TColor.text,
) {
    Row(
        modifier.fillMaxWidth().background(TColor.surface)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = TSize.groupIcon + TSpace.lg)
            .padding(horizontal = TSpace.md, vertical = TSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Box(Modifier.size(TSize.groupIcon).background(iconBackground, RoundedCornerShape(TRadius.button)), contentAlignment = Alignment.Center) {
            AppIcon(icon, tint = iconTint, modifier = Modifier.size(TSize.iconMedium))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = TText.bodyStrong.copy(color = titleColor))
            if (line != null) Text(line, style = TText.caption)
        }
        if (onClick != null) AppIcon(AppIcon.ChevronRight, tint = TColor.textMuted, modifier = Modifier.size(TSize.iconMedium))
    }
}

/**
 * A question that opens to its answer when tapped. The answer grows in over
 * `base`; with reduced motion it only fades, and the arrow turns at once.
 */
@Composable
fun ExpandableRow(title: String, modifier: Modifier = Modifier, answer: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val reduced = LocalReducedMotion.current
    val duration = if (reduced) TMotion.Duration.reduced else TMotion.Duration.base
    val turn by animateFloatAsState(
        targetValue = if (open) QUARTER_TURN else 0f,
        animationSpec = tween(durationMillis = duration, easing = Motion.standard),
        label = "expandableRowArrow",
    )
    Column(modifier.fillMaxWidth().background(TColor.surface)) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button) { open = !open }
                .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
                .heightIn(min = TTouch.min)
                .padding(horizontal = TSpace.md, vertical = TSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            Text(title, style = TText.bodyStrong, modifier = Modifier.weight(1f))
            AppIcon(
                AppIcon.ChevronRight, tint = TColor.textMuted,
                modifier = Modifier.size(TSize.iconMedium).graphicsLayer { rotationZ = turn },
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = if (reduced) fadeIn(tween(duration, easing = Motion.standard))
            else expandVertically(tween<IntSize>(duration, easing = Motion.standard)) + fadeIn(tween(duration, easing = Motion.standard)),
            exit = if (reduced) fadeOut(tween(duration, easing = Motion.standard))
            else shrinkVertically(tween<IntSize>(duration, easing = Motion.standard)) + fadeOut(tween(duration, easing = Motion.standard)),
        ) {
            Box(Modifier.padding(start = TSpace.md, end = TSpace.md, bottom = TSpace.md)) { answer() }
        }
    }
}

/** A question with a plain-text answer. */
@Composable
fun FaqRow(question: String, answer: String, modifier: Modifier = Modifier) {
    ExpandableRow(question, modifier) { Text(answer, style = TText.body.copy(color = TColor.textMuted)) }
}

private const val QUARTER_TURN = 90f
