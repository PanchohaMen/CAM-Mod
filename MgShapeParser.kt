package com.example.techcalc.cam.mgi

import java.util.Locale

/**
 * Коды описания заготовки/детали Manual Guide i (MG-i).
 *
 * G1900–G1976 — блоки определения заготовки для графической симуляции на стойке.
 * Стойка использует их для построения исходного объёма материала, из которого
 * виртуально «вычитается» стружка.
 *
 * Базовые формы (G1900–G1907):
 *   G1900 — сплошная цилиндрическая заготовка (D — Ø, L — длина, K — припуск торца)
 *   G1901 — полая цилиндрическая заготовка (D — наружный Ø, E — внутренний Ø, L — длина, K — припуск)
 *   G1902 — сплошной прямоугольник (призма) (D, L, K)
 *   G1903 — многоугольник (правильная призма) (R — углы, D, L, A — угол, K)
 *   G1904 — многоугольник с отверстием (R, D, E, L, A, K)
 *   G1905 — торцевая канавка/уступ (D, L, K)
 *   G1906 — ориентация вокруг оси X (сплошной цилиндр) (D, L, K, E)
 *   G1907 — ориентация вокруг оси X (полый цилиндр) (D, L, K, E)
 *
 * Произвольный контур (G1970–G1976):
 *   G1970 — начальная точка (DX, Z, W)
 *   G1971 — линия (D, DX/Z, A, L/M)
 *   G1972 — дуга по часовой (H/V, R, I/J, K)
 *   G1973 — дуга против часовой
 *   G1974 — фаска (C)
 *   G1975 — скругление (R)
 *   G1976 — конец блока
 *
 * Примечание: W — припуск на заднем торце — только для станков с субшпинделем (бит 1 параметра No.14702#1=1).
 *
 * Парсер читает кадры как есть и сохраняет ВСЕ параметры (буква → значение),
 * поэтому даже незнакомая семантика не теряется.
 */
enum class MgShapeCode(val code: String, val title: String) {
    STOCK("G1900", "Заготовка (сплошной цилиндр)"),
    HOLLOW_STOCK("G1901", "Заготовка (полая / труба)"),
    PRISM("G1902", "Призма (прямоугольник)"),
    POLYGON("G1903", "Многоугольник"),
    POLYGON_HOLLOW("G1904", "Многоугольник с отверстием"),
    STEP("G1905", "Уступ/канавка"),
    ORIENTATION_X_SOLID("G1906", "Ориентация X (сплошной)"),
    ORIENTATION_X_HOLLOW("G1907", "Ориентация X (полый)");

    companion object {
        fun byCode(code: String): MgShapeCode? = entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
    }
}

/** Один кадр формы (G19xx) с параметрами. */
data class MgShapeBlock(
    val code: MgShapeCode,
    /** Параметры: буква → значение (D, L, K, W, …). */
    val params: Map<String, Double>,
    /** Исходная строка (для журнала/переноса без потерь). */
    val raw: String,
) {
    fun d(): Double? = params["D"]
    fun l(): Double? = params["L"]
    fun k(): Double? = params["K"]
    fun w(): Double? = params["W"]
}

/** Разобранный заголовок программы. */
data class MgProgramHeader(
    val programNumber: Int?,
    val programName: String?,
    val blocks: List<MgShapeBlock>,
    val warnings: List<String>,
) {
    fun block(code: MgShapeCode): MgShapeBlock? = blocks.firstOrNull { it.code == code }
}

/**
 * Парсер заголовка УП: имя программы + блоки G1900…G1907.
 *
 * Терпим к вариантам оформления:
 *   • `%` в начале/конце;
 *   • `<O0001>` и `O0001`;
 *   • имя детали в `(...)` или после номера;
 *   • пробелы/без пробелов, десятичная точка или целое;
 *   • комментарии `(...)` и `;` внутри кадров.
 */
object MgShapeParser {

