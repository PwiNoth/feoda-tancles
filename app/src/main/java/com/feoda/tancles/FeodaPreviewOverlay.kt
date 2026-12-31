package com.feoda.tancles

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.random.Random

class FeodaPreviewOverlay @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val tileSize = 128
    private val tile = Bitmap.createBitmap(tileSize, tileSize, Bitmap.Config.ARGB_8888)
    private val grainPaint = Paint().apply {
        shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    private val maskPaint = Paint().apply { color = Color.BLACK }
    private var frame = 0

    init {
        setWillNotDraw(false)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val size = minOf(w, h)
        val left = (w - size) / 2f
        val top = (h - size) / 2f

        // Bandes noires pour obtenir le cadre 1:1
        canvas.drawRect(0f, 0f, w, top, maskPaint)
        canvas.drawRect(0f, top + size, w, h, maskPaint)
        canvas.drawRect(0f, top, left, top + size, maskPaint)
        canvas.drawRect(left + size, top, w, top + size, maskPaint)

        // Grain animé dans le carré
        if (frame++ % 3 == 0) regenerateGrain()
        canvas.drawRect(left, top, left + size, top + size, grainPaint)

        postInvalidateOnAnimation()
    }

    private fun regenerateGrain() {
        val pixels = IntArray(tileSize * tileSize)
        for (i in pixels.indices) {
            val v = Random.nextInt(256)
            val a = Random.nextInt(0, 90)
            // Canaux pré-multipliés par l'alpha pour un rendu correct
            val cv = v * a / 255
            pixels[i] = (a shl 24) or (cv shl 16) or (cv shl 8) or cv
        }
        tile.setPixels(pixels, 0, tileSize, 0, 0, tileSize, tileSize)
    }
}
