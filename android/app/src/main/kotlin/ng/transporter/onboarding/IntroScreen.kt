package ng.transporter.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.RoadBack
import ng.transporter.ui.RoadScene
import ng.transporter.ui.TArt
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TType
import ng.transporter.ui.TextAction
import ng.transporter.ui.roadHeight
import kotlin.math.roundToInt

/**
 * First launch: three pages along one road. Swiping or Continue slides the
 * road and the car drives on; the last page asks the only question we need.
 * With reduced motion the pages change without the drive.
 */
@Composable
fun IntroScreen(onLogin: () -> Unit, onSignup: () -> Unit, vm: IntroViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.signup.collect { onSignup() } }
    BackHandler(enabled = s.page > IntroState.SHARE_PAGE) { vm.back() }

    val reduced = LocalReducedMotion.current
    val pager = rememberPagerState(initialPage = s.page, pageCount = { IntroState.PAGE_COUNT })
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage to pager.isScrollInProgress }.collect { (settled, scrolling) ->
            if (!scrolling && settled != vm.state.value.page) vm.onPageChanged(settled)
        }
    }
    LaunchedEffect(s.page) {
        when {
            pager.currentPage == s.page && pager.currentPageOffsetFraction == 0f -> Unit
            reduced -> pager.scrollToPage(s.page)
            else -> pager.animateScrollToPage(s.page, animationSpec = tween(TMotion.Duration.leave, easing = Motion.inOutCubic))
        }
    }
    val position = { pager.currentPage + pager.currentPageOffsetFraction }
    // The splash has already opened onto this road, so only the words arrive.
    val words = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { words.animateTo(1f, tween(TMotion.Duration.base, easing = Motion.standard)) }

    BoxWithConstraints(Modifier.fillMaxSize().background(TColor.background)) {
        val tall = roadHeight(maxHeight, TArt.roadTall)
        val mid = roadHeight(maxHeight, TArt.roadMid)
        // The road is drawn at its tallest and slides up under the sheet as the first page leaves.
        val rise = with(LocalDensity.current) { (tall - mid).toPx() }
        RoadScene(position, Modifier.height(tall), lift = { rise * position().coerceIn(0f, 1f) })
        Box(
            Modifier.fillMaxSize().padding(top = mid - TSize.sheetTop)
                .offset { IntOffset(0, (rise * (1f - position().coerceIn(0f, 1f))).roundToInt()) }
                .background(TColor.background, RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet)),
        )
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars).graphicsLayer { alpha = words.value }) {
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { it }) { page ->
                Column(
                    Modifier.fillMaxSize()
                        .padding(top = (if (page == IntroState.SHARE_PAGE) tall else mid) - TSize.sheetTop)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = TSpace.screen).padding(top = TSpace.lg, bottom = TSpace.sm),
                    verticalArrangement = Arrangement.spacedBy(TSpace.xs),
                ) {
                    when (page) {
                        IntroState.SHARE_PAGE -> SharePage(vm::skip)
                        IntroState.TRUST_PAGE -> TrustPage(vm::skip)
                        else -> RolePage(s.role, vm::selectRole)
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = TSpace.screen).padding(bottom = TSpace.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(TSpace.xs),
            ) {
                Dots(s.page)
                RaisedButton(s.primaryLabel, vm::next, enabled = s.canContinue)
                TextAction("I already have an account", { vm.signIn(); onLogin() })
            }
        }
        if (s.page > IntroState.SHARE_PAGE) RoadBack(vm::back)
    }
}

@Composable
private fun Title(text: String, onSkip: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
        Text(text, style = TText.heading, modifier = Modifier.weight(1f).semantics { heading() })
        if (onSkip != null) TextAction("Skip", onSkip)
    }
}

@Composable
private fun SharePage(onSkip: () -> Unit) {
    Title("Share the journey", onSkip)
    Text(
        "Find a ride going your way across Nigeria, or fill your empty seats and split the cost.",
        style = TText.body.copy(color = TColor.textMuted),
    )
}

@Composable
private fun TrustPage(onSkip: () -> Unit) {
    Title("Travel with people you can trust", onSkip)
    Spacer(Modifier.height(TSpace.xxs))
    TrustRow(AppIcon.Verified, TColor.skyTint, TColor.primary, "Checked drivers", "ID, licence and vehicle approved first")
    TrustRow(AppIcon.Star, TColor.sunTint, TColor.noteTitle, "Rated after every trip", "Drivers and riders rate each other")
    TrustRow(AppIcon.CheckCircle, TColor.leafTint, TColor.leafInk, "Not picked up?", "You get your money back")
}

@Composable
private fun TrustRow(icon: AppIcon, background: Color, ink: Color, title: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        Box(Modifier.size(TSize.avatarLarge).background(background, RoundedCornerShape(TRadius.card)), contentAlignment = Alignment.Center) {
            AppIcon(icon, tint = ink, modifier = Modifier.size(TSize.navIcon))
        }
        Column {
            Text(title, style = TText.bodyStrong)
            Text(text, style = TText.caption)
        }
    }
}

@Composable
private fun RolePage(role: String?, onSelect: (String) -> Unit) {
    Title("How will you travel?")
    Text("You can switch any time.", style = TText.body.copy(color = TColor.textMuted))
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
        RoleCard(Art.Suitcase, "I need a ride", "Find a trip and book a seat", role == OnboardingValidation.ROLE_RIDER) {
            onSelect(OnboardingValidation.ROLE_RIDER)
        }
        RoleCard(Art.Driver, "I'm driving", "Fill empty seats and split the cost", role == OnboardingValidation.ROLE_DRIVER) {
            onSelect(OnboardingValidation.ROLE_DRIVER)
        }
    }
}

@Composable
private fun RoleCard(art: Art, title: String, text: String, selected: Boolean, onClick: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val shape = RoundedCornerShape(TRadius.panel)
    val edge by animateColorAsState(if (selected) TColor.primary else Color.Transparent, tween(TMotion.Duration.fast), label = "roleEdge")
    val grow by animateFloatAsState(if (selected) TMotion.Scale.selected else 1f, if (reduced) snap() else Motion.playful(), label = "roleArt")
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (selected) TColor.skyTint else TColor.surface).border(TSize.outline, edge, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = TSize.rowMinHeight).padding(TSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        ArtImage(art, Modifier.width(TSize.roleArtWidth).height(TSize.roleArtHeight).graphicsLayer { scaleX = grow; scaleY = grow })
        Column(Modifier.weight(1f)) {
            Text(title, style = TText.lead.copy(fontWeight = TType.price.weight))
            Text(text, style = TText.caption)
        }
    }
}

@Composable
private fun Dots(page: Int) {
    Row(
        Modifier.semantics(mergeDescendants = true) { contentDescription = "Page ${page + 1} of ${IntroState.PAGE_COUNT}" },
        horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        repeat(IntroState.PAGE_COUNT) { i ->
            val width by animateDpAsState(if (i == page) TSize.dotWidth else TSize.dot, tween(TMotion.Duration.fast), label = "dot$i")
            Box(Modifier.width(width).height(TSize.dot).background(if (i == page) TColor.text else TColor.border, CircleShape))
        }
    }
}
