package com.example.techcalc.cam.core

import kotlin.math.pow

/**
 * Оценка стойкости инструмента по уравнению Тейлора:
 *
 *   Vc · T^n = C   →   T = (C / Vc)^(1/n)
 *
 * Значения C и n — типовые для твердосплавного резца по стали
 * (C ≈ 300 м/мин, n ≈ 0.25). Это оценка «порядка величины», не
 * замена каталогу производителя пластины.
 */
object ToolLife {

    fun taylorMinutes(vc: Double, c: Double = 300.0, n: Double = 0.25): Double {
        if (vc <= 0.0) return 0.0
        return (c / vc).pow(1.0 / n)
    }

    /** Стойкость по каталожным коэффициентам (см. [TaylorCatalog]). */
    fun taylorMinutes(vc: Double, coeff: TaylorCoefficients): Double {
        if (vc <= 0.0) return 0.0
        return (coeff.c / vc).pow(1.0 / coeff.n)
    }

    /** Относительная стойкость к опорной скорости [vcRef]: T(vc)/T(vcRef). */
    fun relativeFactor(vc: Double, vcRef: Double = 200.0, n: Double = 0.25): Double {
        if (vc <= 0.0 || vcRef <= 0.0) return 0.0
        return (vcRef / vc).pow(1.0 / n)
    }
}
