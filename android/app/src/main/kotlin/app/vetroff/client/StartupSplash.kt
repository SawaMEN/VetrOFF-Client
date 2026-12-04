package app.vetroff.client

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.roundToInt

internal class StartupSplash(private val activity: Activity, private val host: FrameLayout) {
    private var cover: FrameLayout? = null
    private val escape = Runnable(::remove)

    fun show() {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val fan = ImageView(activity).apply {
            setImageResource(R.drawable.vetroff_fan)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val overlay = FrameLayout(activity).apply {
            setBackgroundColor(Color.rgb(2, 5, 6))
            isClickable = true
            val size = (64 * resources.displayMetrics.density).roundToInt()
            addView(fan, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        }
        if (Build.VERSION.SDK_INT >= 31) {
            runCatching { activity.splashScreen.setOnExitAnimationListener { it.remove() } }
        }
        host.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        cover = overlay
        host.postDelayed(escape, 1100)
        fan.post {
            if (cover !== overlay) return@post
            fan.animate().rotation(360f).setDuration(760).setInterpolator(LinearInterpolator())
                .withEndAction(::remove).start()
        }
    }

    fun remove() {
        val overlay = cover ?: return
        cover = null
        host.removeCallbacks(escape)
        overlay.getChildAt(0).animate().cancel()
        host.removeView(overlay)
    }
}
