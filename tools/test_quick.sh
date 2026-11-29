#!/bin/bash
# FT8UA 2.0: ШВИДКИЙ набір перед збіркою (≈3–5 хв). Без 1.0 і без файлів поза репозиторієм.
# Компіляція всіх оболонок (ядро Java 8, ПК, Android — лише javac проти android.jar, БЕЗ збірки APK),
# ядро, CAT проти еталонів, ефір двох станцій, програма цілком, екран на справжніх даних (384 і 1400 px), без лямбд.
# Android: android.jar з $ANDROID_JAR або $FT8UA_TOOLS/aosp/android-33/android.jar (немає — крок пропущено з попередженням).
# tools/test_quick.sh [--no-ui]   Код виходу 0 — усе зелене.
set -u
V=$(cd "$(dirname "$0")/.." && pwd); . "$V/tools/env.sh"
fail=0; T0=$(date +%s)
step() { echo; echo "=== $1"; }
bad() { echo "✗ $1"; fail=1; }
run() { # run <мітка-фільтр> <клас і аргументи…>: показує підсумковий рядок, код — за процесом
  local f=$1; shift
  timeout 300 "$J/java" -Dstdout.encoding=UTF-8 -cp "$V/cls:$V/tcls:$SQ" "$@" > "$V/tcls/out.txt" 2>&1; local r=$?
  grep -v "Picked\|WARNING" "$V/tcls/out.txt" | grep -E "✗|$f" | head -20
  [ $r = 0 ] || bad "$* (код $r)"
}

step "Компіляція: ядро (Java 8), ретранслятор, ПК, тести"
rm -rf "$V/cls" "$V/tcls" "$V/ocls"; mkdir -p "$V/cls" "$V/tcls"
"$J/javac" --release 8 -encoding UTF-8 -Xlint:-options -nowarn -d "$V/cls" $(find "$V/core/src" -name '*.java') 2>&1 | grep -v "Picked\|Note"
[ -f "$V/cls/ua/ft8ua/core/App.class" ] && echo "Ядро: OK" || { echo "✗ ядро не компілюється"; exit 1; }
"$J/javac" --release 8 -encoding UTF-8 -Xlint:-options -nowarn -cp "$V/cls:$SQ" -d "$V/cls" $(find "$V/relay/src" -name '*.java') "$V/desk/src/ua/ft8ua/desk/JdbcDb.java" "$V/desk/src/ua/ft8ua/desk/DeskSound.java" 2>&1 | grep -v "Picked\|Note"
build_ui && echo "Оболонка ПК (Windows/Linux): OK" || bad "оболонка ПК не компілюється (потрібен JDK 25 для avaje-webview)"
AJ=${ANDROID_JAR:-${FT8UA_TOOLS:-$V/../tools}/aosp/android-33/android.jar}
if [ -f "$AJ" ]; then
  rm -rf "$V/acls"; mkdir -p "$V/acls"
  "$J/javac" --release 8 -encoding UTF-8 -Xlint:-options -nowarn -cp "$AJ:$V/lib/usbserial/usb-serial-for-android-3.8.1.jar" -d "$V/acls" $(find "$V/core/src" "$V/android/app/src" -name '*.java') 2>&1 | grep -v "Picked\|Note"
  [ -f "$V/acls/ua/ft8ua/android/Ft8Service.class" ] && echo "Оболонка Android (javac, без APK): OK" || bad "оболонка Android не компілюється"
  rm -rf "$V/acls"
