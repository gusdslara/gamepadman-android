package com.gamepadman.layout

import com.gamepadman.core.Btn
import org.json.JSONArray
import org.json.JSONObject

enum class CType { STICK, DPAD, BUTTON, TRIGGER }

enum class Shape(val label: String) { CIRCLE("Circle"), PILL("Pill"), ROUNDED("Rounded"), SQUARE("Square") }

/** Which family the buttons look like. Purely visual: every style sends the same controller input. */
enum class PadStyle(val label: String) { XBOX("Xbox"), PLAYSTATION("PlayStation"), NINTENDO("Nintendo") }

/**
 * Every on-screen control. Names follow the Xbox layout, by position: A is always the bottom face
 * button, whatever a style prints on it.
 */
enum class Ctl(val type: CType, val label: String, val bit: Int, val shape: Shape) {
    LS(CType.STICK, "LS", -1, Shape.CIRCLE),
    RS(CType.STICK, "RS", -1, Shape.CIRCLE),
    DPAD(CType.DPAD, "D-Pad", -1, Shape.CIRCLE),
    A(CType.BUTTON, "A", Btn.A, Shape.CIRCLE),
    B(CType.BUTTON, "B", Btn.B, Shape.CIRCLE),
    X(CType.BUTTON, "X", Btn.X, Shape.CIRCLE),
    Y(CType.BUTTON, "Y", Btn.Y, Shape.CIRCLE),
    LB(CType.BUTTON, "LB", Btn.LB, Shape.PILL),
    RB(CType.BUTTON, "RB", Btn.RB, Shape.PILL),
    LT(CType.TRIGGER, "LT", -1, Shape.PILL),
    RT(CType.TRIGGER, "RT", -1, Shape.PILL),
    BACK(CType.BUTTON, "Back", Btn.BACK, Shape.CIRCLE),
    GUIDE(CType.BUTTON, "Guide", Btn.GUIDE, Shape.CIRCLE),
    START(CType.BUTTON, "Start", Btn.START, Shape.CIRCLE),
    L3(CType.BUTTON, "L3", Btn.L3, Shape.CIRCLE),
    R3(CType.BUTTON, "R3", Btn.R3, Shape.CIRCLE);

    val isFace get() = this == A || this == B || this == X || this == Y

    /** Buttons and triggers: what can carry an icon or be driven by a volume key. */
    val isPressable get() = type == CType.BUTTON || type == CType.TRIGGER

    /** Name printed for this control in [style]. */
    fun labelIn(style: PadStyle): String = when (style) {
        PadStyle.XBOX -> label
        PadStyle.PLAYSTATION -> when (this) {
            A -> "Cross"; B -> "Circle"; X -> "Square"; Y -> "Triangle"
            LB -> "L1"; RB -> "R1"; LT -> "L2"; RT -> "R2"
            BACK -> "Create"; START -> "Options"; GUIDE -> "PS"
            else -> label
        }
        PadStyle.NINTENDO -> when (this) {
            A -> "B"; B -> "A"; X -> "Y"; Y -> "X"
            LB -> "L"; RB -> "R"; LT -> "ZL"; RT -> "ZR"
            BACK -> "Minus"; START -> "Plus"; GUIDE -> "Home"
            else -> label
        }
    }

    companion object {
        val pressable: List<Ctl> = entries.filter { it.isPressable }
        fun of(name: String?): Ctl? = entries.firstOrNull { it.name == name }
    }
}

/**
 * Position (0..1 of view width/height), size (fraction of the shorter screen side) and look.
 * [icon] is null, "lib:<name>" (ActionIcons) or "img:<file>" (an image the user picked).
 */
class ControlCfg(
    val ctl: Ctl, var x: Float, var y: Float, var size: Float, var visible: Boolean = true,
    var icon: String? = null,
    /** With an icon: show the original button as a small badge on the top right corner. */
    var badge: Boolean = true,
    /** With an icon: keep the button's background. Off = the image is the button. */
    var frame: Boolean = true,
    var color: Int? = null,
    /** null = the profile's opacity. */
    var opacity: Float? = null,
    var shape: Shape = ctl.shape,
) {
    fun copy() = ControlCfg(ctl, x, y, size, visible, icon, badge, frame, color, opacity, shape)

    fun toJson(): JSONObject = JSONObject().put("c", ctl.name).put("x", x.toDouble()).put("y", y.toDouble())
        .put("s", size.toDouble()).put("v", visible).put("badge", badge).put("frame", frame).put("shape", shape.name)
        .apply {
            icon?.let { put("icon", it) }
            color?.let { put("color", it) }
            opacity?.let { put("op", it.toDouble()) }
        }

    /** Back to the plain button of the current style; position and size stay. */
    fun clearLook() {
        icon = null; badge = true; frame = true; color = null; opacity = null; shape = ctl.shape
    }

    companion object {
        const val LIB = "lib:"
        const val IMG = "img:"
    }
}

