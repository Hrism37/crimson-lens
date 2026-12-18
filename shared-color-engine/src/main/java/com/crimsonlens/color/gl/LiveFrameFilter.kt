package com.crimsonlens.color.gl

import android.opengl.GLES30
import android.util.Log
import com.crimsonlens.color.LutBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** How the source frame is mapped into the viewport. */
enum class CropMode {
    /** Fill the viewport, center-cropping the overflow. */
    FILL,
    /** Fit inside the viewport, letterboxing. */
    FIT
}

/**
 * GLES 3.0 color filter for live frames and still images.
 *
 * Two fragment programs share one vertex shader: one sampling a `GL_TEXTURE_EXTERNAL_OES`
 * (camera SurfaceTexture) and one sampling a regular `GL_TEXTURE_2D` (bitmap/video texture).
 * Both sample a 3D LUT and blend the graded result with the source by `uIntensity`.
 *
 * The vertex shader passes texture coordinates through `uTexMatrix` (the SurfaceTexture
 * matrix) and maps the unit quad to clip space through `uVertexTransform`, a 2×2 matrix
 * computed on the CPU from the viewport/frame aspect ratio, [CropMode], the clockwise
 * rotation (`rotationDeg`) and optional horizontal mirroring.
 *
 * All methods are safe to call before [init] or after [release]. Must be used with a current
 * GLES 3.0 context.
 */
class LiveFrameFilter {
    private var oesProgram: ProgramInfo = ProgramInfo.EMPTY
    private var texProgram: ProgramInfo = ProgramInfo.EMPTY
    private var vaoId = 0
    private var vboId = 0
    private var initialized = false
    private var lutSize = LutBuilder.LUT_SIZE
    private val ownedTextures = ArrayList<Int>()

