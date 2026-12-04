#!/data/data/com.termux/files/usr/bin/bash
# Сборка мода для меню WildWare. Запускать в Termux: bash setup.sh
set -e
mkdir -p ~/noomi
cp "$(dirname "$0")/mod.js" ~/noomi/mod.js
cd ~/noomi
[ -d node_modules/frida-il2cpp-bridge ] || npm install frida-il2cpp-bridge
command -v esbuild >/dev/null || pkg install -y esbuild
esbuild mod.js --bundle --format=iife --platform=neutral --main-fields=module,main --target=es2020 --outfile=_mod.js
su -c "cp /data/data/com.termux/files/home/noomi/_mod.js /data/local/tmp/noomi_mod.js && chmod 644 /data/local/tmp/noomi_mod.js"
su -c "[ -x /data/local/tmp/frida-inject ]" && echo "✅ frida-inject на месте" || echo "⚠ Нет /data/local/tmp/frida-inject"
echo "✅ Мод собран. Открывай WildWare → Home → Подключение → Запустить"
