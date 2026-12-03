package com.example.techcalc.cam.nc

import com.example.techcalc.cam.core.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Транслитерация кириллицы в ASCII (латиница) для G-кода.
 * Файл пишется US_ASCII -- кириллица превращается в "???".
 * Эта функция заменяет все байты > 0x7E на "_" и транслитерирует базовую кириллицу.
 */
fun asciiSanitize(input: String): String {
    // Unicode-коды кириллических символов -> ASCII-замена
    fun String.toAsciiChar(): String = when (this.codePointAt(0)) {
        0x0410 -> "A"     // А
        0x0411 -> "B"     // Б
        0x0412 -> "V"     // В
        0x0413 -> "G"     // Г
        0x0414 -> "D"     // Д
        0x0415 -> "E"     // Е
        0x0401 -> "YO"    // Ё
        0x0416 -> "ZH"    // Ж
        0x0417 -> "Z"     // З
        0x0418 -> "I"     // И
        0x0419 -> "Y"     // Й
        0x041A -> "K"     // К
        0x041B -> "L"     // Л
        0x041C -> "M"     // М
        0x041D -> "N"     // Н
        0x041E -> "O"     // О
        0x041F -> "P"     // П
        0x0420 -> "R"     // Р
        0x0421 -> "S"     // С
        0x0422 -> "T"     // Т
        0x0423 -> "U"     // У
        0x0424 -> "F"     // Ф
        0x0425 -> "KH"    // Х
        0x0426 -> "TS"    // Ц
        0x0427 -> "CH"    // Ч
        0x0428 -> "SH"    // Ш
        0x0429 -> "SHCH"  // Щ
        0x042A -> "\""    // Ъ
        0x042B -> "Y"     // Ы
        0x042C -> "\""    // Ь
        0x042D -> "E"     // Э
        0x042E -> "YU"    // Ю
        0x042F -> "YA"    // Я
        0x0430 -> "a"     // а
        0x0431 -> "b"     // б
        0x0432 -> "v"     // в
        0x0433 -> "g"     // г
        0x0434 -> "d"     // д
        0x0435 -> "e"     // е
        0x0451 -> "yo"    // ё
        0x0436 -> "zh"    // ж
        0x0437 -> "z"     // з
        0x0438 -> "i"     // и
        0x0439 -> "y"     // й
        0x043A -> "k"     // к
        0x043B -> "l"     // л
        0x043C -> "m"     // м
        0x043D -> "n"     // н
        0x043E -> "o"     // о
        0x043F -> "p"     // п
        0x0440 -> "r"     // р
        0x0441 -> "s"     // с
        0x0442 -> "t"     // т
        0x0443 -> "u"     // у
        0x0444 -> "f"     // ф
        0x0445 -> "kh"    // х
        0x0446 -> "ts"    // ц
        0x0447 -> "ch"    // ч
        0x0448 -> "sh"    // ш
        0x0449 -> "shch"  // щ
        0x044A -> "\""    // ъ
        0x044B -> "y"     // ы
        0x044C -> "\""    // ь
        0x044D -> "e"     // э
        0x044E -> "yu"    // ю
        0x044F -> "ya"    // я
        else -> "_"
    }
    val sb = StringBuilder(input.length + 10)
    for (ch in input) {
        when {
            ch.code in 0x20..0x7E -> sb.append(ch)  // dopustimiy ASCII
            else -> sb.append(ch.toString().toAsciiChar())
        }
    }
    return sb.toString()
}

/** Санитайзер комментария для G-кода: только ASCII + скобки. */
fun sanitizeComment(text: String): String {
    return asciiSanitize(text)
}

/**
 * Постпроцессор Fanuc: нейтральные Pass → G-код.
 *
 * Реализован ТОЛЬКО под Fanuc (0i-TF/31i). Другие стойки пока не пишем.
 * Числа всегда с точкой (Locale.US), запятые недопустимы.
 *
 * Ключевые правила:
 *   • Pass.point.x — РАДИУС; вывод X — по системе станка (xProgramming).
 *   • Дуги — через I/K (смещение центра от начала дуги, в радиусах).
 *   • Подача модальная: F выводится только при изменении.
 *   • G71 тип I (монотонный) / тип II (немонотонный, W0).
 *   • G72 — торцевое; G76 — резьба (P/Q в микронах, Fanuc); G75/G74.
 *   • Коррекция радиуса rε: G41/G42 с подводом, G40 с отводом.
 *   • G04 — выдержка в секундах (G04 X…).
 */
