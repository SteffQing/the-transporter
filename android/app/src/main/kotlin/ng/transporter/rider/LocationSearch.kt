package ng.transporter.rider

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ng.transporter.model.PickupPoint
import ng.transporter.ui.AppIcon
import ng.transporter.ui.ErrorText
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.TType

/**
 * Bolt-style location search (docs/design/HomeP.png): a grey search pill with a
 * magnifier disc, then a plain list of places — pin icon, name, "area, city",
 * hairline dividers. Typing also offers a free-text city row so a route whose
 * city has no seeded pickup point can still be searched.
 */
@Composable
fun LocationSearch(
    picker: PickerState,
    places: List<PickupPoint>,
    loading: Boolean,
    error: String?,
    onQuery: (String) -> Unit,
    onPick: (label: String, pointId: Long?) -> Unit,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val freeText = picker.freeText
    val matches = remember(places, picker.query) { pickerMatches(places, picker.query) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(
        Modifier.fillMaxSize().background(TColor.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = TSpace.screen),
    ) {
        Box(Modifier.fillMaxWidth().padding(top = TSpace.sm)) {
            Box(
                Modifier.align(Alignment.Center).width(TSpace.xl + TSpace.xs).height(TSpace.xs / 2)
                    .background(TColor.border, RoundedCornerShape(TRadius.pill)),
            )
            Text(
                "Cancel",
                style = TText.bodyStrong.copy(color = TColor.primary),
                modifier = Modifier.align(Alignment.CenterEnd)
                    .clip(RoundedCornerShape(TRadius.pill))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = TSpace.xs, vertical = TSpace.xs),
            )
        }
        Spacer(Modifier.height(TSpace.md))
        Row(
            Modifier.fillMaxWidth().height(TTouch.primaryButton)
                .background(TColor.surface, RoundedCornerShape(TRadius.card))
                .padding(horizontal = TSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(TTouch.min).background(TColor.background, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(AppIcon.Search, tint = TColor.text, modifier = Modifier.size(TSpace.lg))
            }
            Spacer(Modifier.width(TSpace.sm))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (picker.query.isEmpty()) {
                    Text(picker.prompt, style = TText.bodyStrong.copy(color = TColor.textMuted))
                }
                BasicTextField(
                    value = picker.query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = TText.bodyStrong,
                    cursorBrush = SolidColor(TColor.primary),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("location_search_input"),
                )
            }
        }
        Spacer(Modifier.height(TSpace.md))

        when {
            loading -> Column(
                Modifier.fillMaxWidth().padding(top = TSpace.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(TSpace.sm),
            ) {
                CircularProgressIndicator(color = TColor.primary)
                Text("Finding pickup points…", style = TText.caption)
            }
            error != null -> Column(
                Modifier.fillMaxWidth().padding(top = TSpace.md),
                verticalArrangement = Arrangement.spacedBy(TSpace.sm),
            ) {
                ErrorText(error)
                SecondaryButton("Try again", onRetry)
            }
            else -> LazyColumn(Modifier.fillMaxSize().testTag("location_search_list")) {
                if (freeText.isNotEmpty()) {
                    item(key = "free") {
                        PlaceRow(
                            icon = AppIcon.Search,
                            title = "Use \"$freeText\"",
                            subtitle = if (picker.field == LocationField.TO) "Search trips to this city" else "Search trips from this city",
                            showDivider = matches.isNotEmpty(),
                            onClick = { onPick(freeText, null) },
                        )
                    }
                }
                itemsIndexed(matches, key = { _, p -> p.id }) { i, p ->
                    PlaceRow(
                        icon = AppIcon.Pin,
                        title = p.name,
                        subtitle = listOf(p.area, p.city).filter { it.isNotBlank() }.joinToString(", "),
                        showDivider = i < matches.lastIndex,
                        onClick = { onPick(p.name, p.id) },
                    )
                }
                if (matches.isEmpty() && freeText.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            "No pickup points yet. Type a city to search.",
                            style = TText.body.copy(color = TColor.textMuted),
                            modifier = Modifier.padding(top = TSpace.md),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceRow(
    icon: AppIcon,
    title: String,
    subtitle: String,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = TSpace.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TSpace.md),
        ) {
            AppIcon(icon, tint = TColor.text, modifier = Modifier.size(TSpace.lg))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = TText.lead.copy(fontWeight = TType.bodyStrong.weight),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = TText.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (showDivider) {
            Box(
                Modifier.fillMaxWidth().padding(start = TSpace.lg + TSpace.md)
                    .height(1.dp).background(TColor.border),
            )
        }
    }
}
