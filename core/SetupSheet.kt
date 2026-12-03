package com.example.techcalc.cam.core

import org.json.JSONObject

/**
 * Карта наладки — документ, привязывающий инструментальные сборки
 * к конкретным деталям и станкам.
 * Генерируется один раз на деталь/заказ, меняется при переналадке.
 */
data class SetupSheet(
    /** Имя детали */
    val partName: String,
    /** Номер программы */
    val programNumber: Int,
    /** Версия карты наладки */
    val revision: Int,
    /** Дата создания */
    val date: String,
    /** ID станка (ссылка на MachineProfile) */
    val machineProfileId: String,
    /** Список инструментов в револьвере */
    val tools: List<SetupTool> = emptyList(),
    /** Базовые точки отсчёта */
    val reference: SetupReference = SetupReference(),
    /** Параметры заготовки */
    val stock: StockInfo = StockInfo(),
    /** Примечания */
    val notes: String = "",

    /** Включить коррекцию радиуса инструмента (G41/G42/G40) */
    val useToolCompensation: Boolean = false,
    /** Сторона коррекции (внаружа → G42, расточка → G41) */
    val compensationSide: CompensationSide = CompensationSide.Right,
)

/** Сторона коррекции радиуса инструмента. */
enum class CompensationSide(val gCode: String) {
    /** Слева от пути (расточка) */
    Left("G41"),
    /** Справа от пути (наружная) */
    Right("G42"),
}

/** Инструмент в конкретной позиции револьвера */
data class SetupTool(
    /** Позиция в револьвере (1-8) */
    val turretPosition: Int,
    /** Ссылка на сборку в каталоге */
    val assemblyId: String,
    /** Метка для наладчика (читаемое название) */
    val label: String,
    /** Вылет державки (мм) */
    val gaugeLength: Double,
    /** Номер геометрического корректора */
    val offsetNo: Int,
    /** Номер корректора износа */
    val wearOffsetNo: Int,
    /** Радиус вершины пластины rε, мм (для G41/G42 и справочника наладчика) */
    val noseRadius: Double = 0.0,
    /** Минимальный диаметр (для расточных) */
    val minBore: Double? = null,
    /** Максимальный диаметр (для наружных) */
    val maxDia: Double? = null,
    /** Примечания */
    val notes: String = "",
)

/** Базовые точки отсчёта */
data class SetupReference(
    /** Смещение детали (G54, G55...) */
    val workOffset: String = "G54",
    /** Референс по X (центр оси) */
    val xReference: String = "ОСЬ",
    /** Референс по Z (правый торец) */
    val zReference: String = "ПРАВЫЙ ТОРЕЦ",
)

/** Информация о заготовке */
data class StockInfo(
    /** Диаметр прутка (мм) */
    val diameter: Double = 65.0,
    /** Длина прутка (мм) */
    val length: Double = 120.0,
    /** Смещение торца заготовки относительно Z0 */
    val kOffset: Double = 0.0,
    /** Внутренний диаметр (для труб) */
    val innerDiameter: Double? = null,
    /** Материал */
    val material: String = "",
    /** Припуск на заднем торце (только для станков с субшпинделем, G1900 W) */
    val width: Double = 0.0,
)

/**
 * Маппинг операций на отображаемые названия.
 * NC-вывод — транслит, UI — кириллица.
 */
object OperationDisplay {
    private val displayMap = mapOf(
        "outer_roughing" to DisplayNames("ЧЕРНОВОЙ ПРОХОДНОЙ", "CHERNOVOY PROHODNOY"),
        "outer_finishing" to DisplayNames("ЧИСТОВОЕ ТОЧЕНИЕ", "CHISTOVOE TOCHENIE"),
        "step_ladder_shoulder" to DisplayNames("ОБРАБОТКА УСТУПОВ (лестница)", "OBRABOTKA USTUPOV"),
        "prime_turning" to DisplayNames("PRIME-ТОЧЕНИЕ", "PRIME TOCHENIE"),
        "inner_roughing" to DisplayNames("ЧЕРНОВОЕ РАСТОЧИВАНИЕ", "CHERNOVOE RASTOCHENIE"),
        "inner_finishing" to DisplayNames("ЧИСТОВОЕ РАСТОЧИВАНИЕ", "CHISTOVOE RASTOCHENIE"),
        "grooving_multiple" to DisplayNames("ТОЧЕНИЕ КАНАВКИ", "TOCHENIE KANAVKI"),
        "grooving_parting" to DisplayNames("ОТРЕЗКА", "OTREZKA"),
        "face_grooving" to DisplayNames("ТОРЦЕВАЯ КАНАВКА", "TORCEVAYA KANAVKA"),
        "threading_g76" to DisplayNames("НАРЕЗАНИЕ РЕЗЬБЫ", "NAREZANIE REZBY"),
        "threading_worm" to DisplayNames("ОБРАБОТКА ШНЕКА", "OBRABOTKA SHNEKA"),
        "threading_multi_start" to DisplayNames("МНОГОЗАХОДНАЯ РЕЗЬБА", "MNIGOZAKHODNAYA REZBYA"),
        "drilling_peck" to DisplayNames("СВЕРЛЕНИЕ", "SVERLENIE"),
        "face_drilling" to DisplayNames("ТОРЦЕВОЕ СВЕРЛЕНИЕ", "TORCEVOE SVERLENIE"),
        "deep_drill_hpc" to DisplayNames("ГЛУБОКОЕ СВЕРЛЕНИЕ", "GLUBOKOE SVERLENIE"),
        "boring_inside_out" to DisplayNames("РАСТОЧКА (изнутри-наружу)", "RASTOCHKA INSIDE_OUT"),
        "boring_anti_bellmouth" to DisplayNames("РАСТОЧКА (anti-bell-mouth)", "RASTOCHKA ANTI_BELLMOUTH"),
    )

