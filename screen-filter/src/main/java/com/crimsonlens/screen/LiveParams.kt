package com.crimsonlens.screen

import com.crimsonlens.color.BuiltInPresets
import com.crimsonlens.color.ColorParams

/**
 * Live parameters shared between the UI thread and the render thread.
 *
 * The UI updates this object whenever the user selects a preset, moves the intensity slider or
 * tunes curves in the Tune screen. The render thread polls [current] once per frame and rebuilds
 * its 3D LUT when [Snapshot.params] changes — so the running filter reacts immediately.
 *
 * A [Snapshot] is an immutable value object swapped atomically through a @Volatile field, which
 * keeps the (params, intensity, preset name) triple consistent between threads.
 */
object LiveParams {

    data class Snapshot(
        val params: ColorParams,
        val intensity: Float,
        val presetName: String?,
        val presetId: String?
    )

    private val defaultSnapshot = Snapshot(
        params = BuiltInPresets.default.params,
        intensity = BuiltInPresets.default.params.intensity,
        presetName = BuiltInPresets.default.name,
        presetId = BuiltInPresets.default.id
    )

    @Volatile
    private var snapshot: Snapshot = defaultSnapshot

    val current: Snapshot
        get() = snapshot

    @JvmStatic
    fun update(
        params: ColorParams,
        intensity: Float = params.intensity,
        presetName: String? = snapshot.presetName,
        presetId: String? = snapshot.presetId
    ) {
        snapshot = Snapshot(
            params = params,
            intensity = sanitizeIntensity(intensity),
            presetName = presetName,
            presetId = presetId
        )
    }

    @JvmStatic
    fun setIntensity(intensity: Float) {
        val currentSnapshot = snapshot
        snapshot = currentSnapshot.copy(intensity = sanitizeIntensity(intensity))
    }

    @JvmStatic
    fun setPresetName(name: String?, id: String? = snapshot.presetId) {
        val currentSnapshot = snapshot
        snapshot = currentSnapshot.copy(presetName = name, presetId = id)
    }

    @JvmStatic
    fun restoreDefault() {
        snapshot = defaultSnapshot
    }

    private fun sanitizeIntensity(value: Float): Float {
        if (value.isNaN()) return 0f
        return value.coerceIn(0f, 1f)
    }
}
