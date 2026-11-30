package com.example.techcalc.cam.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.techcalc.Machine
import com.example.techcalc.MachineProfile
import com.example.techcalc.WizardData
import com.example.techcalc.cam.TechCalcCAM
import com.example.techcalc.cam.core.CycleFolder
import com.example.techcalc.cam.core.CycleTimeEstimator
import com.example.techcalc.cam.core.DefaultTechniques
import com.example.techcalc.cam.core.OutputMode
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.SchemeRegistry
import com.example.techcalc.cam.core.StrategyRegistry
import com.example.techcalc.cam.core.TechniqueRegistry
import com.example.techcalc.cam.core.buildSetupSheet
import com.example.techcalc.cam.core.buildToolAssembly
import com.example.techcalc.cam.core.edgeGeometry
import com.example.techcalc.cam.nc.NCGenerator
import com.example.techcalc.cam.toCamContext
import com.example.techcalc.contour_editor.Contour

/**
 * Общее состояние окна CAM.
 *
 * Живёт в ContourEditorScreen и переживает открытие/закрытие панелей,
 * поэтому одна и та же схема/техники/карта наладки используется и в окне
 * «CAM», и в окне «G-код».
 */
class CamSession {
    // Выбор стратегии/схемы
    var schemeMode by mutableStateOf(true)
    var selectedSchemeId by mutableStateOf<String?>(SchemeRegistry.default().all().firstOrNull()?.id)
    var selectedStrategyKey by mutableStateOf<String?>(null)
    var selectedTechniqueIds by mutableStateOf<Set<String>>(emptySet())

    // Форма вывода и ползунки
    var outputMode by mutableStateOf<OutputMode?>(null)
    var numberFrames by mutableStateOf(true)
    /** Сокращать перемещения (склейка/удаление микроперемещений). */
    var optimizeMoves by mutableStateOf(true)
    /** Авто-торцевание припуска (G94), если он задан в настройках заготовки. */
    var autoFace by mutableStateOf(true)
    /** Коррекция радиуса резца (G41/G42) в УП. */
    var useCompensation by mutableStateOf(false)
    /** Сторона коррекции: "G41" (расточка) или "G42" (наружное). */
    var compDirectionText by mutableStateOf("G42")
    /** Строки движений последней УП — для показа выполняемого кадра. */
    var simLines by mutableStateOf<List<String>>(emptyList())
    /** Настройки полярной фрезеровки (задел на будущее). */
    var milling by mutableStateOf(com.example.techcalc.cam.ui.MillingSettings())
    var overrides by mutableStateOf<Map<String, Double>>(emptyMap())

    // Карта наладки (T-код, корректоры, программа)
    var turretText by mutableStateOf("1")
    var geomText by mutableStateOf("1")
    var wearText by mutableStateOf("11")
    var programText by mutableStateOf("1000")

    // Результат
    var gcode by mutableStateOf("")
    var passes by mutableStateOf<List<Pass>>(emptyList())
    /** Проходы для симуляции (G73 — с повторениями контура). */
    var simulationPasses by mutableStateOf<List<Pass>>(emptyList())
    var messages by mutableStateOf<List<String>>(emptyList())

    // ─── Состояние симуляции (только отрисовка, G-код не трогает) ───
    /** Активна ли симуляция: при false след не рисуется (только статический toolpath). */
    var isSimulationRunning by mutableStateOf(false)
    /** Явная высота отскока для превью, мм; null — авто (дефолт/overrides техники). */
    var retractHeightOverride by mutableStateOf<Double?>(null)

    val turret: Int get() = turretText.toIntOrNull() ?: 1
    val geomOffset: Int get() = geomText.toIntOrNull() ?: turret
    val wearOffset: Int get() = wearText.toIntOrNull() ?: (geomOffset + 10)
    val programNumber: Int get() = programText.toIntOrNull() ?: 1000

    // Карта наладки: список инструментов (для разных контуров/деталей).
    var tools by mutableStateOf(com.example.techcalc.cam.core.ToolSetupMap())
    // Какой инструмент активен для текущей генерации.
    var activeToolIndex by mutableStateOf(0)
}

/**
 * Единая точка генерации УП — используется и кнопкой в окне CAM,
 * и кнопкой в окне «G-код» на главном холсте.
 *
 * @return true если УП сформирована
 */
