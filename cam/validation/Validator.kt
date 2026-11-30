package com.example.techcalc.cam.validation

import com.example.techcalc.cam.core.*
import com.example.techcalc.Severity
import com.example.techcalc.cam.nc.NCProgram

/**
 * Валидатор NC-программы.
 * Проверяет безопасность программы на основе профиля станка и карты наладки.
 */
class Validator(
    private val profile: MachineProfile,
    private val setupSheet: SetupSheet,
) {

    /**
     * Валидировать NC-программу.
     *
     * @param program программа для проверки
     * @return результат валидации
     */
    fun validate(program: NCProgram): ValidationResult {
        val issues = mutableListOf<ValidationIssue>()

        // 1. Проверка максимальных оборотов
        checkMaxRPM(program, issues)

        // 2. Проверка максимальной подачи
        checkMaxFeed(program, issues)

        // 3. Проверка длины программы
        checkProgramLength(program, issues)

        // 4. Проверка памяти программы
        checkProgramMemory(program, issues)

        // 5. Проверка M-кодов
        checkMCodes(program, issues)

        // 6. Проверка безопасных отводов
        checkSafeRetracts(program, issues)

        // 7. Проверка СОЖ перед резанием
        checkCoolantBeforeCutting(program, issues)

        // 8. Проверка инструментов
        checkTools(program, issues)

        val isSafe = issues.none { it.severity == Severity.DANGER || it.severity == Severity.INVALID }

        return ValidationResult(isSafe, issues)
    }

    private fun checkMaxRPM(program: NCProgram, issues: MutableList<ValidationIssue>) {
        val maxRPM = profile.capabilities.maxRPM
        for (frame in program.frames) {
            val line = frame.line
            // S в режиме G96 — это скорость резания (м/мин), а не обороты.
            if (line.contains("G96")) continue
            val rpmMatch = Regex("""S(\d+(?:\.\d+)?)""").find(line) ?: continue
            val rpm = rpmMatch.groupValues[1].toDoubleOrNull() ?: continue
            if (rpm > maxRPM) {
                issues.add(
                    ValidationIssue(
                        severity = Severity.DANGER,
                        message = "Обороты $rpm превышают максимум станка ($maxRPM об/мин)"
                    )
                )
            }
        }
    }

    private fun checkMaxFeed(program: NCProgram, issues: MutableList<ValidationIssue>) {
        val maxFeed = profile.capabilities.maxFeed
        for (frame in program.frames) {
            val line = frame.line
            // F в мм/мин сравниваем с maxFeed только в режиме G94.
            // В G95 (мм/об) для сравнения нужны обороты участка — их здесь нет.
            if (!line.contains("G94")) continue
            val feed = Regex("""F([\d.]+)""").find(line)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            if (feed > maxFeed) {
                issues.add(
                    ValidationIssue(
                        severity = Severity.WARNING,
                        message = "Подача ${"%.2f".format(feed)} мм/мин превышает максимум станка ($maxFeed мм/мин)"
                    )
                )
            }
        }
    }

    private fun checkProgramLength(program: NCProgram, issues: MutableList<ValidationIssue>) {
        val maxBlocks = profile.capabilities.maxProgramBlocks
        if (program.frames.size > maxBlocks) {
            issues.add(
                ValidationIssue(
                    severity = Severity.DANGER,
                    message = "Длина программы ${program.frames.size} блоков превышает максимум ($maxBlocks)"
                )
            )
        }
    }

    private fun checkProgramMemory(program: NCProgram, issues: MutableList<ValidationIssue>) {
        val maxMemoryKB = profile.capabilities.programMemoryKB
        val programSize = program.frames.joinToString("\n").length / 1024.0
        if (programSize > maxMemoryKB) {
            issues.add(
                ValidationIssue(
                    severity = Severity.WARNING,
                    message = "Размер программы ${"%.1f".format(programSize)} КБ превышает память станка ($maxMemoryKB КБ)"
                )
            )
        }
    }

    private fun checkMCodes(program: NCProgram, issues: MutableList<ValidationIssue>) {
        // Проверяем, что все используемые M-коды определены в профиле
        val usedMCodes = mutableSetOf<String>()
        val mRegex = Regex("""\bM(\d{2,3})\b""")
        for (frame in program.frames) {
            for (match in mRegex.findAll(frame.line)) {
                usedMCodes.add("M" + match.groupValues[1])
            }
        }

        for (mCode in usedMCodes) {
            val defined = profile.mCodes.any { it.code.equals(mCode, ignoreCase = true) }
            if (!defined) {
                issues.add(
                    ValidationIssue(
                        severity = Severity.WARNING,
                        message = "M-код $mCode не определён в профиле станка"
                    )
                )
            }
        }
    }

    private fun checkSafeRetracts(program: NCProgram, issues: MutableList<ValidationIssue>) {
        // Проверяем, что есть безопасные отводы перед сменой инструмента
        for (i in 0 until program.frames.size - 1) {
            val current = program.frames[i].line
            val next = program.frames[i + 1].line

            // Если следующий кадр — смена инструмента (T-код), должен быть отвод
            if (next.contains("T") && next.contains("M06")) {
                if (!current.contains("G28") && !current.contains("G53")) {
                    issues.add(
                        ValidationIssue(
                            severity = Severity.WARNING,
                            message = "Перед сменой инструмента нет безопасного отвода"
                        )
                    )
                }
            }
        }
    }

    private fun checkCoolantBeforeCutting(program: NCProgram, issues: MutableList<ValidationIssue>) {
        // Проверяем, что СОЖ включена перед резанием
        val coolantCodes = profile.mCodes
            .filter {
                it.group.category == MCodeCategory.COOLANT &&
                        it.group != MCodeGroup.CoolantOff
            }
            .map { it.code }
        var coolantOn = false
        for (frame in program.frames) {
            val line = frame.line
            if (coolantCodes.any { line.contains(it) }) {
                coolantOn = true
            }
            if (line.contains("G01") && !coolantOn) {
                issues.add(
                    ValidationIssue(
                        severity = Severity.WARNING,
                        message = "Резание начато без включения СОЖ"
                    )
                )
                break
            }
        }
    }

    private fun checkTools(program: NCProgram, issues: MutableList<ValidationIssue>) {
        // Проверяем, что все используемые инструменты есть в карте наладки
        val setupToolIds = setupSheet.tools.map { it.assemblyId }.toSet()
        val toolAssemblyId = program.tool.id
        if (toolAssemblyId !in setupToolIds) {
            issues.add(
                ValidationIssue(
                    severity = Severity.WARNING,
                    message = "Инструмент $toolAssemblyId не найден в карте наладки"
                )
            )
        }

        // Проверка позиции в револьвере
        val turretPos = program.tool.turretPosition
        if (turretPos < 1 || turretPos > 8) {
            issues.add(
                ValidationIssue(
                    severity = Severity.DANGER,
                    message = "Позиция револьвера $turretPos вне диапазона (1-8)"
                )
            )
        }
    }
}
