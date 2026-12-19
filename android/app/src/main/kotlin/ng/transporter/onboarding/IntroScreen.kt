package ng.transporter.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.BackButton
import ng.transporter.ui.Badge
import ng.transporter.ui.Card
import ng.transporter.ui.IntroMapArt
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.RoleIcon
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.Tone
import ng.transporter.ui.TrustCardsArt

/** Intro carousel: 3 slides, role choice on slide 2. */
@Composable
fun IntroScreen(
    onLogin: () -> Unit,
    onSignup: () -> Unit,
    vm: IntroViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.signup.collect { onSignup() } }
    BackHandler(enabled = s.page > IntroState.SHARE_PAGE) { vm.back() }

    ScreenColumn {
        Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            if (s.page > IntroState.SHARE_PAGE) BackButton(vm::back)
        }

        when (s.page) {
            IntroState.SHARE_PAGE -> ShareSlide()
            IntroState.ROLE_PAGE -> RoleSlide(s.role, vm::selectRole)
            else -> TrustSlide()
        }

        Spacer(Modifier.weight(1f))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(IntroState.PAGE_COUNT) { i ->
                val active = i == s.page
                Box(
                    Modifier.padding(horizontal = 3.dp)
                        .size(width = if (active) 24.dp else 8.dp, height = 8.dp)
                        .background(if (active) TColor.text else TColor.border, RoundedCornerShape(TRadius.pill)),
                )
            }
        }
        Spacer(Modifier.height(TSpace.md))
        PrimaryButton(s.primaryLabel, vm::next, enabled = s.canContinue)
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
private fun ShareSlide() {
    IntroMapArt(Modifier.fillMaxWidth().height(300.dp))
    Spacer(Modifier.height(TSpace.lg))
    Text("Share the Journey", style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(TSpace.xs))
    Text(
        "Find a ride going your way across Nigeria, or fill your empty seats and split the cost",
        style = TText.body.copy(color = TColor.textMuted),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RoleSlide(selected: String?, onSelect: (String) -> Unit) {
    Text("How do you want to use the app?", style = TText.heading)
    Spacer(Modifier.height(TSpace.xs))
    Text("Pick one for now. You can change this later.", style = TText.body.copy(color = TColor.textMuted))
    Spacer(Modifier.height(TSpace.lg))
    Column(verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        RoleCard(
            title = "I need a ride",
            subtitle = "Find a trip and book a seat",
            driving = false,
            selected = selected == OnboardingValidation.ROLE_RIDER,
            onClick = { onSelect(OnboardingValidation.ROLE_RIDER) },
        )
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

@Composable
private fun RoleCard(
    title: String,
    subtitle: String,
    driving: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    badge: String? = null,
) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.card)).clickable(onClick = onClick),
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
private fun TrustSlide() {
    TrustCardsArt()
    Spacer(Modifier.height(TSpace.lg))
    Text("Travel with people you can Trust", style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(TSpace.xs))
    Text(
        "Find a ride going your way across Nigeria, or fill your empty seats and split the cost",
        style = TText.body.copy(color = TColor.textMuted),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}
