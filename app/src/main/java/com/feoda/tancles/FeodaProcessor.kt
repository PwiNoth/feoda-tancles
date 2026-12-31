package com.feoda.tancles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.random.Random

object FeodaProcessor {

    const val CONTRAST = 1.9f
    private const val GRAIN_AMOUNT = 48f

    private const val BLACK_POINT = 24f
    private const val WHITE_POINT = 235f
    private val LEVEL_SCALE = 255f / (WHITE_POINT - BLACK_POINT)

    // Doit rester une puissance de 2
    private const val NOISE_SIZE = 65536
    private const val NOISE_MASK = NOISE_SIZE - 1
    private val NOISE_TABLE = FloatArray(NOISE_SIZE) {
        Random.nextFloat() * 2f - 1f
    }

    /**
     * Matrice de niveaux (noir à 24, blanc à 235), utilisée pour l'aperçu.
     */
    fun levelsMatrix(): ColorMatrix {
        val s = LEVEL_SCALE
        val o = -BLACK_POINT * LEVEL_SCALE
        return ColorMatrix(
            floatArrayOf(
                s, 0f, 0f, 0f, o,
                0f, s, 0f, 0f, o,
                0f, 0f, s, 0f, o,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    /**
     * Rotation, recadrage 1:1 centré, noir et blanc, contraste et grain
     * en une seule opération de dessin, sans copies intermédiaires.
     */
    fun process(input: Bitmap, rotationDegrees: Int): Bitmap {
        val swapped = rotationDegrees == 90 || rotationDegrees == 270
        val rotatedW = if (swapped) input.height else input.width
        val rotatedH = if (swapped) input.width else input.height
        val size = minOf(rotatedW, rotatedH)

        // 1. Rotation et recadrage centré dans une matrice unique
        val cx = input.width / 2f
        val cy = input.height / 2f
        val matrix = Matrix().apply {
            postRotate(rotationDegrees.toFloat(), cx, cy)
            postTranslate(size / 2f - cx, size / 2f - cy)
        }

        // 2. Noir et blanc + contraste
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        val c = CONTRAST
        val t = (1f - c) * 128f
        val filter = ColorMatrix().apply { setSaturation(0f) }
        filter.postConcat(
            ColorMatrix(
                floatArrayOf(
                    c, 0f, 0f, 0f, t,
                    0f, c, 0f, 0f, t,
                    0f, 0f, c, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        paint.colorFilter = ColorMatrixColorFilter(filter)
        canvas.drawBitmap(input, matrix, paint)

        // 3. Grain pixel par pixel, à partir de la table précalculée
        val pixels = IntArray(size * size)
        output.getPixels(pixels, 0, size, 0, 0, size, size)

        val offset = Random.nextInt()
        for (i in pixels.indices) {
            val x = i % size
            val y = i / size
            val noise = NOISE_TABLE[grainIndex(x, y, offset)] * GRAIN_AMOUNT

            val p = pixels[i]
            val a = (p ushr 24) and 0xFF
            val r = level(((p shr 16) and 0xFF) + noise)
            val g = level(((p shr 8) and 0xFF) + noise)
            val b = level((p and 0xFF) + noise)
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }

        output.setPixels(pixels, 0, size, 0, 0, size, size)
        return output
    }

    /**
     * Index de la table de bruit pour un pixel donné.
     * Utilisé aussi pour l'aperçu, avec un offset différent à chaque frame.
     */
    fun grainIndex(x: Int, y: Int, offset: Int): Int {
        var h = x * -0x61c88647 + y * -0x7a1e4f89 + offset
        h = h xor (h ushr 15)
        h *= 0x2c1b3c6d
        h = h xor (h ushr 12)
        return h and NOISE_MASK
    }

    private fun level(value: Float): Int =
        ((value - BLACK_POINT) * LEVEL_SCALE).toInt().coerceIn(0, 255)
}
