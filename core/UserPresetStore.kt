package com.example.techcalc.cam.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Пользовательские пресеты стратегий.
 *
 * Пресет = схема + порядок техник. Хранится отдельным файлом/строкой,
 * чтобы переживать перезапуск приложения.
 */
data class UserStrategyPreset(
    val id: String,
    val displayName: String,
    val schemeId: String,
    val techniqueIds: List<String>,
) {
    val isUserPreset: Boolean get() = true
}

/**
 * Хранилище пользовательских пресетов (JSON).
 *
 * Не зависит от Android Context: вызывающий передаёт путь или строку,
 * поэтому логика покрывается JVM-тестами.
 */
object UserPresetStore {

    fun toJson(presets: List<UserStrategyPreset>): String {
        val arr = JSONArray()
        presets.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("displayName", p.displayName)
                    put("schemeId", p.schemeId)
                    put("techniqueIds", JSONArray(p.techniqueIds))
                }
            )
        }
        return arr.toString()
    }

    fun fromJson(json: String): List<UserStrategyPreset> {
        if (json.isBlank()) return emptyList()
        val arr = JSONArray(json)
        val out = mutableListOf<UserStrategyPreset>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val techs = mutableListOf<String>()
            o.optJSONArray("techniqueIds")?.let { t ->
                for (k in 0 until t.length()) techs.add(t.getString(k))
            }
            out.add(
                UserStrategyPreset(
                    id = o.optString("id", "preset_$i"),
                    displayName = o.optString("displayName", "Пресет"),
                    schemeId = o.optString("schemeId", "long_layers"),
                    techniqueIds = techs,
                )
            )
        }
        return out
    }

    /** Сохранить в файл (атомарно через временный файл). */
    fun save(file: java.io.File, presets: List<UserStrategyPreset>) {
        val tmp = java.io.File(file.parentFile, file.name + ".tmp")
        tmp.writeText(toJson(presets))
        if (file.exists()) file.delete()
        tmp.renameTo(file)
    }

    /** Загрузить из файла; при ошибке — пустой список. */
    fun load(file: java.io.File): List<UserStrategyPreset> {
        if (!file.exists()) return emptyList()
        return runCatching { fromJson(file.readText()) }.getOrDefault(emptyList())
    }
}
