package com.example.techcalc.cam.core

import org.json.JSONArray
import org.json.JSONObject

/** Позиция инструмента относительно оси вращения детали. */
enum class ToolPosition {
    /** Перед осью вращения (стандартный токарный резец). */
    Front,
    /** За осью вращения (задний токарный резец / back tool). */
    Back,
    /** Осевой инструмент (сверло, фреза, шпиндель). */
    Axial,
}

/** Одна строка карты наладки: инструмент в позиции револьвера. */
data class SetupToolEntry(
    val turretPosition: Int,
    val geometryOffset: Int,
    val wearOffset: Int,
    val label: String,
    /** ISO-код державки из модуля Tool (пусто — взять активную пару). */
    val holderIso: String = "",
    /** ISO-код пластины из модуля Insert (пусто — взять активную пару). */
    val insertIso: String = "",
    /** Номер активной режущей кромки пластины (1..10). 0 = осевой инструмент. В G-код не выводится. */
    val edgeNumber: Int = 1,
    /** Позиция инструмента относительно оси вращения. */
    val toolPosition: ToolPosition = ToolPosition.Front,
)

/**
 * Карта наладки инструментов (список инструментов по позициям револьвера).
 *
 * Нужна, когда на разные контуры/детали идут разные инструменты: в УП
 * выводятся T-коды из карты, а не один «текущий» инструмент.
 */
data class ToolSetupMap(
    val entries: List<SetupToolEntry> = emptyList(),
) {
    fun add(entry: SetupToolEntry): ToolSetupMap {
        val list = entries.filterNot { it.turretPosition == entry.turretPosition }.toMutableList()
        list.add(entry)
        return copy(entries = list.sortedBy { it.turretPosition })
    }

    fun remove(turretPosition: Int): ToolSetupMap =
        copy(entries = entries.filterNot { it.turretPosition == turretPosition })

    fun byPosition(pos: Int): SetupToolEntry? = entries.firstOrNull { it.turretPosition == pos }

    /** Обновить сборку (державка/пластина) у строки с указанной позицией. */
    fun withAssembly(pos: Int, holderIso: String?, insertIso: String?): ToolSetupMap {
        val e = byPosition(pos) ?: return this
        return add(
            e.copy(
                holderIso = holderIso ?: e.holderIso,
                insertIso = insertIso ?: e.insertIso,
            )
        )
    }

    /** Все ISO-коды державок, задействованные в карте. */
    fun holders(): Set<String> = entries.map { it.holderIso }.filter { it.isNotBlank() }.toSet()

    /** Обновить номер активной кромки у строки с указанной позицией. */
    fun withEdge(pos: Int, edge: Int): ToolSetupMap {
        val e = byPosition(pos) ?: return this
        return add(e.copy(edgeNumber = edge.coerceIn(0, 10)))
    }

    /** Обновить позицию инструмента у строки с указанной позицией. */
    fun withToolPosition(pos: Int, position: ToolPosition): ToolSetupMap {
        val e = byPosition(pos) ?: return this
        return add(e.copy(toolPosition = position))
    }

    /** Строка T-кода: T0404. */
    fun tCode(entry: SetupToolEntry): String =
        String.format(java.util.Locale.US, "T%02d%02d", entry.turretPosition, entry.geometryOffset)

    companion object {
        fun fromJson(json: String): ToolSetupMap {
            if (json.isBlank()) return ToolSetupMap()
            val arr = JSONArray(json)
            val out = mutableListOf<SetupToolEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val pos = o.optInt("turretPosition", 1)
                out.add(
                    SetupToolEntry(
                        turretPosition = pos,
                        geometryOffset = o.optInt("geometryOffset", pos),
                        wearOffset = o.optInt("wearOffset", pos + 10),
                        label = o.optString("label", "T$pos"),
                        holderIso = o.optString("holderIso", ""),
                        insertIso = o.optString("insertIso", ""),
                        edgeNumber = o.optInt("edgeNumber", 1).coerceIn(0, 10),
                        toolPosition = try {
                            ToolPosition.valueOf(o.optString("toolPosition", "Front"))
                        } catch (_: IllegalArgumentException) {
                            ToolPosition.Front
                        },
                    )
                )
            }
            return ToolSetupMap(out.sortedBy { it.turretPosition })
        }

        fun toJson(map: ToolSetupMap): String {
            val arr = JSONArray()
            map.entries.forEach { e ->
                arr.put(
                    JSONObject().apply {
                        put("turretPosition", e.turretPosition)
                        put("geometryOffset", e.geometryOffset)
                        put("wearOffset", e.wearOffset)
                        put("label", e.label)
                        put("holderIso", e.holderIso)
                        put("insertIso", e.insertIso)
                        put("edgeNumber", e.edgeNumber.coerceIn(0, 10))
                        put("toolPosition", e.toolPosition.name)
                    }
                )
            }
            return arr.toString()
        }
    }

    /** Записать карту в карту наладки постпроцессора. */
    fun toSetupTools(noseRadiusFor: (SetupToolEntry) -> Double = { 0.0 }): List<SetupTool> = entries.map {
        SetupTool(
            turretPosition = it.turretPosition,
            assemblyId = "T${it.turretPosition}",
            label = it.label,
            gaugeLength = 0.0,
            offsetNo = it.geometryOffset,
            wearOffsetNo = it.wearOffset,
            noseRadius = noseRadiusFor(it),
        )
    }
}
