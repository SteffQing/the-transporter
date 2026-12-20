package ng.transporter.rider

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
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
import kotlinx.coroutines.delay
import ng.transporter.model.LatLng
import ng.transporter.model.PlaceResult
import ng.transporter.model.RouteResponse
import ng.transporter.model.formatDistance
import ng.transporter.model.formatDuration
import ng.transporter.ui.AppIcon
import ng.transporter.ui.BackButton
import ng.transporter.ui.CircleIconButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.PrimaryButton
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

// Heights of the bottom pane states, built from tokens so they line up with
// the content that sits in them.
private val ROW_H = TSpace.xl + TSpace.lg // 56dp: one quick place or route input row
private val QUICK_BASE =
    TSpace.sm + TSpace.xs / 2 + TSpace.sm + TTouch.primaryButton + TSpace.sm + ROW_H * 3 + TSpace.md
private val PREVIEW_CARD_H = TSpace.sm * 2 + ROW_H * 2 + 1.dp
private val PREVIEW_BASE =
    TSpace.sm + TSpace.xs / 2 + TSpace.sm + PREVIEW_CARD_H + TSpace.sm + TTouch.primaryButton + TSpace.md
// Route summary under the preview card: duration/distance line plus the two highway stands.
private val ROUTE_INFO_H = TSpace.lg * 3

/**
 * Map screen for picking From/To (docs/design/HomeP.png, Your route.png and
 * the Waze route preview), following DESIGN.md:
 *
 * 1. The map fills the screen. The bottom pane rises from the bottom (`slow`,
 *    standard; reduced motion = snap) carrying the search bar and three quick
 *    places: Current location on top, then up to two pickup locations from the
 *    rider's earlier trips.
 * 2. Tapping the search bar moves the pane to the top as "Your route": close,
 *    the chosen origin row, the focused field (clear + show map), and results
 *    that stream in after 2+ characters with skeleton rows.
 * 3. Picking From switches to "Where to?". Picking To drops the pane back down
 *    to a route preview: From and To inputs over the road route drawn on the
 *    map (GET /v1/routes, both ends snapped to the nearest highway), the
 *    duration/distance and the highway stand points ("Wait on Primary road ·
 *    F119"), and a Confirm Trip button that reports both places back home.
 *    From/To in the preview are tappable to search again.
 */
