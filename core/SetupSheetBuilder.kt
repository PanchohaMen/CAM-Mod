package com.example.techcalc.cam.core

import com.example.techcalc.MachineProfile
import com.example.techcalc.Workpiece
import java.time.LocalDate

/**
 * Построить карту наладки из root-профиля станка и заготовки.
 *
 * CAM не может работать без SetupSheet, а мастер хранит лишь MachineProfile
 * и Workpiece — поэтому собираем документ здесь, единообразно.
 */
fun buildSetupSheet(
    profile: MachineProfile,
    workpiece: Workpiece,
    partName: String = profile.name,
    programNumber: Int = 1000,
    revision: Int = 1,
    tool: ToolAssembly? = null,
    useToolCompensation: Boolean = false,
    compensationSide: CompensationSide = CompensationSide.Right,
): SetupSheet {
    val tools = tool?.let {
        listOf(
            SetupTool(
                turretPosition = it.turretPosition,
                assemblyId = it.id,
                label = it.holder.description,
                gaugeLength = it.holder.gaugeLength,
                offsetNo = it.geometryOffset ?: it.turretPosition,
                wearOffsetNo = it.wearOffset ?: ((it.geometryOffset ?: it.turretPosition) + 10),
                noseRadius = it.insert.cornerRadius,
                minBore = it.holder.minBore,
                maxDia = it.holder.maxDia,
            )
        )
    } ?: emptyList()

    return SetupSheet(
        partName = partName,
        programNumber = programNumber,
        revision = revision,
        date = LocalDate.now().toString(),
        machineProfileId = profile.name,
        useToolCompensation = useToolCompensation,
        compensationSide = compensationSide,
        tools = tools,
        reference = SetupReference(
            workOffset = "G54",
            xReference = "ОСЬ",
            zReference = "ПРАВЫЙ ТОРЕЦ",
        ),
        stock = StockInfo(
            diameter = workpiece.outerDiameter,
            length = workpiece.length,
            kOffset = 0.0,
            innerDiameter = workpiece.innerDiameter.takeIf { it > 0.0 },
            material = "",
        ),
    )
}
