package com.example.techcalc.cam.core

/**
 * Стратегия — нейтральное описание технологического процесса.
 * Не содержит G/M-кодов, только проходы (Pass-объекты).
 */
data class Strategy(
    /** Ключ стратегии */
    val key: String,
    /** Название для журнала */
    val name: String,
    /** Поддерживаемые типы операций */
    val operationType: OperationType,
    /** Внешний вид заготовки */
    val stockShape: StockShape = StockShape.Cylinder,
    /** Есть заплечик */
    val hasShoulder: Boolean = false,
    /** Жёсткость детали (L/D) */
    val lOverD: Double = 1.0,
    /** Прогноз стружки */
    val chipPrediction: ChipType = ChipType.Controlled,
    /** Индекс вибраций (0-1) */
    val vibrationIndex: Double = 0.0,
    /** Список проходов */
    var passes: List<Pass> = emptyList(),
    /** Параметры цикла для постпроцессора (G71/G70/G75/G76) */
    val machining: MachiningParams? = null,
    /**
     * Нейтральная программа авто-торцевания припуска (подъезд → G94 → отвод).
     * Печатается постпроцессором ОТДЕЛЬНОЙ секцией перед [passes], чтобы
     * основная операция сохраняла свой нативный цикл (G71/G90/G75/G76…).
     */
    val facePasses: List<Pass> = emptyList(),
    /** Параметры цикла торцевания (R, подачи). null — торцевания нет. */
    val faceMachining: MachiningParams? = null,
    /** Параметры резьбового цикла G76 */
    val thread: ThreadCycleParams? = null,
    /** Явный выбор цикла ("G73","G81".."G89","G90","G94"); null — авто. */
    val cycleHint: String? = null,
    /** Почему выбрана эта стратегия */
    val rationale: String = "",
)

/** Тип операции */
sealed class OperationType {
    object ExternalTurning : OperationType()
    object InternalTurning : OperationType()
    object Grooving : OperationType()
    object Threading : OperationType()
    object Drilling : OperationType()
    object Facing : OperationType()
    object Parting : OperationType()
}

/** Фигура заготовки */
sealed class StockShape {
    object Cylinder : StockShape()     // пруток
    object Tube : StockShape()         // труба
    object Forging : StockShape()      // поковка
    object Casting : StockShape()      // литьё
}

/** Прогноз формы стружки */
sealed class ChipType {
    object Controlled : ChipType()     // контролируемая, ломается
    object Continuous : ChipType()     // сливная
    object BirdNest : ChipType()       // «борода»
}

/**
 * Отчёт физического модуля — вход для StrategyEngine.
 * ForceCalc, VibrationCalc, ChipPredictor отдают сюда свои результаты.
 */
data class PhysicsReport(
    /** Допустимая глубина резания (мм) */
    val maxDepthOfCut: Double,
    /** Допустимая подача (мм/об) */
    val maxFeedPerRev: Double,
    /** Скорость резания (м/мин) */
    val cuttingSpeed: Double,
    /** Прогноз сил (Н) */
    val forces: ForceForecast? = null,
    /** Прогноз вибраций (0-1) */
    val vibrationIndex: Double = 0.0,
    /** Прогноз формы стружки */
    val chipType: ChipType = ChipType.Controlled,
    /** Прогноз прогиба детали (мкм) */
    val deflectionMicrons: Double = 0.0,
    /** Разрешённые обороты (stability lobes) */
    val stableRPMRange: ClosedRange<Double>? = null,
    /** Максимальный вылет оправки */
    val maxBoreLength: Double? = null,
)

/** Прогноз сил */
data class ForceForecast(
    val cuttingForce: Double,       // Fc, Н
    val radialForce: Double,        // Fr, Н
    val feedForce: Double,          // Ff, Н
    val powerKW: Double,            // кВт
    val torqueNm: Double,           // Н·м
)

/**
 * Дерево выбора стратегии.
 * На вход: геометрия детали, материал, инструмент, физический отчёт.
 * На выход: Strategy с конкретными Pass-объектами.
 */
