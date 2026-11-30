package com.example.techcalc.cam.strategies

import com.example.techcalc.Severity
import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.*
import kotlin.math.roundToInt

/**
 * Нарезание резьбы циклом G76.
 *
 * Параметры берутся из ThreadResult / G76Params — модуль резьбы НЕ изменяется.
 * В CAM значения используются «как надо»: X в диаметре, Q/R/P в микронах.
 * Запрещённые модификаторы: SSV, LFV, ControlledExit (согласно N.8.2D).
 *
 * ВАЖНО: у Fanuc G76 НЕТ селектора метода врезания (никаких P1/P2/P3).
 * Формат первого блока — P(m)(r)(a):
 *   m — число чистовых повторов (01–99),
 *   r — заход/фаска в 0.1·шага (00–99),
 *   a — угол вершины резца (80/60/55/30/29/0).
 * Закон глубин фиксированный (постоянная площадь сечения, ~√n, с полом Q(Δdmin)).
 * Попеременное фланговое в G76 НЕ реализуется — только серия G92/G32.
 *
 * Источники:
 *   • FANUC 0i-TF Plus Programming Manual — цикл G76
 *   • ГОСТ 16093-2004 — метрическая резьба
 */
class ThreadG76 : CamStrategy<ThreadG76.Params> {
    override val key = "thread_g76"
    override val displayName = "Нарезание резьбы (G76)"
    override val operationType = OperationType.Threading
    override val supportedOutputModes = setOf(OutputMode.Cycles)
    override val forbiddenModifiers =
        setOf(ModifierType.SSV, ModifierType.LFV, ModifierType.ControlledExit)
    override val requiredToolKinds = setOf(HolderType.Threading)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 80.0, min = 20.0, max = 300.0),
        ParamSpec("xFinal", "X последнего прохода", "мм (диаметр)", default = 0.0, min = 0.0, max = 500.0),
        ParamSpec("zEnd", "Z конца резьбы", "мм", default = 0.0, min = -1000.0, max = 0.0),
        ParamSpec("f", "Шаг резьбы", "мм", default = 0.0, min = 0.0, max = 8.0),
        ParamSpec("pK", "Высота профиля P(k)", "мкм", default = 0.0, min = 0.0, max = 20000.0),
        ParamSpec("qDd", "Первая глубина Q(Δd)", "мкм", default = 0.0, min = 0.0, max = 10000.0),
        ParamSpec("qDdMin", "Мин. глубина Q(Δdmin)", "мкм", default = 100.0, min = 1.0, max = 1000.0),
        ParamSpec("rD", "Припуск R(d)", "мкм", default = 0.0, min = 0.0, max = 1000.0),
        ParamSpec("starts", "Число заходов", "", default = 1.0, min = 1.0, max = 8.0),
        ParamSpec("finishRepeats", "Чистовые повторы (m)", "", default = 2.0, min = 1.0, max = 99.0),
        ParamSpec("chamferInPitch", "Фаска/заход (r), ×шаг", "", default = 0.0, min = 0.0, max = 9.9),
        ParamSpec("threadAngleDeg", "Угол вершины (a)", "°", default = 60.0, min = 0.0, max = 80.0),
        ParamSpec(
            "infeedScheme", "Врезание: 1=фланг, 2=поперем., 3=мод.", "",
            default = 1.0, min = 1.0, max = 3.0,
        ),
    )

    /**
     * Параметры стратегии. Типы соответствуют G76Params:
     * pMRa — строка, Q/R/P — микроны, xFinal — диаметр, zEnd — готовый Z.
     */
    data class Params(
        var cuttingSpeed: Double = 80.0,
        var xFinal: Double = 0.0,
        var zEnd: Double = 0.0,
        var pMRa: String = "020060",
        var qDdMin: Double = 100.0,
        var rD: Double = 0.0,
        var pK: Double = 0.0,
        var qDd: Double = 0.0,
        var f: Double = 0.0,
        var starts: Int = 1,
        var finishRepeats: Int = 2,
        var chamferInPitch: Double = 0.0,
        var threadAngleDeg: Double = 60.0,
        var infeedScheme: Int = 1,
    ) : StrategyParameters()

    override fun defaultParams(): Params = Params()

    override fun isApplicable(ctx: CamContext, params: Params): ApplicabilityResult {
        if (params.f <= 0.0) {
            return ApplicabilityResult.NotApplicable("Шаг резьбы не задан")
        }
        if (ctx.material.E <= 0.0) {
            return ApplicabilityResult.NotApplicable("Модуль упругости материала не задан")
        }
        if (params.pK <= 0.0) {
            return ApplicabilityResult.NotApplicable("Высота профиля P(k) не задана")
        }
        return ApplicabilityResult.Applicable
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val p = params
        val passes = mutableListOf<Pass>()
        val workpiece = ctx.workpiece
        val cutting = ctx.cutting

        val stockDia = workpiece.outerDiameter
        val length = workpiece.length
        val rpm = if (cutting.rpm > 0) cutting.rpm else 600.0
        val spindle = SpindleParams(speed = rpm, mode = SpindleMode.RPM)

        passes.add(Pass(PassType.Rapid, Point(x = stockDia / 2.0 + 3.0, z = length + 5.0), spindle = spindle, notes = "Подвод к резьбе"))
        passes.add(Pass(PassType.SpindleOn, Point(x = stockDia / 2.0 + 3.0, z = length + 5.0), spindle = spindle, notes = "Включение шпинделя n=${"%.0f".format(rpm)} об/мин"))
        passes.add(Pass(PassType.Rapid, Point(x = p.xFinal / 2.0 + 5.0, z = length + 2.0), spindle = spindle, notes = "Быстрый подход к резьбе"))
        passes.add(
            Pass(
                type = PassType.ThreadSync,
                point = Point(x = p.xFinal / 2.0, z = p.zEnd),
                feed = p.f,
                spindle = spindle,
                notes = "G76 P=${p.pMRa} Q=${p.qDdMin.roundToInt()} R=${p.rD.roundToInt()} | P(k)=${p.pK.roundToInt()} Q=${p.qDd.roundToInt()}",
            )
        )
        passes.add(Pass(PassType.Rapid, Point(x = stockDia / 2.0 + 5.0, z = length + 5.0), spindle = spindle, notes = "Отвод после резьбы"))
        passes.add(Pass(PassType.SpindleOff, Point(x = stockDia / 2.0 + 5.0, z = length + 5.0), notes = "Выключение шпинделя"))
        return passes
    }

    override fun estimatePasses(ctx: CamContext, params: Params): PassEstimate =
        PassEstimate(
            passCount = 1,
            estimatedCycleTimeSeconds = 3.0,
            materialRemovalCm3 = 0.0,
        )

    override fun validateParams(params: Params): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        if (params.f <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Шаг резьбы должен быть > 0"))
        if (params.qDd <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Глубина одного прохода должна быть > 0"))
        if (params.pK <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Угол профиля/высота резьбы должен быть > 0"))
        return issues
    }

    override fun machiningParams(params: Params): MachiningParams = MachiningParams(
        roughingDepth = if (params.qDd > 0) params.qDd / 1000.0 else 0.2,
        retract = if (params.rD > 0) params.rD / 1000.0 else 0.0,
        finishAllowance = 0.0,
        feedPerRev = params.f,
        cuttingSpeed = params.cuttingSpeed,
    )

    override fun threadParams(params: Params): ThreadCycleParams = ThreadCycleParams(
        xFinal = params.xFinal,
        zEnd = params.zEnd,
        pMRa = params.pMRa,
        qDdMin = params.qDdMin,
        rD = params.rD,
        pK = params.pK,
        qDd = params.qDd,
        f = params.f,
        starts = params.starts,
        structured = true,
        finishRepeats = params.finishRepeats,
        chamferInPitch = params.chamferInPitch,
        threadAngleDeg = params.threadAngleDeg,
        infeedScheme = when (params.infeedScheme) {
            2 -> ThreadInfeedScheme.ALT_FLANK
            3 -> ThreadInfeedScheme.MOD_FLANK
            else -> ThreadInfeedScheme.FLANK
        },
    )

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            xFinal = overrides["xFinal"] ?: d.xFinal,
            zEnd = overrides["zEnd"] ?: d.zEnd,
            pMRa = d.pMRa,
            qDdMin = overrides["qDdMin"] ?: d.qDdMin,
            rD = overrides["rD"] ?: d.rD,
            pK = overrides["pK"] ?: d.pK,
            qDd = overrides["qDd"] ?: d.qDd,
            f = overrides["f"] ?: d.f,
            starts = (overrides["starts"] ?: d.starts.toDouble()).toInt(),
            finishRepeats = (overrides["finishRepeats"] ?: d.finishRepeats.toDouble()).toInt(),
            chamferInPitch = overrides["chamferInPitch"] ?: d.chamferInPitch,
            threadAngleDeg = overrides["threadAngleDeg"] ?: d.threadAngleDeg,
            infeedScheme = (overrides["infeedScheme"] ?: d.infeedScheme.toDouble()).toInt(),
        )
    }
}
