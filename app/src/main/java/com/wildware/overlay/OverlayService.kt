package com.wildware.overlay

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min

// ===== Цвета и константы =====
val BLUE = 0xFF0A84FF.toInt()
val GRAY = 0xFF8E8E93.toInt()
val LINE = 0x1AFFFFFF
const val SELC = 0x47787880
const val SELT = 0x00787880
const val M = ViewGroup.LayoutParams.MATCH_PARENT
const val W = ViewGroup.LayoutParams.WRAP_CONTENT
val EASE = PathInterpolator(.32f, .72f, 0f, 1f)

// ===== Модель данных (только визуальные состояния) =====
class Row(val k: String, val t: String, var on: Boolean = false, val id: String = "", var v: String = "")
class Panel(val title: String, val sub: String, val rows: List<Row>)
class Item(val t: String, val d: String, var on: Boolean = false, val arrow: Boolean = false, val p: Panel? = null)
class Nav(val id: String, val n: String, val c: Int, val k: Int)

fun tg(t: String, on: Boolean = false) = Row("tg", t, on)
val AIM = Panel("Аим", "Предикт и наведение навыков", listOf(
    tg("Наводить обычные атаки", true), tg("Наводить автоатаку"), tg("Наводить супер"), tg("Наводить гаджеты"),
    tg("Игроки", true), tg("Существа и турели"), tg("Параметры из игры"), tg("Учитывать стены", true)))
val NEXUS = Panel("Nexus · настройка", "Профили адаптивного уклонения", listOf(
    tg("Профиль «Мягкий»", true), tg("Профиль «Агрессивный»"), tg("Адаптация по пингу")))
val WMP = Panel("Водяной знак", "Метка открытия меню поверх игры", listOf(
    Row("tg", "Время", true, "time"), Row("sel", "Расположение"),
    Row("in", "Надпись", id = "txt", v = "WildWare"), Row("in", "Акцент #RRGGBB", id = "acc", v = "#0A84FF"),
    Row("btn", "Применить водяной знак")))
val NAV = listOf(
    Nav("home", "Home", 0xFF0A84FF.toInt(), 0), Nav("combat", "Combat", 0xFFFF453A.toInt(), 1),
    Nav("visuals", "Visuals", 0xFFBF5AF2.toInt(), 2), Nav("auto", "Auto", 0xFF34C759.toInt(), 3),
    Nav("system", "System", 0xFF8E8E93.toInt(), 4), Nav("config", "Config", 0xFFFF9F0A.toInt(), 5),
    Nav("hud", "HUD", 0xFF5E5CE6.toInt(), 6))
val DATA = mapOf(
    "home" to listOf(Item("Добро пожаловать", "Версия 0.88 · статус: активно"), Item("Обновления", "Список изменений", arrow = true)),
    "combat" to listOf(Item("Аим", "Предикт и наведение навыков", true, p = AIM), Item("Автододж", "Прогноз снарядов и безопасные пути"),
        Item("Nexus · настройка", "Профили адаптивного уклонения", arrow = true, p = NEXUS), Item("Килл-аура", "Команда атаки прямо в игровую очередь")),
    "visuals" to listOf(Item("ESP", "Рамки и подписи игроков", true), Item("Линии", "Линии к целям"), Item("Радар", "Мини-карта поверх боя")),
    "auto" to listOf(Item("Автосбор", "Подбор бонусов"), Item("Автосупер", "Активация по условию")),
    "system" to listOf(Item("Частота кадров", "Лимит FPS", true), Item("Режим экономии", "Снижает нагрузку")),
    "config" to listOf(Item("Сохранить конфиг", "Локальный профиль", arrow = true), Item("Загрузить конфиг", "Из списка профилей", arrow = true)),
    "hud" to listOf(Item("FPS и координаты", "Информация поверх боя"), Item("Водяной знак", "Метка открытия меню поверх игры", true, p = WMP)))