    /** Compiles and links both programs and creates the full-screen quad VAO/VBO. Idempotent. */
    @Synchronized
    fun init(): Boolean {
        if (initialized) return true
        val oes = buildProgram(VERTEX_SHADER, OES_FRAGMENT_SHADER)
        if (oes == 0) return false
        val tex = buildProgram(VERTEX_SHADER, TEX_FRAGMENT_SHADER)
        if (tex == 0) {
            GLES30.glDeleteProgram(oes)
            return false
        }

        val ids = IntArray(2)
        GLES30.glGenVertexArrays(1, ids, 0)
        val vao = ids[0]
        GLES30.glGenBuffers(1, ids, 1)
        val vbo = ids[1]
        if (vao == 0 || vbo == 0) {
            if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
            if (vbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
            GLES30.glDeleteProgram(oes)
            GLES30.glDeleteProgram(tex)
            Log.w(TAG, "failed to create VAO/VBO")
            return false
        }

        // Triangle strip: (x, y, u, v). The standard texture orientation pairs v = 0 with
        // clip-space y = -1, which is what SurfaceTexture's transform matrix expects.
        val quad = floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f
        )
        val buffer = ByteBuffer.allocateDirect(quad.size * FLOAT_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buffer.put(quad)
        buffer.position(0)

        val strideBytes = 4 * FLOAT_BYTES
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * FLOAT_BYTES, buffer, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(ATTR_POSITION)
        GLES30.glVertexAttribPointer(ATTR_POSITION, 2, GLES30.GL_FLOAT, false, strideBytes, 0)
        GLES30.glEnableVertexAttribArray(ATTR_TEX_COORD)
        GLES30.glVertexAttribPointer(ATTR_TEX_COORD, 2, GLES30.GL_FLOAT, false, strideBytes, 2 * FLOAT_BYTES)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        vaoId = vao
        vboId = vbo
        oesProgram = queryProgram(oes)
        texProgram = queryProgram(tex)
        initialized = true
        return true
    }

    /** Creates a `GL_TEXTURE_EXTERNAL_OES` texture suitable for a SurfaceTexture consumer. */
    fun createInputOesTexture(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val id = ids[0]
        if (id == 0) return 0
        GLES30.glBindTexture(GL_TEXTURE_EXTERNAL_OES, id)
        GLES30.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindTexture(GL_TEXTURE_EXTERNAL_OES, 0)
        ownedTextures.add(id)
        return id
    }

    /** Creates an empty 1×1×1 `GL_TEXTURE_3D` (RGBA8, linear, clamp) for use with [uploadLut]. */
    fun createLutTexture(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val id = ids[0]
        if (id == 0) return 0
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, id)
        applyLutParameters()
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA8,
            1, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, 0)
        ownedTextures.add(id)
        return id
    }

    /**
     * Uploads a size³ RGBA8 LUT into [lutTexId]. Remembers [size] so draw calls can pass the
     * matching `uLutSize` uniform. Invalid arguments are logged and ignored.
     */
    fun uploadLut(lutTexId: Int, lut: ByteArray, size: Int = LutBuilder.LUT_SIZE) {
        if (lutTexId == 0) return
        val n = size.coerceIn(MIN_LUT_SIZE, MAX_LUT_SIZE)
        val expected = n * n * n * 4
        if (lut.size < expected) {
            Log.w(TAG, "uploadLut: need $expected bytes for size $n, got ${lut.size}")
            return
        }
        val buffer = ByteBuffer.allocateDirect(expected)
            .order(ByteOrder.nativeOrder())
        buffer.put(lut, 0, expected)
        buffer.position(0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
        applyLutParameters()
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA8,
            n, n, n, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, 0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        lutSize = n
    }

    /**
     * Draws an external OES texture into the currently bound framebuffer. The caller has
     * already made the target current, and the viewport is set to
     * ([viewportW], [viewportH]) here.
     *
     * @param texMatrix column-major 4×4 SurfaceTexture transform matrix (null / wrong size =
     * identity).
     * @param intensity blend between the original frame (0) and the graded frame (1).
     * @param frameW source frame width in pixels, used (with [frameH]) for aspect fitting.
     * @param frameH source frame height in pixels.
     * @param rotationDeg clockwise rotation applied to the picture, 0/90/180/270 recommended.
     * @param mirrorX flip horizontally after rotation.
     */
    fun drawOesToCurrentTarget(
        texId: Int,
        lutTexId: Int,
        texMatrix: FloatArray,
        intensity: Float,
        viewportW: Int,
        viewportH: Int,
        frameW: Int,
        frameH: Int,
        rotationDeg: Int = 0,
        mirrorX: Boolean = false,
        cropMode: CropMode = CropMode.FILL
    ) {
        draw(
            program = oesProgram,
            sourceTarget = GL_TEXTURE_EXTERNAL_OES,
            texId = texId,
            lutTexId = lutTexId,
            texMatrix = texMatrix,
            intensity = intensity,
            viewportW = viewportW,
            viewportH = viewportH,
            frameW = frameW,
            frameH = frameH,
            rotationDeg = rotationDeg,
            mirrorX = mirrorX,
            cropMode = cropMode
        )
    }

    /** Same as [drawOesToCurrentTarget] but samples a regular `GL_TEXTURE_2D` texture. */
    fun draw2dToCurrentTarget(
        texId: Int,
        lutTexId: Int,
        texMatrix: FloatArray,
        intensity: Float,
        viewportW: Int,
        viewportH: Int,
        frameW: Int,
        frameH: Int,
        rotationDeg: Int = 0,
        mirrorX: Boolean = false,
        cropMode: CropMode = CropMode.FILL
    ) {
        draw(
            program = texProgram,
            sourceTarget = GLES30.GL_TEXTURE_2D,
            texId = texId,
            lutTexId = lutTexId,
            texMatrix = texMatrix,
            intensity = intensity,
            viewportW = viewportW,
            viewportH = viewportH,
            frameW = frameW,
            frameH = frameH,
            rotationDeg = rotationDeg,
            mirrorX = mirrorX,
            cropMode = cropMode
        )
    }

    /**
     * Deletes programs, the quad VAO/VBO and every texture created through this filter
     * ([createInputOesTexture], [createLutTexture]). Safe to call repeatedly and when
     * [init] failed. Does not touch textures the caller created externally.
     */
    @Synchronized
    fun release() {
        if (oesProgram.id != 0) GLES30.glDeleteProgram(oesProgram.id)
        if (texProgram.id != 0) GLES30.glDeleteProgram(texProgram.id)
        oesProgram = ProgramInfo.EMPTY
        texProgram = ProgramInfo.EMPTY

        if (vboId != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
            vboId = 0
        }
        if (vaoId != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
            vaoId = 0
        }
        if (ownedTextures.isNotEmpty()) {
            val ids = ownedTextures.filter { it != 0 }.toIntArray()
            if (ids.isNotEmpty()) GLES30.glDeleteTextures(ids.size, ids, 0)
            ownedTextures.clear()
        }
        initialized = false
    }

    private fun draw(
        program: ProgramInfo,
        sourceTarget: Int,
        texId: Int,
        lutTexId: Int,
        texMatrix: FloatArray,
        intensity: Float,
        viewportW: Int,
        viewportH: Int,
        frameW: Int,
        frameH: Int,
        rotationDeg: Int,
        mirrorX: Boolean,
        cropMode: CropMode
    ) {
        if (!initialized || program.id == 0 || viewportW <= 0 || viewportH <= 0) return

        GLES30.glViewport(0, 0, viewportW, viewportH)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glUseProgram(program.id)

        val matrix = sanitizeTexMatrix(texMatrix)
        val vertexTransform = computeVertexTransform(
            viewportW, viewportH, frameW, frameH, rotationDeg, mirrorX, cropMode
        )

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(sourceTarget, texId)
        GLES30.glUniform1i(program.uTex, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
        GLES30.glUniform1i(program.uLut, 1)

        GLES30.glUniform1f(program.uIntensity, clampIntensity(intensity))
        GLES30.glUniform1f(program.uLutSize, lutSize.toFloat())
        GLES30.glUniformMatrix4fv(program.uTexMatrix, 1, false, matrix, 0)
        GLES30.glUniformMatrix2fv(program.uVertexTransform, 1, false, vertexTransform, 0)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, QUAD_VERTEX_COUNT)
        GLES30.glBindVertexArray(0)

        // Restore a clean texture/program state for the caller.
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(sourceTarget, 0)
        GLES30.glUseProgram(0)
    }

    private fun applyLutParameters() {
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
    }

    /**
     * Computes the 2×2 column-major clip-space transform applied to the unit quad.
     *
     * 1. Rotation: the picture is rotated clockwise by [rotationDeg] in the y-up clip space
     *    (`x' = c·x + s·y`, `y' = −s·x + c·y`). Because the unit quad is symmetric, rotating
     *    first and then scaling gives a distortion-free rotated image.
     * 2. Aspect: the rotated frame's bounding box is fitted (FIT) or center-cropped (FILL)
     *    into the viewport.
     * 3. Mirror: x is negated last, i.e. in screen space after rotation.
     */
    private fun computeVertexTransform(
        viewportW: Int,
        viewportH: Int,
        frameW: Int,
        frameH: Int,
        rotationDeg: Int,
        mirrorX: Boolean,
        cropMode: CropMode
    ): FloatArray {
        val rot = ((rotationDeg % 360) + 360) % 360
        val radians = Math.toRadians(rot.toDouble())
        val c = cos(radians).toFloat()
        val s = sin(radians).toFloat()
        val ac = abs(c)
        val asinAbs = abs(s)

        var halfW = 1f
        var halfH = 1f
        if (frameW > 0 && frameH > 0) {
            // Pixel bounding box of the rotated frame.
            val rotatedW = ac * frameW + asinAbs * frameH
            val rotatedH = asinAbs * frameW + ac * frameH
            if (rotatedW > 0f && rotatedH > 0f) {
                val vw = viewportW.toFloat()
                val vh = viewportH.toFloat()
                val scale = if (cropMode == CropMode.FILL) {
                    max(vw / rotatedW, vh / rotatedH)
                } else {
                    min(vw / rotatedW, vh / rotatedH)
                }
                // Clip-space half extents of the image after scaling.
                halfW = rotatedW * scale / vw
                halfH = rotatedH * scale / vh
            }
        }

        val mx = if (mirrorX) -1f else 1f
        val a = mx * halfW * c
        val b = mx * halfW * s
        val cc = -halfH * s
        val d = halfH * c
        // Column-major order: column 0 = (a, cc), column 1 = (b, d).
        return floatArrayOf(a, cc, b, d)
    }

    private fun sanitizeTexMatrix(texMatrix: FloatArray): FloatArray {
        if (texMatrix.size != 16) return IDENTITY_MATRIX
        for (v in texMatrix) {
            if (!v.isFinite()) return IDENTITY_MATRIX
        }
        return texMatrix
    }

    private fun clampIntensity(intensity: Float): Float =
        if (intensity.isNaN()) 0f else intensity.coerceIn(0f, 1f)

    private fun queryProgram(id: Int): ProgramInfo = ProgramInfo(
        id = id,
        uTexMatrix = GLES30.glGetUniformLocation(id, "uTexMatrix"),
        uVertexTransform = GLES30.glGetUniformLocation(id, "uVertexTransform"),
        uTex = GLES30.glGetUniformLocation(id, "uTex"),
        uLut = GLES30.glGetUniformLocation(id, "uLut"),
        uIntensity = GLES30.glGetUniformLocation(id, "uIntensity"),
        uLutSize = GLES30.glGetUniformLocation(id, "uLutSize")
    )

    private fun buildProgram(vertexSource: String, fragmentSource: String): Int {
        val vertex = compileShader(GLES30.GL_VERTEX_SHADER, vertexSource)
        if (vertex == 0) return 0
        val fragment = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        if (fragment == 0) {
            GLES30.glDeleteShader(vertex)
            return 0
        }
        val program = GLES30.glCreateProgram()
        if (program == 0) {
            GLES30.glDeleteShader(vertex)
            GLES30.glDeleteShader(fragment)
            return 0
        }
        GLES30.glAttachShader(program, vertex)
        GLES30.glAttachShader(program, fragment)
        GLES30.glBindAttribLocation(program, ATTR_POSITION, "aPosition")
        GLES30.glBindAttribLocation(program, ATTR_TEX_COORD, "aTexCoord")
        GLES30.glLinkProgram(program)
        val status = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
        val linked = status[0] == GLES30.GL_TRUE
        if (!linked) {
            Log.e(TAG, "program link failed: ${GLES30.glGetProgramInfoLog(program)}")
        }
        GLES30.glDetachShader(program, vertex)
        GLES30.glDetachShader(program, fragment)
        GLES30.glDeleteShader(vertex)
        GLES30.glDeleteShader(fragment)
        if (!linked) {
            GLES30.glDeleteProgram(program)
            return 0
        }
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        if (shader == 0) {
            Log.e(TAG, "glCreateShader failed")
            return 0
        }
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] != GLES30.GL_TRUE) {
            val kind = if (type == GLES30.GL_VERTEX_SHADER) "vertex" else "fragment"
            Log.e(TAG, "$kind shader compile failed: ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    /** Cached uniform locations for one linked program. -1 means "not present" and is ignored by GL. */
    private class ProgramInfo(
        val id: Int,
        val uTexMatrix: Int,
        val uVertexTransform: Int,
        val uTex: Int,
        val uLut: Int,
        val uIntensity: Int,
        val uLutSize: Int
    ) {
        companion object {
            val EMPTY = ProgramInfo(0, -1, -1, -1, -1, -1, -1)
        }
    }

    private companion object {
        const val TAG = "LiveFrameFilter"
        const val FLOAT_BYTES = 4
        const val QUAD_VERTEX_COUNT = 4
        const val ATTR_POSITION = 0
        const val ATTR_TEX_COORD = 1
        const val MIN_LUT_SIZE = 2
        const val MAX_LUT_SIZE = 64
        const val GL_TEXTURE_EXTERNAL_OES = 0x8D65

        val IDENTITY_MATRIX = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )

        val VERTEX_SHADER = """
            #version 300 es
            uniform mat4 uTexMatrix;
            uniform mat2 uVertexTransform;
            in vec2 aPosition;
            in vec2 aTexCoord;
            out vec2 vTexCoord;
            void main() {
                gl_Position = vec4(uVertexTransform * aPosition, 0.0, 1.0);
                vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
            }
        """.trimIndent()

        val TEX_FRAGMENT_SHADER = """
            #version 300 es
            precision highp float;
            uniform sampler2D uTex;
            uniform highp sampler3D uLut;
            uniform float uIntensity;
            uniform float uLutSize;
            in vec2 vTexCoord;
            out vec4 fragColor;
            void main() {
                vec4 src = texture(uTex, vTexCoord);
                vec3 c = clamp(src.rgb, 0.0, 1.0);
                float n = max(uLutSize, 2.0);
                vec3 coord = c * ((n - 1.0) / n) + (0.5 / n);
                vec3 graded = texture(uLut, coord).rgb;
                fragColor = vec4(mix(src.rgb, graded, clamp(uIntensity, 0.0, 1.0)), 1.0);
            }
        """.trimIndent()

        val OES_FRAGMENT_SHADER = """
            #version 300 es
            #extension GL_OES_EGL_image_external_essl3 : require
            precision highp float;
            uniform samplerExternalOES uTex;
            uniform highp sampler3D uLut;
            uniform float uIntensity;
            uniform float uLutSize;
            in vec2 vTexCoord;
            out vec4 fragColor;
            void main() {
                vec4 src = texture(uTex, vTexCoord);
                vec3 c = clamp(src.rgb, 0.0, 1.0);
                float n = max(uLutSize, 2.0);
                vec3 coord = c * ((n - 1.0) / n) + (0.5 / n);
                vec3 graded = texture(uLut, coord).rgb;
                fragColor = vec4(mix(src.rgb, graded, clamp(uIntensity, 0.0, 1.0)), 1.0);
            }
        """.trimIndent()
    }
}
