package com.wildware.overlay

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val APP_BG = 0xFF0A0A0C.toInt()
private val OK_GREEN = 0xFF30D158.toInt()
private val WARN = 0xFFFF9F0A.toInt()
private val RED = 0xFFFF453A.toInt()

// ===================== Фон: два мягких свечения, медленно плавают =====================
class GlowBackground(c: Context) : View(c) {
    private val p1 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val p2 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val m1 = Matrix()
    private val m2 = Matrix()
    private var r1 = 0f
    private var r2 = 0f
    var fx = -1f
    var fy = -1f
    var drift = 0f
        set(v) { field = v; invalidate() }
    var reveal = 0f
        set(v) { field = v; invalidate() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val m = max(w, h).toFloat()
        r1 = m * 0.5f; r2 = m * 0.55f
        p1.shader = RadialGradient(0f, 0f, r1, intArrayOf(0x590A84FF, 0x1A0A84FF, 0x000A84FF), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
        p2.shader = RadialGradient(0f, 0f, r2, intArrayOf(0x385E5CE6, 0x0E5E5CE6, 0x005E5CE6), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(APP_BG)
        if (reveal <= 0f) return
        val w = width.toFloat(); val h = height.toFloat()
        val a = drift * 2f * PI.toFloat()
        val alpha = (reveal * 255f).roundToInt().coerceIn(0, 255)
        val cx = if (fx >= 0f) fx else w / 2f
        val cy = if (fy >= 0f) fy else h * .3f
        val x1 = cx + sin(a) * w * .05f
        val y1 = cy + cos(a) * h * .02f
        m1.setTranslate(x1, y1); p1.shader?.setLocalMatrix(m1); p1.alpha = alpha
        c.drawCircle(x1, y1, r1, p1)
        val x2 = w * .15f + cos(a) * w * .08f
        val y2 = h * .9f + sin(a) * h * .04f
        m2.setTranslate(x2, y2); p2.shader?.setLocalMatrix(m2); p2.alpha = alpha
        c.drawCircle(x2, y2, r2, p2)
    }
}

// ===================== Ореол логотипа: свечение + расходящееся кольцо =====================
class HaloView(c: Context) : View(c) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = BLUE }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    var base = 0f
    var pulse = 0f
        set(v) { field = v; invalidate() }
    var glowA = 0f
        set(v) { field = v; invalidate() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        glow.shader = RadialGradient(w / 2f, h / 2f, max(1f, min(w, h) / 2f), intArrayOf(0x700A84FF, 0x220A84FF, 0x000A84FF),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        if (glowA > 0f) {
            glow.alpha = (glowA * 255f).roundToInt().coerceIn(0, 255)
            c.drawCircle(cx, cy, min(width, height) / 2f, glow)
        }
        if (pulse > 0f && pulse < 1f && base > 0f) {
            val s = base * (1f + pulse * 0.9f)
            ring.strokeWidth = 1f + base * 0.06f * (1f - pulse)
            ring.alpha = ((1f - pulse) * 0.7f * 255f).roundToInt().coerceIn(0, 255)
            c.drawRoundRect(cx - s, cy - s, cx + s, cy + s, s * .5f, s * .5f, ring)
        }
    }
}

// ===================== Блик, пробегающий по логотипу =====================
class ShineView(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val m = Matrix()
    var progress = 0f
        set(v) { field = v; invalidate() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        clip.reset()
        val r = min(w, h) * 0.25f
        clip.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, Path.Direction.CW)
        val band = max(1f, w * 0.4f)
        p.shader = LinearGradient(-band, 0f, band, 0f, intArrayOf(0x00FFFFFF, 0x73FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        if (progress <= 0f || progress >= 1f) return
        val w = width.toFloat(); val h = height.toFloat()
        c.save()
        c.clipPath(clip)
        m.setRotate(20f)
        m.postTranslate(-w * .7f + w * 2.4f * progress, h / 2f)
        p.shader?.setLocalMatrix(m)
        c.drawRect(0f, 0f, w, h, p)
        c.restore()
    }
}

// Колонка с ограничением ширины (чтобы на планшетах не растягивалось)
class MaxWidthColumn(c: Context, private val maxW: Int) : LinearLayout(c) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val spec = if (w > maxW) MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.EXACTLY) else widthMeasureSpec
        super.onMeasure(spec, heightMeasureSpec)
    }
}

class MainActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private val anims = ArrayList<ValueAnimator>()
    private val idle = ArrayList<ValueAnimator>()
    private var logoSpring: Spring? = null
    private var introDone = false
    private var notifAsked = false
    private var notifRequested = false
    private var builtLand = false

    private lateinit var bg: GlowBackground
    private lateinit var halo: HaloView
    private lateinit var logo: LogoView
    private lateinit var shine: ShineView
    private lateinit var logoBox: FrameLayout
    private lateinit var titleRow: View
    private lateinit var badge: View
    private lateinit var sub: View
    private lateinit var card: View
    private lateinit var startBtn: View
    private lateinit var startLabel: TextView
    private lateinit var stopBtn: View
    private lateinit var footer: View
    private lateinit var rowOverlay: StatusRow
    private lateinit var rowNotif: StatusRow
    private lateinit var rowService: StatusRow
    private val rows = ArrayList<StatusRow>()

    private val tfReg: Typeface by lazy { Typeface.create("sans-serif", Typeface.NORMAL) }
    private val tfSemi: Typeface by lazy {
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 600, false) else Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val tfBold: Typeface by lazy {
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 700, false) else Typeface.DEFAULT_BOLD
    }

    // ===================== helpers =====================
    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
    private fun dpf(v: Float) = v * resources.displayMetrics.density
    private fun lpv(w: Int, hh: Int, wt: Float = 0f) = LinearLayout.LayoutParams(w, hh, wt)
    private fun flp(w: Int, hh: Int, g: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, hh, g)

    private fun tv(t: String, size: Float, color: Int = Color.WHITE, tf: Typeface = tfReg) = TextView(this).apply {
        text = t; setTextColor(color); typeface = tf; includeFontPadding = false
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
    }

    private fun anim(delay: Long, dur: Long, interp: TimeInterpolator, update: (Float) -> Unit): ValueAnimator {
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.startDelay = delay; va.duration = dur; va.interpolator = interp
        va.addUpdateListener { update(it.animatedValue as Float) }
        va.addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(a: Animator) { anims.remove(va) } })
        anims.add(va)
        va.start()
        return va
    }

    private fun shake(v: View) {
        val d = dpf(7f)
        ObjectAnimator.ofFloat(v, View.TRANSLATION_X, 0f, d, -d, d * .6f, -d * .6f, d * .3f, 0f).apply { duration = 380 }.start()
    }

    // ===================== Строка статуса в карточке =====================
    private inner class StatusRow(
        icon: Int, tile: Int, title: String, desc: String,
        private val okText: String, private val badText: String, private val badColor: Int
    ) {
        val view = LinearLayout(this@MainActivity)
        private val pill = tv("", 12f, GRAY, tfSemi)
        private val pillBg = GradientDrawable().apply { cornerRadius = dpf(11f) }
        private val tint = Tint(pillBg, 0x268E8E93)
        private var fg = GRAY
        private var colorAnim: ValueAnimator? = null
        var ok: Boolean? = null
            private set

        init {
            view.orientation = LinearLayout.HORIZONTAL
            view.gravity = Gravity.CENTER_VERTICAL
            view.setPadding(dp(14), dp(11), dp(14), dp(11))
            view.minimumHeight = dp(62)
            val t = FrameLayout(this@MainActivity)
            t.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(lerpColor(tile, Color.WHITE, .25f), tile)).apply {
                cornerRadius = dpf(9f)
            }
            t.addView(Ic(this@MainActivity, icon, Color.WHITE, 2f), flp(dp(18), dp(18), Gravity.CENTER))
            view.addView(t, lpv(dp(32), dp(32)))
            val col = LinearLayout(this@MainActivity)
            col.orientation = LinearLayout.VERTICAL
            col.addView(tv(title, 15f, Color.WHITE, tfSemi))
            col.addView(tv(desc, 12f, GRAY), lpv(W, W).apply { topMargin = dp(4) })
            view.addView(col, lpv(0, W, 1f).apply { marginStart = dp(12) })
            pill.background = pillBg
            pill.setPadding(dp(10), dp(5), dp(10), dp(5))
            view.addView(pill, lpv(W, W).apply { marginStart = dp(8) })
        }

        fun set(state: Boolean, animate: Boolean) {
            if (ok == state) return
            val first = ok == null
            ok = state
            val target = if (state) OK_GREEN else badColor
            val bgTarget = (target and 0x00FFFFFF) or 0x29000000
            pill.text = if (state) okText else badText
            colorAnim?.cancel()
            if (!animate || first) { fg = target; pill.setTextColor(target); tint.snap(bgTarget); return }
            val from = fg
            colorAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 260; interpolator = EASE
                addUpdateListener { fg = lerpColor(from, target, it.animatedFraction); pill.setTextColor(fg) }
                start()
            }
            tint.to(bgTarget, 260)
            pill.scaleX = .82f; pill.scaleY = .82f
            pill.animate().scaleX(1f).scaleY(1f).setDuration(340).setInterpolator(OvershootInterpolator(2.2f)).start()
        }

        fun attention() {
            shake(view)
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            pill.animate().cancel()
            pill.animate().scaleX(1.12f).scaleY(1.12f).setDuration(120).withEndAction {
                pill.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(2f)).start()
            }.start()
        }
    }

    // ===================== жизненный цикл =====================
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        buildUi(intro = b == null)
        if (b == null && !Settings.canDrawOverlays(this)) {
            // Root: выдаём разрешение «поверх других окон» без похода в настройки (только если его ещё нет)
            thread {
                try {
                    Runtime.getRuntime().exec(arrayOf("su", "-c", "appops set $packageName SYSTEM_ALERT_WINDOW allow")).waitFor()
                } catch (e: Exception) { }
                runOnUiThread { if (!isDestroyed) refresh(true) }
            }
        }
        if (b != null) notifAsked = true
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        val land = c.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (land != builtLand) buildUi(intro = false)   // поворот: пересобираем без интро, состояние берётся из системы
    }

    override fun onResume() {
        super.onResume()
        idle.forEach { it.resume() }
        refresh(true)
    }

    override fun onPause() {
        idle.forEach { it.pause() }   // не крутим анимации в фоне
        super.onPause()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        stopAll()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh(true)
    }

    private fun stopAll() {
        anims.toList().forEach { it.cancel() }; anims.clear()
        idle.forEach { it.cancel() }; idle.clear()
        logoSpring?.cancel()
    }

    // ===================== Вёрстка =====================
    private fun buildUi(intro: Boolean) {
        h.removeCallbacksAndMessages(null)
        stopAll()
        rows.clear()
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        builtLand = land

        val root = FrameLayout(this)
        bg = GlowBackground(this)
        root.addView(bg, flp(M, M))
        val scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        root.addView(scroll, flp(M, M))
        val frame = FrameLayout(this)
        scroll.addView(frame, flp(M, W))

        val hero = buildHero(land)
        val panel = buildPanelColumn()
        val ft = tv(".wild~.ware.premium", 11f, GRAY_DIM)
        footer = ft

        if (land) {
            val sw = resources.displayMetrics.widthPixels
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(24), dp(16), dp(24), dp(16))
            }
            val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            left.addView(hero, lpv(W, W))
            left.addView(ft, lpv(W, W).apply { topMargin = dp(18) })
            row.addView(left, lpv(0, W, 1f))
            row.addView(panel, lpv(min(dp(400), (sw * .5f).roundToInt()), W).apply { marginStart = dp(16) })
            frame.addView(row, flp(M, W, Gravity.CENTER))
        } else {
            val col = MaxWidthColumn(this, dp(440)).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(20), dp(24), dp(20), dp(56))
            }
            col.addView(hero, lpv(M, W))
            col.addView(panel, lpv(M, W).apply { topMargin = dp(28) })
            frame.addView(col, flp(M, W, Gravity.CENTER))
            frame.addView(ft, flp(W, W, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(18) })
        }

        setContentView(root)
        refresh(false)
        introDone = !intro
        if (intro) prepareIntro() else finalState()

        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                val a = IntArray(2); val b = IntArray(2)
                logo.getLocationInWindow(a); bg.getLocationInWindow(b)
                bg.fx = a[0] - b[0] + logo.width / 2f
                bg.fy = a[1] - b[1] + logo.height / 2f
                if (intro) playIntro() else { startIdle(); askNotifIfNeeded() }
                return true
            }
        })
    }

    private fun buildHero(land: Boolean): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val logoSize = if (land) dp(76) else dp(88)
        val box = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        logoBox = box
        halo = HaloView(this).apply { base = logoSize / 2f }
        val boxSize = if (land) dp(144) else dp(176)          // ореол целиком внутри, без обрезанных краёв
        box.addView(halo, flp(boxSize, boxSize, Gravity.CENTER))
        logo = LogoView(this, BLUE).apply {
            elevation = dpf(14f)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, v.width * 0.25f) }
            }
            if (Build.VERSION.SDK_INT >= 28) { outlineSpotShadowColor = BLUE; outlineAmbientShadowColor = BLUE }
        }
        box.addView(logo, flp(logoSize, logoSize, Gravity.CENTER))
        shine = ShineView(this).apply { elevation = dpf(14.5f); outlineProvider = null }
        box.addView(shine, flp(logoSize, logoSize, Gravity.CENTER))
        box.pressable(.94f)
        box.setOnClickListener { flair() }
        col.addView(box, lpv(boxSize, boxSize))

        val tr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tr.addView(tv("WildWare", 32f, Color.WHITE, tfBold).apply { letterSpacing = -0.01f })
        val bd = tv("premium", 11f, BLUE, tfSemi).apply {
            background = GradientDrawable().apply { setColor(0x330A84FF); cornerRadius = dpf(10f) }
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        badge = bd
        tr.addView(bd, lpv(W, W).apply { marginStart = dp(10) })
        titleRow = tr
        col.addView(tr, lpv(W, W))
        val s = tv("Native C++ · 0.88", 14f, GRAY)
        sub = s
        col.addView(s, lpv(W, W).apply { topMargin = dp(8) })
        return col
    }

    private fun buildPanelColumn(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(CARD_BG); cornerRadius = dpf(22f); setStroke(max(1, dp(1) / 2), STROKE_SOFT) }
        }
        rowOverlay = StatusRow(5, BLUE, "Поверх других окон", "Нужно, чтобы меню было над игрой", "Выдано", "Выдать", WARN)
        rowNotif = StatusRow(12, RED, "Уведомления", "Значок работы оверлея", "Включены", "Включить", WARN)
        rowService = StatusRow(13, OK_GREEN, "Оверлей", "Плашка и меню WildWare", "Запущен", "Остановлен", GRAY)
        rows.add(rowOverlay); rows.add(rowNotif); rows.add(rowService)
        rows.forEachIndexed { i, r ->
            if (i > 0) c.addView(View(this).apply { setBackgroundColor(LINE) }, lpv(M, max(1, dp(1) / 2)).apply { marginStart = dp(58) })
            c.addView(r.view, lpv(M, W))
        }
        rowOverlay.view.setOnClickListener { if (rowOverlay.ok != true) openOverlaySettings() }
        rowNotif.view.setOnClickListener { if (rowNotif.ok != true) requestNotifications() }
        card = c
        col.addView(c, lpv(M, W))

        val start = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF2E97FF.toInt(), 0xFF0A78F0.toInt())).apply {
                cornerRadius = dpf(27f)
            }
            elevation = dpf(10f)
            if (Build.VERSION.SDK_INT >= 28) { outlineSpotShadowColor = BLUE; outlineAmbientShadowColor = BLUE }
        }
        start.addView(Ic(this, 14, Color.WHITE, 2f, true), lpv(dp(15), dp(15)))
        val sl = tv("Запустить оверлей", 16f, Color.WHITE, tfSemi)
        startLabel = sl
        start.addView(sl, lpv(W, W).apply { marginStart = dp(10) })
        start.pressable(.96f)
        start.setOnClickListener { onStartClick() }
        startBtn = start
        col.addView(start, lpv(M, dp(54)).apply { topMargin = dp(22) })

        val stop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(CARD_BG); cornerRadius = dpf(27f); setStroke(max(1, dp(1) / 2), STROKE_SOFT) }
        }
        stop.addView(Ic(this, 15, RED, 2f, true), lpv(dp(13), dp(13)))
        stop.addView(tv("Остановить", 16f, RED, tfSemi), lpv(W, W).apply { marginStart = dp(10) })
        stop.pressable(.96f)
        stop.setOnClickListener { onStopClick() }
        stopBtn = stop
        col.addView(stop, lpv(M, dp(54)).apply { topMargin = dp(10) })
        return col
    }

    // ===================== Интро =====================
    private fun prepareIntro() {
        bg.reveal = 0f
        halo.glowA = 0f; halo.pulse = 0f; shine.progress = 0f
        logo.alpha = 0f; logo.scaleX = .5f; logo.scaleY = .5f; logo.rotation = -12f
        for (v in listOf(titleRow, sub)) { v.alpha = 0f; v.translationY = dpf(14f) }
        badge.alpha = 0f; badge.scaleX = .6f; badge.scaleY = .6f
        card.alpha = 0f; card.translationY = dpf(36f)
        rows.forEach { it.view.alpha = 0f; it.view.translationY = dpf(10f) }
        for (v in listOf(startBtn, stopBtn)) { v.alpha = 0f; v.translationY = dpf(24f) }
        footer.alpha = 0f
    }

    private fun playIntro() {
        anim(0, 1100, EASE_OUT) { bg.reveal = it }
        anim(150, 900, EASE_OUT) { halo.glowA = it * .8f }
        val sp = Spring(240f, 0.58f, .5f) { v -> logo.scaleX = v; logo.scaleY = v }
        logoSpring = sp
        h.postDelayed({ sp.animateTo(1f) }, 120)
        logo.animate().alpha(1f).rotation(0f).setStartDelay(120).setDuration(650).setInterpolator(EASE).start()
        h.postDelayed({ logo.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }, 330)
        anim(300, 1000, EASE_OUT) { halo.pulse = it }
        anim(720, 850, EASE) { shine.progress = it }

        titleRow.animate().alpha(1f).translationY(0f).setStartDelay(380).setDuration(520).setInterpolator(EASE).start()
        badge.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(560).setDuration(420).setInterpolator(OvershootInterpolator(2.4f)).start()
        sub.animate().alpha(1f).translationY(0f).setStartDelay(470).setDuration(520).setInterpolator(EASE).start()

        card.animate().alpha(1f).translationY(0f).setStartDelay(600).setDuration(620).setInterpolator(EASE).start()
        rows.forEachIndexed { i, r ->
            r.view.animate().alpha(1f).translationY(0f).setStartDelay(690L + i * 70L).setDuration(460).setInterpolator(EASE).start()
        }
        startBtn.animate().alpha(1f).translationY(0f).setStartDelay(820).setDuration(560).setInterpolator(EASE).start()
        stopBtn.animate().alpha(if (stopBtn.isEnabled) 1f else .45f).translationY(0f).setStartDelay(900).setDuration(560).setInterpolator(EASE).start()
        footer.animate().alpha(1f).setStartDelay(1150).setDuration(600).start()

        h.postDelayed({ introDone = true; startIdle(); askNotifIfNeeded() }, 1450)
    }

    private fun finalState() {
        bg.reveal = 1f; halo.glowA = .8f
        stopBtn.alpha = if (stopBtn.isEnabled) 1f else .45f
    }

    private fun startIdle() {
        idle.forEach { it.cancel() }; idle.clear()
        idle.add(ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 16_000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { bg.drift = it.animatedValue as Float }
            start()
        })
        val base = halo.glowA
        idle.add(ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3_200; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE
            interpolator = PathInterpolator(.45f, 0f, .55f, 1f)
            addUpdateListener {
                val f = it.animatedValue as Float
                logoBox.translationY = -dpf(4f) * f
                halo.glowA = base * (.75f + .25f * f)
            }
            start()
        })
    }

    private fun flair() {   // тап по логотипу: повтор кольца и блика
        logo.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        anim(0, 900, EASE_OUT) { halo.pulse = it }
        anim(80, 800, EASE) { shine.progress = it }
    }

    // ===================== Действия =====================
    private fun onStartClick() {
        if (!Settings.canDrawOverlays(this)) {
            rowOverlay.attention()
            h.postDelayed({ openOverlaySettings() }, 420)
            return
        }
        try {
            startForegroundService(Intent(this, OverlayService::class.java))
        } catch (e: Exception) {
            rowService.attention(); return
        }
        rowService.set(true, true)
        stopBtn.isEnabled = true
        stopBtn.animate().alpha(1f).setDuration(200).start()
        startLabel.text = "Оверлей запущен"
        h.postDelayed({ if (!isFinishing) moveTaskToBack(true) }, 520)
    }

    private fun onStopClick() {
        if (!stopBtn.isEnabled) return
        stopService(Intent(this, OverlayService::class.java))
        rowService.set(false, true)
        stopBtn.isEnabled = false
        stopBtn.animate().alpha(.45f).setDuration(200).start()
        startLabel.text = "Запустить оверлей"
        h.postDelayed({ refresh(true) }, 350)
    }

    private fun openOverlaySettings() {
        try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (e: Exception) { }
    }

    private fun askNotifIfNeeded() {
        if (notifAsked) return
        notifAsked = true
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifRequested = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !notifRequested &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifRequested = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            return
        }
        try {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        } catch (e: Exception) { }
    }

    @Suppress("DEPRECATION")
    private fun isServiceRunning(): Boolean = try {
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getRunningServices(Int.MAX_VALUE)
            .any { it.service.className == OverlayService::class.java.name }
    } catch (e: Exception) { false }

    private fun refresh(animate: Boolean) {
        if (!::rowOverlay.isInitialized) return
        val overlayOk = Settings.canDrawOverlays(this)
        val notifOk = getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        val running = isServiceRunning()
        rowOverlay.set(overlayOk, animate)
        rowNotif.set(notifOk, animate)
        rowService.set(running, animate)
        startLabel.text = if (running) "Вернуться в игру" else "Запустить оверлей"
        stopBtn.isEnabled = running
        if (introDone) stopBtn.animate().alpha(if (running) 1f else .45f).setDuration(if (animate) 200L else 0L).start()
    }
}
