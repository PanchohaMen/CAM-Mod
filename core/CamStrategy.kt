package com.example.techcalc.cam.core

import com.example.techcalc.Severity
import com.example.techcalc.cam.CamContext

/**
 * Интерфейс стратегии обработки.
 *
 * Каждая стратегия — один класс, реализующий `CamStrategy<Params>` со
 * своими типизированными параметрами. Стратегия принимает контекст и
 * параметры, возвращает список нейтральных Pass-объектов.
 *
 * Обязательные правила (согласно спецификации N.8.1):
 * 1. Не знают G/M-кодов. Только Pass.
 * 2. Не считают физику сами — вызывают существующие модули (через CamContext).
 * 3. Проверяют применимость до генерации и объясняют отказ.
 * 4. Работают с реальным инструментом, учитывают ограничения.
 * 5. Возвращают note в каждом проходе — для журнала решений.
 * 6. При невозможности — возвращают ошибку, а не молча упрощают.
 *
 * @param P тип параметров стратегии (собственный data class).
 */
interface CamStrategy<P : StrategyParameters> {
    /** Уникальный ключ стратегии (например "outer_rough_longitudinal") */
    val key: String

    /** Отображаемое название для UI */
    val displayName: String

    /** Тип операции */
    val operationType: OperationType

    /** Поддерживаемые типы выходного режима */
    val supportedOutputModes: Set<OutputMode>

    /** Запрещённые модификаторы для этой стратегии */
    val forbiddenModifiers: Set<ModifierType>

    /** Требования к возможностям станка (ось C, приводной инструмент и т.д.) */
    val requiredCapabilities: Set<CapabilityRequirement> get() = emptySet()

    /** Разрешённые типы державок (для фильтрации в UI) */
    val requiredToolKinds: Set<HolderType> get() = emptySet()

    /** Схема параметров — для авто-построения UI и валидации диапазонов */
    val parameterSpec: List<ParamSpec> get() = emptyList()

    /** Параметры по умолчанию. */
    fun defaultParams(): P

    /**
     * Проверить применимость с учётом параметров.
     * Возвращает результат с объяснением (причины отказа или предупреждения).
     */
    fun isApplicable(ctx: CamContext, params: P): ApplicabilityResult

    /** Сгенерировать список нейтральных проходов. Без единого G/M-кода. */
    fun generate(ctx: CamContext, params: P): List<Pass>

    /** Оценить количество проходов и время до генерации. */
    fun estimatePasses(ctx: CamContext, params: P): PassEstimate

    /** Валидация параметров стратегии. */
    fun validateParams(params: P): List<ValidationIssue>

    /** Параметры цикла для постпроцессора (null — вывести простыми перемещениями). */
    fun machiningParams(params: P): MachiningParams? = null

    /** Параметры по умолчанию для цикла. */
    fun defaultMachiningParams(): MachiningParams? = machiningParams(defaultParams())

    /** Типизированные параметры из карты значений (ключи — ParamSpec.key). */
    fun paramsFromMap(overrides: Map<String, Double>): P

    /** Генерация с переопределёнными параметрами (для UI по ParamSpec). */
    fun generateWithOverrides(ctx: CamContext, overrides: Map<String, Double>): List<Pass> =
        generate(ctx, paramsFromMap(overrides))

    /** Параметры цикла с переопределёнными значениями. */
    fun machiningParamsWithOverrides(overrides: Map<String, Double>): MachiningParams? =
        machiningParams(paramsFromMap(overrides))

    /** Параметры резьбового цикла G76 (null — для не-резьбовых стратегий). */
    fun threadParams(params: P): ThreadCycleParams? = null

    /** Резьбовые параметры по умолчанию. */
    fun defaultThreadParams(): ThreadCycleParams? = threadParams(defaultParams())

    /** Резьбовые параметры с переопределениями. */
    fun threadParamsWithOverrides(overrides: Map<String, Double>): ThreadCycleParams? =
        threadParams(paramsFromMap(overrides))

    // ─── Мосты для реестра (без проблем star-projection) ───

    /** Удовлетворяет ли станок требованиям стратегии. */
    fun matchesContext(ctx: CamContext): Boolean =
        requiredCapabilities.all { it.isSatisfied(ctx.camProfile.capabilities) }

