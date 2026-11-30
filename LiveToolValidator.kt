package com.example.techcalc.cam

import com.example.techcalc.Severity

/**
 * Валидация приводного инструмента (live tooling) для фрезерования на оси C.
 *
 * Проверяет:
 *   • Мощность привода (не должна превышать доступную)
 *   • Обороты привода (в диапазоне станка)
 *   • Момент привода (хватает для операции)
 *   • Охлаждение привода (HPC для тяжёлых операций)
 *
 * Используется стратегиями фрезерования (FaceMillOp, SlotMillOp, ChamferMillOp, HelicalEntry).
 *
 * Примечание: проверка оси C и live tooling требует MachineCapabilities —
 * этот модуль принимает capabilities вместо Machine.
 */
object LiveToolValidator {
    /** Результат валидации приводного инструмента */
    data class Validation(
        val isValid: Boolean,
        val severity: Severity,
        val warnings: List<String> = emptyList(),
        val errors: List<String> = emptyList()
    ) {
        val hasErrors: Boolean get() = errors.isNotEmpty()
        val hasWarnings: Boolean get() = warnings.isNotEmpty()
    }

    /**
     * Валидация приводного инструмента для операции.
     *
     * @param tool инструмент
     * @param capabilities возможности станка (оси C, live tooling, HPC)
     * @param requiredPower требуемая мощность привода (кВт)
     * @param requiredTorque требуемый момент привода (Н·м)
     * @param requiredRpm требуемые обороты привода (об/мин)
     * @param requiresHPC требуется ли HPC для привода
     * @return результат валидации
     */
    fun validate(
        tool: com.example.techcalc.Tool,
        capabilities: com.example.techcalc.cam.MachineCapabilities,
        requiredPower: Double,
        requiredTorque: Double,
        requiredRpm: Double,
        requiresHPC: Boolean = false
    ): Validation {
        val warnings = mutableListOf<String>()
        val errors = mutableListOf<String>()

        // 1. Проверка оси C
        if (!capabilities.hasCAxis) {
            errors.add("Операция требует оси C, но станок её не имеет")
        }

        // 2. Проверка live tooling
        if (!capabilities.hasLiveTooling) {
            errors.add("Операция требует приводного инструмента, но станок его не имеет")
        }

        // 3. Мощность привода
        if (requiredPower > 0.0) {
            if (tool.liveToolPower <= 0.0) {
                warnings.add("Мощность привода не задана в инструменте")
            } else if (requiredPower > tool.liveToolPower) {
                errors.add("Требуемая мощность $requiredPower кВт > привода ${tool.liveToolPower} кВт")
            }
        }

        // 4. Момент привода
        if (requiredTorque > 0.0) {
            if (tool.liveToolTorque <= 0.0) {
                warnings.add("Момент привода не задан в инструменте")
            } else if (requiredTorque > tool.liveToolTorque) {
                errors.add("Требуемый момент $requiredTorque Н·м > привода ${tool.liveToolTorque} Н·м")
            }
        }

        // 5. Обороты привода
        if (requiredRpm > 0.0) {
            if (tool.liveToolRpmMax <= 0.0) {
                warnings.add("Макс. обороты привода не заданы в инструменте")
            } else if (requiredRpm > tool.liveToolRpmMax) {
                errors.add("Требуемые обороты $requiredRpm > привода ${tool.liveToolRpmMax}")
            }
        }

        // 6. Охлаждение привода
        if (requiresHPC && !tool.hasLiveToolCoolant) {
            warnings.add("HPC: у приводного инструмента не отмечено внутреннее охлаждение")
        }

        val severity = when {
            errors.isNotEmpty() -> Severity.DANGER
            warnings.isNotEmpty() -> Severity.WARNING
            else -> Severity.OK
        }

        return Validation(
            isValid = errors.isEmpty(),
            severity = severity,
            warnings = warnings,
            errors = errors
        )
    }

    /**
     * Быстрая валидация: есть ли у станка ось C (по capabilities).
     */
    fun hasCAxis(capabilities: com.example.techcalc.cam.MachineCapabilities): Boolean {
        return capabilities.hasCAxis
    }

    /**
     * Быстрая валидация: есть ли у станка приводной инструмент (по capabilities).
     */
    fun hasLiveTool(capabilities: com.example.techcalc.cam.MachineCapabilities): Boolean {
        return capabilities.hasLiveTooling
    }
}
