package ng.transporter.rider

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.LatLng
import ng.transporter.model.PlaceResult
import ng.transporter.model.formatDistance
import ng.transporter.model.formatDuration
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.BackButton
import ng.transporter.ui.LivingMap
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.MapLook
import ng.transporter.ui.MapOverlay
import ng.transporter.ui.MapScene
import ng.transporter.ui.Motion
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.TType

/** The map of the search. A slot, so tests never load a real one. */
typealias SearchMap = @Composable (scene: MapScene, modifier: Modifier, onPlace: (Int) -> Unit, onSettled: (LatLng) -> Unit) -> Unit

/**
 * Finding both ends of a journey, for riders and drivers alike. The map stays
 * on top the whole time: first with From and To floating on it, then with a
 * number on every match of what is typed, then under a pin if they'd rather
 * point, and last with the road between both ends. The one button at the end
 * goes back to Home, where the date and seats are picked.
 */
@Composable
fun LocationSearchScreen(
    onBack: () -> Unit,
    onPicked: (PickedRoute) -> Unit,
    vm: LocationSearchViewModel = hiltViewModel(),
    locationAccess: @Composable () -> LocationAccess = { rememberLocationAccess() },
    map: SearchMap = { scene, modifier, onPlace, onSettled -> LivingMap(scene, modifier, onPlace, onSettled) },
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val done by vm.done.collectAsStateWithLifecycle()
    val access = locationAccess()
    LaunchedEffect(access.fix) { vm.setUserLocation(access.fix) }
    LaunchedEffect(done) { done?.let(onPicked) }
    val back: () -> Unit = { if (!vm.back()) onBack() }
    BackHandler(onBack = back)

    BoxWithConstraints(Modifier.fillMaxSize().background(TColor.mapGround)) {
        val density = LocalDensity.current
        var fieldsPx by remember { mutableIntStateOf(0) }
        var cardPx by remember { mutableIntStateOf(0) }
        val fields = with(density) { fieldsPx.toDp() }
        val card = with(density) { cardPx.toDp() }
        val keyboard = with(density) { WindowInsets.ime.getBottom(density).toDp() }
        // With the keyboard up on a small phone the list matters more than the map.
        val typeMap = minOf(TSize.searchMapHeight, (maxHeight - keyboard) / 2).coerceAtLeast(fields + TSize.mapNumber * 1.5f)
        val covered = when (s.step) {
            SearchStep.TYPE -> maxHeight - typeMap - TRadius.sheet
            // The pin stands in the middle of the map, so the map ends where the card begins.
            SearchStep.PIN -> card - TRadius.sheet
            else -> 0.dp
        }.coerceAtLeast(0.dp)
        val mapArea = Modifier.fillMaxSize().padding(bottom = covered)

        map(
            sceneFor(s, access.fix, topInset = fields, bottomInset = if (s.step == SearchStep.START || s.step == SearchStep.ROUTE) card else TRadius.sheet),
            mapArea,
            { i -> if (vm.state.value.step == SearchStep.TYPE) vm.state.value.shown.getOrNull(i)?.let(vm::choose) },
            vm::mapSettled,
        )

        when (s.step) {
            SearchStep.START -> BottomArea({ cardPx = it }) { StartPanel(s, access, vm::choose) }
            SearchStep.TYPE -> Box(
                Modifier.fillMaxSize().padding(top = typeMap)
                    .clip(RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet))
                    .background(TColor.background).imePadding(),
            ) { Matches(s, access, vm) }
            SearchStep.PIN -> {
                Box(mapArea, contentAlignment = Alignment.Center) { ChoosePin(s.field, lifted = s.spot == null && s.spotError == null) }
                BottomArea({ cardPx = it }) { PinPanel(s, vm::useSpot, vm::retrySpot) }
            }
            SearchStep.ROUTE -> BottomArea({ cardPx = it }) { RoutePanel(s, vm::edit, vm::finish) }
        }

        Row(
            Modifier.fillMaxWidth().onSizeChanged { fieldsPx = it.height }
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = TSpace.sm, vertical = TSpace.xs),
            horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
        ) {
            BackButton(back, Modifier.shadow(TSize.shadowSmall, CircleShape))
            if (s.step == SearchStep.START || s.step == SearchStep.TYPE) {
                Column(
                    Modifier.weight(1f).shadow(TSize.shadowLarge, RoundedCornerShape(TRadius.panel))
                        .background(TColor.background, RoundedCornerShape(TRadius.panel)).padding(TSpace.xxs),
                    verticalArrangement = Arrangement.spacedBy(TSpace.xxs),
                ) {
                    LocationField.entries.forEach { field ->
                        if (s.step == SearchStep.TYPE && s.field == field) TypeField(s, vm) else EndRow(field, s.place(field), onClick = { vm.edit(field) })
                    }
                }
            }
        }
    }
}

