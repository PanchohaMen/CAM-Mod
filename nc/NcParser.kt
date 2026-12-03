package com.example.techcalc.cam.nc

/**
 * Один адрес (слово) NC-программы: буква + числовое значение.
 * Например `G01` → NcWord('G', 1.0), `Z-10.5` → NcWord('Z', -10.5).
 */
data class NcWord(val letter: Char, val value: Double?)

/**
 * Один кадр NC-программы (без комментариев и служебных `%` / `<O…>`).
 */
data class NcBlock(
    val lineNumber: Int?,
    val words: List<NcWord>,
    val raw: String,
) {
    fun value(letter: Char): Double? =
        words.firstOrNull { it.letter == letter.uppercaseChar() }?.value

    fun has(letter: Char): Boolean =
        words.any { it.letter == letter.uppercaseChar() }

    /** Все G-коды кадра как целые (G01 → 1). */
    fun gCodes(): List<Int> =
        words.filter { it.letter == 'G' }.mapNotNull { it.value?.toInt() }

    /** Движение ли это (G00/G01/G02/G03) — для backplot. */
    fun isMotion(): Boolean = gCodes().any { it in setOf(0, 1, 2, 3) }
}

/**
 * Толерантный парсер ISO-6983 (Fanuc-подобный диалект).
 *
 * Понимает: `%`, `<O0001>`/`O0001`, `N…`, `(...)`-комментарии`, `;`,
 * адреса `G/M/T/S/F/X/Z/I/K/C/R/A/P/Q/U/W`.
 *
 * Не претендует на полную грамматику стойки: цель — восстановить движения
 * инструмента из сгенерированной УП (backplot, сравнение с симуляцией).
 */
object NcParser {

    private val wordRegex = Regex("([A-Za-z])(-?\\d+(?:\\.\\d+)?)")

    fun parse(text: String): List<NcBlock> {
        val blocks = mutableListOf<NcBlock>()
        for (rawLine in text.lineSequence()) {
            val stripped = stripComments(rawLine)
            val trimmed = stripped.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed == "%") continue
            if (trimmed.startsWith("<")) continue // <ONAME>
            val words = wordRegex.findAll(trimmed).map { m ->
                NcWord(m.groupValues[1].first().uppercaseChar(), m.groupValues[2].toDoubleOrNull())
            }.toList()
            if (words.isEmpty()) continue
            val lineNo = words.firstOrNull { it.letter == 'N' }?.value?.toInt()
            blocks.add(NcBlock(lineNo, words, trimmed))
        }
        return blocks
    }

    /** Убрать `(...)`-комментарии (с вложенностью) и хвост после `;`. */
    private fun stripComments(line: String): String {
        val sb = StringBuilder(line.length)
        var depth = 0
        for (ch in line) {
            when {
                ch == '(' -> depth++
                ch == ')' -> if (depth > 0) depth--
                depth == 0 && ch == ';' -> return sb.toString()
                depth == 0 -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