enum class StickMode { FIXED, FLOATING }

/** How the right stick is played: dragging anywhere free on the screen, or a stick on the screen. */
enum class LookMode { SWIPE, STICK }

class PadProfile(
    var name: String,
    var opacity: Float = 0.6f,
    var scale: Float = 1f,
    var haptics: Boolean = true,
    var stickMode: StickMode = StickMode.FIXED,
    var deadzone: Float = 0.10f,
    var slideButtons: Boolean = true,
    var dpadDiagonals: Boolean = true,
    var triggerAnalog: Boolean = false,
    var style: PadStyle = PadStyle.XBOX,
    var lookMode: LookMode = LookMode.SWIPE,
    var lookSensitivity: Float = 1f,
    var lookAntiDeadzone: Float = 0.12f,
    var volumeUp: Ctl? = null,
    var volumeDown: Ctl? = null,
    val controls: MutableList<ControlCfg> = defaultControls(style),
) {
    fun cfg(c: Ctl): ControlCfg = controls.first { it.ctl == c }

    /** The right stick is replaced by dragging in swipe mode, so it is neither drawn nor touchable. */
    fun isActive(c: ControlCfg) = !(c.ctl == Ctl.RS && lookMode == LookMode.SWIPE)

    fun copy(newName: String = name) = PadProfile(
        newName, opacity, scale, haptics, stickMode, deadzone, slideButtons, dpadDiagonals, triggerAnalog,
        style, lookMode, lookSensitivity, lookAntiDeadzone, volumeUp, volumeDown,
        controls.map { it.copy() }.toMutableList(),
    )

    fun resetLayout() {
        controls.clear(); controls.addAll(defaultControls(style))
    }

    /** Switches to [newStyle] and its button positions, keeping the icons and colors already chosen. */
    fun applyStyle(newStyle: PadStyle) {
        style = newStyle
        for (d in defaultControls(newStyle)) cfg(d.ctl).apply { x = d.x; y = d.y; size = d.size; visible = d.visible }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("opacity", opacity.toDouble()).put("scale", scale.toDouble())
        .put("haptics", haptics).put("stickMode", stickMode.name).put("deadzone", deadzone.toDouble())
        .put("slide", slideButtons).put("diag", dpadDiagonals).put("trigAnalog", triggerAnalog)
        .put("style", style.name).put("look", lookMode.name)
        .put("lookSens", lookSensitivity.toDouble()).put("lookDz", lookAntiDeadzone.toDouble())
        .put("controls", JSONArray().apply { controls.forEach { put(it.toJson()) } })
        .apply {
            volumeUp?.let { put("volUp", it.name) }
            volumeDown?.let { put("volDown", it.name) }
        }

    companion object {
        const val DEFAULT_NAME = "Xbox 360 (default)"

        fun defaultControls(style: PadStyle = PadStyle.XBOX): MutableList<ControlCfg> {
            val list = mutableListOf(
                ControlCfg(Ctl.LT, 0.075f, 0.11f, 0.12f),
                ControlCfg(Ctl.LB, 0.185f, 0.11f, 0.12f),
                ControlCfg(Ctl.RB, 0.815f, 0.11f, 0.12f),
                ControlCfg(Ctl.RT, 0.925f, 0.11f, 0.12f),
                ControlCfg(Ctl.LS, 0.135f, 0.50f, 0.36f),
                ControlCfg(Ctl.DPAD, 0.31f, 0.78f, 0.30f),
                ControlCfg(Ctl.RS, 0.69f, 0.78f, 0.30f),
                ControlCfg(Ctl.Y, 0.875f, 0.36f, 0.15f),
                ControlCfg(Ctl.X, 0.805f, 0.52f, 0.15f),
                ControlCfg(Ctl.B, 0.945f, 0.52f, 0.15f),
                ControlCfg(Ctl.A, 0.875f, 0.68f, 0.15f),
                ControlCfg(Ctl.BACK, 0.42f, 0.11f, 0.10f),
                ControlCfg(Ctl.GUIDE, 0.50f, 0.11f, 0.12f),
                ControlCfg(Ctl.START, 0.58f, 0.11f, 0.10f),
                ControlCfg(Ctl.L3, 0.285f, 0.36f, 0.10f),
                ControlCfg(Ctl.R3, 0.565f, 0.62f, 0.10f),
            )
            fun at(c: Ctl, x: Float, y: Float, s: Float) = list.first { it.ctl == c }.let { it.x = x; it.y = y; it.size = s }
            when (style) {
                PadStyle.XBOX -> Unit
                // D-pad on top, both sticks low and symmetric.
                PadStyle.PLAYSTATION -> {
                    at(Ctl.DPAD, 0.125f, 0.45f, 0.31f)
                    at(Ctl.LS, 0.30f, 0.76f, 0.36f)
                    at(Ctl.RS, 0.70f, 0.76f, 0.36f)
                    at(Ctl.L3, 0.43f, 0.62f, 0.10f)
                    at(Ctl.R3, 0.57f, 0.62f, 0.10f)
                    at(Ctl.BACK, 0.29f, 0.11f, 0.10f)
                    at(Ctl.START, 0.71f, 0.11f, 0.10f)
                }
                // Same stick placement as Xbox; minus and plus sit apart, Home below plus.
                PadStyle.NINTENDO -> {
                    at(Ctl.BACK, 0.36f, 0.11f, 0.10f)
                    at(Ctl.START, 0.64f, 0.11f, 0.10f)
                    at(Ctl.GUIDE, 0.57f, 0.27f, 0.10f)
                }
            }
            return list
        }

        /** One ready-made profile per style. */
        fun builtIn(style: PadStyle) = PadProfile(if (style == PadStyle.XBOX) DEFAULT_NAME else style.label, style = style)

        private inline fun <reified T : Enum<T>> JSONObject.enum(key: String, def: T): T =
            enumValues<T>().firstOrNull { it.name == optString(key) } ?: def

        fun fromJson(o: JSONObject): PadProfile {
            val p = PadProfile(
                name = o.optString("name", "Profile"),
                opacity = o.optDouble("opacity", 0.6).toFloat(),
                scale = o.optDouble("scale", 1.0).toFloat(),
                haptics = o.optBoolean("haptics", true),
                stickMode = o.enum("stickMode", StickMode.FIXED),
                deadzone = o.optDouble("deadzone", 0.10).toFloat(),
                slideButtons = o.optBoolean("slide", true),
                dpadDiagonals = o.optBoolean("diag", true),
                triggerAnalog = o.optBoolean("trigAnalog", false),
                style = o.enum("style", PadStyle.XBOX),
                lookMode = o.enum("look", LookMode.SWIPE),
                lookSensitivity = o.optDouble("lookSens", 1.0).toFloat().coerceIn(0.2f, 4f),
                lookAntiDeadzone = o.optDouble("lookDz", 0.12).toFloat().coerceIn(0f, 0.4f),
                volumeUp = Ctl.of(o.optString("volUp"))?.takeIf { it.isPressable },
                volumeDown = Ctl.of(o.optString("volDown"))?.takeIf { it.isPressable },
            )
            val arr = o.optJSONArray("controls")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    val ctl = Ctl.of(c.optString("c")) ?: continue
                    val cfg = p.controls.firstOrNull { it.ctl == ctl } ?: continue
                    cfg.x = c.optDouble("x", cfg.x.toDouble()).toFloat().coerceIn(0f, 1f)
                    cfg.y = c.optDouble("y", cfg.y.toDouble()).toFloat().coerceIn(0f, 1f)
                    cfg.size = c.optDouble("s", cfg.size.toDouble()).toFloat().coerceIn(0.05f, 0.7f)
                    cfg.visible = c.optBoolean("v", true)
                    cfg.icon = c.optString("icon").ifEmpty { null }
                    cfg.badge = c.optBoolean("badge", true)
                    cfg.frame = c.optBoolean("frame", true)
                    cfg.color = if (c.has("color")) c.optInt("color") else null
                    cfg.opacity = if (c.has("op")) c.optDouble("op").toFloat().coerceIn(0.1f, 1f) else null
                    cfg.shape = c.enum("shape", ctl.shape)
                }
            }
            return p
        }
    }
}
