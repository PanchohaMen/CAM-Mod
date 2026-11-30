package com.example.techcalc.cam.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Репозиторий осевого/вращающегося инструмента (свёрла, фрезы, метчики,
 * развёртки). Хранит сущности и умеет сериализоваться в JSON — как
 * остальные каталоги приложения.
 */
class CuttingToolRepository(initial: List<CuttingTool> = emptyList()) {

    private val tools = initial.toMutableList()

    fun all(): List<CuttingTool> = tools.toList()

    fun add(tool: CuttingTool) {
        tools.removeAll { it.id == tool.id }
        tools.add(tool)
    }

    fun remove(id: String): Boolean = tools.removeAll { it.id == id }

    fun byId(id: String): CuttingTool? = tools.firstOrNull { it.id == id }

    fun toJson(): String {
        val arr = JSONArray()
        for (t in tools) arr.put(encode(t))
        return arr.toString()
    }

    companion object {
        fun fromJson(json: String): CuttingToolRepository {
            val result = mutableListOf<CuttingTool>()
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                decode(arr.getJSONObject(i))?.let { result.add(it) }
            }
            return CuttingToolRepository(result)
        }

        private fun encode(t: CuttingTool): JSONObject = JSONObject().apply {
            put("id", t.id)
            put("name", t.name)
            put("photoPath", t.photoPath)
            when (t) {
                is CuttingTool.SolidDrill -> {
                    put("type", "solid_drill")
                    put("diameter", t.diameter)
                    put("pointAngleDeg", t.pointAngleDeg)
                    put("fluteLength", t.fluteLength)
                    put("overallLength", t.overallLength)
                    put("coating", t.coating)
                }

                is CuttingTool.IndexableDrill -> {
                    put("type", "indexable_drill")
                    put("diameter", t.diameter)
                    put("insertWidth", t.insertWidth)
                    put("maxDepth", t.maxDepth)
                }

                is CuttingTool.EndMill -> {
                    put("type", "end_mill")
                    put("diameter", t.diameter)
                    put("cornerRadius", t.cornerRadius)
                    put("fluteLength", t.fluteLength)
                    put("overallLength", t.overallLength)
                    put("flutes", t.flutes)
                    put("helixDeg", t.helixDeg)
                }

                is CuttingTool.Tap -> {
                    put("type", "tap")
                    put("nominalDiameter", t.nominalDiameter)
                    put("pitch", t.pitch)
                    put("kind", t.kind.name)
                }

                is CuttingTool.Reamer -> {
                    put("type", "reamer")
                    put("diameter", t.diameter)
                    put("fluteLength", t.fluteLength)
                    put("overallLength", t.overallLength)
                }
            }
        }

        private fun decode(o: JSONObject): CuttingTool? {
            val id = o.optString("id")
            val name = o.optString("name")
            val photo = o.optString("photoPath")
            return when (o.optString("type")) {
                "solid_drill" -> CuttingTool.SolidDrill(
                    id = id,
                    name = name,
                    diameter = o.optDouble("diameter"),
                    pointAngleDeg = o.optDouble("pointAngleDeg", 118.0),
                    fluteLength = o.optDouble("fluteLength"),
                    overallLength = o.optDouble("overallLength"),
                    coating = o.optString("coating"),
                    photoPath = photo,
                )

                "indexable_drill" -> CuttingTool.IndexableDrill(
                    id = id,
                    name = name,
                    diameter = o.optDouble("diameter"),
                    insertWidth = o.optDouble("insertWidth"),
                    maxDepth = o.optDouble("maxDepth"),
                    photoPath = photo,
                )

                "end_mill" -> CuttingTool.EndMill(
                    id = id,
                    name = name,
                    diameter = o.optDouble("diameter"),
                    cornerRadius = o.optDouble("cornerRadius"),
                    fluteLength = o.optDouble("fluteLength"),
                    overallLength = o.optDouble("overallLength"),
                    flutes = o.optInt("flutes", 3),
                    helixDeg = o.optDouble("helixDeg", 30.0),
                    photoPath = photo,
                )

                "tap" -> CuttingTool.Tap(
                    id = id,
                    name = name,
                    nominalDiameter = o.optDouble("nominalDiameter"),
                    pitch = o.optDouble("pitch"),
                    kind = TapKind.entries.firstOrNull { it.name == o.optString("kind") } ?: TapKind.Machine,
                    photoPath = photo,
                )

                "reamer" -> CuttingTool.Reamer(
                    id = id,
                    name = name,
                    diameter = o.optDouble("diameter"),
                    fluteLength = o.optDouble("fluteLength"),
                    overallLength = o.optDouble("overallLength"),
                    photoPath = photo,
                )

                else -> null
            }
        }
    }
}
