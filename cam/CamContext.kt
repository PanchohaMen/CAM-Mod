package com.example.techcalc.cam

import com.example.techcalc.*
import com.example.techcalc.cam.core.CamContour
import com.example.techcalc.cam.core.ToolAssembly
import com.example.techcalc.cam.core.buildToolAssembly
import com.example.techcalc.cam.core.toCamContour
import com.example.techcalc.contour_editor.Contour
import com.example.techcalc.cam.core.Capabilities as CamCapabilities
import com.example.techcalc.cam.core.CycleSettings
import com.example.techcalc.cam.core.Defaults as CamDefaults
import com.example.techcalc.cam.core.MCodedef
import com.example.techcalc.cam.core.MCodeGroup
import com.example.techcalc.cam.core.MachineProfile as CamMachineProfile
import com.example.techcalc.cam.core.OutputMode as CamOutputMode
import com.example.techcalc.cam.core.Plane as CamPlane
import kotlin.math.abs

/**
 * Контекст CAM-генерации — объединённый срез данных для генератора G-кода.
 *
 * Объединяет:
 *   • WizardData — заполненные пользователем данные (материал, заготовка, инструмент, режимы)
 *   • MachineProfile — станок, патрон, кулачки
 *   • MachineCapabilities — M-коды, осевая конфигурация, контроллер
 *   • Результаты расчётов — силы, вибрации, деформации (для валидации CAM)
 *
 * Создаётся перед генерацией G-кода, передаётся в NCGenerator.
 * Не мутируется — immutable snapshot.
 */
data class CamContext(
    // ─── Входные данные пользователя ───
    val material: Material,
    val workpiece: Workpiece,
    val tool: Tool,
    val cutting: Cutting,
    val safety: Safety,

    // ─── Станок и оснастка ───
    val profile: MachineProfile,
    val machine: Machine,
    val chuck: Chuck,
    val jaw: Jaw,
    val capabilities: MachineCapabilities,
    /** Профиль станка для постпроцессора: M-коды, циклы, лимиты */
    val camProfile: CamMachineProfile,

    // ─── Результаты расчётов ───
    val forceResult: ForceResult?,
    val gripResult: GripResult?,
    val deformResult: DeformResult?,
    val toolDeflectionResult: ToolDeflectionResult?,
    val vibrationResult: VibrationResult?,
    val validationResult: ValidationResult?,
    val roughnessResult: RoughnessResult?,

    // ─── CAM-контекст (из WizardData) ───
    val strategy: String?,
    val machineProfileId: String?,

    // ─── Метаданные ───
    val generatedAt: Long? = null,

    // ─── Геометрия детали ───
    /** Контур детали из CAD (null — точение по заготовке, без контура). */
    val contour: CamContour? = null,

    /** Инструментальная сборка — стратегии читают геометрию пластины (W/R1/R2/CDX). */
    val toolAssembly: ToolAssembly? = null,

    /**
     * Стартовая точка операции (радиус X, Z). Если null — подъезд трактуется как
     * no-op из безопасной точки (уже в безопасности). Источник: конец предыдущей
     * операции / позиция смены инструмента.
     */
    val startPoint: com.example.techcalc.cam.core.Point? = null,

    /** Припуск по торцу Z0 (единственный источник — настройки CAD). */
    val faceAllowance: Double = 0.0,

    /** Отверстия из CAD — для сверлильных циклов (G81–G89). */
    val holes: List<com.example.techcalc.cam.core.HoleSpec> = emptyList(),
) {
    /** Номер заготовки из профиля */
    val programNumber: Int
        get() = (generatedAt ?: System.currentTimeMillis()).toInt() and 0xFFFF

    /** Имя детали — из имени профиля */
    val partName: String
        get() = profile.name

    /** Ревизия — версия контекста */
    val revision: String
        get() = "1.0"

    /** Дата генерации в формате для заголовка программы */
    val date: String
        get() = if (generatedAt != null) {
            java.time.Instant.ofEpochMilli(generatedAt)
                .atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))
        } else {
            java.time.LocalDate.now().toString()
        }

    /** Есть ли критические ошибки валидации */
    val hasCriticalValidation: Boolean
        get() = validationResult?.verdict?.let { it == Severity.DANGER } == true

    /** Максимальная сила резания (для проверки мощности станка) */
    val maxCuttingForce: Double
        get() = forceResult?.let { f ->
            maxOf(abs(f.fc), abs(f.ft), abs(f.ff))
        } ?: 0.0

    /** Максимальный крутящий момент на шпинделе */
    val spindleTorque: Double
        get() = forceResult?.let { f ->
            val D = workpiece.outerDiameter
            if (D > 0) f.ft * D / 2000.0 else 0.0  // Н·м
        } ?: 0.0

    /** Хватает ли мощности станка */
    val hasEnoughPower: Boolean
        get() {
            val torqueNm = spindleTorque
            if (torqueNm <= 0) return true
            return machine.canUseTorque(torqueNm)
        }

    /** Хватает ли жёсткости патрона */
    val gripIsSafe: Boolean
        get() = gripResult?.verdict?.let { it != Severity.DANGER } == true

    /** Хватает ли жёсткости заготовки */
    val workpieceIsStable: Boolean
        get() = deformResult?.let { d ->
            d.isElastic && (d.verdict != Severity.DANGER)
        } ?: true
}

