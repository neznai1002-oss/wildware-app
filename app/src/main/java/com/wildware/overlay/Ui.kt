package com.wildware.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ===================== Палитра и размеры (сняты со скриншотов) =====================
val BLUE = 0xFF0A84FF.toInt()
val GREEN = 0xFF34C759.toInt()
val GRAY = 0xFF8E8E93.toInt()
val GRAY_LIGHT = 0xFFAEAEB2.toInt()
val GRAY_DIM = 0xFF5A5A5F.toInt()
val LINK = 0xFF4DA3FF.toInt()
val PANEL_BG = 0xF50E0E10.toInt()
val SIDE_BG = 0xFF1C1C1F.toInt()
val CARD_BG = 0xFF1C1C1E.toInt()
val DETAIL_TOP = 0xFF1F1F22.toInt()
val DETAIL_BOTTOM = 0xFF151517.toInt()
val FIELD_BG = 0xFF2A2A2D.toInt()
val CHIP_BG = 0xFF3A3A3C.toInt()
val MENU_BG = 0xF72C2C2F.toInt()
val TOGGLE_OFF = 0xFF39393D.toInt()
val SEL_ON = 0xFF2C2C2F.toInt()
val MARK_BG = 0xE61C1C21.toInt()
val HANDLE = 0xFF48484A.toInt()
const val SEL_OFF = 0x002C2C2F
const val NAV_OFF = 0x000A84FF
const val STROKE = 0x1AFFFFFF
const val STROKE_SOFT = 0x14FFFFFF
const val LINE = 0x1AFFFFFF

const val M = ViewGroup.LayoutParams.MATCH_PARENT
const val W = ViewGroup.LayoutParams.WRAP_CONTENT

// Базовый размер панели в «дизайн-единицах». Всё масштабируется коэффициентом под экран.
const val DW = 820f
const val DH = 480f

val EASE = PathInterpolator(.32f, .72f, 0f, 1f)
val EASE_IN = PathInterpolator(.4f, 0f, 1f, 1f)
val EASE_OUT = PathInterpolator(0f, 0f, .2f, 1f)

fun lerpColor(a: Int, b: Int, t: Float): Int {
    val f = t.coerceIn(0f, 1f)
    fun ch(x: Int, y: Int) = (x + (y - x) * f).roundToInt()
    return (ch(a ushr 24 and 0xFF, b ushr 24 and 0xFF) shl 24) or
        (ch(a shr 16 and 0xFF, b shr 16 and 0xFF) shl 16) or
        (ch(a shr 8 and 0xFF, b shr 8 and 0xFF) shl 8) or
        ch(a and 0xFF, b and 0xFF)
}

// ===================== Модель данных =====================
class Row(val k: String, val t: String, var on: Boolean = false, val id: String = "", var v: String = "", val opts: List<String> = emptyList())
class Panel(val title: String, val sub: String, val rows: List<Row>)
class Item(val t: String, val d: String, var on: Boolean = false, val arrow: Boolean = false, val p: Panel? = null)
class Nav(val id: String, val n: String, val c: Int, val k: Int)

val REC_RED = 0xFFFF453A.toInt()
val ORANGE = 0xFFFF9F0A.toInt()

// k: "tg" тоггл, "sel" выпадающий список, "in" поле ввода, "btn" применить водяной знак,
//    "act" кнопка-действие, "st" строка статуса, "log" лог мода
val CONN = Panel("Подключение", "Запуск NoomiClone и внедрение мода", listOf(
    Row("st", "Статус", id = "status"),
    Row("act", "🚀 Запустить игру и мод", id = "launch"),
    Row("act", "Отключить мод", id = "detach"),
    Row("log", "Лог", id = "log")))
val REC = Panel("Повтор трюка", "Запиши трюк и повтори его точь-в-точь", listOf(
    Row("st", "Статус", id = "status"),
    Row("act", "● Начать запись", id = "rec"),
    Row("act", "■ Стоп", id = "stop"),
    Row("act", "▶ Повторить трюк", id = "play"),
    Row("tg", "Повторять по кругу", id = "loop"),
    Row("sel", "Скорость повтора", id = "speed", v = "1x", opts = listOf("0.25x", "0.5x", "1x", "1.5x", "2x"))))
val GAME = Panel("Скорость игры", "Slow-mo для всей игры", listOf(
    Row("sel", "Скорость", id = "time", v = "1x", opts = listOf("0.1x", "0.25x", "0.5x", "1x", "1.5x", "2x"))))
