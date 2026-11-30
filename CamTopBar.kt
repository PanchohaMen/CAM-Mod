package com.example.techcalc.cam.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.techcalc.AppHeader

/**
 * Единая шапка всех экранов модуля CAM.
 *
 * Делегирует в общий AppHeader, поэтому стрелка «назад» и заголовок
 * совпадают со всем приложением (шаги мастера, калькулятор, станок,
 * инструменты, проекты). Кнопка действия справа остаётся TextButton.
 *
 * @param backLabel оставлен для совместимости вызовов; визуально не
 *        используется (канон «назад» — стрелка «‹»).
 */
@Composable
fun CamTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    backLabel: String = "Назад",
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    AppHeader(
        title = title,
        onBack = onBack,
        actions = {
            if (actionLabel != null && onAction != null) {
                TextButton(
                    onClick = onAction,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text(
                        actionLabel,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    )
}
