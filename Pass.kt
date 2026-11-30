package com.example.techcalc.cam.core

/**
 * Нейтральная модель прохода — сердце CAM-ядра.
 * Не содержит G/M-кодов, только технологическую информацию.
 * Все стратегии генерируют Pass-объекты, а NCGenerator транслирует их в кадры.
 */
data class Pass(
    /** Тип движения */
    val type: PassType,
    /** Координаты конечной точки (радиус по X, по Z) */
    val point: Point,
    /** Подача (null = G00 быстрый перемещение) */
    val feed: Double? = null,
    /** Режим подачи: мм/об или мм/мин */
    val feedMode: FeedMode = FeedMode.RevPerMin,
    /** Параметры шпинделя */
    val spindle: SpindleParams? = null,
    /** Выдержка в оборотах (для G04) */
    val dwellRevs: Double? = null,
    /** Группа охлаждения (не M-код!) */
    val coolant: List<CoolantGroup>? = null,
    /** Безопасный отвод */
    val safety: SafetyMode = SafetyMode.RapidRetract,
    /** Примечание для журнала */
    val notes: String = "",
    /** Номер кадра для меток P/Q */
    val frameNumber: Int? = null,
    /** Конусность сегмента (радиус на длине) */
    val taper: Taper? = null,
    /** Геометрия дуги (только для PassType.Arc) */
    val arc: ArcGeometry? = null,
    /** Фаска C на конце линейного хода (Fanuc: G01 ... C) */
    val chamfer: Double? = null,
    /** Радиус скругления R на конце линейного хода (Fanuc: G01 ... R) */
    val cornerRadius: Double? = null,
    /** Угол A хода (Fanuc: G01 ... A) */
    val angleDeg: Double? = null,
    /** Кадр принадлежит профилю детали (для G71/G70, а не подвод/отвод) */
    val isProfile: Boolean = false,
    /** Параметры отскока после резания (техника RETRACT) */
    val retract: RetractSpec? = null,
    /** Зазор над забоем перед возвратом рабочей подачей, мм */
    val returnClearance: Double? = null,
    /** Модуляция подачи (LFV) */
    val feedModulation: Modulation? = null,
    /** Модуляция оборотов (SSV) */
    val spindleModulation: Modulation? = null,
    /** Причина/описание сегмента для журнала */
    val segmentReason: String = "",
    /** Какая техника породила/изменила кадр */
    val techniqueId: String? = null,
    /**
     * Маска осей: какие координаты авторитетны в этом проходе.
     * Для одноосевых подъезда/отвода — X_ONLY / Z_ONLY. Замаскированная
     * координата [point] НЕ читается потребителями (симулятор, постпроцессор).
     */
    val axis: AxisMask = AxisMask.BOTH,
    /** Спецификация нативного цикла для симулятора (G94 — прямоугольник, не диагональ). */
    val cycleSpec: CycleSpec? = null,
)

/** Маска осей прохода. */
enum class AxisMask { BOTH, X_ONLY, Z_ONLY }

/** Спецификация нативного цикла Fanuc — для корректной визуализации/разложения. */
sealed class CycleSpec {
    /** G94 face turning: rapid Z → feed X → feed Z назад → rapid X. */
    object FaceG94 : CycleSpec()
}

/** Тип нейтрального движения */
sealed class PassType {
    object Linear : PassType()
    object Plunge : PassType()
    object Retract : PassType()
    object Dwell : PassType()
    object ThreadSync : PassType()
    object Arc : PassType()
    object Rapid : PassType()
    object CoolantOn : PassType()
    object CoolantOff : PassType()
    object SpindleOn : PassType()
    object SpindleOff : PassType()
    object ToolChange : PassType()
    object SafeRetract : PassType()
    object EntryRamp : PassType()
    object ExitRamp : PassType()
}

/** Координаты в плоскости XZ (радиус по X) */
data class Point(
    val x: Double,  // радиус
    val z: Double,
)

/** Режим подачи */
sealed class FeedMode {
    object RevPerMin : FeedMode()    // G95 — мм/об
    object MmPerMin : FeedMode()     // G94 — мм/мин
}

/** Параметры шпинделя */
data class SpindleParams(
    val speed: Double,           // об/мин (G97) или м/мин (G96)
    val mode: SpindleMode = SpindleMode.RPM,
    val gearRange: Int? = null,  // диапазон передач (1-4)
    /** Клэмп оборотов (G50 S…) для режима CSS. */
    val maxRpm: Int? = null,
)

sealed class SpindleMode {
    object RPM : SpindleMode()    // G97
    object CSS : SpindleMode()    // G96 — постоянная скорость резания
}

/** Группа охлаждения */
sealed class CoolantGroup {
    object Flood : CoolantGroup()
    object HPC : CoolantGroup()
    object ThroughCoolant : CoolantGroup()
    object Air : CoolantGroup()
    object MQL : CoolantGroup()
}

/** Безопасный отвод */
sealed class SafetyMode {
    object RapidRetract : SafetyMode()
    object DwellRetract : SafetyMode()
    object AngledRetract : SafetyMode()  // отвод с наклоном 5-10°
}

/** Конусность сегмента для G90/G94 */
data class Taper(
    /** Радиусный перепад (в радиусе, мм) */
    val radiusDelta: Double,
    /** Направление: наружное/внутреннее */
    val direction: TaperDirection = TaperDirection.External,
    /** Угол в градусах (альтернатива radiusDelta) */
    val angleDeg: Double? = null,
)

sealed class TaperDirection {
    object External : TaperDirection()  // диаметр уменьшается к концу
    object Internal : TaperDirection()  // расточка с расширением
}

/**
 * Геометрия дугового прохода. Координаты центра — в РАДИУСАХ по X
 * (как и Pass.point). Постпроцессор приводит к системе станка.
 */
data class ArcGeometry(
    val centerX: Double,
    val centerZ: Double,
    val radius: Double,
    val clockwise: Boolean,
    /** Начало дуги в радиусах (для расчёта I/K). null — взять предыдущую точку. */
    val startX: Double? = null,
    val startZ: Double? = null,
)

/** Режим отскока. */
enum class RetractFeedMode { Rapid, Feed }

/**
 * Геометрия отскока (техника RETRACT).
 * Угол — отклонение от радиального направления наружу в сторону +Z.
 * Δr = height·cos(α), Δz = height·sin(α).
 */
data class RetractSpec(
    val height: Double,
    val angleDeg: Double = 0.0,
    val feedMode: RetractFeedMode = RetractFeedMode.Rapid,
    val feedFactor: Double = 1.0,
    val dwellRevolutions: Double = 0.0,
)

/** Модуляция (SSV/LFV) — для вывода и визуализации. */
data class Modulation(
    val amplitude: Double,
    val frequencyHz: Double = 0.0,
    val cyclesPerRev: Double = 0.0,
    val waveform: String = "SINE",
)
