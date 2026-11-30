package com.example.techcalc.cam.nc

import com.example.techcalc.cam.core.MCodeGroup
import com.example.techcalc.cam.core.MachineProfile
import com.example.techcalc.cam.core.SpindleMode
import com.example.techcalc.cam.core.SpindleParams

/**
 * Эмиттер шпинделя: G50 (клэмп) + G96/G97 + M03; стоп — M05.
 * M-коды берутся из профиля по группе (не хардкодятся).
 */
object SpindleEmitter {

    /** Включение: false, если группа SpindleForward не определена в профиле. */
    fun on(sink: NcSink, profile: MachineProfile, spindle: SpindleParams?): Boolean {
        val m = profile.codeFor(MCodeGroup.SpindleForward) ?: return false
        if (spindle == null) return false
        spindle.maxRpm?.let { sink.line("G50 S$it") }
        when (spindle.mode) {
            SpindleMode.CSS -> sink.line("G96 S${sink.fmt(spindle.speed)} $m")
            SpindleMode.RPM -> sink.line("G97 S${sink.fmt(spindle.speed)} $m")
        }
        return true
    }

    /** Выключение: M05 из профиля. */
    fun off(sink: NcSink, profile: MachineProfile): Boolean {
        val m = profile.codeFor(MCodeGroup.SpindleOff) ?: return false
        sink.line(m)
        return true
    }
}
