package ng.transporter.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Form field from the design core: label above, 52dp pill with Field Fill. */
@Composable
fun AppTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    error: Boolean = false,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    // Focus ring fades in `fast` (DESIGN.md §3.6); it never animates on page load.
    val borderColor by animateColorAsState(
        targetValue = when {
            error -> TColor.danger
            focused -> TColor.primary
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = TMotion.Duration.fast, easing = Motion.standard),
        label = "fieldFocusRing",
    )
    Column(modifier) {
        Text(label, style = TText.bodyStrong)
        Spacer(Modifier.height(TSpace.xs))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = TText.body.copy(color = TColor.text),
            cursorBrush = SolidColor(TColor.primary),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().height(TTouch.primaryButton)
                .testTag("field:$label")
                .semantics { contentDescription = label },
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxSize()
                        .background(TColor.field, RoundedCornerShape(TRadius.pill))
                        .border(1.5.dp, borderColor, RoundedCornerShape(TRadius.pill))
                        .padding(horizontal = TSpace.lg),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(placeholder, style = TText.body.copy(color = TColor.textMuted))
                    }
                    inner()
                }
            },
        )
    }
}

/** Six code cells driven by one hidden text field (digits, paste-friendly). */
@Composable
fun OtpInput(code: String, onCodeChange: (String) -> Unit, error: Boolean = false, modifier: Modifier = Modifier) {
    val focusRequester = remember { FocusRequester() }
    Box(modifier.fillMaxWidth().height(56.dp)) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            repeat(6) { i ->
                val digit = code.getOrNull(i)?.toString().orEmpty()
                val active = i == code.length && !error
                val cellColor by animateColorAsState(
                    targetValue = if (error) TColor.dangerTint else TColor.field,
                    animationSpec = tween(durationMillis = TMotion.Duration.fast, easing = Motion.standard),
                    label = "otpCell$i",
                )
                val cellBorder by animateColorAsState(
                    targetValue = when {
                        error -> TColor.danger
                        active -> TColor.primary
                        else -> Color.Transparent
                    },
                    animationSpec = tween(durationMillis = TMotion.Duration.fast, easing = Motion.standard),
                    label = "otpBorder$i",
                )
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .background(cellColor, RoundedCornerShape(TRadius.button))
                        .border(1.5.dp, cellBorder, RoundedCornerShape(TRadius.button)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (digit.isNotEmpty()) {
                        Text(digit, style = TText.heading.copy(color = if (error) TColor.danger else TColor.text))
                    }
                }
            }
        }
        BasicTextField(
            value = code,
            onValueChange = { onCodeChange(it.filter(Char::isDigit).take(6)) },
            singleLine = true,
            textStyle = TText.body.copy(color = Color.Transparent),
            cursorBrush = SolidColor(Color.Transparent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.matchParentSize().testTag("otp_input").alpha(0.01f).focusRequester(focusRequester),
        )
        LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    }
}

/** Bars + "1/3" step counter shown on the signup steps. */
@Composable
fun StepProgress(current: Int, total: Int, modifier: Modifier = Modifier) {
    val reduced = LocalReducedMotion.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(0.55f), horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            repeat(total) { i ->
                // The active segment fills over `base` with `standard` (transform-only);
                // reduced motion jumps straight to the new value.
                val fill by animateFloatAsState(
                    targetValue = if (i < current) 1f else 0f,
                    animationSpec = if (reduced) {
                        snap<Float>()
                    } else {
                        tween<Float>(durationMillis = TMotion.Duration.base, easing = Motion.standard)
                    },
                    label = "stepFill$i",
                )
                Box(
                    Modifier.weight(1f).height(4.dp)
                        .background(TColor.border, RoundedCornerShape(TRadius.pill)),
                ) {
                    Box(
                        Modifier.fillMaxSize()
                            .graphicsLayer {
                                scaleX = fill
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            }
                            .background(TColor.primary, RoundedCornerShape(TRadius.pill)),
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text("$current/$total", style = TText.caption)
    }
}

/** Round surface button with a chevron, 44dp touch target. */
@Composable
fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.size(TTouch.min).clip(CircleShape).background(TColor.surface)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .pressFeedback(interaction)
            .semantics { contentDescription = "Back" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(width = 10.dp, height = 18.dp)) {
            val path = Path().apply {
                moveTo(size.width, 0f)
                lineTo(0f, size.height / 2f)
                lineTo(size.width, size.height)
            }
            drawPath(
                path, TColor.text,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

/** Thin line, "or", thin line. */
@Composable
fun OrDivider(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = TColor.border)
        Text("or", style = TText.caption, modifier = Modifier.padding(horizontal = TSpace.sm))
        HorizontalDivider(Modifier.weight(1f), color = TColor.border)
    }
}

/**
 * Circular icon button (calendar arrows, seat stepper, close): 44dp touch
 * target, press feedback per DESIGN.md §3.5.
 */
@Composable
fun CircleIconButton(
    icon: AppIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    background: Color = TColor.surface,
    tint: Color = TColor.text,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.size(TTouch.min).clip(CircleShape).background(background)
            .border(1.dp, if (enabled) TColor.border else Color.Transparent, CircleShape)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, enabled = enabled, onClick = onClick)
            .pressFeedback(interaction, enabled = enabled)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(icon, tint = if (enabled) tint else tint.copy(alpha = 0.35f), modifier = Modifier.size(TSpace.lg))
    }
}
