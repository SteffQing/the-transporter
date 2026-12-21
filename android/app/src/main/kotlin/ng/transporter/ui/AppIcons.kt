package ng.transporter.ui

import androidx.annotation.DrawableRes
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import ng.transporter.app.R

/**
 * The app's icons: Phosphor vectors (MIT, licence in assets/licenses) kept as
 * drawables, so there is no icon-library dependency. Filled versions mark the
 * active state.
 */
enum class AppIcon(@DrawableRes val res: Int) {
    Home(R.drawable.ic_home), HomeFill(R.drawable.ic_home_fill),
    Trips(R.drawable.ic_ticket), TripsFill(R.drawable.ic_ticket_fill),
    Profile(R.drawable.ic_smiley), ProfileFill(R.drawable.ic_smiley_fill),
    Search(R.drawable.ic_search), Swap(R.drawable.ic_swap), Megaphone(R.drawable.ic_megaphone),
    ChevronLeft(R.drawable.ic_caret_left), ChevronRight(R.drawable.ic_caret_right), Back(R.drawable.ic_arrow_left),
    Car(R.drawable.ic_car), Clock(R.drawable.ic_clock), Pin(R.drawable.ic_map_pin),
    Plus(R.drawable.ic_plus), Minus(R.drawable.ic_minus), Close(R.drawable.ic_close), Check(R.drawable.ic_check),
    CheckCircle(R.drawable.ic_check_circle), Star(R.drawable.ic_star), Lightning(R.drawable.ic_lightning),
    Verified(R.drawable.ic_seal_check), SteeringWheel(R.drawable.ic_steering_wheel),
    PushPin(R.drawable.ic_push_pin), Swipe(R.drawable.ic_hand_swipe),
    Navigation(R.drawable.ic_navigation), Backspace(R.drawable.ic_backspace),
}

@Composable
fun AppIcon(icon: AppIcon, tint: Color, modifier: Modifier = Modifier) {
    Icon(painterResource(icon.res), contentDescription = null, tint = tint, modifier = modifier)
}