@Composable
fun LocationSearchScreen(
    onBack: () -> Unit,
    onPicked: (PickedLocations) -> Unit,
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
    var entered by remember { mutableStateOf(reduced) }
    var closing by remember { mutableStateOf(false) }

    // Let the map screen arrive first, then bring the pane up.
    LaunchedEffect(Unit) {
        if (!reduced) {
            delay(TMotion.Duration.fast.toLong())
            entered = true
        }
    }
    // Picking From (search result, recent place or Current location) moves on
    // to "Where to?".
    LaunchedEffect(s.fromPlace) {
        if (s.fromPlace != null && s.toPlace == null) expanded = true
    }
    LaunchedEffect(done) { if (done != null && !closing) closing = true }
    val close: () -> Unit = { if (!closing) closing = true }
    LaunchedEffect(closing) {
        if (!closing) return@LaunchedEffect
        if (!reduced) delay(exitMs.toLong())
        val picked = done
        if (picked != null) onPicked(picked) else onBack()
    }
    BackHandler(enabled = !closing) {
        when {
            s.preview -> {
                vm.editField(LocationField.TO)
                expanded = true
            }
            expanded -> expanded = false
            else -> close()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(TColor.background)) {
        val density = LocalDensity.current
        val navBottom = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
        val errorBlock = if (s.error != null && !s.locating && !s.preview && !expanded) TSpace.xl else 0.dp
        val quickH = QUICK_BASE + errorBlock + navBottom
        val routeInfoBlock = if (s.routeLoading || s.route != null) ROUTE_INFO_H + TSpace.sm else 0.dp
        val previewH = PREVIEW_BASE + routeInfoBlock + navBottom
        val targetY: Dp = when {
            closing || !entered -> maxHeight
            s.preview -> maxHeight - previewH
            expanded -> 0.dp
            else -> maxHeight - quickH
        }
        val paneSpec = tween<Dp>(
            durationMillis = when {
                reduced -> TMotion.Duration.fast
                closing || !entered -> exitMs
                else -> TMotion.Duration.slow
            },
            easing = if (closing) Motion.exit else Motion.standard,
        )
        val animatedY by animateDpAsState(targetValue = targetY, animationSpec = paneSpec, label = "locationPane")
        val y: Dp = if (reduced) targetY else animatedY

        val preview = s.preview
        if (map != null) {
            map(Modifier.fillMaxSize())
        } else {
            // On the preview nothing is drawn while the route loads: the road
            // line and the snapped highway markers appear together once the
            // route has fully loaded (no straight line that self-corrects).
            // Only a failed/unavailable route falls back to a straight line.
            val ready = s.route != null
            val routeFrom = when {
                !preview || s.routeLoading -> null
                ready -> s.route!!.from.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) }
                    ?: s.fromPlace?.let { LatLng(it.lat, it.lng) }
                else -> s.fromPlace?.let { LatLng(it.lat, it.lng) }
            }
            val routeTo = when {
                !preview || s.routeLoading -> null
                ready -> s.route!!.to.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) }
                    ?: s.toPlace?.let { LatLng(it.lat, it.lng) }
                else -> s.toPlace?.let { LatLng(it.lat, it.lng) }
            }
            TransporterMap(
                points = emptyList(),
                driver = if (preview || expanded) null else fix,
                center = if (preview || expanded) null else fix,
                routeOrigin = routeFrom,
                routeDestination = routeTo,
                route = if (preview && ready) s.route!!.geometry.map { LatLng(it.lat, it.lng) } else emptyList(),
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (!(expanded && !preview)) {
            BackButton(
                onClick = {
                    if (preview) {
                        vm.editField(LocationField.TO)
                        expanded = true
                    } else {
                        close()
                    }
                },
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
            when {
                preview -> RoutePreviewPane(
                    from = s.chosenFrom.orEmpty(),
                    to = s.chosenTo.orEmpty(),
                    route = s.route,
                    routeLoading = s.routeLoading,
                    onFrom = {
                        vm.editField(LocationField.FROM)
                        expanded = true
                    },
                    onTo = {
                        vm.editField(LocationField.TO)
                        expanded = true
                    },
                    onSearch = vm::finish,
                )
                expanded -> ExpandedSearch(s, vm, onClose = close, onShowMap = { expanded = false })
                else -> QuickPane(
                    s = s,
                    onOpenSearch = { expanded = true },
                    onCurrentLocation = vm::chooseCurrentLocation,
                    onRecent = vm::choose,
                )
            }
        }
    }
}

/** The raised bottom pane before searching: search bar, Current location, 2 recent pickups. */
@Composable
private fun QuickPane(
    s: LocationSearchState,
    onOpenSearch: () -> Unit,
    onCurrentLocation: () -> Unit,
    onRecent: (PlaceResult) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = TSpace.screen),
    ) {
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
                .clickable(onClick = onOpenSearch)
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
            Text(s.prompt, style = TText.bodyStrong.copy(color = TColor.textMuted))
        }
        Spacer(Modifier.height(TSpace.sm))
        // Once the fix is reverse-geocoded (or a cached place exists) the row
        // shows the rider's actual place; the cache is revalidated in the
        // background whenever a fix arrives.
        val current = s.currentPlace
        QuickRow(
            title = current?.name ?: "Current location",
            subtitle = when {
                current != null -> current.subtitle.ifBlank { "Current location" }
                s.locating -> "Finding your location…"
                else -> "Use where you are now"
            },
            leading = {
                Box(
                    Modifier.size(TSpace.md).background(TColor.primary.copy(alpha = 0.25f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(TSpace.xs).background(TColor.primary, CircleShape))
                }
            },
            onClick = onCurrentLocation,
        )
        s.recent.forEach { p ->
            QuickRow(
                title = p.name,
                subtitle = p.subtitle,
                leading = { AppIcon(AppIcon.Pin, tint = TColor.text, modifier = Modifier.size(TSpace.lg)) },
                onClick = { onRecent(p) },
            )
        }
        if (s.error != null && !s.locating) {
            Spacer(Modifier.height(TSpace.xs))
            ErrorText(s.error)
        }
    }
}

