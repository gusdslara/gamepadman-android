package com.gamepadman.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.gamepadman.core.ReportChannel
import com.gamepadman.layout.ControlCfg
import com.gamepadman.layout.Ctl
import com.gamepadman.layout.PadProfile
import com.gamepadman.layout.PadStyle
import com.gamepadman.layout.Shape
import com.gamepadman.layout.Store
import kotlin.math.roundToInt

/**
 * Gamepad surface + in-place layout editor toolbar. Used by the overlay window, the editor
 * screen and the Bluetooth controller screen.
 */
@SuppressLint("ViewConstructor")
class PadPanel(context: Context, output: ReportChannel?) : FrameLayout(context) {
    val pad = GamepadView(context).apply { this.output = output }

    /** Called when the user leaves edit mode (true = saved). */
    var onEditFinished: ((Boolean) -> Unit)? = null

    private val dp = resources.displayMetrics.density
    private var original: PadProfile? = null
    private var editing: PadProfile? = null
    private var dirty = false

    private val title = TextView(context).apply {
        setTextColor(Color.WHITE); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
        setPadding((10 * dp).toInt(), 0, (10 * dp).toInt(), 0)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = (44 * dp).toInt()
    }
    private val btnSmaller = chip("−") { pad.resizeSelected(0.9f) }
    private val btnBigger = chip("+") { pad.resizeSelected(1.1f) }
    private val btnVisible = chip("Hide") { pad.toggleSelectedVisible() }
    private val btnLook = chip("Look") { show(if (section == Section.LOOK) Section.NONE else Section.LOOK) }
    private val btnLayout = chip("Layout") { show(if (section == Section.LAYOUT) Section.NONE else Section.LAYOUT) }
    private val btnCancel = chip("Cancel") { finishEdit(false) }
    private val btnSave = chip("Save", primary = true) { finishEdit(true) }

