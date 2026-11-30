package com.example.techcalc.cam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import com.example.techcalc.WizardData
import com.example.techcalc.ToolHolder
import com.example.techcalc.InsertPlate
import com.example.techcalc.PrecisionNumField
import com.example.techcalc.applyOverhang
import com.example.techcalc.cam.core.SetupToolEntry
import com.example.techcalc.cam.core.ToolPosition
import com.example.techcalc.cam.core.ToolSetupMap
import com.example.techcalc.cam.core.toInsertSpec
import com.example.techcalc.cam.core.usableEdgeCount
import com.example.techcalc.ToolStorage

/**
 * Карта наладки — полноэкранная страница CAM.
 *
 * На каждую строку: державка (из модуля Tool) + пластина (из модуля Insert) +
 * позиция револьвера и корректоры. Правка вылета сразу пишется в базу
 * инструментов (ToolHolder.maxOverhang) и сохраняется.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupSheetScreen(
    session: CamSession,
    wizardData: WizardData,
    onBack: () -> Unit,
    onHoldersChange: (MutableList<ToolHolder>) -> Unit,
    onInsertsChange: (MutableList<InsertPlate>) -> Unit,
    onMasterPairChange: (ToolHolder?, InsertPlate?) -> Unit,
) {
    // Состояние выбора: какая строка редактируется (null = основная страница,
    // -1 = новая строка).
    var holderPickerFor by remember { mutableStateOf<Int?>(null) }
    var insertPickerFor by remember { mutableStateOf<Int?>(null) }
    var pendingHolderIso by remember { mutableStateOf("") }

    fun holderByIso(iso: String): ToolHolder? =
        wizardData.toolHolders.firstOrNull { it.isoCode.equals(iso, ignoreCase = true) }

    fun insertByIso(iso: String): InsertPlate? =
        wizardData.insertPlates.firstOrNull { it.isoCode.equals(iso, ignoreCase = true) }

    fun isMasterRow(e: SetupToolEntry): Boolean =
        e.holderIso.equals(wizardData.currentHolder?.isoCode ?: "", ignoreCase = true) &&
                e.insertIso.equals(wizardData.currentInsert?.isoCode ?: "", ignoreCase = true) &&
                e.holderIso.isNotBlank() && e.insertIso.isNotBlank()

    val masterName = wizardData.currentHolder?.let { h ->
        wizardData.currentInsert?.let { i -> "${h.isoCode} + ${i.isoCode}" }
    }

    // ── Экран выбора державки/пластины ──
    val pickerHolder = holderPickerFor
    val pickerInsert = insertPickerFor

    if (pickerHolder != null) {
        PickerScreen(
            title = "Выбор державки",
            onBack = { holderPickerFor = null },
            items = wizardData.toolHolders.map { holder ->
                val rowInsertIso = session.tools.entries.getOrNull(pickerHolder).takeIf { pickerHolder >= 0 }?.insertIso
                val ins = rowInsertIso?.takeIf { it.isNotBlank() }?.let { insertByIso(it) }
                PickerCard(
                    title = holder.isoCode,
                    subtitle = "${holder.manufacturer} · ${holder.category.displayName}",
                    details = listOf(
                        "Lсв = ${holder.maxOverhang} мм",
                        "Сечение ${holder.parsed.shankWidth.toInt()}×${holder.parsed.shankHeight.toInt()} мм",
                    ),
                    primaryPhoto = holder.photoPath,
                    searchText = holder.manufacturer + " " + holder.category.displayName,
                    selected = holder.isoCode.equals(
                        session.tools.entries.getOrNull(pickerHolder)?.holderIso ?: wizardData.currentHolder?.isoCode ?: "",
                        ignoreCase = true,
                    ),
                    compatible = ins?.let { ToolStorage.checkCompatibility(holder, it).compatible },
                    compatReason = ins?.let { ToolStorage.checkCompatibility(holder, it).reason },
                )
            },
        ) { idx ->
            val iso = wizardData.toolHolders[idx].isoCode
            holderPickerFor = null
            if (pickerHolder >= 0) {
                val entry = session.tools.entries.getOrNull(pickerHolder)
                if (entry != null) {
                    session.tools = session.tools.withAssembly(entry.turretPosition, iso, null)
                    if (isMasterRow(entry)) onMasterPairChange(holderByIso(iso), insertByIso(entry.insertIso))
                }
            } else {
                pendingHolderIso = iso
                insertPickerFor = -1   // дальше — выбор пластины для новой строки
            }
        }
        return
    }

    if (pickerInsert != null) {
        PickerScreen(
            title = "Выбор пластины",
            onBack = { insertPickerFor = null; pendingHolderIso = "" },
            items = wizardData.insertPlates.map { ins ->
                val rowHolderIso = if (pickerInsert >= 0) session.tools.entries.getOrNull(pickerInsert)?.holderIso
                    else pendingHolderIso
                val holder = rowHolderIso?.takeIf { it.isNotBlank() }?.let { holderByIso(it) }
                PickerCard(
                    title = ins.isoCode,
                    subtitle = "${ins.manufacturer} · ${ins.parsed.shape?.displayName ?: "—"} · ${ins.grade}",
                    details = listOf(
                        ins.description,
                        "Группы: ${ins.materialGroupsShort}",
                        "rε=${ins.parsed.noseRadius} · режимы: ap ${ins.apMin}–${ins.apMax}, S ${ins.feedMin}–${ins.feedMax}",
                    ),
                    primaryPhoto = ins.photoPath,
                    searchText = ins.manufacturer + " " + ins.grade + " " + ins.description,
                    selected = ins.isoCode.equals(
                        session.tools.entries.getOrNull(pickerInsert)?.insertIso ?: wizardData.currentInsert?.isoCode ?: "",
                        ignoreCase = true,
                    ),
                    compatible = holder?.let { ToolStorage.checkCompatibility(it, ins).compatible },
                    compatReason = holder?.let { ToolStorage.checkCompatibility(it, ins).reason },
                )
            },
        ) { idx ->
            val iso = wizardData.insertPlates[idx].isoCode
            insertPickerFor = null
            if (pickerInsert >= 0) {
                val entry = session.tools.entries.getOrNull(pickerInsert)
                if (entry != null) {
                    session.tools = session.tools.withAssembly(entry.turretPosition, null, iso)
                    if (isMasterRow(entry)) onMasterPairChange(holderByIso(entry.holderIso), insertByIso(iso))
                }
            } else {
                // Создать новую строку с выбранной парой.
                val nextPos = ((session.tools.entries.maxOfOrNull { it.turretPosition } ?: 0) + 1)
                val newEntry = SetupToolEntry(
                    turretPosition = nextPos,
                    geometryOffset = nextPos,
                    wearOffset = nextPos + 10,
                    label = "T$nextPos",
                    holderIso = pendingHolderIso,
                    insertIso = iso,
                )
                session.tools = session.tools.add(newEntry)
                session.activeToolIndex = session.tools.entries.indexOfFirst { it.turretPosition == nextPos }
                pendingHolderIso = ""
            }
        }
        return
    }

    // ── Основная страница ──
    Scaffold(
        topBar = { CamTopBar(title = "КАРТА НАЛАДКИ", onBack = onBack) },
    ) { inner ->
        Surface(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Шапка: программа и сводка
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PrecisionNumField(
                                label = "Программа O",
                                value = session.programNumber.toDouble(),
                                decimals = 0, minValue = 1.0, maxValue = 9999.0,
                            ) { session.programText = it.toInt().coerceAtLeast(1).toString() }
                            Text(
                                "Активный: T${String.format(java.util.Locale.US, "%02d%02d", session.turret, session.geomOffset)}" +
                                        " · кор. изн. ${session.wearOffset} · позиций: ${session.tools.entries.size}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                masterName?.let { "Из мастера: $it" }
                                    ?: "Инструмент в мастере не задан (будет резервный).",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (masterName == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (session.tools.entries.isEmpty()) {
                    item {
                        Text(
                            "Список пуст. Добавьте инструмент кнопкой ниже.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }

                itemsIndexed(session.tools.entries) { index, entry ->
                    val holder = holderByIso(entry.holderIso)
                    val insert = insertByIso(entry.insertIso)
                    val compat = if (holder != null && insert != null) ToolStorage.checkCompatibility(holder, insert) else null

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (session.activeToolIndex == index)
                                MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surface,
                        ),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = session.activeToolIndex == index,
                                    onClick = {
                                        session.activeToolIndex = index
                                        session.turretText = entry.turretPosition.toString()
                                        session.geomText = entry.geometryOffset.toString()
                                        session.wearText = entry.wearOffset.toString()
                                    },
                                )
                                Text(
                                    "${session.tools.tCode(entry)} · Поз. ${entry.turretPosition}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = {
                                    session.tools = session.tools.remove(entry.turretPosition)
                                    if (session.activeToolIndex >= session.tools.entries.size) {
                                        session.activeToolIndex = (session.tools.entries.size - 1).coerceAtLeast(0)
                                    }
                                }) { Text("✕") }
                            }

                            if (isMasterRow(entry)) {
                                Text(
                                    "АКТИВНЫЙ В МАСТЕРЕ",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            // Державка
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Державка: ${entry.holderIso.ifBlank { "не выбрана" }}", style = MaterialTheme.typography.bodyMedium)
                                    if (holder != null) Text(
                                        "${holder.manufacturer} · ${holder.category.displayName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                OutlinedButton(onClick = { holderPickerFor = index }) { Text("Выбрать") }
                            }

                            // Пластина
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Пластина: ${entry.insertIso.ifBlank { "не выбрана" }}", style = MaterialTheme.typography.bodyMedium)
                                    if (insert != null) Text(
                                        "${insert.parsed.shape?.displayName ?: "—"} · ${insert.grade}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                OutlinedButton(onClick = { insertPickerFor = index }) { Text("Выбрать") }
                            }

                            // Фото активной пары.
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (holder != null && holder.photoPath.isNotBlank()) ToolPhotoThumb(holder.photoPath, 64.dp)
                                if (insert != null && insert.photoPath.isNotBlank()) ToolPhotoThumb(insert.photoPath, 64.dp)
                            }

                            // Вылет державки — сразу в базу инструментов.
                            if (holder != null) {
                                PrecisionNumField(
                                    label = "Вылет державки Lсв",
                                    value = holder.maxOverhang,
                                    unit = "мм",
                                    decimals = 1, minValue = 0.0, maxValue = 500.0, defaultStep = 1.0,
                                ) { v ->
                                    val newList = wizardData.toolHolders.toMutableList()
                                    onHoldersChange(applyOverhang(newList, entry.holderIso, v))
                                    if (isMasterRow(entry)) onMasterPairChange(newList.firstOrNull { it.isoCode.equals(entry.holderIso, true) }, wizardData.currentInsert)
                                }
                            }

                            // Позиция и корректоры
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = entry.turretPosition.toString(),
                                    onValueChange = { txt -> txt.toIntOrNull()?.let { v ->
                                        session.tools = session.tools.remove(entry.turretPosition).add(entry.copy(turretPosition = v))
                                        session.activeToolIndex = session.tools.entries.indexOfFirst { it.turretPosition == v }
                                    } },
                                    label = { Text("Поз.") }, singleLine = true, modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = entry.geometryOffset.toString(),
                                    onValueChange = { txt -> txt.toIntOrNull()?.let { v -> session.tools = session.tools.add(entry.copy(geometryOffset = v)) } },
                                    label = { Text("Геом.") }, singleLine = true, modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = entry.wearOffset.toString(),
                                    onValueChange = { txt -> txt.toIntOrNull()?.let { v -> session.tools = session.tools.add(entry.copy(wearOffset = v)) } },
                                    label = { Text("Кор. износа") }, singleLine = true, modifier = Modifier.weight(1f),
                                )
                            }

                            // Режущая кромка — визуальный выбор по контуру пластины.
                            if (insert != null) {
                                val usable = insert.toInsertSpec().shape.usableEdgeCount()
                                EdgeSelector(
                                    edgeCount = usable,
                                    activeEdge = entry.edgeNumber,
                                    toolPosition = entry.toolPosition,
                                    onSelect = { v ->
                                        session.tools = session.tools.withEdge(entry.turretPosition, v)
                                    },
                                    onToolPositionChange = { pos ->
                                        session.tools = session.tools.withToolPosition(entry.turretPosition, pos)
                                    },
                                )
                            }

                            if (compat != null && !compat.compatible) {
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        compat.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Button(
                        onClick = { holderPickerFor = -1 },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    ) { Text("＋ Добавить инструмент") }
                }
            }
        }
    }
}

/** Экран выбора инструмента (державки/пластины) с фото и поиском. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickerScreen(
    title: String,
    onBack: () -> Unit,
    items: List<PickerCard>,
    onPick: (Int) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    // Поиск → совместимые вверх.
    val order = items.indices
        .filter { items[it].matches(query) }
        .sortedByDescending { items[it].compatible == true }
    Scaffold(
        topBar = { CamTopBar(title = title, onBack = onBack, backLabel = "Отмена") },
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Поиск по ISO-коду / производителю", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Text(
                    "Найдено: ${order.size} из ${items.size}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (order.isEmpty()) {
                item {
                    Text(
                        "Ничего не найдено.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
            items(order) { idx ->
                ToolPickCard(item = items[idx], onClick = { onPick(idx) })
            }
        }
    }
}

/** Сохранение карты наладки в файл. */
object ToolSetupFile {
    fun load(file: java.io.File): ToolSetupMap =
        if (file.exists()) runCatching { ToolSetupMap.fromJson(file.readText()) }.getOrDefault(ToolSetupMap())
        else ToolSetupMap()

    fun save(file: java.io.File, map: ToolSetupMap) {
        runCatching { file.writeText(ToolSetupMap.toJson(map)) }
    }
}
