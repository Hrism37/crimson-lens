package com.crimsonlens.ui.tune

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.crimsonlens.color.ColorParams
import com.crimsonlens.color.CurveChannel
import com.crimsonlens.color.CurveSpec
import com.crimsonlens.color.Curves
import com.crimsonlens.color.RedProtectionParams

/** Returns the curve for [channel] inside this parameter set. */
fun ColorParams.curveOf(channel: CurveChannel): CurveSpec = when (channel) {
    CurveChannel.MASTER -> master
    CurveChannel.RED -> red
    CurveChannel.GREEN -> green
    CurveChannel.BLUE -> blue
}

/** Copy of this parameter set with [channel]'s curve replaced by [spec]. */
fun ColorParams.withCurve(channel: CurveChannel, spec: CurveSpec): ColorParams = when (channel) {
    CurveChannel.MASTER -> copy(master = spec)
    CurveChannel.RED -> copy(red = spec)
    CurveChannel.GREEN -> copy(green = spec)
    CurveChannel.BLUE -> copy(blue = spec)
}

/**
 * Editing state for the tune screen: live parameter edits plus committed undo/redo snapshots.
 *
 * Live edits (drag, slider movement) do not touch history; [commit] is called once per gesture.
 * [dirty] means params differ from the last loaded / saved baseline.
 */
class CurveEditState(initial: ColorParams) {

    var params: ColorParams by mutableStateOf(initial)
        private set

    private var selectedChannel: CurveChannel by mutableStateOf(CurveChannel.MASTER)

    /** Currently selected curve channel. */
    val channel: CurveChannel get() = selectedChannel

    private var baseline: ColorParams by mutableStateOf(initial)
    private var committed: ColorParams by mutableStateOf(initial)
    private val undoStack = mutableStateListOf<ColorParams>()
    private val redoStack = mutableStateListOf<ColorParams>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val dirty: Boolean get() = params != baseline

    /** New baseline; clears undo/redo, keeps the selected channel. */
    fun load(params: ColorParams) {
        this.params = params
        baseline = params
        committed = params
        undoStack.clear()
        redoStack.clear()
    }

    fun setChannel(channel: CurveChannel) {
        selectedChannel = channel
    }

    /** Replaces the current channel's curve without touching history. */
    fun updateCurveLive(spec: CurveSpec) {
        params = params.withCurve(channel, Curves.sanitize(spec))
    }

    fun updateRedProtectionLive(p: RedProtectionParams) {
        params = params.copy(redProtection = p)
    }

    /** Clamps to 0..1. */
    fun setIntensityLive(v: Float) {
        params = params.copy(intensity = v.coerceIn(0f, 1f))
    }

    /** Pushes the previous committed snapshot if [params] changed; clears redo. */
    fun commit() {
        if (params != committed) {
            undoStack.add(committed)
            committed = params
            redoStack.clear()
        }
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val previous = undoStack.removeAt(undoStack.lastIndex)
        redoStack.add(params)
        params = previous
        committed = previous
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val next = redoStack.removeAt(redoStack.lastIndex)
        undoStack.add(params)
        params = next
        committed = next
    }

    /** All curves back to linear, default red protection, intensity 1f. */
    fun reset() {
        val defaults = ColorParams()
        if (params == defaults) return
        undoStack.add(committed)
        redoStack.clear()
        committed = defaults
        params = defaults
    }

    /** Marks the current params as the new baseline; keeps the undo stack. */
    fun markSaved() {
        baseline = params
        committed = params
    }
}
