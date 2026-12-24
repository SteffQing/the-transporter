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
    val primaryDeep = Color(0xFF1346AB)
    val disabledFill = Color(0xFFD3DEF0)
    val disabledEdge = Color(0xFFBCCAE2)
    val disabledText = Color(0xFF40506B)
    val sun = Color(0xFFFFC32B)
    val sunTint = Color(0xFFFFF1C9)
    val coral = Color(0xFFFF8A3D)
    val coralTint = Color(0xFFFFE8D9)
    val coralInk = Color(0xFF6B3A1C)
    val skyTint = Color(0xFFE3EEFF)
    val leafTint = Color(0xFFE2F4E4)
    val leafSurface = Color(0xFFEEF7EE)
    val leafInk = Color(0xFF0B6B3C)
    val sceneSun = Color(0xFFFFD24D)
    val sceneMoon = Color(0xFFF6F1DC)
    val sceneGrass = Color(0xFFA3DB9C)
    val sceneGrassNight = Color(0xFF4F7A66)
    val mapGround = Color(0xFFCDE6D0)
    val mapWater = Color(0xFFA9D3FA)
    val mapPark = Color(0xFFB4DBB8)
    val mapWaterNight = Color(0xFF1B3350)
    val mapRoadNight = Color(0xFF4A6670)
    val mapGroundNight = Color(0xFF2C4650)
    val routeNight = Color(0xFF5E9BFF)
    val chipActive = Color(0xFFC7DDCB)
    val noteTitle = Color(0xFF6A4C00)
    val noteInk = Color(0xFF33260A)
    val noteText = Color(0xFF5B430A)
    val noteLine = Color(0xFFB98F1D)
    val noteTape = Color(0xFF9CC4FF)
    val road = Color(0xFF5C6980)
    val roadMuted = Color(0xFFC9D6EE)
    val primaryTint = Color(0xFFE8EFFC)
    val successTint = Color(0xFFE7F2EC)
    val dangerTint = Color(0xFFF9EAEA)
    val textMutedTint = Color(0xFFEFF0F2)
}

object TGradient {
    val brand = listOf(Color(0xFF1A5FE0), Color(0xFF1753C7))
    val glow = listOf(Color(0xFF2365E2), Color(0xFF7BA4F2))
    val skyDay = listOf(Color(0xFF7FBBFF), Color(0xFFCFE8FF))
    val skyNight = listOf(Color(0xFF0C1B45), Color(0xFF3B4F9C))
    val leaf = listOf(Color(0xFFEDF6EE), Color(0xFFF2F8F3))
    val note = listOf(Color(0xFFFFE98F), Color(0xFFFFDC63))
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
    val raised = 18.dp
    val tile = 20.dp
    val panel = 24.dp
    val sheet = 32.dp
    val note = 4.dp
}

object TSpace {
    val hair = 2.dp
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val screen = 20.dp
    val lg = 24.dp
    val xl = 32.dp
}

