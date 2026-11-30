package com.example.techcalc.cam

/**
 * Возможности станка — M-коды, осевая конфигурация, дополнительные оси.
 *
 * Машина (Machine) хранит паспортные характеристики (мощность, обороты, габариты).
 * MachineCapabilities хранит логические параметры, которые нужны CAM-генератору:
 *   • Какие M-коды использует станок для каждой функции
 *   • Какие оси присутствуют (C-ось, Y-ось, подводящая ось)
 *   • Тип контроллера (Fanuc, Siemens, Haas, FANUC 0i-TF и т.д.)
 *
 * Источники M-кодов:
 *   • FANUC 0i-TF Plus Operation Manual (B-63947)
 *   • Siemens 840D sl Operating Instructions
 *   • Haas CNC Control Programming Manual
 *   • Mazak Smart Matrix
 */
data class MachineCapabilities(
    // ─── Контроллер ───
    val controller: String,           // "FANUC 0i-TF", "Siemens 840D sl", "Haas" и т.д.

    // ─── M-коды ───
    /** Включение шпинделя (CCW — обратное, для расточки). Fanuc: M4, Siemens: M4, Haas: M4 */
    val spindleCw: String = "M3",
    /** Включение шпинделя (CW — прямое). Fanuc: M3, Siemens: M3, Haas: M3 */
    val spindleCcw: String = "M4",
    /** Выключение шпинделя. Fanuc: M5, Siemens: M5, Haas: M5 */
    val spindleOff: String = "M5",
    /** Включение СОЖ (потоковое). Fanuc: M8, Siemens: M3, Haas: M8 */
    val coolantFlood: String = "M8",
    /** Включение СОЖ (магистральное/через шпиндель). Fanuc: M7, Siemens: M4, Haas: M7 */
    val coolantThrough: String = "M7",
    /** Выключение СОЖ. Fanuc: M9, Siemens: M9, Haas: M9 */
    val coolantOff: String = "M9",

    // ─── Осевые M-коды ───
    /** Тормоз оси C (позиционирование). Fanuc: M74, Siemens: M57, Haas: M15 */
    val cAxisBrake: String = "M74",
    /** Включение поляризации (C-ось как приводная). Fanuc: M12, Siemens: n/a, Haas: n/a */
    val polarOn: String = "M12",
    /** Выключение поляризации. Fanuc: M13, Siemens: n/a, Haas: n/a */
    val polarOff: String = "M13",
    /** Разблокировка револьвера. Fanuc: M28, Siemens: n/a, Haas: M28 */
    val turretUnlock: String = "M28",
    /** Блокировка револьвера. Fanuc: M29, Siemens: n/a, Haas: M29 */
    val turretLock: String = "M29",
    /** Смена инструмента (автоматическая). Fanuc: M06, Siemens: M6, Haas: M6 */
    val toolChange: String = "M6",
    /** Пуск подачи (после M01 отбора). Fanuc: M22, Siemens: n/a, Haas: n/a */
    val optionalStop: String = "M22",

    // ─── Дополнительные оси ───
    /** Есть ли C-ось (поворот шпинделя/револьвера) */
    val hasCAxis: Boolean = false,
    /** Есть ли Y-ось (поперечное смещение) */
    val hasYAxis: Boolean = false,
    /** Есть ли подводящая ось (sub-spindle) */
    val hasSubSpindle: Boolean = false,
    /** Есть ли приводной инструмент (live tooling) */
    val hasLiveTooling: Boolean = false,

    // ─── Базовые G-коды (для заголовка программы) ───
    /** Абсолютные координаты. Обычно G90 (Fanuc/Haas) или G53.1 Q1 (Siemens) */
    val absoluteMode: String = "G90",
    /** Миллиметры. G21 (Fanuc/Haas) или G70 (Siemens) */
    val millimeters: String = "G21",
    /** Постоянные обороты. G97 (все) */
    val constantRPM: String = "G97",
    /** Отмена компенсации радиуса. G40 (все) */
    val cancelCompensation: String = "G40",
    /** Отмена циклов. G80 (все) */
    val cancelCycles: String = "G80",
    /** Подача на оборот. G95 (Fanuc/Haas) или G94 (Siemens) */
    val feedPerRev: String = "G95",

    // ─── Функции ───
    /** Поддержка SSV (ступенчатый крутящий момент). Fanuc: G50 S (ограничение), Siemens: M147 */
    val supportsSSV: Boolean = false,
    /** Поддержка динамического управления подачей (DSC). Fanuc: G05.1 Q1, Siemens: n/a */
    val supportsDSC: Boolean = false,
    /** Поддержка Manual Guide i (визуализация CYCLIC). Fanuc 0i-TF/31i: true */
    val manualGuideI: Boolean = false,
    /** Разрешён ли ход оси X в минус (станок/стойка допускает X < 0). */
    val supportsNegativeX: Boolean = false,
)