    /** Применимость с параметрами по умолчанию (для реестра/UI-преселекта). */
    fun isApplicableDefault(ctx: CamContext): ApplicabilityResult {
        val missing = requiredCapabilities.filterNot { it.isSatisfied(ctx.camProfile.capabilities) }
        if (missing.isNotEmpty()) {
            return ApplicabilityResult.NotApplicable(
                "Станок не поддерживает: " + missing.joinToString(", ") { it.description }
            )
        }
        return isApplicable(ctx, defaultParams())
    }

    /** Генерация с параметрами по умолчанию. */
    fun generateDefault(ctx: CamContext): List<Pass> = generate(ctx, defaultParams())

    /** Оценка с параметрами по умолчанию. */
    fun estimateDefault(ctx: CamContext): PassEstimate = estimatePasses(ctx, defaultParams())
}

/** Результат проверки применимости */
sealed class ApplicabilityResult {
    /** Стратегия применима, без замечаний */
    object Applicable : ApplicabilityResult()

    /** Стратегия применима, но с предупреждением */
    data class ApplicableWithWarning(val text: String) : ApplicabilityResult()

    /** Стратегия НЕ применима — содержит причину */
    data class NotApplicable(val reason: String) : ApplicabilityResult()
}

/** Оценка количества проходов и времени */
data class PassEstimate(
    val passCount: Int,
    val estimatedCycleTimeSeconds: Double,
    val materialRemovalCm3: Double
)

/**
 * Параметры цикла для постпроцессора.
 * Разнесены по типам циклов для типобезопасности.
 */
sealed class MachiningParams {
    abstract val feedPerRev: Double
    abstract val cuttingSpeed: Double
    abstract val taperR: Double?

    /** Глубина резания за проход, мм. */
    open val roughingDepth: Double get() = 1.0
    /** Безопасный отвод, мм. */
    open val retract: Double get() = 0.5
    /** Припуск на чистовую, мм. */
    open val finishAllowance: Double get() = 0.0
    /** Плоскость R, мм. */
    open val rPlane: Double get() = 2.0
    /** Выдержка, сек. */
    open val dwellSec: Double? get() = null
    /** Конечная Z, мм. */
    open val zEnd: Double? get() = null

    /** G71 longitudinal roughing / G72 facing roughing */
    data class G71Params(
        /** Глубина резания за проход (G71 U), мм по радиусу */
        override val roughingDepth: Double,
        /** Отвод (G71 R / G75 R), мм */
        override val retract: Double,
        /** Припуск на чистовую по X (G71 U во втором блоке), мм по диаметру */
        override val finishAllowance: Double,
        override val feedPerRev: Double,
        override val cuttingSpeed: Double,
        /** Конусность R для G90/G94 (радиусный перепад), мм */
        override val taperR: Double? = null,
    ) : MachiningParams()

    /** G94 face turning */
    data class G94Params(
        /** Припуск по торцу Z0 (берётся из StockInfo). */
        val faceAllowance: Double,
        /** Безопасный подъезд по X — отступ от внешнего радиуса. */
        val safeApproachX: Double,
        /** Безопасный подъезд по Z — воздушный зазор от торца. */
        val safeApproachZ: Double,
        override val feedPerRev: Double,
        override val cuttingSpeed: Double,
        /** Конусность R для G94, мм */
        override val taperR: Double? = null,
    ) : MachiningParams()

    /** G81/G82/G83 canned drilling */
    data class G8xParams(
        /** Код цикла: "G81", "G82", "G83" */
        val cycleCode: String,
        /** Шаг сверления (Q), мм — эмулирует roughingDepth для тестов */
        override val roughingDepth: Double,
        /** Плоскость R для сверлильных циклов, мм */
        override val rPlane: Double,
        /** Конечная Z (глубина сверления) */
        override val zEnd: Double?,
        /** Выдержка в секундах для G82/G88/G89 */
        override val dwellSec: Double?,
        override val feedPerRev: Double,
        override val cuttingSpeed: Double,
        override val taperR: Double? = null,
    ) : MachiningParams()

