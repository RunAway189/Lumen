package dev.odinportal.lumen.core.db

import androidx.room.TypeConverter
import org.json.JSONObject

class Converters {
    @TypeConverter
    fun extrasToJson(extras: Map<String, String>): String = JSONObject(extras).toString()

    @TypeConverter
    fun jsonToExtras(json: String): Map<String, String> {
        val obj = JSONObject(json)
        return obj.keys().asSequence().associateWith { obj.getString(it) }
    }
}
