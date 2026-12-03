package com.example.techcalc.cam.core

import org.json.JSONObject

/**
 * Профиль станка — единственный источник станко-специфичных данных.
 * M-коды, возможности, лимиты, модель ошибок — всё здесь.
 * Новый станок = новый YAML, ноль изменений в коде.
 */
data class MachineProfile(
    /** Уникальный ID профиля */
    val id: String,
    /** Производитель */
    val vendor: String,
    /** Тип контроллера */
    val controller: String,
    /** Версия профиля */
    val version: String = "1.0",

    /** Программирование X: по диаметру (стандарт токарных CNC) или по радиусу */
    val xProgramming: XProgramming = XProgramming.Diameter,

    /** Таблица M-кодов */
    val mCodes: List<MCodedef> = emptyList(),

    /** Возможности станка */
    val capabilities: Capabilities = Capabilities(),

    /** Модель ошибок станка (конусность, термодрейф, отжим) */
    val errorModel: ErrorModel = ErrorModel(),

    /** Настройки циклов */
    val cycles: CycleSettings = CycleSettings(),

    /** Дефолтный режим вывода */
    val defaults: Defaults = Defaults(),
)

/** Определение M-кода */
data class MCodedef(
    /** Код (M03, M08, M74...) */
    val code: String,
    /** Описание */
    val name: String,
    /** Группа — стратегия ссылается на группу, а не на код */
    val group: MCodeGroup,
    /** Критичность: без этой группы операция запрещена */
    val critical: Boolean = false,
    /** Fallback: альтернативный код если основной недоступен */
    val fallback: String? = null,
    /** Примечание */
    val note: String? = null,
    /** Параметры (например сторона зажима) */
    val params: Map<String, String>? = null,
)

/** Категория M-кодов (для группировки в редакторе). */
enum class MCodeCategory(val displayName: String) {
    SPINDLE("Главный шпиндель"),
    LIVE_TOOL("Приводной инструмент"),
    C_AXIS("Ось C и тормоза"),
    CHUCK("Патрон (кулачки)"),
    TAILSTOCK("Задняя бабка"),
    COOLANT("СОЖ и обдув"),
    AUTOMATION("Автоматика"),
}

/**
 * Группа M-кода с человекочитаемым названием и кодом по умолчанию.
 *
 * Список составлен под SMEC/Fanuc БЕЗ субшпинделя и оси Y
 * (есть ось C, приводной инструмент, задняя бабка).
 */
