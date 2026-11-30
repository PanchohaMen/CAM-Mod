package com.example.techcalc.cam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.techcalc.Cutting
import com.example.techcalc.InsertPlate
import com.example.techcalc.Material
import com.example.techcalc.PrecisionNumField
import com.example.techcalc.Tool
import com.example.techcalc.Workpiece
import com.example.techcalc.CuttingSpeedCalc
import com.example.techcalc.cam.core.MCodeGroup
import com.example.techcalc.cam.core.ParamKind
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.displayNameOf
import com.example.techcalc.cam.core.editableMCodeGroups
import com.example.techcalc.cam.core.isValidMCode

/**
 * Диалог точного ввода одного параметра схемы (вместо ползунка).
 */
@Composable
fun ParamEditDialog(
    spec: ParamSpec,
    current: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit,
) {
    var value by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(spec.displayName, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (spec.hint.isNotBlank()) {
                    Text(spec.hint, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (spec.kind == ParamKind.Boolean) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Включено", fontSize = 13.sp)
                        Switch(checked = value > 0.5, onCheckedChange = { value = if (it) 1.0 else 0.0 })
                    }
                } else {
                    PrecisionNumField(
                        label = spec.displayName,
                        value = value,
                        unit = spec.unit.ifBlank { null },
                        decimals = 3,
                        minValue = spec.min,
                        maxValue = spec.max,
                        defaultStep = 0.1,
                        onValueChange = { value = it },
                    )
                    val lo = spec.min
                    val hi = spec.max
                    if (lo != null && hi != null) {
                        Text("Допустимо: $lo … $hi ${spec.unit}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(value) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

/** Дефолты режимов резания, рассчитанные калькулятором. */
data class CuttingModesDefaults(val speed: Double, val depth: Double, val feed: Double, val rpm: Double)

fun cuttingModesDefaults(
    material: Material,
    tool: Tool,
    current: Cutting,
    insert: InsertPlate?,
    workpiece: Workpiece,
): CuttingModesDefaults {
    val speed = runCatching {
        CuttingSpeedCalc.calculate(
            material = material,
            tool = tool,
            depth = current.depth,
            feed = current.feed,
            toolLifeMin = 60.0,
            insert = insert,
            workpiece = workpiece,
        ).speed
    }.getOrDefault(current.speed)
    val d = current.cutDiameter.takeIf { it > 0.0 } ?: workpiece.outerDiameter
    val rpm = if (d > 0.0) speed * 1000.0 / (Math.PI * d) else current.rpm
    return CuttingModesDefaults(speed = speed, depth = current.depth, feed = current.feed, rpm = rpm)
}

/**
 * Диалог режимов резания с точным вводом (Vc, t, S, n).
 * Дефолты подставлены из калькулятора режимов.
 */
@Composable
fun CuttingModesDialog(
    current: Cutting,
    defaults: CuttingModesDefaults,
    onDismiss: () -> Unit,
    onConfirm: (Cutting) -> Unit,
) {
    var speed by remember { mutableStateOf(current.speed) }
    var depth by remember { mutableStateOf(current.depth) }
    var feed by remember { mutableStateOf(current.feed) }
    var rpm by remember { mutableStateOf(current.rpm) }
    var speedMode by remember { mutableStateOf(current.speedMode) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Режимы резания", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "Значения можно задать точно. «Взять расчётные» подставляет Vc " +
                            "из калькулятора режимов (с учётом материала, пластины и диаметра).",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PrecisionNumField(
                    label = "Скорость резания Vc", value = speed, unit = "м/мин",
                    decimals = 1, minValue = 5.0, maxValue = 1000.0, defaultStep = 10.0,
                ) { speed = it }
                PrecisionNumField(
                    label = "Глубина резания t", value = depth, unit = "мм",
                    decimals = 3, minValue = 0.05, maxValue = 20.0, defaultStep = 0.1,
                ) { depth = it }
                PrecisionNumField(
                    label = "Подача S", value = feed, unit = "мм/об",
                    decimals = 3, minValue = 0.01, maxValue = 3.0, defaultStep = 0.05,
                ) { feed = it }
                PrecisionNumField(
                    label = "Обороты n", value = rpm, unit = "об/мин",
                    decimals = 0, minValue = 0.0, maxValue = 20000.0, defaultStep = 50.0,
                ) { rpm = it }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Режим: задавать по", fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = speedMode, onClick = { speedMode = true })
                        Text("V", fontSize = 12.sp)
                        RadioButton(selected = !speedMode, onClick = { speedMode = false })
                        Text("n", fontSize = 12.sp)
                    }
                }
                OutlinedButton(onClick = {
                    speed = defaults.speed
                    depth = defaults.depth
                    feed = defaults.feed
                    rpm = defaults.rpm
                    speedMode = true
                }, modifier = Modifier.fillMaxWidth()) { Text("Взять расчётные") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                var c = current.copy(depth = depth, feed = feed, speedMode = speedMode, speed = speed)
                c = if (speedMode) c.updateFromSpeed(speed) else c.updateFromRpm(rpm)
                onConfirm(c)
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

/** Названия сверлильных циклов G81–G89. */
val drillingCycleNames: List<Pair<Int, String>> = listOf(
    1 to "G81 — сверление",
    2 to "G82 — сверление с выдержкой",
    3 to "G83 — глубокое сверление (пек)",
    4 to "G84 — нарезание метчиком",
    5 to "G85 — развёртывание",
    6 to "G86 — растачивание",
    7 to "G87 — растачивание обратное",
    8 to "G88 — растачивание с выдержкой",
    9 to "G89 — растачивание с выдержкой (2)",
)

/** Диалог выбора сверлильного цикла (G81–G89). */
@Composable
fun DrillingCyclesDialog(
    selectedCycleCode: Int,
    holesCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var code by remember { mutableStateOf(selectedCycleCode.coerceIn(1, 9)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Сверлильные циклы G81–G89", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    if (holesCount > 0) "Источник: отверстия CAD ($holesCount шт.)"
                    else "Источник: одно осевое отверстие (в CAD отверстий нет)",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                drillingCycleNames.forEach { (n, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = code == n, onClick = { code = n }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = code == n, onClick = { code = n })
                        Text(label, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(code) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

/** Диалог редактирования M-кодов станка (по категориям каталога). */
@Composable
fun MCodesDialog(
    overrides: Map<String, String>,
    onDismiss: () -> Unit,
    onConfirm: (Map<String, String>) -> Unit,
) {
    val working = remember { mutableStateOf(overrides.toMutableMap()) }
    val invalid = working.value.values.any { it.isNotBlank() && !isValidMCode(it) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("M-коды станка", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "У каждой стойки свои M-коды. Пустое поле — код по умолчанию. " +
                            "Формат: M + 1…3 цифры. Аргументы (напр. P для M19) задаются в УП.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                com.example.techcalc.cam.core.mCodeGroupsByCategory().forEach { (category, groups) ->
                    Text(
                        category.displayName,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    groups.forEach { group ->
                        val key = group.key
                        val current = working.value[key] ?: ""
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(group.displayName, fontSize = 12.sp)
                                Text(
                                    "по умолчанию: ${group.defaultCode}",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedTextField(
                                value = current,
                                onValueChange = { txt ->
                                    val v = txt.trim()
                                    if (v.isEmpty()) working.value.remove(key) else working.value[key] = v
                                },
                                placeholder = { Text(group.defaultCode, fontSize = 12.sp) },
                                singleLine = true,
                                isError = current.isNotBlank() && !isValidMCode(current),
                                modifier = Modifier.width(96.dp),
                            )
                            TextButton(onClick = { working.value.remove(key) }) { Text("−", fontSize = 14.sp) }
                        }
                    }
                }
                if (invalid) {
                    Text("Формат: M + 1…3 цифры (например M03, M325).", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !invalid, onClick = { onConfirm(working.value.toMap()) }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

/** Настройки полярной фрезеровки (задел: хранение значений). */
data class MillingSettings(
    val spindleSpeedRpm: Double = 2000.0,
    val contourFeed: Double = 500.0,
    val depthZ: Double = 2.0,
    val stepZ: Double = 2.0,
    val plungeFeed: Double = 100.0,
    val toolDiameter: Double = 2.0,
    val polarAngleDeg: Double = 15.0,
)

object MillingSettingsStore {
    fun load(file: java.io.File): MillingSettings =
        if (!file.exists()) MillingSettings()
        else runCatching {
            val o = org.json.JSONObject(file.readText())
            MillingSettings(
                spindleSpeedRpm = o.optDouble("spindleSpeedRpm", 2000.0),
                contourFeed = o.optDouble("contourFeed", 500.0),
                depthZ = o.optDouble("depthZ", 2.0),
                stepZ = o.optDouble("stepZ", 2.0),
                plungeFeed = o.optDouble("plungeFeed", 100.0),
                toolDiameter = o.optDouble("toolDiameter", 2.0),
                polarAngleDeg = o.optDouble("polarAngleDeg", 15.0),
            )
        }.getOrDefault(MillingSettings())

    fun save(file: java.io.File, s: MillingSettings) {
        runCatching {
            file.writeText(
                org.json.JSONObject().apply {
                    put("spindleSpeedRpm", s.spindleSpeedRpm)
                    put("contourFeed", s.contourFeed)
                    put("depthZ", s.depthZ)
                    put("stepZ", s.stepZ)
                    put("plungeFeed", s.plungeFeed)
                    put("toolDiameter", s.toolDiameter)
                    put("polarAngleDeg", s.polarAngleDeg)
                }.toString()
            )
        }
    }
}

/** Диалог настроек полярной фрезеровки. */
@Composable
fun MillingSettingsDialog(
    current: MillingSettings,
    onDismiss: () -> Unit,
    onConfirm: (MillingSettings) -> Unit,
) {
    var s by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Полярная фрезеровка (задел)", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "Параметры для фрезерования в полярных координатах. " +
                            "Генерация УП будет добавлена позже — значения сохраняются.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PrecisionNumField(label = "S шпинделя", value = s.spindleSpeedRpm, unit = "об/мин", decimals = 0, onValueChange = { s = s.copy(spindleSpeedRpm = it) })
                PrecisionNumField(label = "F контура", value = s.contourFeed, unit = "мм/мин", decimals = 0, onValueChange = { s = s.copy(contourFeed = it) })
                PrecisionNumField(label = "Глубина Z", value = s.depthZ, unit = "мм", decimals = 2, onValueChange = { s = s.copy(depthZ = it) })
                PrecisionNumField(label = "Шаг по Z", value = s.stepZ, unit = "мм", decimals = 2, onValueChange = { s = s.copy(stepZ = it) })
                PrecisionNumField(label = "F врезания", value = s.plungeFeed, unit = "мм/мин", decimals = 0, onValueChange = { s = s.copy(plungeFeed = it) })
                PrecisionNumField(label = "⌀ фрезы", value = s.toolDiameter, unit = "мм", decimals = 2, onValueChange = { s = s.copy(toolDiameter = it) })
                PrecisionNumField(label = "Полярный угол", value = s.polarAngleDeg, unit = "°", decimals = 1, onValueChange = { s = s.copy(polarAngleDeg = it) })
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(s) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
