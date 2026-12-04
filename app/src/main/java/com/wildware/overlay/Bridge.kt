package com.wildware.overlay

import android.os.Handler
import android.os.Looper
import java.io.BufferedWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Связь меню с модом внутри игры.
 *  1) Запуск: через root запускает игру и внедряет мод (frida-inject).
 *  2) Команды: мод сам подключается к меню по 127.0.0.1:27777 (основной канал).
 *     Если сокет недоступен, команды идут в stdin frida-inject (запасной канал).
 *  3) Мод присылает строки: "@state ready|rec|play", "@frames N" и обычный лог.
 */
object Bridge {
    const val PORT = 27777
    private const val INJECT = "/data/local/tmp/frida-inject"
    private const val MOD = "/data/local/tmp/noomi_mod.js"
    private const val TERMUX_MOD = "/data/data/com.termux/files/home/noomi/_mod.js"

    @Volatile var state = "off"; private set
    @Volatile var frames = 0; private set
    var listener: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val logs = ArrayDeque<String>()
    private val lock = Any()
    @Volatile private var server: ServerSocket? = null
    @Volatile private var client: Socket? = null
    @Volatile private var sockOut: BufferedWriter? = null
    @Volatile private var proc: Process? = null
    @Volatile private var procOut: BufferedWriter? = null

    fun logText(): String = synchronized(logs) { logs.joinToString("\n") }

    private fun log(s: String) {
        synchronized(logs) { logs.addLast(s); while (logs.size > 7) logs.removeFirst() }
        ui()
    }

    private fun setState(s: String) { state = s; ui() }
    private fun ui() { main.post { listener?.invoke() } }

    private fun su(cmd: String): String = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
        val o = p.inputStream.bufferedReader().readText()
        p.waitFor(); o.trim()
    } catch (e: Exception) { "" }

    private fun pidOf(pkg: String): String =
        su("pidof $pkg").split(" ").firstOrNull { it.isNotBlank() }.orEmpty()

    // ===================== Сервер: сюда подключается мод из игры =====================
    fun startServer() {
        if (server != null) return
        thread(isDaemon = true, name = "noomi-server") {
            val ss = try {
                ServerSocket(PORT, 1, InetAddress.getByName("127.0.0.1"))
            } catch (e: Exception) { log("❌ Порт $PORT занят: ${e.message}"); return@thread }
            server = ss
            while (!ss.isClosed) {
                val s = try { ss.accept() } catch (e: Exception) { break }
                try { client?.close() } catch (_: Exception) { }
                client = s
                sockOut = s.getOutputStream().bufferedWriter(Charsets.UTF_8)
                thread(isDaemon = true, name = "noomi-read") { readLoop(s) }
            }
        }
    }

    private fun readLoop(s: Socket) {
        try { s.getInputStream().bufferedReader(Charsets.UTF_8).forEachLine { handle(it.trim()) } } catch (_: Exception) { }
        if (client === s) {
            client = null; sockOut = null
            if (proc == null) setState("off")
        }
    }

    private fun handle(line: String) {
        when {
            line.isEmpty() -> { }
            line.startsWith("@state ") -> setState(line.substring(7).trim())
            line.startsWith("@frames ") -> { frames = line.substring(8).trim().toIntOrNull() ?: 0; ui() }
            line == "@hello" -> log("🔗 Мод подключился к меню")
            else -> log(line)
        }
    }

    // ===================== Запуск игры и внедрение мода =====================
    fun launch() {
        if (proc != null || state == "launching" || state == "injecting") { log("ℹ Мод уже запущен"); return }
        setState("launching")
        thread(isDaemon = true, name = "noomi-inject") {
            try { inject() } catch (e: Exception) { log("❌ ${e.message}") }
            proc = null; procOut = null
            if (client == null) setState("off")
        }
    }

    private fun inject() {
        if (!su("id").contains("uid=0")) { log("❌ Нет root. Разреши WildWare в Magisk / KernelSU"); return }
        if (su("[ -x $INJECT ] && echo ok") != "ok") { log("❌ Не найден $INJECT"); return }
        su("[ -f $TERMUX_MOD ] && cp $TERMUX_MOD $MOD && chmod 644 $MOD")
        if (su("[ -f $MOD ] && echo ok") != "ok") { log("❌ Нет мода. Собери _mod.js в Termux"); return }

        val pkg = su("pm list packages | grep -i noomi | head -n1 | cut -d: -f2")
        if (pkg.isEmpty()) { log("❌ NoomiClone не установлена"); return }

        var pid = pidOf(pkg)
        if (pid.isEmpty()) {
            log("🚀 Запускаю $pkg")
            su("monkey -p $pkg -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1")
            for (i in 0 until 60) { Thread.sleep(500); pid = pidOf(pkg); if (pid.isNotEmpty()) break }
            if (pid.isEmpty()) { log("❌ Игра не запустилась"); return }
            Thread.sleep(3000)
        }

        setState("injecting")
        log("💉 Внедряю мод (PID $pid)")
        val p = Runtime.getRuntime().exec("su")
        proc = p
        val w = p.outputStream.bufferedWriter()
        procOut = w
        w.write("exec $INJECT -p $pid -s $MOD -i 2>&1\n"); w.flush()
        p.inputStream.bufferedReader().forEachLine { handle(it.trim()) }
        p.waitFor()
        log("⏹ frida-inject завершился")
    }

    // ===================== Команды в игру =====================
    fun send(cmd: String) {
        thread(isDaemon = true) {
            synchronized(lock) {
                try {
                    val s = sockOut
                    if (s != null) { s.write(cmd + "\n"); s.flush(); return@thread }
                    val p = procOut
                    if (p != null) {
                        p.write("\"" + cmd.replace("\\", "\\\\").replace("\"", "\\\"") + "\"\n"); p.flush()
                        return@thread
                    }
                    log("⚠ Мод не подключён. Home → Подключение → Запустить")
                } catch (e: Exception) { log("❌ Отправка: ${e.message}") }
            }
        }
    }

    fun detach() {
        thread(isDaemon = true) {
            try { client?.close() } catch (_: Exception) { }
            try { proc?.destroy() } catch (_: Exception) { }
            su("pkill -f frida-inject")
            proc = null; procOut = null; client = null; sockOut = null
            setState("off"); log("⏹ Мод отключён")
        }
    }

    fun shutdown() {
        detach()
        try { server?.close() } catch (_: Exception) { }
        server = null
    }
}