fun generateCam(
    session: CamSession,
    wizardData: WizardData,
    contour: Contour?,
    holes: List<com.example.techcalc.cam.core.HoleSpec> = emptyList(),
): Boolean {
    // Припуск по торцу — единый источник: модель заготовки.
    val faceAllowance = wizardData.workpiece.faceAllowance
    // Активный инструмент из карты наладки (если список ведётся).
    val activeEntry = session.tools.entries.getOrNull(session.activeToolIndex)
    val activeTurret = activeEntry?.turretPosition ?: session.turret
    val activeGeom = activeEntry?.geometryOffset ?: session.geomOffset
    val activeWear = activeEntry?.wearOffset ?: session.wearOffset

    // Сборка державка+пластина — из активной строки карты наладки (по ISO),
    // с откатом на активную пару мастера и затем на резервный инструмент.
    val toolAssembly = com.example.techcalc.cam.core.resolveToolAssembly(
        holders = wizardData.toolHolders,
        inserts = wizardData.insertPlates,
        currentHolder = wizardData.currentHolder,
        currentInsert = wizardData.currentInsert,
        holderIso = activeEntry?.holderIso,
        insertIso = activeEntry?.insertIso,
        turretPosition = activeTurret,
        geometryOffset = activeGeom,
        wearOffset = activeWear,
        edgeNumber = (activeEntry?.edgeNumber ?: 1).coerceIn(1, 10),
    )

    val profile = wizardData.currentProfile
        ?: MachineProfile.fromMachine(Machine.defaultMachine())
    val baseSheet = buildSetupSheet(
        profile,
        wizardData.workpiece,
        partName = profile.name,
        programNumber = session.programNumber,
        tool = toolAssembly,
        useToolCompensation = session.useCompensation,
        compensationSide = if (session.compDirectionText == "G41") com.example.techcalc.cam.core.CompensationSide.Left
        else com.example.techcalc.cam.core.CompensationSide.Right,
    )
    // Если в карте наладки есть список инструментов — выводим все их T-коды.
    val setupSheet = if (session.tools.entries.isNotEmpty()) {
        baseSheet.copy(tools = session.tools.toSetupTools())
    } else baseSheet

    return try {
        var ctx = wizardData.toCamContext(contour = contour, holes = holes)
        ctx = ctx.copy(
            camProfile = ctx.camProfile.copy(
                defaults = ctx.camProfile.defaults.copy(
                    outputMode = session.outputMode ?: ctx.camProfile.defaults.outputMode,
                    numberFrames = session.numberFrames,
                ),
            ),
        )

        // Режимы калькулятора: точение и сверление — РАЗНЫЕ источники.
        val isDrilling = if (session.schemeMode) {
            SchemeRegistry.default().getById(session.selectedSchemeId ?: "")
                ?.applicableTo?.contains(com.example.techcalc.cam.core.OperationType.Drilling) == true
        } else {
            StrategyRegistry.default().getById(session.selectedStrategyKey ?: "")
                ?.operationType == com.example.techcalc.cam.core.OperationType.Drilling
        }
        val regimes: Map<String, Double> = if (isDrilling) {
            wizardData.drillingRegimes?.let {
                mapOf(
                    "cuttingSpeed" to it.cuttingSpeed,
                    "feedPerRev" to it.feedPerRev,
                    "holeDiameter" to it.diameter,
                )
            } ?: emptyMap()
        } else {
            mapOf(
                "cuttingSpeed" to wizardData.cutting.speed,
                "feedPerRev" to wizardData.cutting.feed,
                "depthOfCut" to wizardData.cutting.depth,
            )
        }
        val merged = regimes + session.overrides
        // Припуск на торец задан — CAM сам добавляет торцевание в начало УП.
        val autoFace = session.autoFace && faceAllowance > 0.0

        val engine = TechCalcCAM.fromContext(ctx, setupSheet)
        val run = if (session.schemeMode) {
            val schemeId = session.selectedSchemeId
            if (schemeId == null) {
                failWith(session, "Выберите схему съёма")
                return false
            }
            // Гейт применимости (например, G94 без припуска на торец).
            val scheme = SchemeRegistry.default().getById(schemeId)
            if (scheme != null) {
                val applicable = scheme.isApplicable(ctx, merged)
                if (applicable is com.example.techcalc.cam.core.ApplicabilityResult.NotApplicable) {
                    session.gcode = ""
                    session.passes = emptyList()
                    session.simulationPasses = emptyList()
                    session.messages = listOf("Схема не применима: ${applicable.reason}")
                    return false
                }
            }
            // Гейт конфликтов: две несовместимые техники не применяем «как получится».
            val chosenForRun = TechniqueRegistry.default().all()
                .filter { it.id in session.selectedTechniqueIds }
            val conflicts = com.example.techcalc.cam.core.TechniqueGates.conflicts(chosenForRun)
            if (conflicts.isNotEmpty()) {
                failWith(
                    session,
                    "Конфликт техник: " +
                            conflicts.joinToString("; ") { "${it.first} ↔ ${it.second}" } +
                            ". Снимите одну из конфликтующих техник.",
                )
                return false
            }
            engine.runScheme(ctx, schemeId, session.selectedTechniqueIds.toList(), toolAssembly, merged, autoFace)
        } else {
            val key = session.selectedStrategyKey
            if (key == null) {
                failWith(session, "Выберите стратегию")
                return false
            }
            engine.runStrategy(ctx, key, toolAssembly, merged, autoFace)
        }

        session.gcode = NCGenerator(ctx.camProfile, setupSheet).toGCode(run.program)
        session.passes = run.passes
        session.simulationPasses = run.simulationPasses
        session.simLines = run.program.frames.map { it.line }.filter { it.isMotionLine() }

        // Сокращение перемещений: перестраиваем УП по оптимизированным проходам
        // основной операции (торцевание припуска не оптимизируем).
        val extraMessages = mutableListOf<String>()
        if (session.optimizeMoves) {
            val base = run.program.strategy
            val optimized = com.example.techcalc.cam.core.PassOptimizer.optimize(base.passes)
            if (optimized.size != base.passes.size) {
                val core = base.copy(passes = optimized)
                val newProgram = NCGenerator(ctx.camProfile, setupSheet).generate(core, toolAssembly)
                session.gcode = NCGenerator(ctx.camProfile, setupSheet).toGCode(newProgram)
                val saved = base.passes.size - optimized.size
                extraMessages += "Сокращение: убрано $saved перемещений (${base.passes.size} → ${optimized.size})"
            }
        }
        val time = CycleTimeEstimator.estimate(run.passes, ctx.camProfile)
        val chosenTechs = if (session.schemeMode) {
            TechniqueRegistry.default().all().filter { it.id in session.selectedTechniqueIds }
        } else {
            // В режиме стратегий техники НЕ применяются — не выдаём их за применённые.
            emptyList()
        }
        // Причины, по которым выбранные техники не применились в этом контексте.
        val blockedTechs = if (session.schemeMode) {
            com.example.techcalc.cam.core.TechniqueGates.blocked(chosenTechs, ctx)
        } else {
            emptyList()
        }
        val fold = CycleFolder.fold(run.passes, chosenTechs, listOf("G71", "G75", "G83"))
        session.messages = buildList {
            if (run.autoFacingApplied) {
                add(String.format(java.util.Locale.US, "Автоторцевание: снят припуск %.2f мм (G94)", faceAllowance))
            }
            val edgeGeo = toolAssembly.insert.edgeGeometry(toolAssembly.edgeNumber)
            add("Инструмент: ${toolAssembly.holder.description} + ${toolAssembly.insert.isoCode}")
            add("Кромка: ${edgeGeo.note}")
            addAll(run.validation.issues.map { "${it.severity}: ${it.message}" })
            add(String.format(java.util.Locale.US, "Время цикла: %.1f с", time.totalSeconds))
            add("Кадров: ${run.program.frames.size}")
            add("Форма: ${fold.cycle ?: "простые перемещения"} (${fold.level}) — ${fold.reason}")
            if (fold.blockedBy.isNotEmpty()) add("Блокируют: ${fold.blockedBy.joinToString()}")
            for ((id, reason) in blockedTechs) {
                add("Техника $id не применена: $reason")
            }
            if (run.validation.issues.isEmpty()) add("Проверки: замечаний нет")
            addAll(extraMessages)
        }
        true
    } catch (e: Exception) {
        session.gcode = ""
        session.passes = emptyList()
        session.simulationPasses = emptyList()
        session.messages = listOf("Ошибка генерации: ${e.message}")
        false
    }
}

/** Очистить результат и показать причину отказа генерации. */
private fun failWith(session: CamSession, message: String) {
    session.gcode = ""
    session.passes = emptyList()
    session.simulationPasses = emptyList()
    session.simLines = emptyList()
    session.messages = listOf(message)
}

/** Кадр G-кода описывает движение инструмента (для показа в симуляции). */
fun String.isMotionLine(): Boolean {
    val s = trim()
    if (s.startsWith("(") || s.startsWith("%") || s.startsWith("<")) return false
    return s.contains("G00") || s.contains("G01") || s.contains("G02") || s.contains("G03") ||
            s.contains("G04") || s.contains("G32") ||
            Regex("G7[456]").containsMatchIn(s) || Regex("G8[0-9]").containsMatchIn(s)
}