enum class MCodeGroup(
    val key: String,
    val displayName: String,
    val category: MCodeCategory,
    val defaultCode: String,
) {
    // 1. Главный шпиндель
    SpindleForward("spindle_forward", "Шпиндель вперёд (CW)", MCodeCategory.SPINDLE, "M03"),
    SpindleReverse("spindle_reverse", "Шпиндель назад (CCW)", MCodeCategory.SPINDLE, "M04"),
    SpindleOff("spindle_off", "Шпиндель стоп", MCodeCategory.SPINDLE, "M05"),
    SpindleOrient("spindle_orient", "Ориентация шпинделя (P)", MCodeCategory.SPINDLE, "M19"),

    // 2. Приводной инструмент
    LiveToolForward("live_tool_forward", "Приводной инструмент вперёд", MCodeCategory.LIVE_TOOL, "M13"),
    LiveToolReverse("live_tool_reverse", "Приводной инструмент назад", MCodeCategory.LIVE_TOOL, "M14"),
    LiveToolOff("live_tool_off", "Приводной инструмент стоп", MCodeCategory.LIVE_TOOL, "M15"),
    LiveToolOrient("live_tool_orient", "Ориентация приводного шпинделя", MCodeCategory.LIVE_TOOL, "M39"),

    // 3. Ось C и тормоза
    CAxisConnect1("c_axis_connect_1", "Подключить ось C (1)", MCodeCategory.C_AXIS, "M44"),
    CAxisConnect2("c_axis_connect_2", "Подключить ось C (2)", MCodeCategory.C_AXIS, "M45"),
    CAxisDisconnect("c_axis_disconnect", "Отключить ось C", MCodeCategory.C_AXIS, "M46"),
    CBrakeOff("c_brake_off", "Тормоз оси C выкл", MCodeCategory.C_AXIS, "M67"),
    CBrakeOnHigh("c_brake_on_high", "Тормоз оси C вкл (высокий)", MCodeCategory.C_AXIS, "M68"),
    CBrakeOnLow("c_brake_on_low", "Тормоз оси C вкл (низкий)", MCodeCategory.C_AXIS, "M69"),

    // 4. Патрон
    ClampChuck("clamp_chuck", "Зажим кулачков", MCodeCategory.CHUCK, "M10"),
    UnclampChuck("unclamp_chuck", "Разжим кулачков", MCodeCategory.CHUCK, "M11"),
    ChuckPressure1("chuck_pressure_1", "Давление патрона №1", MCodeCategory.CHUCK, "M71"),
    ChuckPressure2("chuck_pressure_2", "Давление патрона №2", MCodeCategory.CHUCK, "M72"),

    // 5. Задняя бабка
    TailstockExtend("tailstock_extend", "Пиноль вперёд", MCodeCategory.TAILSTOCK, "M25"),
    TailstockRetract("tailstock_retract", "Пиноль назад", MCodeCategory.TAILSTOCK, "M26"),
    TailstockBaseClamp("tailstock_base_clamp", "Зажим базы бабки", MCodeCategory.TAILSTOCK, "M78"),
    TailstockBaseUnclamp("tailstock_base_unclamp", "Разжим базы бабки", MCodeCategory.TAILSTOCK, "M79"),
    TailstockPressureLow("tailstock_pressure_low", "Давление пиноли низкое", MCodeCategory.TAILSTOCK, "M325"),
    TailstockPressureHigh("tailstock_pressure_high", "Давление пиноли высокое", MCodeCategory.TAILSTOCK, "M326"),

    // 6. СОЖ и обдув
    CoolantFlood("coolant_flood", "СОЖ №1 (полив)", MCodeCategory.COOLANT, "M08"),
    CoolantOff("coolant_off", "СОЖ выкл", MCodeCategory.COOLANT, "M09"),
    CoolantFlood2("coolant_flood_2", "СОЖ №2", MCodeCategory.COOLANT, "M07"),
    CoolantFlood3("coolant_flood_3", "СОЖ №3", MCodeCategory.COOLANT, "M81"),
    AirBlast1On("air_blast_1_on", "Обдув №1 вкл", MCodeCategory.COOLANT, "M51"),
    AirBlast1Off("air_blast_1_off", "Обдув №1 выкл", MCodeCategory.COOLANT, "M52"),
    AirBlast2On("air_blast_2_on", "Обдув №2 вкл", MCodeCategory.COOLANT, "M53"),
    AirBlast2Off("air_blast_2_off", "Обдув №2 выкл", MCodeCategory.COOLANT, "M54"),

    // 7. Автоматика и прочее
    BedWashOn("bed_wash_on", "Промывка станины вкл", MCodeCategory.AUTOMATION, "M31"),
    BedWashOff("bed_wash_off", "Промывка станины выкл", MCodeCategory.AUTOMATION, "M32"),
    ChipConveyorOn("chip_conveyor_on", "Транспортёр стружки вкл", MCodeCategory.AUTOMATION, "M33"),
    ChipConveyorOff("chip_conveyor_off", "Транспортёр стружки выкл", MCodeCategory.AUTOMATION, "M34"),
    LubeOn("lube_on", "Насос смазки вкл", MCodeCategory.AUTOMATION, "M49"),
    LubeOff("lube_off", "Насос смазки выкл", MCodeCategory.AUTOMATION, "M50"),
    SsvOn("ssv_on", "SSV вкл", MCodeCategory.AUTOMATION, "M180"),
    SsvOff("ssv_off", "SSV выкл", MCodeCategory.AUTOMATION, "M181"),
    ProgramStop("program_stop", "Стоп программы", MCodeCategory.AUTOMATION, "M00"),
    OptionalStop("optional_stop", "Опциональный стоп", MCodeCategory.AUTOMATION, "M01"),
    ProgramEnd("program_end", "Конец программы", MCodeCategory.AUTOMATION, "M30"),
    ;

    companion object {
        fun byKey(key: String): MCodeGroup? = entries.firstOrNull { it.key == key.trim().lowercase() }
    }
}

