package com.crimsonlens.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for [BuiltInPresets] and [PresetJson].
 * [PresetRepository] depends on Android's SharedPreferences and is intentionally not exercised here.
 */
class PresetsTest {

    private val presets = BuiltInPresets.all
    private val expectedIds = listOf("scarlet", "crimson", "eclipse", "silver")

    // ---------------------------------------------------------------------------------------------
    // Built-in presets
    // ---------------------------------------------------------------------------------------------

    @Test
    fun atLeastFourBuiltInPresetsExist() {
        assertTrue("expected >= 4 built-in presets, got ${presets.size}", presets.size >= 4)
        for (id in expectedIds) {
            assertTrue("missing built-in preset '$id'", presets.any { it.id == id })
        }
    }

    @Test
    fun presetIdsNamesAndDescriptionsAreUnique() {
        assertEquals(presets.size, presets.map { it.id }.toSet().size)
        assertEquals(presets.size, presets.map { it.name }.toSet().size)
        assertEquals(presets.size, presets.map { it.description }.toSet().size)
        for (p in presets) {
            assertTrue("blank id", p.id.isNotBlank())
            assertTrue("blank name", p.name.isNotBlank())
            assertTrue("blank description", p.description.isNotBlank())
            assertTrue("${p.id} must be flagged builtIn", p.builtIn)
        }
    }

    @Test
    fun namesContainChineseAndEnglish() {
        for (p in presets) {
            assertTrue("${p.id}: name should contain '/': ${p.name}", p.name.contains("/"))
            assertTrue("${p.id}: name should contain Chinese characters", p.name.any { it.code > 127 })
            assertTrue("${p.id}: name should contain Latin letters", p.name.any { it in 'A'..'Z' })
        }
    }

    @Test
    fun scarletIsTheDefault() {
        assertEquals("scarlet", BuiltInPresets.DEFAULT_ID)
        assertEquals("scarlet", BuiltInPresets.default.id)
        assertEquals(BuiltInPresets.default, BuiltInPresets.byId("scarlet"))
        assertEquals(BuiltInPresets.default, BuiltInPresets.byId("does-not-exist"))
        assertEquals(BuiltInPresets.default, BuiltInPresets.byId(""))
        val eclipse = BuiltInPresets.byId("eclipse")
        assertEquals("eclipse", eclipse.id)
        assertEquals(BuiltInPresets.all.first { it.id == "eclipse" }, eclipse)
    }

    @Test
    fun presetsDifferInCurvesAndRedProtection() {
        for (i in presets.indices) {
            for (j in i + 1 until presets.size) {
                val a = presets[i]
                val b = presets[j]
                assertNotEquals(
                    "curves identical for ${a.id}/${b.id}",
                    curvesOf(a.params),
                    curvesOf(b.params)
                )
                assertNotEquals(
                    "red protection identical for ${a.id}/${b.id}",
                    a.params.redProtection,
                    b.params.redProtection
                )
            }
        }
    }

    private fun curvesOf(params: ColorParams): List<Any> =
        listOf(params.master, params.red, params.green, params.blue)

    @Test
    fun presetCurvesAreWellFormedAndSanitized() {
        for (p in presets) {
            val specs = listOf(
                "master" to p.params.master,
                "red" to p.params.red,
                "green" to p.params.green,
                "blue" to p.params.blue
            )
            for ((name, spec) in specs) {
                assertEquals(
                    "${p.id}/$name curve should already be sanitized",
                    spec,
                    Curves.sanitize(spec)
                )
                val pts = spec.points
                assertTrue("${p.id}/$name point count", pts.size in 2..Curves.MAX_POINTS)
                assertEquals("${p.id}/$name first x", 0f, pts.first().x, 0f)
                assertEquals("${p.id}/$name last x", 1f, pts.last().x, 0f)
                for (k in pts.indices) {
                    val pt = pts[k]
                    assertTrue("${p.id}/$name x finite", pt.x.isFinite())
                    assertTrue("${p.id}/$name y finite", pt.y.isFinite())
                    assertTrue("${p.id}/$name x range", pt.x in 0f..1f)
                    assertTrue("${p.id}/$name y range", pt.y in 0f..1f)
                    if (k > 0) {
                        assertTrue(
                            "${p.id}/$name x must strictly increase",
                            pt.x > pts[k - 1].x
                        )
                    }
                }
                // Sampled values stay inside [0, 1].
                for (v in Curves.sample(spec, 64)) {
                    assertTrue("${p.id}/$name sample $v out of [0,1]", v in 0f..1f)
                }
            }
        }
    }

