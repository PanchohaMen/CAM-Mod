package com.example.techcalc.cam.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.techcalc.AddHolderDialog
import com.example.techcalc.AddInsertDialog
import com.example.techcalc.CoatingColorChip
import com.example.techcalc.HolderEditDialog
import com.example.techcalc.InsertEditDialog
import com.example.techcalc.InsertPlate
import com.example.techcalc.IsoParser
import com.example.techcalc.MaterialGroupISO
import com.example.techcalc.PhotoViewDialog
import com.example.techcalc.PrecisionNumField
import com.example.techcalc.ToolCategory
import com.example.techcalc.ToolHolder
import com.example.techcalc.ToolStorage
import com.example.techcalc.WizardData
import com.example.techcalc.WorkpieceDialog
import com.example.techcalc.applyOverhang
import com.example.techcalc.cam.core.toInsertSpec
import com.example.techcalc.cam.core.usableEdgeCount
import com.example.techcalc.cam.ui.MillingSettingsDialog
import com.example.techcalc.cam.ui.MillingSettingsStore
import com.example.techcalc.cam.core.SetupToolEntry
import com.example.techcalc.cam.core.ToolPosition
import com.example.techcalc.cam.core.CuttingTool
import com.example.techcalc.cam.core.CuttingToolRepository
import com.example.techcalc.cam.core.OperationType
import com.example.techcalc.cam.core.OutputMode
import com.example.techcalc.cam.core.ParamKind
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.edgeGeometryOf
import com.example.techcalc.cam.core.PresetCatalog
import com.example.techcalc.cam.core.SchemeRegistry
import com.example.techcalc.cam.core.StrategyRegistry
import com.example.techcalc.cam.core.TechniqueRegistry
import com.example.techcalc.cam.sim.SimulationPassTransformer
import com.example.techcalc.cam.toCamContext
import com.example.techcalc.contour_editor.Contour
import kotlinx.coroutines.launch
import java.io.File

