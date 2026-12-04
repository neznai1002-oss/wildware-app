package com.wildware.overlay

import android.animation.ObjectAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class OverlayService : Service() {

    private enum class St { CLOSED, OPENING, OPEN, CLOSING }

    private lateinit var wm: WindowManager
    private lateinit var imm: InputMethodManager
    private val h = Handler(Looper.getMainLooper())
    private val added = HashSet<View>()   // окна, реально добавленные в WindowManager

    // ---------- плашка (водяной знак) ----------
    private var markRoot: FrameLayout? = null
    private var markPill: LinearLayout? = null
    private var markLp: WindowManager.LayoutParams? = null
    private var markLogo: LogoView? = null
    private var mName: TextView? = null
    private var mDot1: TextView? = null
    private var mText: TextView? = null
    private var mDot2: TextView? = null
    private var mTime: TextView? = null
    private var markDrop: Spring? = null

    // ---------- панель ----------
    private var st = St.CLOSED
    private var panel: PanelRoot? = null
    private var panelLp: WindowManager.LayoutParams? = null
    private var scaleSpring: Spring? = null
    private var closeToken = 0
    private var sc = 1f
    private var unit = 1f            // px на одну дизайн-единицу
    private var holder: FrameLayout? = null
    private var detailHost: FrameLayout? = null
    private var titleTv: TextView? = null
    private val navViews = ArrayList<View>()
    private val navTint = HashMap<String, Tint>()
    private val navLabel = HashMap<String, TextView>()
    private val cardViews = ArrayList<View>()
    private val cardTints = ArrayList<Tint>()
    private var editing: EditText? = null
    private val fields = HashMap<String, EditText>()
    private val etTxt: EditText? get() = fields["txt"]
    private val etAcc: EditText? get() = fields["acc"]
    private val liveViews = HashMap<String, TextView>()
    private var closeDrop: (() -> Unit)? = null
    private var imeRunnable: Runnable? = null

    // ---------- состояние UI ----------
    private var cur = "home"
    private var sel = -1
    private val selBy = HashMap<String, Int>()
    private var markText = ""
    private var markPos = "По центру"
    private var markTime = true
    private var markOn = true
    private var accent = BLUE
    private var lastW = 0
    private var lastH = 0
    private var lastToggle = 0L

    private val tfReg: Typeface by lazy { Typeface.create("sans-serif", Typeface.NORMAL) }
    private val tfSemi: Typeface by lazy {
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 600, false) else Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val tfBold: Typeface by lazy {
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 700, false) else Typeface.DEFAULT_BOLD
    }

    private val clock = object : Runnable {
        override fun run() {
            updateTime()
            val now = System.currentTimeMillis()
            h.postDelayed(this, 60_000L - now % 60_000L + 50L)   // ровно на смене минуты
        }
    }

    // ===================== helpers =====================
    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).roundToInt()
    private fun u(v: Int): Int = max(1, (v * unit).roundToInt())
    private fun u(v: Float): Int = max(1, (v * unit).roundToInt())
    private fun uf(v: Float): Float = v * unit
    private val hair get() = max(1, (density * 0.6f).roundToInt())
    private fun lpv(w: Int, hh: Int, wt: Float = 0f) = LinearLayout.LayoutParams(w, hh, wt)
    private fun flp(w: Int, hh: Int, g: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, hh, g)

    private fun tv(t: String, size: Float, color: Int = Color.WHITE, tf: Typeface = tfReg, px: Float = unit) = TextView(this).apply {
        text = t; setTextColor(color); typeface = tf; includeFontPadding = false
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size * px)
    }

    private fun rr(fill: Int, r: Float, stroke: Int = 0) = GradientDrawable().apply {
        setColor(fill); cornerRadius = uf(r); if (stroke != 0) setStroke(hair, stroke)
    }

    private fun line() = View(this).apply { setBackgroundColor(LINE) }

    private fun owLp(w: Int, hh: Int, extra: Int = 0) = WindowManager.LayoutParams(
        w, hh, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or extra,
        PixelFormat.TRANSLUCENT
    ).apply {
        if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        windowAnimations = 0
    }

    private fun addWindow(v: View, lp: WindowManager.LayoutParams) {
        try { wm.addView(v, lp); added.add(v) } catch (e: Exception) { }
    }

    private fun updateWindow(v: View, lp: WindowManager.LayoutParams) {
        if (v in added) try { wm.updateViewLayout(v, lp) } catch (e: Exception) { }
    }

    private fun removeWindow(v: View) {
        if (added.remove(v)) try { wm.removeViewImmediate(v) } catch (e: Exception) { }
    }

    @Suppress("DEPRECATION")
    private fun screen(): Point {
        val p = Point()
        val d = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        if (d != null) d.getRealSize(p) else { p.x = resources.displayMetrics.widthPixels; p.y = resources.displayMetrics.heightPixels }
        return p
    }

    // ===================== жизненный цикл =====================
    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val s = screen(); lastW = s.x; lastH = s.y
        Bridge.listener = { onBridge() }
        Bridge.startServer()
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        startFg()
        if (markRoot == null) buildMark()
        return START_STICKY
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        val s = screen()
        if (s.x == lastW && s.y == lastH) return      // клавиатура, тема и т.п.: ничего не пересобираем
        lastW = s.x; lastH = s.y
        markLp?.let { l -> markRoot?.let { updateWindow(it, l) } }
        val p = panel ?: return
        val wasClosing = st == St.CLOSING
        stopEdit()
        scaleSpring?.cancel(); p.animate().cancel()
        dropPanelRefs()
        removeWindow(p)
        if (!wasClosing) openPanel(false)            // пересобираем под новый размер, состояние сохраняется
    }

    override fun onDestroy() {
        Bridge.listener = null
        Bridge.shutdown()
        h.removeCallbacksAndMessages(null)
        stopEdit()
        scaleSpring?.cancel(); markDrop?.cancel()
        panel?.let { it.animate().cancel(); removeWindow(it) }
        dropPanelRefs()
        markPill?.animate()?.cancel()
        markRoot?.let { removeWindow(it) }
        markRoot = null; markPill = null
        added.toList().forEach { removeWindow(it) }
        super.onDestroy()
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ww", "WildWare", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "ww").setContentTitle("WildWare").setContentText("Оверлей запущен")
            .setSmallIcon(android.R.drawable.ic_menu_view).setContentIntent(pi).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
    }

    // ===================== Плашка сверху: водяной знак + кнопка открытия меню =====================
    private fun buildMark() {
        val d = density
        val pad = dp(10)                                   // место под тень и «падение»
        val root = FrameLayout(this).apply { setPadding(pad, pad, pad, pad); clipToPadding = false; clipChildren = false }
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor(MARK_BG); cornerRadius = dp(21).toFloat(); setStroke(hair, 0x29FFFFFF) }
            elevation = dp(6).toFloat(); outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        val logo = LogoView(this, accent)
        val name = tv("WildWare", 15f, Color.WHITE, tfBold, d)
        val dot1 = tv("•", 12f, GRAY, tfReg, d)
        val txt = tv("", 15f, GRAY_LIGHT, tfReg, d)
        val dot2 = tv("•", 12f, GRAY, tfReg, d)
        val time = tv("", 15f, Color.WHITE, tfBold, d)
        pill.addView(logo, lpv(dp(30), dp(30)))
        pill.addView(name, lpv(W, W).apply { marginStart = dp(10) })
        pill.addView(dot1, lpv(W, W).apply { marginStart = dp(9); marginEnd = dp(9) })
        pill.addView(txt)
        pill.addView(dot2, lpv(W, W).apply { marginStart = dp(9); marginEnd = dp(9) })
        pill.addView(time)
        root.addView(pill, flp(W, W))
        pill.pressable(.94f)
        pill.setOnClickListener {
            // во время записи/повтора тап по плашке = Стоп
            if (st == St.CLOSED && (Bridge.state == "rec" || Bridge.state == "play")) Bridge.send("stop") else togglePanel()
        }

        markRoot = root; markPill = pill; markLogo = logo
        mName = name; mDot1 = dot1; mText = txt; mDot2 = dot2; mTime = time
        markLp = owLp(W, W).apply { y = dp(4) }
        updateTime()
        applyMark()
        markLp?.let { addWindow(root, it) }
        markDrop = Spring(380f, 0.62f, 0f) { v -> pill.translationY = v }
        dropMark()
        h.removeCallbacks(clock); h.post(clock)
    }

    private fun updateTime() {
        val c = Calendar.getInstance()
        val s = String.format("%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        mTime?.let { if (it.text.toString() != s) it.text = s }
    }

    private fun applyMark() {
        val root = markRoot ?: return; val l = markLp ?: return; val pill = markPill ?: return
        when (markPos) {
            "Слева" -> { l.gravity = Gravity.TOP or Gravity.START; l.x = dp(4) }
            "По центру" -> { l.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; l.x = 0 }
            else -> { l.gravity = Gravity.TOP or Gravity.END; l.x = dp(4) }
        }
        val live = when (Bridge.state) { "rec" -> "● REC · тап = стоп"; "play" -> "▶ Повтор · тап = стоп"; else -> null }
        val custom = markText.trim()
        val showText = live != null || custom.isNotEmpty() || !markTime
        mText?.text = live ?: if (custom.isNotEmpty()) custom else "NoomiClone"
        mText?.setTextColor(if (live != null) REC_RED else GRAY_LIGHT)
        val shown = markOn || live != null
        fun vis(v: View?, b: Boolean) { v?.visibility = if (shown && b) View.VISIBLE else View.GONE }
        vis(mName, true)
        vis(mDot1, showText || markTime)
        vis(mText, showText)
        vis(mDot2, showText && markTime)
        vis(mTime, markTime)
        pill.setPadding(dp(5), dp(5), if (shown) dp(16) else dp(5), dp(5))
        markLogo?.accent = accent
        updateWindow(root, l)
    }

    private fun dropMark() {   // падение сверху с пружинным отскоком
        val pill = markPill ?: return
        pill.animate().cancel()
        pill.alpha = 0f
        pill.animate().alpha(1f).setDuration(220).setInterpolator(EASE_OUT).start()
        markDrop?.snapTo(-dp(18).toFloat())
        markDrop?.animateTo(0f)
    }

    // ===================== Открытие / закрытие меню =====================
    private fun togglePanel() {
        val now = SystemClock.uptimeMillis()
        if (now - lastToggle < 160) return          // защита от двойных тапов
        lastToggle = now
        when (st) {
            St.CLOSED -> openPanel(true)
            St.OPENING, St.OPEN -> closePanel()
            St.CLOSING -> reopen()
        }
    }

    private fun openPanel(fromMark: Boolean) {
        if (panel != null) return
        val d = density
        val s = screen()
        val margin = 12 * d
        sc = min((s.x - 2 * margin) / (DW * d), (s.y - 2 * margin) / (DH * d)).coerceIn(0.5f, 1.45f)
        unit = d * sc
        val w = (DW * unit).roundToInt(); val hh = (DH * unit).roundToInt()
        val lp = owLp(w, hh, WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
        }
        val p = PanelRoot(this).apply {
            background = rr(PANEL_BG, 32f, STROKE); clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND
            isFocusableInTouchMode = true; descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            onBack = { if (editing != null) stopEdit() else closePanel() }
            onOutside = { stopEdit() }
            onDown = { e -> if (editing != null && !hitsField(e)) stopEdit() }
            onFocus = { has -> if (has) editing?.let { showIme(it) } }
        }
        sel = selFor(cur)
        p.addView(buildPanel(), flp(M, M))
        p.addView(View(this).apply { background = rr(HANDLE, 2f) }, flp(u(33), u(4), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = u(10) })
        panel = p; panelLp = lp; st = St.OPENING
        renderContent(false)
        p.alpha = 0f
        addWindow(p, lp)
        p.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                p.viewTreeObserver.removeOnPreDrawListener(this)
                startOpenAnim(p, fromMark)      // старт только после layout: нет рывка первого кадра
                return true
            }
        })
    }

    private fun pivotToMark(p: View) {
        val pill = markPill
        if (pill != null && pill.isAttachedToWindow && pill.width > 0) {
            val pl = IntArray(2); val ml = IntArray(2)
            p.getLocationOnScreen(pl); pill.getLocationOnScreen(ml)
            p.pivotX = ml[0] + pill.width / 2f - pl[0]
            p.pivotY = ml[1] + pill.height / 2f - pl[1]
        } else { p.pivotX = p.width / 2f; p.pivotY = 0f }
    }

    private fun startOpenAnim(p: PanelRoot, fromMark: Boolean) {
        if (panel !== p) return
        if (fromMark) { pivotToMark(p); p.scaleX = .22f; p.scaleY = .22f }
        else { p.pivotX = p.width / 2f; p.pivotY = p.height / 2f; p.scaleX = .96f; p.scaleY = .96f }
        p.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        p.animate().alpha(1f).setDuration(if (fromMark) 180 else 160).setInterpolator(EASE_OUT).start()
        scaleSpring?.cancel()
        scaleSpring = Spring(300f, 0.9f, p.scaleX) { v -> p.scaleX = v; p.scaleY = v }.also { s ->
            s.onEnd = { if (panel === p && st == St.OPENING) { st = St.OPEN; p.setLayerType(View.LAYER_TYPE_NONE, null) } }
            s.animateTo(1f)
        }
        if (fromMark) {
            navViews.forEachIndexed { i, v ->
                v.alpha = 0f; v.translationX = -uf(14f)
                v.animate().alpha(1f).translationX(0f).setStartDelay(90L + i * 28L).setDuration(340).setInterpolator(EASE).start()
            }
            cascadeCards(130L)
            detailHost?.getChildAt(0)?.let { dv ->
                dv.alpha = 0f; dv.translationX = uf(30f)
                dv.animate().alpha(1f).translationX(0f).setStartDelay(170).setDuration(420).setInterpolator(EASE).start()
            }
        }
    }

    private fun closePanel() {
        val p = panel ?: return
        if (st == St.CLOSING) return
        stopEdit(); hideDropIfOpen()
        st = St.CLOSING
        val token = ++closeToken
        scaleSpring?.cancel()
        pivotToMark(p)
        p.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        p.animate().cancel()
        p.animate().alpha(0f).scaleX(.22f).scaleY(.22f).setDuration(230).setInterpolator(EASE_IN)
            .withEndAction { if (token == closeToken && panel === p) finishClose(p) }.start()
    }

    private fun reopen() {   // тап по плашке во время закрытия: разворачиваем анимацию назад
        val p = panel ?: return
        closeToken++
        p.animate().cancel()
        st = St.OPENING
        p.animate().alpha(1f).setDuration(150).setInterpolator(EASE_OUT).start()
        scaleSpring?.cancel()
        scaleSpring = Spring(300f, 0.9f, p.scaleX) { v -> p.scaleX = v; p.scaleY = v }.also { s ->
            s.onEnd = { if (panel === p && st == St.OPENING) { st = St.OPEN; p.setLayerType(View.LAYER_TYPE_NONE, null) } }
            s.animateTo(1f)
        }
    }

    private fun finishClose(p: PanelRoot) {
        // Фикс мигания: окно уже прозрачное, гасим содержимое и убираем окно в следующем кадре.
        // Главная причина мигания была в FLAG_BLUR_BEHIND: размытие всего экрана пропадало рывком.
        p.visibility = View.INVISIBLE
        p.setLayerType(View.LAYER_TYPE_NONE, null)
        dropPanelRefs()
        p.post { removeWindow(p) }
    }

    private fun dropPanelRefs() {
        imeRunnable?.let { h.removeCallbacks(it) }
        navTint.values.forEach { it.cancel() }; cardTints.forEach { it.cancel() }
        navTint.clear(); navLabel.clear(); navViews.clear(); cardViews.clear(); cardTints.clear()
        holder = null; detailHost = null; titleTv = null
        fields.clear(); liveViews.clear(); editing = null; closeDrop = null; imeRunnable = null
        panel = null; panelLp = null; scaleSpring = null
        st = St.CLOSED
    }

    // ===================== Клавиатура и фокус =====================
    private fun setFocusable(on: Boolean) {
        val l = panelLp ?: return; val p = panel ?: return
        val nf = if (on) l.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        else l.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (nf == l.flags) return
        l.flags = nf
        updateWindow(p, l)
    }

    private fun hitsField(e: MotionEvent): Boolean {
        val loc = IntArray(2)
        for (f in fields.values) {
            if (!f.isShown) continue
            f.getLocationOnScreen(loc)
            if (e.rawX >= loc[0] && e.rawX <= loc[0] + f.width && e.rawY >= loc[1] && e.rawY <= loc[1] + f.height) return true
        }
        return false
    }

    private fun startEdit(et: EditText) {
        hideDropIfOpen()
        editing = et
        setFocusable(true)
        et.requestFocus()
        val p = panel
        if (p != null && p.hasWindowFocus()) showIme(et)
        // запасной вариант: если onWindowFocusChanged не пришёл (некоторые прошивки)
        imeRunnable?.let { h.removeCallbacks(it) }
        val r = Runnable { if (editing === et) showIme(et) }
        imeRunnable = r
        h.postDelayed(r, 260)
    }

    private fun showIme(et: EditText) {
        if (editing !== et) return
        if (!et.isFocused) et.requestFocus()
        imm.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun stopEdit() {
        imeRunnable?.let { h.removeCallbacks(it) }
        imeRunnable = null
        val et = editing
        editing = null
        if (et != null) {
            imm.hideSoftInputFromWindow(et.windowToken, 0)
            et.clearFocus()
            panel?.requestFocus()
        }
        setFocusable(false)
    }

    private fun hideDropIfOpen() { closeDrop?.invoke() }

    // ===================== Каркас панели =====================
    private fun buildPanel(): View {
        navTint.clear(); navLabel.clear(); navViews.clear()
        val main = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(u(8), u(8), u(8), u(8)) }
        main.addView(buildSide(), lpv(u(206), M))
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(u(20), 0, u(7), u(6)) }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val t = tv(NAV.first { it.id == cur }.n, 25f, Color.WHITE, tfBold).apply { letterSpacing = -0.01f }
        titleTv = t
        top.addView(t, lpv(0, W, 1f))
        val x = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF2C2C2E.toInt()) }
        }
        x.addView(Ic(this, 11, 0xFFA1A1A6.toInt(), 2.4f), flp(u(12), u(12), Gravity.CENTER))
        x.pressable(.9f)
        x.setOnClickListener { closePanel() }
        top.addView(x, lpv(u(29), u(29)))
        right.addView(top, lpv(M, u(56)))
        val hl = FrameLayout(this); holder = hl
        right.addView(hl, lpv(M, 0, 1f))
        main.addView(right, lpv(0, M, 1f))
        return main
    }

    private fun buildSide(): View {
        val s = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(u(10), u(13), u(10), u(10)); background = rr(SIDE_BG, 24f, STROKE_SOFT)
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(LogoView(this, BLUE), lpv(u(34), u(34)).apply { marginStart = u(4) })
        val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tr.addView(tv("WildWare", 14f, Color.WHITE, tfSemi))
        tr.addView(tv("premium", 8f, BLUE, tfSemi).apply { background = rr(0x330A84FF, 10f); setPadding(u(6), u(2), u(6), u(2)) },
            lpv(W, W).apply { marginStart = u(6) })
        txt.addView(tr)
        txt.addView(tv("NoomiClone · мод-меню", 9.5f, GRAY), lpv(W, W).apply { topMargin = u(3) })
        head.addView(txt, lpv(W, W).apply { marginStart = u(10) })
        s.addView(head, lpv(M, W).apply { bottomMargin = u(13) })

        val search = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rr(FIELD_BG, 16f); setPadding(u(11), 0, u(11), 0)
        }
        search.addView(Ic(this, 7, GRAY, 2.2f), lpv(u(13), u(13)))
        search.addView(tv("Поиск", 12f, GRAY), lpv(W, W).apply { marginStart = u(7) })
        s.addView(search, lpv(M, u(32)).apply { bottomMargin = u(12) })

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        NAV.forEach { n -> val v = navItem(n); navViews.add(v); col.addView(v, lpv(M, u(35)).apply { bottomMargin = u(3.5f) }) }
        s.addView(col, lpv(M, 0, 1f))
        s.addView(tv("noomi.mod", 8.5f, GRAY_DIM), lpv(W, W).apply { marginStart = u(4) })
        return s
    }

    private fun navItem(n: Nav): View {
        val bg = GradientDrawable().apply { cornerRadius = uf(11f) }
        navTint[n.id] = Tint(bg, if (n.id == cur) BLUE else NAV_OFF)
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = bg; setPadding(u(6), 0, u(6), 0)
        }
        val light = lerpColor(n.c, Color.WHITE, .28f)
        val ic = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(light, n.c)).apply { cornerRadius = uf(7f) }
        }
        ic.addView(Ic(this, n.k, Color.WHITE, 2f), flp(u(15), u(15), Gravity.CENTER))
        r.addView(ic, lpv(u(25), u(25)))
        val label = tv(n.n, 12.5f, Color.WHITE, if (n.id == cur) tfSemi else tfReg)
        navLabel[n.id] = label
        r.addView(label, lpv(W, W).apply { marginStart = u(9) })
        r.pressable(.97f)
        r.setOnClickListener { selectNav(n) }
        return r
    }

    private fun selFor(id: String): Int = selBy[id] ?: DATA[id]!!.indexOfFirst { it.p != null }

    private fun selectNav(n: Nav) {
        if (n.id == cur || st == St.CLOSING || panel == null) return
        navTint[cur]?.to(NAV_OFF); navTint[n.id]?.to(BLUE)
        navLabel[cur]?.typeface = tfReg; navLabel[n.id]?.typeface = tfSemi
        cur = n.id; sel = selFor(cur)
        titleTv?.let { t ->
            t.animate().cancel()
            t.animate().alpha(0f).translationY(-uf(4f)).setDuration(90).setInterpolator(EASE_IN).withEndAction {
                t.text = n.n; t.translationY = uf(6f)
                t.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(EASE).start()
            }.start()
        }
        renderContent(true)
    }

    // ===================== Центральная область: список + детали =====================
    private fun renderContent(animated: Boolean) {
        val hl = holder ?: return
        hideDropIfOpen(); closeDrop = null; stopEdit()
        fields.clear(); liveViews.clear()
        val items = DATA[cur]!!
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sv = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        sv.addView(buildList(items))
        row.addView(sv, lpv(u(233), M))
        val dh = FrameLayout(this)
        row.addView(dh, lpv(0, M, 1f).apply { marginStart = u(14) })
        detailHost = dh

        if (animated) {
            while (hl.childCount > 1) { val v = hl.getChildAt(0); v.animate().cancel(); hl.removeViewAt(0) }
            val old = if (hl.childCount > 0) hl.getChildAt(0) else null
            old?.let { o ->
                o.animate().cancel()
                o.animate().alpha(0f).translationY(-uf(6f)).setDuration(130).setInterpolator(EASE_IN).withLayer()
                    .withEndAction { hl.removeView(o) }.start()
            }
            hl.addView(row, flp(M, M))
            row.alpha = 0f; row.translationY = uf(10f)
            row.animate().alpha(1f).translationY(0f).setStartDelay(60).setDuration(300).setInterpolator(EASE).start()
            cascadeCards(90L)
        } else {
            hl.removeAllViews(); hl.addView(row, flp(M, M))
        }
        setDetail(items.getOrNull(sel)?.p, animated, if (animated) 120L else 0L)
    }

    private fun cascadeCards(base: Long) {
        cardViews.forEachIndexed { i, v ->
            v.alpha = 0f; v.translationY = uf(14f)
            v.animate().alpha(1f).translationY(0f).setStartDelay(base + i * 35L).setDuration(360).setInterpolator(EASE).withLayer().start()
        }
    }

    private fun buildList(items: List<Item>): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = rr(CARD_BG, 14f); clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        cardTints.forEach { it.cancel() }
        cardViews.clear(); cardTints.clear()
        items.forEachIndexed { i, item ->
            val bg = GradientDrawable()
            val tint = Tint(bg, if (i == sel && item.p != null) SEL_ON else SEL_OFF)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(u(12), u(11), u(12), u(11)); background = bg; minimumHeight = u(47)
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(item.t, 11.5f, Color.WHITE, tfSemi))
            col.addView(tv(item.d, 9f, GRAY).apply { setLineSpacing(uf(1.5f), 1f) }, lpv(W, W).apply { topMargin = u(3) })
            card.addView(col, lpv(0, W, 1f))
            val sw: Sw? = if (item.arrow) null else Sw(this, item.on, unit) { on ->
                item.on = on
                if (item.t == "Водяной знак") { markOn = on; applyMark() }
            }
            if (sw != null) card.addView(sw, lpv(W, W).apply { marginStart = u(10) })
            else card.addView(Ic(this, 9, GRAY, 2.4f), lpv(u(12), u(14)).apply { marginStart = u(8) })
            card.pressable(.98f)
            card.setOnClickListener {
                if (item.p != null) { if (i != sel) updateSel(i, items) } else sw?.toggle()
            }
            cardViews.add(card); cardTints.add(tint)
            box.addView(card)
            if (i < items.size - 1) box.addView(line(), lpv(M, hair).apply { marginStart = u(12) })
        }
        return box
    }

    private fun updateSel(i: Int, items: List<Item>) {
        cardTints.getOrNull(sel)?.to(SEL_OFF)
        sel = i; selBy[cur] = i
        cardTints.getOrNull(i)?.to(SEL_ON)
        setDetail(items[i].p, true, 0L)
    }

    // Правая панель: старая уходит, новая выезжает справа
    private fun setDetail(p: Panel?, animated: Boolean, delay: Long) {
        val dh = detailHost ?: return
        hideDropIfOpen(); closeDrop = null; stopEdit()
        while (dh.childCount > 1) { val v = dh.getChildAt(0); v.animate().cancel(); dh.removeViewAt(0) }
        val old = if (dh.childCount > 0) dh.getChildAt(0) else null
        if (!animated) {
            dh.removeAllViews()
            if (p != null) dh.addView(buildDetail(p), flp(M, M))
            return
        }
        old?.let { o ->
            o.animate().cancel()
            o.animate().alpha(0f).translationX(-uf(12f)).setDuration(140).setInterpolator(EASE_IN).withLayer()
                .withEndAction { dh.removeView(o) }.start()
        }
        if (p == null) return
        val v = buildDetail(p)
        dh.addView(v, flp(M, M))
        v.alpha = 0f; v.translationX = uf(36f)
        v.animate().alpha(1f).translationX(0f).setStartDelay(if (old != null) delay + 50L else delay)
            .setDuration(420).setInterpolator(EASE).withLayer().start()
    }

    private fun buildDetail(p: Panel): View {
        val hostF = FrameLayout(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(u(15), u(14), u(15), u(16)) }
        col.addView(tv(p.title, 17f, Color.WHITE, tfBold))
        col.addView(tv(p.sub, 9f, GRAY), lpv(W, W).apply { topMargin = u(3); bottomMargin = u(8) })
        fun rowL() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        var scrimV: View? = null
        var boxV: View? = null

        p.rows.forEach { r ->
            when (r.k) {
                "tg" -> {
                    val row = rowL()
                    row.addView(tv(r.t, 12f), lpv(0, W, 1f))
                    row.addView(Sw(this, r.on, unit) { on ->
                        r.on = on
                        when (r.id) {
                            "time" -> { markTime = on; applyMark() }
                            "loop" -> Bridge.send(if (on) "loop on" else "loop off")
                        }
                    })
                    col.addView(row, lpv(M, u(44)))
                    col.addView(line(), lpv(M, hair))
                }
                "sel" -> {
                    val opts = r.opts
                    val row = rowL()
                    row.addView(tv(r.t, 12f), lpv(0, W, 1f))
                    val btn = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        background = rr(CHIP_BG, 14f); setPadding(u(11), 0, u(8), 0)
                    }
                    val btnTv = tv(r.v, 12f)
                    btn.addView(btnTv)
                    btn.addView(Ic(this, 8, 0xFFD1D1D6.toInt(), 2.4f), lpv(u(10), u(12)).apply { marginStart = u(5) })
                    btn.pressable(.95f)
                    row.addView(btn, lpv(W, u(28)))
                    col.addView(row, lpv(M, u(44)))

                    val box = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL; visibility = View.GONE
                        background = rr(MENU_BG, 13f, STROKE); elevation = uf(14f); setPadding(0, u(2), 0, u(2))
                    }
                    val scrim = View(this).apply { visibility = View.GONE }
                    val checks = ArrayList<View>()
                    var open = false
                    fun upd() {
                        btnTv.text = r.v
                        checks.forEachIndexed { i, c -> c.visibility = if (opts[i] == r.v) View.VISIBLE else View.INVISIBLE }
                    }
                    fun hideDrop() {
                        if (!open) return
                        open = false
                        scrim.visibility = View.GONE
                        box.animate().cancel()
                        box.animate().alpha(0f).scaleX(.92f).scaleY(.92f).setDuration(140).setInterpolator(EASE_IN)
                            .withEndAction { if (!open) box.visibility = View.GONE }.start()
                    }
                    fun showDrop() {
                        if (open) return
                        stopEdit()
                        open = true
                        val bl = IntArray(2); val hl = IntArray(2)
                        btn.getLocationOnScreen(bl); hostF.getLocationOnScreen(hl)
                        (box.layoutParams as? FrameLayout.LayoutParams)?.let { it.topMargin = bl[1] - hl[1] + btn.height + u(9); box.layoutParams = it }
                        scrim.visibility = View.VISIBLE
                        box.animate().cancel()
                        if (box.visibility != View.VISIBLE) { box.alpha = 0f; box.scaleX = .85f; box.scaleY = .85f }
                        box.visibility = View.VISIBLE
                        box.pivotX = uf(185f) - uf(30f); box.pivotY = 0f
                        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280)
                            .setInterpolator(android.view.animation.OvershootInterpolator(1.3f)).start()
                    }
                    opts.forEachIndexed { i, o ->
                        if (i > 0) box.addView(line(), lpv(M, hair).apply { marginStart = u(36) })
                        val item = rowL()
                        val ck = Ic(this, 10, Color.WHITE, 2.4f)
                        checks.add(ck)
                        item.addView(ck, lpv(u(12), u(12)).apply { marginStart = u(14) })
                        item.addView(tv(o, 12f), lpv(W, W).apply { marginStart = u(10) })
                        item.pressable(.97f)
                        item.setOnClickListener {
                            r.v = o; upd(); hideDrop(); onSelect(r)
                        }
                        box.addView(item, lpv(M, u(37)))
                    }
                    upd()
                    scrim.setOnClickListener { hideDrop() }
                    btn.setOnClickListener { if (open) hideDrop() else showDrop() }
                    closeDrop = { hideDrop() }
                    scrimV = scrim; boxV = box
                }
                "in" -> {
                    col.addView(tv(r.t, 12f), lpv(W, W).apply { topMargin = u(10); bottomMargin = u(7) })
                    val fieldBg = rr(FIELD_BG, 8f)
                    val isAcc = r.id == "acc"
                    val et = EditText(this).apply {
                        inputType = if (isAcc) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                        isSingleLine = true; maxLines = 1
                        filters = arrayOf<InputFilter>(InputFilter.LengthFilter(if (isAcc) 7 else 40))
                        setText(r.v)
                        hint = when (r.id) { "acc" -> "#0A84FF"; "player" -> "Player"; else -> "NoomiClone" }
                        setTextColor(Color.WHITE); setHintTextColor(0xFF6C6C70.toInt()); highlightColor = 0x660A84FF
                        typeface = tfReg; includeFontPadding = false
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, 12f * unit)
                        background = fieldBg; gravity = Gravity.CENTER_VERTICAL or Gravity.START
                        setPadding(u(10), 0, u(10), 0)
                        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
                    }
                    et.addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                        override fun afterTextChanged(s: Editable?) { r.v = s?.toString().orEmpty() }
                    })
                    et.setOnTouchListener { v, e ->
                        if (e.actionMasked == MotionEvent.ACTION_DOWN && editing !== v) startEdit(v as EditText)
                        false
                    }
                    et.setOnEditorActionListener { _, _, _ -> stopEdit(); true }
                    et.setOnFocusChangeListener { _, f -> fieldBg.setStroke(if (f) max(1, u(1.2f)) else 0, if (f) accent else 0) }
                    fields[r.id] = et
                    col.addView(et, lpv(M, u(31)))
                }
                "st" -> {
                    val row = rowL()
                    row.addView(tv(r.t, 12f), lpv(0, W, 1f))
                    val v = tv("", 12f, GRAY, tfSemi)
                    liveViews[r.id] = v
                    row.addView(v)
                    col.addView(row, lpv(M, u(40)))
                    col.addView(line(), lpv(M, hair))
                }
                "log" -> {
                    col.addView(tv(r.t, 10f, GRAY), lpv(W, W).apply { topMargin = u(12); bottomMargin = u(5) })
                    val v = tv("", 9.5f, GRAY_LIGHT).apply {
                        typeface = Typeface.MONOSPACE; background = rr(FIELD_BG, 8f)
                        setPadding(u(8), u(7), u(8), u(7)); setLineSpacing(uf(2f), 1f); minHeight = u(60)
                    }
                    liveViews["log"] = v
                    col.addView(v, lpv(M, W))
                }
                "act" -> {
                    val color = when (r.id) { "rec" -> REC_RED; "play" -> GREEN; else -> LINK }
                    val b = tv(r.t, 12f, color, tfSemi).apply {
                        gravity = Gravity.CENTER; background = rr(FIELD_BG, 18f, STROKE_SOFT)
                    }
                    b.pressable(.97f)
                    b.setOnClickListener { action(r.id) }
                    col.addView(b, lpv(M, u(36)).apply { topMargin = u(10) })
                }
                else -> {
                    val b = tv(r.t, 12f, LINK, tfSemi).apply {
                        gravity = Gravity.CENTER; background = rr(FIELD_BG, 18f, STROKE_SOFT)
                    }
                    b.pressable(.97f)
                    b.setOnClickListener { applyWatermark() }
                    col.addView(b, lpv(M, u(36)).apply { topMargin = u(16) })
                }
            }
        }

        val sv = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(DETAIL_TOP, DETAIL_BOTTOM)).apply {
                cornerRadius = uf(20f); setStroke(hair, STROKE)
            }
            clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        sv.addView(col)
        sv.setOnScrollChangeListener { _, _, _, _, _ -> hideDropIfOpen() }
        hostF.addView(sv, flp(M, M))
        scrimV?.let { hostF.addView(it, flp(M, M)) }
        boxV?.let { hostF.addView(it, flp(u(185), W, Gravity.TOP or Gravity.END).apply { marginEnd = u(16) }) }
        refreshLive()
        return hostF
    }

    // ===================== NoomiClone: действия и статус мода =====================
    private fun action(id: String) {
        when (id) {
            "launch" -> Bridge.launch()
            "detach" -> Bridge.detach()
            "rec" -> { Bridge.send("rec"); closePanel() }          // закрываем меню, чтобы делать трюк
            "stop" -> Bridge.send("stop")
            "play" -> { Bridge.send("play"); closePanel() }
            "objs" -> Bridge.send("objs")
            "setplayer" -> {
                val n = fields["player"]?.text?.toString()?.trim().orEmpty()
                stopEdit()
                if (n.isNotEmpty()) Bridge.send("player $n") else fields["player"]?.let { shake(it) }
            }
        }
    }

    private fun onSelect(r: Row) {
        when (r.id) {
            "pos" -> { markPos = r.v; applyMark(); dropMark() }
            "speed" -> Bridge.send("speed " + r.v.removeSuffix("x"))
            "time" -> Bridge.send("time " + r.v.removeSuffix("x"))
        }
    }

    private fun stateText(): Pair<String, Int> = when (Bridge.state) {
        "off" -> "Не подключено" to GRAY
        "launching" -> "Запуск игры…" to ORANGE
        "injecting" -> "Внедрение…" to ORANGE
        "ready" -> (if (Bridge.frames > 0) "Готово · ${Bridge.frames} кадров" else "Готово") to GREEN
        "rec" -> "● Идёт запись" to REC_RED
        "play" -> "▶ Повтор" to BLUE
        else -> Bridge.state to GRAY
    }

    private fun refreshLive() {
        val (t, c) = stateText()
        liveViews["status"]?.let { it.text = t; it.setTextColor(c) }
        liveViews["log"]?.text = Bridge.logText().ifEmpty { "Пока пусто" }
    }

    private fun onBridge() {
        refreshLive()
        applyMark()
    }

    private fun applyWatermark() {
        markText = (etTxt?.text?.toString() ?: markText).trim()
        val hex = etAcc?.text?.toString()?.trim().orEmpty().removePrefix("#")
        if (hex.length == 6 && hex.all { it in "0123456789abcdefABCDEF" }) accent = 0xFF000000.toInt() or hex.toInt(16)
        else etAcc?.let { shake(it) }
        stopEdit()
        applyMark()
        dropMark()
    }

    private fun shake(v: View) {
        val d = uf(6f)
        ObjectAnimator.ofFloat(v, View.TRANSLATION_X, 0f, d, -d, d * .6f, -d * .6f, d * .3f, 0f).apply { duration = 360 }.start()
    }
}