/** What the map shows at each step. The road waits until it is known, so no straight line flashes first. */
internal fun sceneFor(
    s: LocationSearchState,
    me: LatLng?,
    topInset: Dp,
    bottomInset: Dp,
): MapScene {
    fun PlaceResult?.at() = this?.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) }
    val look = MapLook(living = true, topInset = topInset, bottomInset = bottomInset)
    return when (s.step) {
        SearchStep.START -> MapScene(center = me ?: s.from.at(), overlay = MapOverlay(me = me), look = look)
        SearchStep.TYPE -> MapScene(
            center = me ?: s.from.at(),
            overlay = MapOverlay(me = me, places = s.shown.filter { it.hasCoords }.mapNotNull { it.at() }),
            look = look,
        )
        // No insets: the middle of the map has to be exactly under the pin.
        SearchStep.PIN -> MapScene(center = s.pinStart, look = MapLook(living = true))
        SearchStep.ROUTE -> MapScene(
            route = s.route?.geometry?.map { LatLng(it.lat, it.lng) }.orEmpty(),
            pickup = if (s.routeLoading) null else s.from.at(),
            dropoff = if (s.routeLoading) null else s.to.at(),
            center = s.to.at(),
            look = look,
        )
    }
}

/** Sits on the bottom edge and rises into place once. */
@Composable
private fun BottomArea(onHeight: (Int) -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val reduced = LocalReducedMotion.current
    val rise = remember { Animatable(if (reduced) 0f else 1f) }
    LaunchedEffect(Unit) { rise.animateTo(0f, tween(TMotion.Duration.slow, easing = Motion.emphasized)) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth().onSizeChanged { onHeight(it.height) }
                .graphicsLayer { translationY = rise.value * size.height },
            content = content,
        )
    }
}

@Composable
private fun StartPanel(s: LocationSearchState, access: LocationAccess, onChoose: (PlaceResult) -> Unit) {
    Column(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(TSpace.sm),
        verticalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        if (access.isOff && s.from == null) StartLocationOff(access)
        val recent = s.shown.take(START_RECENTS)
        if (recent.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().shadow(TSize.shadowLarge, RoundedCornerShape(TRadius.panel))
                    .background(TColor.background, RoundedCornerShape(TRadius.panel)).padding(horizontal = TSpace.sm),
            ) { recent.forEachIndexed { i, p -> FoundPlace(p, null, divider = i < recent.lastIndex) { onChoose(p) } } }
        }
    }
}

private const val START_RECENTS = 2

@Composable
private fun StartLocationOff(access: LocationAccess) =
    LocationOffCard(access, "Location is off", "Turn it on to start from where you are.")

