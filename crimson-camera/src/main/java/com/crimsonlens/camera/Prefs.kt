package com.crimsonlens.camera

import android.content.Context
import android.content.SharedPreferences
import com.crimsonlens.color.BuiltInPresets
import com.crimsonlens.color.RedProtectionParams

/**
 * SharedPreferences-backed settings for 赤曜相机.
 *
 * All getters clamp values read from disk so a corrupted file or an older version of the app
 * can never hand out-of-range parameters to the color pipeline.
 */
class Prefs(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    /** JPEG compression quality (90 / 95 / 100). */
    var photoQuality: Int
        get() = prefs.getInt(KEY_PHOTO_QUALITY, DEFAULT_PHOTO_QUALITY).coerceIn(85, 100)
        set(value) {
            prefs.edit().putInt(KEY_PHOTO_QUALITY, value.coerceIn(85, 100)).apply()
        }

    /** "1080p" (1920×1080) or "720p" (1280×720). */
    var videoResolution: String
        get() = if (prefs.getString(KEY_VIDEO_RESOLUTION, RES_1080P) == RES_720P) RES_720P else RES_1080P
        set(value) {
            prefs.edit().putString(KEY_VIDEO_RESOLUTION, if (value == RES_720P) RES_720P else RES_1080P).apply()
        }

    /** Target encoder frame rate: 30 or 60. */
    var videoFps: Int
        get() = if (prefs.getInt(KEY_VIDEO_FPS, DEFAULT_FPS) >= 60) 60 else 30
        set(value) {
            prefs.edit().putInt(KEY_VIDEO_FPS, if (value >= 60) 60 else 30).apply()
        }

    /** Record microphone audio with videos. */
    var recordAudio: Boolean
        get() = prefs.getBoolean(KEY_RECORD_AUDIO, true)
        set(value) {
            prefs.edit().putBoolean(KEY_RECORD_AUDIO, value).apply()
        }

    /** Preset used at app launch (unless a valid more-recent selection exists). */
    var defaultPresetId: String
        get() = prefs.getString(KEY_DEFAULT_PRESET_ID, BuiltInPresets.DEFAULT_ID) ?: BuiltInPresets.DEFAULT_ID
        set(value) {
            prefs.edit().putString(KEY_DEFAULT_PRESET_ID, value).apply()
        }

    /** Last preset selected on the camera screen. Empty when nothing has been selected yet. */
    var lastPresetId: String
        get() = prefs.getString(KEY_LAST_PRESET_ID, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_LAST_PRESET_ID, value).apply()
        }

    /** Red-protection defaults applied as the initial state when tuning a built-in preset. */
    fun defaultRedProtection(): RedProtectionParams = RedProtectionParams(
        enabled = prefs.getBoolean(KEY_RP_ENABLED, DEFAULTS.enabled),
        hueCenterDeg = 0f,
        hueRangeDeg = prefs.getFloat(KEY_RP_HUE_RANGE, DEFAULTS.hueRangeDeg).coerceIn(5f, 90f),
        hueToleranceDeg = prefs.getFloat(KEY_RP_HUE_TOLERANCE, DEFAULTS.hueToleranceDeg).coerceIn(0f, 45f),
        minSaturation = prefs.getFloat(KEY_RP_MIN_SAT, DEFAULTS.minSaturation).coerceIn(0f, 1f),
        redBoost = prefs.getFloat(KEY_RP_RED_BOOST, DEFAULTS.redBoost).coerceIn(-0.5f, 1f),
        nonRedDesaturation = prefs.getFloat(KEY_RP_NON_RED_DESAT, DEFAULTS.nonRedDesaturation).coerceIn(0f, 1f),
        feather = prefs.getFloat(KEY_RP_FEATHER, DEFAULTS.feather).coerceIn(0f, 1f)
    )

    /** Persists the red-protection defaults. [RedProtectionParams.hueCenterDeg] is fixed at 0. */
    fun setDefaultRedProtection(p: RedProtectionParams) {
        prefs.edit()
            .putBoolean(KEY_RP_ENABLED, p.enabled)
            .putFloat(KEY_RP_HUE_RANGE, p.hueRangeDeg.coerceIn(5f, 90f))
            .putFloat(KEY_RP_HUE_TOLERANCE, p.hueToleranceDeg.coerceIn(0f, 45f))
            .putFloat(KEY_RP_MIN_SAT, p.minSaturation.coerceIn(0f, 1f))
            .putFloat(KEY_RP_RED_BOOST, p.redBoost.coerceIn(-0.5f, 1f))
            .putFloat(KEY_RP_NON_RED_DESAT, p.nonRedDesaturation.coerceIn(0f, 1f))
            .putFloat(KEY_RP_FEATHER, p.feather.coerceIn(0f, 1f))
            .apply()
    }

    /** Resets the default red-protection parameters to [RedProtectionParams] defaults. */
    fun resetDefaultRedProtection() {
        setDefaultRedProtection(RedProtectionParams())
    }

    companion object {
        const val RES_720P = "720p"
        const val RES_1080P = "1080p"

        private const val FILE_NAME = "crimson_camera_prefs"
        private const val DEFAULT_PHOTO_QUALITY = 95
        private const val DEFAULT_FPS = 30
        private val DEFAULTS = RedProtectionParams()

        private const val KEY_PHOTO_QUALITY = "photo_quality"
        private const val KEY_VIDEO_RESOLUTION = "video_resolution"
        private const val KEY_VIDEO_FPS = "video_fps"
        private const val KEY_RECORD_AUDIO = "record_audio"
        private const val KEY_DEFAULT_PRESET_ID = "default_preset_id"
        private const val KEY_LAST_PRESET_ID = "last_preset_id"
        private const val KEY_RP_ENABLED = "rp_default_enabled"
        private const val KEY_RP_HUE_RANGE = "rp_default_hue_range"
        private const val KEY_RP_HUE_TOLERANCE = "rp_default_hue_tolerance"
        private const val KEY_RP_MIN_SAT = "rp_default_min_saturation"
        private const val KEY_RP_RED_BOOST = "rp_default_red_boost"
        private const val KEY_RP_NON_RED_DESAT = "rp_default_non_red_desat"
        private const val KEY_RP_FEATHER = "rp_default_feather"
    }
}