val PLAYER = Panel("Игрок", "Какой объект записывать", listOf(
    Row("in", "Имя объекта игрока", id = "player", v = "Player"),
    Row("act", "Применить", id = "setplayer"),
    Row("act", "Показать объекты сцены", id = "objs"),
    Row("log", "Лог", id = "log")))
val WMP = Panel("Водяной знак", "Метка открытия меню поверх игры", listOf(
    Row("tg", "Время", true, "time"),
    Row("sel", "Расположение", id = "pos", v = "По центру", opts = listOf("Слева", "По центру", "Справа")),
    Row("in", "Надпись", id = "txt", v = ""), Row("in", "Акцент #RRGGBB", id = "acc", v = "#0A84FF"),
    Row("btn", "Применить водяной знак")))
val NAV = listOf(
    Nav("home", "Home", 0xFF0A84FF.toInt(), 0),
    Nav("trick", "Трюки", 0xFFFF453A.toInt(), 14),
    Nav("game", "Игра", 0xFF30D158.toInt(), 4),
    Nav("player", "Игрок", 0xFFBF5AF2.toInt(), 2),
    Nav("hud", "HUD", 0xFF5E5CE6.toInt(), 6))
val DATA = mapOf(
    "home" to listOf(Item("Подключение", "Запуск игры и мода", arrow = true, p = CONN)),
    "trick" to listOf(Item("Повтор трюка", "Запись и воспроизведение", arrow = true, p = REC)),
    "game" to listOf(Item("Скорость игры", "Замедление и ускорение", arrow = true, p = GAME)),
    "player" to listOf(Item("Игрок", "Объект персонажа", arrow = true, p = PLAYER)),
    "hud" to listOf(Item("Водяной знак", "Метка открытия меню поверх игры", true, p = WMP)))

