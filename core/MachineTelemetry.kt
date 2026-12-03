package com.example.techcalc.cam.core

/** Телеметрия станка (closed-loop) — минимальный нейтральный снимок. */
data class MachineTelemetry(
    /** Загрузка шпинделя, %. */
    val spindleLoadPct: Double,
    /** Коррекция подачи оператором, %. */
    val feedOverridePct: Double = 100.0,
    /** Текущий износ инструмента, мм. */
    val toolWearMm: Double = 0.0,
    val timestampMs: Long = 0L,
)

/** Источник телеметрии (MTConnect/OPC-UA и т.п. реализуют этот контракт). */
fun interface MachineTelemetrySource {
    suspend fun read(): MachineTelemetry
}

/** Детерминированный симулятор телеметрии (для демо/тестов без станка). */
class SimulatedTelemetrySource(
    private val loadPct: Double = 55.0,
    private val feedOverridePct: Double = 100.0,
    private val toolWearMm: Double = 0.0,
) : MachineTelemetrySource {
    override suspend fun read(): MachineTelemetry =
        MachineTelemetry(loadPct, feedOverridePct, toolWearMm, System.currentTimeMillis())
}

/**
 * Базовая closed-loop адаптация: при перегрузке шпинделя снижаем
 * подачу и скорость так, чтобы вернуться к лимиту.
 *
 * Это фундамент: конкретный протокол (MTConnect) реализует
 * [MachineTelemetrySource], а [adjust] применяет корректировку.
 */
object ClosedLoop {

    fun adjust(
        regimes: CuttingRegimes,
        telemetry: MachineTelemetry,
        loadLimitPct: Double = 80.0,
    ): CuttingRegimes {
        if (telemetry.spindleLoadPct <= loadLimitPct) return regimes
        val factor = (loadLimitPct / telemetry.spindleLoadPct).coerceIn(0.5, 1.0)
        return regimes.copy(
            fn = regimes.fn * factor,
            vc = regimes.vc * factor,
            rpm = if (regimes.rpm > 0.0) regimes.rpm * factor else regimes.rpm,
            warnings = regimes.warnings +
                    "closed-loop: загрузка %.0f%% → подача/скорость ×%.2f"
                        .format(telemetry.spindleLoadPct, factor),
        )
    }
}
