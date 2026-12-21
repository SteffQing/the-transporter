package ng.transporter.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import ng.transporter.app.R

// Every colour, size and radius here comes from Tokens.kt, which is generated
// from packages/tokens/tokens.json. To rebrand, edit that JSON, never this file.

// Inter (SIL OFL 1.1, licence in assets/licenses), cut to the Latin letters,
// Yoruba, Igbo and Hausa marks, ₦ and the few symbols the app uses.
val AppFont: FontFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

private fun TypeToken.style(color: Color = TColor.text) = TextStyle(
    fontFamily = AppFont, fontSize = size.sp, fontWeight = weight, lineHeight = lineHeight.em, color = color,
)

/**
 * Named text styles. Every text on screen uses one of these, so changing
 * type.heading in tokens.json (or the family in AppFont) changes every
 * screen header at once.
 */
object TText {
    /** Big landing / hero headline (36). */
    val title @Composable get() = TType.title.style()
    /** Every screen header (28): "Create Your Account", "Check Your Email", ... */
    val heading @Composable get() = TType.heading.style()
    val time @Composable get() = TType.time.style()
    val price @Composable get() = TType.price.style()
    /** Buttons, links, labels on values. */
    val bodyStrong @Composable get() = TType.bodyStrong.style()
    /** List-row titles and short leads (18). */
    val lead @Composable get() = TType.lead.style()
    val body @Composable get() = TType.body.style()
    val caption @Composable get() = TType.caption.style(TColor.textMuted)
}

/** Paints a generated TGradient (brand, glow) diagonally, matching the design. */
fun gradientBrush(stops: List<Color>): Brush = Brush.linearGradient(stops)

/** Paints a generated TGradient from top to bottom (skies, sheets, the note). */
fun verticalGradientBrush(stops: List<Color>): Brush = Brush.verticalGradient(stops)

@Composable
fun TransporterTheme(content: @Composable () -> Unit) {
    // Light only: the design direction picks a light theme for sunlight readability.
    val colors = lightColorScheme(
        primary = TColor.primary,
        onPrimary = TColor.onPrimary,
        primaryContainer = TColor.primaryTint,
        onPrimaryContainer = TColor.primary,
        background = TColor.background,
        onBackground = TColor.text,
        surface = TColor.background,
        onSurface = TColor.text,
        surfaceVariant = TColor.surface,
        onSurfaceVariant = TColor.textMuted,
        outline = TColor.border,
        outlineVariant = TColor.border,
        error = TColor.danger,
        onError = TColor.onPrimary,
    )
    val typography = Typography(
        displaySmall = TType.title.style(),
        headlineMedium = TType.heading.style(),
        headlineSmall = TType.price.style(),
        titleMedium = TType.bodyStrong.style(),
        bodyLarge = TType.body.style(),
        bodyMedium = TType.body.style(),
        bodySmall = TType.caption.style(TColor.textMuted),
        labelLarge = TType.bodyStrong.style(),
    )
    val shapes = Shapes(
        small = RoundedCornerShape(TRadius.button),
        medium = RoundedCornerShape(TRadius.card),
        large = RoundedCornerShape(TRadius.card),
    )
    val reducedMotion = rememberReducedMotion()
    CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
        MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes, content = content)
    }
}

/** The one blue action on a screen: 52dp tall, pill shape (design core). */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    enabled: Boolean = true,
    icon: AppIcon? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        interactionSource = interaction,
        shape = RoundedCornerShape(TRadius.pill),
        colors = ButtonDefaults.buttonColors(
            containerColor = TColor.primary,
            contentColor = TColor.onPrimary,
            disabledContainerColor = TColor.surface,
            disabledContentColor = TColor.textMuted,
        ),
        modifier = modifier.fillMaxWidth().height(TTouch.primaryButton).pressFeedback(interaction, enabled = enabled && !loading),
    ) {
        if (loading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = TColor.onPrimary)
        else {
            val tint = if (enabled) TColor.onPrimary else TColor.textMuted
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                if (icon != null) AppIcon(icon, tint = tint, modifier = Modifier.size(TSpace.lg))
                Text(text, style = TText.bodyStrong.copy(color = tint))
            }
        }
    }
}

/**
 * The big, toy-like action of the redesigned screens: a face standing on a
 * darker edge. Pressing pushes the face down onto the edge; with reduced
 * motion it moves without the spring.
 */