object TSize {
    val introIllustrationHeight = 300.dp
    val hairline = 1.dp
    val routeLine = 6.dp
    val routeCasing = 10.dp
    val routeAlternative = 5.dp
    val outline = 2.dp
    val homeSheetOverlap = 34.dp
    val sceneBottom = 26.dp
    val sceneGrass = 34.dp
    val sceneMaxWidth = 480.dp
    val skyOrb = 50.dp
    val skyOrbEnd = 40.dp
    val skyOrbTop = 28.dp
    val cloudWidth = 74.dp
    val cloudHeight = 24.dp
    val star = 4.dp
    val roleSwitchWidth = 212.dp
    val roleSwitchHeight = 52.dp
    val roleSwitchArt = 28.dp
    val fieldArt = 42.dp
    val fieldRow = 62.dp
    val swapButton = 46.dp
    val swapIcon = 22.dp
    val iconSmall = 16.dp
    val iconMedium = 20.dp
    val raisedButtonHeight = 56.dp
    val raisedButtonEdge = 6.dp
    val ticketArtWidth = 124.dp
    val ticketArtHeight = 84.dp
    val ticketNotch = 22.dp
    val avatar = 36.dp
    val avatarLarge = 46.dp
    val avatarHero = 84.dp
    val cameraBadge = 28.dp
    val groupIcon = 40.dp
    val rowArtWidth = 82.dp
    val rowArtHeight = 62.dp
    val rowMinHeight = 82.dp
    val emptyArtWidth = 210.dp
    val emptyArtHeight = 140.dp
    val emptyPinHeight = 76.dp
    val stepButton = 54.dp
    val seatGridHeight = 190.dp
    val paperTileHeight = 124.dp
    val consentTextMaxHeight = 360.dp
    val seatLarge = 68.dp
    val seatSmall = 56.dp
    val seatRatioHeight = 86.dp
    val seatRatioHeightSmall = 72.dp
    val hintArtWidth = 76.dp
    val hintArtHeight = 56.dp
    val dayHeight = 72.dp
    val noteHeight = 208.dp
    val noteLift = 10.dp
    val noteTapeWidth = 104.dp
    val noteTapeHeight = 26.dp
    val codeBoxWidth = 58.dp
    val codeBoxHeight = 62.dp
    val keyHeight = 54.dp
    val roadSeatWidth = 44.dp
    val roadSeatHeight = 56.dp
    val dayRowPitch = 86.dp
    val bottomBarHeight = 68.dp
    val bottomBarClearance = 104.dp
    val navIcon = 24.dp
    val livingMapHeight = 270.dp
    val rideArtWidth = 92.dp
    val rideArtHeight = 70.dp
    val rideCardMinHeight = 96.dp
    val rideCardOutline = 3.dp
    val tripCircle = 66.dp
    val tripArtWidth = 60.dp
    val tripArtHeight = 56.dp
    val tripRowMinHeight = 88.dp
    val sheetArtWidth = 220.dp
    val sheetArtHeight = 170.dp
    val mapPinWidth = 30.dp
    val mapPadding = 28.dp
    val mapNumber = 40.dp
    val mapMe = 24.dp
    val searchMapHeight = 330.dp
    val choosePinWidth = 56.dp
    val choosePinHeight = 82.dp
    val placeArtWidth = 58.dp
    val placeArtHeight = 50.dp
    val numberBadge = 28.dp
    val roadMaxHeight = 440.dp
    val sheetTop = 28.dp
    val logo = 92.dp
    val launchArtWidth = 190.dp
    val launchArtHeight = 160.dp
    val roleArtWidth = 88.dp
    val roleArtHeight = 74.dp
    val dotWidth = 24.dp
    val dot = 8.dp
    val liveMapHeight = 200.dp
    val typeArtHeight = 56.dp
    val mapVehicleWidth = 56.dp
    val mapTopInset = 72.dp
    val roadBarHeight = 26.dp
    val roadLine = 3.dp
    val stampBorder = 4.dp
    val waitDot = 11.dp
    val roadCarWidth = 96.dp
    val roadCarHeight = 56.dp
    val shadowSmall = 4.dp
    val shadowLarge = 12.dp
}

object TTouch {
    val min = 44.dp
    val primaryButton = 52.dp
}

object TArt {
    const val sceneRatio = 0.921f
    const val sceneSolid = 0.58f
    const val discFill = 0.82f
    const val roadTall = 0.5f
    const val roadMid = 0.385f
    const val roadLow = 0.21f
    const val roadPanorama = 1.0465f
    const val roadCarWidth = 0.452f
    const val roadCarHeight = 0.339f
    const val roadCarLeft = 0.24f
    const val roadCarStop = 0.215f
    const val roadCarUp = 0.095f
    const val roadCarUpEnd = 0.062f
    const val nightBrightness = 0.6f
    const val nightSaturation = 0.8f
    const val restingAlpha = 0.35f
    const val staleAlpha = 0.45f
    const val pulseScale = 2.4f
    const val pastAlpha = 0.7f
    const val pastSaturation = 0.15f
    const val stampTilt = -12f
    const val stampFrom = 2.6f
    const val noteTilt = -1.6f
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
        /** The car driving off before Home rises, and the logo opening onto the road */
        const val leave = 700
        /** Onboarding step reveals, celebratory confirmations */
        const val deliberate = 520
        /** Half a gentle illustration loop (a pin bobbing). Off with reduced motion */
        const val float = 1800
        /** The vehicle's loop along the route on the living map. Off with reduced motion */
        const val journey = 9000
        /** One breath of the live dot while a driver's position is fresh. Off with reduced motion */
        const val pulse = 1400
        /** Calendar travel time per day moved, on top of base */
        const val dayStep = 190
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
        /** Spring stiffness for playful taps; overshoots a little */
        const val playfulStiffness = 380f
        /** Spring damping for playful taps; overshoots a little */
        const val playfulDamping = 21f
    }

    object Distance {
        /** Reveal travel distance in px */
        val reveal = 48.dp
        /** Minimum reveal distance in px */
        val revealMin = 24.dp
        /** How far a looping illustration drifts */
        val float = 6.dp
        /** Vertical shift when switching between Ride and Drive */
        val roleShift = 8.dp
        /** How far the sticky note is dragged before it comes off */
        val peel = 80.dp
        /** Sideways shake of a wrong boarding code */
        val shake = 8.dp
        /** Date and Seats hop once when a route has been picked */
        val hop = 10.dp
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
        /** Start scale of a seat popping in */
        const val popIn = 0.2f
        /** Vehicle art on the selected ride card */
        const val selected = 1.12f
        /** Peak of the active bottom-bar icon's hop */
        const val hop = 1.15f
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
