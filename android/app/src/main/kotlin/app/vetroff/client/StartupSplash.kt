package app.vetroff.client

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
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
import androidx.core.view.doOnPreDraw
import kotlin.math.roundToInt

internal class StartupSplash(
    private val activity: Activity,
    private val host: FrameLayout,
    private val reduceMotion: Boolean,
) {
    private var cover: FrameLayout? = null
    private var animation: ValueAnimator? = null
    private val begin = Runnable {
        if (cover != null && animation?.isStarted == false) animation?.start()
    }

    fun show() {
        // With animations disabled let Android go straight to the first application frame.
        if (reduceMotion || !ValueAnimator.areAnimatorsEnabled()) return
        val metrics = activity.resources.displayMetrics
        val size = minOf((192 * metrics.density).roundToInt(), metrics.widthPixels, metrics.heightPixels * 2 / 3)
        val overlay = FrameLayout(activity).apply {
            setBackgroundColor(0xFF020506.toInt())
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val glow = View(activity).apply {
            background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                colors = intArrayOf(0xFF0B2B40.toInt(), 0xFF020506.toInt())
                gradientRadius = size * 1.45f
            }
            alpha = 0f
        }
        overlay.addView(glow, FrameLayout.LayoutParams(-1, -1))
        val symbol = FrameLayout(activity)
        overlay.addView(symbol, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        fun layer(image: Bitmap) = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            setImageBitmap(image)
            symbol.addView(this, FrameLayout.LayoutParams(-1, -1))
        }

        val mark = BitmapFactory.decodeResource(activity.resources, R.drawable.vetroff_launcher)
        val fan = layer(rotor(mark))
        layer(housing(mark))
        fan.pivotX = size * .5f
        fan.pivotY = size * 260f / 512f

        val logo = BitmapFactory.decodeResource(activity.resources, R.drawable.vetroff_app_logo)
        val title = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            setImageBitmap(Bitmap.createBitmap(logo, 0, 382, 512, 94))
            alpha = 0f
        }
        overlay.addView(title, FrameLayout.LayoutParams(size * 87 / 100, size * 16 / 100, Gravity.CENTER))
        cover = overlay
        animation = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 940L
            interpolator = LinearInterpolator()
            // The ring, blades and wordmark are separate cached layers. Only transform them per frame.
            addUpdateListener {
                val t = it.animatedFraction
                val enter = smooth(t / .44f)
                val exit = smooth((t - .76f) / .24f)
                fan.rotation = 365f * t * t * (2f - t)
                glow.alpha = enter
                symbol.scaleX = 1f + .035f * enter - .10f * exit
                symbol.scaleY = symbol.scaleX
                symbol.translationY = -size * .09f * enter
                title.translationY = size * (.64f - .11f * enter + .03f * exit)
                title.alpha = smooth((t - .08f) / .36f)
                overlay.alpha = 1f - exit
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = remove()
            })
        }
        // Starting on attachment used to spend the animation behind the system splash
        // while Compose rendered the first frame. Wait for the actual handoff instead.
        if (Build.VERSION.SDK_INT >= 31) {
            activity.splashScreen.setOnExitAnimationListener { splash ->
                splash.remove()
                overlay.removeCallbacks(begin)
                overlay.postOnAnimation(begin)
            }
        }
        host.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        overlay.doOnPreDraw {
            // Warm starts may have no platform splash and therefore no exit callback.
            if (Build.VERSION.SDK_INT >= 31) overlay.postDelayed(begin, 180L)
            else overlay.postOnAnimation(begin)
        }
    }

    private fun smooth(value: Float): Float {
        val x = value.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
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
        val overlay = cover ?: return
        cover = null
        overlay.removeCallbacks(begin)
        if (Build.VERSION.SDK_INT >= 31) activity.splashScreen.clearOnExitAnimationListener()
        animation?.apply {
            removeAllListeners()
            removeAllUpdateListeners()
            cancel()
        }
        animation = null
        host.removeView(overlay)
    }
}
