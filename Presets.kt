package com.example.techcalc.cam.core

/**
 * T12: стартовый каталог пресетов.
 *
 * Пресет = схема + упорядоченный набор техник. Ссылки проверяются
 * тестом на существование в реестрах.
 */
data class StrategyPreset(
    val id: String,
    val displayName: String,
    val schemeId: String,
    val techniqueIds: List<String>,
)

object PresetCatalog {
    fun all(): List<StrategyPreset> = listOf(
        StrategyPreset("rough_basic", "Черновая продольная, базовая", "long_layers", emptyList()),
        StrategyPreset(
            "rough_edge", "Черновая, защита кромки", "long_layers",
            listOf("e1_trapezoidal_entry", "x2_angled_exit"),
        ),
        StrategyPreset(
            "rough_chip", "Черновая, дробление стружки", "long_layers",
            listOf("c1_peck_full"),
        ),
        StrategyPreset(
            "rough_retract", "Черновая, отскок под углом", "long_layers",
            listOf("retract_angled"),
        ),
        StrategyPreset(
            "rough_ssv", "Черновая, подавление дребезга", "long_layers",
            listOf("s1_ssv"),
        ),
        StrategyPreset(
            "finish_ra", "Чистовая под Ra", "contour_finish",
            listOf("q1_spring_pass"),
        ),
        StrategyPreset(
            "finish_polish", "Чистовая с выглаживанием", "contour_finish",
            listOf("q1_spring_pass", "q3_polish"),
        ),
        StrategyPreset(
            "groove_peck", "Канавка пеками", "long_layers",
            listOf("c1_peck_full"),
        ),
        StrategyPreset("bore_inside_out", "Расточка изнутри-наружу", "bore_inside_out", listOf("e5_anti_bellmouth")),
        StrategyPreset("axial_hole", "Осевое отверстие", "axial_hole", listOf("c4_variable_peck")),
        StrategyPreset("groove_multi", "Канавка G75", "groove_multi_plunge", listOf("q5_groove_feed_split")),
        StrategyPreset("thread_g76", "Резьба G76", "thread_profile", emptyList()),
        StrategyPreset("contour_copy", "Копия контура G73 (поковка)", "contour_copy", emptyList()),
        StrategyPreset("longitudinal_g90", "Продольный цикл G90", "longitudinal_cycle", emptyList()),
        StrategyPreset("face_g94", "Торцевой цикл G94", "face_cycle", emptyList()),
        StrategyPreset("drill_g81", "Сверление G81", "canned_drill", listOf("c4_variable_peck")),
        StrategyPreset("drill_g84", "Метчик G84", "canned_drill", emptyList()),
    )
}
