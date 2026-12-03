package com.example.techcalc.cam.core

import com.example.techcalc.cam.CamContext

/**
 * T1: разделение на слои.
 *
 *   • PathScheme — геометрия съёма (где снимается материал), без G/M-кодов.
 *   • Technique  — метод (вход, стружка, отскок, стабилизация, качество), трансформатор проходов.
 *   • SchemeEngine — схема + техники по порядку применения.
 *
 * Форма вывода (циклы/перемещения) — отдельный слой (NCGenerator).
 */

/** Параметры схемы съёма (маркер). */
open class SchemeParams

/** Параметры техники (маркер). */
open class TechParams

/** Группа техник. */
enum class TechniqueGroup { ENTRY, EXIT, CHIP, RETRACT, STAB, QUAL, THREAD, AUX }

/** Уровень поддержки техники формой вывода. */
enum class SupportLevel { NATIVE, BAKED, EXPAND_ONLY }

/** Схема съёма: только геометрия траектории. */
interface PathScheme<P : SchemeParams> {
    val id: String
    val displayName: String
    val applicableTo: Set<OperationType>
    val parameterSpec: List<ParamSpec>
    fun defaultParams(): P
    fun generate(ctx: CamContext, params: P): List<Pass>
    fun preferredCycles(): List<String>
    fun generateDefault(ctx: CamContext): List<Pass> = generate(ctx, defaultParams())

    /** Параметры по умолчанию для цикла. */
    fun defaultMachiningParams(): MachiningParams? = null

    /** Типизированные параметры из карты значений (ключи — ParamSpec.key). */
    fun paramsFromMap(overrides: Map<String, Double>): P = defaultParams()

    /** Генерация с переопределёнными параметрами (режимы калькулятора/ползунки). */
    fun generateWithOverrides(ctx: CamContext, overrides: Map<String, Double>): List<Pass> =
        generate(ctx, paramsFromMap(overrides))

    /** Параметры цикла с учётом переопределений. */
    fun machiningParamsFor(overrides: Map<String, Double>): MachiningParams? = defaultMachiningParams()

    /** Параметры резьбового цикла G76 (null — не резьбовая схема). */
    fun threadParamsFor(overrides: Map<String, Double>): ThreadCycleParams? = null

    /**
     * Параметры цикла с доступом к контексту (faceAllowance, spindleRpm, feedMax).
     * По умолчанию делегирует в [machiningParamsFor].
     */
    fun machiningParamsFor(ctx: CamContext, overrides: Map<String, Double>): MachiningParams? =
        machiningParamsFor(overrides)

    /** Явный цикл постпроцессора ("G73","G90","G94","G81".."G89"); null — авто. */
    fun preferredCycleHint(): String? = null

    /**
     * Явный цикл с учётом переопределений параметров (например cycleCode → G83).
     * По умолчанию — без учёта переопределений.
     */
    fun preferredCycleHint(overrides: Map<String, Double>): String? = preferredCycleHint()

    /**
     * Проверка применимости с учётом параметров (для гейта перед генерацией).
     * Принимает карту переопределений (ключи ParamSpec) — безопасно для PathScheme<*>.
     */
    fun isApplicable(ctx: CamContext, overrides: Map<String, Double>): ApplicabilityResult =
        ApplicabilityResult.Applicable
}

/** Техника: трансформатор проходов (не генератор траектории). */
interface Technique<P : TechParams> {
    val id: String
    val group: TechniqueGroup
    val displayName: String
    val parameterSpec: List<ParamSpec>
    val cycleSupport: Map<String, SupportLevel> get() = emptyMap()
    val conflictsWith: Set<String> get() = emptySet()
    val forbiddenOn: Set<OperationType> get() = emptySet()
    fun defaultParams(): P
    fun apply(passes: List<Pass>, ctx: CamContext, params: P): List<Pass>
    fun applyDefault(passes: List<Pass>, ctx: CamContext): List<Pass> =
        apply(passes, ctx, defaultParams())

    /**
     * Создать параметры техники из мапы строк -> Double.
     * По умолчанию — дефолтные параметры (обратная совместимость).
     * Переопределяют техники, у которых есть UI-слайдеры параметров.
     */
    fun paramsFromMap(map: Map<String, Double>): P = defaultParams()

    /**
     * Декларативная применимость в конкретном контексте.
     * `NotApplicable` — техника НЕ применяется, причина идёт в журнал.
     * По умолчанию — применима (обратная совместимость).
     */
    fun applicability(ctx: CamContext, params: P): ApplicabilityResult =
        ApplicabilityResult.Applicable

    /** Применимость с параметрами по умолчанию (для движка). */
    fun applicabilityDefault(ctx: CamContext): ApplicabilityResult =
        applicability(ctx, defaultParams())

