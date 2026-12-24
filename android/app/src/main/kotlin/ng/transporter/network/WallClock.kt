package ng.transporter.network

/** The time now in ms since the epoch. An interface so tests can move time by hand. */
fun interface WallClock {
    fun nowMs(): Long

    companion object {
        val Device = WallClock { java.lang.System.currentTimeMillis() }
    }
}
