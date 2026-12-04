import "frida-il2cpp-bridge";

// ===================== NoomiClone мод (управляется из меню WildWare) =====================
let PLAYER_NAME = "Player";
const MENU_PORT = 27777;

let frames = [], bones = [], bodies = [];
let recording = false, playing = false, loop = false, speed = 1;
let startTime = 0, playIndex = 0;
const queue = [];
let conn = null;

// ---------- связь с меню (сокет 127.0.0.1:27777) ----------
function enc(s) { const b = unescape(encodeURIComponent(s)); const a = []; for (let i = 0; i < b.length; i++) a.push(b.charCodeAt(i)); return a; }
function dec(buf) { const u = new Uint8Array(buf); let s = ""; for (let i = 0; i < u.length; i++) s += String.fromCharCode(u[i]); try { return decodeURIComponent(escape(s)); } catch (e) { return s; } }
function out(s) {
    if (conn) conn.output.writeAll(enc(s + "\n")).catch(() => { conn = null; });
    else console.log(s);
}
const curState = () => recording ? "rec" : playing ? "play" : "ready";
const sleep = (ms) => new Promise(r => setTimeout(r, ms));

async function link() {
    while (true) {
        try {
            conn = await Socket.connect({ family: "ipv4", host: "127.0.0.1", port: MENU_PORT });
            out("@hello"); out("@state " + curState()); out("@frames " + frames.length);
            let acc = "";
            while (true) {
                const buf = await conn.input.read(1024);
                if (buf.byteLength === 0) break;
                acc += dec(buf);
                let i;
                while ((i = acc.indexOf("\n")) >= 0) { const l = acc.slice(0, i).trim(); acc = acc.slice(i + 1); if (l) queue.push(l); }
            }
        } catch (e) { }
        conn = null;
        await sleep(1500);
    }
}
link();

// запасной канал: команды из stdin frida-inject ("rec" в кавычках)
function onMessage(msg) {
    const t = String(typeof msg === "string" ? msg : (msg.payload ?? msg.cmd ?? "")).trim();
    if (t) queue.push(t);
    recv(onMessage);
}
recv(onMessage);

