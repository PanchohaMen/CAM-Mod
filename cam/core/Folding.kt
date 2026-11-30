package com.example.techcalc.cam.core

import com.example.techcalc.cam.techniques.AngledExitTechnique
import com.example.techcalc.cam.techniques.DwellChipTechnique
import com.example.techcalc.cam.techniques.PeckRetractTechnique
import com.example.techcalc.cam.techniques.VariablePeckTechnique
import com.example.techcalc.cam.techniques.MicroReverseTechnique
import com.example.techcalc.cam.techniques.ChipFlowTechnique
import com.example.techcalc.cam.techniques.AlternateDirectionTechnique
import com.example.techcalc.cam.techniques.RadialExitTechnique
import com.example.techcalc.cam.techniques.RampEntryTechnique
import com.example.techcalc.cam.techniques.SynchroAccelTechnique
import com.example.techcalc.cam.techniques.AntiBellmouthTechnique
import com.example.techcalc.cam.techniques.OffsetCompTechnique
import com.example.techcalc.cam.techniques.RoughRetractTechnique
import com.example.techcalc.cam.techniques.LfvTechnique
import com.example.techcalc.cam.techniques.FeedForRaTechnique
import com.example.techcalc.cam.techniques.GrooveFeedSplitTechnique
import com.example.techcalc.cam.techniques.PolishPassTechnique
import com.example.techcalc.cam.techniques.SpringPassTechnique
import com.example.techcalc.cam.techniques.SsvTechnique
import com.example.techcalc.cam.techniques.SafeRpmTechnique
import com.example.techcalc.cam.techniques.DeflectionCompTechnique
import com.example.techcalc.cam.techniques.FeedHomogenizationTechnique
import com.example.techcalc.cam.techniques.TrapezoidalEntryTechnique

/**
 * T5: решение о свёртке операции в форму вывода (цикл).
 *
 * Свёртка разрешена, только если КАЖДАЯ техника выражается в цикле
 * нативно или через контур (BAKED). Если хоть одна требует expansion —
 * фиксируем причину и отказываемся от цикла (простые перемещения).
 */
data class FoldDecision(
    val cycle: String?,
    val level: SupportLevel,
    val reason: String,
    val blockedBy: List<String>,
    val estimatedBlocks: Int,
) {
    val isCycle: Boolean get() = cycle != null
}

object CycleFolder {

    fun fold(
        passes: List<Pass>,
        techniques: List<Technique<*>>,
        candidates: List<String>,
    ): FoldDecision {
        val reasons = mutableMapOf<String, List<String>>()

        for (cycle in candidates) {
            val blocked = techniques
                .filter { (it.cycleSupport[cycle] ?: SupportLevel.EXPAND_ONLY) == SupportLevel.EXPAND_ONLY }
                .map { it.id }

            if (blocked.isEmpty()) {
                val levels = techniques.mapNotNull { it.cycleSupport[cycle] }
                val level = levels.maxByOrNull { it.ordinal } ?: SupportLevel.NATIVE
                return FoldDecision(
                    cycle = cycle,
                    level = level,
                    reason = "Все техники точно отображаются в $cycle",
                    blockedBy = emptyList(),
                    estimatedBlocks = estimateBlocks(passes, cycle),
                )
            }
            reasons[cycle] = blocked
        }

        val all = reasons.values.flatten().distinct()
        return FoldDecision(
            cycle = null,
            level = SupportLevel.EXPAND_ONLY,
            reason = "Ни один цикл не вмещает выбранные техники — простые перемещения",
            blockedBy = all,
            estimatedBlocks = passes.size.coerceAtLeast(1),
        )
    }

    private fun estimateBlocks(passes: List<Pass>, cycle: String): Int = when (cycle) {
        "G71", "G70", "G72" -> passes.count { it.isProfile }.coerceAtLeast(2) + 4
        else -> passes.size.coerceAtLeast(1)
    }
}

/**
 * Набор техник по умолчанию в порядке применения фаз:
 * ENTRY → CHIP → RETRACT → EXIT.
 */
object DefaultTechniques {
    fun all(): List<Technique<*>> = listOf(
        TrapezoidalEntryTechnique(),
        RampEntryTechnique(),
        SynchroAccelTechnique(),
        AntiBellmouthTechnique(),
        PeckRetractTechnique(),
        VariablePeckTechnique(),
        MicroReverseTechnique(),
        ChipFlowTechnique(),
        AlternateDirectionTechnique(),
        DwellChipTechnique(),
        LfvTechnique(),
        RoughRetractTechnique(),
        AngledExitTechnique(),
        RadialExitTechnique(),
        SsvTechnique(),
        SafeRpmTechnique(),
        DeflectionCompTechnique(),
        FeedHomogenizationTechnique(),
        SpringPassTechnique(),
        PolishPassTechnique(),
        FeedForRaTechnique(),
        GrooveFeedSplitTechnique(),
        OffsetCompTechnique(),
    )
}