    /** Название для отображения в UI (кириллица) */
    fun ru(operationKey: String): String = displayMap[operationKey]?.ru ?: operationKey

    /** Название для G-кода (транслит латиницей) */
    fun nc(operationKey: String): String = displayMap[operationKey]?.nc ?: operationKey.uppercase()

    /** Все ключи */
    fun keys(): Set<String> = displayMap.keys
}

/** Пары названий */
data class DisplayNames(
    val ru: String,
    val nc: String,
)

/**
 * Серийный код SetupSheet для SharedPreferences
 */
object SetupSheetSerializer {
    fun toJSON(sheet: SetupSheet): String {
        val obj = org.json.JSONObject()
        obj.put("partName", sheet.partName)
        obj.put("programNumber", sheet.programNumber)
        obj.put("revision", sheet.revision)
        obj.put("date", sheet.date)
        obj.put("machineProfileId", sheet.machineProfileId)
        obj.put("useToolCompensation", sheet.useToolCompensation)
        obj.put("compensationSide", sheet.compensationSide.name)
        obj.put("stock", org.json.JSONObject().apply {
            put("diameter", sheet.stock.diameter)
            put("length", sheet.stock.length)
            put("kOffset", sheet.stock.kOffset)
            sheet.stock.innerDiameter?.let { put("innerDiameter", it) }
            put("material", sheet.stock.material)
            // faceAllowance НЕ сериализуется: единственный источник — ContourEditorSettings.
        })
        obj.put("reference", org.json.JSONObject().apply {
            put("workOffset", sheet.reference.workOffset)
            put("xReference", sheet.reference.xReference)
            put("zReference", sheet.reference.zReference)
        })

        val toolsArr = org.json.JSONArray()
        sheet.tools.forEach { tool ->
            toolsArr.put(org.json.JSONObject().apply {
                put("turretPosition", tool.turretPosition)
                put("assemblyId", tool.assemblyId)
                put("label", tool.label)
                put("gaugeLength", tool.gaugeLength)
                put("offsetNo", tool.offsetNo)
                put("wearOffsetNo", tool.wearOffsetNo)
                put("noseRadius", tool.noseRadius)
                tool.minBore?.let { put("minBore", it) }
                tool.maxDia?.let { put("maxDia", it) }
                put("notes", tool.notes)
            })
        }
        obj.put("tools", toolsArr)
        return obj.toString()
    }

    fun fromJSON(json: String): SetupSheet {
        val root = JSONObject(json)
        val tools = mutableListOf<SetupTool>()
        root.optJSONArray("tools")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                tools.add(SetupTool(
                    turretPosition = obj.optInt("turretPosition"),
                    assemblyId = obj.optString("assemblyId"),
                    label = obj.optString("label"),
                    gaugeLength = obj.optDouble("gaugeLength"),
                    offsetNo = obj.optInt("offsetNo"),
                    wearOffsetNo = obj.optInt("wearOffsetNo"),
                    noseRadius = obj.optDouble("noseRadius", 0.0),
                    minBore = obj.optDouble("minBore", -1.0).takeIf { d -> d > 0.0 },
                    maxDia = obj.optDouble("maxDia", -1.0).takeIf { d -> d > 0.0 },
                    notes = obj.optString("notes"),
                ))
            }
        }

        val stockObj = root.optJSONObject("stock") ?: JSONObject()
        val stock = StockInfo(
            diameter = stockObj.optDouble("diameter", 65.0),
            length = stockObj.optDouble("length", 120.0),
            kOffset = stockObj.optDouble("kOffset", 0.0),
            innerDiameter = stockObj.optDouble("innerDiameter", -1.0).takeIf { d -> d > 0.0 },
            material = stockObj.optString("material", ""),
        )

        val refObj = root.optJSONObject("reference") ?: JSONObject()
        val reference = SetupReference(
            workOffset = refObj.optString("workOffset", "G54"),
            xReference = refObj.optString("xReference", "ОСЬ"),
            zReference = refObj.optString("zReference", "ПРАВЫЙ ТОРЕЦ"),
        )

        return SetupSheet(
            partName = root.optString("partName", "PART"),
            programNumber = root.optInt("programNumber", 1000),
            revision = root.optInt("revision", 1),
            date = root.optString("date", ""),
            machineProfileId = root.optString("machineProfileId", ""),
            tools = tools,
            reference = reference,
            stock = stock,
            notes = root.optString("notes", ""),
            useToolCompensation = root.optBoolean("useToolCompensation", false),
            compensationSide = try {
                CompensationSide.valueOf(root.optString("compensationSide", "Right"))
            } catch (_: IllegalArgumentException) {
                CompensationSide.Right
            },
        )
    }
}