class NCGenerator(
    private val profile: MachineProfile,
    private val setupSheet: SetupSheet,
) : NcSink {
    private val frames = mutableListOf<NCFrame>()
    private var blockNo = 10
    private var lastFeed: Double? = null

    // Текущая позиция инструмента (РАДИУС по X), переживает вызовы emitExpanded.
    override var curX: Double = 0.0
    override var curZ: Double = 0.0
    private var compCancelled = false
    /**
     * Коррекция rε на стойке.
     *
     * Координаты профильных проходов — это КОНТУР детали, не центр резца.
     * G41/G42 применяет радиус из offset'а, привязанного к T (T0101 → offset 1).
     * Отдельный D-адрес в токарной Fanuc не выводится — функция D живёт в T.
     */
    private val controllerCompensation = setupSheet.useToolCompensation
    /** Радиус пластины для подхода при включении G41/G42 (мм). */
    private var insertRadius: Double = 0.8
    private var curC: Double = 0.0
    private var curY: Double = 0.0
    private var polarActive = false
    private var millingFeedMode: FeedMode? = null

    private fun reset() {
        frames.clear()
        blockNo = 10
        lastFeed = null
        curX = 0.0
        curZ = 0.0
        compCancelled = false
        curC = 0.0
        curY = 0.0
        polarActive = false
        millingFeedMode = null
    }

    fun generate(strategy: Strategy, tool: ToolAssembly): NCProgram {
        reset()
        insertRadius = tool.insert.cornerRadius.coerceAtLeast(0.2)

        emitHeader(tool, strategy)
        emitSafety()
        emitToolAndSpindle(strategy, tool)

        emitFaceSection(strategy)

        emitBody(strategy, resolveMode(strategy))

        emitFinish()
        return NCProgram(
            programNumber = setupSheet.programNumber,
            frames = frames.toList(),
            setupSheet = setupSheet,
            tool = tool,
            strategy = strategy,
        )
    }

    /**
     * Сгенерировать ОДНУ программу из нескольких операций:
     * общий заголовок, между операциями — безопасный отвод и смена инструмента,
     * в конце — один `M30`. Тело каждой операции сворачивается по её режиму.
     */
    fun generateMerged(operations: List<Pair<Strategy, ToolAssembly>>): NCProgram {
        require(operations.isNotEmpty()) { "operations must not be empty" }
        reset()
        insertRadius = operations.first().second.insert.cornerRadius.coerceAtLeast(0.2)
        val mergedStrategy = operations.first().first.copy(
            key = "merged",
            passes = operations.flatMap { it.first.passes },
        )

        emitHeader(operations.first().second, mergedStrategy)
        emitSafety()
        operations.forEachIndexed { index, (strategy, tool) ->
            if (index > 0) {
                // Безопасный отвод и останов перед сменой инструмента.
                nLine("G00 Z${fmt(approachZ())}")
                nLine("G00 X${fmt(approachDia())}")
                nLine(profile.codeFor(MCodeGroup.CoolantOff) ?: "M09")
                nLine(profile.codeFor(MCodeGroup.SpindleOff) ?: "M05")
                nLine(profile.capabilities.cancelCompensation)
            }
            emitToolAndSpindle(strategy, tool)
            emitFaceSection(strategy)
            emitBody(strategy, resolveMode(strategy))
        }
        emitFinish()
        return NCProgram(
            programNumber = setupSheet.programNumber,
            frames = frames.toList(),
            setupSheet = setupSheet,
            tool = operations.first().second,
            strategy = mergedStrategy,
        )
    }

    /**
     * Тело программы. Expanded — всё подряд; Cycles — сворачиваются ТОЛЬКО
     * проходы с [Pass.cycleSpec]; вспомогательные эмитятся как в expanded.
     */
    private fun emitBody(strategy: Strategy, mode: OutputMode) {
        val passes = strategy.passes
        if (mode == OutputMode.Series90 || mode == OutputMode.Series92) {
            // Проходы нативного цикла (торцевание G94) выводим отдельно,
            // иначе они попадут в серию G90/G92 как обычные линейные резы.
            emitCycleSpecRuns(passes, strategy.machining)
            val ok = if (mode == OutputMode.Series90) emitSeriesG90(strategy) else emitSeriesG92(strategy)
            if (!ok) emitExpanded(passes.filter { it.cycleSpec == null })
            return
        }
        if (mode == OutputMode.Expanded) {
            emitExpanded(passes)
            return
        }
        // Cycles: нет cycleSpec-проходов → старый путь (G71/G75/G76…).
        if (passes.none { it.cycleSpec != null }) {
            if (!emitCycles(strategy)) {
                syncPositionFrom(passes)
                emitExpanded(passes)
            } else {
                emitRestPasses(strategy)
            }
            return
        }
        // Есть циклы — сворачиваем их, вспомогательные эмитим по одному.
        var i = 0
        while (i < passes.size) {
            val p = passes[i]
            if (p.cycleSpec is CycleSpec.FaceG94) {
                var j = i
                while (j < passes.size && passes[j].cycleSpec is CycleSpec.FaceG94) j++
                emitFaceCycleRun(passes.subList(i, j), strategy.machining)
                i = j
            } else {
                emitExpanded(listOf(p))
                i++
            }
        }
    }

    /** Вывести все подряд идущие раны нативного цикла (G94) из списка проходов. */
    private fun emitCycleSpecRuns(passes: List<Pass>, m: MachiningParams?) {
        var i = 0
        while (i < passes.size) {
            val p = passes[i]
            if (p.cycleSpec is CycleSpec.FaceG94) {
                var j = i
                while (j < passes.size && passes[j].cycleSpec is CycleSpec.FaceG94) j++
                emitFaceCycleRun(passes.subList(i, j), m)
                i = j
            } else {
                i++
            }
        }
    }

    /** Синхронизировать текущую позицию с первой точкой проходов (перед fallback-emit). */
    private fun syncPositionFrom(passes: List<Pass>) {
        val first = passes.firstOrNull() ?: return
        curX = first.point.x
        curZ = first.point.z
    }

    /**
     * Авто-торцевание припуска — отдельная секция ПЕРЕД основной программой.
     *
     * Печатается только режущий G94-ран и его подъезд/отвод; основная
     * операция далее идёт штатным путём и сохраняет свой нативный цикл.
     */
    private fun emitFaceSection(strategy: Strategy) {
        val face = strategy.facePasses
        if (face.isEmpty()) return
        var i = 0
        while (i < face.size) {
            val p = face[i]
            if (p.cycleSpec is CycleSpec.FaceG94) {
                var j = i
                while (j < face.size && face[j].cycleSpec is CycleSpec.FaceG94) j++
                emitFaceCycleRun(face.subList(i, j), strategy.faceMachining)
                i = j
            } else {
                emitExpanded(listOf(p))
                i++
            }
        }
    }

    /** G94: G40 + блоки цикла. Подъезд/отвод/шпиндель/СОЖ — из вспомогательных проходов. */
    private fun emitFaceCycleRun(run: List<Pass>, m: MachiningParams?) {
        // Кадры без подачи — служебные; они не должны «убивать» весь цикл.
        val cuts = run.filter { it.feed != null }
        if (cuts.isEmpty()) return
        nLine(profile.capabilities.cancelCompensation)
        val r = m?.taperR?.takeIf { abs(it) > 1e-9 }
        val rPart = if (r != null) " R${fmt(r)}" else ""
        for (p in cuts) {
            nLine("G94 X${fmt(xOut(p.point.x))} Z${fmt(p.point.z)}$rPart F${fmt(p.feed!!)}")
        }
        // Отмена модального цикла перед основной программой.
        nLine(profile.capabilities.cancelCycles)
    }

    // ───────────────────────────── header / setup ─────────────────────────────

    private fun emitHeader(tool: ToolAssembly, strategy: Strategy) {
        // Файл УП для Fanuc: начинается и заканчивается знаком "%".
        frames.add(NCFrame(0, "%"))
        // Имя программы — в угловых скобках: <O0001>. В круглых — только комментарии.
        frames.add(
            NCFrame(0, "<O${String.format(Locale.US, "%04d", setupSheet.programNumber)}>")
        )
        frames.add(NCFrame(0, "(${sanitizeComment(setupSheet.partName)})"))
        // Блоки фигуры MG-i — СРАЗУ после имени программы (требование стойки).
        emitManualGuideShape()
        frames.add(NCFrame(0, "(TECHCALC CAM  REV.${setupSheet.revision}  ${setupSheet.date})"))
        frames.add(NCFrame(0, "(STANOK: ${profile.controller})"))
        frames.add(NCFrame(0, "(OPER: ${sanitizeComment(strategy.name)})"))
        frames.add(NCFrame(0, "(INSTR: ${tool.holder.description} / ${tool.insert.isoCode})"))
        frames.add(
            NCFrame(
                0,
                "(ZAGOTOVKA: D${fmt(setupSheet.stock.diameter)} x ${fmt(setupSheet.stock.length)} ${sanitizeComment(setupSheet.stock.material)})"
            )
        )
        // Карта наладки: список инструментов (если ведётся).
        if (setupSheet.tools.size > 1) {
            frames.add(NCFrame(0, "(--- KARTA NALADKI ---)"))
            setupSheet.tools.forEach { t ->
                frames.add(
                    NCFrame(
                        0,
                        "(T${String.format(Locale.US, "%02d%02d", t.turretPosition, t.offsetNo)}: ${t.label})"
                    )
                )
            }
        }
    }

    /**
     * Блоки Manual Guide i для описания заготовки (исходный материал).
     * G1900 — всегда (сплошной цилиндр: D, L, K).
     * G1901 — только если заготовка полая (труба: D, E, L, K).
     * W — припуск на заднем торце, только для станков с субшпинделем.
     */
    private fun emitManualGuideShape() {
        if (!profile.capabilities.manualGuideI) return
        val stockD = setupSheet.stock.diameter
        val stockL = setupSheet.stock.length
        val kOff = setupSheet.stock.kOffset
        val wOff = setupSheet.stock.width.takeIf { it > 0.0 } ?: 0.0
        // G1900 — сплошная цилиндрическая заготовка (D, L, K, W?)
        frames.add(NCFrame(0, com.example.techcalc.cam.mgi.MgShapeEmitter.stock(stockD, stockL, kOff, wOff)))
        // G1901 — полая цилиндрическая заготовка (D, E, L, K), только если innerDiameter > 0
        setupSheet.stock.innerDiameter?.takeIf { it > 0.0 }?.let { innerD ->
            frames.add(NCFrame(0, com.example.techcalc.cam.mgi.MgShapeEmitter.hollowStock(stockD, stockL, innerD, kOff)))
        }
    }

    private fun emitSafety() {
        val caps = profile.capabilities
        nLine("${caps.millimeters} ${caps.cancelCompensation} ${caps.absoluteMode} ${caps.feedPerRev}")
        // Рабочая система координат из карты наладки (G54..G59).
        val workOffset = setupSheet.reference.workOffset.trim()
        if (workOffset.isNotEmpty()) nLine(workOffset)
    }

    private fun emitToolAndSpindle(strategy: Strategy, tool: ToolAssembly) {
        val offset = tool.geometryOffset ?: tool.turretPosition
        nLine(String.format(Locale.US, "T%02d%02d (%s)", tool.turretPosition, offset, sanitizeComment(tool.holder.description)))
        if (profile.capabilities.maxRPM > 0) {
            nLine("G50 S${profile.capabilities.maxRPM}")
        }

        // M-коды из профиля по группе (fallback — стандартный Fanuc).
        val spindleOn = profile.codeFor(MCodeGroup.SpindleForward) ?: "M03"
        val coolantOn = profile.codeFor(MCodeGroup.CoolantFlood) ?: "M08"

        // Шпиндель: для токарно-фрезерных операций главный шпиндель не включаем.
        val isMilling = when (strategy.operationType) {
            OperationType.AxialDrillingC,
            OperationType.RadialDrillingC,
            OperationType.FaceMillingC,
            OperationType.SlotMillingC,
            OperationType.FlatMillingC -> true

            else -> false
        }
        if (isMilling) {
            if (!profile.capabilities.cAxisMCodesVerified) {
                nLine("(WARNING: C-axis M-codes not verified against 0i-TF Plus manual)")
            }
            nLine(profile.codeFor(MCodeGroup.SpindleOff) ?: "M05")
        } else {
            val spindle = strategy.passes.firstNotNullOfOrNull { it.spindle }
            when {
                spindle != null && spindle.mode == SpindleMode.CSS ->
                    nLine("${profile.capabilities.constantSurfaceSpeed} S${fmt(spindle.speed)} $spindleOn")
                spindle != null ->
                    nLine("${profile.capabilities.constantRPM} S${fmt(spindle.speed)} $spindleOn")
                strategy.machining != null ->
                    nLine("${profile.capabilities.constantSurfaceSpeed} S${fmt(strategy.machining.cuttingSpeed)} $spindleOn")
                else -> nLine("${profile.capabilities.constantRPM} S800 $spindleOn")
            }
        }
        nLine(coolantOn)
    }

    private fun approachDia(): Double =
        (setupSheet.stock.diameter.takeIf { it > 0.0 } ?: 100.0) + 4.0

    private fun approachZ(): Double =
        (setupSheet.stock.length.takeIf { it > 0.0 } ?: 100.0) + 2.0

    private fun emitApproach() {
        nLine("G00 X${fmt(approachDia())} Z${fmt(approachZ())}")
    }

    private fun emitFinish() {
        // Одноосевые отводы: сначала Z, затем X (не скрести торец).
        cancelPolar()
        nLine("G00 Z${fmt(approachZ())}")
        nLine("G00 X${fmt(approachDia())}")
        nLine(profile.codeFor(MCodeGroup.CoolantOff) ?: "M09")
        nLine(profile.codeFor(MCodeGroup.SpindleOff) ?: "M05")
        nLine(profile.capabilities.cancelCompensation)
        nLine("G28 U0 W0")
        nLine(profile.codeFor(MCodeGroup.ProgramEnd) ?: "M30")
        // Конец файла программы.
        frames.add(NCFrame(0, "%"))
    }

    // ───────────────────────────── mode ─────────────────────────────

    private fun resolveMode(strategy: Strategy): OutputMode {
        val d = profile.defaults.outputMode
        if (d == OutputMode.Expanded) return OutputMode.Expanded
        if (d == OutputMode.Cycles) return OutputMode.Cycles
        if (d == OutputMode.Series90) return OutputMode.Series90
        if (d == OutputMode.Series92) return OutputMode.Series92
        return when (strategy.operationType) {
            OperationType.Threading,
            OperationType.Grooving,
            OperationType.Parting,
            OperationType.Drilling,
            OperationType.Facing -> OutputMode.Cycles

            else -> {
                val hasSpecial = strategy.passes.any {
                    it.type is PassType.EntryRamp ||
                            it.type is PassType.ExitRamp ||
                            it.dwellRevs != null ||
                            it.taper != null
                }
                if (hasSpecial) OutputMode.Expanded else OutputMode.Cycles
            }
        }
    }

    /** Rest-дорезы: дополнительные продольные проходы после нативного цикла. */
    private fun emitRestPasses(strategy: Strategy) {
        val rest = strategy.passes.filter { it.segmentReason == "rest" }
        if (rest.isEmpty()) return
        for (p in rest) {
            nLine("G01 X${fmt(xTurn(p.point.x, p.point.z))} Z${fmt(p.point.z)}${feedPart(p.feed)}")
            curX = p.point.x
            curZ = p.point.z
        }
    }
    // ───────────────────────────── expanded ─────────────────────────────

    private fun emitExpanded(passes: List<Pass>) {
        val compOn = controllerCompensation
        val compG = setupSheet.compensationSide.gCode
        val profileIdx = passes.indices.filter { passes[it].isProfile }
        val firstProfile = profileIdx.firstOrNull()
        val lastProfile = profileIdx.lastOrNull()
        var compApplied = false
        var lastProfileZ = 0.0

        var index = 0
        for (p in passes) {
            val isFirstProfile = compOn && index == firstProfile && !compApplied
            if (isFirstProfile) {
                compApplied = true
                // Включение G41/G42 — ТОЛЬКО на G01 и с ходом ≥ rε
                // (на G00 стойка выдаёт alarm / смещает непредсказуемо).
                val lead = insertRadius.coerceAtLeast(0.2)
                nLine("G01 $compG X${fmt(xOut(curX))} Z${fmt(curZ + lead)}${feedPart(p.feed)}")
                curZ += lead
            }
            if (index == lastProfile) lastProfileZ = p.point.z
            // После lead-in коррекция уже активна — на профильных кадрах её не повторяем.
            val compPart = ""

            when (p.type) {
                is PassType.Rapid -> {
                    if (p.cAngleDeg != null) {
                        emitCRapid(p)
                    } else {
                        nLine("G00 ${axisPart(p)}")
                        applyAxis(p)
                    }
                }

                is PassType.Arc -> {
                    val a = p.arc
                    val sx = a?.startX ?: curX
                    val sz = a?.startZ ?: curZ
                    val i = a?.let { it.centerX - sx } ?: 0.0
                    val k = a?.let { it.centerZ - sz } ?: 0.0
                    val g = if (a?.clockwise == true) "G02" else "G03"
                    nLine("$g $compPart" + "X${fmt(xOut(p.point.x))} Z${fmt(p.point.z)} I${fmt(i)} K${fmt(k)}${feedPart(p.feed)}")
                    curX = p.point.x
                    curZ = p.point.z
                }

                is PassType.Linear,
                is PassType.Plunge,
                is PassType.Retract,
                is PassType.EntryRamp,
                is PassType.ExitRamp -> {
                    // Токарно-фрезерный ход по C — отдельный эмиттер.
                    if (p.cAngleDeg != null) {
                        emitCMove(p, p.feed)
                        index++
                        continue
                    }

                    // Нативный цикл (G94) — разложить прямоугольником, не диагональю.
                    if (p.cycleSpec is CycleSpec.FaceG94) {
                        if (!compCancelled) { nLine(profile.capabilities.cancelCompensation); compCancelled = true }
                        val feed = p.feed ?: return
                        val moves = CycleExpander.expandFaceG94(curX, curZ, p.point.x, p.point.z, feed)
                        var px = curX
                        var pz = curZ
                        for (mv in moves) {
                            val dx = kotlin.math.abs(mv.x - px) > 1e-9
                            val dz = kotlin.math.abs(mv.z - pz) > 1e-9
                            val g = if (mv.rapid) "G00" else "G01"
                            val parts = buildList {
                                if (dx) add("X${fmt(xOut(mv.x))}")
                                if (dz) add("Z${fmt(mv.z)}")
                            }
                            val fPart = if (mv.rapid) "" else " F${fmt(mv.feed ?: feed)}"
                            if (parts.isNotEmpty()) nLine("$g ${parts.joinToString(" ")}$fPart")
                            px = mv.x
                            pz = mv.z
                        }
                        index++
                        continue
                    }

                    val feed = when (p.type) {
                        is PassType.EntryRamp -> p.feed?.let { it * 0.25 }
                        is PassType.ExitRamp -> p.feed?.let { it * 0.3 }
                        else -> p.feed
                    }

                    // Модуляции: LFV (подача) и SSV (обороты).
                    if (p.axis == AxisMask.BOTH && emitModulated(p, curX, curZ, feed)) {
                        curX = p.point.x
                        curZ = p.point.z
                        index++
                        continue
                    }

                    nLine("G01 $compPart${axisPart(p, if (isLongitudinalCut(p, curX, curZ)) p.point.z else Double.NaN)}${cornerPart(p)}${feedPart(feed)}")
                    applyAxis(p)

                    // Техника RETRACT: отвод с высотой/углом + безопасный возврат.
                    p.retract?.let { spec ->
                        val a = Math.toRadians(spec.angleDeg)
                        val dr = spec.height * kotlin.math.cos(a)
                        val dz = spec.height * kotlin.math.sin(a)
                        if (spec.feedMode == RetractFeedMode.Feed) {
                            nLine("G01 X${fmt(xOut(p.point.x + dr))} Z${fmt(p.point.z + dz)} F${fmt((feed ?: 0.2) * spec.feedFactor)}")
                        } else {
                            nLine("G00 X${fmt(xOut(p.point.x + dr))} Z${fmt(p.point.z + dz)}")
                        }
                        val clr = p.returnClearance ?: 0.2
                        nLine("G00 X${fmt(xOut(p.point.x))} Z${fmt(p.point.z + clr)}")
                        nLine("G01 X${fmt(xOut(p.point.x))} Z${fmt(p.point.z)}${feedPart(feed)}")
                    }
                }

                is PassType.Dwell -> {
                    val revs = p.dwellRevs ?: 1.0
                    // Скорость берём локальную; CSS задаёт м/мин, а не об/мин.
                    val spindle = p.spindle
                        ?: passes.firstOrNull { it.spindle?.mode == SpindleMode.RPM }?.spindle
                    val rpm = spindle
                        ?.takeIf { it.mode == SpindleMode.RPM && it.speed > 0.0 }
                        ?.speed
                    if (rpm != null) {
                        nLine("G04 X${fmt(revs * 60.0 / rpm)}")
                    } else {
                        nLine("(G04 skipped: no RPM for dwell)")
                    }
                }

                is PassType.ThreadSync -> nLine("G32 Z${fmt(p.point.z)}${feedPart(p.feed)}")
                // Шпиндель и СОЖ — в шапке/эпилоге (emitToolAndSpindle/emitFinish),
                // чтобы не дублировать M03/M08/M05/M09 в обоих режимах.
                is PassType.CoolantOn -> Unit
                is PassType.CoolantOff -> Unit
                is PassType.SpindleOn -> Unit
                is PassType.SpindleOff -> Unit
                is PassType.SpindleOrient -> nLine(profile.codeFor(MCodeGroup.SpindleOrient) ?: "M19")
                is PassType.CAxisConnect -> nLine(profile.codeFor(MCodeGroup.CAxisConnect1) ?: "M44")
                is PassType.CAxisDisconnect -> {
                    cancelPolar()
                    nLine(profile.codeFor(MCodeGroup.CAxisDisconnect) ?: "M46")
                }
                is PassType.LiveToolOn -> {
                    val code = profile.codeFor(MCodeGroup.LiveToolForward) ?: "M13"
                    val sPart = p.spindle?.let { " S${fmt(it.speed)}" } ?: ""
                    nLine("$code$sPart")
                }
                is PassType.LiveToolOff -> {
                    cancelPolar()
                    nLine(profile.codeFor(MCodeGroup.LiveToolOff) ?: "M15")
                }
                is PassType.ToolChange -> nLine(profile.codeFor(MCodeGroup.OptionalStop) ?: "M01")
                is PassType.SafeRetract -> nLine("G28 U0 W0")
            }
            index++
        }

        if (compApplied) {
            nLine("G01 ${profile.capabilities.cancelCompensation} X${fmt(approachDia())} Z${fmt(lastProfileZ)}")
        }
    }

    /** Строка координат по маске осей (для одноосевых подъезда/отвода). */
    private fun axisPart(p: Pass, taperZ: Double = Double.NaN): String {
        val xRadius = if (taperZ.isFinite()) xTurn(p.point.x, taperZ) else xOut(p.point.x)
        val xPart = if (p.axis != AxisMask.Z_ONLY) "X${fmt(xRadius)}" else ""
        val zPart = if (p.axis != AxisMask.X_ONLY) "Z${fmt(p.point.z)}" else ""
        return listOf(xPart, zPart).filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** Обновить текущую позицию по авторитетным осям маски. */
    private fun applyAxis(p: Pass) {
        if (p.axis != AxisMask.Z_ONLY) curX = p.point.x
        if (p.axis != AxisMask.X_ONLY) curZ = p.point.z
    }

    /**
     * X с компенсацией конусности станка (только продольное точение).
     *
     * Формула: X_actual = X_nominal + TaperR·(Z − Z_ref), в радиусах,
     * до перевода в диаметр (`xOut`). Ограничение — `maxCorrection`
     * (предохранитель от аварийных сдвигов).
     */
    private fun xTurn(radius: Double, z: Double): Double {
        val t = profile.errorModel.taper
        if (!t.enabled || abs(t.drPerMm) < 1e-12) return xOut(radius)
        val dr = (t.drPerMm * (z - t.zRef)).coerceIn(-t.maxCorrection, t.maxCorrection)
        return xOut(radius - dr)
    }

    /**
     * Продольный ли режущий проход (для конусности): только G01 вдоль Z
     * без C-оси/циклов. Резьба (ThreadSync), канавки (Plunge), торцовка
     * (ΔX > ΔZ), дуги и подходы сюда не попадают.
     */
    private fun isLongitudinalCut(p: Pass, xFrom: Double, zFrom: Double): Boolean =
        p.type === PassType.Linear &&
                p.cAngleDeg == null &&
                p.cycleSpec == null &&
                p.axis == AxisMask.BOTH &&
                abs(p.point.z - zFrom) >= 0.5 &&
                abs(p.point.z - zFrom) > abs(p.point.x - xFrom)

    /** X профильного блока: конусность — только для продольного Linear. */
    private fun profileX(p: Pass, prevX: Double, prevZ: Double): Double =
        if (isLongitudinalCut(p, prevX, prevZ)) xTurn(p.point.x, p.point.z)
        else xOut(p.point.x)

    // ───────────────────────────── cycles ─────────────────────────────

    private fun emitCycles(strategy: Strategy): Boolean {
        // Явный выбор цикла (панель/схема) имеет приоритет.
        when (strategy.cycleHint) {
            "G73" -> return emitG73(strategy)
            "G81", "G82", "G83", "G84", "G85", "G86", "G87", "G88", "G89" ->
                return emitCannedDrill(strategy, strategy.cycleHint!!)
            "G90" -> return emitG90(strategy)
            "G94" -> return emitG94(strategy)
            "G72" -> return emitG72(strategy)
            // G74 — торцевая канавка; сверление отверстий на торце — G83.
            "G74", "G74_FACE" -> return emitG74FaceGroove(strategy)
            "G75" -> return emitG75(strategy)
            "G76" -> return emitThreading(strategy)
            null, "G71" -> Unit
            else -> Unit
        }
        return when (strategy.operationType) {
            OperationType.ExternalTurning, OperationType.InternalTurning -> emitG71(strategy)
            OperationType.Facing -> emitG72(strategy)
            OperationType.Threading -> emitThreading(strategy)
            OperationType.Grooving, OperationType.Parting -> emitG75(strategy)
            OperationType.Drilling -> emitCannedDrill(strategy, "G83")
            // Токарно-фрезерные операции всегда выводятся простыми перемещениями.
            OperationType.AxialDrillingC,
            OperationType.RadialDrillingC,
            OperationType.FaceMillingC,
            OperationType.SlotMillingC,
            OperationType.FlatMillingC -> false
        }
    }

    /** G73 — копирование контура (поковка/отливка), N повторов эквидистанты. */
    private fun emitG73(strategy: Strategy): Boolean {
        val contour = profilePasses(strategy)
        if (contour.size < 2) return false
        val m = strategy.machining
        val u = m?.roughingDepth ?: 1.0
        val w = m?.finishAllowance ?: 1.0
        val d = (m?.retract ?: 1.0).coerceAtLeast(1.0)
        val feed = m?.feedPerRev ?: contour.firstNotNullOfOrNull { it.feed } ?: 0.2

        val blocks = mutableListOf<String>()
        blocks.add("G00 X${fmt(xOut(contour.first().point.x))} Z${fmt(contour.first().point.z)}")
        var prevX = contour.first().point.x
        var prevZ = contour.first().point.z
        for (p in contour) {
            when (p.type) {
                is PassType.Arc -> {
                    val a = p.arc
                    val sx = a?.startX ?: prevX
                    val sz = a?.startZ ?: prevZ
                    val i = a?.let { it.centerX - sx } ?: 0.0
                    val k = a?.let { it.centerZ - sz } ?: 0.0
                    val g = if (a?.clockwise == true) "G02" else "G03"
                    blocks.add("$g X${fmt(xOut(p.point.x))} Z${fmt(p.point.z)} I${fmt(i)} K${fmt(k)}")
                }

                else -> blocks.add("G01 X${fmt(profileX(p, prevX, prevZ))} Z${fmt(p.point.z)}${cornerPart(p)}")
            }
            prevX = p.point.x
            prevZ = p.point.z
        }

        nLine("G73 U${fmt(u)} W${fmt(w)} R${fmt(d)}")
        val pNum = blockNo + 10
        val qNum = pNum + (blocks.size - 1) * 10
        nLine("G73 P${pNum} Q${qNum} U${fmt(w)} W0.0 F${fmt(feed)}")
        blocks.forEachIndexed { i, line ->
            val no = pNum + i * 10
            frames.add(NCFrame(no, "N$no $line"))
        }
        // Продолжаем нумерацию после профиля P/Q, чтобы кадры шли по возрастанию.
        blockNo = maxOf(blockNo, qNum + 10)
        nLine("G70 P${pNum} Q${qNum}")
        return true
    }

    /** G90 — продольный цикл точения (с конусностью R). */
    private fun emitG90(strategy: Strategy): Boolean {
        val cuts = strategy.passes
            .filter { it.type is PassType.Linear && !it.isProfile && it.feed != null }
            .ifEmpty { strategy.passes.filter { it.type is PassType.Linear && it.feed != null } }
        if (cuts.isEmpty()) return false
        val m = strategy.machining
        val taperR = m?.taperR

        nLine("G00 X${fmt(approachDia())} Z${fmt(cuts.first().point.z)}")
        for (p in cuts) {
            val r = taperR ?: p.taper?.radiusDelta
            val rPart = if (r != null) " R${fmt(r)}" else ""
            nLine("G90 X${fmt(xTurn(p.point.x, p.point.z))} Z${fmt(p.point.z)}$rPart F${fmt(p.feed ?: m?.feedPerRev ?: 0.2)}")
        }
        nLine("G00 X${fmt(approachDia())} Z${fmt(approachZ())}")
        return true
    }

    /** G94 — торцевой цикл точения (с конусностью R). */
    private fun emitG94(strategy: Strategy): Boolean {
        val cuts = strategy.passes
            .filter { it.type is PassType.Linear && it.feed != null && it.cycleSpec == null }
        if (cuts.isEmpty()) return false
        val m = strategy.machining
        val faceZ = cuts.first().point.z

        nLine("G00 X${fmt(approachDia())} Z${fmt(faceZ + 2.0)}")
        for (p in cuts) {
            val r = m?.taperR ?: p.taper?.radiusDelta
            val rPart = if (r != null) " R${fmt(r)}" else ""
            nLine("G94 X${fmt(xOut(p.point.x))} Z${fmt(p.point.z)}$rPart F${fmt(p.feed ?: m?.feedPerRev ?: 0.15)}")
        }
        nLine(profile.capabilities.cancelCycles)
        nLine("G00 X${fmt(approachDia())} Z${fmt(approachZ())}")
        return true
    }

    /**
     * Сверлильная/резьбовая группа Fanuc (G81…G89) по осевым проходам.
     * В конце обязательно G80 (отмена цикла).
     */
    private fun emitCannedDrill(strategy: Strategy, code: String): Boolean {
        val plunges = strategy.passes.filter { it.type is PassType.Plunge }
        if (plunges.isEmpty()) return false
        val m = strategy.machining
        val feed = m?.feedPerRev ?: plunges.firstNotNullOfOrNull { it.feed } ?: 0.15
        val r = m?.rPlane ?: 2.0
        val qMicrons = ((m?.roughingDepth ?: 5.0) * 1000.0).toInt().coerceAtLeast(1)
        val pMs = m?.dwellSec?.let { (it * 1000.0).toInt() }

        for (p in plunges) {
            val x = fmt(xOut(p.point.x))
            val z = fmt(p.point.z)
            val line = when (code) {
                "G81" -> "G81 X$x Z$z R${fmt(r)} F${fmt(feed)}"
                "G82", "G88", "G89" ->
                    "$code X$x Z$z R${fmt(r)}${pMs?.let { " P$it" } ?: ""} F${fmt(feed)}"
                "G83" -> "G83 X$x Z$z R${fmt(r)} Q$qMicrons F${fmt(feed)}"
                "G84" -> "G84 X$x Z$z R${fmt(r)} F${fmt(feed)}"
                "G85", "G86", "G87" -> "$code X$x Z$z R${fmt(r)} F${fmt(feed)}"
                else -> "G81 X$x Z$z R${fmt(r)} F${fmt(feed)}"
            }
            nLine(line)
        }
        nLine(profile.capabilities.cancelCycles)
        return true
    }

    /**
     * Резьба: G76 для RADIAL/FLANK/MOD_FLANK, серия G92 для ALT_FLANK
     * (попеременное фланговое в G76 не выражается).
     */
    private fun emitThreading(strategy: Strategy): Boolean {
        val scheme = strategy.thread?.infeedScheme
        return if (scheme == ThreadInfeedScheme.ALT_FLANK) {
            if (emitSeriesG92(strategy)) true else emitG76(strategy)
        } else {
            emitG76(strategy)
        }
    }

    private fun profilePasses(strategy: Strategy): List<Pass> {
        val marked = strategy.passes.filter { it.isProfile }
        if (marked.size >= 2) return marked
        return strategy.passes.filter {
            (it.type is PassType.Linear || it.type is PassType.Arc) &&
                    it.feed != null &&
                    it.type !is PassType.EntryRamp &&
                    it.type !is PassType.ExitRamp
        }
    }

    /**
     * G71 + G70. Тип I — монотонный контур (первый блок только X),
     * тип II — немонотонный (W0, первый блок X+Z).
     */
    private fun emitG71(strategy: Strategy): Boolean {
        val contour = profilePasses(strategy)
        if (contour.size < 2) return false

        val m = strategy.machining
        val u = m?.roughingDepth ?: 1.0
        val r = m?.retract ?: 0.5
        // Для расточки припуск по X отрицательный (Fanuc: внутренняя обработка).
        val rawFinishU = m?.finishAllowance ?: 0.3
        val finishU = if (strategy.operationType == OperationType.InternalTurning) {
            -abs(rawFinishU)
        } else {
            abs(rawFinishU)
        }
        val feed = m?.feedPerRev ?: contour.firstNotNullOfOrNull { it.feed } ?: 0.2

        // Тип I требует монотонности и по Z, и по X. Z — строго к патрону (убывание),
        // X — монотонно в любую сторону. Иначе — тип II (W0, первый блок X+Z).
        val zs = contour.map { it.point.z }
        val xs = contour.map { it.point.x }
        val monoZ = zs.zipWithNext().all { (a, b) -> b <= a + 1e-6 }
        val monoX = xs.zipWithNext().all { (a, b) -> b <= a + 1e-6 } ||
                xs.zipWithNext().all { (a, b) -> b >= a - 1e-6 }
        val monotonic = monoZ && monoX
        val w = if (monotonic) 0.1 else 0.0

        // Профильные блоки P/Q НЕ содержат G41/G42: roughing G71 идёт без
        // коррекции. Коррекция включается только перед G70 (чистовая).
        val blocks = mutableListOf<String>()
        val first = contour.first()
        blocks.add(
            if (monotonic) "G00 X${fmt(xOut(first.point.x))}"
            else "G00 X${fmt(xOut(first.point.x))} Z${fmt(first.point.z)}"
        )

        var prevX = first.point.x
        var prevZ = first.point.z
        for (p in contour) {
            when (p.type) {
                is PassType.Arc -> {
                    val a = p.arc
                    val sx = a?.startX ?: prevX
                    val sz = a?.startZ ?: prevZ
                    val i = a?.let { it.centerX - sx } ?: 0.0
                    val k = a?.let { it.centerZ - sz } ?: 0.0
                    val g = if (a?.clockwise == true) "G02" else "G03"
                    blocks.add("$g X${fmt(xOut(p.point.x))} Z${fmt(p.point.z)} I${fmt(i)} K${fmt(k)}")
                }

                else -> blocks.add("G01 X${fmt(profileX(p, prevX, prevZ))} Z${fmt(p.point.z)}${cornerPart(p)}")
            }
            prevX = p.point.x
            prevZ = p.point.z
        }

        nLine("G71 U${fmt(u)} R${fmt(r)}")
        val pNum = blockNo + 10
        val qNum = pNum + (blocks.size - 1) * 10
        nLine("G71 P${pNum} Q${qNum} U${fmt(finishU)} W${fmt(w)} F${fmt(feed)}")
        blocks.forEachIndexed { i, line ->
            val no = pNum + i * 10
            frames.add(NCFrame(no, "N$no $line"))
        }
        // Продолжаем нумерацию после профиля P/Q, чтобы кадры шли по возрастанию.
        blockNo = maxOf(blockNo, qNum + 10)
        if (controllerCompensation) {
            // Активация G41/G42 — только G01-подходом ≥ rε и ПОСЛЕ G71,
            // чтобы roughing не шёл с коррекцией. Применяется в G70.
            val lead = insertRadius.coerceAtLeast(0.2)
            nLine(
                "G01 ${setupSheet.compensationSide.gCode} X${fmt(xOut(first.point.x))} " +
                        "Z${fmt(first.point.z + lead)} F${fmt(feed)}"
            )
        }
        nLine("G70 P${pNum} Q${qNum}")
        if (controllerCompensation) {
            nLine(
                "G01 ${profile.capabilities.cancelCompensation} X${fmt(approachDia())} " +
                        "Z${fmt(contour.last().point.z)}"
            )
        }
        return true
    }

    /**
     * Серия G90: глубина и подача задаются на КАЖДЫЙ проход (уровень 2 лестницы).
     * Компактно выражает переменную глубину, недоступную G71.
     */
    private fun emitSeriesG90(strategy: Strategy): Boolean {
        val cuts = strategy.passes
            .filter { it.type is PassType.Linear && !it.isProfile && it.feed != null && it.cycleSpec == null }
            .ifEmpty { strategy.passes.filter { it.type is PassType.Linear && it.feed != null && it.cycleSpec == null } }
        if (cuts.isEmpty()) return false

        val m = strategy.machining
        val feed = m?.feedPerRev ?: cuts.firstNotNullOfOrNull { it.feed } ?: return false
        val stockDia = setupSheet.stock.diameter.takeIf { it > 0.0 }
            ?: (cuts.maxOf { it.point.x } * 2.0 + 2.0)

        nLine("G00 X${fmt(stockDia + 2.0)} Z${fmt(cuts.first().point.z)}")
        for (p in cuts) {
            val rPart = if (p.taper != null) " R${fmt(p.taper.radiusDelta)}" else ""
            nLine("G90 X${fmt(xTurn(p.point.x, p.point.z))} Z${fmt(p.point.z)}$rPart F${fmt(p.feed ?: feed)}")
        }
        nLine("G00 X${fmt(approachDia())} Z${fmt(approachZ())}")
        return true
    }

    /**
     * Серия G92: резьба по проходам с постоянной площадью сечения.
     * Чётные проходы — со сдвигом Z (попеременное фланговое, без оси C).
     */
    private fun emitSeriesG92(strategy: Strategy): Boolean {
        val t = strategy.thread ?: return false
        if (t.f <= 0.0 || t.pK <= 0.0) return false

        val totalDepth = t.pK / 1000.0
        val first = (t.qDd / 1000.0).coerceAtLeast(0.02)
        val passCount = ((totalDepth / first).toInt()).coerceIn(3, 40)
        val xEnd = t.xFinal
        val zEnd = t.zEnd
        val startX = setupSheet.stock.diameter.takeIf { it > 0.0 } ?: (xEnd + 2.0 * totalDepth)
        val starts = t.starts.coerceIn(1, 8)

        for (i in 1..passCount) {
            val depth = totalDepth * sqrt(i.toDouble() / passCount)
            val x = xEnd + 2.0 * (totalDepth - depth)
            for (s in 0 until starts) {
                // Многозаходность: старт смещён на осевой шаг захода.
                val startShift = s * t.f / starts
                // Попеременное фланговое (только для однозаходной): сдвигаем СТАРТ,
                // а не конец резьбы — иначе длина прохода разная.
                val flank = if (starts == 1) {
                    if (i % 2 == 0) t.f * 0.5 else -t.f * 0.5
                } else 0.0
                val zStart = zEnd + t.f + startShift + flank
                nLine("G00 X${fmt(startX)} Z${fmt(zStart)}")
                nLine("G92 X${fmt(x)} Z${fmt(zEnd)} F${fmt(t.f)}")
            }
        }
        nLine("G00 X${fmt(approachDia())} Z${fmt(approachZ())}")
        return true
    }

    /**
     * Собрать P(m)(r)(a): повторы, фаска (в 0.1·шага), угол вершины.
     * Fanuc допускает углы 80/60/55/30/29/0 — выбирается ближайший.
     */
    private fun buildPMRa(t: ThreadCycleParams): String {
        val m = t.finishRepeats.coerceIn(1, 99)
        val r = (t.chamferInPitch * 10.0).roundToInt().coerceIn(0, 99)
        val allowed = listOf(0, 29, 30, 55, 60, 80)
        val a = allowed.minByOrNull { abs(it - t.threadAngleDeg.toInt()) } ?: 60
        return String.format(Locale.US, "%02d%02d%02d", m, r, a)
    }

    /** G72 + G70 — торцевая обработка (контур по X). */
    private fun emitG72(strategy: Strategy): Boolean {
        val contour = profilePasses(strategy)
        if (contour.size < 2) return false

        val m = strategy.machining
        val w = m?.roughingDepth ?: 1.0
        val r = m?.retract ?: 0.5
        val finishW = m?.finishAllowance ?: 0.1
        val feed = m?.feedPerRev ?: contour.firstNotNullOfOrNull { it.feed } ?: 0.2

        // Профиль G72 P/Q без коррекции — roughing идёт без G41/G42.
        val blocks = mutableListOf<String>()
        blocks.add("G00 Z${fmt(contour.first().point.z)}")
        var prevX = contour.first().point.x
        var prevZ = contour.first().point.z
        for (p in contour) {
            when (p.type) {
                is PassType.Arc -> {
                    val a = p.arc
                    val sx = a?.startX ?: prevX
                    val sz = a?.startZ ?: prevZ
                    val i = a?.let { it.centerX - sx } ?: 0.0
                    val k = a?.let { it.centerZ - sz } ?: 0.0
                    val g = if (a?.clockwise == true) "G02" else "G03"
                    blocks.add("$g X${fmt(xOut(p.point.x))} Z${fmt(p.point.z)} I${fmt(i)} K${fmt(k)}")
                }

                else -> blocks.add("G01 X${fmt(xOut(p.point.x))} Z${fmt(p.point.z)}${cornerPart(p)}")
            }
            prevX = p.point.x
            prevZ = p.point.z
        }

        nLine("G72 W${fmt(w)} R${fmt(r)}")
        val pNum = blockNo + 10
        val qNum = pNum + (blocks.size - 1) * 10
        nLine("G72 P${pNum} Q${qNum} U${fmt(finishW)} W0.0 F${fmt(feed)}")
        blocks.forEachIndexed { i, line ->
            val no = pNum + i * 10
            frames.add(NCFrame(no, "N$no $line"))
        }
        // Продолжаем нумерацию после профиля P/Q, чтобы кадры шли по возрастанию.
        blockNo = maxOf(blockNo, qNum + 10)
        if (controllerCompensation) {
            val lead = insertRadius.coerceAtLeast(0.2)
            nLine(
                "G01 ${setupSheet.compensationSide.gCode} X${fmt(xOut(contour.first().point.x))} " +
                        "Z${fmt(contour.first().point.z + lead)} F${fmt(feed)}"
            )
        }
        nLine("G70 P${pNum} Q${qNum}")
        if (controllerCompensation) {
            nLine(
                "G01 ${profile.capabilities.cancelCompensation} X${fmt(approachDia())} " +
                        "Z${fmt(contour.last().point.z)}"
            )
        }
        return true
    }

    /**
     * G76 — двухблочный формат Fanuc (метрическая, 60°).
     * На Fanuc P (высота профиля) и Q (глубина резания) задаются в микронах.
     */
    private fun emitG76(strategy: Strategy): Boolean {
        // Основной путь — реальные параметры G76 из ThreadResult.
        val t = strategy.thread
        if (t != null && t.f > 0.0) {
            val starts = t.starts.coerceIn(1, 8)
            val pMRa = if (t.structured) buildPMRa(t) else t.pMRa
            for (i in 0 until starts) {
                val z = if (starts > 1) t.zEnd + i * t.f / starts else t.zEnd
                nLine("G76 P$pMRa Q${t.qDdMin.roundToInt()} R${t.rD.roundToInt()}")
                val taperPart = t.taperR?.let { " R${fmt(it)}" } ?: ""
                nLine(
                    "G76 X${fmt(t.xFinal)} Z${fmt(z)} P${t.pK.roundToInt()} " +
                            "Q${t.qDd.roundToInt()} F${fmt(t.f)}$taperPart"
                )
            }
            return true
        }

        // Запасной путь — из ThreadSync-прохода.
        val thread = strategy.passes.firstOrNull { it.type is PassType.ThreadSync } ?: return false
        val pitch = thread.feed ?: return false
        val xEnd = xOut(thread.point.x)
        val zEnd = thread.point.z
        val height = 0.6495 * pitch
        val pMicrons = (height * 1000.0).toInt().coerceAtLeast(1)

        nLine("G76 P020060 Q100 R0")
        nLine("G76 X${fmt(xEnd)} Z${fmt(zEnd)} P$pMicrons Q200 F${fmt(pitch)}")
        return true
    }

    /** G75 — канавка (P/Q в микронах). */
    private fun emitG75(strategy: Strategy): Boolean {
        val plunges = strategy.passes.filter { it.type is PassType.Plunge }
        if (plunges.size < 2) return false

        val m = strategy.machining
        val xMin = plunges.minOf { it.point.x }
        val zFirst = plunges.minOf { it.point.z }
        val zLast = plunges.maxOf { it.point.z }
        val peckMicrons = ((m?.roughingDepth ?: 1.0) * 1000.0).toInt().coerceAtLeast(1)
        val zStepMicrons = if (zLast > zFirst + 1e-6) {
            (abs(zLast - zFirst) * 1000.0 / 2.0).toInt().coerceAtLeast(1)
        } else 0

        nLine("G00 X${fmt(xOut(plunges.first().point.x))}")
        nLine("G75 R${fmt(m?.retract ?: 0.5)}")
        val qPart = if (zStepMicrons > 0) " Q$zStepMicrons" else ""
        nLine("G75 X${fmt(xOut(xMin))} Z${fmt(zLast)} P$peckMicrons$qPart F${fmt(m?.feedPerRev ?: 0.08)}")
        return true
    }

    /**
     * G74 — торцевая канавка (двухблочный формат Fanuc).
     *
     * P — шаг между дорожками по X (мкм), Q — глубина пека по Z (мкм),
     * R — отвод. X/Z — конец канавки, F — подача врезания.
     */
    private fun emitG74FaceGroove(strategy: Strategy): Boolean {
        val plunges = strategy.passes.filter { it.type is PassType.Plunge }
        if (plunges.isEmpty()) return false

        val m = strategy.machining
        val rStart = plunges.minOf { it.point.x }
        val rEnd = plunges.maxOf { it.point.x }
        val zBottom = plunges.minOf { it.point.z }
        val stepX = kotlin.math.abs(rEnd - rStart)
        val xMicrons = (stepX * 1000.0).toInt().coerceAtLeast(1)          // шаг по X
        val zMicrons = ((m?.roughingDepth ?: 1.0) * 1000.0).toInt().coerceAtLeast(1) // пек по Z
        val r = m?.retract ?: 0.5
        // Порядок P/Q зависит от стойки (Manual Guide): по умолчанию P — шаг по X, Q — пек по Z.
        val (pOut, qOut) = if (profile.cycles.g74SwapPq) zMicrons to xMicrons else xMicrons to zMicrons

        nLine("G00 X${fmt(xOut(rStart))} Z${fmt(2.0)}")
        if (profile.cycles.g74Format == G74Format.TwoBlock) nLine("G74 R${fmt(r)}")
        nLine(
            "G74 X${fmt(xOut(rEnd))} Z${fmt(zBottom)} P$pOut Q$qOut R${fmt(r)} " +
                    "F${fmt(m?.feedPerRev ?: 0.08)}"
        )
        return true
    }

    /**
     * Вывести модулированный ход (LFV/SSV).
     * @return true если ход выведен серией кадров
     */
    private fun emitModulated(p: Pass, fromX: Double, fromZ: Double, feed: Double?): Boolean {
        val baseFeed = feed ?: return false

        p.feedModulation?.let { mod ->
            val segs = ModulationEmitter.lfv(
                fromX = fromX, fromZ = fromZ, toX = p.point.x, toZ = p.point.z,
                baseFeed = baseFeed,
                amplitudeMm = mod.amplitude,
                cyclesPerRev = if (mod.cyclesPerRev > 0.0) mod.cyclesPerRev else 4.0,
                maxBlocksPerSecond = profile.capabilities.maxBlocksPerSecond,
                rpm = p.spindle?.speed ?: 1000.0,
            )
            if (segs != null) {
                nLine("(LFV ${mod.amplitude} mm x ${mod.cyclesPerRev}/rev -- approx)")
                segs.forEach { s ->
                    nLine("G01 X${fmt(xOut(s.x))} Z${fmt(s.z)} F${fmt(s.feed ?: baseFeed)}")
                }
                return true
            }
            nLine("(LFV not applied: max blocks/sec exceeded)")
        }

        p.spindleModulation?.let { mod ->
            val spindle = p.spindle ?: return@let
            if (spindle.mode != SpindleMode.RPM) {
                nLine("(SSV not applied: G97 required -- CSS mode)")
                return@let
            }
            val segs = ModulationEmitter.ssv(
                fromX = fromX, fromZ = fromZ, toX = p.point.x, toZ = p.point.z,
                baseFeed = baseFeed,
                baseRpm = spindle.speed,
                amplitudePct = mod.amplitude,
                frequencyHz = mod.frequencyHz,
            )
            if (segs != null) {
                nLine("(SSV +/-${mod.amplitude}% ${mod.frequencyHz} Hz -- approx)")
                segs.forEach { s ->
                    val sPart = s.spindle?.let { " S${fmt(it)}" } ?: ""
                    nLine("G01 X${fmt(xOut(s.x))} Z${fmt(s.z)}$sPart F${fmt(baseFeed)}")
                }
                return true
            }
            nLine("(SSV not applied: frequency below one period per pass)")
        }

        return false
    }

    // ───────────────────────────── helpers ─────────────────────────────

    // ───────────────────── токарно-фрезерные ходы по C ─────────────────────

    /** Быстрое позиционирование с поворотом C (только вне полярного режима). */
    private fun emitCRapid(p: Pass) {
        val angle = p.cAngleDeg ?: return
        if (polarActive) cancelPolar()
        nLine(
            "G00 " + buildList {
                add("X${fmt(xOut(p.point.x))}")
                add("Z${fmt(p.point.z)}")
                add("C${fmt(angle)}")
            }.joinToString(" ")
        )
        curX = p.point.x
        curZ = p.point.z
        curC = angle
    }

    /**
     * Рабочий ход с осью C.
     *  • C не меняется — обычная подача (мм/об или мм/мин).
     *  • Direct — одновременные X/Z/C, подача в град/мин.
     *  • Polar   — G12.1, X/Y (Y — линейный эквивалент дуги), мм/мин.
     */
    private fun emitCMove(p: Pass, feed: Double?) {
        val angle = p.cAngleDeg ?: return
        ensureMillingFeedMode(p.feedMode)
        val cChanged = abs(angle - curC) > 1e-9

        if (!cChanged) {
            nLine("G01 X${fmt(xOut(p.point.x))} Z${fmt(p.point.z)}${feedPart(feed)}")
            curX = p.point.x
            curZ = p.point.z
            return
        }

        when (profile.cycles.cAxisMode) {
            CAxisMode.Direct -> {
                val r = ((curX + p.point.x) / 2.0).coerceAtLeast(1e-3)
                val degPerMin = feed?.let { (it / (r * Math.PI / 180.0)).coerceAtLeast(1e-3) }
                nLine("G01 X${fmt(xOut(p.point.x))} Z${fmt(p.point.z)} C${fmt(angle)}${feedPart(degPerMin)}")
            }

            CAxisMode.Polar -> {
                val xChanged = abs(p.point.x - curX) > 1e-6
                if (xChanged) {
                    // G12.1 корректен только при постоянном X (Y = R·θ).
                    // При изменении X выходим из полярки и идём прямым C-поворотом.
                    cancelPolar()
                    val r = ((curX + p.point.x) / 2.0).coerceAtLeast(1e-3)
                    val degPerMin = feed?.let { (it / (r * Math.PI / 180.0)).coerceAtLeast(1e-3) }
                    nLine("G01 X${fmt(xOut(p.point.x))} Z${fmt(p.point.z)} C${fmt(angle)}${feedPart(degPerMin)}")
                } else {
                    ensurePolar()
                    // X постоянен — Y точно соответствует дуге при этом радиусе.
                    val r = curX.coerceAtLeast(1e-3)
                    curY += r * Math.toRadians(angle - curC)
                    nLine("G01 X${fmt(xOut(p.point.x))} Y${fmt(curY)}${feedPart(feed)}")
                }
            }
        }
        curX = p.point.x
        curZ = p.point.z
        curC = angle
    }

    private fun ensurePolar() {
        if (!polarActive) {
            nLine("G17")
            nLine("G12.1")
            polarActive = true
        }
    }

    private fun cancelPolar() {
        if (polarActive) {
            nLine("G13.1")
            nLine("G18")
            polarActive = false
        }
    }

    /** Смена режима подачи для фрезерных ходов: мм/мин и град/мин — G94. */
    private fun ensureMillingFeedMode(mode: FeedMode) {
        if (millingFeedMode === mode) return
        when (mode) {
            is FeedMode.RevPerMin -> nLine("G95")
            is FeedMode.MmPerMin, is FeedMode.DegPerMin -> nLine("G94")
        }
        millingFeedMode = mode
    }

    private fun nLine(code: String) {
        val numbered = profile.defaults.numberFrames
        val line = if (numbered) "N$blockNo $code" else code
        frames.add(NCFrame(blockNo, line))
        blockNo += 10
    }

    override fun line(code: String) = nLine(code)

    override fun xOut(radius: Double): Double = when (profile.xProgramming) {
        XProgramming.Diameter -> radius * 2.0
        XProgramming.Radius -> radius
    }

    private fun feedPart(feed: Double?): String {
        if (feed == null) return ""
        val prev = lastFeed
        if (prev != null && abs(prev - feed) < 1e-9) return ""
        lastFeed = feed
        return " F${fmt(feed)}"
    }

    private fun cornerPart(p: Pass): String = when {
        p.chamfer != null -> " C${fmt(p.chamfer)}"
        p.cornerRadius != null -> " R${fmt(p.cornerRadius)}"
        p.angleDeg != null -> " A${fmt(p.angleDeg)}"
        else -> ""
    }

    override fun fmt(v: Double): String {
        val s = com.example.techcalc.gcode.gcodeNum(v, 3)
        val trimmed = s.trimEnd('0')
        val withDot = if (trimmed.endsWith('.')) trimmed + "0" else trimmed
        return if (withDot == "-0.0") "0.0" else withDot
    }

    fun toGCode(program: NCProgram): String =
        program.frames.joinToString("\n") { it.line }
}

/** Сгенерированная NC-программа. */
data class NCProgram(
    val programNumber: Int,
    val frames: List<NCFrame>,
    val setupSheet: SetupSheet,
    val tool: ToolAssembly,
    val strategy: Strategy,
)

/** Один кадр программы. */
data class NCFrame(
    val number: Int,
    val line: String,
)
