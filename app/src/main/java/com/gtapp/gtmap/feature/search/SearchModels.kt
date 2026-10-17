package com.gtapp.gtmap

import com.amap.api.services.core.PoiItem

internal fun PoiItem.toSearchResult(): SearchResultItem? {
    val point = latLonPoint ?: return null
    return SearchResultItem(
        name = title.orEmpty(),
        address = snippet.orEmpty(),
        lat = point.latitude,
        lng = point.longitude
    )
}

data class SearchResultItem(
    val name: String,
    val address: String,
    val lat: Double,
    val lng: Double
)

internal fun List<SearchResultItem>.appendUniquePlace(item: SearchResultItem): List<SearchResultItem> {
    val existingIndex = indexOfFirst { it.matchesPlace(item) }
    return if (existingIndex >= 0) {
        toMutableList().apply { this[existingIndex] = item }
    } else {
        this + item
    }
}

internal fun List<SearchResultItem>.removePlace(item: SearchResultItem): List<SearchResultItem> {
    return filterNot { it.matchesPlace(item) }
}

internal fun SearchResultItem.matchesPlace(other: SearchResultItem): Boolean {
    return lat == other.lat &&
        lng == other.lng &&
        name == other.name &&
        address == other.address
}
