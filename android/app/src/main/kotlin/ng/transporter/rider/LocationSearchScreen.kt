package ng.transporter.rider

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.LatLng
import ng.transporter.model.PlaceResult
import ng.transporter.ui.AppIcon
import ng.transporter.ui.BackButton
import ng.transporter.ui.CircleIconButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.TType
import ng.transporter.ui.TransporterMap
import kotlin.math.roundToInt

private enum class ResultMode { Idle, Loading, Error, Empty, Results }

/**
 * Map screen for picking From/To:
 *
 * 1. The map fills the screen; the pane slides up from the bottom (bottom
 *    sheet motion: `slow`, standard) showing just the handle and the search
 *    bar. Reduced motion = fade `fast`.
 * 2. Tapping the search bar moves the pane smoothly to the top and the full
 *    "Your route" search opens (docs/design/Your route.png): close button,
 *    title, the chosen origin row, the focused search field with clear and
 *    "show map" buttons, and streamed results with skeleton rows.
 * 3. Tapping a From result switches the pane to "Where to?"; tapping the To
 *    result takes you back home. No confirm button.
 */
@Composable
fun LocationSearchScreen(
    onBack: () -> Unit,
    onPicked: (from: String?, to: String) -> Unit,
    vm: LocationSearchViewModel = hiltViewModel(),
    map: (@Composable (Modifier) -> Unit)? = null,
    userLocation: (@Composable () -> LatLng?)? = null,
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val done by vm.done.collectAsStateWithLifecycle()
    val reduced = LocalReducedMotion.current
    val fix = if (userLocation != null) userLocation() else rememberUserLocation()
    LaunchedEffect(fix) { vm.setUserLocation(fix) }

    val exitMs = (TMotion.Duration.slow * 0.7f).roundToInt()
    var expanded by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    // 0 = below the screen, 1 = resting at the bottom, 2 = open at the top.
    val anchor = remember { Animatable(if (reduced) 1f else 0f) }
    var firstExpand by remember { mutableStateOf(true) }

    // 1. Bring the pane up from the bottom after a short hold, so the map
    //    screen arrives first.
    LaunchedEffect(Unit) {
        if (!reduced) {
            anchor.animateTo(
                targetValue = 1f,
                animationSpec = tween(TMotion.Duration.slow, delayMillis = TMotion.Duration.fast, easing = Motion.standard),
            )
        }
    }
    // 2. Tapping the search bar moves the pane smoothly to the top; "Show map"
    //    moves it back to the bottom.
    LaunchedEffect(expanded) {
        if (firstExpand) {
            firstExpand = false
            return@LaunchedEffect
        }
        if (closing) return@LaunchedEffect
        if (reduced) {
            anchor.snapTo(if (expanded) 2f else 1f)
        } else {
            anchor.animateTo(
                targetValue = if (expanded) 2f else 1f,
                animationSpec = tween(TMotion.Duration.slow, easing = Motion.standard),
            )
        }
    }
    // 3. A place was picked for To, or the rider closed the screen: slide the
    //    pane away, then report.
    LaunchedEffect(done) {
        if (done != null && !closing) closing = true
    }
    val close: () -> Unit = { if (!closing) closing = true }
    LaunchedEffect(closing) {
        if (!closing) return@LaunchedEffect
        if (!reduced) {
            anchor.animateTo(targetValue = 0f, animationSpec = tween(exitMs, easing = Motion.exit))
        }
        val picked = done
        if (picked != null) onPicked(picked.from, picked.to) else onBack()
    }
    BackHandler(enabled = !closing) {
        if (expanded) expanded = false else close()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(TColor.background)) {
        val collapsedHeight = TSpace.sm + TSpace.xs / 2 + TSpace.sm + TTouch.primaryButton + TSpace.md
        val collapsedTop = maxHeight - collapsedHeight
        val a = anchor.value
        val y: Dp = if (reduced) {
            if (expanded) 0.dp else collapsedTop
        } else when {
            a <= 1f -> collapsedTop + (maxHeight - collapsedTop) * (1f - a)
            else -> collapsedTop * (2f - a)
        }

        if (map != null) {
            map(Modifier.fillMaxSize())
        } else {
            TransporterMap(
                points = emptyList(),
                driver = fix,
                center = fix,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (!expanded) {
            BackButton(
                onClick = close,
                modifier = Modifier.align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(TSpace.md),
            )
        }
        Box(
            Modifier.fillMaxWidth().height(maxHeight)
                .offset { IntOffset(0, y.roundToPx()) }
                .clip(RoundedCornerShape(topStart = TSpace.lg, topEnd = TSpace.lg))
                .background(TColor.background),
        ) {
            if (expanded) {
                ExpandedSearch(s, vm, onClose = close, onShowMap = { expanded = false })
            } else {
                CollapsedSearchBar(prompt = s.prompt, onOpen = { expanded = true })
            }
        }
    }
}

@Composable
private fun CollapsedSearchBar(prompt: String, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = TSpace.screen)) {
        Box(Modifier.fillMaxWidth().padding(top = TSpace.sm), contentAlignment = Alignment.Center) {
            Box(
                Modifier.width(TSpace.xl + TSpace.xs).height(TSpace.xs / 2)
                    .background(TColor.border, RoundedCornerShape(TRadius.pill)),
            )
        }
        Spacer(Modifier.height(TSpace.sm))
        Row(
            Modifier.fillMaxWidth().height(TTouch.primaryButton)
                .clip(RoundedCornerShape(TRadius.card))
                .background(TColor.surface)
                .clickable(onClick = onOpen)
                .padding(horizontal = TSpace.sm)
                .testTag("location_search_open"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(TTouch.min).background(TColor.background, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(AppIcon.Search, tint = TColor.text, modifier = Modifier.size(TSpace.lg))
            }
            Spacer(Modifier.width(TSpace.sm))
            Text(prompt, style = TText.bodyStrong.copy(color = TColor.textMuted))
        }
    }
}

@Composable
private fun ExpandedSearch(s: LocationSearchState, vm: LocationSearchViewModel, onClose: () -> Unit, onShowMap: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val mode = when {
        s.loading -> ResultMode.Loading
        s.error != null -> ResultMode.Error
        s.searched && s.results.isEmpty() -> ResultMode.Empty
        s.results.isNotEmpty() -> ResultMode.Results
        else -> ResultMode.Idle
    }
    val spec = tween<Float>(
        durationMillis = if (reduced) TMotion.Duration.fast else TMotion.Duration.base,
        easing = Motion.standard,
    )

    Column(
        Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = TSpace.screen),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = TSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            CircleIconButton(AppIcon.Close, "Close", onClick = onClose)
            Text(
                "Your route",
                style = TText.lead.copy(fontWeight = TType.bodyStrong.weight),
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(TTouch.min))
        }
        Spacer(Modifier.height(TSpace.md))
        s.chosenFrom?.let { origin ->
            Row(
                Modifier.fillMaxWidth()
                    .background(TColor.surface, RoundedCornerShape(TRadius.card))
                    .padding(TSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(TSpace.lg).background(TColor.primary.copy(alpha = 0.25f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(TSpace.sm).background(TColor.primary, CircleShape))
                }
                Spacer(Modifier.width(TSpace.sm))
                Text(origin, style = TText.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(TSpace.sm))
        }
        Row(
            Modifier.fillMaxWidth().height(TTouch.primaryButton)
                .background(TColor.surface, RoundedCornerShape(TRadius.card))
                .border(2.dp, TColor.primary, RoundedCornerShape(TRadius.card))
                .padding(start = TSpace.sm, end = TSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(AppIcon.Search, tint = TColor.text, modifier = Modifier.size(TSpace.lg))
            Spacer(Modifier.width(TSpace.xs))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (s.query.isEmpty()) {
                    Text(s.prompt, style = TText.bodyStrong.copy(color = TColor.textMuted))
                }
                BasicTextField(
                    value = s.query,
                    onValueChange = vm::onQueryChange,
                    singleLine = true,
                    textStyle = TText.bodyStrong,
                    cursorBrush = SolidColor(TColor.primary),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("location_search_input"),
                )
            }
            if (s.query.isNotEmpty()) {
                Box(
                    Modifier.size(TTouch.min).clip(CircleShape).clickable(onClick = vm::clearQuery)
                        .semantics { contentDescription = "Clear search" },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(AppIcon.Close, tint = TColor.textMuted, modifier = Modifier.size(TSpace.md))
                }
            }
            Box(
                Modifier.size(TTouch.min).clip(RoundedCornerShape(TRadius.button)).clickable(onClick = onShowMap)
                    .semantics { contentDescription = "Show map" },
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(AppIcon.Pin, tint = TColor.primary, modifier = Modifier.size(TSpace.lg))
            }
        }
        Spacer(Modifier.height(TSpace.md))
        AnimatedContent(
            targetState = mode,
            transitionSpec = { fadeIn(spec) togetherWith fadeOut(spec) },
            label = "locationResults",
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { m ->
            when (m) {
                ResultMode.Idle -> Box(Modifier.fillMaxSize())
                ResultMode.Loading -> Column(verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                    repeat(4) { SkeletonPlaceRow() }
                }
                ResultMode.Error -> Column(verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                    ErrorText(s.error)
                    SecondaryButton("Try again", vm::retry)
                }
                ResultMode.Empty -> Text(
                    "No places found for \"${s.trimmed}\".",
                    style = TText.body.copy(color = TColor.textMuted),
                    modifier = Modifier.padding(top = TSpace.sm),
                )
                ResultMode.Results -> LazyColumn(Modifier.fillMaxSize().testTag("location_search_list")) {
                    itemsIndexed(
                        s.results,
                        key = { _, p -> "${p.name}|${p.area}|${p.state}|${p.lat}|${p.lng}" },
                    ) { i, p ->
                        PlaceRow(p, showDivider = i < s.results.lastIndex, onClick = { vm.choose(p) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SkeletonPlaceRow() {
    Row(
        Modifier.fillMaxWidth().testTag("place_skeleton").padding(vertical = TSpace.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.md),
    ) {
        SkeletonBlock(Modifier.size(TSpace.lg), CircleShape)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            SkeletonBlock(Modifier.fillMaxWidth(0.55f).height(TSpace.md))
            SkeletonBlock(Modifier.fillMaxWidth(0.35f).height(TSpace.sm))
        }
    }
}

@Composable
private fun PlaceRow(p: PlaceResult, showDivider: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.button)).clickable(onClick = onClick).padding(vertical = TSpace.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TSpace.md),
        ) {
            AppIcon(AppIcon.Pin, tint = TColor.text, modifier = Modifier.size(TSpace.lg))
            Column(Modifier.weight(1f)) {
                Text(
                    p.name,
                    style = TText.lead.copy(fontWeight = TType.bodyStrong.weight),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = p.subtitle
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