    // Look section: icon strip, then one row of options for the selected button.
    private val iconStrip = row()
    private val btnBadge = chip("Badge") { change { badge = !badge } }
    private val btnFrame = chip("Frame") { change { frame = !frame } }
    private val btnShape = chip("Shape") { change { shape = Shape.entries[(shape.ordinal + 1) % Shape.entries.size] } }
    private val btnFainter = chip("−") { stepOpacity(-0.1f) }
    private val opacityText = label("")
    private val btnStronger = chip("+") { stepOpacity(0.1f) }
    private val swatches = COLORS.map { c -> swatch(c) { change { color = c } } }
    private val btnPlain = chip("Clear") { change { clearLook() } }
    private val lookOptions = row().apply {
        listOf(btnBadge, btnFrame, btnShape, label("Opacity"), btnFainter, opacityText, btnStronger).forEach { addView(it) }
        swatches.forEach { addView(it) }
        addView(btnPlain)
    }
    private val lookSection = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(scroll(iconStrip)); addView(scroll(lookOptions))
        visibility = View.GONE
    }

    private val layoutButtons = PadStyle.entries.map { st -> st to chip(st.label) { restyle { applyStyle(st) } } }
    private val layoutSection = scroll(
        row().apply {
            layoutButtons.forEach { addView(it.second) }
            addView(chip("Reset all") { restyle { resetLayout() } })
        },
    ).apply { visibility = View.GONE }

    private enum class Section { NONE, LOOK, LAYOUT }
    private var section = Section.NONE
    private val iconCells = mutableListOf<Pair<String?, View>>()

    private val toolbar = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val pad = (6 * dp).toInt()
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            cornerRadius = 16 * dp; setColor(Color.argb(235, 22, 24, 29))
            setStroke((1 * dp).toInt(), Color.argb(60, 255, 255, 255))
        }
        addView(
            scroll(
                row().apply {
                    addView(title)
                    listOf(btnSmaller, btnBigger, btnVisible, btnLook, btnLayout, btnCancel, btnSave).forEach { addView(it) }
                },
            ),
        )
        addView(lookSection); addView(layoutSection)
        visibility = View.GONE
        elevation = 8 * dp
        isClickable = true // touches on the toolbar never reach the controls below
    }

    private fun show(s: Section) {
        section = s
        if (s == Section.LOOK && iconStrip.childCount == 0) buildIcons()
        lookSection.visibility = if (s == Section.LOOK) View.VISIBLE else View.GONE
        layoutSection.visibility = if (s == Section.LAYOUT) View.VISIBLE else View.GONE
        updateToolbar(pad.selectedCtl())
    }

    /** Edits the look of the selected button. */
    private fun change(block: ControlCfg.() -> Unit) {
        pad.editSelected(block)
        updateToolbar(pad.selectedCtl())
    }

    private fun stepOpacity(d: Float) = change {
        opacity = ((((opacity ?: pad.profile.opacity) + d) * 10).roundToInt() / 10f).coerceIn(0.1f, 1f)
    }

    private fun restyle(block: PadProfile.() -> Unit) {
        editing?.let { it.block(); pad.profile = it; dirty = true; updateToolbar(null) }
    }

    private fun setIcon(value: String?) = change {
        // A picture usually is the whole button; a line icon needs the button behind it.
        if (value != icon) frame = value?.startsWith(ControlCfg.IMG) != true
        icon = value
    }

    private fun buildIcons() {
        fun add(key: String?, v: View) { iconStrip.addView(v); if (key != PICK) iconCells += key to v }
        add(null, chip("None") { setIcon(null) })
        add(
            PICK,
            chip("My image…") {
                val target = pad.selectedCtl() ?: return@chip
                // The overlay covers everything, so it steps aside while the system picker is open.
                visibility = View.INVISIBLE
                onPickerOpen?.invoke(true)
                IconPickActivity.pick(context) { file ->
                    visibility = View.VISIBLE
                    onPickerOpen?.invoke(false)
                    if (file != null && editing != null && pad.selectedCtl() == target) setIcon(ControlCfg.IMG + file)
                }
            },
        )
        ActionIcons.names.forEach { n -> add(ControlCfg.LIB + n, IconCell(n) { setIcon(ControlCfg.LIB + n) }) }
    }

    /** Set by the overlay service: lets touches through while the image picker is open. */
    var onPickerOpen: ((Boolean) -> Unit)? = null

    private inner class IconCell(name: String, onClick: () -> Unit) : View(context) {
        private val shape = ActionIcons.path(name)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }

        init {
            contentDescription = "$name icon"
            background = chipBackground(false)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt()).apply { marginStart = (6 * dp).toInt() }
        }

        override fun onDraw(canvas: Canvas) {
            paint.color = if (isSelected) DARK else Color.WHITE
            val f = 24 * dp / ActionIcons.SIZE
            canvas.translate((width - 24 * dp) / 2f, (height - 24 * dp) / 2f)
            canvas.scale(f, f)
            shape?.let { canvas.drawPath(it, paint) }
        }
    }

    init {
        // the symbols alone say nothing to a screen reader
        btnSmaller.contentDescription = "Smaller"
        btnBigger.contentDescription = "Bigger"
        btnFainter.contentDescription = "Less opaque"
        btnStronger.contentDescription = "More opaque"
        addView(pad, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(toolbar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            val m = (8 * dp).toInt(); setMargins(m, 0, m, 0)
        })
        pad.onSelectionChanged = { updateToolbar(it) }
        pad.onLayoutEdited = { dirty = true }
        pad.onEditGestureEnd = { placeToolbar() }
    }

    /** Moves the toolbar to the spot that covers the fewest controls (never over the selected one). */
    private fun placeToolbar() {
        if (editing == null || width == 0 || toolbar.width == 0) return
        val tw = toolbar.width.toFloat()
        val th = toolbar.height.toFloat()
        val left = (width - tw) / 2f
        val margin = 8 * dp
        val r = android.graphics.RectF()
        var bestY = 0.5f
        var bestScore = Float.MAX_VALUE
        for (f in floatArrayOf(0.5f, 0.32f, 0.68f, 0.2f, 0.8f, 0f, 1f)) {
            val top = (margin + f * (height - th - 2 * margin))
            r.set(left, top, left + tw, top + th)
            val s = pad.overlapScore(r)
            if (s < bestScore - 1f) { bestScore = s; bestY = top }
        }
        val target = bestY - (height - th) / 2f
        toolbar.animate().translationY(target).setDuration(140).start()
    }

    val isEditing get() = editing != null

    fun setProfile(p: PadProfile) {
        if (editing != null) return
        pad.profile = p
    }

    fun startEdit() {
        if (editing != null) return
        original = pad.profile
        val e = pad.profile.copy()
        editing = e
        dirty = false
        pad.profile = e
        pad.editMode = true
        toolbar.visibility = View.VISIBLE
        show(Section.NONE)
    }

    fun finishEdit(save: Boolean) {
        val e = editing ?: return
        editing = null
        pad.editMode = false
        toolbar.visibility = View.GONE
        if (save) {
            Store.saveProfile(e)
            pad.profile = e
        } else {
            original?.let { pad.profile = it }
        }
        original = null
        onEditFinished?.invoke(save)
    }

    private fun updateToolbar(sel: Ctl?) {
        val e = editing ?: return
        val cfg = sel?.let { e.cfg(it) }
        val canLook = sel?.isPressable == true
        title.text = sel?.labelIn(e.style) ?: "Tap a control"
        listOf(btnSmaller, btnBigger, btnVisible).forEach { enable(it, cfg != null) }
        btnVisible.text = if (cfg != null && !cfg.visible) "Show" else "Hide"
        mark(btnLook, section == Section.LOOK)
        mark(btnLayout, section == Section.LAYOUT)
        layoutButtons.forEach { (st, v) -> mark(v, st == e.style) }
        if (section == Section.LOOK) {
            val icon = cfg?.icon
            iconCells.forEach { (key, v) -> enable(v, canLook); mark(v, canLook && key == icon) }
            enable(iconStrip.getChildAt(1), canLook)
            mark(iconStrip.getChildAt(1), icon?.startsWith(ControlCfg.IMG) == true)
            enable(btnBadge, canLook && icon != null); mark(btnBadge, icon != null && cfg.badge)
            enable(btnFrame, canLook && icon != null); mark(btnFrame, icon != null && cfg.frame)
            enable(btnShape, canLook); btnShape.text = cfg?.shape?.label ?: "Shape"
            enable(btnFainter, cfg != null); enable(btnStronger, cfg != null)
            opacityText.text = "${((cfg?.opacity ?: e.opacity) * 100).roundToInt()}%"
            swatches.forEachIndexed { i, v -> enable(v, canLook); v.isSelected = canLook && cfg?.color == COLORS[i] }
            enable(btnPlain, cfg != null)
        }
        toolbar.post { placeToolbar() }
    }

    private fun enable(v: View, on: Boolean) { v.isEnabled = on; v.alpha = if (on) 1f else 0.4f }

    private fun mark(v: View, on: Boolean) {
        if (v.isSelected == on) return
        v.isSelected = on
        v.background = chipBackground(on)
        (v as? TextView)?.setTextColor(if (on) DARK else Color.WHITE)
        v.invalidate()
    }

    private fun row() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, (3 * dp).toInt(), 0, (3 * dp).toInt())
    }

    private fun scroll(content: View) = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(content)
    }

    private fun label(t: String) = TextView(context).apply {
        text = t; textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setPadding((12 * dp).toInt(), 0, (4 * dp).toInt(), 0)
        minHeight = (44 * dp).toInt()
    }

    private fun swatch(color: Int?, onClick: () -> Unit) = object : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            p.style = Paint.Style.FILL; p.color = color ?: Color.rgb(44, 49, 58)
            canvas.drawCircle(c, c, 12 * dp, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 2 * dp
            if (color == null) { p.color = Color.WHITE; canvas.drawLine(c - 8 * dp, c + 8 * dp, c + 8 * dp, c - 8 * dp, p) }
            if (isSelected) { p.color = Color.WHITE; canvas.drawCircle(c, c, 16 * dp, p) }
        }
    }.apply {
        contentDescription = if (color == null) "Default color" else "Color #%06X".format(color and 0xFFFFFF)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt())
    }

    private fun chipBackground(on: Boolean) = GradientDrawable().apply {
        cornerRadius = 12 * dp
        setColor(if (on) GamepadView.ACCENT else Color.argb(255, 44, 49, 58))
    }

    private fun chip(label: String, primary: Boolean = false, onClick: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        minWidth = (44 * dp).toInt()
        minHeight = (44 * dp).toInt()
        setPadding((14 * dp).toInt(), 0, (14 * dp).toInt(), 0)
        setTextColor(if (primary) DARK else Color.WHITE)
        background = chipBackground(primary)
        isClickable = true
        isFocusable = false
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (44 * dp).toInt()).apply {
            marginStart = (6 * dp).toInt()
        }
    }

    private companion object {
        const val PICK = "pick"
        val DARK = Color.rgb(16, 18, 22)

        /** null = the style's own color. */
        val COLORS: List<Int?> = listOf(
            null, Color.WHITE, 0xFFE5484D.toInt(), 0xFFF2853D.toInt(), 0xFFEBB40B.toInt(), 0xFF4CC25E.toInt(),
            0xFF2FC4C4.toInt(), 0xFF3D8BF2.toInt(), 0xFFA06CF0.toInt(), 0xFFEC6FB3.toInt(),
        )
    }
}