// ===== Векторные иконки, нарисованные Canvas-ом =====
class Ic(c: Context, val k: Int) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 1.9f
    }
    override fun onDraw(c: Canvas) {
        c.save(); val s = width / 24f; c.scale(s, s)
        when (k) {
            0 -> { val a = Path(); a.moveTo(4f, 11f); a.lineTo(12f, 4f); a.lineTo(20f, 11f); a.lineTo(20f, 20f); a.lineTo(4f, 20f); a.close(); c.drawPath(a, p); c.drawRect(9.5f, 13f, 14.5f, 20f, p) }
            1 -> { c.drawCircle(12f, 12f, 7f, p); c.drawCircle(12f, 12f, 2f, p); c.drawLine(12f, 2f, 12f, 6f, p); c.drawLine(12f, 18f, 12f, 22f, p); c.drawLine(2f, 12f, 6f, 12f, p); c.drawLine(18f, 12f, 22f, 12f, p) }
            2 -> { c.drawOval(RectF(2.5f, 6.5f, 21.5f, 17.5f), p); c.drawCircle(12f, 12f, 3f, p) }
            3 -> { c.drawArc(RectF(4f, 4f, 20f, 20f), -30f, 290f, false, p); val a = Path(); a.moveTo(14f, 1.5f); a.lineTo(19.5f, 5f); a.lineTo(14f, 8.5f); c.drawPath(a, p) }
            4 -> { c.drawLine(3f, 7f, 21f, 7f, p); c.drawLine(3f, 17f, 21f, 17f, p); c.drawCircle(9f, 7f, 2.6f, p); c.drawCircle(15f, 17f, 2.6f, p) }
            5 -> { val a = Path(); a.moveTo(12f, 3f); a.lineTo(21f, 8f); a.lineTo(12f, 13f); a.lineTo(3f, 8f); a.close(); c.drawPath(a, p)
                val b = Path(); b.moveTo(3f, 12f); b.lineTo(12f, 17f); b.lineTo(21f, 12f); c.drawPath(b, p)
                val d = Path(); d.moveTo(3f, 16f); d.lineTo(12f, 21f); d.lineTo(21f, 16f); c.drawPath(d, p) }
            6 -> { c.drawRoundRect(RectF(4f, 5f, 19f, 20f), 3f, 3f, p); c.drawLine(11f, 13f, 21f, 3f, p) }
            else -> { c.drawCircle(10.5f, 10.5f, 6.5f, p); c.drawLine(15.5f, 15.5f, 21f, 21f, p) }
        }
        c.restore()
    }
}

// ===== Тоггл: серый → зелёный, кружок с spring-анимацией =====
class Sw(c: Context, var on: Boolean, val s: Float, val onChange: (Boolean) -> Unit = {}) : View(c) {
    private var p = if (on) 1f else 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density * s
    init {
        setOnClickListener {
            on = !on
            ValueAnimator.ofFloat(p, if (on) 1f else 0f).apply {
                duration = 380; interpolator = OvershootInterpolator(1.8f)
                addUpdateListener { p = it.animatedValue as Float; invalidate() }
            }.start()
            onChange(on)
        }
    }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((50 * d).toInt(), (30 * d).toInt())
    override fun onDraw(c: Canvas) {
        paint.color = ArgbEvaluator().evaluate(p.coerceIn(0f, 1f), 0xFF3A3A3C.toInt(), 0xFF34C759.toInt()) as Int
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), height / 2f, height / 2f, paint)
        paint.color = Color.WHITE
        c.drawCircle((15 + 20 * p) * d, height / 2f, 13 * d, paint)
    }
}

