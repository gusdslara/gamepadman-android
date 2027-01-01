package com.gamepadman.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Switch
import com.gamepadman.R

/** The floating switch over the game: green with the knob at the right = controls on, gray at the left = off. */
@SuppressLint("ViewConstructor")
class ToggleView(ctx: Context) : View(ctx) {
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val icon: Drawable = ctx.getDrawable(R.drawable.ic_gamepad)!!.mutate()
    private var at = 0f // knob: 0 = off, 1 = on
    private var anim: ValueAnimator? = null

    var on = false
        private set

    init {
        contentDescription = "GamepadMan controls"
    }

    fun setOn(value: Boolean, animate: Boolean) {
        on = value
        alpha = if (value) 0.9f else 0.75f
        anim?.cancel()
        val end = if (value) 1f else 0f
        // follows the system setting: with animations off it jumps
        if (!animate || !ValueAnimator.areAnimatorsEnabled()) { at = end; invalidate(); return }
        anim = ValueAnimator.ofFloat(at, end).apply {
            duration = 160
            addUpdateListener { at = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((WIDTH_DP * dp).toInt(), (HEIGHT_DP * dp).toInt())

    override fun onDraw(c: Canvas) {
        val m = 5 * dp
        val r = (height - 2 * m) / 2
        paint.style = Paint.Style.FILL
        paint.color = mix(Color.argb(225, 24, 27, 32), GamepadView.ACCENT)
        c.drawRoundRect(m, m, width - m, height - m, r, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * dp
        paint.color = mix(Color.rgb(140, 148, 160), Color.rgb(20, 32, 8))
        c.drawRoundRect(m, m, width - m, height - m, r, r, paint)

        val cx = m + r + at * (width - 2 * m - 2 * r)
        val cy = height / 2f
        paint.style = Paint.Style.FILL
        paint.color = mix(Color.rgb(140, 148, 160), Color.rgb(18, 20, 24))
        c.drawCircle(cx, cy, r - 3.5f * dp, paint)
        val s = (9 * dp).toInt()
        icon.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt())
        icon.setTint(mix(Color.rgb(18, 20, 24), GamepadView.ACCENT))
        icon.draw(c)
    }

    private fun mix(off: Int, on: Int): Int {
        fun ch(a: Int, b: Int) = (a + (b - a) * at).toInt()
        return Color.argb(
            ch(Color.alpha(off), Color.alpha(on)), ch(Color.red(off), Color.red(on)),
            ch(Color.green(off), Color.green(on)), ch(Color.blue(off), Color.blue(on)),
        )
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Switch::class.java.name
        info.isCheckable = true
        @Suppress("DEPRECATION")
        info.isChecked = on
    }

    companion object {
        const val WIDTH_DP = 72
        const val HEIGHT_DP = 48
    }
}
