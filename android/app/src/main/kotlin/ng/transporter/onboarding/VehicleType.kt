package ng.transporter.onboarding

import ng.transporter.ui.Art

/** The kinds of vehicle a driver can register, and the most riders each may carry. Matches the server's list. */
enum class VehicleType(val key: String, val label: String, val maxSeats: Int, val art: Art) {
    CAR("car", "Car", 4, Art.Car),
    SUV("suv", "SUV or minivan", 7, Art.Car),
    MINIBUS("minibus", "Minibus", 18, Art.Bus),
    BUS("bus", "Bus", 60, Art.Bus),
}
