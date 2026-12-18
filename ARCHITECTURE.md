# CrimsonLens architecture & module contracts

Root Gradle project `CrimsonLens` (Kotlin + Jetpack Compose + Material 3, custom dark design system).
Modules:
- `shared-color-engine` — pure color math, curves, 3D LUT, presets, GLES helpers (namespace `com.crimsonlens.color`, GL helpers in `com.crimsonlens.color.gl`).
- `shared-ui` — Compose theme, design-system components, curve editor, `TuneScaffold` (namespace `com.crimsonlens.ui`).
- `screen-filter` — applicationId `com.crimsonlens.screenfilter`, namespace `com.crimsonlens.screen`.
- `crimson-camera` — applicationId `com.crimsonlens.camera`, namespace `com.crimsonlens.camera`.

Constraints:
- Do NOT run gradle/build/package locally (no Android SDK). Code is compiled by GitHub Actions.
- No KAPT, no Hilt, no Room. Keep dependencies to those declared in build.gradle.kts.
- No fake/mock functionality; every visible control must be wired to real code. Unsupported hardware options must be hidden/disabled.
- UI is dark: near-black background, graphite surfaces, cool white text, crimson accent, danger color distinct.
- Shared runtime state MUST NOT be shared between the two apps; only algorithms, presets data, and UI code are shared.

## shared-color-engine contract

```kotlin
package com.crimsonlens.color

@Serializable data class CurvePoint(val x: Float, val y: Float)
@Serializable data class CurveSpec(val points: List<CurvePoint>)
enum class CurveChannel(val label: String) { MASTER("RGB"), RED("R"), GREEN("G"), BLUE("B") }

@Serializable
data class RedProtectionParams(
    val enabled: Boolean = true,
    val hueCenterDeg: Float = 0f,
    val hueRangeDeg: Float = 32f,       // half-width of fully protected hue range (5..90)
    val hueToleranceDeg: Float = 24f,   // extra transition band outside hueRange (0..45)
    val minSaturation: Float = 0.30f,
    val redBoost: Float = 0.25f,        // -0.5..1.0, negative = restrained red
    val nonRedDesaturation: Float = 0.9f,// 0..1
    val feather: Float = 0.25f          // 0..1 transition feathering
)

@Serializable
data class ColorParams(
    val master: CurveSpec = Curves.linear(),
    val red: CurveSpec = Curves.linear(),
    val green: CurveSpec = Curves.linear(),
    val blue: CurveSpec = Curves.linear(),
    val redProtection: RedProtectionParams = RedProtectionParams(),
    val intensity: Float = 1f
)

@Serializable
data class Preset(
    val id: String,
    val name: String,
    val description: String,
    val params: ColorParams,
    val builtIn: Boolean = false
)

object Curves {
    const val MAX_POINTS = 17
    fun linear(): CurveSpec                                   // [(0,0),(1,1)]
    fun sanitize(spec: CurveSpec): CurveSpec                  // sorted, clamped 0..1, fixed endpoint x=0 and x=1, 2..MAX_POINTS points
    fun evaluate(spec: CurveSpec, x: Float): Float            // monotone cubic Hermite (PCHIP), result clamped 0..1
    fun sample(spec: CurveSpec, size: Int = 256): FloatArray  // size values for x = i/(size-1)
    fun addPoint(spec: CurveSpec, x: Float, y: Float): CurveSpec  // clamped; max MAX_POINTS; returns sanitized
    fun removePoint(spec: CurveSpec, index: Int): CurveSpec   // endpoints (0 and last) cannot be removed
    fun movePoint(spec: CurveSpec, index: Int, x: Float, y: Float): CurveSpec // endpoint x fixed; interior x constrained between neighbors
    fun nearestIndex(spec: CurveSpec, x: Float, y: Float): Int // Euclidean nearest in unit square
}

object ColorMath {
    fun clamp01(v: Float): Float
    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float // supports edge0 > edge1 (reversed)
    fun circularHueDistanceDeg(a: Float, b: Float): Float     // 0..180, handles wraparound 0/360
    fun redMask(r: Float, g: Float, b: Float, p: RedProtectionParams): Float // 0..1; 0 when !p.enabled
    fun applyPipeline(r: Float, g: Float, b: Float, params: ColorParams): FloatArray // 3 floats; includes red protection + curves, NOT intensity blend
    fun applyWithIntensity(r: Float, g: Float, b: Float, params: ColorParams, intensity: Float): FloatArray
}

object LutBuilder {
    const val LUT_SIZE = 33
    fun build(params: ColorParams): ByteArray // LUT_SIZE^3 * 4 RGBA8; index = ((b*N + g)*N + r)*4; no intensity; includes red protection + curves
}

object BuiltInPresets {
    const val DEFAULT_ID = "scarlet"
    val all: List<Preset>       // scarlet, crimson, eclipse, silver — genuinely different curves & red protection params
    val default: Preset
    fun byId(id: String): Preset
}

object PresetJson {
    fun encodePresets(presets: List<Preset>): String
    fun decodePresets(json: String): List<Preset>  // returns empty list on malformed input
    fun encodePreset(preset: Preset): String
    fun decodePreset(json: String): Preset?
}

class PresetRepository(context: Context, fileName: String = "crimson_presets.json") {
    fun loadAll(): List<Preset>            // built-ins + stored custom
    fun saveCustom(preset: Preset): Boolean // stores with builtIn=false
    fun deleteCustom(id: String): Boolean
    fun newCustomId(): String
}

class Histogram(val r: FloatArray, val g: FloatArray, val b: FloatArray, val luma: FloatArray) {
    companion object { const val BINS = 64; fun empty(): Histogram } // arrays length BINS, normalized so max == 1
    fun dataFor(channel: CurveChannel): FloatArray
}

object HistogramBuilder {
    fun fromBitmap(bitmap: Bitmap): Histogram
    fun fromArgbPixels(pixels: IntArray): Histogram
}

object BitmapColorFilter {
    fun applyCpu(src: Bitmap, params: ColorParams, intensity: Float, maxDimension: Int = 720): Bitmap
    fun applyGpu(src: Bitmap, params: ColorParams, intensity: Float, lut: ByteArray = LutBuilder.build(params)): Bitmap
}
```

