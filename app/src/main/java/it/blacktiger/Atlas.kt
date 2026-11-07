package it.blacktiger

import android.content.Context
import android.graphics.*

/** Atlante di immagini 16x16 disposte su 32 colonne (come sprites.png / tiles.png). */
class Atlas(ctx: Context, file: String, private val cols: Int = 32) {
    private val bmp: Bitmap = ctx.assets.open(file).use { BitmapFactory.decodeStream(it) }
    private val src = Rect()
    private val dst = RectF()

    fun draw(c: Canvas, n: Int, x: Float, y: Float, flip: Boolean, paint: Paint) {
        val sx = (n % cols) * 16
        val sy = (n / cols) * 16
        src.set(sx, sy, sx + 16, sy + 16)
        dst.set(x, y, x + 16f, y + 16f)
        if (flip) {
            c.save()
            c.scale(-1f, 1f, x + 8f, y + 8f)
            c.drawBitmap(bmp, src, dst, paint)
            c.restore()
        } else {
            c.drawBitmap(bmp, src, dst, paint)
        }
    }

    companion object {
        /** Le ROM sono in grigio: questo "colora" moltiplicando i canali. */
        fun tint(r: Float, g: Float, b: Float): Paint = Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(r, g, b, 1f) })
        }
    }
}
