package com.example.techcalc.cam.validation

import com.example.techcalc.Severity
import com.example.techcalc.cam.core.ValidationIssue

/**
 * Результат валидации NC-программы.
 *
 * Использует ЕДИНЫЙ Severity (root enum: OK / WARNING / DANGER / INVALID)
 * и единый ValidationIssue из cam.core. Локальные дубли удалены.
 */
data class ValidationResult(
    /** Безопасна ли программа (нет DANGER/INVALID) */
    val isSafe: Boolean,
    /** Список найденных проблем */
    val issues: List<ValidationIssue>,
) {
    /** Есть ли блокирующая проблема */
    val hasDanger: Boolean
        get() = issues.any { it.severity == Severity.DANGER || it.severity == Severity.INVALID }

    /** Есть ли предупреждения */
    val hasWarnings: Boolean
        get() = issues.any { it.severity == Severity.WARNING }
}
