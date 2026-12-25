package com.unravel.lifelab.nativeapp

class NoteEditHistory(initial: NoteEditResult, private val limit: Int = 50) {
    init {
        require(limit >= 1) { "limit must be at least 1" }
    }

    private var currentState: NoteEditResult = initial
    private val undoStack = ArrayDeque<NoteEditResult>()
    private val redoStack = ArrayDeque<NoteEditResult>()

    val current: NoteEditResult
        get() = currentState

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    fun commit(next: NoteEditResult, composing: Boolean = false) {
        if (composing) return

        if (next.text == currentState.text) {
            currentState = next
            return
        }

        undoStack.addLast(currentState)
        while (undoStack.size > limit) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        currentState = next
    }

    fun undo(): NoteEditResult {
        if (undoStack.isEmpty()) return currentState

        redoStack.addLast(currentState)
        while (redoStack.size > limit) {
            redoStack.removeFirst()
        }
        currentState = undoStack.removeLast()
        return currentState
    }

    fun redo(): NoteEditResult {
        if (redoStack.isEmpty()) return currentState

        undoStack.addLast(currentState)
        while (undoStack.size > limit) {
            undoStack.removeFirst()
        }
        currentState = redoStack.removeLast()
        return currentState
    }
}