/**
 * Создать CamContext из WizardData.
 *
 * Требует, чтобы все результаты расчётов были уже заполнены.
 */
fun WizardData.toCamContext(
    capabilities: MachineCapabilities = MachineCapabilitiesFactory.fanuc0iTfPlus(),
    contour: Contour? = null,
    faceAllowanceOverride: Double? = null,
    holes: List<com.example.techcalc.cam.core.HoleSpec> = emptyList(),
): CamContext {
    return CamContext(
        material = material,
        workpiece = workpiece,
        tool = tool,
        cutting = cutting,
        safety = safety,
        profile = currentProfile ?: MachineProfile.fromMachine(Machine.defaultMachine()),
        machine = machine,
        chuck = chuck,
        jaw = jaw,
        capabilities = capabilities,
        camProfile = capabilities.toCamMachineProfile(
            id = camMachineProfileId ?: machine.name,
            machine = machine,
            mCodeOverrides = (currentProfile ?: MachineProfile.fromMachine(Machine.defaultMachine())).mCodeOverrides,
            g74SwapPq = (currentProfile ?: MachineProfile.fromMachine(Machine.defaultMachine())).g74SwapPq,
        ),
        forceResult = forceResult,
        gripResult = gripResult,
        deformResult = deformResult,
        toolDeflectionResult = toolDeflectionResult,
        vibrationResult = vibrationResult,
        validationResult = validationResult,
        roughnessResult = roughnessResult,
        strategy = camStrategy,
        machineProfileId = camMachineProfileId,
        generatedAt = camGeneratedAt,
        contour = contour?.toCamContour(),
        toolAssembly = currentHolder?.let { h -> currentInsert?.let { i -> buildToolAssembly(h, i) } },
        faceAllowance = faceAllowanceOverride ?: workpiece.faceAllowance,
        holes = holes,
    )
}

/**
 * Мост root MachineCapabilities → cam.core.MachineProfile.
 *
 * Собирает M-коды и лимиты станка из единого источника возможностей,
 * чтобы стратегии (через CamContext) и постпроцессор (NCGenerator)
 * работали с одним и тем же описанием станка.
 */
fun MachineCapabilities.toCamMachineProfile(
    id: String,
    machine: Machine,
    outputMode: CamOutputMode = CamOutputMode.Auto,
    mCodeOverrides: Map<String, String> = emptyMap(),
    g74SwapPq: Boolean = false,
): CamMachineProfile {
    val baseCodes = buildList {
        add(MCodedef(code = spindleCw, name = "Шпиндель вперёд", group = MCodeGroup.SpindleForward))
        add(MCodedef(code = spindleCcw, name = "Шпиндель назад", group = MCodeGroup.SpindleReverse))
        add(MCodedef(code = spindleOff, name = "Шпиндель стоп", group = MCodeGroup.SpindleOff))
        add(MCodedef(code = coolantFlood, name = "СОЖ №1 (полив)", group = MCodeGroup.CoolantFlood))
        add(MCodedef(code = coolantThrough, name = "СОЖ №2", group = MCodeGroup.CoolantFlood2))
        add(MCodedef(code = coolantOff, name = "СОЖ выкл", group = MCodeGroup.CoolantOff))
        // Остальные группы каталога — из значений по умолчанию.
        val present = setOf(
            MCodeGroup.SpindleForward, MCodeGroup.SpindleReverse, MCodeGroup.SpindleOff,
            MCodeGroup.CoolantFlood, MCodeGroup.CoolantFlood2, MCodeGroup.CoolantOff,
        )
        MCodeGroup.entries.filterNot { it in present }.forEach { g ->
            add(MCodedef(code = g.defaultCode, name = g.displayName, group = g))
        }
    }
    val mCodes = baseCodes.map { def ->
        val override = mCodeOverrides[def.group.key]?.takeIf { it.isNotBlank() }
        if (override != null) def.copy(code = override) else def
    }

    return CamMachineProfile(
        id = id,
        vendor = machine.series,
        controller = controller,
        mCodes = mCodes,
        capabilities = CamCapabilities(
            cAxis = hasCAxis,
            subSpindle = hasSubSpindle,
            liveTooling = hasLiveTooling,
            manualGuideI = manualGuideI,
            supportsNegativeX = supportsNegativeX,
            maxRPM = machine.spindleSpeedMax.toInt(),
            maxRapid = maxOf(machine.xRapid, machine.zRapid) * 1000.0,
            defaultPlane = CamPlane.XZ,
        ),
        cycles = CycleSettings(outputMode = outputMode, g74SwapPq = g74SwapPq),
        defaults = CamDefaults(outputMode = outputMode),
    )
}
