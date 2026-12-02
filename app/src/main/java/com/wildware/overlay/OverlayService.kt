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
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.min

// ===== Цвета и константы =====
val BLUE = 0xFF0A84FF.toInt()
val GRAY = 0xFF8E8E93.toInt()
val LINE = 0x1AFFFFFF
const val M = ViewGroup.LayoutParams.MATCH_PARENT
const val W = ViewGroup.LayoutParams.WRAP_CONTENT

// ===== Модель данных (только визуальные состояния) =====
class Row(val k: String, val t: String, var on: Boolean = false, val id: String = "", var v: String = "")
class Panel(val title: String, val sub: String, val rows: List<Row>)
class Item(val t: String, val d: String, var on: Boolean = false, val arrow: Boolean = false, val p: Panel? = null)
class Nav(val id: String, val n: String, val c: Int, val i: String)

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
    Nav("home", "Home", 0xFF0A84FF.toInt(), "⌂"), Nav("combat", "Combat", 0xFFFF453A.toInt(), "◎"),
    Nav("visuals", "Visuals", 0xFFBF5AF2.toInt(), "◉"), Nav("auto", "Auto", 0xFF34C759.toInt(), "↻"),
    Nav("system", "System", 0xFF8E8E93.toInt(), "☰"), Nav("config", "Config", 0xFFFF9F0A.toInt(), "≋"),
    Nav("hud", "HUD", 0xFF5E5CE6.toInt(), "✎"))
val DATA = mapOf(
    "home" to listOf(Item("Добро пожаловать", "Версия 0.88 · статус: активно"), Item("Обновления", "Список изменений", arrow = true)),
    "combat" to listOf(Item("Аим", "Предикт и наведение навыков", true, p = AIM), Item("Автододж", "Прогноз снарядов и безопасные пути"),
        Item("Nexus · настройка", "Профили адаптивного уклонения", arrow = true, p = NEXUS), Item("Килл-аура", "Команда атаки прямо в игровую очередь")),
    "visuals" to listOf(Item("ESP", "Рамки и подписи игроков", true), Item("Линии", "Линии к целям"), Item("Радар", "Мини-карта поверх боя")),
    "auto" to listOf(Item("Автосбор", "Подбор бонусов"), Item("Автосупер", "Активация по условию")),
    "system" to listOf(Item("Частота кадров", "Лимит FPS", true), Item("Режим экономии", "Снижает нагрузку")),
    "config" to listOf(Item("Сохранить конфиг", "Локальный профиль", arrow = true), Item("Загрузить конфиг", "Из списка профилей", arrow = true)),
    "hud" to listOf(Item("FPS и координаты", "Информация поверх боя"), Item("Водяной знак", "Метка открытия меню поверх игры", true, p = WMP)))

