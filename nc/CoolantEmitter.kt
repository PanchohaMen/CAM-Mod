package com.example.techcalc.cam.nc

import com.example.techcalc.cam.core.MCodeGroup
import com.example.techcalc.cam.core.MachineProfile

/**
 * Эмиттер СОЖ: M08 (включение) / M09 (выключение) из профиля по группам.
 */
object CoolantEmitter {

    /** Включение: false, если группа CoolantFlood не определена в профиле. */
    fun on(sink: NcSink, profile: MachineProfile): Boolean {
        val m = profile.codeFor(MCodeGroup.CoolantFlood) ?: return false
        sink.line(m)
        return true
    }

    /** Выключение: false, если группа CoolantOff не определена в профиле. */
    fun off(sink: NcSink, profile: MachineProfile): Boolean {
        val m = profile.codeFor(MCodeGroup.CoolantOff) ?: return false
        sink.line(m)
        return true
    }
}