/** Возможности станка */
data class Capabilities(
    /** Высоконапорная СОЖ */
    val highPressureCoolant: Boolean = false,
    /** Задняя бабка */
    val tailstock: Boolean = false,
    /** Ось C */
    val cAxis: Boolean = false,
    /** Противошпиндель */
    val subSpindle: Boolean = false,
    /** Ловушка детали */
    val partCatcher: Boolean = false,
    /** Live tooling (вращающиеся инструменты) */
    val liveTooling: Boolean = false,
    /** Полярная интерполяция (G112) */
    val polarInterpolation: Boolean = false,
    /** Опция Manual Guide i */
    val manualGuideI: Boolean = false,
    /** Разрешён ход оси X в минус (для торцевания за центр) */
    val supportsNegativeX: Boolean = false,
    /** Двухсуппортный */
    val dualTurret: Boolean = false,
    /** Максимальные обороты */
    val maxRPM: Int = 4000,
    /** Максимальная подача (мм/мин) */
    val maxRapid: Double = 24000.0,
    /** Максимальная подача рабочая (мм/мин) */
    val maxFeed: Double = 4000.0,
    /** Диапазон передач шпинделя */
    val gearRanges: IntRange = 1..4,
    /** Память программы (КБ) */
    val programMemoryKB: Int = 512,
    /** Максимум блоков программы */
    val maxProgramBlocks: Int = 99999,
    /** Пропускная способность кадров (кадров/с) */
    val maxBlocksPerSecond: Int = 100,
    /** Минимальное время кадра, мс */
    val minBlockTimeMs: Double = 8.0,
    /** Глубина look-ahead, кадров */
    val lookAheadBlocks: Int = 20,
    /** Базовая плоскость токарки */
    val defaultPlane: Plane = Plane.XZ,

    // ─── Коды стойки (для постпроцессора: без литералов) ───
    /** Метрическая система */
    val millimeters: String = "G21",
    /** Дюймовая система */
    val inches: String = "G20",
    /** Абсолютные координаты */
    val absoluteMode: String = "G90",
    /** Отмена коррекции радиуса */
    val cancelCompensation: String = "G40",
    /** Отмена циклов */
    val cancelCycles: String = "G80",
    /** Подача на оборот */
    val feedPerRev: String = "G95",
    /** Постоянные обороты */
    val constantRPM: String = "G97",
    /** Постоянная скорость резания */
    val constantSurfaceSpeed: String = "G96",
    /** Смена инструмента */
    val toolChange: String = "M6",
    /** Опциональный стоп */
    val optionalStop: String = "M01",
    /** Конец программы */
    val programEnd: String = "M30",
    /** M-коды C-оси (M19/M44/M45/M46/M12/M13) сверены с мануалом стойки. */
    val cAxisMCodesVerified: Boolean = false,
)

/** Плоскость обработки */
sealed class Plane {
    object XZ : Plane()
    object XY : Plane()
    object YZ : Plane()
}

/** Модель ошибок станка */
data class ErrorModel(
    /** Включена ли компенсация ошибок */
    val enabled: Boolean = false,
    /** Конусность / линейные ошибки */
    val linearErrors: LinearErrors = LinearErrors(),
    /** Тепловая модель */
    val thermal: ThermalModel = ThermalModel(),
    /** Отжим от силы резания (связка с ForceCalc) */
    val deflection: DeflectionModel = DeflectionModel(),
    /** Компенсация конусности станка в G-коде (продольное точение). */
    val taper: TaperError = TaperError(),
)

/**
 * Компенсация конусности станка (износ направляющих).
 *
 * `drPerMm` — изменение радиуса (мм) на 1 мм хода по Z относительно `zRef`.
 * Калибровка: `drPerMm = (D2 - D1) / (2 * L)`, где D1 — диаметр в начале
 * проточки (z = zRef), D2 — в конце на расстоянии L по Z.
 */
data class TaperError(
    val enabled: Boolean = false,
    val drPerMm: Double = 0.0,
    val zRef: Double = 0.0,
    val maxCorrection: Double = 0.2,
)

/** Линейные ошибки осей */
data class LinearErrors(
    /** Ось Z */
    val zAxis: AxisError = AxisError(),
    /** Ось X */
    val xAxis: AxisError = AxisError(),
)

/** Ошибка одной оси */
data class AxisError(
    /** Ошибка масштаба винта (мм/мм) */
    val scaleError: Double = 0.0,
    /** Прямолинейность (мм/м) */
    val straightness: Double = 0.0,
)

/** Тепловая модель */
data class ThermalModel(
    /** Тип модели: offset+drift или табличная */
    val model: ThermalModelType = ThermalModelType.OffsetPlusDrift,
    /** Уход по X на градус Цельсия (мм/°C) */
    val xOffsetPerC: Double = 0.002,
    /** Дрейф по Z на минуту (мм/мин) */
    val zDriftPerMin: Double = 0.0005,
    /** Референсная температура (°C) */
    val referenceTemp: Double = 20.0,
    /** Время прогрева (мин) */
    val warmupTime: Double = 15.0,
    /** Текущая температура (обновляется из датчика) */
    val currentTemp: Double = 20.0,
)

sealed class ThermalModelType {
    object OffsetPlusDrift : ThermalModelType()
    object Table : ThermalModelType()
}

