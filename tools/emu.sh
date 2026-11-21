#!/bin/bash
# Емулятор Android для перевірки FT8UA без телефона (Linux, KVM). Профіль — 2-й аргумент (типово potuzhnyi).
#   tools/emu.sh start [профіль] — запустити AVD (NOWIN=1 — без вікна), дочекатися завантаження
#   tools/emu.sh apk             — зібрати APK тестовим ключем, встановити, запустити, порт ПК 7062 → 7052
#   tools/emu.sh test [профіль]  — димова перевірка: версія, захист Host, усі вкладки, падіння; скріни в $OUT
#   tools/emu.sh bench [профіль] — тестовий ефір: час декодування, декоди, пам'ять; QSO=N — ще N QSO автопілотом
#   tools/emu.sh all             — усі профілі по черзі: start, apk, test, bench, stop
#   tools/emu.sh stop            — закрити емулятор
# Профілі (17.11.2026):   AVD             Android  ядра  ОЗП   CPU ПК (systemd-run CPUQuota)
#   slabkyi               ft8ua_slabkyi   8.0      4     2 ГБ  150 % (≈ 1,5 ядра ПК — дешевий телефон)
#   serednii              ft8ua_serednii  11       4     4 ГБ  400 % (графіку емулятор малює процесором — 1080p дорожчий)
#   potuzhnyi             ft8ua34         14       8     8 ГБ  без обмеження
# SDK у ~/Android/Sdk (cmdline-tools, platform-tools, emulator, system-images android-26/30/34 google_apis x86_64).
# Ключ ~/.android/ft8ua_emu.jks — ЛИШЕ для емулятора (пароль — загальновідомий тестовий «android»);
# APK з ним не роздавати: на телефон автора він не встане поверх справжнього підпису.
set -e
# Лише емулятор: adb завжди з -s emulator-<порт>, щоб ніколи не зачепити телефон автора (19.11: без -s скрипт пішов на S24).
EP=${EPORT:-5554}; SDK=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}; A="$SDK/platform-tools/adb -s emulator-$EP"
R=$(cd "$(dirname "$0")/.." && pwd); OUT=${OUT:-/tmp/ft8ua_emu}; APK=$HOME/Android/FT8UA-EMULATOR-ONLY.apk
KS=$HOME/.android/ft8ua_emu.jks; U=http://127.0.0.1:7062
P=${2:-${PROF:-potuzhnyi}}
case "$P" in
    slabkyi) AVD=ft8ua_slabkyi; Q=150% ;;
    serednii) AVD=ft8ua_serednii; Q=400% ;;
    potuzhnyi) AVD=ft8ua34; Q= ;;
    *) echo "невідомий профіль: $P (slabkyi | serednii | potuzhnyi)"; exit 1 ;;
esac
booted() { [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; }
api() { curl -s -m5 "$U/api/cmd?$1" >/dev/null; }
case "$1" in
start)
    booted && { echo "емулятор уже працює"; exit 0; }
    W=; [ -n "$NOWIN" ] && W=-no-window
    LIM=; [ -n "$Q" ] && LIM="systemd-run --user --scope -q -p CPUQuota=$Q"
    nohup $LIM "$SDK/emulator/emulator" -avd "$AVD" -port $EP $W -no-snapshot -no-boot-anim -gpu ${GPU:-swiftshader_indirect} >/tmp/ft8ua_emu.log 2>&1 &
    $A wait-for-device; for i in $(seq 240); do booted && break; sleep 2; done
    booted && echo "емулятор $P ($AVD) готовий" || { echo "ПОМИЛКА: не завантажився (див. /tmp/ft8ua_emu.log)"; exit 1; } ;;
