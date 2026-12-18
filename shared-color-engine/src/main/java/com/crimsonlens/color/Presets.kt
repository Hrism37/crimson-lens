package com.crimsonlens.color

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicInteger

/** A named color look: built-in or user-created. */
@Serializable
data class Preset(
    val id: String,
    val name: String,
    val description: String,
    val params: ColorParams,
    val builtIn: Boolean = false
)

/**
 * Four distinctly tuned looks. Each has its own control points and red-protection settings:
 *
 *  - scarlet: natural S-curve, crisp reds (default)
 *  - crimson: deeper shadows, punchier master curve, stronger red boost
 *  - eclipse: darker/cooler tones, lifted blue curve, restrained dark red
 *  - silver:  soft filmic silver-halide monochrome with faint red retention
 */
object BuiltInPresets {
    const val DEFAULT_ID = "scarlet"

    val all: List<Preset> = listOf(
        Preset(
            id = "scarlet",
            name = "赤曜 / Scarlet",
            description = "自然 S 曲线与鲜明红色，默认之选 / Natural S-curve with crisp reds — the default look.",
            params = ColorParams(
                master = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.25f, 0.22f),
                    CurvePoint(0.5f, 0.52f),
                    CurvePoint(0.75f, 0.79f),
                    CurvePoint(1f, 1f)
                )),
                red = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.3f, 0.31f),
                    CurvePoint(0.7f, 0.74f),
                    CurvePoint(1f, 1f)
                )),
                green = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.49f),
                    CurvePoint(1f, 1f)
                )),
                blue = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.48f),
                    CurvePoint(1f, 1f)
                )),
                redProtection = RedProtectionParams(
                    enabled = true,
                    hueCenterDeg = 0f,
                    hueRangeDeg = 32f,
                    hueToleranceDeg = 24f,
                    minSaturation = 0.30f,
                    redBoost = 0.25f,
                    nonRedDesaturation = 0.9f,
                    feather = 0.25f
                ),
                intensity = 1f
            ),
            builtIn = true
        ),
        Preset(
            id = "crimson",
            name = "猩红 / Crimson",
            description = "浓郁猩红、深邃阴影与更强烈的红色增益 / Deeper shadows, a punchier master curve and much stronger reds.",
            params = ColorParams(
                master = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.15f, 0.09f),
                    CurvePoint(0.4f, 0.35f),
                    CurvePoint(0.7f, 0.76f),
                    CurvePoint(0.88f, 0.94f),
                    CurvePoint(1f, 1f)
                )),
                red = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.25f, 0.28f),
                    CurvePoint(0.6f, 0.72f),
                    CurvePoint(1f, 1f)
                )),
                green = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.46f),
                    CurvePoint(1f, 1f)
                )),
                blue = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.46f),
                    CurvePoint(1f, 1f)
                )),
                redProtection = RedProtectionParams(
                    enabled = true,
                    hueCenterDeg = 0f,
                    hueRangeDeg = 36f,
                    hueToleranceDeg = 24f,
                    minSaturation = 0.28f,
                    redBoost = 0.55f,
                    nonRedDesaturation = 0.95f,
                    feather = 0.22f
                ),
                intensity = 1f
            ),
            builtIn = true
        ),
        Preset(
            id = "eclipse",
            name = "蚀影 / Eclipse",
            description = "冷调暗部、抬升的蓝色曲线与克制的暗红 / Cooler, darker tones with a lifted blue curve and restrained crimson.",
            params = ColorParams(
                master = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.25f, 0.18f),
                    CurvePoint(0.5f, 0.42f),
                    CurvePoint(0.75f, 0.68f),
                    CurvePoint(1f, 0.94f)
                )),
                red = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.44f),
                    CurvePoint(1f, 0.96f)
                )),
                green = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.48f),
                    CurvePoint(1f, 0.98f)
                )),
                blue = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.35f, 0.41f),
                    CurvePoint(0.7f, 0.75f),
                    CurvePoint(1f, 1f)
                )),
                redProtection = RedProtectionParams(
                    enabled = true,
                    hueCenterDeg = 0f,
                    hueRangeDeg = 40f,
                    hueToleranceDeg = 28f,
                    minSaturation = 0.32f,
                    redBoost = -0.35f,
                    nonRedDesaturation = 0.92f,
                    feather = 0.30f
                ),
                intensity = 1f
            ),
            builtIn = true
        ),
        Preset(
            id = "silver",
            name = "银盐 / Silver",
            description = "柔和胶片感的银盐黑白，仅保留微弱红色 / Soft filmic silver-halide monochrome with a faint red retention.",
            params = ColorParams(
                master = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.25f, 0.24f),
                    CurvePoint(0.5f, 0.52f),
                    CurvePoint(0.75f, 0.78f),
                    CurvePoint(1f, 0.97f)
                )),
                red = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.49f),
                    CurvePoint(1f, 1f)
                )),
                green = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.50f),
                    CurvePoint(1f, 1f)
                )),
                blue = CurveSpec(listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.50f),
                    CurvePoint(1f, 1f)
                )),
                redProtection = RedProtectionParams(
                    enabled = true,
                    hueCenterDeg = 0f,
                    hueRangeDeg = 28f,
                    hueToleranceDeg = 18f,
                    minSaturation = 0.35f,
                    redBoost = 0.10f,
                    nonRedDesaturation = 1.0f,
                    feather = 0.35f
                ),
                intensity = 1f
            ),
            builtIn = true
        )
    )

    val default: Preset = all.first { it.id == DEFAULT_ID }

    /** Returns the preset with the given id, or [default] when the id is unknown. */
    fun byId(id: String): Preset = all.firstOrNull { it.id == id } ?: default
}

