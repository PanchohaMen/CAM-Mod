package com.example.techcalc.cam.core

/** Одна цель оптимизации (например Q, стойкость, сила). */
data class Objective(
    val key: String,
    val value: Double,
    val maximize: Boolean = true,
    val weight: Double = 1.0,
)

/** Кандидат с набором целей. */
data class ScoredCandidate<T>(
    val item: T,
    val objectives: List<Objective>,
)

/**
 * Pareto-отбор: убирает кандидатов, которые доминируются другими
 * (по всем целям не лучше и хотя бы по одной хуже).
 */
object ParetoSelector {

    fun <T> front(candidates: List<ScoredCandidate<T>>): List<ScoredCandidate<T>> =
        candidates.filter { c -> candidates.none { other -> other !== c && dominates(other, c) } }

    private fun <T> dominates(a: ScoredCandidate<T>, b: ScoredCandidate<T>): Boolean {
        val mapA = a.objectives.associateBy { it.key }
        val mapB = b.objectives.associateBy { it.key }
        var strictlyBetter = false
        for ((key, ob) in mapB) {
            val oa = mapA[key] ?: continue
            val cmp = compare(oa, ob)
            if (cmp < 0) return false
            if (cmp > 0) strictlyBetter = true
        }
        return strictlyBetter
    }

    /** 1 — a лучше b, -1 — хуже, 0 — равно (с учётом maximize). */
    private fun compare(a: Objective, b: Objective): Int {
        val av = if (a.maximize) a.value else -a.value
        val bv = if (b.maximize) b.value else -b.value
        return when {
            av > bv + 1e-12 -> 1
            av < bv - 1e-12 -> -1
            else -> 0
        }
    }
}