apk)
    [ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -storetype PKCS12 -alias ua -keyalg RSA -keysize 2048 -validity 3650 \
        -storepass android -keypass android -dname "CN=FT8UA emulator only" >/dev/null 2>&1
    [ -n "$NOBUILD" ] && [ -f "$APK" ] || {
        FT8UA_TOOLS=${FT8UA_TOOLS:-$HOME/projects/tools} FT8UA_KS=$KS FT8UA_KS_PASS=android bash "$R/android/app/build.sh" >/tmp/ft8ua_emu_apk.log 2>&1 \
            || { tail -5 /tmp/ft8ua_emu_apk.log; exit 1; }
        mv "$R"/android/app/out/signed/*.apk "$APK"; rm -f "$R"/android/app/out/signed/*.idsig; }
    R=$($A install -r -g "$APK" 2>&1 | tail -1); echo "$R"
    case "$R" in *Success*) ;; *) echo "✗ не встановлено (інший підпис? — $A uninstall ua.ft8ua і повторити)"; exit 1 ;; esac # 19.11: раніше писало «встановлено» й при відмові
    $A shell dumpsys deviceidle whitelist +ua.ft8ua >/dev/null 2>&1 || true # без діалогу «працювати у фоні»
    $A shell am start -n ua.ft8ua/.android.MainActivity >/dev/null; $A forward tcp:7062 tcp:7052 >/dev/null
    for i in $(seq 60); do curl -s -m2 -o /dev/null $U/api/state && break; sleep 1; done; echo "встановлено: $APK" ;;
test)
    mkdir -p "$OUT/$P"; F=0; $A logcat -b crash -c
    v=$(curl -s -m5 $U/api/state | grep -o '"ver":"[^"]*"' | head -1); want="\"ver\":\"$(head -1 "$R/VERSION" | tr -d "\r ")\""
    [ "$v" = "$want" ] && echo "✓ версія $v" || { echo "✗ версія: $v ≠ $want"; F=1; }
    c=$(curl -s -o /dev/null -w '%{http_code}' -H 'Host: evil.tld' $U/api/state)
    [ "$c" = 403 ] && echo "✓ чужий Host → 403" || { echo "✗ чужий Host → $c"; F=1; }
    # вкладки — нижній рядок вікна застосунку: 6 рівних частин по ширині, ~40 dp над низом вікна
    wh=$($A shell wm size | tail -1 | grep -o '[0-9]*x[0-9]*'); w=${wh%x*}; d=$($A shell wm density | tail -1 | grep -o '[0-9]*$')
    nb=$($A shell "dumpsys window windows | grep -A30 'Window{.*NavigationBar' | grep -o 'mFrame=\[[0-9]*,[0-9]*\]' | head -1" | grep -o ',[0-9]*' | tr -d , || true) # верх панелі навігації
    [ -n "$nb" ] || nb=${wh#*x}
    y=$((nb - 40 * d / 160))
    $A shell input tap $((w * 40 / 100)) $((${wh#*x} * 587 / 1000)); sleep 1 # «Пізніше» у вікні VOX (якщо є; «Встановлено» не натискаємо)
    for i in 0 1 2 3 4 5; do $A shell input tap $((w * (2 * i + 1) / 12)) $y; sleep ${TABW:-3}; $A exec-out screencap -p >"$OUT/$P/tab$i.png"; done
    $A shell input tap $((w / 12)) $y
    a=$($A logcat -d | grep -c 'ANR in ua.ft8ua' || true)
    [ "$a" = 0 ] && echo "✓ зависань (ANR) немає" || { echo "✗ ANR: $a"; F=1; }
    n=$($A logcat -b crash -d | grep -c 'ua.ft8ua' || true)
    [ "$n" = 0 ] && echo "✓ падінь немає" || { echo "✗ падіння: $n (adb logcat -b crash -d)"; F=1; }
    $A shell pidof ua.ft8ua >/dev/null && echo "✓ процес живий" || { echo "✗ процес зник"; F=1; }
    echo "скріни: $OUT/$P/tab0..5.png"; [ $F = 0 ] && echo "ЕМУЛЯТОР $P: УСЕ ЗЕЛЕНЕ" || { echo "ЕМУЛЯТОР $P: Є ПОМИЛКИ"; exit 1; } ;;
bench)
    api 'c=set&k=x.call&v=UT0TST'; api 'c=set&k=x.grid&v=KO50'; api 'c=set&k=x.dev&v=1'
    [ -n "$QSO" ] && { api "c=vox&b=$(curl -s $U/api/state | grep -o '"bandHz":[0-9]*' | grep -o '[0-9]*$')"; api 'c=auto&v=1'; }
    python3 - "$U" "${QSO:-0}" "$P" <<'EOF'
import json, sys, time, urllib.request
U, want, prof = sys.argv[1], int(sys.argv[2]), sys.argv[3]
def st():
    try: return json.load(urllib.request.urlopen(U + "/api/state", timeout=5))
    except Exception: return None
dec, nd, t0, last, on, mx, q0, auto_off = [], [], time.time(), None, None, 0.0, None, False
seen = None
while time.time() - t0 < (90 if want == 0 else 120 + want * 150):
    s = st()
    if not s: time.sleep(1); continue
    if q0 is None: q0 = s.get("qs", 0)
    if s.get("decMs") and s.get("utc", 0) // 15000 != seen:
        seen = s["utc"] // 15000
        if time.time() - t0 > 20: dec.append(s["decMs"]); nd.append(s.get("ndec", 0))
    tx = s.get("tx")
    if tx != last:
        if tx: on = time.time()
        elif on: mx = max(mx, time.time() - on)
        last = tx
    if want and not s.get("auto"): auto_off = True; break
    if want and s.get("qs", 0) - q0 >= want: break
    time.sleep(0.25)
dec.sort()
print("%s: декодування %s мс (медіана %s, макс %s), декодів за цикл %s" % (prof, dec, dec[len(dec)//2] if dec else "-", max(dec) if dec else "-", nd))
if want: print("%s: QSO +%d з %d, найдовша TX %.1f с%s" % (prof, s.get("qs", 0) - q0, want, mx, ", АВТО ВИМКНУЛОСЬ" if auto_off else ""))
EOF
    [ -n "$QSO" ] && api 'c=auto&v=0'
    m=$($A shell dumpsys meminfo ua.ft8ua | grep -m1 -E '^ *TOTAL' | grep -oE '[0-9]+' | head -1)
    echo "$P: пам'ять (PSS) $((${m:-0} / 1024)) МБ; прибирань пам'яті (GC) у буфері logcat — $($A logcat -d | grep -c 'GC freed' || true)" ;;
all)
    for p in slabkyi serednii potuzhnyi; do
        "$0" start $p && NOBUILD=$NOBUILD "$0" apk $p && "$0" test $p || true
        "$0" bench $p || true
        "$0" stop $p; sleep 5; NOBUILD=1
    done ;;
stop) $A emu kill >/dev/null 2>&1 && echo "емулятор закрито"; for i in $(seq 20); do pgrep -f 'qemu-system.*' >/dev/null || break; sleep 1; done ;;
*) sed -n 2,8p "$0"; exit 1 ;;
esac