    fun parse(code: String): MgProgramHeader {
        var programNumber: Int? = null
        var programName: String? = null
        var awaitingName = false
        val blocks = mutableListOf<MgShapeBlock>()
        val warnings = mutableListOf<String>()

        for (rawLine in code.lineSequence()) {
            val line = stripComments(rawLine).trim()
            // Имя детали может быть на той же строке, что и <O…>, или следующей.
            if (awaitingName) {
                val c = Regex("""\(([^)]*)\)""").find(rawLine)
                if (c != null && line.isEmpty()) {
                    programName = c.groupValues[1].trim()
                    awaitingName = false
                    continue
                }
                if (line.isNotEmpty() && programNumber != null && !line.startsWith("G19")) awaitingName = false
            }
            if (line.isEmpty() || line == "%") continue

            // Имя программы: <O0001> или O0001
            if (programNumber == null) {
                val angle = Regex("""<\s*O?(\d{1,8})\s*>""").find(line)
                val plain = Regex("""^O(\d{1,8})\b""").find(line)
                val m = angle ?: plain
                if (m != null) {
                    programNumber = m.groupValues[1].toIntOrNull()
                    // Комментарий в скобках на этой же строке — имя детали.
                    val same = Regex("""\(([^)]*)\)""").find(rawLine)
                    if (same != null) {
                        programName = same.groupValues[1].trim()
                    } else {
                        awaitingName = true
                    }
                    continue
                }
            }

            // Кадр G19xx
            val g = Regex("""G19(0[0-7])""", RegexOption.IGNORE_CASE).find(line)
            if (g != null) {
                val codeStr = "G19" + g.groupValues[1]
                val enum = MgShapeCode.byCode(codeStr)
                if (enum == null) {
                    warnings.add("Неизвестный код формы: $codeStr")
                    continue
                }
                val params = parseParams(line.substring(g.range.last + 1))
                if (params.isEmpty()) warnings.add("$codeStr без параметров")
                blocks.add(MgShapeBlock(enum, params, rawLine.trim()))
            }
        }

        return MgProgramHeader(programNumber, programName, blocks, warnings)
    }

    /** Убрать комментарии `(...)` и `;`, сохранив содержимое кадров вне них. */
    private fun stripComments(line: String): String {
        val sb = StringBuilder()
        var depth = 0
        for (ch in line) {
            when {
                ch == '(' -> depth++
                ch == ')' -> if (depth > 0) depth-- else sb.append(ch)
                depth == 0 && ch == ';' -> return sb.toString()
                depth == 0 -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Параметры вида D50. L120. K0. W2.5 → mapOf("D" to 50.0, …).
     * Поддерживаются целые (`D50`) и дробные (`D50.5`, `D50,5`).
     */
    private fun parseParams(text: String): Map<String, Double> {
        val out = mutableMapOf<String, Double>()
        val re = Regex("""([A-Za-z])\s*(-?\d+(?:[.,]\d+)?)""")
        re.findAll(text).forEach { m ->
            val letter = m.groupValues[1].uppercase(Locale.US)
            val value = m.groupValues[2].replace(',', '.').toDoubleOrNull()
            if (value != null) out[letter] = value
        }
        return out
    }
}

/** Формирование кадров MG-i (единый источник для постпроцессора). */
object MgShapeEmitter {
    private fun n(v: Double): String {
        val s = String.format(Locale.US, "%.3f", v).trimEnd('0').trimEnd('.')
        return if (s.isEmpty() || s == "-0") "0" else s
    }

    /** G1900 — сплошная цилиндрическая заготовка: D (Ø), L (длина), K (припуск торца).
     *  W — припуск на заднем торце, только для станков с субшпинделем (опционально). */
    fun stock(diameter: Double, length: Double, kOffset: Double = 0.0, width: Double = 0.0): String {
        return if (width > 0.0)
            "G1900 D${n(diameter)} L${n(length)} K${n(kOffset)} W${n(width)}"
        else
            "G1900 D${n(diameter)} L${n(length)} K${n(kOffset)}"
    }

    /** G1901 — полая цилиндрическая заготовка (труба): D (наружный Ø), E (внутренний Ø), L (длина), K (припуск торца). */
    fun hollowStock(diameter: Double, length: Double, innerDiameter: Double, kOffset: Double = 0.0): String =
        "G1901 D${n(diameter)} E${n(innerDiameter)} L${n(length)} K${n(kOffset)}"

    /** G1904 — отверстие заготовки. */
    fun bore(diameter: Double, depth: Double): String =
        "G1904 D${n(diameter)} L${n(depth)}"
}

/**
 * Применение разобранной геометрии к модели заготовки.
 *
 * Возвращает новый Workpiece, если в заголовке есть G1900 с валидными D/L.
 * Остальные блоки пока не меняют модель, но доступны через [MgProgramHeader].
 */
fun MgProgramHeader.toWorkpieceOrNull(
    innerDiameter: Double = 0.0,
    clampingMode: com.example.techcalc.ClampingMode = com.example.techcalc.ClampingMode.EXTERNAL,
): com.example.techcalc.Workpiece? {
    val stock = block(MgShapeCode.STOCK) ?: return null
    val d = stock.d() ?: return null
    val l = stock.l() ?: return null
    if (d <= 0.0 || l <= 0.0) return null
    // Внутренний диаметр берём из G1901 (полая заготовка, параметр E)
    val hollow = block(MgShapeCode.HOLLOW_STOCK)
    val bore = hollow?.params["E"]?.takeIf { it > 0.0 } ?: innerDiameter
    return com.example.techcalc.Workpiece(
        outerDiameter = d,
        innerDiameter = bore,
        length = l,
        overhang = l,
        clampingMode = clampingMode,
    )
}