// ===================== Пружина (физика, без библиотек) =====================
// Сохраняет скорость при прерывании, поэтому быстрые тапы не дают рывков.
class Spring(
    var stiffness: Float,
    var dampingRatio: Float,
    initial: Float,
    private val onUpdate: (Float) -> Unit
) : Choreographer.FrameCallback {
    var value = initial
        private set
    private var target = initial
    private var velocity = 0f
    private var running = false
    private var last = 0L
    var onEnd: (() -> Unit)? = null

    fun animateTo(t: Float) {
        target = t
        if (!running) {
            running = true; last = 0L
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun snapTo(t: Float) {
        cancel(); value = t; target = t; velocity = 0f; onUpdate(t)
    }

    fun cancel() {
        if (running) { running = false; Choreographer.getInstance().removeFrameCallback(this) }
        velocity = 0f
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (last == 0L) 1f / 60f else ((frameTimeNanos - last) / 1_000_000_000f).coerceIn(0.001f, 1f / 30f)
        last = frameTimeNanos
        val c = 2f * dampingRatio * sqrt(stiffness)
        val step = dt / 4f
        repeat(4) {
            val a = -stiffness * (value - target) - c * velocity
            velocity += a * step
            value += velocity * step
        }
        if (abs(value - target) < 0.0008f && abs(velocity) < 0.01f) {
            value = target; velocity = 0f; running = false
            onUpdate(value); onEnd?.invoke()
            return
        }
        onUpdate(value)
        Choreographer.getInstance().postFrameCallback(this)
    }
}

// Плавная смена цвета фона без утечек: аниматор живёт в объекте, а не в глобальной HashMap.
class Tint(private val d: GradientDrawable, start: Int) {
    var color = start
        private set
    private var anim: ValueAnimator? = null

    init { d.setColor(start) }

    fun to(c: Int, dur: Long = 240) {
        anim?.cancel()
        if (c == color) return
        val from = color
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = dur; interpolator = EASE
            addUpdateListener { color = lerpColor(from, c, it.animatedFraction); d.setColor(color) }
            start()
        }
    }

    fun snap(c: Int) { anim?.cancel(); anim = null; color = c; d.setColor(c) }

    fun cancel() { anim?.cancel(); anim = null }
}

// Нажатие: пружинное сжатие и отпускание с лёгким перелётом.
@SuppressLint("ClickableViewAccessibility")
fun View.pressable(to: Float = 0.96f) {
    val s = Spring(900f, 0.9f, 1f) { v -> scaleX = v; scaleY = v }
    setOnTouchListener { _, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { s.stiffness = 1500f; s.dampingRatio = 1f; s.animateTo(to) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { s.stiffness = 520f; s.dampingRatio = 0.55f; s.animateTo(1f) }
        }
        false
    }
}

// ===================== Векторные иконки (Path строится один раз) =====================
class Ic(c: Context, k: Int, color: Int = Color.WHITE, stroke: Float = 1.9f, fill: Boolean = false) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = if (fill) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND; strokeWidth = stroke
    }
    private val path = Path()

    init {
        val a = path
        when (k) {
            0 -> { a.moveTo(4.5f, 10.5f); a.lineTo(12f, 4.2f); a.lineTo(19.5f, 10.5f); a.lineTo(19.5f, 19.5f); a.lineTo(4.5f, 19.5f); a.close()
                a.addRoundRect(RectF(9.6f, 13.5f, 14.4f, 19.5f), 1.2f, 1.2f, Path.Direction.CW) }
            1 -> { a.addCircle(12f, 12f, 7f, Path.Direction.CW); a.addCircle(12f, 12f, 1.6f, Path.Direction.CW)
                a.moveTo(12f, 2.5f); a.lineTo(12f, 6.5f); a.moveTo(12f, 17.5f); a.lineTo(12f, 21.5f)
                a.moveTo(2.5f, 12f); a.lineTo(6.5f, 12f); a.moveTo(17.5f, 12f); a.lineTo(21.5f, 12f) }
            2 -> { a.moveTo(2.5f, 12f); a.quadTo(12f, 3.2f, 21.5f, 12f); a.quadTo(12f, 20.8f, 2.5f, 12f); a.close()
                a.addCircle(12f, 12f, 3f, Path.Direction.CW) }
            3 -> { a.addArc(RectF(4.5f, 4.5f, 19.5f, 19.5f), 30f, 300f)
                a.moveTo(19.2f, 4f); a.lineTo(18.5f, 8.3f); a.lineTo(14.3f, 7.4f) }
            4 -> { a.moveTo(4f, 8f); a.lineTo(6.6f, 8f); a.moveTo(11.4f, 8f); a.lineTo(20f, 8f)
                a.moveTo(4f, 16f); a.lineTo(12.6f, 16f); a.moveTo(17.4f, 16f); a.lineTo(20f, 16f)
                a.addCircle(9f, 8f, 2.4f, Path.Direction.CW); a.addCircle(15f, 16f, 2.4f, Path.Direction.CW) }
            5 -> { a.moveTo(12f, 3f); a.lineTo(21f, 8f); a.lineTo(12f, 13f); a.lineTo(3f, 8f); a.close()
                a.moveTo(3f, 12f); a.lineTo(12f, 17f); a.lineTo(21f, 12f)
                a.moveTo(3f, 16f); a.lineTo(12f, 21f); a.lineTo(21f, 16f) }
            6 -> { a.addRoundRect(RectF(4.5f, 5.5f, 18.5f, 19.5f), 3f, 3f, Path.Direction.CW); a.moveTo(11f, 13f); a.lineTo(20f, 4f) }
            7 -> { a.addCircle(10.5f, 10.5f, 6f, Path.Direction.CW); a.moveTo(15f, 15f); a.lineTo(20.5f, 20.5f) }
            8 -> { a.moveTo(7.5f, 9.5f); a.lineTo(12f, 5f); a.lineTo(16.5f, 9.5f); a.moveTo(7.5f, 14.5f); a.lineTo(12f, 19f); a.lineTo(16.5f, 14.5f) }
            9 -> { a.moveTo(9f, 5f); a.lineTo(16f, 12f); a.lineTo(9f, 19f) }
            10 -> { a.moveTo(4.5f, 12.5f); a.lineTo(9.8f, 17.8f); a.lineTo(19.5f, 6.8f) }
            11 -> { a.moveTo(6f, 6f); a.lineTo(18f, 18f); a.moveTo(18f, 6f); a.lineTo(6f, 18f) }
            12 -> { a.moveTo(7f, 16.5f); a.lineTo(7f, 11f); a.cubicTo(7f, 7.8f, 9.2f, 5.5f, 12f, 5.5f); a.cubicTo(14.8f, 5.5f, 17f, 7.8f, 17f, 11f)
                a.lineTo(17f, 16.5f); a.moveTo(5.5f, 16.5f); a.lineTo(18.5f, 16.5f); a.moveTo(10.2f, 19.3f); a.quadTo(12f, 20.7f, 13.8f, 19.3f) }
            13 -> { a.addArc(RectF(5f, 5.5f, 19f, 19.5f), -60f, 300f); a.moveTo(12f, 3.8f); a.lineTo(12f, 11f) }
            14 -> { a.moveTo(8.5f, 6.2f); a.lineTo(18f, 12f); a.lineTo(8.5f, 17.8f); a.close() }
            15 -> a.addRoundRect(RectF(7f, 7f, 17f, 17f), 2.5f, 2.5f, Path.Direction.CW)
            else -> a.addCircle(12f, 12f, 8f, Path.Direction.CW)
        }
    }

    override fun onDraw(c: Canvas) {
        val s = min(width, height) / 24f
        c.save()
        c.translate((width - 24f * s) / 2f, (height - 24f * s) / 2f)
        c.scale(s, s)
        c.drawPath(path, p)
        c.restore()
    }
}