// ===== Тоггл: серый → зелёный, кружок с spring-анимацией =====
class Sw(c: Context, var on: Boolean, val onChange: (Boolean) -> Unit = {}) : View(c) {
    private var p = if (on) 1f else 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    init {
        setOnClickListener {
            on = !on
            ValueAnimator.ofFloat(p, if (on) 1f else 0f).apply {
                duration = 350; interpolator = OvershootInterpolator(1.6f)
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

// Эффект нажатия: scale(0.97) на 100мс
fun View.pressable() {
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(.97f).scaleY(.97f).setDuration(100).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(150).start()
        }
        false
    }
}

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private val h = Handler(Looper.getMainLooper())
    private var trigger: View? = null
    private var panel: FrameLayout? = null
    private var panelLp: WindowManager.LayoutParams? = null
    private var mark: LinearLayout? = null
    private var markLp: WindowManager.LayoutParams? = null
    private lateinit var nameTv: TextView
    private lateinit var dotTv: TextView
    private lateinit var timeTv: TextView
    private lateinit var logoMark: TextView
    private var cur = "combat"
    private var sel = -1
    private var markText = "WildWare"
    private var markPos = "Справа"
    private var markTime = true
    private var accent = BLUE
    private var etTxt: EditText? = null
    private var etAcc: EditText? = null

    // ---------- helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun lpv(w: Int, h: Int, wt: Float = 0f) = LinearLayout.LayoutParams(w, h, wt)
    private fun tv(t: String, sp: Float, c: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = sp; setTextColor(c); if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun rr(f: Int, r: Int, s: Int = 0) = GradientDrawable().apply {
        setColor(f); cornerRadius = dp(r).toFloat(); if (s != 0) setStroke(dp(1), s)
    }
    private fun line() = View(this).apply { setBackgroundColor(LINE) }
    private fun owLp(w: Int, hh: Int, extra: Int = 0) = WindowManager.LayoutParams(
        w, hh, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or extra, PixelFormat.TRANSLUCENT)
    private fun logo(size: Int, r: Int = 12) = TextView(this).apply {
        text = "W"; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        textSize = size * 0.42f; background = rr(BLUE, r); layoutParams = lpv(dp(size), dp(size))
    }

    // ---------- жизненный цикл ----------
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (trigger == null) {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            startFg(); buildMark(); buildTrigger()
        }
        return START_STICKY
    }
    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        listOf(trigger, panel, mark).forEach { v -> try { if (v != null) wm.removeView(v) } catch (e: Exception) { } }
        super.onDestroy()
    }
    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ww", "WildWare", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "ww").setContentTitle("WildWare").setContentText("Оверлей запущен")
            .setSmallIcon(android.R.drawable.ic_menu_view).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
    }

    // ---------- Кнопка-триггер (перетаскиваемая) ----------
    private fun buildTrigger() {
        val dm = resources.displayMetrics
        val t = FrameLayout(this).apply { background = rr(0x990A0A0A.toInt(), 25, LINE) }
        t.addView(logo(36, 10), FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
        val tl = owLp(dp(50), dp(50)).apply { gravity = Gravity.TOP or Gravity.START; x = dm.widthPixels - dp(64); y = dp(24) }
        t.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var drag = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = tl.x; oy = tl.y; drag = false }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - sx; val dy = e.rawY - sy
                        if (abs(dx) > dp(8) || abs(dy) > dp(8)) drag = true
                        if (drag) { tl.x = ox + dx.toInt(); tl.y = oy + dy.toInt(); wm.updateViewLayout(t, tl) }
                    }
                    MotionEvent.ACTION_UP -> if (!drag) { if (panel == null) openPanel() else closePanel() }
                }
                return true
            }
        })
        trigger = t; wm.addView(t, tl)
    }

    // ---------- Водяной знак (плашка Dynamic Island) ----------
    private fun buildMark() {
        val m = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = rr(0xB8141418.toInt(), 30, 0x24FFFFFF)
            setPadding(dp(6), dp(6), dp(18), dp(6))
        }
        logoMark = logo(30, 8); nameTv = tv(markText, 15f, bold = true)
        dotTv = tv("•", 15f, GRAY); timeTv = tv("", 15f, bold = true)
        m.addView(logoMark); m.addView(nameTv, lpv(W, W).apply { marginStart = dp(10) })
        m.addView(dotTv, lpv(W, W).apply { marginStart = dp(8); marginEnd = dp(8) }); m.addView(timeTv)
        markLp = owLp(W, W, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply { y = dp(18) }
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
            "Слева" -> { l.gravity = Gravity.TOP or Gravity.START; l.x = dp(12) }
            "По центру" -> { l.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; l.x = 0 }
            else -> { l.gravity = Gravity.TOP or Gravity.END; l.x = dp(76) }
        }
        nameTv.text = markText
        dotTv.visibility = if (markTime) View.VISIBLE else View.GONE
        timeTv.visibility = dotTv.visibility
        (logoMark.background as GradientDrawable).setColor(accent)
        if (m.isAttachedToWindow) wm.updateViewLayout(m, l)
    }
    // Появление: slide-down с bounce
    private fun dropMark() {
        val m = mark ?: return
        m.translationY = -dp(90).toFloat()
        m.animate().translationY(0f).setDuration(700).setInterpolator(OvershootInterpolator(1.4f)).start()
    }

    // ---------- Открытие / закрытие панели ----------
    private fun openPanel() {
        val dm = resources.displayMetrics
        val land = dm.widthPixels > dm.heightPixels
        val w = if (land) min(dm.widthPixels - dp(24), dp(880)) else dm.widthPixels - dp(16)
        val hh = if (land) dm.heightPixels - dp(84) else min(dm.heightPixels - dp(100), dp(640))
        val lp = owLp(w, hh).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(8) }
        if (Build.VERSION.SDK_INT >= 31) { lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND; lp.blurBehindRadius = 40 }
        val p = FrameLayout(this).apply {
            background = rr(0xD90A0A0A.toInt(), 20, LINE); clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND
            pivotX = w.toFloat(); pivotY = 0f; alpha = 0f; scaleX = .3f; scaleY = .3f
        }
        panel = p; panelLp = lp
        p.addView(buildPanel()); wm.addView(p, lp)
        p.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(PathInterpolator(.32f, .72f, 0f, 1f)).start()
    }
    private fun closePanel() {
        val p = panel ?: return
        panel = null
        p.animate().alpha(0f).scaleX(.3f).scaleY(.3f).setDuration(250).withEndAction {
            try { wm.removeView(p) } catch (e: Exception) { }
        }.start()
    }
    private fun refresh() {
        val p = panel ?: return
        p.removeAllViews(); p.addView(buildPanel())
        p.getChildAt(0).apply { alpha = 0f; scaleX = .98f; scaleY = .98f; animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(250).start() }
    }
    // Клавиатура: временно делаем окно фокусируемым
    private fun focusable(on: Boolean) {
        val l = panelLp ?: return; val p = panel ?: return
        l.flags = if (on) l.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() else l.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        try { wm.updateViewLayout(p, l) } catch (e: Exception) { }
    }

    // ---------- Сборка панели ----------
    private fun buildPanel(): View {
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val root = LinearLayout(this).apply {
            orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        root.addView(buildSide(land), if (land) lpv(dp(200), M) else lpv(M, W))
        root.addView(buildContent(land), if (land) lpv(0, M, 1f) else lpv(M, 0, 1f))
        return root
    }

    private fun buildSide(land: Boolean): View {
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)); background = rr(0x80000000.toInt(), 16, LINE) }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), 0, 0, dp(8)) }
        head.addView(logo(if (land) 46 else 38))
        val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tr = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        tr.addView(tv("WildWare", 17f, bold = true))
        tr.addView(tv("premium", 10f, BLUE, true).apply { background = rr(0x330A84FF, 20); setPadding(dp(7), dp(1), dp(7), dp(1)) }, lpv(W, W).apply { marginStart = dp(6) })
        txt.addView(tr); txt.addView(tv("Native C++ · 0.88", 12f, GRAY))
        head.addView(txt, lpv(W, W).apply { marginStart = dp(10) })
        s.addView(head)
        if (land) {
            s.addView(tv("🔍︎  Поиск", 14f, GRAY).apply { background = rr(0x3D787880, 22); setPadding(dp(14), dp(10), dp(14), dp(10)) }, lpv(M, W).apply { bottomMargin = dp(8) })
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            NAV.forEach { col.addView(navItem(it, true), lpv(M, W).apply { bottomMargin = dp(3) }) }
            s.addView(ScrollView(this).apply { addView(col) }, lpv(M, 0, 1f))
            s.addView(tv(".wild~.ware.premium", 11f, 0xFF636366.toInt()))
        } else {
            val row = LinearLayout(this)
            NAV.forEach { row.addView(navItem(it, false), lpv(W, W).apply { marginEnd = dp(4) }) }
            s.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })
        }
        return s
    }

    private fun navItem(n: Nav, land: Boolean): View {
        val r = LinearLayout(this).apply {
            orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (land) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(6), dp(if (land) 8 else 10), dp(6))
            if (n.id == cur) background = rr(BLUE, 14)
            pressable(); setOnClickListener { cur = n.id; sel = -1; refresh() }
        }
        r.addView(tv(n.i, 16f).apply { gravity = Gravity.CENTER; background = rr(n.c, 9) }, lpv(dp(34), dp(34)))
        r.addView(tv(n.n, if (land) 15f else 11f), lpv(W, W).apply { if (land) marginStart = dp(12) else topMargin = dp(2) })
        return r
    }

    private fun buildContent(land: Boolean): View {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(6), dp(2), dp(2)) }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(tv(NAV.first { it.id == cur }.n, 26f, bold = true), lpv(0, W, 1f))
        top.addView(tv("✕", 15f, GRAY).apply { gravity = Gravity.CENTER; background = rr(0x4D787880, 20); pressable(); setOnClickListener { closePanel() } }, lpv(dp(40), dp(40)))
        c.addView(top, lpv(M, W).apply { bottomMargin = dp(8) })
        val items = DATA[cur]!!
        val sp = items.getOrNull(sel)?.p
        val body = LinearLayout(this).apply { orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        if (land || sp == null) {
            body.addView(ScrollView(this).apply { addView(buildList(items)) }, if (land) lpv(dp(290), M) else lpv(M, 0, 1f))
        }
        if (sp != null) {
            val d = buildDetail(sp, land)
            d.translationX = dp(40).toFloat(); d.alpha = 0f
            d.animate().translationX(0f).alpha(1f).setDuration(450).setInterpolator(PathInterpolator(.32f, .72f, 0f, 1f)).start()
            body.addView(d, if (land) lpv(0, M, 1f).apply { marginStart = dp(12) } else lpv(M, 0, 1f))
        }
        c.addView(body, lpv(M, 0, 1f))
        return c
    }

    // Список карточек
    private fun buildList(items: List<Item>): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = rr(0xCC1C1C1E.toInt(), 16); clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND }
        items.forEachIndexed { i, it ->
            val card = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(12), dp(14), dp(12))
                if (i == sel) setBackgroundColor(0x47787880); pressable()
                setOnClickListener { if (it.p != null) { sel = i; refresh() } }
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(it.t, 14f, bold = true)); col.addView(tv(it.d, 12f, GRAY))
            card.addView(col, lpv(0, W, 1f))
            if (it.arrow) card.addView(tv("›", 24f, GRAY)) else card.addView(Sw(this, it.on) { on ->
                it.on = on
                if (it.t == "Водяной знак") mark?.visibility = if (on) View.VISIBLE else View.GONE
            })
            box.addView(card); if (i < items.size - 1) box.addView(line(), lpv(M, 1))
        }
        return box
    }

    // Правая панель с деталями
    private fun buildDetail(p: Panel, land: Boolean): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(14), dp(18), dp(14)) }
        if (!land) col.addView(tv("‹ Назад", 15f, BLUE).apply { setPadding(0, 0, 0, dp(8)); setOnClickListener { sel = -1; refresh() } })
        col.addView(tv(p.title, 22f, bold = true)); col.addView(tv(p.sub, 12f, GRAY).apply { setPadding(0, 0, 0, dp(6)) })
        fun rowL() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(54) }
        p.rows.forEach { r ->
            when (r.k) {
                "tg" -> {
                    val row = rowL(); row.addView(tv(r.t, 15f), lpv(0, W, 1f))
                    row.addView(Sw(this, r.on) { on -> r.on = on; if (r.id == "time") { markTime = on; applyMark() } })
                    col.addView(row); col.addView(line(), lpv(M, 1))
                }
                "sel" -> {
                    val opts = listOf("Слева", "По центру", "Справа")
                    val row = rowL(); row.addView(tv(r.t, 15f), lpv(0, W, 1f))
                    val btn = tv("", 14f).apply { background = rr(0x4D787880, 20); setPadding(dp(14), dp(8), dp(14), dp(8)); pressable() }
                    row.addView(btn); col.addView(row)
                    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; background = rr(0xF2242426.toInt(), 18, LINE); setPadding(dp(18), dp(4), dp(18), dp(4)) }
                    val views = opts.map { tv("", 15f).apply { setPadding(0, dp(12), 0, dp(12)) } }
                    fun upd() { views.forEachIndexed { i, v -> v.text = (if (opts[i] == markPos) "✓   " else "      ") + opts[i] }; btn.text = "$markPos ⌃⌄" }
                    views.forEachIndexed { i, v -> v.setOnClickListener { markPos = opts[i]; upd(); box.visibility = View.GONE; applyMark(); dropMark() }; box.addView(v) }
                    upd()
                    btn.setOnClickListener { box.visibility = if (box.visibility == View.GONE) View.VISIBLE else View.GONE; if (box.visibility == View.VISIBLE) box.alpha = 0f.also { box.animate().alpha(1f).setDuration(200).start() } }
                    col.addView(box, lpv(M, W).apply { bottomMargin = dp(6) })
                }
                "in" -> {
                    col.addView(tv(r.t, 15f).apply { setPadding(0, dp(10), 0, dp(4)) })
                    val et = EditText(this).apply {
                        setText(r.v); setTextColor(Color.WHITE); textSize = 15f; isSingleLine = true
                        background = rr(0x33787880, 12); setPadding(dp(14), dp(10), dp(14), dp(10)); imeOptions = EditorInfo.IME_ACTION_DONE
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
                    gravity = Gravity.CENTER; background = rr(0xB33A3A3C.toInt(), 30); setPadding(0, dp(14), 0, dp(14)); pressable()
                    setOnClickListener {
                        markText = etTxt?.text?.toString().orEmpty().ifBlank { "WildWare" }
                        try { accent = Color.parseColor(etAcc?.text?.toString().orEmpty()) } catch (e: Exception) { }
                        etTxt?.clearFocus(); etAcc?.clearFocus(); focusable(false)
                        applyMark(); dropMark()
                    }
                }, lpv(M, W).apply { topMargin = dp(12) })
            }
        }
        return ScrollView(this).apply { background = rr(0xE6202022.toInt(), 20, LINE); addView(col) }
    }
}
