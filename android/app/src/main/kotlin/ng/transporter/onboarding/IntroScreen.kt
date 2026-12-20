package ng.transporter.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.BackButton
import ng.transporter.ui.Badge
import ng.transporter.ui.Card
import ng.transporter.ui.IntroMapArt
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.pressFeedback
import ng.transporter.ui.RoleIcon
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.Tone
import ng.transporter.ui.TrustCardsArt

/** DESIGN.md §3.4.2: the outgoing step translates at -20% of the distance. */
private const val OUTGOING_PARALLAX = 0.2f

/**
 * Intro carousel (DESIGN.md §3.4): a horizontal, scroll-snapped pager.
 *
 * - Swiping or Continue moves exactly one step; the outgoing step drifts left
 *   an extra 20% while the incoming step slides in from the right (slow, standard).
 * - Within a step, illustration -> headline -> body -> choices stagger in at
 *   40ms intervals (emphasized), once per step on first view.
 * - The segmented progress bar pinned to the top is driven by the pager's
 *   scroll position, not a timer.
 * - Illustrations drift vertically at 0.15x the scroll delta.
 * - Reduced motion: instant snap, no parallax, no stagger (opacity only).
 */
@Composable
fun IntroScreen(
    onLogin: () -> Unit,
    onSignup: () -> Unit,
    vm: IntroViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.signup.collect { onSignup() } }
    BackHandler(enabled = s.page > IntroState.SHARE_PAGE) { vm.back() }

    val reduced = LocalReducedMotion.current
    val pagerState = rememberPagerState(initialPage = s.page, pageCount = { IntroState.PAGE_COUNT })
    val revealed = remember { mutableStateMapOf<Int, Boolean>() }

    // A swipe settles the pager first; then tell the ViewModel which step is showing.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage to pagerState.isScrollInProgress }
            .collect { (settled, scrolling) ->
                if (!scrolling && settled != vm.state.value.page) vm.onPageChanged(settled)
            }
    }
    // Continue / Back / system back change vm.page; move the pager with the
    // step transition: slow (360ms), standard easing. Reduced motion snaps.
    LaunchedEffect(s.page) {
        if (pagerState.currentPage != s.page) {
            if (reduced) {
                pagerState.scrollToPage(s.page)
            } else {
                pagerState.animateScrollToPage(
                    s.page,
                    animationSpec = tween<Float>(durationMillis = TMotion.Duration.slow, easing = Motion.standard),
                )
            }
        }
    }

    val flingBehavior = PagerDefaults.flingBehavior(
        state = pagerState,
        snapAnimationSpec = if (reduced) {
            tween<Float>(durationMillis = TMotion.Duration.reduced)
        } else {
            tween<Float>(durationMillis = TMotion.Duration.slow, easing = Motion.standard)
        },
    )

    // Opaque root: the NavHost push/pop transition overlaps screens, so the
    // outgoing Splash/Intro must be covered by this screen's own background.
    Column(
        Modifier.fillMaxSize().background(TColor.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        IntroTopBar(page = s.page, pagerState = pagerState, onBack = vm::back, onSkip = vm::skip)
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            flingBehavior = flingBehavior,
            key = { it },
        ) { page ->
            IntroPage(
                page = page,
                pagerState = pagerState,
                reduced = reduced,
                revealed = revealed,
                role = s.role,
                onSelectRole = vm::selectRole,
            )
        }
        IntroBottomBar(label = s.primaryLabel, enabled = s.canContinue, onContinue = vm::next, onLogin = onLogin)
    }
}

@Composable
private fun IntroTopBar(page: Int, pagerState: PagerState, onBack: () -> Unit, onSkip: () -> Unit) {
    // Skip fades in with the first step. Its slot is always there, so nothing shifts.
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val skipAlpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMillis = TMotion.Duration.base, easing = Motion.standard),
        label = "skipFadeIn",
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = TSpace.screen, vertical = TSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (page > IntroState.SHARE_PAGE) BackButton(onBack) else Spacer(Modifier.size(TTouch.min))
        Spacer(Modifier.width(TSpace.sm))
        SegmentedProgress(
            segmentCount = IntroState.PAGE_COUNT,
            progress = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(TSpace.sm))
        TextButton(onClick = onSkip, modifier = Modifier.height(TTouch.min).alpha(skipAlpha)) {
            Text("Skip", style = TText.bodyStrong.copy(color = TColor.primary))
        }
    }
}

