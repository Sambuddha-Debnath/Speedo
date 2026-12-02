package com.speedo.core

/** Home, Work, starred places and recent destinations. */
data class SavedPlaces(
    val home: Destination? = null,
    val work: Destination? = null,
    val favourites: List<Destination> = emptyList(),
    val recents: List<Destination> = emptyList(),
) {
    fun withRecent(d: Destination): SavedPlaces =
        copy(recents = (listOf(d) + recents.filterNot { same(it, d) }).take(MAX_RECENTS))

    fun isFavourite(d: Destination): Boolean = favourites.any { same(it, d) }

    fun toggleFavourite(d: Destination): SavedPlaces =
        if (isFavourite(d)) copy(favourites = favourites.filterNot { same(it, d) }) else copy(favourites = favourites + d)

    /**
     * Matches spoken or typed shortcuts: "home", "take me home", "go to work", "office", or the
     * name of a starred place. Returns null when the words need a real search.
     */
    fun match(query: String): Destination? {
        var q = query.trim().lowercase().replace(Regex("[.!?]+$"), "")
        for (prefix in listOf("navigate to ", "take me to ", "drive to ", "go to ", "take me ", "go ", "to ")) {
            if (q.startsWith(prefix)) q = q.removePrefix(prefix)
        }
        q = q.trim()
        return when (q) {
            "home", "my home", "house" -> home
            "work", "office", "my office", "my work" -> work
            else -> favourites.firstOrNull { it.name?.trim()?.lowercase() == q }
                ?: recents.firstOrNull { it.name?.trim()?.lowercase() == q }
        }
    }

    companion object {
        const val MAX_RECENTS = 12

        /** Same place if within about 40 m. */
        fun same(a: Destination, b: Destination): Boolean =
            GpsVehicleEstimator.haversineKm(a.lat, a.lon, b.lat, b.lon) < 0.04
    }
}
