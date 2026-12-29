package app.vetroff.client

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.roundToInt

internal class StartupSplash(
    private val activity: Activity,
    private val host: FrameLayout,
    private val reduceMotion: Boolean,
) {
    private var cover: FrameLayout? = null
    private var rotation: ObjectAnimator? = null
    private val finish = Runnable(::remove)

    fun show() {
        val animated = !reduceMotion && ValueAnimator.areAnimatorsEnabled()
        val metrics = activity.resources.displayMetrics
        val size = minOf((192 * metrics.density).roundToInt(), metrics.widthPixels, metrics.heightPixels * 2 / 3)
        val overlay = FrameLayout(activity).apply {
            background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                colors = intArrayOf(0xFF092334.toInt(), 0xFF020506.toInt())
                gradientRadius = size * 1.55f
            }
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        fun layer(image: Bitmap, width: Int = size, height: Int = size) = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            setImageBitmap(image)
            overlay.addView(this, FrameLayout.LayoutParams(width, height, Gravity.CENTER))
        }

        val mark = BitmapFactory.decodeResource(activity.resources, R.drawable.vetroff_launcher)
        val fan = if (animated) {
            val blades = layer(rotor(mark))
            layer(housing(mark))
            blades
        } else layer(mark)

        // The wordmark is the lower band of the original 512 px logo.
        val logo = BitmapFactory.decodeResource(activity.resources, R.drawable.vetroff_app_logo)
        val title = layer(Bitmap.createBitmap(logo, 0, 382, 512, 94), size * 87 / 100, size * 16 / 100)
        title.translationY = size * .60f

        if (Build.VERSION.SDK_INT >= 31) activity.splashScreen.setOnExitAnimationListener { it.remove() }
        host.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        cover = overlay
        if (!animated) {
            host.postDelayed(finish, 180L)
            return
        }

        title.alpha = 0f
        overlay.postOnAnimation {
            if (cover !== overlay) return@postOnAnimation
            // The centre of the VPN badge is four source pixels below the centre of the rim.
            fan.pivotX = size * .5f
            fan.pivotY = size * 260f / 512f
            rotation = ObjectAnimator.ofFloat(fan, View.ROTATION, 0f, 360f).apply {
                duration = 1050L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                start()
            }
            title.animate().alpha(1f).setDuration(250L).start()
            overlay.animate().alpha(0f).setStartDelay(950L).setDuration(200L).withEndAction(finish).start()
            host.postDelayed(finish, 1300L)
        }
    }

    // Render once. Repeating the unobstructed right-hand blade avoids spinning the blue airflow
    // painted across the left side of the launcher artwork. All coordinates are in logo pixels.
    private fun rotor(mark: Bitmap): Bitmap {
        val blade = Path().apply {
            moveTo(256f, 260f)
            lineTo(312f, 229f)
            lineTo(333f, 212f)
            lineTo(346f, 190f)
            lineTo(354f, 160f)
            lineTo(358f, 135f)
            lineTo(364f, 120f)
            lineTo(445f, 157f)
            lineTo(448f, 264f)
            lineTo(428f, 274f)
            lineTo(406f, 287f)
            lineTo(375f, 300f)
            lineTo(351f, 302f)
            lineTo(330f, 302f)
            lineTo(312f, 294f)
            close()
        }
        val disk = Path().apply { addCircle(256f, 260f, 173f, Path.Direction.CW) }
        val result = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val bounds = Rect(0, 0, 512, 512)
        canvas.clipPath(disk)
        repeat(6) {
            canvas.save()
            canvas.rotate(60f * it, 256f, 260f)
            canvas.clipPath(blade)
            canvas.drawBitmap(mark, null, bounds, paint)
            canvas.restore()
        }
        return result
    }

    private fun housing(mark: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val bounds = Rect(0, 0, 512, 512)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.save()
        canvas.clipOutPath(Path().apply { addCircle(256f, 256f, 175f, Path.Direction.CW) })
        canvas.drawBitmap(mark, null, bounds, paint)
        canvas.restore()
        canvas.clipPath(Path().apply {
            addCircle(256f, 260f, 64f, Path.Direction.CW)
            moveTo(75f, 247f)
            cubicTo(120f, 266f, 154f, 244f, 189f, 241f)
            quadTo(155f, 256f, 136f, 282f)
            quadTo(112f, 318f, 85f, 316f)
            lineTo(77f, 284f)
            close()
        })
        canvas.drawBitmap(mark, null, bounds, paint)
        return result
    }

    fun remove() {
        host.removeCallbacks(finish)
        rotation?.cancel()
        rotation = null
        cover?.let {
            cover = null
            it.animate().cancel()
            host.removeView(it)
        }
    }
}
