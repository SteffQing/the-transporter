package ng.transporter.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import ng.transporter.app.R

/** The 3D artwork. Files in drawable-nodpi are already cut to the size they are shown at (3x). */
enum class Art(@DrawableRes val res: Int) {
    Home(R.drawable.art_home), Pin(R.drawable.art_pin), PinGo(R.drawable.art_pin_go),
    Calendar(R.drawable.art_calendar), Seat(R.drawable.art_seat), Wheel(R.drawable.art_wheel),
    Suitcase(R.drawable.art_suitcase), Car(R.drawable.art_car), Bus(R.drawable.art_bus),
    Quiet(R.drawable.art_quiet), Wait(R.drawable.art_wait), Away(R.drawable.art_away),
    Abuja(R.drawable.art_abuja), Lokoja(R.drawable.art_lokoja), Lagos(R.drawable.art_lagos), Town(R.drawable.art_town),
    SideCar(R.drawable.art_side_car),
    Station(R.drawable.art_station), Market(R.drawable.art_market), Junction(R.drawable.art_junction),
    IdCard(R.drawable.art_idcard), Passkey(R.drawable.art_passkey), Mail(R.drawable.art_mail), Driver(R.drawable.art_driver),
    /** One still road, three screens wide, and the car that drives along it. */
    Trip(R.drawable.art_trip), TripCar(R.drawable.art_trip_car),
    ;

    companion object {
        /** The car or the bus for the vehicle type the server names; a car when it names none (an older server). */
        fun vehicle(type: String?): Art = if (type == "bus" || type == "minibus") Bus else Car

        /** What kind of place it is, from the API's `kind`; a landmark for cities and for places without one. */
        fun forPlace(name: String, kind: String): Art = when {
            kind.startsWith("bus", ignoreCase = true) -> Station
            kind.equals("market", ignoreCase = true) -> Market
            kind.equals("junction", ignoreCase = true) -> Junction
            else -> place(name)
        }

        /** The landmark for a city we have drawn, or a small town for everywhere else. */
        fun place(city: String): Art = when {
            city.contains("abuja", ignoreCase = true) -> Abuja
            city.contains("lokoja", ignoreCase = true) -> Lokoja
            city.contains("lagos", ignoreCase = true) -> Lagos
            else -> Town
        }
    }
}

/** Artwork next to words that already say it, so it has no description of its own. */
@Composable
fun ArtImage(
    art: Art,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    colorFilter: ColorFilter? = null,
) {
    Image(painterResource(art.res), contentDescription = null, modifier = modifier, contentScale = contentScale, colorFilter = colorFilter)
}