/** Segmented bar driven by the pager position (0..pageCount-1); continuous with the scroll. */
@Composable
private fun SegmentedProgress(segmentCount: Int, progress: () -> Float, modifier: Modifier = Modifier) {
    val gap = TSpace.xs * 0.5f
    Canvas(modifier.height(TSpace.xs)) {
        val position = progress().coerceIn(0f, (segmentCount - 1).toFloat())
        val gapPx = gap.toPx()
        val segmentWidth = (size.width - gapPx * (segmentCount - 1)) / segmentCount
        val corner = CornerRadius(size.height / 2f, size.height / 2f)
        repeat(segmentCount) { i ->
            val x = i * (segmentWidth + gapPx)
            drawRoundRect(
                color = TColor.border,
                topLeft = Offset(x, 0f),
                size = Size(segmentWidth, size.height),
                cornerRadius = corner,
            )
            // At step 0 segment 0 is full; swiping toward step 1 fills segment 1 in
            // sync with the pager, so the active segment grows as you scroll.
            val fill = (position + 1f - i).coerceIn(0f, 1f)
            if (fill > 0f) {
                drawRoundRect(
                    color = TColor.primary,
                    topLeft = Offset(x, 0f),
                    size = Size(segmentWidth * fill, size.height),
                    cornerRadius = corner,
                )
            }
        }
    }
}

@Composable
private fun IntroBottomBar(label: String, enabled: Boolean, onContinue: () -> Unit, onLogin: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = TSpace.screen, vertical = TSpace.sm),
        verticalArrangement = Arrangement.spacedBy(TSpace.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PrimaryButton(label, onContinue, enabled = enabled)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Already have an account?", style = TText.caption)
            TextButton(onClick = onLogin) {
                Text("Login", style = TText.bodyStrong.copy(color = TColor.primary))
            }
        }
    }
}

@Composable
private fun IntroPage(
    page: Int,
    pagerState: PagerState,
    reduced: Boolean,
    revealed: MutableMap<Int, Boolean>,
    role: String?,
    onSelectRole: (String) -> Unit,
) {
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                // Outgoing (offset > 0) drifts an extra 20% left; the incoming step
                // slides in from the right with the pager itself.
                val offset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                translationX = if (reduced || offset <= 0f) {
                    0f
                } else {
                    -offset * OUTGOING_PARALLAX * pagerState.layoutInfo.viewportSize.width
                }
            }
            .padding(horizontal = TSpace.screen),
    ) {
        when (page) {
            IntroState.SHARE_PAGE -> ShareSlide(page, pagerState, reduced, revealed)
            IntroState.ROLE_PAGE -> RoleSlide(role, onSelectRole, page, reduced, revealed)
            else -> TrustSlide(page, pagerState, reduced, revealed)
        }
    }
}

/** Illustration parallax: translateY at 0.15x the horizontal scroll delta. */
@Composable
private fun ParallaxIllustration(
    page: Int,
    pagerState: PagerState,
    reduced: Boolean,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier.graphicsLayer {
            val offset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
            translationY = if (reduced) 0f else -offset * TMotion.parallax * pagerState.layoutInfo.viewportSize.width
        },
    ) { content() }
}

/**
 * Per-step content reveal: fades and rises 24dp over base with emphasized easing,
 * delayed by stagger (40ms) per item. Plays once per step on first view; never
 * replays when swiping back. Reduced motion shows the content immediately.
 */
