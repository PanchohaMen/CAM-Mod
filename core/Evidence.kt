package com.example.techcalc.cam.core

/**
 * Доказательство решения (Evidence) — для журнала решений CAM.
 *
 * Каждый выбор (стратегия/техника/режим) должен объяснять, какие метрики
 * проверены, с какими значениями и порогами, из какого источника и версии модели.
 */
data class Evidence(
    /** Метрика: "force", "deflection", "Ra", "bLim", "feedMax", ... */
    val metric: String,
    /** Фактическое значение. */
    val value: Double,
    /** Порог (если применим). */
    val threshold: Double? = null,
    /** Источник: "ForceCalc", "OptimizerCalc", "CamContext", ... */
    val source: String,
    /** Версия модели/каталога. */
    val modelVersion: String,
)

/** Решение по технике с обоснованием. */
sealed class Decision {
    data class Applicable(val evidence: List<Evidence> = emptyList()) : Decision()
    data class NotApplicable(val reason: String, val evidence: List<Evidence> = emptyList()) : Decision()
}
