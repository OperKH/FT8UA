#!/bin/bash
# FT8UA 2.0 для ПК (Windows/Linux): ядро (Java 8) + оболонка desk → desk/out/ft8ua.jar (+ desk/out/lib/*.jar поруч).
# ЗБИРАТИ ЛИШЕ З ДОЗВОЛУ АВТОРА (правило проєкту). Версія — файл VERSION (tools/version.sh — одна для всіх платформ).
#
#   desk/build.sh            — зібрати jar (лише з дозволу автора)
#   desk/build.sh --check    — лише компіляція в тимчасову теку, без jar (можна будь-коли; так робить test_quick)
#
# Запуск зібраного: java -jar ft8ua.jar (бібліотеки — у lib/ поруч або ../lib/, як у пакеті FT8UA2\app; Class-Path у маніфесті)
#   або, як досі, java -cp "ft8ua.jar;lib/*" ua.ft8ua.desk.DeskMain.
# JDK: тека з javac (JDK 25 — для avaje-webview) — змінна JDK, інакше jdk/jdk-25.0.5+8 у репозиторії або javac з PATH.
set -eu
V=$(cd "$(dirname "$0")/.." && pwd); B=$V/desk
if [ -n "${JDK:-}" ]; then J=$JDK/bin; elif [ -x "$V/jdk/jdk-25.0.5+8/bin/javac" ]; then J=$V/jdk/jdk-25.0.5+8/bin; else J=$(dirname "$(readlink -f "$(command -v javac)")"); fi
LIBS="sqlite-jdbc-3.54.1.0.jar jSerialComm-2.11.4.jar avaje-webview-0.10.jar"
CP=""; for l in $LIBS; do [ -f "$V/lib/$l" ] || { echo "ПОМИЛКА: немає lib/$l"; exit 1; }; CP="$CP${CP:+:}$V/lib/$l"; done
CHECK=0; [ "${1:-}" = "--check" ] && CHECK=1

"$V/tools/version.sh" > /dev/null || { echo "ПОМИЛКА: версія різна на платформах — tools/version.sh"; exit 1; }
C=$(mktemp -d "${TMPDIR:-/tmp}/ft8ua_desk.XXXXXX"); trap 'rm -rf "$C"' EXIT
# ядро — Java 8 (ті самі класи, що в Android); оболонка — без --release (avaje-webview потребує нового JDK)
"$J/javac" --release 8 -encoding UTF-8 -Xlint:-options -nowarn -d "$C" $(find "$V/core/src" -name '*.java') 2>&1 | grep -v "Picked\|^Note" || true
[ -f "$C/ua/ft8ua/core/App.class" ] || { echo "ПОМИЛКА КОМПІЛЯЦІЇ ЯДРА"; exit 1; }
"$J/javac" -encoding UTF-8 -nowarn -cp "$C:$CP" -d "$C" "$B"/src/ua/ft8ua/desk/*.java 2>&1 | grep -v "Picked\|^Note" || true
[ -f "$C/ua/ft8ua/desk/DeskMain.class" ] || { echo "ПОМИЛКА КОМПІЛЯЦІЇ ОБОЛОНКИ ПК"; exit 1; }
if [ $CHECK = 1 ]; then echo "ПК: компіляція OK (jar не збирався)"; exit 0; fi

# спільні файли — лише з репозиторію: assets/ і web/ (єдиний екран ua2.html) → ресурси /web/ у jar
mkdir -p "$C/web" && find "$V/assets" -maxdepth 1 -type f -exec cp {} "$C/web/" \; && cp "$V"/web/* "$C/web/"  # лише файли: assets/logo, assets/tg — джерела, не ресурси
# libwebview.so під webkit2gtk-4.1 (Ubuntu 24.04+) — перекриває старішу з avaje-webview (desk/linux/native/build_webview.sh)
cp -r "$V/desk/linux/native/io" "$C/"
# вікно ПК: значок (Windows) і поведінка програми, а не браузера (Window.deskJs)
cp "$B/res/ft8ua.ico" "$B/res/ft8ua_tray.png" "$B/res/ua2_desk.js" "$B/res/ft8ua_omnirig.ps1" "$C/"
rm -rf "$B/out" && mkdir -p "$B/out/lib"
{ echo "Main-Class: ua.ft8ua.desk.DeskMain"; printf "Class-Path:"; for l in $LIBS; do printf " lib/%s ../lib/%s" "$l" "$l"; done; echo; echo "Implementation-Version: $(sed -n 1p "$V/VERSION" | tr -d '\r ')"; } > "$C/MANIFEST.MF"
(cd "$C" && "$J/jar" cfm "$B/out/ft8ua.jar" MANIFEST.MF ua web io ft8ua.ico ft8ua_tray.png ua2_desk.js ft8ua_omnirig.ps1)
for l in $LIBS; do cp "$V/lib/$l" "$B/out/lib/"; done
ls -la "$B/out/ft8ua.jar"