/** Модель отжима */
data class DeflectionModel(
    /** Включена ли компенсация отжима */
    val enabled: Boolean = false,
    /** Источник данных: ForceCalc или ручной */
    val source: DeflectionSource = DeflectionSource.ForceCalc,
    /** Коэффициент жёсткости системы (Н/мм) */
    val stiffness: Double = 50000.0,
    /** Максимальная коррекция (мм) — предохранитель */
    val maxCorrection: Double = 0.05,
    /** Точка отсчёта по Z */
    val originZ: Double = 0.0,
    /** На каких операциях применять */
    val appliesTo: Set<OperationType> = setOf(
        OperationType.ExternalTurning,
        OperationType.InternalTurning,
    ),
    /** Кто компенсирует (стойка или CAM) */
    val compensatedByController: Boolean = false,
)

sealed class DeflectionSource {
    object ForceCalc : DeflectionSource()
    object Manual : DeflectionSource()
}

/** Настройки циклов */
data class CycleSettings(
    /** Поддерживаемые циклы */
    val supported: Set<CycleType> = setOf(
        CycleType.G71, CycleType.G70, CycleType.G72,
        CycleType.G73, CycleType.G74, CycleType.G75,
        CycleType.G76,
    ),
    /** Тип G71: I (монотонный) или II (произвольный) */
    val g71Type2: Boolean = true,
    /** Формат G74/G75: двухблочный или одноблочный */
    val g74Format: G74Format = G74Format.TwoBlock,
    /** Режим вывода по умолчанию */
    val outputMode: OutputMode = OutputMode.Auto,
    /** Торцевая канавка G74: поменять местами P и Q (зависит от стойки). */
    val g74SwapPq: Boolean = false,
    /** Способ вывода токарно-фрезерных ходов по оси C. */
    val cAxisMode: CAxisMode = CAxisMode.Direct,
)

sealed class CycleType {
    object G70 : CycleType()
    object G71 : CycleType()
    object G72 : CycleType()
    object G73 : CycleType()
    object G74 : CycleType()
    object G75 : CycleType()
    object G76 : CycleType()
    object G83 : CycleType()
    object G90 : CycleType()
    object G92 : CycleType()
    object G94 : CycleType()
}

sealed class G74Format {
    object TwoBlock : G74Format()
    object OneBlock : G74Format()
}

sealed class OutputMode {
    object Auto : OutputMode()        // автоматический выбор
    object Cycles : OutputMode()      // принудительные циклы
    object Expanded : OutputMode()    // всегда простые перемещения
    object Series90 : OutputMode()    // серия G90 (глубина на каждый проход)
    object Series92 : OutputMode()    // серия G92 (резьба по проходам, ALT_FLANK)
}

/** Способ вывода токарно-фрезерных ходов по оси C. */
enum class CAxisMode {
    /** Прямой поворот C: M19/M44, блоки X/Z/C, подача в град/мин. */
    Direct,
    /** Полярная интерполяция G12.1: X/Y, подача мм/мин. */
    Polar,
}

/** Способ программирования координаты X */
sealed class XProgramming {
    object Diameter : XProgramming()  // X = 2·r (стандарт Fanuc/Siemens)
    object Radius : XProgramming()    // X = r
}

/** Дефолтные настройки */
data class Defaults(
    /** Режим вывода по умолчанию */
    val outputMode: OutputMode = OutputMode.Auto,
    /** Нумеровать кадры (N…) */
    val numberFrames: Boolean = true,
    /** Имя файла по умолчанию */
    val defaultFileName: String = "PART",
    /** Блок заголовка */
    val headerEnabled: Boolean = true,
    /** Номер программы */
    val programNumber: Int = 1000,
    /** Шаг номера программы */
    val programNumberStep: Int = 5,
)

/**
 * Загрузка профиля из JSON (для SharedPreferences / файла)
 */
object MachineProfileLoader {
    fun fromJSON(json: String): MachineProfile {
        val root = JSONObject(json)
        return MachineProfile(
            id = root.optString("id", "generic_fanuc_0itf"),
            vendor = root.optString("vendor", "Fanuc"),
            controller = root.optString("controller", "0i-TF Plus"),
            version = root.optString("version", "1.0"),
            xProgramming = when (root.optString("x_programming", "diameter").lowercase()) {
                "radius" -> XProgramming.Radius
                else -> XProgramming.Diameter
            },
            mCodes = loadMCodes(root.optJSONArray("m_codes") ?: org.json.JSONArray()),
            capabilities = loadCapabilities(root.optJSONObject("capabilities") ?: JSONObject()),
            errorModel = loadErrorModel(root.optJSONObject("error_model") ?: JSONObject()),
            cycles = loadCycleSettings(root.optJSONObject("cycles") ?: JSONObject()),
            defaults = loadDefaults(root.optJSONObject("defaults") ?: JSONObject()),
        )
    }

