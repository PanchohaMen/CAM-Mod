package com.example.techcalc.cam.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.io.File
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Карточка инструмента в палитре выбора (с фото державки/пластины). */
data class PickerCard(
    val title: String,
    val subtitle: String,
    val details: List<String> = emptyList(),
    val primaryPhoto: String = "",
    val secondaryPhoto: String = "",
    val badge: String = "",
    val compatible: Boolean? = null,
    val compatReason: String? = null,
    /** Доп. текст для поиска (производитель, группа и т.п.). */
    val searchText: String = "",
    /** Элемент уже выбран сейчас. */
    val selected: Boolean = false,
) {
    fun matches(q: String): Boolean {
        if (q.isBlank()) return true
        val needle = q.trim().lowercase()
        return title.lowercase().contains(needle) ||
                subtitle.lowercase().contains(needle) ||
                searchText.lowercase().contains(needle)
    }
}

/** Миниатюра фото инструмента (как в модуле «Инструменты»). */
@Composable
fun ToolPhotoThumb(path: String, size: Dp = 72.dp, onClick: () -> Unit = {}) {
    if (path.isBlank() || !File(path).exists()) {
        Card(
            modifier = Modifier.size(size),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) { }
        return
    }
    AsyncImage(
        model = File(path),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() },
    )
}