class StrategyEngine(
    private val profile: MachineProfile,
) {
    /**
     * Выбрать стратегию для наружного точения.
     */
    fun selectOuterTurning(
        workpiece: WorkpieceGeometry,
        tool: ToolAssembly,
        physics: PhysicsReport,
    ): Strategy {
        return when {
            // Нежесткая деталь (L/D > 3) → κr ≥ 91°
            workpiece.lOverD > 3.0 && tool.holder.seatAngle >= 91.0 -> {
                Strategy(
                    key = "flexible_part_91deg",
                    name = "ЧЕРНОВОЙ ПРОХОДНОЙ (κr≥91°, нежесткая деталь)",
                    operationType = OperationType.ExternalTurning,
                    stockShape = workpiece.stockShape,
                    hasShoulder = workpiece.hasShoulder,
                    lOverD = workpiece.lOverD,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(), // будет заполнен конкретной стратегией
                    rationale = "L/D=${workpiece.lOverD} > 3, используем κr≥91° для осевой силы в патрон",
                )
            }

            // PrimeTurning: гладкий цилиндр без заплечиков
            !workpiece.hasShoulder && workpiece.lOverD <= 3.0 && tool.holder.seatAngle in 25.0..35.0 -> {
                Strategy(
                    key = "prime_turning",
                    name = "PRIME-ТОЧЕНИЕ (от патрона к торцу)",
                    operationType = OperationType.ExternalTurning,
                    stockShape = workpiece.stockShape,
                    hasShoulder = false,
                    lOverD = workpiece.lOverD,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Гладкий цилиндр, κr=${tool.holder.seatAngle}°, резание от патрона",
                )
            }

            // Есть заплечик → лестница
            workpiece.hasShoulder -> {
                Strategy(
                    key = "step_ladder_shoulder",
                    name = "ОБРАБОТКА УСТУПОВ (лестница)",
                    operationType = OperationType.ExternalTurning,
                    stockShape = workpiece.stockShape,
                    hasShoulder = true,
                    lOverD = workpiece.lOverD,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Есть заплечик, используем G71-лестницу с укорачиванием на fn",
                )
            }

            // Дефолт → G71
            else -> {
                Strategy(
                    key = "roughing_g71",
                    name = "ЧЕРНОВОЕ ТОЧЕНИЕ (G71)",
                    operationType = OperationType.ExternalTurning,
                    stockShape = workpiece.stockShape,
                    hasShoulder = workpiece.hasShoulder,
                    lOverD = workpiece.lOverD,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Дефолтная стратегия: G71 черновое точение",
                )
            }
        }
    }

    /**
     * Выбрать стратегию для растачивания.
     */
    fun selectInnerTurning(
        workpiece: WorkpieceGeometry,
        tool: ToolAssembly,
        physics: PhysicsReport,
    ): Strategy {
        return when {
            // Длинный вылет → anti-bell-mouth
            tool.holder.gaugeLength / tool.holder.crossSection.width > 4.0 -> {
                Strategy(
                    key = "boring_anti_bellmouth",
                    name = "РАСТОЧКА (anti-bell-mouth, переменный припуск)",
                    operationType = OperationType.InternalTurning,
                    stockShape = workpiece.stockShape,
                    hasShoulder = workpiece.hasShoulder,
                    lOverD = workpiece.lOverD,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Вылет/BD > 4, применяем anti-bell-mouth профиль припуска",
                )
            }

            // Глухое отверстие → inside-out
            workpiece.hasShoulder -> {
                Strategy(
                    key = "boring_inside_out",
                    name = "РАСТОЧКА (изнутри-наружу)",
                    operationType = OperationType.InternalTurning,
                    stockShape = workpiece.stockShape,
                    hasShoulder = true,
                    lOverD = workpiece.lOverD,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Глухое отверстие, inside-out от дна наружу",
                )
            }

            // Дефолт
            else -> {
                Strategy(
                    key = "inner_turning_default",
                    name = "ВНУТРЕННЕЕ ТОЧЕНИЕ",
                    operationType = OperationType.InternalTurning,
                    stockShape = workpiece.stockShape,
                    hasShoulder = false,
                    lOverD = workpiece.lOverD,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Дефолтная стратегия растачивания",
                )
            }
        }
    }

    /**
     * Выбрать стратегию для канавок.
     */
    fun selectGrooving(
        grooveWidth: Double,
        grooveDepth: Double,
        tool: ToolAssembly,
        physics: PhysicsReport,
    ): Strategy {
        val plateWidth = tool.insert.size * 0.8 // примерная ширина пластины

        return when {
            // Глубокая канавка (D > W) → multiple grooving
            grooveDepth > grooveWidth -> {
                Strategy(
                    key = "grooving_multiple",
                    name = "ТОЧЕНИЕ КАНАВКИ (многопроходное врезание)",
                    operationType = OperationType.Grooving,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Глубокая канавка (D>${grooveDepth.toInt()}mm > W=${grooveWidth.toInt()}mm), multiple grooving",
                )
            }

            // Широкая мелкая → plunge turning
            grooveWidth > grooveDepth * 2 -> {
                Strategy(
                    key = "grooving_plunge_ramp",
                    name = "ТОЧЕНИЕ КАНАВКИ (врезание + торцевое)",
                    operationType = OperationType.Grooving,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Широкая канавка, plunge turning + ramping",
                )
            }

            // Отрезка
            grooveWidth <= tool.holder.crossSection.width * 0.5 -> {
                Strategy(
                    key = "grooving_parting",
                    name = "ОТРЕЗКА",
                    operationType = OperationType.Parting,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Узкая канавка, отрезка",
                )
            }

            else -> {
                Strategy(
                    key = "grooving_single",
                    name = "ТОЧЕНИЕ КАНАВКИ (одиночное)",
                    operationType = OperationType.Grooving,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Одиночное врезание",
                )
            }
        }
    }

    /**
     * Выбрать стратегию для резьбы.
     */
    fun selectThreading(
        threadPitch: Double,
        threadDepth: Double,
        threadAngle: Double,
        material: String,
        physics: PhysicsReport,
    ): Strategy {
        return when {
            // Крупный шаг → модифицированное фланговое
            threadPitch > 2.0 -> {
                Strategy(
                    key = "threading_g76_flank",
                    name = "НАРЕЗАНИЕ РЕЗЬБЫ (G76, фланговое)",
                    operationType = OperationType.Threading,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Крупный шаг (P=$threadPitch > 2мм), фланговое врезание",
                )
            }

            // Вязкий материал → попеременное фланговое
            material.contains("нерж") || material.contains("Inconel") || material.contains("титан") -> {
                Strategy(
                    key = "threading_alternating",
                    name = "НАРЕЗАНИЕ РЕЗЬБЫ (попеременное фланговое)",
                    operationType = OperationType.Threading,
                    chipPrediction = ChipType.Continuous,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Вязкий материал, попеременное фланговое для борьбы с бородой",
                )
            }

            // Дефолт
            else -> {
                Strategy(
                    key = "threading_g76",
                    name = "НАРЕЗАНИЕ РЕЗЬБЫ (G76)",
                    operationType = OperationType.Threading,
                    chipPrediction = physics.chipType,
                    vibrationIndex = physics.vibrationIndex,
                    passes = emptyList(),
                    rationale = "Дефолтная стратегия: G76",
                )
            }
        }
    }
}

/**
 * Геометрия заготовки для StrategyEngine.
 */
data class WorkpieceGeometry(
    /** Начальный диаметр заготовки (мм) */
    val stockDiameter: Double,
    /** Максимальный диаметр детали (мм) */
    val maxDia: Double,
    /** Длина детали (мм) */
    val length: Double,
    /** L/D соотношение */
    val lOverD: Double,
    /** Есть заплечик */
    val hasShoulder: Boolean = false,
    /** Форма заготовки */
    val stockShape: StockShape = StockShape.Cylinder,
    /** Конусность детали */
    val taper: Taper? = null,
)
