package com.example.techcalc.cam

import com.example.techcalc.cam.core.*
import com.example.techcalc.cam.nc.NCGenerator
import com.example.techcalc.cam.nc.NCProgram
import com.example.techcalc.cam.operations.drilling.DrillingModule
import com.example.techcalc.cam.operations.grooving.GroovingModule
import com.example.techcalc.cam.operations.inner_turning.InnerTurningModule
import com.example.techcalc.cam.operations.outer_turning.ForceReport
import com.example.techcalc.cam.operations.outer_turning.OuterTurningModule
import com.example.techcalc.cam.operations.threading.ThreadingModule
import com.example.techcalc.cam.strategies.DrillPeck
import com.example.techcalc.cam.strategies.MultipleGrooving
import com.example.techcalc.cam.strategies.OuterFinish
import com.example.techcalc.cam.strategies.OuterRoughLongitudinal
import com.example.techcalc.cam.strategies.ThreadG76
import com.example.techcalc.cam.core.SchemeEngine
import com.example.techcalc.cam.core.SchemeRegistry
import com.example.techcalc.cam.core.TechniqueRegistry
import com.example.techcalc.cam.validation.CollisionChecker
import com.example.techcalc.cam.validation.Validator
import com.example.techcalc.cam.validation.ValidationResult
import com.example.techcalc.ForceCalc
import com.example.techcalc.Material

/**
 * CAM-модуль TechCalc — ядро генерации G-кода для токарной обработки.
 * 
 * Архитектура:
 * 1. StrategyEngine — выбирает стратегию по дереву решений
 * 2. OperationModule — генерирует нейтральные Pass-объекты
 * 3. NCGenerator — транслирует Pass в G/M-коды
 * 4. Validator — проверяет безопасность программы
 * 
 * Все M-коды и станко-специфичные данные — в MachineProfile.
 * Карта наладки — в SetupSheet.
 */