    @Test
    fun presetParamsAreWithinSaneRanges() {
        for (p in presets) {
            val rp = p.params.redProtection
            assertTrue("${p.id}: red protection enabled", rp.enabled)
            assertTrue("${p.id}: redBoost range", rp.redBoost in -0.95f..2f)
            assertTrue("${p.id}: nonRedDesaturation range", rp.nonRedDesaturation in 0f..1f)
            assertTrue("${p.id}: minSaturation range", rp.minSaturation in 0f..1f)
            assertTrue("${p.id}: feather range", rp.feather in 0.01f..1f)
            assertTrue("${p.id}: hueRange range", rp.hueRangeDeg in 0f..180f)
            assertTrue("${p.id}: hueTolerance range", rp.hueToleranceDeg in 0f..180f)
            assertEquals("${p.id}: intensity default", 1f, p.params.intensity, 0f)
        }
    }

    @Test
    fun colorParamsDefaultsAreLinearAndEnabled() {
        val params = ColorParams()
        assertEquals(Curves.linear(), params.master)
        assertEquals(Curves.linear(), params.red)
        assertEquals(Curves.linear(), params.green)
        assertEquals(Curves.linear(), params.blue)
        assertEquals(1f, params.intensity, 0f)
        assertTrue(params.redProtection.enabled)
    }

    // ---------------------------------------------------------------------------------------------
    // PresetJson
    // ---------------------------------------------------------------------------------------------

    @Test
    fun jsonRoundTripPreservesAllPresets() {
        val encoded = PresetJson.encodePresets(presets)
        assertTrue(encoded.isNotBlank())
        // encodeDefaults = true must persist builtIn/intensity/redProtection.
        assertTrue(encoded.contains("\"builtIn\":true"))
        assertTrue(encoded.contains("\"intensity\":1.0"))
        assertTrue(encoded.contains("\"redProtection\""))
        assertTrue(encoded.contains("\"master\""))
        val decoded = PresetJson.decodePresets(encoded)
        assertEquals(presets, decoded)
    }

    @Test
    fun jsonRoundTripPreservesCustomPreset() {
        val custom = Preset(
            id = "custom-123-1",
            name = "我的预设 / Mine",
            description = "Custom look",
            params = BuiltInPresets.byId("eclipse").params.copy(intensity = 0.6f),
            builtIn = false
        )
        val encoded = PresetJson.encodePreset(custom)
        assertTrue(encoded.contains("\"builtIn\":false"))
        val decoded = PresetJson.decodePreset(encoded)
        assertNotNull(decoded)
        assertEquals(custom, decoded)
        assertEquals(
            listOf(custom),
            PresetJson.decodePresets(PresetJson.encodePresets(listOf(custom)))
        )
    }

    @Test
    fun jsonDecodeIgnoresUnknownKeys() {
        val custom = Preset(
            id = "custom-1",
            name = "N",
            description = "D",
            params = ColorParams(),
            builtIn = false
        )
        val encoded = PresetJson.encodePreset(custom)
        val withExtra = encoded.replaceFirst(
            "{",
            "{\"schemaVersion\":42,\"colorEngine\":\"v2\","
        )
        val decoded = PresetJson.decodePreset(withExtra)
        assertNotNull(decoded)
        assertEquals(custom, decoded)
    }

    @Test
    fun jsonDecodeMalformedInputNeverThrows() {
        val badInputs = listOf(
            "",
            "   ",
            "not json",
            "{",
            "[]",
            "{}",
            "[{}]",
            "[{\"id\":42}]",
            "[{\"id\":\"x\",\"name\":\"n\",\"description\":\"d\",\"params\":\"nope\"}]",
            "null",
            "[null]"
        )
        for (raw in badInputs) {
            assertEquals(
                "decodePresets(\"$raw\") should be empty",
                emptyList<Preset>(),
                PresetJson.decodePresets(raw)
            )
            // decodePreset must never throw either; its result may be null or a valid preset.
            val single = PresetJson.decodePreset(raw)
            assertTrue(
                "unexpected preset for \"$raw\"",
                single == null || single.id.isNotEmpty()
            )
        }
        assertNull(PresetJson.decodePreset("garbage"))
        assertNull(PresetJson.decodePreset(""))
    }

    @Test
    fun jsonDecodesEmptyListAndPartialObjects() {
        assertEquals(emptyList<Preset>(), PresetJson.decodePresets("[]"))
        // A hand-written preset relying on defaults for builtIn/intensity.
        val minimal = """
            [{
              "id": "hand-written",
              "name": "手写 / Hand",
              "description": "Minimal",
              "params": {
                "master": { "points": [{"x": 0.0, "y": 0.0}, {"x": 1.0, "y": 1.0}] },
                "red": { "points": [{"x": 0.0, "y": 0.0}, {"x": 1.0, "y": 1.0}] },
                "green": { "points": [{"x": 0.0, "y": 0.0}, {"x": 1.0, "y": 1.0}] },
                "blue": { "points": [{"x": 0.0, "y": 0.0}, {"x": 1.0, "y": 1.0}] }
              }
            }]
        """.trimIndent()
        val decoded = PresetJson.decodePresets(minimal)
        assertEquals(1, decoded.size)
        val p = decoded[0]
        assertEquals("hand-written", p.id)
        assertEquals(false, p.builtIn)
        assertEquals(1f, p.params.intensity, 0f)
        assertTrue(p.params.redProtection.enabled)
    }
}
