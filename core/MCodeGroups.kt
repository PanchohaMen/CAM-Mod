package com.example.techcalc.cam.core

/**
 * Каталог M-кодов станка (SMEC / Fanuc, без субшпинделя и оси Y).
 *
 * Ключ группы — стабильная строка `MCodeGroup.key`; она сохраняется в
 * `MachineProfile.mCodeOverrides` и переживает изменения модели.
 */

/** Ключ хранения группы. */
fun storageKeyOf(group: MCodeGroup): String = group.key

/** Человекочитаемое название группы. */
fun displayNameOf(group: MCodeGroup): String = group.displayName

/** Все группы, доступные для редактирования (весь каталог). */
val editableMCodeGroups: List<MCodeGroup> = MCodeGroup.entries

/** Группы по категориям (для UI-редактора). */
fun mCodeGroupsByCategory(): List<Pair<MCodeCategory, List<MCodeGroup>>> =
    MCodeCategory.entries.map { cat -> cat to MCodeGroup.entries.filter { it.category == cat } }

/** Карта «ключ → код по умолчанию» из каталога. */
fun defaultMCodeMap(): Map<String, String> =
    MCodeGroup.entries.associate { it.key to it.defaultCode }

/** Минимальные требования к виду M-кода: M + 1…3 цифры. */
fun isValidMCode(code: String): Boolean = Regex("^M\\d{1,3}$").matches(code.trim())

/**
 * Применить переопределения к CAM-профилю: для каждой группы заменить код.
 * Неизвестные/пустые ключи игнорируются.
 */
fun applyMCodeOverrides(
    profile: MachineProfile,
    overrides: Map<String, String>,
): MachineProfile {
    if (overrides.isEmpty()) return profile
    val newCodes = profile.mCodes.map { def ->
        val override = overrides[def.group.key]?.trim()?.takeIf { it.isNotEmpty() }
        if (override != null) def.copy(code = override) else def
    }
    return profile.copy(mCodes = newCodes)
}

/**
 * Слоты, которые обязательно сверить с мануалом стойки перед запуском:
 * ориентация шпинделя, подключение/отключение оси C, приводной инструмент,
 * тормоза оси C. Именно для них UI показывает «требует сверки».
 */
fun slotsRequiringVerification(): List<MCodeGroup> = listOf(
    MCodeGroup.SpindleOrient,
    MCodeGroup.CAxisConnect1,
    MCodeGroup.CAxisConnect2,
    MCodeGroup.CAxisDisconnect,
    MCodeGroup.LiveToolForward,
    MCodeGroup.LiveToolReverse,
    MCodeGroup.LiveToolOff,
    MCodeGroup.CBrakeOff,
    MCodeGroup.CBrakeOnHigh,
    MCodeGroup.CBrakeOnLow,
)

/**
 * Полный список M-кодов для профиля: значения из каталога
 * (с учётом паспортных кодов станка), затем переопределения пользователя.
 */
fun fullMCodeCatalog(overrides: Map<String, String> = emptyMap()): List<MCodedef> =
    MCodeGroup.entries.map { group ->
        val code = overrides[group.key]?.takeIf { it.isNotBlank() } ?: group.defaultCode
        MCodedef(code = code, name = group.displayName, group = group)
    }