@Composable
fun RaisedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: AppIcon? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val active = enabled && !loading
    val drop by animateFloatAsState(
        targetValue = if (pressed && active) 1f else 0f,
        animationSpec = if (reduced) snap() else Motion.playful(),
        label = "raisedButtonPress",
    )
    val shape = RoundedCornerShape(TRadius.raised)
    val content = if (enabled) TColor.onPrimary else TColor.disabledText
    Box(
        modifier.fillMaxWidth()
            .clickable(interactionSource = interaction, indication = null, enabled = active, role = Role.Button, onClick = onClick)
            .padding(top = TSize.raisedButtonEdge)
            .background(if (enabled) TColor.primaryDeep else TColor.disabledEdge, shape),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .graphicsLayer { translationY = -TSize.raisedButtonEdge.toPx() * (1f - drop) }
                .background(if (enabled) TColor.primary else TColor.disabledFill, shape)
                .heightIn(min = TSize.raisedButtonHeight)
                .padding(horizontal = TSpace.md, vertical = TSpace.xs),
            horizontalArrangement = Arrangement.spacedBy(TSpace.xs, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(TSize.iconMedium), strokeWidth = TSize.outline, color = content)
            } else {
                if (icon != null) AppIcon(icon, tint = content, modifier = Modifier.size(TSize.navIcon))
                Text(text, style = TText.bodyStrong.copy(color = content, fontWeight = TType.price.weight))
            }
        }
    }
}

/** The second choice next to a [RaisedButton]: soft blue, same width. */
@Composable
fun SoftButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false) {
    val active = enabled && !loading
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.raised)).background(TColor.skyTint)
            .clickable(enabled = active, role = Role.Button, onClick = onClick)
            .heightIn(min = TTouch.primaryButton).padding(horizontal = TSpace.md, vertical = TSpace.xs),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(TSize.iconMedium), strokeWidth = TSize.outline, color = TColor.primary)
        else Text(text, style = TText.bodyStrong.copy(color = if (enabled) TColor.primaryDeep else TColor.disabledText))
    }
}

/** A choice that is only words: "Not now", "Do it later". */
@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.clip(RoundedCornerShape(TRadius.button)).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = TTouch.min).padding(horizontal = TSpace.sm),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = TText.bodyStrong.copy(color = if (enabled) TColor.primaryDeep else TColor.disabledText)) }
}

/** White with a blue outline, pill shape, same height as the primary button. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled && !loading,
        interactionSource = interaction,
        shape = RoundedCornerShape(TRadius.pill),
        border = BorderStroke(1.5.dp, if (enabled) TColor.primary else TColor.border),
        modifier = modifier.fillMaxWidth().height(TTouch.primaryButton).pressFeedback(interaction, enabled = enabled && !loading),
    ) {
        if (loading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = TColor.primary)
        else Text(text, style = TText.bodyStrong.copy(color = if (enabled) TColor.primary else TColor.textMuted))
    }
}

/** Red text, only for cancellations. */
@Composable
fun DestructiveButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    TextButton(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.height(TTouch.min).pressFeedback(interaction),
    ) {
        Text(text, style = TText.bodyStrong.copy(color = TColor.danger))
    }
}

enum class Tone { Primary, Success, Danger, Neutral }

/** Pill badge: 10% tint background, coloured text. Always words, never colour alone. */
@Composable
fun Badge(text: String, tone: Tone, modifier: Modifier = Modifier) {
    val (bg, fg) = when (tone) {
        Tone.Primary -> TColor.primaryTint to TColor.primary
        Tone.Success -> TColor.successTint to TColor.success
        Tone.Danger -> TColor.dangerTint to TColor.danger
        Tone.Neutral -> TColor.textMutedTint to TColor.textMuted
    }
    Text(
        text,
        style = TText.caption.copy(color = fg, fontWeight = TType.bodyStrong.weight),
        modifier = modifier.background(bg, RoundedCornerShape(TRadius.pill)).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/**
 * Standard screen column: an opaque full-screen background (drawn behind the
 * system bars), safe-drawing insets, then the 20dp screen margin.
 * The opaque background is required for route transitions — the outgoing and
 * incoming screens overlap while one slides over the other, so a transparent
 * root double-exposes both screens. Screens with a custom root must paint
 * `.fillMaxSize().background(...)` themselves and apply
 * `windowInsetsPadding(WindowInsets.safeDrawing)` to their content (SplashScreen
 * is the full-bleed exception: it has no inset content).
 */
@Composable
fun ScreenColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier.fillMaxSize().background(TColor.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(TSpace.screen),
        verticalArrangement = Arrangement.spacedBy(TSpace.sm),
        content = content,
    )
}

/** Cloud-surface card with a Line border, radius 16. Selection border fades over `fast`. */
@Composable
fun Card(modifier: Modifier = Modifier, selected: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val borderColor by animateColorAsState(
        targetValue = if (selected) TColor.primary else TColor.border,
        animationSpec = tween(durationMillis = TMotion.Duration.fast, easing = Motion.standard),
        label = "cardSelectionBorder",
    )
    androidx.compose.material3.Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(TRadius.card),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = TColor.surface),
        border = BorderStroke(1.dp, borderColor),
    ) { Column(Modifier.padding(TSpace.md), verticalArrangement = Arrangement.spacedBy(TSpace.xs), content = content) }
}

@Composable
fun ErrorText(message: String?) {
    if (message != null) Text(message, style = TText.body.copy(color = TColor.danger))
}

/** Label on the left, value on the right (price rows, summaries). */
@Composable
fun SpreadRow(label: String, value: String, valueStyle: TextStyle = TText.price) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        Text(label, style = TText.caption)
        Text(value, style = valueStyle)
    }
}
