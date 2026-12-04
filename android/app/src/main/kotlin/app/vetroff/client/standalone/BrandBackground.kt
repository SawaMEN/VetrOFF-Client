package app.vetroff.client.standalone

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable

internal class BrandBackground(
    private val base: Int,
    private val accent: Int,
    private val tertiary: Int,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var glows = emptyList<Shader>()

    override fun onBoundsChange(bounds: Rect) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val edge = maxOf(w, h, 1f)
        fun glow(color: Int, x: Float, y: Float, radius: Float) = RadialGradient(
            bounds.left + w * x, bounds.top + h * y, edge * radius,
            color and 0x00FFFFFF or 0x19000000, color and 0x00FFFFFF, Shader.TileMode.CLAMP,
        )
        glows = listOf(glow(accent, .05f, .12f, .75f), glow(tertiary, 1f, .85f, .65f))
    }

    override fun draw(canvas: Canvas) {
        paint.shader = null
        paint.color = base
        canvas.drawRect(bounds, paint)
        for (glow in glows) {
            paint.shader = glow
            canvas.drawRect(bounds, paint)
        }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