/**
 * Окно CAM: постраничный экран (свайп/табы) — заготовка, инструмент,
 * схема, параметры и код. Кнопки генерации и копирования — в липкой
 * нижней панели, доступны с любой страницы.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CamPanel(
    wizardData: WizardData,
    contour: Contour?,
    session: CamSession,
    onClose: () -> Unit,
    onPassesChanged: (List<com.example.techcalc.cam.core.Pass>) -> Unit,
    onGCodeChanged: (String) -> Unit,
    cuttingTools: CuttingToolRepository,
    onAddCuttingTool: (CuttingTool) -> Unit,
    onRemoveCuttingTool: (String) -> Unit,
    onWorkpieceChange: (com.example.techcalc.Workpiece) -> Unit = {},
    onHoldersChange: (MutableList<ToolHolder>) -> Unit = {},
    onInsertsChange: (MutableList<InsertPlate>) -> Unit = {},
    onMasterPairChange: (ToolHolder?, InsertPlate?) -> Unit = { _, _ -> },
    onCuttingChange: (com.example.techcalc.Cutting) -> Unit = {},
    onProfileChange: (com.example.techcalc.MachineProfile) -> Unit = {},
    holes: List<com.example.techcalc.cam.core.HoleSpec> = emptyList(),
) {
    val clipboard = LocalClipboardManager.current
    val appContext = LocalContext.current
    val setupToolsFile = remember { File(appContext.filesDir, "cam_setup_tools.json") }
    LaunchedEffect(Unit) {
        if (session.tools.entries.isEmpty()) session.tools = ToolSetupFile.load(setupToolsFile)
    }
    LaunchedEffect(session.tools) { ToolSetupFile.save(setupToolsFile, session.tools) }

    // Припуск по торцу — из модели заготовки мастера.
    val faceAllowance = wizardData.workpiece.faceAllowance

    var showSetupSheet by remember { mutableStateOf(false) }
    var showTechniques by remember { mutableStateOf(false) }
    var showToolDialog by remember { mutableStateOf(false) }
    var showWorkpieceDialog by remember { mutableStateOf(false) }

    fun generate() {
        if (generateCam(session, wizardData, contour, holes)) {
            onPassesChanged(session.simulationPasses.ifEmpty { session.passes })
            onGCodeChanged(session.gcode)
        }
    }

    // ── Полноэкранная карта наладки поверх CAM ──
    if (showSetupSheet) {
        SetupSheetScreen(
            session = session,
            wizardData = wizardData,
            onBack = { showSetupSheet = false },
            onHoldersChange = onHoldersChange,
            onInsertsChange = onInsertsChange,
            onMasterPairChange = onMasterPairChange,
        )
        return
    }

    val tabs = listOf("Заготовка", "Инструмент", "Схема", "Параметры", "Код")
    val pagerState = rememberPagerState(pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val millingFile = remember { File(appContext.filesDir, "milling_settings.json") }
    LaunchedEffect(Unit) { session.milling = MillingSettingsStore.load(millingFile) }
    LaunchedEffect(session.milling) { MillingSettingsStore.save(millingFile, session.milling) }

    var showCuttingModes by remember { mutableStateOf(false) }
    var showDrillingCycles by remember { mutableStateOf(false) }
    var showMCodes by remember { mutableStateOf(false) }
    var showMilling by remember { mutableStateOf(false) }
    var paramEditKey by remember { mutableStateOf<String?>(null) }

    // ── Покадровая симуляция CAM ──
    val baseSimPasses = session.simulationPasses.ifEmpty { session.passes }
    // Контекст нужен только сигнатурой RoughRetractTechnique.apply (геометрию не читает).
    val simCtx = remember(wizardData, contour) { wizardData.toCamContext(contour = contour) }
    val retractSelected = session.schemeMode &&
            SimulationPassTransformer.RETRACT_TECHNIQUE_ID in session.selectedTechniqueIds
    val retractHeight = session.retractHeightOverride ?: session.overrides["height"]
    val retractAngle = session.overrides["angleDeg"]
    // Реактивно, БЕЗ NCGenerator: G-код не меняется.
    val simPasses = remember(
        baseSimPasses, simCtx, retractSelected, retractHeight, retractAngle, session.optimizeMoves,
    ) {
        SimulationPassTransformer.transform(
            base = baseSimPasses,
            ctx = simCtx,
            applyRetract = retractSelected,
            retractHeight = retractHeight,
            retractAngleDeg = retractAngle,
            optimizeMoves = session.optimizeMoves,
        )
    }
    val simMoves = remember(simPasses) { com.example.techcalc.cam.sim.ToolpathSimulator.buildMoves(simPasses) }
    var camFrame by remember { mutableStateOf(0) }
    var camPlaying by remember { mutableStateOf(false) }
    var camSpeed by remember { mutableStateOf(1f) }
    val camLastFrame = (simMoves.size - 1).coerceAtLeast(0)
    // При входе в панель симуляция не активна (след скрыт).
    LaunchedEffect(Unit) { session.isSimulationRunning = false }
    // Клампим кадр, если число перемещений изменилось (оптимизация/отскок).
    LaunchedEffect(camLastFrame) { if (camFrame > camLastFrame) camFrame = camLastFrame }

    // Смещение вершины для активной кромки (для маркера в симуляции).
    val activeEntry = session.tools.entries.getOrNull(session.activeToolIndex)
    val activeInsertIso = activeEntry?.insertIso?.takeIf { it.isNotBlank() } ?: wizardData.currentInsert?.isoCode
    val activeInsert = wizardData.insertPlates.firstOrNull { it.isoCode.equals(activeInsertIso ?: "", ignoreCase = true) }
    val edgeOffsetX: Double
    val edgeOffsetZ: Double
    val noseRadius: Double
    val toolPosition: com.example.techcalc.cam.core.ToolPosition
    if (activeInsert == null) {
        edgeOffsetX = 0.0
        edgeOffsetZ = 0.0
        noseRadius = 0.0
        toolPosition = com.example.techcalc.cam.core.ToolPosition.Front
    } else {
        val geo = activeInsert.edgeGeometryOf(activeEntry?.edgeNumber ?: 1)
        edgeOffsetX = geo.noseOffsetX
        edgeOffsetZ = geo.noseOffsetZ
        noseRadius = activeInsert.parsed.noseRadius.takeIf { it > 0.0 } ?: 0.8
        toolPosition = activeEntry?.toolPosition ?: com.example.techcalc.cam.core.ToolPosition.Front
    }

    LaunchedEffect(session.gcode) { camFrame = 0; camPlaying = false; session.isSimulationRunning = false }

    LaunchedEffect(camPlaying, simMoves) {
        if (!camPlaying) return@LaunchedEffect
        var acc = 0.0
        var last = System.nanoTime()
        while (camPlaying && camFrame < camLastFrame) {
            withFrameNanos { now ->
                val dt = (now - last) / 1_000_000_000.0
                last = now
                // Скорость анимации: 40 мм/с, масштабируется множителем.
                acc += 40.0 * camSpeed * dt
                var guard = 0
                while (camFrame < camLastFrame && guard < 10_000) {
                    val len = com.example.techcalc.cam.sim.ToolpathSimulator.moveLength(simMoves[camFrame])
                    if (acc >= len) { acc -= len; camFrame++ } else break
                    guard++
                }
            }
        }
        if (camFrame >= camLastFrame) camPlaying = false
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            CamTopBar(
                title = "CAM",
                onBack = onClose,
            )
        },
    ) { inner ->
        Column(modifier = Modifier.fillMaxSize().padding(inner).imePadding()) {
            ScrollableTabRow(selectedTabIndex = pagerState.currentPage, edgePadding = 4.dp) {
                tabs.forEachIndexed { i, title ->
                    Tab(
                        selected = pagerState.currentPage == i,
                        onClick = { scope.launch { pagerState.animateScrollToPage(i) } },
                        text = { Text(title, fontSize = 13.sp, maxLines = 1, softWrap = false) },
                    )
                }
            }

            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth().weight(1f)) { page ->
                when (page) {
                    0 -> PageWorkpiece(
                        session = session,
                        wizardData = wizardData,
                        faceAllowance = faceAllowance,
                        onEditWorkpiece = { showWorkpieceDialog = true },
                    )
                    1 -> PageTool(
                        session = session,
                        wizardData = wizardData,
                        onOpenSetupSheet = { showSetupSheet = true },
                        onOpenTechniques = { showTechniques = true },
                        onHoldersChange = onHoldersChange,
                        onInsertsChange = onInsertsChange,
                        onMasterPairChange = onMasterPairChange,
                    )
                    2 -> PageScheme(session = session, applicable = StrategyRegistry.default().getApplicable(wizardData.toCamContext(contour = contour)))
                    3 -> PageParams(
                        session = session,
                        wizardData = wizardData,
                        cuttingTools = cuttingTools,
                        onAddCuttingTool = { showToolDialog = true },
                        onRemoveCuttingTool = onRemoveCuttingTool,
                        onEditCuttingModes = { showCuttingModes = true },
                        onDrillingCycles = { showDrillingCycles = true },
                        onEditMCodes = { showMCodes = true },
                        onEditMilling = { showMilling = true },
                        onEditParam = { key -> paramEditKey = key },
                        onG74Swap = { on -> wizardData.currentProfile?.let { onProfileChange(it.copy(g74SwapPq = on)) } },
                    )
                    else -> PageCode(
                        session = session,
                        wizardData = wizardData,
                        simPasses = simPasses,
                        moves = simMoves,
                        frame = if (session.isSimulationRunning) camFrame else null,
                        playing = camPlaying,
                        speed = camSpeed,
                        edgeOffsetX = edgeOffsetX,
                        edgeOffsetZ = edgeOffsetZ,
                        noseRadius = noseRadius,
                        toolPosition = toolPosition,
                        onGenerate = { generate() },
                        onCopy = { clipboard.setText(AnnotatedString(session.gcode)) },
                        onPlayPause = {
                            if (camFrame >= camLastFrame) camFrame = 0
                            session.isSimulationRunning = true
                            camPlaying = !camPlaying
                        },
                        onStop = {
                            camPlaying = false
                            camFrame = 0
                            session.isSimulationRunning = false
                        },
                        onStep = { d ->
                            camPlaying = false
                            session.isSimulationRunning = true
                            camFrame = (camFrame + d).coerceIn(0, camLastFrame)
                        },
                        onScrub = { f ->
                            camPlaying = false
                            session.isSimulationRunning = true
                            camFrame = f.coerceIn(0, camLastFrame)
                        },
                        onSpeed = { camSpeed = it },
                    )
                }
            }
        }
    }

    // ── Диалоги параметров ──
    if (showCuttingModes) {
        CuttingModesDialog(
            current = wizardData.cutting,
            defaults = cuttingModesDefaults(wizardData.material, wizardData.tool, wizardData.cutting, wizardData.currentInsert, wizardData.workpiece),
            onDismiss = { showCuttingModes = false },
            onConfirm = { c ->
                onCuttingChange(c)
                session.overrides = session.overrides + mapOf(
                    "cuttingSpeed" to c.speed, "depthOfCut" to c.depth, "feedPerRev" to c.feed,
                )
                showCuttingModes = false
            },
        )
    }
    if (showDrillingCycles) {
        DrillingCyclesDialog(
            selectedCycleCode = (session.overrides["cycleCode"] ?: 3.0).toInt(),
            holesCount = holes.size,
            onDismiss = { showDrillingCycles = false },
            onConfirm = { code ->
                session.schemeMode = true
                session.selectedSchemeId = if (holes.size > 0) "holes_drilling" else "canned_drill"
                session.overrides = session.overrides + ("cycleCode" to code.toDouble())
                showDrillingCycles = false
            },
        )
    }
    if (showMCodes) {
        MCodesDialog(
            overrides = wizardData.currentProfile?.mCodeOverrides ?: emptyMap(),
            onDismiss = { showMCodes = false },
            onConfirm = { map ->
                val p = wizardData.currentProfile
                if (p != null) onProfileChange(p.copy(mCodeOverrides = map.toMutableMap()))
                showMCodes = false
            },
        )
    }
    if (showMilling) {
        MillingSettingsDialog(
            current = session.milling,
            onDismiss = { showMilling = false },
            onConfirm = { session.milling = it; showMilling = false },
        )
    }

    if (paramEditKey != null) {
        val key = paramEditKey!!
        val spec = (if (session.schemeMode)
            SchemeRegistry.default().getById(session.selectedSchemeId ?: "")?.parameterSpec
        else
            StrategyRegistry.default().getById(session.selectedStrategyKey ?: "")?.parameterSpec
        )?.firstOrNull { it.key == key }
        if (spec != null) {
            ParamEditDialog(
                spec = spec,
                current = session.overrides[key] ?: spec.default,
                onDismiss = { paramEditKey = null },
                onConfirm = { v -> session.overrides = session.overrides + (key to v); paramEditKey = null },
            )
        } else paramEditKey = null
    }

    if (showWorkpieceDialog) {
        WorkpieceDialog(
            current = wizardData.workpiece,
            chuck = wizardData.chuck,
            onDismiss = { showWorkpieceDialog = false },
            onConfirm = { newWp ->
                onWorkpieceChange(newWp)
                showWorkpieceDialog = false
            },
        )
    }
    if (showTechniques) {
        TechniquesDialog(session = session, wizardData = wizardData, contour = contour, onDismiss = { showTechniques = false })
    }
    if (showToolDialog) {
        CuttingToolDialog(
            onDismiss = { showToolDialog = false },
            onSave = { tool: CuttingTool ->
                onAddCuttingTool(tool)
                showToolDialog = false
            },
        )
    }
}

// ───────────────────────────── Страница 1: Заготовка ─────────────────────────────

@Composable
private fun PageWorkpiece(
    session: CamSession,
    wizardData: WizardData,
    faceAllowance: Double,
    onEditWorkpiece: () -> Unit,
) {
    val wp = wizardData.workpiece
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Заготовка", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                InfoRow("Ø наружный D", "${"%.2f".format(wp.outerDiameter)} мм")
                InfoRow("Ø отверстия d", if (wp.isHollow) "${"%.2f".format(wp.innerDiameter)} мм" else "сплошная")
                InfoRow("Длина L", "${"%.1f".format(wp.length)} мм")
                InfoRow("Свес Lсв", "${"%.1f".format(wp.overhang)} мм")
                InfoRow("Припуск по торцу Z0", "${"%.2f".format(wp.faceAllowance)} мм")
                Text(
                    "Источник — модель заготовки мастера. Правка отсюда меняет её же.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onEditWorkpiece, modifier = Modifier.fillMaxWidth()) {
                    Text("✏ Изменить заготовку")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RowSwitchRow(
                    label = "Торцевать припуск (G94)",
                    checked = session.autoFace && faceAllowance > 0.0,
                    enabled = faceAllowance > 0.0,
                ) { session.autoFace = it }
                Text(
                    "Сам припуск задаётся в диалоге заготовки («Припуск по торцу Z0»). " +
                            "Здесь только разрешение/запрет автоторцевания: если припуск задан — " +
                            "CAM сам добавит в начало УП цикл G94 и снимет его до Z0.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (faceAllowance <= 0.0) {
                    Text(
                        "Припуск по торцу не задан — включите его в диалоге заготовки.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

// ───────────────────────────── Страница 2: Инструмент ─────────────────────────────

@Composable
private fun PageTool(
    session: CamSession,
    wizardData: WizardData,
    onOpenSetupSheet: () -> Unit,
    onOpenTechniques: () -> Unit,
    onHoldersChange: (MutableList<ToolHolder>) -> Unit,
    onInsertsChange: (MutableList<InsertPlate>) -> Unit,
    onMasterPairChange: (ToolHolder?, InsertPlate?) -> Unit,
) {
    var holderPickerFor by remember { mutableStateOf<Int?>(null) }
    var insertPickerFor by remember { mutableStateOf<Int?>(null) }
    var pendingHolderIso by remember { mutableStateOf("") }

    fun holderByIso(iso: String): ToolHolder? =
        wizardData.toolHolders.firstOrNull { it.isoCode.equals(iso, ignoreCase = true) }

    fun insertByIso(iso: String): InsertPlate? =
        wizardData.insertPlates.firstOrNull { it.isoCode.equals(iso, ignoreCase = true) }

    fun isMasterRow(e: SetupToolEntry): Boolean =
        e.holderIso.equals(wizardData.currentHolder?.isoCode ?: "", ignoreCase = true) &&
                e.insertIso.equals(wizardData.currentInsert?.isoCode ?: "", ignoreCase = true) &&
                e.holderIso.isNotBlank() && e.insertIso.isNotBlank()

    // ── Экран выбора державки/пластины ──
    if (holderPickerFor != null) {
        PickerScreen(
            title = "Выбор державки",
            onBack = { holderPickerFor = null },
            items = wizardData.toolHolders.map { holder ->
                val rowInsertIso = session.tools.entries.getOrNull(holderPickerFor!!)
                    ?.insertIso
                val ins = rowInsertIso?.takeIf { it.isNotBlank() }?.let { insertByIso(it) }
                PickerCard(
                    title = holder.isoCode,
                    subtitle = "${holder.manufacturer} · ${holder.category.displayName}",
                    details = listOf(
                        "Lсв = ${holder.maxOverhang} мм",
                        "Сечение ${holder.parsed.shankWidth.toInt()}×${holder.parsed.shankHeight.toInt()} мм",
                    ),
                    primaryPhoto = holder.photoPath,
                    searchText = holder.manufacturer + " " + holder.category.displayName,
                    selected = holder.isoCode.equals(
                        session.tools.entries.getOrNull(holderPickerFor!!)?.holderIso
                            ?: wizardData.currentHolder?.isoCode ?: "",
                        ignoreCase = true,
                    ),
                    compatible = ins?.let { ToolStorage.checkCompatibility(holder, it).compatible },
                    compatReason = ins?.let { ToolStorage.checkCompatibility(holder, it).reason },
                )
            },
        ) { idx ->
            val iso = wizardData.toolHolders[idx].isoCode
            holderPickerFor = null
            if (holderPickerFor!! >= 0) {
                val entry = session.tools.entries.getOrNull(holderPickerFor!!)
                if (entry != null) {
                    session.tools = session.tools.withAssembly(entry.turretPosition, iso, null)
                    if (isMasterRow(entry)) onMasterPairChange(holderByIso(iso), insertByIso(entry.insertIso))
                }
            } else {
                pendingHolderIso = iso
                insertPickerFor = -1
            }
        }
        return
    }

    if (insertPickerFor != null) {
        PickerScreen(
            title = "Выбор пластины",
            onBack = { insertPickerFor = null; pendingHolderIso = "" },
            items = wizardData.insertPlates.map { ins ->
                val rowHolderIso = if (insertPickerFor!! >= 0) session.tools.entries.getOrNull(insertPickerFor!!)?.holderIso
                    else pendingHolderIso
                val holder = rowHolderIso?.takeIf { it.isNotBlank() }?.let { holderByIso(it) }
                PickerCard(
                    title = ins.isoCode,
                    subtitle = "${ins.manufacturer} · ${ins.parsed.shape?.displayName ?: "—"} · ${ins.grade}",
                    details = listOf(
                        ins.description,
                        "Группы: ${ins.materialGroupsShort}",
                        "rε=${ins.parsed.noseRadius} · режимы: ap ${ins.apMin}–${ins.apMax}, S ${ins.feedMin}–${ins.feedMax}",
                    ),
                    primaryPhoto = ins.photoPath,
                    searchText = ins.manufacturer + " " + ins.grade + " " + ins.description,
                    selected = ins.isoCode.equals(
                        session.tools.entries.getOrNull(insertPickerFor!!)?.insertIso
                            ?: wizardData.currentInsert?.isoCode ?: "",
                        ignoreCase = true,
                    ),
                    compatible = holder?.let { ToolStorage.checkCompatibility(it, ins).compatible },
                    compatReason = holder?.let { ToolStorage.checkCompatibility(it, ins).reason },
                )
            },
        ) { idx ->
            val iso = wizardData.insertPlates[idx].isoCode
            insertPickerFor = null
            if (insertPickerFor!! >= 0) {
                val entry = session.tools.entries.getOrNull(insertPickerFor!!)
                if (entry != null) {
                    session.tools = session.tools.withAssembly(entry.turretPosition, null, iso)
                    if (isMasterRow(entry)) onMasterPairChange(holderByIso(entry.holderIso), insertByIso(iso))
                }
            } else {
                val nextPos = ((session.tools.entries.maxOfOrNull { it.turretPosition } ?: 0) + 1)
                val newEntry = SetupToolEntry(
                    turretPosition = nextPos,
                    geometryOffset = nextPos,
                    wearOffset = nextPos + 10,
                    label = "T$nextPos",
                    holderIso = pendingHolderIso,
                    insertIso = iso,
                )
                session.tools = session.tools.add(newEntry)
                session.activeToolIndex = session.tools.entries.indexOfFirst { it.turretPosition == nextPos }
                pendingHolderIso = ""
            }
        }
        return
    }

    // ── Основная страница ──
    Scaffold(
        topBar = { CamTopBar(title = "Управление инструментами", onBack = onOpenSetupSheet, backLabel = "Карта наладки") },
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Шапка: активный инструмент
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Активный инструмент", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        val tCode = String.format(java.util.Locale.US, "T%02d%02d", session.turret, session.geomOffset)
                        InfoRow("T-код", tCode)
                        InfoRow("Корректор износа", session.wearOffset.toString())
                        val activeEntry = session.tools.entries.getOrNull(session.activeToolIndex)
                        if (activeEntry != null) {
                            if (activeEntry.holderIso.isNotBlank()) InfoRow("Державка", activeEntry.holderIso)
                            if (activeEntry.insertIso.isNotBlank()) InfoRow("Пластина", activeEntry.insertIso)
                        } else {
                            val h = wizardData.currentHolder?.isoCode
                            val i = wizardData.currentInsert?.isoCode
                            InfoRow("Из мастера", listOfNotNull(h, i).joinToString(" + ").ifBlank { "не задан" })
                        }
                    }
                }
            }

            if (session.tools.entries.isEmpty()) {
                item {
                    Text("Список пуст. Добавьте инструмент кнопкой ниже.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp))
                }
            }

            itemsIndexed(session.tools.entries) { index, entry ->
                val holder = holderByIso(entry.holderIso)
                val insert = insertByIso(entry.insertIso)
                val compat = if (holder != null && insert != null) ToolStorage.checkCompatibility(holder, insert) else null

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (session.activeToolIndex == index)
                            MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = session.activeToolIndex == index,
                                onClick = {
                                    session.activeToolIndex = index
                                    session.turretText = entry.turretPosition.toString()
                                    session.geomText = entry.geometryOffset.toString()
                                    session.wearText = entry.wearOffset.toString()
                                },
                            )
                            Text(
                                "${session.tools.tCode(entry)} · Поз. ${entry.turretPosition}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                session.tools = session.tools.remove(entry.turretPosition)
                                if (session.activeToolIndex >= session.tools.entries.size) {
                                    session.activeToolIndex = (session.tools.entries.size - 1).coerceAtLeast(0)
                                }
                            }) { Text("✕") }
                        }

                        if (isMasterRow(entry)) {
                            Text("АКТИВНЫЙ В МАСТЕРЕ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }

                        // Державка
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Державка: ${entry.holderIso.ifBlank { "не выбрана" }}", style = MaterialTheme.typography.bodyMedium)
                                if (holder != null) Text("${holder.manufacturer} · ${holder.category.displayName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            OutlinedButton(onClick = { holderPickerFor = index }) { Text("Выбрать") }
                        }

                        // Пластина
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Пластина: ${entry.insertIso.ifBlank { "не выбрана" }}", style = MaterialTheme.typography.bodyMedium)
                                if (insert != null) Text("${insert.parsed.shape?.displayName ?: "—"} · ${insert.grade}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            OutlinedButton(onClick = { insertPickerFor = index }) { Text("Выбрать") }
                        }

                        // Фото
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (holder != null && holder.photoPath.isNotBlank()) ToolPhotoThumb(holder.photoPath, 64.dp)
                            if (insert != null && insert.photoPath.isNotBlank()) ToolPhotoThumb(insert.photoPath, 64.dp)
                        }

                        // Вылет
                        if (holder != null) {
                            PrecisionNumField(
                                label = "Вылет державки Lсв",
                                value = holder.maxOverhang,
                                unit = "мм",
                                decimals = 1, minValue = 0.0, maxValue = 500.0, defaultStep = 1.0,
                            ) { v ->
                                val newList = wizardData.toolHolders.toMutableList()
                                onHoldersChange(applyOverhang(newList, entry.holderIso, v))
                                if (isMasterRow(entry)) onMasterPairChange(newList.firstOrNull { it.isoCode.equals(entry.holderIso, true) }, wizardData.currentInsert)
                            }
                        }

                        // Позиция и корректоры
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = entry.turretPosition.toString(), onValueChange = { txt -> txt.toIntOrNull()?.let { v -> session.tools = session.tools.remove(entry.turretPosition).add(entry.copy(turretPosition = v)); session.activeToolIndex = session.tools.entries.indexOfFirst { it.turretPosition == v } } }, label = { Text("Поз.") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = entry.geometryOffset.toString(), onValueChange = { txt -> txt.toIntOrNull()?.let { v -> session.tools = session.tools.add(entry.copy(geometryOffset = v)) } }, label = { Text("Геом.") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = entry.wearOffset.toString(), onValueChange = { txt -> txt.toIntOrNull()?.let { v -> session.tools = session.tools.add(entry.copy(wearOffset = v)) } }, label = { Text("Кор. износа") }, singleLine = true, modifier = Modifier.weight(1f))
                        }

                        // Режущая кромка — визуальный выбор
                        if (insert != null) {
                            val usable = insert.toInsertSpec().shape.usableEdgeCount()
                            EdgeSelector(
                                edgeCount = usable,
                                activeEdge = entry.edgeNumber,
                                toolPosition = entry.toolPosition,
                                onSelect = { v -> session.tools = session.tools.withEdge(entry.turretPosition, v) },
                                onToolPositionChange = { pos -> session.tools = session.tools.withToolPosition(entry.turretPosition, pos) },
                            )
                        }

                        if (compat != null && !compat.compatible) {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
                                Text(compat.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(10.dp))
                            }
                        }
                    }
                }
            }

            item {
                Button(onClick = { holderPickerFor = -1 }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) { Text("＋ Добавить инструмент") }
            }
        }
    }
}

// ───────────────────────────── Страница 3: Схема ─────────────────────────────

@Composable
private fun PageScheme(
    session: CamSession,
    applicable: List<com.example.techcalc.cam.core.ApplicableStrategy>,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RowSwitchRow("Режим схема + техники", session.schemeMode) { session.schemeMode = it }
                Text("Пресеты", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PresetCatalog.all().forEach { preset ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                session.schemeMode = true
                                session.selectedSchemeId = preset.schemeId
                                session.selectedTechniqueIds = preset.techniqueIds.toSet()
                            },
                            label = { Text(preset.displayName) },
                        )
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (session.schemeMode) {
                    Text("Схема съёма", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Сверление и циклы G81–G89 — на вкладке «Параметры».",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SchemeRegistry.default().all()
                        .filterNot { it.applicableTo.contains(OperationType.Drilling) }
                        .forEach { scheme ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected = session.selectedSchemeId == scheme.id, onClick = { session.selectedSchemeId = scheme.id }),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            androidx.compose.material3.RadioButton(
                                selected = session.selectedSchemeId == scheme.id,
                                onClick = { session.selectedSchemeId = scheme.id },
                            )
                            Text(scheme.displayName, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text("Техники: ${session.selectedTechniqueIds.size} выбрано", style = MaterialTheme.typography.labelMedium)
                } else {
                    Text("Стратегии", style = MaterialTheme.typography.labelLarge)
                    applicable.forEach { item ->
                        val key = item.strategy.key
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected = session.selectedStrategyKey == key, onClick = { session.selectedStrategyKey = key }),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            androidx.compose.material3.RadioButton(
                                selected = session.selectedStrategyKey == key,
                                onClick = { session.selectedStrategyKey = key },
                            )
                            Text(item.strategy.displayName, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

// ───────────────────────────── Страница 4: Параметры ─────────────────────────────

@Composable
private fun PageParams(
    session: CamSession,
    wizardData: WizardData,
    cuttingTools: CuttingToolRepository,
    onAddCuttingTool: () -> Unit,
    onRemoveCuttingTool: (String) -> Unit,
    onEditCuttingModes: () -> Unit,
    onDrillingCycles: () -> Unit,
    onEditMCodes: () -> Unit,
    onEditMilling: () -> Unit,
    onEditParam: (String) -> Unit,
    onG74Swap: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Режимы резания", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                InfoRow("Vc", "${"%.1f".format(wizardData.cutting.speed)} м/мин")
                InfoRow("t", "${"%.3f".format(wizardData.cutting.depth)} мм")
                InfoRow("S", "${"%.3f".format(wizardData.cutting.feed)} мм/об")
                InfoRow("n", "${"%.0f".format(wizardData.cutting.rpm)} об/мин")
                OutlinedButton(onClick = onEditCuttingModes, modifier = Modifier.fillMaxWidth()) {
                    Text("✏ Изменить режимы резания")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Форма вывода", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Циклы — стойка сама выполняет G71/G75/G83 (короткая УП). " +
                            "Перемещения — каждый проход отдельным G0/G1 (длиннее, нагляднее). " +
                            "Авто — выбор по операции и техникам.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val forms = listOf<Pair<String, OutputMode?>>(
                        "Авто" to null,
                        "Циклы" to OutputMode.Cycles,
                        "Перемещения" to OutputMode.Expanded,
                        "G90" to OutputMode.Series90,
                        "G92" to OutputMode.Series92,
                    )
                    forms.forEach { (label, mode) ->
                        FilterChip(selected = session.outputMode == mode, onClick = { session.outputMode = mode }, label = { Text(label) })
                    }
                }
                RowSwitchRow("Нумерация кадров (N)", session.numberFrames) { session.numberFrames = it }
                RowSwitchRow("Сокращать перемещения", session.optimizeMoves) { session.optimizeMoves = it }
            }
        }

        // Высота отскока — ТОЛЬКО для превью симуляции, G-код не меняется.
        val retractSpecList = TechniqueRegistry.default()
            .getById(SimulationPassTransformer.RETRACT_TECHNIQUE_ID)?.parameterSpec.orEmpty()
        val heightSpec = retractSpecList.firstOrNull { it.key == "height" }
        if (heightSpec != null) {
            val retractOn = session.schemeMode &&
                    SimulationPassTransformer.RETRACT_TECHNIQUE_ID in session.selectedTechniqueIds
            val autoHeight = session.overrides["height"] ?: heightSpec.default
            val effective = session.retractHeightOverride ?: autoHeight
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Высота отскока", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            (if (session.retractHeightOverride == null) "авто · " else "") +
                                    String.format(java.util.Locale.US, "%.2f мм", effective),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    if (session.retractHeightOverride != null) {
                        TextButton(onClick = { session.retractHeightOverride = null }) { Text("Авто") }
                    }
                    Slider(
                        value = effective.toFloat(),
                        onValueChange = { session.retractHeightOverride = it.toDouble() },
                        valueRange = (heightSpec.min ?: 0.05).toFloat()..(heightSpec.max ?: 10.0).toFloat(),
                        enabled = retractOn,
                        modifier = Modifier.fillMaxWidth().height(24.dp),
                    )
                    Text(
                        if (retractOn)
                            "Меняет только картинку симуляции. G-код обновится по кнопке «Сгенерировать G-код»."
                        else
                            "Техника «Отскок с углом» не включена (вкладка «Инструмент» → «Технологии»).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Коррекция радиуса", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                RowSwitchRow("Коррекция R (G41/G42)", session.useCompensation) { session.useCompensation = it }
                Text(
                    "G42 — наружная обточка, G41 — расточка (резец слева от пути).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (session.useCompensation) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = session.compDirectionText == "G41",
                            onClick = { session.compDirectionText = "G41" },
                            label = { Text("G41") },
                        )
                        FilterChip(
                            selected = session.compDirectionText == "G42",
                            onClick = { session.compDirectionText = "G42" },
                            label = { Text("G42") },
                        )
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Сверлильные циклы G81–G89", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Выбор цикла для отверстий CAD и осевого отверстия.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onDrillingCycles, modifier = Modifier.fillMaxWidth()) { Text("Выбрать сверлильный цикл") }
            }
        }

        val spec = if (session.schemeMode) {
            SchemeRegistry.default().getById(session.selectedSchemeId ?: "")?.parameterSpec
        } else {
            StrategyRegistry.default().getById(session.selectedStrategyKey ?: "")?.parameterSpec
        }
        if (!spec.isNullOrEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Параметры схемы", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { session.overrides = emptyMap() }) { Text("Сбросить") }
                    }
                    spec.forEach { s ->
                        val v = session.overrides[s.key] ?: s.default
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                s.displayName + ": " + (if (s.kind == ParamKind.Boolean) (if (v > 0.5) "да" else "нет") else String.format(java.util.Locale.US, "%.3f", v) + " " + s.unit),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { onEditParam(s.key) }) { Text("Изменить") }
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Станок", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = onEditMCodes, modifier = Modifier.fillMaxWidth()) { Text("M-коды станка") }
                Text(
                    "У каждой стойки свои M-коды (шпиндель, СОЖ). Значения хранятся в профиле станка.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                RowSwitchRow(
                    "G74: поменять P/Q (торцевая канавка)",
                    wizardData.currentProfile?.g74SwapPq == true,
                ) { on -> onG74Swap(on) }
                Text(
                    "По умолчанию P — шаг по X, Q — пек по Z. Включите, если ваша стойка читает наоборот.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Полярная фрезеровка (задел)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "S, F контура, глубина/шаг Z, F врезания, ⌀ фрезы. Генерация будет добавлена позже — значения сохраняются.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onEditMilling, modifier = Modifier.fillMaxWidth()) { Text("Настроить фрезеровку") }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Осевой инструмент: ${cuttingTools.all().size}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Button(onClick = onAddCuttingTool) { Text("＋") }
                }
                cuttingTools.all().forEach { tool ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(tool.name, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { onRemoveCuttingTool(tool.id) }) { Text("✕") }
                    }
                }
            }
        }
    }
}

// ───────────────────────────── Страница 5: Код ─────────────────────────────

@Composable
private fun PageCode(
    session: CamSession,
    wizardData: WizardData,
    simPasses: List<com.example.techcalc.cam.core.Pass>,
    moves: List<com.example.techcalc.cam.sim.SimMove>,
    frame: Int?,
    playing: Boolean,
    speed: Float,
    edgeOffsetX: Double,
    edgeOffsetZ: Double,
    noseRadius: Double,
    toolPosition: com.example.techcalc.cam.core.ToolPosition,
    onGenerate: () -> Unit,
    onCopy: () -> Unit,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onStep: (Int) -> Unit,
    onScrub: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
) {
    val lastFrame = (moves.size - 1).coerceAtLeast(0)
    val finished = moves.isNotEmpty() && frame != null && frame >= lastFrame
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onGenerate,
                modifier = Modifier.weight(1f),
            ) { Text("Сгенерировать G-код", maxLines = 1) }
            OutlinedButton(
                enabled = session.gcode.isNotBlank(),
                onClick = onCopy,
                modifier = Modifier.weight(1f),
            ) { Text("Копировать", maxLines = 1) }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Журнал", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (session.messages.isEmpty()) {
                    Text("Сгенерируйте УП, чтобы увидеть проверки и время цикла.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    session.messages.forEach { msg ->
                        val isProblem = msg.startsWith("DANGER") || msg.startsWith("INVALID") || msg.startsWith("Ошибка")
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (session.gcode.isNotBlank()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Симуляция", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    CamToolpathView(
                        passes = simPasses,
                        stockDiameter = wizardData.workpiece.outerDiameter,
                        length = wizardData.workpiece.length,
                        frame = frame,
                        edgeOffsetX = edgeOffsetX,
                        edgeOffsetZ = edgeOffsetZ,
                        noseRadius = noseRadius,
                        toolPosition = toolPosition,
                        isG42 = session.compDirectionText == "G42",
                        modifier = Modifier.fillMaxWidth().height(180.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(selected = false, onClick = onPlayPause, label = { Text(if (playing) "⏸" else "▶", fontSize = 11.sp) })
                        FilterChip(selected = false, onClick = onStop, label = { Text("⏹", fontSize = 11.sp) })
                        FilterChip(selected = false, onClick = { onScrub(0) }, label = { Text("⏮", fontSize = 11.sp) })
                        FilterChip(selected = false, onClick = { onStep(-1) }, label = { Text("◀", fontSize = 11.sp) })
                        FilterChip(selected = false, onClick = { onStep(1) }, label = { Text("▶", fontSize = 11.sp) })
                    }
                    Slider(
                        value = (frame ?: 0).toFloat(),
                        onValueChange = { onScrub(it.toInt()) },
                        valueRange = 0f..lastFrame.toFloat().coerceAtLeast(1f),
                        modifier = Modifier.fillMaxWidth().height(20.dp),
                    )
                    Text(
                        if (frame == null)
                            "Пунктир — траектория УП. ▶ — начать симуляцию."
                        else
                            "Бледное — вся траектория, яркое — пройденный след.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf(1f, 2f, 5f, 10f).forEach { s ->
                            Text(
                                "×${s.toInt()}",
                                fontSize = 10.sp,
                                fontWeight = if (speed == s) FontWeight.Bold else FontWeight.Normal,
                                color = if (speed == s) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clickable { onSpeed(s) }
                                    .padding(horizontal = 1.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (finished) {
                        Text(
                            "Симуляция завершена — можно перемотать и рассмотреть любой участок.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("G-код", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        gcodePreview(session.gcode),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                    )
                }
            }
        }
    }
}

// ───────────────────────────── Общее ─────────────────────────────

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}

private fun gcodePreview(code: String, maxLines: Int = 60): String =
    code.lines().take(maxLines).joinToString("\n")

/** Симметричная строка «подпись слева — переключатель справа». */
@Composable
private fun RowSwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
            color = if (enabled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
        )
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