@Composable
private fun QuickRow(leading: @Composable () -> Unit, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(ROW_H).clickable(onClick = onClick).padding(horizontal = TSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(TSpace.xl), contentAlignment = Alignment.Center) { leading() }
        Spacer(Modifier.width(TSpace.sm))
        Column(Modifier.weight(1f)) {
            Text(title, style = TText.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = TText.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * After To is picked: From/To inputs over the map route, the drive time and
 * the highway stand points where the rider waits / gets off, plus Confirm Trip.
 */
@Composable
private fun RoutePreviewPane(
    from: String,
    to: String,
    route: RouteResponse?,
    routeLoading: Boolean,
    onFrom: () -> Unit,
    onTo: () -> Unit,
    onSearch: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = TSpace.screen),
    ) {
        Box(Modifier.fillMaxWidth().padding(top = TSpace.sm), contentAlignment = Alignment.Center) {
            Box(
                Modifier.width(TSpace.xl + TSpace.xs).height(TSpace.xs / 2)
                    .background(TColor.border, RoundedCornerShape(TRadius.pill)),
            )
        }
        Spacer(Modifier.height(TSpace.sm))
        Row(
            Modifier.fillMaxWidth().height(PREVIEW_CARD_H)
                .background(TColor.surface, RoundedCornerShape(TRadius.card))
                .border(1.dp, TColor.border, RoundedCornerShape(TRadius.card))
                .padding(TSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.width(TSpace.md).fillMaxHeight().padding(vertical = TSpace.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(TSpace.sm).background(TColor.primary, CircleShape))
                Canvas(Modifier.weight(1f).width(TSpace.xs)) {
                    val cx = size.width / 2f
                    drawLine(
                        color = TColor.primary.copy(alpha = 0.35f),
                        start = Offset(cx, 0f),
                        end = Offset(cx, size.height),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 8f), 0f),
                    )
                }
                Box(Modifier.size(TSpace.sm).border(2.dp, TColor.danger, CircleShape))
            }
            Spacer(Modifier.width(TSpace.sm))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(TRadius.button))
                        .clickable(onClick = onFrom).padding(horizontal = TSpace.xs).testTag("preview_from"),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("From", style = TText.caption)
                    Text(from, style = TText.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(TColor.border))
                Column(
                    Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(TRadius.button))
                        .clickable(onClick = onTo).padding(horizontal = TSpace.xs).testTag("preview_to"),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("To", style = TText.caption)
                    Text(to, style = TText.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(TSpace.sm))
        if (routeLoading) {
            Column(
                Modifier.fillMaxWidth().height(ROUTE_INFO_H).testTag("route_skeleton"),
                verticalArrangement = Arrangement.Center,
            ) {
                SkeletonBlock(Modifier.width(TSpace.xl * 4f).height(TSpace.md))
                Spacer(Modifier.height(TSpace.xs))
                SkeletonBlock(Modifier.width(TSpace.xl * 6f).height(TSpace.sm))
            }
        } else if (route != null) {
            val fromStand = route.from.label
            val toStand = route.to.label
            Column(
                Modifier.fillMaxWidth().height(ROUTE_INFO_H).testTag("route_info"),
                verticalArrangement = Arrangement.spacedBy(TSpace.xs / 2, Alignment.CenterVertically),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(AppIcon.Clock, tint = TColor.primary, modifier = Modifier.size(TSpace.md))
                    Spacer(Modifier.width(TSpace.xs))
                    Text(
                        "${formatDuration(route.durationS)} · ${formatDistance(route.distanceM)}",
                        style = TText.bodyStrong,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (fromStand.isNotEmpty()) {
                    Text(
                        "Wait on $fromStand",
                        style = TText.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (toStand.isNotEmpty()) {
                    Text(
                        "Get off on $toStand",
                        style = TText.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(TSpace.sm))
        PrimaryButton("Confirm Trip", onSearch, icon = AppIcon.Check)
    }
}

/** "Your route": close, title, origin row, focused search field and streamed results. */
@Composable
private fun ExpandedSearch(
    s: LocationSearchState,
    vm: LocationSearchViewModel,
    onClose: () -> Unit,
    onShowMap: () -> Unit,
) {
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
                        key = { _, p -> "${p.name}|${p.area}|${p.state}|${p.kind}|${p.lat}|${p.lng}" },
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