    /** Общие параметры для не-цикловых стратегий */
    data class GeneralParams(
        override val feedPerRev: Double,
        override val cuttingSpeed: Double,
        override val taperR: Double? = null,
        /** CSS (G96) по умолчанию; иначе G97 с RPM из spindleRpm. */
        val cssMode: Boolean = true,
        /** RPM для режима G97. null — G97 недоступен. */
        val spindleRpm: Double? = null,
        /** Радиус скругления пластины rε. */
        val toolRadius: Double = 0.8,
        /** Множитель подачи чистового прохода (< 1). */
        val finishFeedFactor: Double = 0.7,
    ) : MachiningParams()
}

/** Схема врезания резьбы (T1). */
enum class ThreadInfeedScheme { RADIAL, FLANK, ALT_FLANK, MOD_FLANK }

/**
 * Параметры цикла G76 (резьба) — как в G76Params приложения.
 * Q/R/P задаются в микронах, X — в диаметре (Fanuc).
 */
data class ThreadCycleParams(
    val xFinal: Double,      // X последнего прохода, диаметр
    val zEnd: Double,        // Z конца резьбы
    val pMRa: String,        // P(m)(r)(a) — если structured=false
    val qDdMin: Double,      // Q(dd_min), мкм
    val rD: Double,          // R(d), мкм
    val pK: Double,          // P(k) высота профиля, мкм
    val qDd: Double,         // Q(dd) первая глубина, мкм
    val f: Double,           // F шаг, мм
    val starts: Int = 1,     // число заходов (Z_SHIFT)
    // ─── Структурированный первый блок (T5/T6) ───
    val structured: Boolean = false,
    val finishRepeats: Int = 2,        // m: 01..99
    val chamferInPitch: Double = 0.0,  // r: в 0.1·шага
    val threadAngleDeg: Double = 60.0, // a: 80/60/55/30/29/0
    val infeedScheme: ThreadInfeedScheme = ThreadInfeedScheme.FLANK,
    /** Конусность R (радиусный перепад) для NPT, мм. null — цилиндрическая. */
    val taperR: Double? = null,
)

/** Проблема валидации */
data class ValidationIssue(
    val severity: Severity,
    val message: String
)

/** Требование к возможностям станка */
sealed class CapabilityRequirement(val description: String) {
    object CAxis : CapabilityRequirement("ось C")
    object LiveTooling : CapabilityRequirement("приводной инструмент")
    object HighPressureCoolant : CapabilityRequirement("высоконапорная СОЖ")
    object SubSpindle : CapabilityRequirement("противошпиндель")
    object Tailstock : CapabilityRequirement("задняя бабка")
    object PartCatcher : CapabilityRequirement("ловушка деталей")

    /** Удовлетворяет ли профиль станка этому требованию. */
    fun isSatisfied(caps: Capabilities): Boolean = when (this) {
        CAxis -> caps.cAxis
        LiveTooling -> caps.liveTooling
        HighPressureCoolant -> caps.highPressureCoolant
        SubSpindle -> caps.subSpindle
        Tailstock -> caps.tailstock
        PartCatcher -> caps.partCatcher
    }
}

/** Тип поля параметра — для авто-UI */
enum class ParamKind { Number, Boolean }

/**
 * Описание одного параметра стратегии.
 * UI строится по списку ParamSpec без ручной вёрстки под каждую стратегию.
 */
data class ParamSpec(
    val key: String,
    val displayName: String,
    val unit: String = "",
    val default: Double = 0.0,
    val min: Double? = null,
    val max: Double? = null,
    val kind: ParamKind = ParamKind.Number,
    val hint: String = "",
)

/** Тип модификатора */
sealed class ModifierType {
    object SSV : ModifierType()               // синусоидальная скорость
    object LFV : ModifierType()               // линейная частота
    object TrapezoidalFeed : ModifierType()   // трапецеидальная подача
    object ControlledExit : ModifierType()    // контролируемый выход
    object SpringPass : ModifierType()        // пружинный проход
    object FeedHomogenization : ModifierType() // гомогенизация подачи
}

/** Базовый класс параметров стратегии (маркер) */
open class StrategyParameters