class TechCalcCAM(
    private val machineProfile: MachineProfile,
    private val setupSheet: SetupSheet,
) {
    private val strategyEngine = StrategyEngine(machineProfile)
    private val validator = Validator(machineProfile, setupSheet)
    private val outerTurning = OuterTurningModule()
    private val innerTurning = InnerTurningModule()
    private val grooving = GroovingModule()
    private val threading = ThreadingModule()
    private val drilling = DrillingModule()

    /** Реестр стратегий со встроенным набором. */
    val registry: StrategyRegistry = StrategyRegistry.default()

    /**
     * Сгенерировать G-код для наружного точения.
     */
    fun generateOuterTurning(
        workpiece: WorkpieceGeometry,
        tool: ToolAssembly,
        material: Material,
        roughing: Boolean = true,
    ): GeneratedProgram {
        // 1. Выбор стратегии
        val physics = calculatePhysics(tool, material, workpiece)
        val strategy = strategyEngine.selectOuterTurning(workpiece, tool, physics)

        // 2. Генерация проходов
        val passes = when (strategy.key) {
            "roughing_g71" -> {
                outerTurning.generateRoughingPasses(
                    workpiece = workpiece,
                    tool = tool,
                    material = material,
                    maxDepth = physics.maxDepthOfCut,
                    feedPerRev = physics.maxFeedPerRev,
                    cuttingSpeed = physics.cuttingSpeed,
                )
            }
            "prime_turning" -> {
                outerTurning.generatePrimeTurningPasses(
                    workpiece = workpiece,
                    tool = tool,
                    material = material,
                    feedPerRev = physics.maxFeedPerRev,
                    cuttingSpeed = physics.cuttingSpeed,
                )
            }
            "flexible_part_91deg" -> {
                outerTurning.generateRoughingPasses(
                    workpiece = workpiece,
                    tool = tool,
                    material = material,
                    maxDepth = physics.maxDepthOfCut,
                    feedPerRev = physics.maxFeedPerRev,
                    cuttingSpeed = physics.cuttingSpeed,
                )
            }
            else -> {
                outerTurning.generateRoughingPasses(
                    workpiece = workpiece,
                    tool = tool,
                    material = material,
                    maxDepth = physics.maxDepthOfCut,
                    feedPerRev = physics.maxFeedPerRev,
                    cuttingSpeed = physics.cuttingSpeed,
                )
            }
        }

        // 3. Чистовой проход
        val finishingPasses = outerTurning.generateFinishingPasses(
            workpiece = workpiece,
            tool = tool,
            material = material,
            feedPerRev = physics.maxFeedPerRev * 0.5,
            cuttingSpeed = physics.cuttingSpeed * 1.3,
            forceReport = ForceReport(
                cuttingForce = physics.forces?.cuttingForce ?: 500.0,
                radialForce = physics.forces?.radialForce ?: 250.0,
                feedForce = physics.forces?.feedForce ?: 150.0,
                powerKW = physics.forces?.powerKW ?: 3.0,
                torqueNm = physics.forces?.torqueNm ?: 15.0,
            ),
        )

        // Объединяем
        val allPasses = passes + finishingPasses
        strategy.passes = allPasses

        // 4. Генерация NC
        val ncGenerator = NCGenerator(machineProfile, setupSheet)
        val program = ncGenerator.generate(strategy, tool)

        // 5. Валидация
        val validationResult = validator.validate(program)

        return GeneratedProgram(
            program = program,
            strategy = strategy,
            physics = physics,
            validationResult = validationResult,
            machineProfile = machineProfile,
        )
    }

    /**
     * Сгенерировать G-код для канавок.
     */
    fun generateGrooving(
        grooveWidth: Double,
        grooveDepth: Double,
        grooveZStart: Double,
        grooveZEnd: Double,
        tool: ToolAssembly,
        material: Material,
    ): GeneratedProgram {
        val physics = calculatePhysics(tool, material, WorkpieceGeometry(
            stockDiameter = 65.0,
            maxDia = 65.0,
            length = 120.0,
            lOverD = 1.0,
        ))

        val strategy = strategyEngine.selectGrooving(
            grooveWidth = grooveWidth,
            grooveDepth = grooveDepth,
            tool = tool,
            physics = physics,
        )

        val passes = grooving.generateMultipleGroovingPasses(
            grooveWidth = grooveWidth,
            grooveDepth = grooveDepth,
            grooveZStart = grooveZStart,
            grooveZEnd = grooveZEnd,
            tool = tool,
            feedPerRev = physics.maxFeedPerRev,
            cuttingSpeed = physics.cuttingSpeed,
        )

        strategy.passes = passes

        val ncGenerator = NCGenerator(machineProfile, setupSheet)
        val program = ncGenerator.generate(strategy, tool)
        val validationResult = validator.validate(program)

        return GeneratedProgram(
            program = program,
            strategy = strategy,
            physics = physics,
            validationResult = validationResult,
            machineProfile = machineProfile,
        )
    }

    /**
     * Сгенерировать G-код для растачивания.
     */
    fun generateBoring(
        boreDiameter: Double,
        boreLength: Double,
        tool: ToolAssembly,
        material: Material,
    ): GeneratedProgram {
        val physics = calculatePhysics(tool, material, WorkpieceGeometry(
            stockDiameter = 65.0,
            maxDia = 65.0,
            length = 120.0,
            lOverD = boreLength / boreDiameter,
        ))

        val strategy = strategyEngine.selectInnerTurning(
            workpiece = WorkpieceGeometry(
                stockDiameter = boreDiameter,
                maxDia = boreDiameter,
                length = boreLength,
                lOverD = boreLength / boreDiameter,
            ),
            tool = tool,
            physics = physics,
        )

        val passes = innerTurning.generateInsideOutPasses(
            boreDiameter = boreDiameter,
            boreLength = boreLength,
            tool = tool,
            feedPerRev = physics.maxFeedPerRev,
            cuttingSpeed = physics.cuttingSpeed,
        )

        strategy.passes = passes

        val ncGenerator = NCGenerator(machineProfile, setupSheet)
        val program = ncGenerator.generate(strategy, tool)
        val validationResult = validator.validate(program)

        return GeneratedProgram(
            program = program,
            strategy = strategy,
            physics = physics,
            validationResult = validationResult,
            machineProfile = machineProfile,
        )
    }

    /**
     * Сгенерировать G-код для резьбы.
     */
    fun generateThreading(
        threadMajorDia: Double,
        threadPitch: Double,
        threadLength: Double,
        threadAngle: Double = 60.0,
        multiStart: Int = 1,
        tool: ToolAssembly,
        material: Material,
    ): GeneratedProgram {
        val threadMinorDia = threadMajorDia - 1.3 * threadPitch // приблизительный
        val physics = calculatePhysics(tool, material, WorkpieceGeometry(
            stockDiameter = threadMajorDia,
            maxDia = threadMajorDia,
            length = threadLength,
            lOverD = 1.0,
        ))

        val strategy = strategyEngine.selectThreading(
            threadPitch = threadPitch,
            threadDepth = (threadMajorDia - threadMinorDia) / 2.0,
            threadAngle = threadAngle,
            material = material.name,
            physics = physics,
        )

        val passes = threading.generateThreadingPasses(
            threadMajorDia = threadMajorDia,
            threadMinorDia = threadMinorDia,
            threadPitch = threadPitch,
            threadLength = threadLength,
            threadAngle = threadAngle,
            multiStart = multiStart,
            tool = tool,
            feedPerRev = threadPitch,
            cuttingSpeed = physics.cuttingSpeed,
        )

        strategy.passes = passes

        val ncGenerator = NCGenerator(machineProfile, setupSheet)
        val program = ncGenerator.generate(strategy, tool)
        val validationResult = validator.validate(program)

        return GeneratedProgram(
            program = program,
            strategy = strategy,
            physics = physics,
            validationResult = validationResult,
            machineProfile = machineProfile,
        )
    }

    /**
     * Сгенерировать G-код для сверления.
     */
    fun generateDrilling(
        boreDiameter: Double,
        boreDepth: Double,
        tool: ToolAssembly,
        material: Material,
        useHPC: Boolean = false,
    ): GeneratedProgram {
        val physics = calculatePhysics(tool, material, WorkpieceGeometry(
            stockDiameter = 65.0,
            maxDia = 65.0,
            length = 120.0,
            lOverD = 1.0,
        ))

        val passes = if (useHPC) {
            drilling.generateDeepDrillHPCPasses(
                boreDiameter = boreDiameter,
                boreDepth = boreDepth,
                tool = tool,
                feedPerRev = physics.maxFeedPerRev,
                cuttingSpeed = physics.cuttingSpeed,
            )
        } else {
            drilling.generatePeckDrillingPasses(
                boreDiameter = boreDiameter,
                boreDepth = boreDepth,
                tool = tool,
                feedPerRev = physics.maxFeedPerRev,
                cuttingSpeed = physics.cuttingSpeed,
            )
        }

        val strategy = Strategy(
            key = "drilling_peck",
            name = "СВЕРЛЕНИЕ",
            operationType = OperationType.Drilling,
            passes = passes,
            rationale = "Peck-сверление",
        )

        val ncGenerator = NCGenerator(machineProfile, setupSheet)
        val program = ncGenerator.generate(strategy, tool)
        val validationResult = validator.validate(program)

        return GeneratedProgram(
            program = program,
            strategy = strategy,
            physics = physics,
            validationResult = validationResult,
            machineProfile = machineProfile,
        )
    }

    /**
     * Выполнить схему съёма + набор техник (схема-driven режим панели).
     */
    fun runScheme(
        ctx: CamContext,
        schemeId: String,
        techniqueIds: List<String>,
        tool: ToolAssembly,
        overrides: Map<String, Double>? = null,
        autoFace: Boolean = false,
    ): StrategyRun {
        val scheme = SchemeRegistry.default().getById(schemeId)
            ?: throw IllegalArgumentException("Схема '$schemeId' не зарегистрирована")
        val allTechs = TechniqueRegistry.default().all()
        val chosen = techniqueIds.mapNotNull { id -> allTechs.firstOrNull { it.id == id } }
        // Режимы калькулятора и ползунки применяются к параметрам схемы.
        val passes = if (overrides != null) {
            SchemeEngine(chosen).generate(scheme, ctx, overrides)
        } else {
            SchemeEngine(chosen).generate(scheme, ctx)
        }
        val machining = if (overrides != null) {
            scheme.machiningParamsFor(ctx, overrides)
        } else {
            scheme.defaultMachiningParams()
        }
        val core = Strategy(
            key = scheme.id,
            name = scheme.displayName,
            operationType = scheme.applicableTo.firstOrNull() ?: com.example.techcalc.cam.core.OperationType.ExternalTurning,
            passes = passes,
            machining = machining,
            cycleHint = if (overrides != null) scheme.preferredCycleHint(overrides) else scheme.preferredCycleHint(),
        )

        // Свёртка в цикл: если выбранные техники не выражаются в цикле —
        // переходим на простые перемещения (иначе, например, «переменный
        // пек» не может обойти G71 и стратегия не применяется).
        val effectiveCtx = if (scheme.preferredCycleHint() == null && scheme.preferredCycleHint(overrides ?: emptyMap()) == null) {
            val fold = com.example.techcalc.cam.core.CycleFolder.fold(
                passes, chosen, scheme.preferredCycles(),
            )
            if (!fold.isCycle) {
                ctx.copy(
                    camProfile = ctx.camProfile.copy(
                        defaults = ctx.camProfile.defaults.copy(
                            outputMode = com.example.techcalc.cam.core.OutputMode.Expanded,
                        ),
                    ),
                )
            } else ctx
        } else ctx

        return finishRun(effectiveCtx, core, tool, autoFace)
    }

    /**
     * Общая финализация: постпроцессор + валидатор + коллизии.
     *
     * @param autoFace добавить авто-торцевание припуска (G94) перед основной
     *   операцией, если припуск задан в контексте.
     */
    private fun finishRun(
        ctx: CamContext,
        core: Strategy,
        tool: ToolAssembly,
        autoFace: Boolean = false,
    ): StrategyRun {
        val effective = if (autoFace) AutoFacing.compose(ctx, core) else core
        val program = NCGenerator(ctx.camProfile, setupSheet).generate(effective, tool)
        val base = Validator(ctx.camProfile, setupSheet).validate(program)
        val collisions = CollisionChecker.check(effective.facePasses + effective.passes, ctx)
        val issues = base.issues + collisions.map {
            com.example.techcalc.cam.core.ValidationIssue(it.severity, it.message)
        }
        val validation = com.example.techcalc.cam.validation.ValidationResult(
            isSafe = issues.none {
                it.severity == com.example.techcalc.Severity.DANGER ||
                        it.severity == com.example.techcalc.Severity.INVALID
            },
            issues = issues,
        )
        return StrategyRun(
            strategyKey = effective.key,
            program = program,
            validation = validation,
            passes = effective.facePasses + effective.passes,
            simulationPasses = effective.facePasses + expandSimulation(effective),
            autoFacingApplied = effective.facePasses.isNotEmpty(),
        )
    }

    /**
     * Проходы для визуализации. Для циклов, которые сами повторяют контур
     * (G73), разворачиваем повторения — иначе симуляция не соответствует УП.
     */
    private fun expandSimulation(core: Strategy): List<com.example.techcalc.cam.core.Pass> {
        if (core.cycleHint != "G73") return core.passes
        val contour = core.passes.filter { it.isProfile }
            .ifEmpty {
                core.passes.filter { it.type is com.example.techcalc.cam.core.PassType.Linear || it.type is com.example.techcalc.cam.core.PassType.Arc }
            }
        if (contour.isEmpty()) return core.passes
        val m = core.machining
        val uTotal = (m?.roughingDepth ?: 0.0).let { kotlin.math.abs(it) }
        val wTotal = (m?.finishAllowance ?: 0.0).let { kotlin.math.abs(it) }
        val cuts = ((m?.retract ?: 1.0).toInt()).coerceIn(1, 60)
        val out = mutableListOf<com.example.techcalc.cam.core.Pass>()
        for (k in 1..cuts) {
            val frac = (cuts - k).toDouble() / cuts
            val dx = uTotal * frac
            val dz = wTotal * frac
            contour.forEach { p ->
                out.add(
                    p.copy(
                        point = com.example.techcalc.cam.core.Point(p.point.x + dx, p.point.z + dz),
                        segmentReason = "G73 проход $k/$cuts",
                    )
                )
            }
        }
        return out
    }

    /**
     * Все применимые стратегии для текущего контекста.
     */
    fun availableStrategies(ctx: CamContext): List<ApplicableStrategy> = registry.getApplicable(ctx)

    /**
     * Авто-выбор стратегии по дереву решений (с учётом модификаторов).
     */
    fun selectStrategy(ctx: CamContext, modifiers: ModifierConfig = ModifierConfig.none()): AutoSelectResult =
        registry.autoSelect(ctx, modifiers)

    /**
     * Выполнить стратегию из реестра: проходы → УП → валидация.
     * Использует CAM-профиль из контекста, чтобы постпроцессор и
     * стратегии работали с одним описанием станка.
     */
    fun runStrategy(
        ctx: CamContext,
        key: String,
        tool: ToolAssembly,
        overrides: Map<String, Double>? = null,
        autoFace: Boolean = false,
    ): StrategyRun {
        val strategy = registry.getById(key)
            ?: throw IllegalArgumentException("Стратегия '$key' не зарегистрирована")
        val passes = if (overrides != null) {
            strategy.generateWithOverrides(ctx, overrides)
        } else {
            strategy.generateDefault(ctx)
        }
        val machining = if (overrides != null) {
            strategy.machiningParamsWithOverrides(overrides)
        } else {
            strategy.defaultMachiningParams()
        }
        val core = Strategy(
            key = strategy.key,
            name = strategy.displayName,
            operationType = strategy.operationType,
            passes = passes,
            machining = machining,
            thread = if (overrides != null) {
                strategy.threadParamsWithOverrides(overrides)
            } else {
                strategy.defaultThreadParams()
            },
        )
        return finishRun(ctx, core, tool, autoFace)
    }

    /**
     * Рассчитать физический отчёт на основе инструмента и материала.
     * Интеграция с существующим ForceCalc из TechCalc.
     */
    private fun calculatePhysics(
        toolAssembly: ToolAssembly,
        material: Material,
        workpiece: WorkpieceGeometry,
        vc: Double = 180.0,
        fn: Double = 0.25,
        ap: Double = 2.0,
    ): PhysicsReport {
        // Создаём Tool из ToolAssembly для ForceCalc
        val tool = com.example.techcalc.Tool(
            name = toolAssembly.holder.description,
            material = "STL",   // сталь державки
            kappaR = toolAssembly.holder.seatAngle,
            gamma = 5.0,       // стандартный передний угол
            noseRadius = toolAssembly.insert.cornerRadius,
            coating = toolAssembly.insert.chipbreaker ?: "",
            shankHeight = toolAssembly.holder.crossSection.height,
            shankWidth = toolAssembly.holder.crossSection.width,
            overhang = toolAssembly.holder.gaugeLength,
            shankMaterial = com.example.techcalc.ShankMaterial.STEEL,
            shankShape = com.example.techcalc.ShankShape.RECTANGULAR,
            shankDiameter = 0.0,
            shankLength = toolAssembly.holder.gaugeLength,
            hasFlat = false,
            flatDepth = 0.0,
            flatWidth = 0.0,
            seatDiameter = toolAssembly.holder.crossSection.width * 0.8,
        )

        // Создаём Cutting из параметров
        val cutting = com.example.techcalc.Cutting(
            depth = ap,
            feed = fn,
            speed = vc,
            rpm = (vc * 1000.0) / (Math.PI * workpiece.maxDia),
            cutDiameter = workpiece.maxDia,
            speedMode = true,
            coolant = true,
            requiredRa = 1.6,
            calibrationK = 1.0,
        )

        // Создаём Safety (коэффициенты запаса VDI 3106)
        val safety = com.example.techcalc.Safety.defaultSafety()

        // Вычисляем силы через ForceCalc
        val forceResult = ForceCalc.calculate(
            material = material,
            tool = tool,
            cutting = cutting,
            safety = safety,
            coolant = true,
        )

        // Определяем тип стружки по категории материала
        val chipType = when (material.category) {
            "Стали углеродистые", "Стали легированные" -> ChipType.Continuous
            "Нержавеющие стали" -> ChipType.Continuous
            "Чугуны" -> ChipType.Controlled
            "Алюминиевые сплавы" -> ChipType.Controlled
            "Титановые сплавы", "Титан" -> ChipType.BirdNest
            "Твёрдые сплавы", "Жаропрочные" -> ChipType.Controlled
            else -> ChipType.Controlled
        }

        return PhysicsReport(
            maxDepthOfCut = minOf(3.0, workpiece.maxDia * 0.1),
            maxFeedPerRev = fn,
            cuttingSpeed = vc,
            forces = ForceForecast(
                cuttingForce = forceResult.fc,
                radialForce = forceResult.ft,
                feedForce = forceResult.ff,
                powerKW = forceResult.power,
                torqueNm = forceResult.torque,
            ),
            vibrationIndex = 0.0,
            chipType = chipType,
            deflectionMicrons = 0.0,
        )
    }

    companion object {
        /**
         * Единая точка входа: CamContext уже содержит и физику,
         * и CAM-профиль станка — отдельный MachineProfile не нужен.
         */
        fun fromContext(ctx: CamContext, setupSheet: SetupSheet): TechCalcCAM =
            TechCalcCAM(ctx.camProfile, setupSheet)
    }
}

/**
 * Результат генерации CAM-программы.
 */
data class GeneratedProgram(
    val program: NCProgram,
    val strategy: Strategy,
    val physics: PhysicsReport,
    val validationResult: ValidationResult,
    private val machineProfile: MachineProfile,
) {
    /** G-код как строка */
    fun toGCode(): String {
        return NCGenerator(
            machineProfile,
            SetupSheet(
                partName = "PART",
                programNumber = program.programNumber,
                revision = 1,
                date = "",
                machineProfileId = "",
            ),
        ).toGCode(program)
    }

    /** Есть ли ошибки валидации */
    val hasErrors: Boolean get() = !validationResult.isSafe

    /** Список проблем */
    val issues: List<String> get() = validationResult.issues.map { "${it.severity}: ${it.message}" }
}

/** Результат выполнения стратегии из реестра. */
data class StrategyRun(
    val strategyKey: String,
    val program: NCProgram,
    val validation: ValidationResult,
    val passes: List<Pass>,
    /** Проходы для симуляции (для G73 — с повторениями контура). */
    val simulationPasses: List<Pass> = passes,
    /** Добавлено ли авто-торцевание припуска (G94). */
    val autoFacingApplied: Boolean = false,
)