/**
 * Объект с фабричными методами для MachineCapabilities.
 */
object MachineCapabilitiesFactory {
    /**
     * Стандартная конфигурация для FANUC 0i-TF Plus (SL 2000/2500/3000).
     */
    fun fanuc0iTfPlus(): MachineCapabilities {
        return MachineCapabilities(
            controller = "FANUC 0i-TF Plus",
            spindleCw = "M3",
            spindleCcw = "M4",
            spindleOff = "M5",
            coolantFlood = "M8",
            coolantThrough = "M7",
            coolantOff = "M9",
            cAxisBrake = "M74",
            polarOn = "M12",
            polarOff = "M13",
            turretUnlock = "M28",
            turretLock = "M29",
            toolChange = "M6",
            optionalStop = "M22",
            hasCAxis = true,
            hasLiveTooling = true,
            absoluteMode = "G90",
            millimeters = "G21",
            constantRPM = "G97",
            cancelCompensation = "G40",
            cancelCycles = "G80",
            feedPerRev = "G95",
            supportsSSV = true,
            supportsDSC = true,
            manualGuideI = true,
        )
    }

    /**
     * Стандартная конфигурация для FANUC 31i-B (SL 3500, тяжёлый станок).
     */
    fun fanuc31iB(): MachineCapabilities {
        return fanuc0iTfPlus().copy(
            controller = "FANUC 31i-B Plus A",
            supportsSSV = true,
            supportsDSC = true,
            manualGuideI = true,
        )
    }

    /**
     * Siemens 840D sl (вертикальные SLV).
     */
    fun siemens840D(): MachineCapabilities {
        return MachineCapabilities(
            controller = "Siemens 840D sl",
            spindleCw = "M3",
            spindleCcw = "M4",
            spindleOff = "M5",
            coolantFlood = "M3",
            coolantThrough = "M4",
            coolantOff = "M9",
            cAxisBrake = "M57",
            polarOn = "M146",
            polarOff = "M147",
            turretUnlock = "M45",
            turretLock = "M46",
            toolChange = "M6",
            optionalStop = "M22",
            hasCAxis = true,
            hasYAxis = true,
            hasLiveTooling = true,
            absoluteMode = "G90",
            millimeters = "G70",
            constantRPM = "G97",
            cancelCompensation = "G40",
            cancelCycles = "G80",
            feedPerRev = "G95",
            supportsSSV = true,
            supportsDSC = true,
        )
    }

    /**
     * Haas (общая конфигурация для токарных Haas).
     */
    fun haas(): MachineCapabilities {
        return MachineCapabilities(
            controller = "Haas CNC",
            spindleCw = "M3",
            spindleCcw = "M4",
            spindleOff = "M5",
            coolantFlood = "M8",
            coolantThrough = "M7",
            coolantOff = "M9",
            cAxisBrake = "M15",
            polarOn = "M12",
            polarOff = "M13",
            turretUnlock = "M28",
            turretLock = "M29",
            toolChange = "M6",
            optionalStop = "M22",
            hasCAxis = true,
            hasLiveTooling = true,
            absoluteMode = "G90",
            millimeters = "G21",
            constantRPM = "G97",
            cancelCompensation = "G40",
            cancelCycles = "G80",
            feedPerRev = "G95",
            supportsSSV = false,
            supportsDSC = false,
        )
    }

    /**
     * По умолчанию — FANUC 0i-TF Plus (основной профиль SMEC).
     */
    fun defaults(): List<MachineCapabilities> = listOf(
        fanuc0iTfPlus(),
        fanuc31iB(),
        siemens840D(),
        haas(),
    )

    fun defaultCapabilities(): MachineCapabilities = fanuc0iTfPlus()
}

/**
 * Получить capabilities по имени контроллера.
 */
fun MachineCapabilities.fromController(controllerName: String): MachineCapabilities {
    return when {
        controllerName.contains("FANUC", ignoreCase = true) && controllerName.contains("0i", ignoreCase = true) -> MachineCapabilitiesFactory.fanuc0iTfPlus()
        controllerName.contains("FANUC", ignoreCase = true) && controllerName.contains("31i", ignoreCase = true) -> MachineCapabilitiesFactory.fanuc31iB()
        controllerName.contains("SIEMENS", ignoreCase = true) -> MachineCapabilitiesFactory.siemens840D()
        controllerName.contains("HAAS", ignoreCase = true) -> MachineCapabilitiesFactory.haas()
        else -> MachineCapabilitiesFactory.fanuc0iTfPlus() // fallback
    }
}
