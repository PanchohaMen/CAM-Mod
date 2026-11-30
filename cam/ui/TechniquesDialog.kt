package com.example.techcalc.cam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.techcalc.AppHeader
import com.example.techcalc.WizardData
import com.example.techcalc.cam.core.SchemeEngine
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup
import com.example.techcalc.cam.core.TechniqueRegistry
import com.example.techcalc.cam.toCamContext
import com.example.techcalc.contour_editor.Contour

/**
 * Отдельное (широкое) окно «Техники».
 *
 * Список всех техник по фазам применения с переключателями и статусом:
 * работает ли техника в текущем контексте (есть ли данные физики и т.д.).
 */
@Composable
fun TechniquesDialog(
    session: CamSession,
    wizardData: WizardData,
    contour: Contour?,
    onDismiss: () -> Unit,
) {
    val ctx = wizardData.toCamContext(contour = contour)
    val techniques = TechniqueRegistry.default().all()
    val grouped: Map<TechniqueGroup, List<Technique<*>>> = techniques
        .groupBy { it.group }
        .toSortedMap(compareBy { SchemeEngine.phaseOrder(it) })

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppHeader(
                    title = "Техники обработки",
                    onBack = onDismiss,
                    applyStatusBarInset = false, // полноэкранный Dialog: системные вставки не нужны
                )
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                Text(
                    "Включено: ${session.selectedTechniqueIds.size} из ${techniques.size} · " +
                            "порядок применения: вход → стружка → отскок → выход → стабилизация → качество",
                    style = MaterialTheme.typography.bodySmall,
                )

                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    grouped.forEach { (group, list) ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(groupLabel(group), style = MaterialTheme.typography.labelLarge)
                                list.forEach { tech ->
                                    val checked = tech.id in session.selectedTechniqueIds
                                    val gate = tech.applicabilityDefault(ctx)
                                    val blockedReason =
                                        (gate as? com.example.techcalc.cam.core.ApplicabilityResult.NotApplicable)?.reason
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(tech.displayName, style = MaterialTheme.typography.bodyMedium)
                                            val hint = tech.statusHint(ctx)
                                            val conflicts = tech.conflictsWith.filter {
                                                it != tech.id && it in session.selectedTechniqueIds
                                            }
                                            Text(
                                                blockedReason ?: hint ?: "работает",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = when {
                                                    blockedReason != null -> MaterialTheme.colorScheme.error
                                                    hint != null -> MaterialTheme.colorScheme.onSurfaceVariant
                                                    else -> MaterialTheme.colorScheme.primary
                                                },
                                            )
                                            if (conflicts.isNotEmpty()) {
                                                Text(
                                                    "Конфликт с: ${conflicts.joinToString()}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            }
                                            if (tech.parameterSpec.isNotEmpty()) {
                                                Text(
                                                    tech.parameterSpec.joinToString(" · ") {
                                                        "${it.displayName}=${it.default}${if (it.unit.isNotBlank()) " ${it.unit}" else ""}"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        }
                                        Switch(
                                            checked = checked,
                                            enabled = blockedReason == null,
                                            onCheckedChange = { on ->
                                                session.selectedTechniqueIds =
                                                    if (on) session.selectedTechniqueIds + tech.id
                                                    else session.selectedTechniqueIds - tech.id
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

private fun groupLabel(group: TechniqueGroup): String = when (group) {
    TechniqueGroup.ENTRY -> "ВХОД В МАТЕРИАЛ"
    TechniqueGroup.CHIP -> "УПРАВЛЕНИЕ СТРУЖКОЙ"
    TechniqueGroup.RETRACT -> "ОТСКОК"
    TechniqueGroup.EXIT -> "ВЫХОД ИЗ МАТЕРИАЛА"
    TechniqueGroup.STAB -> "СТАБИЛИЗАЦИЯ"
    TechniqueGroup.QUAL -> "КАЧЕСТВО ПОВЕРХНОСТИ"
    TechniqueGroup.THREAD -> "РЕЗЬБА"
    TechniqueGroup.AUX -> "ОХЛАЖДЕНИЕ И ОСНАСТКА"
}
