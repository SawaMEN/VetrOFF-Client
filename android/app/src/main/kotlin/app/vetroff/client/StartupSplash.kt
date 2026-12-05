package app.vetroff.client

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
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
        val fan = ImageView(activity).apply {
            setImageResource(R.drawable.vetroff_fan)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val title = TextView(activity).apply {
            text = "VetrOFF Client"
            textSize = 30f
            setTextColor(Color.rgb(114, 218, 255))
            typeface = Typeface.DEFAULT_BOLD
            addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
                val width = right - left
                if (width > 0 && width != oldRight - oldLeft) {
                    paint.shader = LinearGradient(0f, 0f, width.toFloat(), 0f,
                        intArrayOf(0xFFF3F8FA.toInt(), 0xFF72DAFF.toInt(), 0xFF229EFF.toInt()),
                        null, Shader.TileMode.CLAMP)
                    invalidate()
                }
            }
        }
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(fan, LinearLayout.LayoutParams(dp(176), dp(176)))
            addView(title, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(28) })
            if (animated) {
                addView(ProgressBar(activity).apply {
                    indeterminateTintList = ColorStateList.valueOf(Color.rgb(85, 211, 255))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { topMargin = dp(36) })
            }
            addView(TextView(activity).apply {
                text = if (resources.configuration.locales[0].language == "en") "Starting" else "Запуск"
                textSize = 15f
                letterSpacing = .13f
                setTextColor(Color.rgb(155, 174, 187))
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(16) })
        }
        val overlay = object : FrameLayout(activity) {
            private val line = Paint().apply { color = 0x092CC9FF }

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val spacing = dp(56).coerceAtLeast(1)
                for (x in 0 until width step spacing) canvas.drawLine(x.toFloat(), 0f, x.toFloat(), height.toFloat(), line)
                for (y in 0 until height step spacing) canvas.drawLine(0f, y.toFloat(), width.toFloat(), y.toFloat(), line)
            }
        }.apply {
            setWillNotDraw(false)
            background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                colors = intArrayOf(Color.rgb(9, 35, 46), Color.rgb(2, 5, 6))
                gradientRadius = resources.displayMetrics.heightPixels * .85f
                setGradientCenter(.5f, .3f)
            }
            isClickable = true
            addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        }
        if (Build.VERSION.SDK_INT >= 31) {
            activity.splashScreen.setOnExitAnimationListener { it.remove() }
        }
        host.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        cover = overlay
        if (animated) {
            panel.alpha = 0f
            title.translationY = dp(12).toFloat()
            val easeOut = DecelerateInterpolator(1.5f)
            overlay.postOnAnimation {
                if (cover !== overlay) return@postOnAnimation
                panel.animate().alpha(1f).setDuration(1100L).setInterpolator(easeOut).start()
                title.animate().translationY(0f).setDuration(1100L).setInterpolator(easeOut).start()
                rotation = ObjectAnimator.ofFloat(fan, View.ROTATION, 0f, 360f).apply {
                    duration = 4000
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    start()
                }
                host.postDelayed(finish, 1250L)
            }
        } else {
            host.postDelayed(finish, 200L)
        }
    }

    fun remove() {
        host.removeCallbacks(finish)
        rotation?.cancel()
        rotation = null
        cover?.let(host::removeView)
        cover = null
    }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).roundToInt()
}
