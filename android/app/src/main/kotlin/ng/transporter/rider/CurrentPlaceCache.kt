package ng.transporter.rider

import android.content.Context
import kotlinx.serialization.json.Json
import ng.transporter.model.PlaceResult

/**
 * Remembers the rider's last reverse-geocoded current place ("Zariagi · Town ·
 * Kogi") so the location screen opens on their actual place instead of a
 * generic "Current location" row, and revalidates it when a GPS fix arrives.
 */
interface CurrentPlaceCache {
    fun load(): PlaceResult?
    fun save(place: PlaceResult)
}

/** SharedPreferences-backed cache; nothing leaves the device. */
class PrefsCurrentPlaceCache(context: Context) : CurrentPlaceCache {
    private val prefs = context.getSharedPreferences("location", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): PlaceResult? = prefs.getString(KEY, null)?.let { raw ->
        runCatching { json.decodeFromString(PlaceResult.serializer(), raw) }.getOrNull()
    }

    override fun save(place: PlaceResult) {
        prefs.edit().putString(KEY, json.encodeToString(PlaceResult.serializer(), place)).apply()
    }

    private companion object {
        const val KEY = "current_place"
    }
}
