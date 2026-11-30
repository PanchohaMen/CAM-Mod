package com.example.techcalc.cam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import com.example.techcalc.cam.core.CuttingTool
import com.example.techcalc.cam.core.TapKind

/**
 * Окно добавления осевого/вращающегося инструмента (сверло/фреза/метчик).
 * Поле «Фото» хранит путь к файлу — превью подхватывает существующая
 * галерея приложения.
 */
private enum class ToolKind(val label: String) { DRILL("Сверло"), MILL("Фреза"), TAP("Метчик") }

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CuttingToolDialog(
    onDismiss: () -> Unit,
    onSave: (CuttingTool) -> Unit,
) {
    var kind by remember { mutableStateOf(ToolKind.DRILL) }
    var expanded by remember { mutableStateOf(false) }

    var name by remember { mutableStateOf("") }
    var diameter by remember { mutableStateOf("") }
    var length by remember { mutableStateOf("") }
    var pitch by remember { mutableStateOf("") }
    var photoPath by remember { mutableStateOf("") }

    val context = LocalContext.current
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val dir = File(context.filesDir, "tool_photos").apply { mkdirs() }
            val file = File(dir, "tool_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            photoPath = file.absolutePath
        }
    }

    // Камера: снимок во временный файл, затем переносим в tool_photos.
    var pendingCapture by remember { mutableStateOf<File?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val tmp = pendingCapture
        if (ok && tmp != null && tmp.exists()) {
            val dir = File(context.filesDir, "tool_photos").apply { mkdirs() }
            val dst = File(dir, "tool_${System.currentTimeMillis()}.jpg")
            tmp.copyTo(dst, overwrite = true)
            tmp.delete()
            photoPath = dst.absolutePath
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый инструмент") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                    OutlinedTextField(
                        value = kind.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Тип") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth(),
                    )
                    androidx.compose.material3.DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        ToolKind.entries.forEach { k ->
                            DropdownMenuItem(text = { Text(k.label) }, onClick = { kind = k; expanded = false })
                        }
                    }
                }

                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Обозначение") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = diameter, onValueChange = { diameter = it }, label = { Text("Диаметр, мм") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (kind != ToolKind.TAP) {
                    OutlinedTextField(value = length, onValueChange = { length = it }, label = { Text("Длина рабочей части, мм") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                if (kind == ToolKind.TAP) {
                    OutlinedTextField(value = pitch, onValueChange = { pitch = it }, label = { Text("Шаг, мм") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(value = photoPath, onValueChange = { photoPath = it }, label = { Text("Фото (путь к файлу)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { photoPicker.launch("image/*") }, modifier = Modifier.weight(1f)) {
                        Text("Галерея…")
                    }
                    Button(
                        onClick = {
                            val dir = File(context.cacheDir, "cam_temp").apply { mkdirs() }
                            val tmp = File(dir, "capture_${System.currentTimeMillis()}.jpg")
                            pendingCapture = tmp
                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                tmp,
                            )
                            takePicture.launch(uri)
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Камера")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && (diameter.toDoubleOrNull() ?: 0.0) > 0.0,
                onClick = {
                    val d = diameter.toDoubleOrNull() ?: 0.0
                    val l = length.toDoubleOrNull() ?: (d * 8.0)
                    val id = name.ifBlank { "tool_${System.currentTimeMillis()}" }
                    val tool: CuttingTool = when (kind) {
                        ToolKind.DRILL -> CuttingTool.SolidDrill(
                            id = id, name = name, diameter = d,
                            fluteLength = l, overallLength = l + 20.0, photoPath = photoPath,
                        )
                        ToolKind.MILL -> CuttingTool.EndMill(
                            id = id, name = name, diameter = d,
                            fluteLength = l, overallLength = l + 20.0, photoPath = photoPath,
                        )
                        ToolKind.TAP -> CuttingTool.Tap(
                            id = id, name = name, nominalDiameter = d,
                            pitch = pitch.toDoubleOrNull() ?: 1.0, kind = TapKind.Machine, photoPath = photoPath,
                        )
                    }
                    onSave(tool)
                },
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
