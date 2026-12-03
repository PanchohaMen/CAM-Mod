package com.example.techcalc.cam.core

import com.example.techcalc.InsertPlate
import com.example.techcalc.Material
import kotlin.math.pow

/**
 * Коэффициенты Тейлора: Vc · T^n = C.
 */
data class TaylorCoefficients(
    /** Константа C (м/мин · мин^n). */
    val c: Double,
    /** Показатель n (0.18..0.35 по ISO-группе). */
    val n: Double,
    /** Источник: "insert_passport" | "material_iso" | "generic". */
    val source: String,
    /** Группа ISO 513 (P/M/K/N/S/H). */
    val group: String? = null,
)

/**
 * Каталожные коэффициенты Тейлора вместо generic C=300/n=0.25.
 *
 * n — по ISO-группе материала/пластины; C — из референсной точки
 * паспорта пластины: при Vc = (speedMin+speedMax)/2 стойкость = 15 мин,
 * откуда C = V_ref · T_ref^n. Без паспорта — generic C с ISO-показателем.
 */
object TaylorCatalog {

    private const val GENERIC_C = 300.0
    private const val GENERIC_N = 0.25
    private const val REF_T_MIN = 15.0

    private val EXPONENT = mapOf(
        'P' to 0.25,
        'M' to 0.22,
        'K' to 0.25,
        'N' to 0.35,
        'S' to 0.20,
        'H' to 0.18,
    )

    fun fallback(): TaylorCoefficients =
        TaylorCoefficients(GENERIC_C, GENERIC_N, "generic")

    /** Основная группа ISO 513 по категории материала. */
    private fun groupOf(material: Material): Char = when {
        material.category.contains("нерж", ignoreCase = true) -> 'M'
        material.category.contains("чугун", ignoreCase = true) -> 'K'
        material.category.contains("алюм", ignoreCase = true) -> 'N'
        material.category.contains("титан", ignoreCase = true) -> 'S'
        material.category.contains("закал", ignoreCase = true) -> 'H'
        else -> 'P'
    }

    /** Коэффициенты из паспорта пластины (InsertPlate) + материала. */
    fun forInsert(insert: InsertPlate?, material: Material): TaylorCoefficients {
        val groupChar = insert?.mainGroup ?: groupOf(material)
        val n = EXPONENT[groupChar] ?: GENERIC_N
        val c = if (insert != null && insert.speedMax > 0.0 && insert.speedMin > 0.0) {
            val vRef = (insert.speedMin + insert.speedMax) / 2.0
            vRef * REF_T_MIN.pow(n)
        } else {
            GENERIC_C
        }
        return TaylorCoefficients(
            c = c,
            n = n,
            source = if (insert != null) "insert_passport" else "material_iso",
            group = groupChar.toString(),
        )
    }

    /** Коэффициенты по материалу, когда паспорта пластины в CAM нет. */
    fun forInsertSpec(spec: InsertSpec?, material: Material): TaylorCoefficients {
        val groupChar = groupOf(material)
        val n = EXPONENT[groupChar] ?: GENERIC_N
        return TaylorCoefficients(
            c = GENERIC_C,
            n = n,
            source = "material_iso",
            group = groupChar.toString(),
        )
    }
}