### GL helpers (`com.crimsonlens.color.gl`, GLES 3.0)
```kotlin
class EglCore {
    fun init(): Boolean
    fun isInitialized(): Boolean
    fun createWindowSurface(surface: Surface): EGLSurface
    fun createPbufferSurface(width: Int, height: Int): EGLSurface
    fun makeCurrent(surface: EGLSurface): Boolean
    fun setPresentationTimeNanos(surface: EGLSurface, nanos: Long)
    fun swapBuffers(surface: EGLSurface): Boolean
    fun releaseSurface(surface: EGLSurface)
    fun release()
}

enum class CropMode { FILL, FIT }

class LiveFrameFilter {
    fun init(): Boolean
    fun createInputOesTexture(): Int
    fun createLutTexture(): Int
    fun uploadLut(lutTexId: Int, lut: ByteArray, size: Int = LutBuilder.LUT_SIZE)
    fun drawOesToCurrentTarget(texId: Int, lutTexId: Int, texMatrix: FloatArray, intensity: Float,
        viewportW: Int, viewportH: Int, frameW: Int, frameH: Int, rotationDeg: Int = 0,
        mirrorX: Boolean = false, cropMode: CropMode = CropMode.FILL)
    fun draw2dToCurrentTarget(texId: Int, lutTexId: Int, texMatrix: FloatArray, intensity: Float,
        viewportW: Int, viewportH: Int, frameW: Int, frameH: Int, rotationDeg: Int = 0,
        mirrorX: Boolean = false, cropMode: CropMode = CropMode.FILL)
    fun release()
}
```
- `LiveFrameFilter.draw*` assumes an EGL context current on the calling thread and a current surface whose size is given.
- Shader pipeline: premultiplied/unpremultiplied handling; sample the 3D LUT (GL_RGBA8 3D texture, linear filter, clamp); output `mix(input, lut(input), clamp(intensity))`.
- OES shader uses `#extension GL_OES_EGL_image_external_essl3 : require` and `samplerExternalOES`.
- `rotationDeg` is applied in GL on top of the SurfaceTexture matrix; `mirrorX` flips horizontally; `CropMode.FILL` center-crops to fill viewport, `FIT` letterboxes.