@Composable
private fun RevealOnFirstView(
    page: Int,
    index: Int,
    revealed: MutableMap<Int, Boolean>,
    reduced: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val alreadySeen = revealed[page] == true
    val progress = remember(page) { Animatable(if (reduced || alreadySeen) 1f else 0f) }
    LaunchedEffect(page, reduced) {
        if (reduced || alreadySeen) {
            progress.snapTo(1f)
        } else {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = TMotion.Duration.base,
                    delayMillis = index * TMotion.stagger,
                    easing = Motion.emphasized,
                ),
            )
        }
    }
    // Mark the step seen as soon as it first appears so returning to it is still.
    LaunchedEffect(page) { if (revealed[page] != true) revealed[page] = true }
    val revealPx = with(LocalDensity.current) { TMotion.Distance.revealMin.toPx() }
    Box(
        modifier.graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * revealPx
        },
    ) { content() }
}

@Composable
private fun ShareSlide(page: Int, pagerState: PagerState, reduced: Boolean, revealed: MutableMap<Int, Boolean>) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        RevealOnFirstView(page, 0, revealed, reduced) {
            ParallaxIllustration(page, pagerState, reduced) {
                IntroMapArt(Modifier.fillMaxWidth().height(TSize.introIllustrationHeight))
            }
        }
        Spacer(Modifier.height(TSpace.lg))
        RevealOnFirstView(page, 1, revealed, reduced) {
            Text(
                "Share the Journey",
                style = TText.heading,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(TSpace.xs))
        RevealOnFirstView(page, 2, revealed, reduced) {
            Text(
                "Find a ride going your way across Nigeria, or fill your empty seats and split the cost",
                style = TText.body.copy(color = TColor.textMuted),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RoleSlide(
    selected: String?,
    onSelect: (String) -> Unit,
    page: Int,
    reduced: Boolean,
    revealed: MutableMap<Int, Boolean>,
) {
    Column(Modifier.fillMaxSize()) {
        RevealOnFirstView(page, 0, revealed, reduced) {
            Text("How do you want to use the app?", style = TText.heading)
        }
        Spacer(Modifier.height(TSpace.xs))
        RevealOnFirstView(page, 1, revealed, reduced) {
            Text("Pick one for now. You can change this later.", style = TText.body.copy(color = TColor.textMuted))
        }
        Spacer(Modifier.height(TSpace.lg))
        Column(verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            RevealOnFirstView(page, 2, revealed, reduced) {
                RoleCard(
                    title = "I need a ride",
                    subtitle = "Find a trip and book a seat",
                    driving = false,
                    selected = selected == OnboardingValidation.ROLE_RIDER,
                    onClick = { onSelect(OnboardingValidation.ROLE_RIDER) },
                )
            }
            RevealOnFirstView(page, 3, revealed, reduced) {
                RoleCard(
                    title = "I'm driving",
                    subtitle = "Post trips you're already taking",
                    driving = true,
                    selected = selected == OnboardingValidation.ROLE_DRIVER,
                    badge = "ID Check",
                    onClick = { onSelect(OnboardingValidation.ROLE_DRIVER) },
                )
            }
        }
    }
}

@Composable
private fun RoleCard(
    title: String,
    subtitle: String,
    driving: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    badge: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.card))
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .pressFeedback(interaction),
    ) {
        Card(selected = selected) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                RoleIcon(driving)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                        Text(title, style = TText.bodyStrong)
                        if (badge != null) Badge(badge, Tone.Primary)
                    }
                    Text(subtitle, style = TText.caption)
                }
                Box(
                    Modifier.size(24.dp).border(1.5.dp, if (selected) TColor.primary else TColor.border, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Box(Modifier.size(12.dp).background(TColor.primary, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun TrustSlide(page: Int, pagerState: PagerState, reduced: Boolean, revealed: MutableMap<Int, Boolean>) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        RevealOnFirstView(page, 0, revealed, reduced) {
            ParallaxIllustration(page, pagerState, reduced) {
                TrustCardsArt()
            }
        }
        Spacer(Modifier.height(TSpace.lg))
        RevealOnFirstView(page, 1, revealed, reduced) {
            Text(
                "Travel with people you can Trust",
                style = TText.heading,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(TSpace.xs))
        RevealOnFirstView(page, 2, revealed, reduced) {
            Text(
                "Find a ride going your way across Nigeria, or fill your empty seats and split the cost",
                style = TText.body.copy(color = TColor.textMuted),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
