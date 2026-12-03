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

    // ─── Токарно-фрезерные операции (ось C / приводной инструмент) ───
    object AxialDrillingC : OperationType()
    object RadialDrillingC : OperationType()
    object FaceMillingC : OperationType()
    object SlotMillingC : OperationType()
    object FlatMillingC : OperationType()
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
 * Лёгкий результат выбора стратегии деревом решений.
 * Содержит ключ для поиска CamStrategy в StrategyRegistry
 * и обоснование выбора. Проходы генерируются отдельно.
 */
data class StrategySelection(
    val key: String,
    val rationale: String,
)

/**
 * Дерево выбора стратегии.
 * На вход: геометрия детали, материал, инструмент, физический отчёт.
 * На выход: StrategySelection — ключ + обоснование.
 * Реальные проходы генерируются через CamStrategy.generate() или OperationModule.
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
    ): StrategySelection {
        return when {
            // Нежесткая деталь (L/D > 3) → κr ≥ 91°
            workpiece.lOverD > 3.0 && tool.holder.seatAngle >= 91.0 -> {
                StrategySelection(
                    key = "flexible_part_91deg",
                    rationale = "L/D=${workpiece.lOverD} > 3, используем κr≥91° для осевой силы в патрон",
                )
            }

            // PrimeTurning: гладкий цилиндр без заплечиков
            !workpiece.hasShoulder && workpiece.lOverD <= 3.0 && tool.holder.seatAngle in 25.0..35.0 -> {
                StrategySelection(
                    key = "prime_turning",
                    rationale = "Гладкий цилиндр, κr=${tool.holder.seatAngle}°, резание от патрона",
                )
            }

            // Есть заплечик → лестница
            workpiece.hasShoulder -> {
                StrategySelection(
                    key = "step_ladder_shoulder",
                    rationale = "Есть заплечик, используем G71-лестницу с укорачиванием на fn",
                )
            }

            // Дефолт → G71
            else -> {
                StrategySelection(
                    key = "roughing_g71",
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
    ): StrategySelection {
        return when {
            // Длинный вылет → anti-bell-mouth
            tool.holder.gaugeLength / tool.holder.crossSection.width > 4.0 -> {
                StrategySelection(
                    key = "boring_anti_bellmouth",
                    rationale = "Вылет/BD > 4, применяем anti-bell-mouth профиль припуска",
                )
            }

            // Глухое отверстие → inside-out
            workpiece.hasShoulder -> {
                StrategySelection(
                    key = "boring_inside_out",
                    rationale = "Глухое отверстие, inside-out от дна наружу",
                )
            }

            // Дефолт
            else -> {
                StrategySelection(
                    key = "inner_turning_default",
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
    ): StrategySelection {
        return when {
            // Глубокая канавка (D > W) → multiple grooving
            grooveDepth > grooveWidth -> {
                StrategySelection(
                    key = "grooving_multiple",
                    rationale = "Глубокая канавка (D>${grooveDepth.toInt()}mm > W=${grooveWidth.toInt()}mm), multiple grooving",
                )
            }

            // Широкая мелкая → plunge turning
            grooveWidth > grooveDepth * 2 -> {
                StrategySelection(
                    key = "grooving_plunge_ramp",
                    rationale = "Широкая канавка, plunge turning + ramping",
                )
            }

            // Отрезка
            grooveWidth <= tool.holder.crossSection.width * 0.5 -> {
                StrategySelection(
                    key = "grooving_parting",
                    rationale = "Узкая канавка, отрезка",
                )
            }

            else -> {
                StrategySelection(
                    key = "grooving_single",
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
    ): StrategySelection {
        return when {
            // Крупный шаг → модифицированное фланговое
            threadPitch > 2.0 -> {
                StrategySelection(
                    key = "threading_g76_flank",
                    rationale = "Крупный шаг (P=$threadPitch > 2мм), фланговое врезание",
                )
            }

            // Вязкий материал → попеременное фланговое
            material.contains("нерж") || material.contains("Inconel") || material.contains("титан") -> {
                StrategySelection(
                    key = "threading_alternating",
                    rationale = "Вязкий материал, попеременное фланговое для борьбы с бородой",
                )
            }

            // Дефолт
            else -> {
                StrategySelection(
                    key = "threading_g76",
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
