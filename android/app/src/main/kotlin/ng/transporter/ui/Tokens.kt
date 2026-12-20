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

object TTouch {
    val min = 44.dp
    val primaryButton = 52.dp
}

const val FONT_FAMILY = "Inter"
