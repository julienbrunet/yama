package fr.jbrunet.yama.data.repository

import fr.jbrunet.yama.data.remote.GeocodingApi
import fr.jbrunet.yama.data.remote.GeocodingDto
import fr.jbrunet.yama.domain.Place

/** [language]: app language (not the system one) for geocoding results. */
class PlaceRepository(
    private val api: GeocodingApi,
    private val language: () -> String = { java.util.Locale.getDefault().language },
) {

    suspend fun search(query: String): List<Place> =
        if (query.trim().length < 2) emptyList() else api.search(query.trim(), language = language()).toPlaces()
}

internal fun GeocodingDto.toPlaces(): List<Place> = results
    .filter {
        it.name.isNotBlank() && it.latitude.isFinite() && it.longitude.isFinite() &&
            it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0
    }
    .distinctBy { it.name.lowercase() to (kotlin.math.round(it.latitude * 100) to kotlin.math.round(it.longitude * 100)) }
    .map {
        Place(it.name, it.latitude, it.longitude, listOfNotNull(it.admin1, it.country).joinToString(", ").ifEmpty { null })
    }
