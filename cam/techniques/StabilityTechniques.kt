package com.example.techcalc.cam.techniques

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.Point
import com.example.techcalc.cam.core.SupportLevel
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup
import com.example.techcalc.cam.core.deflectionProfileFor
import kotlin.math.abs
import kotlin.math.hypot

/**
 * S5 — компенсация отжима заготовки по X(z).
 *
 * Прогиб берётся из DeformCalc (профиль консольной балки, нормированный
 * по рассчитанному максимуму). Режущий ход дробится на сегменты, и в каждом
 * координата X смещается на δ(z)·gain — резец «уходит» от детали на величину
 * ожидаемого отжима, чтобы после распружинивания размер попал в допуск.
 */
class DeflectionCompTechnique : Technique<DeflectionCompTechnique.Params> {
    override val id = "s5_deflection_comp"
    override val group = TechniqueGroup.STAB
    override val displayName = "Компенсация отжима X(z)"
    override val parameterSpec = listOf(
        ParamSpec("gain", "Коэффициент компенсации", "", default = 1.0, min = 0.0, max = 1.0),
        ParamSpec("segments", "Сегментов на ход", "", default = 4.0, min = 2.0, max = 16.0),
    )
    override val cycleSupport = mapOf(
        "G71" to SupportLevel.EXPAND_ONLY,
        "G70" to SupportLevel.EXPAND_ONLY,
    )

    data class Params(
        var gain: Double = 1.0,
        var segments: Int = 4,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val profile = deflectionProfileFor(ctx) ?: return passes
        if (params.gain <= 0.0) return passes
        val n = params.segments.coerceIn(2, 16)

        var prevX = 0.0
        var prevZ = 0.0
        val out = mutableListOf<Pass>()

        for (p in passes) {
            val isCut = (p.type is PassType.Linear || p.type is PassType.Arc) && p.feed != null
            if (!isCut) {
                out.add(p)
                if (p.type is PassType.Rapid || p.type is PassType.Linear || p.type is PassType.Plunge) {
                    prevX = p.point.x
                    prevZ = p.point.z
                }
                continue
            }

            val dx = p.point.x - prevX
            val dz = p.point.z - prevZ
            if (hypot(dx, dz) < 1e-6) {
                out.add(p)
                continue
            }

            for (i in 1..n) {
                val t = i.toDouble() / n
                val x = prevX + dx * t
                val z = prevZ + dz * t
                // Смещение наружу на ожидаемый отжим (в радиусах).
                val shift = profile.umAt(z) * params.gain / 1000.0
                val rx = if (dx < 0.0 || p.isProfile) x + shift else x
                out.add(
                    p.copy(
                        type = PassType.Linear,
                        point = Point(rx, z),
                        techniqueId = id,
                        segmentReason = joinNote(
                            p.segmentReason,
                            "комп. ${String.format(java.util.Locale.US, "%.3f", shift)} мм @ Z${z.toInt()}",
                        ),
                    )
                )
            }
            prevX = p.point.x
            prevZ = p.point.z
        }
        return out
    }

    private fun joinNote(base: String, add: String): String =
        if (base.isBlank()) add else "$base; $add"

    companion object {
        /** Смещение резца наружу (мм, в радиусах) для компенсации отжима. */
        fun compensationMmAt(profile: com.example.techcalc.cam.core.DeflectionProfile, z: Double, gain: Double): Double =
            profile.umAt(z) * gain / 1000.0
    }

    override fun statusHint(ctx: CamContext): String? =
        if (deflectionProfileFor(ctx) == null) "нет данных прогиба (нужен расчёт деформации)" else null
}

/**
 * S4 — гомогенизация подачи по прогибу: где деталь «мягче» (свободный конец),
 * подача снижается, чтобы сила резания не росла.
 */
class FeedHomogenizationTechnique : Technique<FeedHomogenizationTechnique.Params> {
    override val id = "s4_feed_homogenization"
    override val group = TechniqueGroup.STAB
    override val displayName = "Гомогенизация подачи по прогибу"
    override val parameterSpec = listOf(
        ParamSpec("feedFloorFactor", "Мин. коэф. подачи", "", default = 0.5, min = 0.1, max = 1.0),
        ParamSpec("segments", "Сегментов на ход", "", default = 4.0, min = 2.0, max = 16.0),
    )
    override val cycleSupport = mapOf(
        "G71" to SupportLevel.EXPAND_ONLY,
        "G70" to SupportLevel.BAKED,
    )

    data class Params(
        var feedFloorFactor: Double = 0.5,
        var segments: Int = 4,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val profile = deflectionProfileFor(ctx) ?: return passes
        val n = params.segments.coerceIn(2, 16)
        val floor = params.feedFloorFactor.coerceIn(0.1, 1.0)

        var prevX = 0.0
        var prevZ = 0.0
        val out = mutableListOf<Pass>()

        for (p in passes) {
            val isCut = p.type is PassType.Linear && p.feed != null
            if (!isCut) {
                out.add(p)
                if (p.type is PassType.Rapid || p.type is PassType.Linear || p.type is PassType.Plunge) {
                    prevX = p.point.x
                    prevZ = p.point.z
                }
                continue
            }

            val dx = p.point.x - prevX
            val dz = p.point.z - prevZ
            if (hypot(dx, dz) < 1e-6) {
                out.add(p)
                continue
            }

            for (i in 1..n) {
                val t = i.toDouble() / n
                val z = prevZ + dz * t
                val x = prevX + dx * t
                val factor = (1.0 - (1.0 - floor) * profile.ratioAt(z)).coerceIn(floor, 1.0)
                out.add(
                    p.copy(
                        point = Point(x, z),
                        feed = p.feed!! * factor,
                        techniqueId = id,
                        segmentReason = joinNote(
                            p.segmentReason,
                            "f×${String.format(java.util.Locale.US, "%.2f", factor)} @ Z${z.toInt()}",
                        ),
                    )
                )
            }
            prevX = p.point.x
            prevZ = p.point.z
        }
        return out
    }

    private fun joinNote(base: String, add: String): String =
        if (base.isBlank()) add else "$base; $add"

    companion object {
        /** Коэффициент подачи в точке z: у свободного конца ближе к floor. */
        fun feedFactorAt(profile: com.example.techcalc.cam.core.DeflectionProfile, z: Double, floor: Double): Double =
            (1.0 - (1.0 - floor) * profile.ratioAt(z)).coerceIn(floor, 1.0)
    }

    override fun statusHint(ctx: CamContext): String? =
        if (deflectionProfileFor(ctx) == null) "нет данных прогиба (нужен расчёт деформации)" else null
}