Il2Cpp.perform(() => {
    const core    = Il2Cpp.domain.assembly("UnityEngine.CoreModule").image;
    const physics = Il2Cpp.domain.assembly("UnityEngine.PhysicsModule").image;
    const ui      = Il2Cpp.domain.assembly("UnityEngine.UI").image;

    const GameObject   = core.class("UnityEngine.GameObject");
    const Time         = core.class("UnityEngine.Time");
    const Vector3      = core.class("UnityEngine.Vector3");
    const Quaternion   = core.class("UnityEngine.Quaternion");
    const SceneManager = core.class("UnityEngine.SceneManagement.SceneManager");
    const Rigidbody    = physics.class("UnityEngine.Rigidbody");

    const vBox = Vector3.alloc();    vBox.ref(true);  const vVal = vBox.unbox();
    const qBox = Quaternion.alloc(); qBox.ref(true);  const qVal = qBox.unbox();

    const now = () => Time.method("get_time").invoke();
    const num = (s) => parseFloat(String(s).replace(",", "."));

    function collect(t) {
        bones.push({
            getPos: t.method("get_position").bind(t),
            getRot: t.method("get_rotation").bind(t),
            setPos: t.method("set_position").bind(t),
            setRot: t.method("set_rotation").bind(t),
        });
        const go = t.method("get_gameObject").invoke();
        const rb = go.method("GetComponent", 1).overload("System.Type").invoke(Rigidbody.type.object);
        if (!rb.isNull()) bodies.push(rb);
        const n = t.method("get_childCount").invoke();
        for (let i = 0; i < n; i++) collect(t.method("GetChild").invoke(i));
    }

    function findPlayer() {
        bones = []; bodies = [];
        const go = GameObject.method("Find").invoke(Il2Cpp.string(PLAYER_NAME));
        if (go.isNull()) { out(`❌ "${PLAYER_NAME}" не найден. Игрок → Показать объекты`); return false; }
        collect(go.method("get_transform").invoke());
        out(`✅ Игрок: ${bones.length} костей, ${bodies.length} Rigidbody`);
        return true;
    }

    function setPhysics(on) { for (const rb of bodies) rb.method("set_isKinematic").invoke(!on); }

    function recordFrame() {
        const f = { t: now() - startTime, p: [], r: [] };
        for (const b of bones) {
            const p = b.getPos.invoke(), r = b.getRot.invoke();
            f.p.push([p.field("x").value, p.field("y").value, p.field("z").value]);
            f.r.push([r.field("x").value, r.field("y").value, r.field("z").value, r.field("w").value]);
        }
        frames.push(f);
    }

    function playFrame() {
        const t = (now() - startTime) * speed;
        while (playIndex < frames.length - 1 && frames[playIndex + 1].t <= t) playIndex++;
        const f = frames[playIndex];
        for (let i = 0; i < bones.length; i++) {
            const [px, py, pz] = f.p[i], [rx, ry, rz, rw] = f.r[i];
            vVal.field("x").value = px; vVal.field("y").value = py; vVal.field("z").value = pz;
            qVal.field("x").value = rx; qVal.field("y").value = ry; qVal.field("z").value = rz; qVal.field("w").value = rw;
            bones[i].setPos.invoke(vVal);
            bones[i].setRot.invoke(qVal);
        }
        if (playIndex >= frames.length - 1) {
            if (loop) { playIndex = 0; startTime = now(); }
            else { playing = false; setPhysics(true); out("⏹ Повтор закончен"); out("@state ready"); }
        }
    }

    function handle(text) {
        const [cmd, ...rest] = text.split(" ");
        const arg = rest.join(" ");
        switch (cmd) {
            case "rec":
                if (playing) { playing = false; setPhysics(true); }
                if (!findPlayer()) return;
                frames = []; startTime = now(); recording = true;
                out("🔴 Запись началась"); out("@state rec");
                break;
            case "stop":
                if (recording) { recording = false; out(`⏹ Записано кадров: ${frames.length}`); out("@frames " + frames.length); }
                if (playing)   { playing = false; setPhysics(true); out("⏹ Повтор остановлен"); }
                out("@state ready");
                break;
            case "play":
                if (frames.length < 2) { out("❌ Сначала запиши трюк"); return; }
                setPhysics(false); playIndex = 0; startTime = now(); playing = true;
                out("▶ Повтор трюка"); out("@state play");
                break;
            case "objs": {
                const scene = SceneManager.method("GetActiveScene").invoke();
                const roots = scene.method("GetRootGameObjects", 0).invoke();
                const names = [];
                for (const g of roots) names.push(g.method("get_name").invoke().content);
                out("Объекты: " + names.join(", "));
                break;
            }
            case "player": PLAYER_NAME = arg; out("Игрок = " + arg); break;
            case "loop":   loop = (arg === "on"); out("Цикл: " + (loop ? "вкл" : "выкл")); break;
            case "speed":  speed = num(arg) || 1; out("Скорость повтора: " + speed + "x"); break;
            case "time":   Time.method("set_timeScale").invoke(num(arg) || 1); out("Скорость игры: " + (num(arg) || 1) + "x"); break;
            default: out("❓ Неизвестная команда: " + cmd);
        }
    }

    const EventSystem = ui.class("UnityEngine.EventSystems.EventSystem");
    EventSystem.method("Update").implementation = function () {
        this.method("Update").invoke();
        try {
            while (queue.length) handle(queue.shift());
            if (recording) recordFrame();
            else if (playing) playFrame();
        } catch (e) { out("Ошибка: " + e); recording = playing = false; out("@state ready"); }
    };

    out("🎮 Мод загружен"); out("@state ready");
});