else echo "⚠ Android пропущено: немає android.jar (задайте ANDROID_JAR або FT8UA_TOOLS)"; fi
"$J/javac" -encoding UTF-8 -nowarn -cp "$V/cls" -d "$V/tcls" $(ls "$V"/test/*.java | grep -v "DecParity\|DecoderBench\|/Golden.java\|RoundTrip\|Dump") 2>&1 | grep -v "Picked\|Note"
[ -f "$V/tcls/CoreTest.class" ] || { echo "✗ тести не компілюються"; exit 1; }
mkdir -p "$V/ocls" && "$J/javac" -encoding UTF-8 -nowarn -cp "$V/cls:$V/lib/jSerialComm-2.11.4.jar" -d "$V/ocls" "$V"/desk/src/ua/ft8ua/desk/{DeskOmni,DeskSerial,WinLook}.java "$V/test/desk/DeskOmniTest.java" "$V/test/desk/DeskRigctlTest.java" 2>&1 | grep -v "Picked\|Note"; cp "$V/desk/res/ft8ua_omnirig.ps1" "$V/ocls/"  # 0.1.7: OmniRig (міст — імітація)

step "Версія: одна для всіх платформ (VERSION → ядро, Android), примітки до випуску"
"$V/tools/version.sh" || bad "версія різна на платформах (tools/version.sh apply)"
if [ -f "$V/docs/pravky.md" ]; then "$V/tools/version.sh" notes HEAD > /dev/null 2>&1 && echo "Примітки з pravky.md: OK" || bad "tools/version.sh notes"; else echo "Примітки: немає docs/pravky.md (публічна копія) — пропущено"; fi

step "Без лямбд і посилань на методи (ядро й Android)"
if grep -rnE "\) ->|\(\) ->|[a-z] -> |[A-Za-z]::[a-z]" "$V/core/src" "$V/android/app/src" 2>/dev/null | grep -vE "^[^:]*:[0-9]+:\s*(//|/?\*)" | grep -vE "\"[^\"]*(->|::)[^\"]*\""; then bad "знайдено лямбду / посилання на метод"; else echo "ЛЯМБД НЕМАЄ"; fi

step "Розмір ядра: файл ≤ 600 рядків, метод ≤ 120 (поточні великі — стеля tools/size_gate.txt, декодер — поза воротами)"
python3 "$V/tools/size_gate.py" || bad "завеликий файл або метод ядра (tools/size_gate.py)"
node "$V/tools/web_gate.js" || bad "екран: JS не розбирається або мінімізовані рядки (tools/web_gate.js)"

step "Попередження компілятора: javac -Xlint:all без -nowarn, поріг tools/lint_max.txt (мета 0)"
bash "$V/tools/lint_gate.sh" || bad "нові попередження компілятора (tools/lint_gate.sh --list)"
step "Тексти: без порівнянь з іншими програмами й інструкцій під окремі моделі (AGENTS.md п. 9)"
bash "$V/tools/text_gate.sh" || bad "тексти для користувача (tools/text_gate.sh)"

step "Порожні catch: лише очевидні або з поясненням, решта — Report.err (код 10/10, K3)"
python3 "$V/tools/catch_gate.py" || bad "непояснений порожній catch"

step "Потоки ядра — лише через фабрику Bg (код 10/10, K4; декодер, Station і сервери web/ — свої)"
if grep -rn "new Thread(" "$V/core/src" | grep -vE "/(Bg|Ft8Wsjt|Ft4Wsjt|Station)\.java:|/web/(LocalServer|RelayClient)\.java:|свідомо поза Bg"; then bad "потік ядра повз Bg.start"; else echo "ПОТОКИ: ЛИШЕ Bg"; fi

step "Ядро: діапазони, цикли, локатор; VOX; PSK; годинник; змагання; стійкість"
run "ЯДРО" CoreTest
run "ПРАВДОПОДІБНІСТЬ" ua.ft8ua.core.PlausibleTest "$V/assets"
run "VOX-ПЕР" ua.ft8ua.core.VoxCheckTest
run "PSK:" PskTest
run "ГОДИННИК" ua.ft8ua.core.ClockTest
run "ОПЦІЇ" ua.ft8ua.core.OptsTableTest
run "ЗМАГАННЯ" ua.ft8ua.core.ContestTest "$V/test/contest"
run "КУДИ ВІДКРИТО" ua.ft8ua.core.OpenNowTest "$V/assets"
run "СИГНАЛ TX" ua.ft8ua.core.TxSignalTest
run "ЕТАП 4" ua.ft8ua.core.Etap4Test
run "Перевірено рядків" Robust

step "CAT: команди і розбір проти еталонів (test/cat), сторожа CAT"
run "CAT" CatTest "$V/test/cat/cat_cmds.txt"
run "CAT-РОЗБІР" CatParseTest "$V/test/cat/cat_parse.txt"
run "СТОРОЖА" ua.ft8ua.core.CatGuardTest
run "БАЗА ПК" JdbcDbTest
run "ЗВУК-ТАЙМАУТ" ua.ft8ua.desk.DeskSoundTest
o=$(timeout 120 "$J/java" --enable-native-access=ALL-UNNAMED -cp "$V/ocls:$V/cls:$V/lib/jSerialComm-2.11.4.jar" ua.ft8ua.desk.DeskOmniTest fake "$V/test/cat/fake_omnirig.py" 2>&1) || bad "OmniRig (міст)"; echo "$o" | grep -E "✗|OMNIRIG"
o=$(timeout 180 bash "$V/test/cat/run_rigctld.sh" "$V/cls" "$V/ocls" "$V/lib/jSerialComm-2.11.4.jar" "$J/java" 2>&1); r=$?; echo "$o" | grep -E "✗|RIGCTLD|rigctld"; [ $r = 0 ] || [ $r = 2 ] || bad "rigctld (Hamlib)"  # 0.1.7: справжній rigctld; немає Hamlib — пропущено
run "ІНСТРУМЕНТИ" ua.ft8ua.core.WebMoreTest
run "КОМАНДИ" ua.ft8ua.core.CommandsGoldenTest "$V/test/cmd/commands_golden.txt"

step "QSO: сценарії, стрес, ефір двох станцій (FT8/FT4), програма цілком, віддалений доступ"
run "СЦЕНАРІЇ" QsoSim
run "АВТОПІЛОТ" AutopilotTest
run "ВІЛЬНА ЧАСТОТА" ua.ft8ua.core.FreeFreqTest
run "ПРИЙОМ ВІД 100 ГЦ" ua.ft8ua.core.RxLoTest
run "ЯК ТЕБЕ ЧУЮТЬ" ua.ft8ua.core.HeardWeakTest
run "СТРЕС" QsoStress 7 3000 0.3
run "ЕФІР" AirSim ft8 0
run "ЕФІР" AirSim ft4 400
rm -rf "$V/apptest"; run "ПРОГРАМА" AppTest "$V/apptest" "$V/assets" "$V/web"
run "ДОСТУП" RemoteTest
run "РЕТРАНСЛЯТОР" RelayLoginTest
run "ЛІМІТИ" RelayRateTest
run "МЕРЕЖА І ВХОДИ" ua.ft8ua.core.NetRobustTest
run "АВТООНОВЛЕННЯ" ua.ft8ua.core.UpdateTest
run "ЗВІТ-АРХІВ" ua.ft8ua.core.ReportTest "$V"
run "ПОТОКИ" ua.ft8ua.core.ThreadsTest
run "РІШЕННЯ АВТОРА" ua.ft8ua.core.AuthorDecisionsTest
run "QRZ FETCH" ua.ft8ua.core.QrzFetchTest

if [ "${1:-}" != "--no-ui" ]; then
  step "Екран на знімку справжніх даних (телефон 384 px і ПК 1400 px): вміст, не лише «без помилок»"
  (cd "$V/test/ui" && timeout 300 node realdata.js 2>&1 | grep -E "FAIL|СПРАВЖНІ"; exit ${PIPESTATUS[0]}) || bad "realdata.js"
  step "Чужий текст (ефір, журнал, PSK, QRZ) не виконується: шкідливі рядки в знімку даних, обидва розміри"
  (cd "$V/test/ui" && timeout 300 node xss.js 2>&1 | grep -E "FAIL|XSS"; exit ${PIPESTATUS[0]}) || bad "xss.js"
  step "К1: станції на спільному домені ретранслятора ізольовані (сесія в шляху, справжній Chromium)"
  (cd "$V/test/ui" && timeout 120 node relay_iso.js "$J/java" "$V/cls:$V/tcls:$SQ" 2>&1 | grep -E "✗|ІЗОЛЯЦІЯ"; exit ${PIPESTATUS[0]}) || bad "relay_iso.js"
  step "Екран 2.0 на живому ядрі (ПК без вікна): усі вікна, Шек/Поле, англійська"
  timeout 400 bash "$V/test/ui/run_ua2tour.sh" 2>&1 | grep -E "^FAIL|УСЕ ЗЕЛЕНЕ|ПРОВАЛЕНО"; [ "${PIPESTATUS[0]}" = 0 ] || bad "ua2tour"
  step "eQSL як людина (живе ядро, QRZ-мок, пошта-заглушка): журнал → QSL → «Надіслати на пошту» → тост, «QSL ✉» (384 і 1400), «Вже надіслано», підтвердження повтору, масове"
  timeout 400 bash "$V/test/ui/run_eqsl.sh" 2>&1 | grep -E "^FAIL|УСЕ ЗЕЛЕНЕ|ПРОВАЛЕНО"; [ "${PIPESTATUS[0]}" = 0 ] || bad "eqsl"
fi
echo; echo "Час: $(( $(date +%s) - T0 )) с"
[ $fail = 0 ] && echo "FT8UA 2.0: ШВИДКИЙ НАБІР — УСЕ ЗЕЛЕНЕ" || echo "FT8UA 2.0: ШВИДКИЙ НАБІР — Є ПОМИЛКИ"
exit $fail
