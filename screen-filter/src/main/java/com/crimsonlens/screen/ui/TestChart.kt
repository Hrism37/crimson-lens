package com.crimsonlens.screen.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

/**
 * A small generated test chart used for the live Tune preview: grayscale ramp, saturated colour
 * swatches (including a range of red/orange/magenta tones), a dark-to-red gradient, circles and
 * text. It shows how a curve/LUT treats greys, saturated colours, reds and dark tones.
 */
object TestChart {

    fun create(width: Int = 640, height: Int = 400): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(22, 22, 24))

        val w = width.toFloat()
        val h = height.toFloat()
        val pad = w * 0.04f
        val gap = w * 0.012f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // 1) Grayscale ramp.
        val rampRect = RectF(pad, pad, w - pad, pad + h * 0.14f)
        paint.shader = LinearGradient(
            rampRect.left, 0f, rampRect.right, 0f,
            Color.rgb(0, 0, 0), Color.rgb(255, 255, 255), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rampRect, 8f, 8f, paint)
        paint.shader = null

        // 2) Nine colour swatches.
        val swatches = intArrayOf(
            Color.rgb(224, 27, 27),
            Color.rgb(240, 120, 24),
            Color.rgb(242, 208, 36),
            Color.rgb(47, 168, 79),
            Color.rgb(34, 184, 207),
            Color.rgb(42, 111, 219),
            Color.rgb(122, 63, 209),
            Color.rgb(214, 51, 132),
            Color.rgb(232, 176, 140)
        )
        val swatchTop = pad + h * 0.20f
        val swatchHeight = h * 0.16f
        val swatchWidth = (w - pad * 2 - gap * (swatches.size - 1)) / swatches.size
        for (i in swatches.indices) {
            paint.color = swatches[i]
            val left = pad + i * (swatchWidth + gap)
            canvas.drawRect(left, swatchTop, left + swatchWidth, swatchTop + swatchHeight, paint)
        }

        // 3) Dark-to-red gradient band.
        val bandTop = swatchTop + swatchHeight + gap
        val bandRect = RectF(pad, bandTop, w - pad, bandTop + h * 0.09f)
        paint.shader = LinearGradient(
            bandRect.left, 0f, bandRect.right, 0f,
            Color.rgb(26, 5, 5), Color.rgb(211, 32, 42), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(bandRect, 6f, 6f, paint)
        paint.shader = null

        // 4) Row of red / neutral circles.
        val circleColors = intArrayOf(
            Color.rgb(211, 24, 34),
            Color.rgb(120, 10, 16),
            Color.rgb(240, 120, 24),
            Color.rgb(214, 51, 132),
            Color.rgb(47, 168, 79),
            Color.rgb(42, 111, 219),
            Color.rgb(245, 245, 247),
            Color.rgb(18, 18, 20)
        )
        val usable = w - pad * 2
        val cell = usable / circleColors.size
        val radius = cell * 0.36f
        val centerY = h * 0.64f
        for (i in circleColors.indices) {
            paint.color = circleColors[i]
            val cx = pad + (i + 0.5f) * cell
            canvas.drawCircle(cx, centerY, radius, paint)
        }

        // 5) Labels.
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(240, 240, 242)
            textSize = h * 0.055f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        canvas.drawText("CRIMSON", pad, h * 0.86f, labelPaint)
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(160, 164, 172)
            textSize = h * 0.036f
        }
        canvas.drawText("赤曜 · 黑白红影像", pad, h * 0.93f, subPaint)
        return bitmap
    }
}