// Нажатие: сжатие до 0.96, отпускание с пружиной
fun View.pressable() {
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(.96f).scaleY(.96f).setDuration(100).setInterpolator(null).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(OvershootInterpolator(3f)).start()
        }
        false
    }
}

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private val h = Handler(Looper.getMainLooper())
    private var panel: FrameLayout? = null
    private var panelLp: WindowManager.LayoutParams? = null
    private var mark: LinearLayout? = null
    private var markLp: WindowManager.LayoutParams? = null
    private lateinit var nameTv: TextView
    private lateinit var dotTv: TextView
    private lateinit var timeTv: TextView
    private lateinit var logoMark: TextView
    private var holder: FrameLayout? = null
    private var rowHost: LinearLayout? = null
    private var titleTv: TextView? = null
    private var cardViews = listOf<View>()
    private val navBg = HashMap<String, GradientDrawable>()
    private val navViews = ArrayList<View>()
    private var sc = 1f
    private var cur = "combat"
    private var sel = 0
    private var markText = "WildWare"
    private var markPos = "По центру"
    private var markTime = true
    private var markOn = true
    private var accent = BLUE
    private var etTxt: EditText? = null
    private var etAcc: EditText? = null

    // ---------- helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun u(v: Int) = max(1, (v * resources.displayMetrics.density * sc).toInt())
    private fun lpv(w: Int, hh: Int, wt: Float = 0f) = LinearLayout.LayoutParams(w, hh, wt)
    private fun tv(t: String, sp: Float, c: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = t; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * sc); setTextColor(c)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private fun rr(f: Int, r: Int, s: Int = 0) = GradientDrawable().apply {
        setColor(f); cornerRadius = u(r).toFloat(); if (s != 0) setStroke(max(1, u(1) / 2), s)
    }
    private fun line() = View(this).apply { setBackgroundColor(LINE) }
    private fun owLp(w: Int, hh: Int, extra: Int = 0) = WindowManager.LayoutParams(
        w, hh, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or extra, PixelFormat.TRANSLUCENT)
    private fun logo(size: Int, r: Int = 12) = TextView(this).apply {
        text = "W"; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u(size) * 0.55f)
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF3D9BFF.toInt(), 0xFF1F5FFF.toInt())).apply { cornerRadius = u(r).toFloat() }
        layoutParams = lpv(u(size), u(size))
    }
    private val colorOf = HashMap<GradientDrawable, Int>()
    private val anims = HashMap<GradientDrawable, ValueAnimator>()
    private fun bgd(c: Int, r: Int = 0) = GradientDrawable().apply { setColor(c); if (r > 0) cornerRadius = u(r).toFloat(); colorOf[this] = c }
    private fun fade(d: GradientDrawable, to: Int) {
        anims[d]?.cancel()
        val from = colorOf[d] ?: to
        anims[d] = ValueAnimator.ofObject(ArgbEvaluator(), from, to).apply {
            duration = 300
            addUpdateListener { val c = it.animatedValue as Int; colorOf[d] = c; d.setColor(c) }
            start()
        }
    }

    // ---------- жизненный цикл ----------
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (mark == null) { wm = getSystemService(WINDOW_SERVICE) as WindowManager; startFg(); buildMark() }
        return START_STICKY
    }
    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        panel?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        panel = null
    }
    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        listOf(panel, mark).forEach { v -> try { if (v != null) wm.removeView(v) } catch (e: Exception) { } }
        super.onDestroy()
    }
    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ww", "WildWare", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "ww").setContentTitle("WildWare").setContentText("Оверлей запущен")
            .setSmallIcon(android.R.drawable.ic_menu_view).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
    }

    // ---------- Водяной знак: он же кнопка открытия меню ----------
    private fun buildMark() {
        val m = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; background = rr(0xB8141418.toInt(), 30, 0x24FFFFFF) }
        logoMark = logo(30, 8); nameTv = tv(markText, 15f, bold = true)
        dotTv = tv("•", 15f, GRAY); timeTv = tv("", 15f, bold = true)
        m.addView(logoMark); m.addView(nameTv, lpv(W, W).apply { marginStart = dp(10) })
        m.addView(dotTv, lpv(W, W).apply { marginStart = dp(8); marginEnd = dp(8) }); m.addView(timeTv)
        m.pressable(); m.setOnClickListener { if (panel == null) openPanel() else closePanel() }
        markLp = owLp(W, W).apply { y = dp(14) }
        val c0 = Calendar.getInstance()
        timeTv.text = String.format("%02d:%02d", c0.get(Calendar.HOUR_OF_DAY), c0.get(Calendar.MINUTE))
        mark = m; applyMark(); wm.addView(m, markLp)
        dropMark()
        h.post(object : Runnable {   // часы
            override fun run() {
                val c = Calendar.getInstance()
                timeTv.text = String.format("%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
                h.postDelayed(this, 10000)
            }
        })
    }
    private fun applyMark() {
        val m = mark ?: return; val l = markLp ?: return
        when (markPos) {
            "Слева" -> { l.gravity = Gravity.TOP or Gravity.START; l.x = dp(14) }
            "По центру" -> { l.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; l.x = 0 }
            else -> { l.gravity = Gravity.TOP or Gravity.END; l.x = dp(14) }
        }
        nameTv.text = markText
        nameTv.visibility = if (markOn) View.VISIBLE else View.GONE   // выключен — остаётся только значок, чтобы меню можно было открыть
        dotTv.visibility = if (markOn && markTime) View.VISIBLE else View.GONE
        timeTv.visibility = dotTv.visibility
        m.setPadding(dp(6), dp(6), if (markOn) dp(18) else dp(6), dp(6))
        (logoMark.background as GradientDrawable).setColor(accent)
        if (m.isAttachedToWindow) wm.updateViewLayout(m, l)
    }
    private fun dropMark() {   // slide-down с bounce
        val m = mark ?: return
        m.translationY = -dp(90).toFloat()
        m.animate().translationY(0f).setDuration(750).setInterpolator(OvershootInterpolator(1.5f)).start()
    }

    // ---------- Открытие / закрытие меню ----------
    private fun openPanel() {
        val dm = resources.displayMetrics; val d = dm.density
        sc = min((dm.widthPixels - 24 * d) / (820 * d), (dm.heightPixels - 24 * d) / (420 * d)).coerceAtMost(1.6f)
        val w = (820 * d * sc).toInt(); val hh = (420 * d * sc).toInt()
        val lp = owLp(w, hh).apply { gravity = Gravity.CENTER }
        if (Build.VERSION.SDK_INT >= 31) { lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND; lp.blurBehindRadius = 40 }
        val loc = IntArray(2); mark?.getLocationOnScreen(loc)
        val p = FrameLayout(this).apply {
            background = rr(0xEB0C0C0E.toInt(), 34, LINE); clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND
            pivotX = loc[0] + (mark?.width ?: 0) / 2f - (dm.widthPixels - w) / 2f
            pivotY = loc[1] + (mark?.height ?: 0) / 2f - (dm.heightPixels - hh) / 2f
            alpha = 0f; scaleX = .2f; scaleY = .2f
        }
        sel = DATA[cur]!!.indexOfFirst { it.p != null }
        panel = p; panelLp = lp
        p.addView(buildPanel())
        p.addView(View(this).apply { background = rr(0x59FFFFFF, 3) }, FrameLayout.LayoutParams(u(44), u(4), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = u(6) })
        wm.addView(p, lp)
        renderContent()
        p.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(520).setInterpolator(OvershootInterpolator(.8f)).start()
        navViews.forEachIndexed { i, v ->   // каскад пунктов меню
            v.alpha = 0f; v.translationX = -u(18).toFloat()
            v.animate().alpha(1f).translationX(0f).setStartDelay(120L + i * 40L).setDuration(380).setInterpolator(EASE).start()
        }
    }
    private fun closePanel() {
        val p = panel ?: return
        val l = panelLp
        panel = null
        // прячем клавиатуру, если поле ввода было в фокусе
        p.findFocus()?.let { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(it.windowToken, 0) }
        p.animate().alpha(0f).scaleX(.2f).scaleY(.2f).setDuration(260).setInterpolator(AccelerateInterpolator()).withEndAction {
            // Фикс мигания: сначала полностью гасим содержимое и окно, и только потом убираем окно
            p.visibility = View.INVISIBLE
            if (l != null) {
                l.alpha = 0f
                l.flags = l.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                try { wm.updateViewLayout(p, l) } catch (e: Exception) { }
            }
            p.postDelayed({ try { wm.removeView(p) } catch (e: Exception) { } }, 150)
        }.start()
    }
    private fun focusable(on: Boolean) {   // для клавиатуры окно временно становится фокусируемым
        val l = panelLp ?: return; val p = panel ?: return
        l.flags = if (on) l.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() else l.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        try { wm.updateViewLayout(p, l) } catch (e: Exception) { }
    }

    // ---------- Панель ----------
    private fun buildPanel(): View {
        navBg.clear(); navViews.clear()
        val main = LinearLayout(this).apply { setPadding(u(10), u(16), u(10), u(10)) }
        main.addView(buildSide(), lpv(u(196), M))
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(u(16), 0, 0, 0) }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val t = tv(NAV.first { it.id == cur }.n, 28f).apply { typeface = Typeface.DEFAULT_BOLD }
        titleTv = t
        top.addView(t, lpv(0, W, 1f))
        val x = FrameLayout(this).apply { background = rr(0xFF2C2C2E.toInt(), 20); pressable(); setOnClickListener { closePanel() } }
        x.addView(tv("✕", 14f, 0xFFB0B0B5.toInt()).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(M, M))
        top.addView(x, lpv(u(36), u(36)))
        right.addView(top, lpv(M, W).apply { bottomMargin = u(8) })
        val hl = FrameLayout(this); holder = hl
        right.addView(hl, lpv(M, 0, 1f))
        main.addView(right, lpv(0, M, 1f))
        return main
    }

    private fun buildSide(): View {
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(u(10), u(10), u(10), u(8)); background = rr(0xFF1B1B1D.toInt(), 26, LINE) }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(u(2), 0, 0, u(8)) }
        head.addView(logo(38, 11))
        val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tr = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        tr.addView(tv("WildWare", 15f, bold = true))
        tr.addView(tv("premium", 8.5f, BLUE, true).apply { background = rr(0x330A84FF, 20); setPadding(u(6), u(1), u(6), u(1)) }, lpv(W, W).apply { marginStart = u(5) })
        txt.addView(tr); txt.addView(tv("Native C++ · 0.88", 11f, GRAY))
        head.addView(txt, lpv(W, W).apply { marginStart = u(9) })
        s.addView(head)
        val search = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; background = rr(0x3D787880, 16); setPadding(u(12), 0, u(12), 0) }
        search.addView(Ic(this, 7).apply { alpha = .6f }, lpv(u(14), u(14)))
        search.addView(tv("Поиск", 13f, GRAY), lpv(W, W).apply { marginStart = u(8) })
        s.addView(search, lpv(M, u(32)).apply { bottomMargin = u(6) })
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        NAV.forEach { n -> val v = navItem(n); navViews.add(v); col.addView(v, lpv(M, u(34)).apply { bottomMargin = u(2) }) }
        s.addView(col, lpv(M, 0, 1f))
        s.addView(tv(".wild~.ware.premium", 9.5f, 0xFF636366.toInt()))
        return s
    }

    private fun navItem(n: Nav): View {
        val bg = bgd(if (n.id == cur) BLUE else 0x000A84FF, 12)
        navBg[n.id] = bg
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; background = bg; setPadding(u(6), 0, u(6), 0); pressable(); setOnClickListener { selectNav(n) } }
        val light = ArgbEvaluator().evaluate(.3f, n.c, Color.WHITE) as Int
        val ic = FrameLayout(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(light, n.c)).apply { cornerRadius = u(8).toFloat() } }
        ic.addView(Ic(this, n.k), FrameLayout.LayoutParams(u(15), u(15), Gravity.CENTER))
        r.addView(ic, lpv(u(26), u(26)))
        r.addView(tv(n.n, 14.5f), lpv(W, W).apply { marginStart = u(10) })
        return r
    }

    private fun selectNav(n: Nav) {
        if (n.id == cur) return
        fade(navBg[cur]!!, 0x000A84FF); fade(navBg[n.id]!!, BLUE)
        cur = n.id; sel = DATA[cur]!!.indexOfFirst { it.p != null }
        titleTv?.apply { text = n.n; alpha = 0f; animate().alpha(1f).setDuration(250).start() }
        renderContent()
    }

    // Центральная область: список + детали
    private fun renderContent() {
        val hl = holder ?: return
        val items = DATA[cur]!!
        val row = LinearLayout(this); rowHost = row
        row.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(buildList(items)) }, lpv(u(252), M))
        hl.removeAllViews(); hl.addView(row, FrameLayout.LayoutParams(M, M))
        row.alpha = 0f; row.translationY = u(12).toFloat(); row.scaleX = .98f; row.scaleY = .98f
        row.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(EASE).start()
        cardViews.forEachIndexed { i, v ->   // каскад карточек
            v.alpha = 0f; v.translationY = u(16).toFloat()
            v.animate().alpha(1f).translationY(0f).setStartDelay(60L + i * 50L).setDuration(380).setInterpolator(EASE).start()
        }
        setDetail(items.getOrNull(sel)?.p)
    }

    private fun buildList(items: List<Item>): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = rr(0xCC1C1C1E.toInt(), 18); clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND }
        val cards = ArrayList<View>()
        items.forEachIndexed { i, item ->
            val card = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(u(16), u(11), u(14), u(11))
                background = bgd(if (i == sel && item.p != null) SELC else SELT)
                pressable()
                setOnClickListener { if (item.p != null && i != sel) updateSel(i, items) }
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(item.t, 14.5f, bold = true)); col.addView(tv(item.d, 11.5f, GRAY))
            card.addView(col, lpv(0, W, 1f))
            if (item.arrow) card.addView(tv("›", 24f, GRAY)) else card.addView(Sw(this, item.on, sc) { on ->
                item.on = on
                if (item.t == "Водяной знак") { markOn = on; applyMark() }
            })
            cards.add(card); box.addView(card)
            if (i < items.size - 1) box.addView(line(), lpv(M, 1))
        }
        cardViews = cards
        return box
    }

    private fun updateSel(i: Int, items: List<Item>) {
        cardViews.getOrNull(sel)?.let { fade(it.background as GradientDrawable, SELT) }
        sel = i
        fade(cardViews[i].background as GradientDrawable, SELC)
        setDetail(items[i].p)
    }

    // Правая панель: slide-in справа
    private fun setDetail(p: Panel?) {
        val host = rowHost ?: return
        if (host.childCount > 1) host.removeViewAt(1)
        if (p == null) return
        val d = buildDetail(p)
        host.addView(d, lpv(0, M, 1f).apply { marginStart = u(12) })
        d.alpha = 0f; d.translationX = u(40).toFloat()
        d.animate().alpha(1f).translationX(0f).setDuration(480).setInterpolator(EASE).start()
    }

    private fun buildDetail(p: Panel): View {
        val hostF = FrameLayout(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(u(18), u(14), u(18), u(14)) }
        col.addView(tv(p.title, 22f).apply { typeface = Typeface.DEFAULT_BOLD }); col.addView(tv(p.sub, 11.5f, GRAY).apply { setPadding(0, 0, 0, u(6)) })
        fun rowL() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = u(50) }
        p.rows.forEach { r ->
            when (r.k) {
                "tg" -> {
                    val row = rowL(); row.addView(tv(r.t, 15f), lpv(0, W, 1f))
                    row.addView(Sw(this, r.on, sc) { on -> r.on = on; if (r.id == "time") { markTime = on; applyMark() } })
                    col.addView(row); col.addView(line(), lpv(M, 1))
                }
                "sel" -> {
                    val opts = listOf("Слева", "По центру", "Справа")
                    val row = rowL(); row.addView(tv(r.t, 15f), lpv(0, W, 1f))
                    val btn = tv("", 14f).apply { background = rr(0x4D787880, 20); setPadding(u(14), u(7), u(14), u(7)); pressable() }
                    row.addView(btn); col.addView(row)
                    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; background = rr(0xF2262628.toInt(), 18, LINE); setPadding(u(18), u(4), u(18), u(4)) }
                    val views = opts.map { tv("", 15f).apply { setPadding(0, u(12), 0, u(12)) } }
                    fun upd() { views.forEachIndexed { i, v -> v.text = (if (opts[i] == markPos) "✓    " else "       ") + opts[i] }; btn.text = "$markPos ⌃⌄" }
                    fun hide() { box.animate().alpha(0f).scaleX(.9f).scaleY(.9f).setDuration(160).withEndAction { box.visibility = View.GONE }.start() }
                    views.forEachIndexed { i, v -> v.setOnClickListener { markPos = opts[i]; upd(); hide(); applyMark(); dropMark() }; box.addView(v) }
                    upd()
                    btn.setOnClickListener {
                        if (box.visibility == View.VISIBLE) { hide(); return@setOnClickListener }
                        val bl = IntArray(2); val hl = IntArray(2); btn.getLocationOnScreen(bl); hostF.getLocationOnScreen(hl)
                        (box.layoutParams as FrameLayout.LayoutParams).topMargin = bl[1] - hl[1] + btn.height + u(6)
                        box.pivotX = u(190).toFloat(); box.pivotY = 0f
                        box.alpha = 0f; box.scaleX = .9f; box.scaleY = .9f; box.visibility = View.VISIBLE
                        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(OvershootInterpolator(1.3f)).start()
                    }
                    hostF.tag = Pair(box, box)   // оверлей-список добавляется поверх карточки ниже
                    dropBox = box
                }
                "in" -> {
                    col.addView(tv(r.t, 15f).apply { setPadding(0, u(10), 0, u(4)) })
                    val et = EditText(this).apply {
                        setText(r.v); setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * sc); isSingleLine = true
                        background = rr(0x33787880, 12); setPadding(u(14), u(10), u(14), u(10)); imeOptions = EditorInfo.IME_ACTION_DONE
                        setOnTouchListener { v, e ->
                            if (e.action == MotionEvent.ACTION_DOWN) {
                                focusable(true); v.requestFocus()
                                v.postDelayed({ (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(v, 0) }, 150)
                            }
                            false
                        }
                        setOnEditorActionListener { v, _, _ ->
                            r.v = v.text.toString(); v.clearFocus()
                            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
                            focusable(false); true
                        }
                    }
                    if (r.id == "txt") etTxt = et else etAcc = et
                    col.addView(et, lpv(M, W))
                }
                else -> col.addView(tv(r.t, 15f, 0xFF4DA3FF.toInt(), true).apply {
                    gravity = Gravity.CENTER; background = rr(0xB33A3A3C.toInt(), 30); setPadding(0, u(13), 0, u(13)); pressable()
                    setOnClickListener {
                        markText = etTxt?.text?.toString().orEmpty().ifBlank { "WildWare" }
                        try { accent = Color.parseColor(etAcc?.text?.toString().orEmpty()) } catch (e: Exception) { }
                        etTxt?.clearFocus(); etAcc?.clearFocus(); focusable(false)
                        applyMark(); dropMark()
                    }
                }, lpv(M, W).apply { topMargin = u(12) })
            }
        }
        hostF.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xF2202022.toInt(), 0xF2121214.toInt())).apply { cornerRadius = u(24).toFloat(); setStroke(max(1, u(1) / 2), LINE) }
            clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND
            addView(col)
        }, FrameLayout.LayoutParams(M, M))
        dropBox?.let { hostF.addView(it, FrameLayout.LayoutParams(u(190), W, Gravity.TOP or Gravity.END).apply { marginEnd = u(16) }) }
        dropBox = null
        return hostF
    }
    private var dropBox: LinearLayout? = null
}
