/**
 * 家/公司/常用地点持久化。
 *
 * 边界：设置持久化；供业务层调用。
 */
package com.gtapp.gtmap.data.settings

import android.content.Context
import com.gtapp.gtmap.SearchResultItem
import org.json.JSONArray
import org.json.JSONObject

/** Home/company/frequent saved places, isolated from general app settings. */
object PlaceSettings {
    private const val KEY_SAVED_HOME_PLACE = "saved_home_place"
    private const val KEY_SAVED_COMPANY_PLACES = "saved_company_places"
    private const val KEY_SAVED_FREQUENT_PLACES = "saved_frequent_places"

    fun getHomePlace(context: Context): SearchResultItem? {
        val raw = context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SAVED_HOME_PLACE, null)
            ?: return null
        return raw.toSearchResultItemOrNull()
    }

    fun setHomePlace(context: Context, item: SearchResultItem?) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SAVED_HOME_PLACE, item?.toJsonString())
            .apply()
    }

    fun getCompanyPlaces(context: Context): List<SearchResultItem> {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SAVED_COMPANY_PLACES, "[]")
            .orEmpty()
            .toSearchResultItemList()
    }

    fun setCompanyPlaces(context: Context, items: List<SearchResultItem>) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SAVED_COMPANY_PLACES, items.toJsonArrayString())
            .apply()
    }

    fun getFrequentPlaces(context: Context): List<SearchResultItem> {
        return context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SAVED_FREQUENT_PLACES, "[]")
            .orEmpty()
            .toSearchResultItemList()
    }

    fun setFrequentPlaces(context: Context, items: List<SearchResultItem>) {
        context.getSharedPreferences(GT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SAVED_FREQUENT_PLACES, items.toJsonArrayString())
            .apply()
    }
}

private fun SearchResultItem.toJsonString(): String {
    return JSONObject()
        .put("name", name)
        .put("address", address)
        .put("lat", lat)
        .put("lng", lng)
        .toString()
}

private fun List<SearchResultItem>.toJsonArrayString(): String {
    return JSONArray().apply {
        forEach { item ->
            put(JSONObject(item.toJsonString()))
        }
    }.toString()
}

private fun String.toSearchResultItemOrNull(): SearchResultItem? {
    return runCatching {
        val json = JSONObject(this)
        SearchResultItem(
            name = json.optString("name"),
            address = json.optString("address"),
            lat = json.optDouble("lat"),
            lng = json.optDouble("lng"),
        )
    }.getOrNull()
}

private fun String.toSearchResultItemList(): List<SearchResultItem> {
    return runCatching {
        val array = JSONArray(this)
        buildList {
            for (index in 0 until array.length()) {
                val json = array.optJSONObject(index) ?: continue
                add(
                    SearchResultItem(
                        name = json.optString("name"),
                        address = json.optString("address"),
                        lat = json.optDouble("lat"),
                        lng = json.optDouble("lng"),
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}
