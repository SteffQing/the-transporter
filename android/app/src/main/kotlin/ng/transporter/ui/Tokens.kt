// Generated from packages/tokens/tokens.json. Do not edit by hand: change tokens.json and run `npm run build` there.
package ng.transporter.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

object TColor {
    val primary = Color(0xFF1A5FE0)
    val onPrimary = Color(0xFFFFFFFF)
    val text = Color(0xFF0B1B33)
    val textMuted = Color(0xFF5B6678)
    val background = Color(0xFFFFFFFF)
    val surface = Color(0xFFF3F6FA)
    val field = Color(0xFFFAFAFA)
    val border = Color(0xFFDDE3EC)
    val success = Color(0xFF0B7A44)
    val danger = Color(0xFFC62F2F)
    val mapPoint = Color(0xFF0B6E4F)
    val mapDriver = Color(0xFF1E63E9)
    val primaryTint = Color(0xFFE8EFFC)
    val successTint = Color(0xFFE7F2EC)
    val dangerTint = Color(0xFFF9EAEA)
    val textMutedTint = Color(0xFFEFF0F2)
}

object TGradient {
    val brand = listOf(Color(0xFF1A5FE0), Color(0xFF1753C7))
    val glow = listOf(Color(0xFF2365E2), Color(0xFF7BA4F2))
}

data class TypeToken(val size: Float, val weight: FontWeight, val lineHeight: Float)

object TType {
    val display = TypeToken(56f, FontWeight(700), 1.05f)
    val title = TypeToken(36f, FontWeight(700), 1.15f)
    val heading = TypeToken(28f, FontWeight(700), 1.2f)
    val time = TypeToken(28f, FontWeight(700), 1.1f)
    val price = TypeToken(24f, FontWeight(700), 1.1f)
    val bodyStrong = TypeToken(16f, FontWeight(600), 1.4f)
    val lead = TypeToken(18f, FontWeight(400), 1.55f)
    val body = TypeToken(16f, FontWeight(400), 1.5f)
    val caption = TypeToken(14f, FontWeight(400), 1.4f)
}

object TRadius {
    val card = 16.dp
    val button = 12.dp
    val pill = 999.dp
}

object TSpace {
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val screen = 20.dp
    val lg = 24.dp
    val xl = 32.dp
}

object TSize {
    val introIllustrationHeight = 300.dp
}

object TTouch {
    val min = 44.dp
    val primaryButton = 52.dp
}

object TMotion {
    object Duration {
        /** Press feedback, checkbox/switch toggle */
        const val instant = 80
        /** Press feedback duration */
        const val press = 150
        /** Hover, focus ring, chip select, tooltip */
        const val fast = 160
        /** Hover transition duration */
        const val hover = 200
        /** Component enter/exit, dropdown, toast (alias: reveal) */
        const val base = 240
        /** Alias of duration.base for reveal animations */
        const val reveal = 240
        /** Route/screen transitions, bottom sheet */
        const val slow = 360
        /** Layout transitions */
        const val layout = 400
        /** Onboarding step reveals, celebratory confirmations */
        const val deliberate = 520
        /** Skeleton shimmer loop (the one allowed linear animation) */
        const val shimmer = 1600
        /** Used when prefers-reduced-motion is active */
        const val reduced = 1
    }

    object Ease {
        /** Default for enter + move */
        val standard = listOf(0.2f, 0f, 0f, 1f)
        /** Elements leaving the screen */
        val exit = listOf(0.4f, 0f, 1f, 1f)
        /** Hero moments, onboarding reveals */
        val emphasized = listOf(0.05f, 0.7f, 0.1f, 1f)
        /** Positional transitions, reveals */
        val outExpo = listOf(0.23f, 1f, 0.32f, 1f)
        /** Layout transitions, header CTA */
        val inOutCubic = listOf(0.645f, 0.045f, 0.355f, 1f)
        /** Press and scale feedback */
        val outQuad = listOf(0.25f, 0.46f, 0.45f, 0.94f)
    }

    object Spring {
        /** Spring stiffness for gestures (drag-to-dismiss, sheet snap, gesture release) */
        const val stiffness = 320f
        /** Spring damping for gestures (drag-to-dismiss, sheet snap, gesture release) */
        const val damping = 32f
        /** Spring mass for gestures (drag-to-dismiss, sheet snap, gesture release) */
        const val mass = 1f
    }

    object Distance {
        /** Reveal travel distance in px */
        val reveal = 48.dp
        /** Minimum reveal distance in px */
        val revealMin = 24.dp
    }

    object Lift {
        /** Hover lift in px */
        val hover = 5.dp
    }

    object Scale {
        /** Hover scale factor */
        const val hover = 1.025f
        /** Press scale factor */
        const val press = 0.98f
        /** Popover / modal enter scale (0.96 -> 1) */
        const val modal = 0.96f
    }

    object Reveal {
        /** Maximum total reveal time in ms */
        const val maxTotal = 520
    }

    /** Stagger interval between revealed children in ms */
    const val stagger = 40

    /** Parallax multiplier of scroll delta */
    const val parallax = 0.15f
}

const val FONT_FAMILY = "Inter"
