package com.example.techcalc.cam

import com.example.techcalc.WizardData
import com.example.techcalc.cam.core.SetupSheet
import com.example.techcalc.cam.core.ToolAssembly
import com.example.techcalc.cam.nc.NCGenerator
import com.example.techcalc.contour_editor.Contour

/**
 * Точка входа CAM из UI: данные мастера + контур CAD → G-код.
 *
 * Замыкает цепочку: WizardData + Contour → CamContext (с контуром) →
 * StrategyRegistry → NCGenerator → УП. Именно её вызывает панель CAM
 * (кнопка «G-код» на холсте CAD).
 */
fun generateCamProgram(
    wizardData: WizardData,
    contour: Contour?,
    setupSheet: SetupSheet,
    tool: ToolAssembly,
    strategyKey: String = "outer_rough_longitudinal",
    capabilities: MachineCapabilities = MachineCapabilitiesFactory.fanuc0iTfPlus(),
): String {
    val ctx = wizardData.toCamContext(capabilities = capabilities, contour = contour)
    val techCalc = TechCalcCAM.fromContext(ctx, setupSheet)
    val run = techCalc.runStrategy(ctx, strategyKey, tool)
    return NCGenerator(ctx.camProfile, setupSheet).toGCode(run.program)
}