    private fun loadMCodes(arr: org.json.JSONArray): List<MCodedef> {
        val list = mutableListOf<MCodedef>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            list.add(MCodedef(
                code = obj.optString("code", "M00"),
                name = obj.optString("name", ""),
                group = parseMCodeGroup(obj.optString("group", "")),
                critical = obj.optBoolean("critical", false),
                fallback = obj.optString("fallback", null),
                note = obj.optString("note", null),
                params = null,
            ))
        }
        return list
    }

    private fun parseMCodeGroup(name: String): MCodeGroup {
        // Прямое совпадение по ключу каталога.
        MCodeGroup.byKey(name)?.let { return it }
        // Легаси-алиасы старых сохранённых профилей.
        return when (name.trim().lowercase()) {
            "coolant_hpc" -> MCodeGroup.CoolantFlood2
            "coolant_through" -> MCodeGroup.CoolantFlood2
            "coolant_air" -> MCodeGroup.AirBlast1On
            "coolant_mql" -> MCodeGroup.AirBlast2On
            "brake_caxis" -> MCodeGroup.CBrakeOnHigh
            else -> MCodeGroup.CoolantFlood
        }
    }

    private fun loadCapabilities(obj: JSONObject): Capabilities {
        return Capabilities(
            highPressureCoolant = obj.optBoolean("high_pressure_coolant", false),
            tailstock = obj.optBoolean("tailstock", true),
            cAxis = obj.optBoolean("c_axis", false),
            subSpindle = obj.optBoolean("sub_spindle", false),
            partCatcher = obj.optBoolean("part_catcher", false),
            liveTooling = obj.optBoolean("live_tooling", false),
            polarInterpolation = obj.optBoolean("polar_interpolation", false),
            manualGuideI = obj.optBoolean("manual_guide_i", false),
            dualTurret = obj.optBoolean("dual_turret", false),
            maxRPM = obj.optInt("max_rpm", 4000),
            maxRapid = obj.optDouble("rapids", 24000.0),
            maxFeed = obj.optDouble("max_feed", 4000.0),
            gearRanges = 1..4,
            programMemoryKB = obj.optInt("program_memory_kb", 512),
            maxProgramBlocks = obj.optInt("max_program_blocks", 99999),
            maxBlocksPerSecond = obj.optInt("max_blocks_per_second", 100),
            minBlockTimeMs = obj.optDouble("min_block_time_ms", 8.0),
            lookAheadBlocks = obj.optInt("look_ahead_blocks", 20),
        )
    }

    private fun loadErrorModel(obj: JSONObject): ErrorModel {
        return ErrorModel(
            enabled = obj.optBoolean("enabled", false),
            linearErrors = LinearErrors(),
            thermal = ThermalModel(
                xOffsetPerC = obj.optDouble("x_offset_per_c", 0.002),
                zDriftPerMin = obj.optDouble("z_drift_per_min", 0.0005),
                referenceTemp = obj.optDouble("reference_temp", 20.0),
                warmupTime = obj.optDouble("warmup_time", 15.0),
            ),
            deflection = DeflectionModel(
                enabled = obj.optBoolean("deflection_enabled", false),
                stiffness = obj.optDouble("stiffness", 50000.0),
                maxCorrection = obj.optDouble("max_correction", 0.05),
            ),
        )
    }

    private fun loadCycleSettings(obj: JSONObject): CycleSettings {
        return CycleSettings(
            g71Type2 = obj.optBoolean("g71_type2", true),
            g74Format = if (obj.optString("g74_format", "two_block") == "one_block") {
                G74Format.OneBlock
            } else {
                G74Format.TwoBlock
            },
            outputMode = when (obj.optString("output_mode", "auto")) {
                "cycles" -> OutputMode.Cycles
                "expanded" -> OutputMode.Expanded
                "series90" -> OutputMode.Series90
                "series92" -> OutputMode.Series92
                else -> OutputMode.Auto
            },
        )
    }

    private fun loadDefaults(obj: JSONObject): Defaults {
        return Defaults(
            outputMode = when (obj.optString("output_mode", "auto")) {
                "cycles" -> OutputMode.Cycles
                "expanded" -> OutputMode.Expanded
                "series90" -> OutputMode.Series90
                "series92" -> OutputMode.Series92
                else -> OutputMode.Auto
            },
            numberFrames = obj.optBoolean("number_frames", true),
            programNumber = obj.optInt("program_number", 1000),
        )
    }
}