    /**
     * Решение с обоснованием (Evidence) — для журнала решений.
     * По умолчанию строится из [applicability]; техники могут уточнять.
     */
    fun decision(ctx: CamContext, params: P): Decision =
        when (val a = applicability(ctx, params)) {
            is ApplicabilityResult.NotApplicable ->
                Decision.NotApplicable(a.reason)

            is ApplicabilityResult.ApplicableWithWarning -> Decision.Applicable(
                listOf(Evidence("applicability", 1.0, null, a.text, "applicability"))
            )

            else -> Decision.Applicable(
                // Базовая трассируемость: фиксируем объявленные границы параметров.
                parameterSpec.take(4).map { spec ->
                    Evidence(spec.key, spec.default, spec.max, id, "parameterSpec")
                }
            )
        }

    /**
     * Сегментов кадров на оборот, вносимых техникой.
     * 0 — техника не дробит движение, проверка пропускной способности не нужна.
     * Модуляционные техники (SSV/LFV) переопределяют значение.
     */
    val modulationSegmentsPerRev: Int get() = 0

    /**
     * Проверка пропускной способности кадров (T7) для текущих оборотов.
     * Ограничения стойки: 200 кадров/с и минимум 8 мс на кадр.
     */
    fun checkThroughputDefault(ctx: CamContext): ApplicabilityResult {
        val segments = modulationSegmentsPerRev
        if (segments <= 0) return ApplicabilityResult.Applicable
        val rpm = ctx.cutting.rpm
        if (rpm <= 0.0) return ApplicabilityResult.Applicable
        val result = TechniqueChecks.throughput(
            rpm = rpm,
            segmentsPerRev = segments,
            maxBlocksPerSecond = 200,
            minBlockTimeMs = 8.0,
        )
        return if (result.ok) ApplicabilityResult.Applicable
        else ApplicabilityResult.NotApplicable(
            result.reason ?: "недостаточная пропускная способность кадров"
        )
    }

    /** Работает ли техника в текущем контексте (null — работает). */
    fun statusHint(ctx: CamContext): String? = null
}

/** Реестр схем съёма. */
class SchemeRegistry {
    private val map = mutableMapOf<String, PathScheme<*>>()
    fun register(scheme: PathScheme<*>) { map[scheme.id] = scheme }
    fun getById(id: String): PathScheme<*>? = map[id]
    fun all(): List<PathScheme<*>> = map.values.toList()

    companion object {
        fun default(): SchemeRegistry = SchemeRegistry().apply {
            register(com.example.techcalc.cam.schemes.LongLayersScheme())
            register(com.example.techcalc.cam.schemes.ContourFinishScheme())
            register(com.example.techcalc.cam.schemes.BoreInsideOutScheme())
            register(com.example.techcalc.cam.schemes.AxialHoleScheme())
            register(com.example.techcalc.cam.schemes.HolesDrillingScheme())
            register(com.example.techcalc.cam.schemes.GrooveMultiPlungeScheme())
            register(com.example.techcalc.cam.schemes.FaceGrooveScheme())
            register(com.example.techcalc.cam.schemes.ThreadProfileScheme())
            register(com.example.techcalc.cam.schemes.ContourCopyScheme())
            register(com.example.techcalc.cam.schemes.LongitudinalCycleScheme())
            register(com.example.techcalc.cam.schemes.FaceCycleScheme())
            register(com.example.techcalc.cam.schemes.CannedDrillScheme())
        }
    }
}

/** Реестр техник. */
class TechniqueRegistry {
    private val map = mutableMapOf<String, Technique<*>>()
    fun register(t: Technique<*>) { map[t.id] = t }
    fun getById(id: String): Technique<*>? = map[id]
    fun all(): List<Technique<*>> = map.values.toList()

    companion object {
        fun default(): TechniqueRegistry = TechniqueRegistry().apply {
            register(com.example.techcalc.cam.techniques.TrapezoidalEntryTechnique())
            register(com.example.techcalc.cam.techniques.RampEntryTechnique())
            register(com.example.techcalc.cam.techniques.SynchroAccelTechnique())
            register(com.example.techcalc.cam.techniques.AntiBellmouthTechnique())
            register(com.example.techcalc.cam.techniques.PeckRetractTechnique())
            register(com.example.techcalc.cam.techniques.VariablePeckTechnique())
            register(com.example.techcalc.cam.techniques.MicroReverseTechnique())
            register(com.example.techcalc.cam.techniques.ChipFlowTechnique())
            register(com.example.techcalc.cam.techniques.AlternateDirectionTechnique())
            register(com.example.techcalc.cam.techniques.DwellChipTechnique())
            register(com.example.techcalc.cam.techniques.LfvTechnique())
            register(com.example.techcalc.cam.techniques.RoughRetractTechnique())
            register(com.example.techcalc.cam.techniques.AngledExitTechnique())
            register(com.example.techcalc.cam.techniques.RadialExitTechnique())
            register(com.example.techcalc.cam.techniques.SsvTechnique())
            register(com.example.techcalc.cam.techniques.SafeRpmTechnique())
            register(com.example.techcalc.cam.techniques.DeflectionCompTechnique())
            register(com.example.techcalc.cam.techniques.FeedHomogenizationTechnique())
            register(com.example.techcalc.cam.techniques.SpringPassTechnique())
            register(com.example.techcalc.cam.techniques.PolishPassTechnique())
            register(com.example.techcalc.cam.techniques.FeedForRaTechnique())
            register(com.example.techcalc.cam.techniques.GrooveFeedSplitTechnique())
            register(com.example.techcalc.cam.techniques.OffsetCompTechnique())
        }
    }
}

