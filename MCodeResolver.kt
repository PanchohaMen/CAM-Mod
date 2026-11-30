package com.example.techcalc.cam.nc

import com.example.techcalc.cam.core.MCodeGroup
import com.example.techcalc.cam.core.MachineProfile

/**
 * Единая точка разрешения M-кода по группе профиля станка.
 *
 * НЕ хардкодит M03/M05/M08/M09. На кастомных конфигурациях (SMEC и др.)
 * коды берутся из профиля. Отсутствие критичной группы → null (вызывающий
 * обязан отказать в генерации, а не подставлять типовой код).
 */
fun MachineProfile.codeFor(group: MCodeGroup): String? =
    mCodes.firstOrNull { it.group == group }?.code