/** The matches, numbered like their pins; before typing, recent places and where they are now. */
@Composable
private fun Matches(s: LocationSearchState, access: LocationAccess, vm: LocationSearchViewModel) {
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = TSpace.screen).testTag("place_list"),
    ) {
        item("top") { Box(Modifier.height(TSpace.sm)) }
        s.notice?.let {
            item("notice") {
                Text(it, style = TText.bodyStrong.copy(color = TColor.danger), modifier = Modifier.padding(vertical = TSpace.xs).semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        if (s.tooShort && s.field == LocationField.FROM) {
            item("here") {
                if (access.isOff) StartLocationOff(access) else CurrentRow(s, enabled = access.fix != null, onClick = vm::chooseCurrentLocation)
            }
        }
        when {
            s.loading -> items(SKELETON_ROWS) { PlaceSkeleton() }
            s.error != null -> item("error") { SoftPanel(Art.Quiet, "We couldn't search", s.error, "Try again", vm::retry, small = true) }
            s.searched && s.results.isEmpty() -> item("none") {
                SoftPanel(
                    Art.Quiet, "No place called \"${s.trimmed}\"", "Check the spelling, or drop a pin on the map.",
                    "Choose on the map", vm::openPin, small = true,
                )
            }
            else -> itemsIndexed(s.shown, key = { i, p -> "$i|${p.name}|${p.lat}|${p.lng}" }) { i, p ->
                FoundPlace(p, i + 1, divider = i < s.shown.lastIndex) { vm.choose(p) }
            }
        }
    }
}

private const val SKELETON_ROWS = 3

@Composable
private fun CurrentRow(s: LocationSearchState, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled && !s.locating, role = Role.Button, onClick = onClick).heightIn(min = TSize.fieldRow),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Box(Modifier.size(TSize.avatarLarge).background(TColor.skyTint, CircleShape), contentAlignment = Alignment.Center) {
            AppIcon(AppIcon.Navigation, tint = TColor.primary, modifier = Modifier.size(TSize.navIcon))
        }
        Column(Modifier.weight(1f)) {
            Text("Current location", style = TText.bodyStrong)
            Text(
                when {
                    !enabled || s.locating -> "Finding your location"
                    s.currentPlace != null -> "Near ${s.currentPlace.name}"
                    else -> "Use where you are now"
                },
                style = TText.caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FoundPlace(place: PlaceResult, number: Int?, divider: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = TSize.fieldRow),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        if (number != null) {
            Box(Modifier.size(TSize.numberBadge).background(TColor.primary, CircleShape), contentAlignment = Alignment.Center) {
                Text("$number", style = TText.caption.copy(color = TColor.onPrimary, fontWeight = TType.price.weight))
            }
        }
        ArtImage(Art.forPlace(place.name, place.kind), Modifier.width(TSize.placeArtWidth).height(TSize.placeArtHeight))
        Column(Modifier.weight(1f).padding(vertical = TSpace.xs)) {
            Text(place.name, style = TText.bodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (place.subtitle.isNotBlank()) Text(place.subtitle, style = TText.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (divider) Box(Modifier.fillMaxWidth().height(TSize.hairline).background(TColor.border))
}

@Composable
private fun PlaceSkeleton() {
    Row(
        Modifier.fillMaxWidth().heightIn(min = TSize.fieldRow).testTag("place_skeleton"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        SkeletonBlock(Modifier.size(TSize.avatarLarge), CircleShape)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            SkeletonBlock(Modifier.fillMaxWidth(0.55f).height(TSpace.md))
            SkeletonBlock(Modifier.fillMaxWidth(0.35f).height(TSpace.sm))
        }
    }
}

/** Blue ring for where it starts, orange square for where it ends, as on the road signs of the form. */
@Composable
private fun EndMark(field: LocationField) {
    if (field == LocationField.FROM) Box(Modifier.size(TSize.iconSmall).border(TSpace.xxs, TColor.primary, CircleShape))
    else Box(Modifier.size(TSize.iconSmall).border(TSpace.xxs, TColor.coral, RoundedCornerShape(TSpace.hair)))
}

private fun question(field: LocationField) = if (field == LocationField.TO) "Where to?" else "Where from?"

/** One end as a button, with "Change" once the road is drawn. */
@Composable
private fun EndRow(field: LocationField, place: PlaceResult?, action: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.raised)).background(TColor.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = TTouch.primaryButton).padding(horizontal = TSpace.sm)
            .testTag(if (field == LocationField.FROM) "end_from" else "end_to"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        EndMark(field)
        Text(
            place?.name ?: question(field),
            style = TText.bodyStrong.copy(color = if (place == null) TColor.textMuted else TColor.text),
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (action != null) Text(action, style = TText.bodyStrong.copy(color = TColor.primaryDeep))
    }
}

/** The end being typed, with a way to clear it and a way to point at the map instead. */
@Composable
private fun TypeField(s: LocationSearchState, vm: LocationSearchViewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(s.field) { runCatching { focus.requestFocus() } }
    Row(
        Modifier.fillMaxWidth().border(TSize.outline, TColor.primary, RoundedCornerShape(TRadius.raised))
            .heightIn(min = TTouch.primaryButton).padding(start = TSpace.sm, end = TSpace.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        AppIcon(AppIcon.Search, tint = TColor.text, modifier = Modifier.size(TSize.iconMedium))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (s.query.isEmpty()) Text(question(s.field), style = TText.bodyStrong.copy(color = TColor.textMuted), maxLines = 1)
            BasicTextField(
                value = s.query,
                onValueChange = vm::onQueryChange,
                singleLine = true,
                textStyle = TText.bodyStrong,
                cursorBrush = SolidColor(TColor.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.chooseFirst() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("place_input")
                    .semantics { contentDescription = question(s.field) },
            )
        }
        if (s.query.isNotEmpty()) FieldButton("Clear", Color.Transparent, { vm.onQueryChange("") }) {
            AppIcon(AppIcon.Close, tint = TColor.textMuted, modifier = Modifier.size(TSize.iconMedium))
        }
        FieldButton("Choose on the map", TColor.leafTint, vm::openPin) {
            ArtImage(Art.Pin, Modifier.size(TSize.numberBadge))
        }
    }
}

@Composable
private fun FieldButton(label: String, background: Color, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(TTouch.min).clip(RoundedCornerShape(TRadius.button)).background(background)
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Its tip marks the exact middle of the map. It lifts while the spot under it is being named. */
@Composable
private fun ChoosePin(field: LocationField, lifted: Boolean) {
    val reduced = LocalReducedMotion.current
    val lift by animateDpAsState(
        if (lifted) TSpace.sm else 0.dp,
        if (reduced) snap() else Motion.playful(),
        label = "pinLift",
    )
    ArtImage(
        if (field == LocationField.TO) Art.PinGo else Art.Pin,
        Modifier.offset(y = -TSize.choosePinHeight / 2).graphicsLayer { translationY = -lift.toPx() }
            .width(TSize.choosePinWidth).height(TSize.choosePinHeight),
    )
}

@Composable
private fun WhiteSheet(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().shadow(TSize.shadowLarge, RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet))
            .background(TColor.background, RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet))
            .windowInsetsPadding(WindowInsets.navigationBars).padding(TSpace.screen),
        verticalArrangement = Arrangement.spacedBy(TSpace.xs),
        content = content,
    )
}

@Composable
private fun PinPanel(s: LocationSearchState, onUse: () -> Unit, onRetry: () -> Unit) = WhiteSheet {
    Text(if (s.field == LocationField.TO) "Going to" else "Leaving from", style = TText.caption)
    Text(
        s.spot?.name ?: if (s.spotError != null) "We couldn't name this spot" else "Finding this place",
        style = TText.price, maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    Text(s.notice ?: s.spotError ?: "Move the map to place the pin.", style = TText.body.copy(color = if (s.notice != null) TColor.danger else TColor.textMuted))
    if (s.spotError != null) RaisedButton("Try again", onRetry) else RaisedButton("Use this spot", onUse, enabled = s.spot != null)
}

@Composable
private fun RoutePanel(s: LocationSearchState, onEdit: (LocationField) -> Unit, onFinish: () -> Unit) = WhiteSheet {
    LocationField.entries.forEach { field -> EndRow(field, s.place(field), "Change") { onEdit(field) } }
    when {
        s.routeLoading -> SkeletonBlock(Modifier.fillMaxWidth(0.5f).height(TSpace.md).testTag("route_skeleton"))
        s.route != null && s.route.distanceM > 0 -> Text(
            "About ${formatDuration(s.route.durationS)} by road, ${formatDistance(s.route.distanceM)}", style = TText.caption,
        )
    }
    RaisedButton(if (s.drive) "Set date and seats" else "Pick date and seats", onFinish)
}