/**
 * Движок генерации: схема → техники по порядку применения.
 *
 * Фазы: ENTRY → CHIP → RETRACT → EXIT → STAB → QUAL → AUX.
 * Порядок жёсткий: так вход/стружка/отскок/выход влияют на геометрию кадра
 * до модуляций и доводочных проходов.
 */
class SchemeEngine(private val techniques: List<Technique<*>> = emptyList()) {

    fun generate(scheme: PathScheme<*>, ctx: CamContext): List<Pass> =
        generate(scheme, ctx, emptyMap())

    /** Генерация с переопределёнными параметрами (ключи ParamSpec схемы + префиксы техник). */
    fun generate(scheme: PathScheme<*>, ctx: CamContext, overrides: Map<String, Double>): List<Pass> =
        generateDetailed(scheme, ctx, overrides).passes

    /** Результат гейта техник: проходы + неприменённые техники с причинами. */
    data class GateResult(
        val passes: List<Pass>,
        val blocked: List<Pair<String, String>>, // id техники to причина
    )

    /**
     * Генерация с отчётом: техники, объявившие `NotApplicable`, НЕ применяются,
     * их причины возвращаются в [GateResult.blocked] (для журнала CAM).
     *
     * Параметры техник извлекаются из `overrides` по префиксу `{technique.id}_`.
     * Например: "s1_ssv_amplitudePct" → техника "s1_ssv", параметр "amplitudePct".
     */
    fun generateDetailed(
        scheme: PathScheme<*>,
        ctx: CamContext,
        overrides: Map<String, Double> = emptyMap(),
    ): GateResult {
        var passes = if (overrides.isEmpty()) {
            scheme.generateDefault(ctx)
        } else {
            scheme.generateWithOverrides(ctx, overrides)
        }
        val op = scheme.applicableTo.firstOrNull()
        val ordered = techniques
            .filter { op == null || !it.forbiddenOn.contains(op) }
            .sortedBy { phaseOrder(it.group) }
        val blocked = mutableListOf<Pair<String, String>>()
        val enabledIds = mutableSetOf<String>()
        for (t in ordered) {
            // Проверка конфликтов
            val hasConflict = t.conflictsWith.any { enabledIds.contains(it) }
            if (hasConflict) {
                val conflictWith = t.conflictsWith.first { enabledIds.contains(it) }
                blocked += t.id to "conflicts with $conflictWith"
                continue
            }
            // Извлекаем параметры для конкретной техники по префиксу её ID
            val techOverrides = overrides.filterKeys { it.startsWith("${t.id}_") }
                .mapKeys { it.key.removePrefix("${t.id}_") }

            val params = @Suppress("UNCHECKED_CAST")
                (t as Technique<TechParams>).paramsFromMap(techOverrides)

            when (val a = t.applicability(ctx, params)) {
                is ApplicabilityResult.NotApplicable -> blocked += t.id to a.reason
                else -> when (val tp = t.checkThroughputDefault(ctx)) {
                    is ApplicabilityResult.NotApplicable -> blocked += t.id to tp.reason
                    else -> {
                        passes = @Suppress("UNCHECKED_CAST")
                            (t as Technique<TechParams>).apply(passes, ctx, params)
                        enabledIds.add(t.id)
                    }
                }
            }
        }
        return GateResult(passes, blocked)
    }

    fun hasConflict(a: Technique<*>, b: Technique<*>): Boolean =
        a.conflictsWith.contains(b.id) || b.conflictsWith.contains(a.id)

    companion object {
        fun withDefaults(): SchemeEngine = SchemeEngine(TechniqueRegistry.default().all())

        /** Индекс фазы техники (меньше — раньше применяется). */
        fun phaseOrder(group: TechniqueGroup): Int = when (group) {
            TechniqueGroup.ENTRY -> 0
            TechniqueGroup.CHIP -> 1
            TechniqueGroup.RETRACT -> 2
            TechniqueGroup.EXIT -> 3
            TechniqueGroup.STAB -> 4
            TechniqueGroup.QUAL -> 5
            TechniqueGroup.THREAD -> 6
            TechniqueGroup.AUX -> 7
        }
    }
}
