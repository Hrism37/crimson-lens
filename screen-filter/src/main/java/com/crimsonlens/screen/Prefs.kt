package com.crimsonlens.screen

import android.content.Context
import android.content.SharedPreferences
import com.crimsonlens.color.BuiltInPresets

/**
 * Small SharedPreferences wrapper for screen-filter settings.
 *
 * Only the default preset id is persisted for the colour state; live parameters always come from
 * the selected preset in [com.crimsonlens.color.PresetRepository]. A tuned preset is saved as a
 * preset and becomes the default when the user chooses "设为默认".
 */
class Prefs private constructor(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    var defaultPresetId: String
        get() = sp.getString(KEY_DEFAULT_PRESET_ID, BuiltInPresets.DEFAULT_ID)
            ?.takeIf { it.isNotBlank() } ?: BuiltInPresets.DEFAULT_ID
        set(value) {
            sp.edit().putString(KEY_DEFAULT_PRESET_ID, value).apply()
        }

    /** Render scale for the virtual display: 1.0 (original), 0.75 or 0.5. */
    var renderScale: Float
        get() = sp.getFloat(KEY_RENDER_SCALE, 1f).let { if (it == 0.75f || it == 0.5f) it else 1f }
        set(value) {
            val safe = when (value) {
                0.75f -> 0.75f
                0.5f -> 0.5f
                else -> 1f
            }
            sp.edit().putFloat(KEY_RENDER_SCALE, safe).apply()
        }

    /** When enabled, BootReceiver posts a "tap to start" notification after boot (never auto-captures). */
    var bootStartEnabled: Boolean
        get() = sp.getBoolean(KEY_BOOT_START_ENABLED, false)
        set(value) {
            sp.edit().putBoolean(KEY_BOOT_START_ENABLED, value).apply()
        }

    /** Whether the floating control pill is shown while the filter is running. */
    var overlayControlEnabled: Boolean
        get() = sp.getBoolean(KEY_OVERLAY_CONTROL_ENABLED, true)
        set(value) {
            sp.edit().putBoolean(KEY_OVERLAY_CONTROL_ENABLED, value).apply()
        }

    /** Opacity of the floating control window (clamped to [MIN_OVERLAY_OPACITY]..1). */
    var overlayOpacity: Float
        get() = sp.getFloat(KEY_OVERLAY_OPACITY, DEFAULT_OVERLAY_OPACITY)
            .coerceIn(MIN_OVERLAY_OPACITY, 1f)
        set(value) {
            sp.edit().putFloat(KEY_OVERLAY_OPACITY, value.coerceIn(MIN_OVERLAY_OPACITY, 1f)).apply()
        }

    /** Global filter strength 0..1, kept across restarts. */
    var filterIntensity: Float
        get() = sp.getFloat(KEY_FILTER_INTENSITY, 1f).let { if (it.isNaN()) 1f else it.coerceIn(0f, 1f) }
        set(value) {
            val safe = if (value.isNaN()) 1f else value.coerceIn(0f, 1f)
            sp.edit().putFloat(KEY_FILTER_INTENSITY, safe).apply()
        }

    /** When enabled, the control pill / home status also shows the current frames-per-second. */
    var showPerformance: Boolean
        get() = sp.getBoolean(KEY_SHOW_PERFORMANCE, false)
        set(value) {
            sp.edit().putBoolean(KEY_SHOW_PERFORMANCE, value).apply()
        }

    /** Has the user denied the last Shizuku runtime permission request? */
    var shizukuDenied: Boolean
        get() = sp.getBoolean(KEY_SHIZUKU_DENIED, false)
        set(value) {
            sp.edit().putBoolean(KEY_SHIZUKU_DENIED, value).apply()
        }

    /** Floating control position in pixels; -1 means "not set yet". */
    var controlX: Int
        get() = sp.getInt(KEY_CONTROL_X, -1)
        set(value) {
            sp.edit().putInt(KEY_CONTROL_X, value).apply()
        }

    var controlY: Int
        get() = sp.getInt(KEY_CONTROL_Y, -1)
        set(value) {
            sp.edit().putInt(KEY_CONTROL_Y, value).apply()
        }

    /** Collapsed state of the floating control (small dot vs. pill). */
    var controlCollapsed: Boolean
        get() = sp.getBoolean(KEY_CONTROL_COLLAPSED, false)
        set(value) {
            sp.edit().putBoolean(KEY_CONTROL_COLLAPSED, value).apply()
        }

    companion object {
        const val FILE_NAME = "crimson_screen_filter"
        const val MIN_OVERLAY_OPACITY = 0.4f
        const val DEFAULT_OVERLAY_OPACITY = 0.85f

        private const val KEY_DEFAULT_PRESET_ID = "default_preset_id"
        private const val KEY_RENDER_SCALE = "render_scale"
        private const val KEY_BOOT_START_ENABLED = "boot_start_enabled"
        private const val KEY_OVERLAY_CONTROL_ENABLED = "overlay_control_enabled"
        private const val KEY_OVERLAY_OPACITY = "overlay_opacity"
        private const val KEY_FILTER_INTENSITY = "filter_intensity"
        private const val KEY_SHOW_PERFORMANCE = "show_performance"
        private const val KEY_SHIZUKU_DENIED = "shizuku_denied"
        private const val KEY_CONTROL_X = "control_x"
        private const val KEY_CONTROL_Y = "control_y"
        private const val KEY_CONTROL_COLLAPSED = "control_collapsed"

        @Volatile
        private var instance: Prefs? = null

        @JvmStatic
        fun get(context: Context): Prefs {
            val existing = instance
            if (existing != null) return existing
            synchronized(this) {
                val again = instance
                if (again != null) return again
                return Prefs(context.applicationContext).also { instance = it }
            }
        }
    }
}
