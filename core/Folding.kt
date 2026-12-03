package com.example.techcalc.cam.core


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

// DefaultTechniques удалён — используйте TechniqueRegistry.default().all()