/** JSON (de)serialization of presets. Decoding never throws. */
object PresetJson {
    private val serializerJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val listSerializer = ListSerializer(Preset.serializer())

    fun encodePresets(presets: List<Preset>): String =
        serializerJson.encodeToString(listSerializer, presets)

    fun decodePresets(json: String): List<Preset> {
        if (json.isBlank()) return emptyList()
        return try {
            serializerJson.decodeFromString(listSerializer, json)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun encodePreset(preset: Preset): String =
        serializerJson.encodeToString(Preset.serializer(), preset)

    fun decodePreset(json: String): Preset? {
        if (json.isBlank()) return null
        return try {
            serializerJson.decodeFromString(Preset.serializer(), json)
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Persists custom presets in SharedPreferences under [fileName] as a JSON array.
 * Built-in presets are never written and can be neither overwritten nor deleted.
 */
class PresetRepository(context: Context, fileName: String = "crimson_presets.json") {
    private val prefs = context.applicationContext.getSharedPreferences(fileName, Context.MODE_PRIVATE)
    private val builtInIds: Set<String> = BuiltInPresets.all.map { it.id }.toSet()
    private val counter = AtomicInteger(0)

    /** Fresh built-in list followed by stored custom presets (custom are always builtIn = false). */
    fun loadAll(): List<Preset> {
        val custom = loadCustom().map { it.copy(builtIn = false) }
        return BuiltInPresets.all + custom
    }

    /** Stores [preset] as a custom preset, overwriting an existing custom preset with the same id. */
    fun saveCustom(preset: Preset): Boolean {
        if (preset.id.isBlank() || preset.id in builtInIds) return false
        val custom = loadCustom().filter { it.id != preset.id }.toMutableList()
        custom.add(preset.copy(builtIn = false))
        return writeCustom(custom)
    }

    /** Deletes the custom preset with [id]. Built-in ids are refused. */
    fun deleteCustom(id: String): Boolean {
        if (id in builtInIds) return false
        val custom = loadCustom().toMutableList()
        val removed = custom.removeAll { it.id == id }
        if (!removed) return false
        return writeCustom(custom)
    }

    /** Generates a unique id of the form `custom-<epochMillis>-<counter>`. */
    fun newCustomId(): String {
        val existing = loadCustom().map { it.id }.toSet()
        var id: String
        var guard = 0
        do {
            id = "custom-${System.currentTimeMillis()}-${counter.incrementAndGet()}"
            guard++
        } while ((id in builtInIds || id in existing) && guard < 1000)
        return id
    }

    private fun loadCustom(): List<Preset> {
        val raw = try {
            prefs.getString(KEY_PRESETS, null)
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        return PresetJson.decodePresets(raw).filter { it.id.isNotBlank() && it.id !in builtInIds }
    }

    private fun writeCustom(list: List<Preset>): Boolean {
        return try {
            val sanitized = list.map { it.copy(builtIn = false) }
            prefs.edit()
                .putString(KEY_PRESETS, PresetJson.encodePresets(sanitized))
                .commit()
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        private const val KEY_PRESETS = "presets"
    }
}
