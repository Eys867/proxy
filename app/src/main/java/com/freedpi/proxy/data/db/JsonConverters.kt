package com.freedpi.proxy.data.db

import androidx.room.TypeConverter
import org.json.JSONArray

/** Room converters for list columns and JSON-backed strings. */
class JsonConverters {

    @TypeConverter
    fun fromStringList(value: List<String>?): String =
        JSONArray(value ?: emptyList<String>()).toString()

    @TypeConverter
    fun toStringList(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(value)
            buildList(array.length()) {
                for (index in 0 until array.length()) {
                    val item = array.optString(index, "")
                    if (item.isNotEmpty()) add(item)
                }
            }
        }.getOrDefault(emptyList())
    }
}