@Composable
fun ToolPickCard(item: PickerCard, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (item.compatible != null) {
                    Text(
                        if (item.compatible) "✓" else "⚠",
                        color = if (item.compatible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.primaryPhoto.isNotBlank()) ToolPhotoThumb(item.primaryPhoto, 64.dp)
                if (item.secondaryPhoto.isNotBlank()) ToolPhotoThumb(item.secondaryPhoto, 64.dp)
            }
            Text(item.subtitle, style = MaterialTheme.typography.bodySmall)
            item.details.filter { it.isNotBlank() }.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (item.selected) {
                Text(
                    "✓ ВЫБРАНО",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
            } else if (item.badge.isNotBlank()) {
                Text(item.badge, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
            if (item.compatible == false && item.compatReason != null) {
                Text(item.compatReason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text("Выбрать") }
        }
    }
}

/**
 * Визуальный выбор активной режущей кромки и позиции инструмента.
 *
 * Рисуется контур пластины (для 4 кромок — квадрат), каждый угол
 * пронумерован и кликабелен. Активная кромка выделена заливкой.
 * В центре — кнопка «0» для осевого инструмента.
 * Снизу — переключатель «Перед осью / За осью».
 *
 * Нумерация кромок по стандарту Fanuc (квадратная пластина, перед осью):
 *   1 — правая наружная / main external (bottom / -Z) ★ основная
 *   2 — внутренняя / parting (right / +X)
 *   3 — левая торцевая (top / +Z)
 *   4 — за осью вращения / back tool (left / -X)
 */
@Composable
fun EdgeSelector(
    edgeCount: Int,
    activeEdge: Int,
    toolPosition: com.example.techcalc.cam.core.ToolPosition,
    onSelect: (Int) -> Unit,
    onToolPositionChange: (com.example.techcalc.cam.core.ToolPosition) -> Unit,
    modifier: Modifier = Modifier,
    canvasSize: Dp = 160.dp,
) {
    val n = edgeCount.coerceIn(1, 10)
    val accent = MaterialTheme.colorScheme.primary
    val textMeasurer = androidx.compose.ui.text.rememberTextMeasurer()

    // Индекс вершины, соответствующей выбранной кромке Fanuc.
    // Для Front: fanucEdgeLabel(i) = ((i + 1) % n) + 1
    //   i=0→2, i=1→3, i=2→4, i=3→1
    // Обратная формула: i = (edge - 2 + n) % n
    // Для Back: fanucEdgeLabel(i) = ((n - i) % n) + 1
    //   i=0→1, i=1→4, i=2→3, i=3→2
    // Обратная формула: i = (n - edge + 1 + n) % n
    val isBack = toolPosition == com.example.techcalc.cam.core.ToolPosition.Back
    val activeVertex = if (activeEdge == 0) {
        -1
    } else if (isBack) {
        (2 * n - activeEdge + 1) % n
    } else {
        (activeEdge - 2 + n) % n
    }
    val isAxial = activeEdge == 0

    // Для квадрата — поворот на -45° (стороны параллельны экрану).
    // Для back tool — зеркальное отражение по Z (phaseDeg + 180°).
    val phaseDeg = if (n == 4) {
        if (isBack) 135.0 else -45.0
    } else -90.0

    fun vertexAngle(i: Int): Double = Math.toRadians(phaseDeg + 360.0 * i / n)

    /** Номер кромки по стандарту Fanuc для индекса вершины i. */
    fun fanucEdgeLabel(i: Int, n: Int, isBack: Boolean): Int =
        if (isBack) ((n - i) % n) + 1 else ((i + 1) % n) + 1

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(canvasSize)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .pointerInput(n) {
                        detectTapGestures { tap ->
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val r = minOf(cx, cy) - 26f

                            // Проверяем нажатие на центр (кромка 0 — осевой инструмент)
                            val distToCenter = hypot((tap.x - cx).toDouble(), (tap.y - cy).toDouble())
                            if (distToCenter < 20f) {
                                onSelect(0) // Осевой инструмент
                                return@detectTapGestures
                            }

                            if (n <= 1) return@detectTapGestures
                            // Ищем ближайший угол в пределах радиуса касания.
                            var best = -1
                            var bestDist = Float.MAX_VALUE
                            for (i in 0 until n) {
                                val a = vertexAngle(i)
                                val vx = cx + (r * cos(a)).toFloat()
                                val vy = cy + (r * sin(a)).toFloat()
                                val d = hypot((tap.x - vx).toDouble(), (tap.y - vy).toDouble()).toFloat()
                                if (d < bestDist) { bestDist = d; best = i }
                            }
                            if (best >= 0 && bestDist <= 34f) onSelect(fanucEdgeLabel(best, n, isBack))
                        }
                    },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val r = minOf(cx, cy) - 26f
                    val pts = (0 until n).map { i ->
                        val a = vertexAngle(i)
                        Offset(cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat())
                    }
                    if (n > 1) {
                        val path = Path().apply {
                            pts.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
                            close()
                        }
                        drawPath(path, color = accent.copy(alpha = 0.10f))
                        drawPath(path, color = accent.copy(alpha = 0.55f), style = Stroke(width = 3f))
                    }
                    // Углы — нумерация по стандарту Fanuc.
                    pts.forEachIndexed { i, p ->
                        val fanucEdge = fanucEdgeLabel(i, n, isBack)
                        val isActive = i == activeVertex
                        drawCircle(
                            color = if (isActive) accent else accent.copy(alpha = 0.35f),
                            radius = if (isActive) 16f else 10f,
                            center = p,
                        )
                        // Номер кромки (Fanuc).
                        val layout = textMeasurer.measure(
                            androidx.compose.ui.text.AnnotatedString("$fanucEdge"),
                            style = androidx.compose.ui.text.TextStyle(
                                fontSize = if (isActive) 18.sp else 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = androidx.compose.ui.graphics.Color.White,
                            ),
                        )
                        drawText(
                            textLayoutResult = layout,
                            topLeft = Offset(
                                p.x - layout.size.width / 2f,
                                p.y - layout.size.height / 2f,
                            ),
                        )
                    }
                    // Центр — «0» для осевого инструмента.
                    val zeroRadius = if (isAxial) 14f else 10f
                    drawCircle(
                        color = if (isAxial) accent else accent.copy(alpha = 0.35f),
                        radius = zeroRadius + 4f,
                        center = Offset(cx, cy),
                    )
                    drawCircle(
                        color = if (isAxial) accent.copy(alpha = 0.25f) else accent.copy(alpha = 0.08f),
                        radius = zeroRadius,
                        center = Offset(cx, cy),
                    )
                    val zeroLayout = textMeasurer.measure(
                        androidx.compose.ui.text.AnnotatedString("0"),
                        style = androidx.compose.ui.text.TextStyle(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = androidx.compose.ui.graphics.Color.White,
                        ),
                    )
                    drawText(
                        textLayoutResult = zeroLayout,
                        topLeft = Offset(cx - zeroLayout.size.width / 2f, cy - zeroLayout.size.height / 2f),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Активная кромка",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (isAxial) "Осевая (0)" else if (n <= 1) "Круглая (1 кромка)" else "Кромка $activeEdge из $n",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
                if (!isAxial && n > 1) {
                    Text(
                        "Нажмите на угол пластины,\nкоторым резец привязан\nк заготовке",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Переключатель позиции инструмента (для многокроечных пластин).
        if (n > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = !isBack,
                    onClick = { onToolPositionChange(com.example.techcalc.cam.core.ToolPosition.Front) },
                    label = { Text("Перед осью", fontSize = 11.sp) },
                )
                FilterChip(
                    selected = isBack,
                    onClick = { onToolPositionChange(com.example.techcalc.cam.core.ToolPosition.Back) },
                    label = { Text("За осью", fontSize = 11.sp) },
                )
            }
        }
    }
}