// ===================== Логотип W (градиент от акцентного цвета) =====================
class LogoView(c: Context, accent: Int) : View(c) {
    var accent: Int = accent
        set(v) { if (field != v) { field = v; dirty = true; invalidate() } }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x2EFFFFFF }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 2.5f
    }
    private val w = Path().apply {
        moveTo(6.3f, 8.6f); quadTo(7.6f, 13.5f, 9.3f, 16.2f); lineTo(12f, 10.6f); lineTo(14.7f, 16.2f); quadTo(16.4f, 13.5f, 17.7f, 8.6f)
    }
    private val rect = RectF()
    private var dirty = true

    override fun onSizeChanged(nw: Int, nh: Int, ow: Int, oh: Int) { dirty = true }

    override fun onDraw(c: Canvas) {
        val fw = width.toFloat(); val fh = height.toFloat()
        if (dirty) {
            bg.shader = LinearGradient(0f, 0f, fw, fh, lerpColor(accent, Color.WHITE, .22f), lerpColor(accent, Color.BLACK, .14f), Shader.TileMode.CLAMP)
            dirty = false
        }
        val r = min(fw, fh) * 0.25f
        rect.set(0f, 0f, fw, fh)
        c.drawRoundRect(rect, r, r, bg)
        rim.strokeWidth = max(1f, fw / 40f)
        rect.inset(rim.strokeWidth / 2f, rim.strokeWidth / 2f)
        c.drawRoundRect(rect, r, r, rim)
        val s = min(fw, fh) / 24f
        c.save(); c.scale(s, s); c.drawPath(w, glyph); c.restore()
    }
}

// ===================== Тоггл в стиле iOS: пружина + растяжение кружка при нажатии =====================
@SuppressLint("ClickableViewAccessibility")
class Sw(c: Context, on: Boolean, private val unit: Float, private val onChange: (Boolean) -> Unit = {}) : View(c) {
    var on = on
        private set
    private var pos = if (on) 1f else 0f
    private var press = 0f
    private val posSpring = Spring(560f, 0.66f, pos) { pos = it; invalidate() }
    private val pressSpring = Spring(1100f, 0.95f, 0f) { press = it; invalidate() }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; setShadowLayer(2.2f * unit, 0f, 1f * unit, 0x40000000) }
    private val rect = RectF()

    init { isClickable = true }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((46 * unit).roundToInt(), (28 * unit).roundToInt())

    fun toggle() {
        on = !on
        posSpring.animateTo(if (on) 1f else 0f)
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        onChange(on)
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> pressSpring.animateTo(1f)
            MotionEvent.ACTION_UP -> {
                pressSpring.animateTo(0f)
                if (e.x >= -width * .3f && e.x <= width * 1.3f && e.y >= -height.toFloat() && e.y <= height * 2f) { performClick(); toggle() }
            }
            MotionEvent.ACTION_CANCEL -> pressSpring.animateTo(0f)
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        track.color = lerpColor(TOGGLE_OFF, GREEN, pos)
        rect.set(0f, 0f, w, h)
        c.drawRoundRect(rect, h / 2f, h / 2f, track)
        val m = 2f * unit
        val r = h / 2f - m
        val stretch = press * 6f * unit
        val travel = w - 2f * m - 2f * r - stretch
        val x0 = m + travel * pos.coerceIn(-0.08f, 1.08f)
        rect.set(x0, m, x0 + 2f * r + stretch, h - m)
        c.drawRoundRect(rect, r, r, thumb)
    }
}

// ===================== Корень панели: клавиша Назад, касания снаружи, фокус окна =====================
class PanelRoot(c: Context) : FrameLayout(c) {
    var onBack: (() -> Unit)? = null
    var onOutside: (() -> Unit)? = null
    var onDown: ((MotionEvent) -> Unit)? = null
    var onFocus: ((Boolean) -> Unit)? = null

    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) onBack?.invoke()
            return true
        }
        return super.dispatchKeyEventPreIme(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) { onOutside?.invoke(); return false }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) onDown?.invoke(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        onFocus?.invoke(hasWindowFocus)
    }
}
