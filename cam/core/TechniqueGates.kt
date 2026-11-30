package com.example.techcalc.cam.core

import com.example.techcalc.cam.CamContext

/**
 * Гейты техник: декларативная применимость + конфликты.
 *
 * Заменяет прежние «мёртвые» механизмы:
 *   • `Technique.conflictsWith` / `SchemeEngine.hasConflict` (объявлены, но не вызывались);
 *   • `Technique.statusHint` (только подсказка в UI, не гейт).
 *
 * Используется панелью CAM:
 *   • до генерации — [conflicts] (отказ с именами конфликтующих);
 *   • после генерации — [blocked] (причины, по которым техника не применена).
 *   • в UI (TechniquesDialog) — [evaluate] для подсветки/отключения.
 */
object TechniqueGates {

    /** Оценка одной техники с её результатом применимости. */
    data class Binding(val technique: Technique<*>, val result: ApplicabilityResult)

    /** Оценить все техники в данном контексте. */
    fun evaluate(selected: List<Technique<*>>, ctx: CamContext): List<Binding> =
        selected.map { it to it.applicabilityDefault(ctx) }
            .map { (t, r) -> Binding(t, r) }

    /** Пары неприменимых техник: id → причина. */
    fun blocked(selected: List<Technique<*>>, ctx: CamContext): List<Pair<String, String>> =
        evaluate(selected, ctx)
            .mapNotNull { b ->
                val r = b.result
                if (r is ApplicabilityResult.NotApplicable) b.technique.id to r.reason else null
            }

    /**
     * Пары конфликтующих техник (по `conflictsWith`, симметрично, без дублей).
     * Возвращает список (idA, idB) в порядке выбора.
     */
    fun conflicts(selected: List<Technique<*>>): List<Pair<String, String>> {
        val ids = selected.map { it.id }.toSet()
        val out = mutableListOf<Pair<String, String>>()
        for (t in selected) {
            for (other in t.conflictsWith) {
                if (other in ids && other != t.id) {
                    // Добавляем один раз в каноническом порядке.
                    val pair = if (t.id < other) t.id to other else other to t.id
                    if (pair !in out) out += pair
                }
            }
        }
        return out
    }
}
