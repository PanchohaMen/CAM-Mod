package com.example.techcalc.cam.core

/**
 * Сводка техник по фазам обработки — для визуализации в UI.
 *
 * Фазы идут в технологическом порядке ([SchemeEngine.phaseOrder]):
 * вход → стружка → отскок → выход → стабилизация → качество.
 * THREAD/AUX показываются отдельно/нейтрально и в сводку фаз не входят.
 */
object TechniquePhaseSummary {

    val phases: List<TechniqueGroup> = listOf(
        TechniqueGroup.ENTRY,
        TechniqueGroup.CHIP,
        TechniqueGroup.RETRACT,
        TechniqueGroup.EXIT,
        TechniqueGroup.STAB,
        TechniqueGroup.QUAL,
    )

    /** Сколько техник каждой фазы выбрано. */
    fun counts(
        techniques: List<Technique<*>>,
        selectedIds: Set<String>,
    ): Map<TechniqueGroup, Int> = phases.associateWith { group ->
        techniques.count { it.group == group && it.id in selectedIds }
    }

    /** Короткая подпись фазы для бейджа. */
    fun label(group: TechniqueGroup): String = when (group) {
        TechniqueGroup.ENTRY -> "Вход"
        TechniqueGroup.CHIP -> "Стружка"
        TechniqueGroup.RETRACT -> "Отскок"
        TechniqueGroup.EXIT -> "Выход"
        TechniqueGroup.STAB -> "Стабилизация"
        TechniqueGroup.QUAL -> "Качество"
        TechniqueGroup.THREAD -> "Резьба"
        TechniqueGroup.AUX -> "Вспомогательное"
    }
}
