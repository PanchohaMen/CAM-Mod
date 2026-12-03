package com.example.techcalc.cam.core

/** Одна операция в дереве: схема + инструмент + переопределения параметров. */
data class CamOperation(
    val id: String,
    val schemeId: String,
    val toolId: String? = null,
    val overrides: Map<String, Double> = emptyMap(),
    val flags: CamOperationFlags = CamOperationFlags(),
)

/**
 * Пер-операционные флаги. `null` — наследовать программную настройку.
 *
 * `compensation` хранится, но пока НЕ применяется пооперационно:
 * коррекция rε в `NCGenerator` берётся из `SetupSheet.useToolCompensation`
 * (программный флаг). Пооперационная коррекция — следующий шаг.
 */
data class CamOperationFlags(
    val autoFace: Boolean? = null,
    val compensation: Boolean? = null,
    val optimize: Boolean? = null,
)

/**
 * Дерево операций с undo/redo.
 *
 * Хранит иммутабельные снимки списка; любое изменение (add/remove/update/move)
 * кладёт предыдущее состояние в стек отмены.
 */
class CamOperationList(initial: List<CamOperation> = emptyList()) {

    private val undoStack = ArrayDeque<List<CamOperation>>()
    private val redoStack = ArrayDeque<List<CamOperation>>()

    var items: List<CamOperation> = initial.toList()
        private set

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** Заменить весь список (загрузка проекта) без записи в undo. */
    fun replaceAll(list: List<CamOperation>) {
        undoStack.clear()
        redoStack.clear()
        items = list.toList()
    }

    fun add(op: CamOperation) = mutate { it + op }

    fun remove(id: String) = mutate { list -> list.filterNot { it.id == id } }

    fun update(op: CamOperation) = mutate { list -> list.map { if (it.id == op.id) op else it } }

    fun move(fromIndex: Int, toIndex: Int) = mutate { list ->
        if (fromIndex !in list.indices || toIndex !in list.indices) {
            list
        } else {
            list.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        }
    }

    fun undo(): Boolean {
        val prev = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(items)
        items = prev
        return true
    }

    fun redo(): Boolean {
        val next = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(items)
        items = next
        return true
    }

    private inline fun mutate(transform: (List<CamOperation>) -> List<CamOperation>) {
        val next = transform(items)
        if (next == items) return
        undoStack.addLast(items)
        redoStack.clear()
        items = next
    }
}
