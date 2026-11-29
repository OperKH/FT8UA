#!/bin/bash
# FT8UA — публікація версії на сайті ft8ua.uaro.org.ua одним викликом (запускати на сервері збірки).
#   bash tools/publish_site.sh <тека з файлами> [примітки.md]
# Тека: FT8UA-<версія>.apk, FT8UA-<версія>-setup.exe, FT8UA-<версія>-windows-setup.zip (лише установник), FT8UA-<версія>-linux-x64.tar.gz
# (усі чотири — В17), SHA256SUMS (якщо є — звіряється). Версія і код — з VERSION репозиторію.
# Примітки (Що нового): аргумент, або <тека>/NOTES.md, або розділ «## Що нового» з docs/vypusky/<версія>-storinka.md.
# Що робить: копіює файли на ft8ua-site (ssh-псевдонім; адреса — лише в ~/.ssh/config), публікує автооновлення
# (ua.ft8ua.relay.Updates від імені служби: apk, jar з tar.gz, setup.exe → /update/files/…), кладе zip і tar.gz у
# /var/www/ft8ua/download/files/, генерує сторінку /download/ (tools/site/site_page.py, шаблон tools/site/download.html)
# з latest.txt і файлів, прибирає файли попередніх версій, перевіряє посилання (HTTP 200 і SHA-256).
#   bash tools/publish_site.sh --page-only
# Лише сторінка: генерує й копіює тільки HTML і CSS (/download/index.html, testeram.html, site.css) з поточного latest.txt
# сервера і файлів, що вже лежать у /download/files/. Автооновлення, latest.txt і файли не чіпає; версія — з latest.txt.
# Опис — docs/rozghortannia-relay.md, «Публікація версії».
set -euo pipefail
R=$(cd "$(dirname "$0")/.." && pwd)
PAGE_ONLY=0; if [ "${1:-}" = --page-only ]; then PAGE_ONLY=1; else SRC=$(cd "${1:?тека з файлами або --page-only}" && pwd); fi
H=ft8ua-site
SITE=https://ft8ua.uaro.org.ua
WWW=/var/www/ft8ua/download
UPD=/var/lib/ft8ua-relay/update
SVC=ft8ua
T=$(mktemp -d)
# одне ssh-з'єднання на весь виклик (брандмауер сервера обмежує частоту нових з'єднань ssh)
O=(-o ControlMaster=auto -o "ControlPath=$T/cm" -o ControlPersist=120)
trap 'ssh "${O[@]}" -O exit $H 2>/dev/null; rm -rf "$T"' EXIT
ST=/var/tmp/ft8ua-pub

# 3. сторінки й стиль з latest.txt (той, що віддає сайт): <тека файлів або опис файлів на сервері>
page() {
  ssh "${O[@]}" $H "cat $UPD/latest.txt" > "$T/latest.txt"
  rm -rf "$T/page"; mkdir -p "$T/page"
  python3 "$R/tools/site/site_page.py" "$T/latest.txt" "$1" "$T/page" "$R/docs/vypusky/$V-testeram.md"
  ssh "${O[@]}" $H "rm -rf $ST && mkdir -m 755 $ST"
  scp "${O[@]}" -q "$T/page/"*.html "$T/page/site.css" "$T/page/logo.svg" "$T/page/favicon.ico" "$T/page/apple-touch-icon.png" "$H:$ST/"
  ssh "${O[@]}" $H "cd $ST && for x in *.html site.css logo.svg favicon.ico apple-touch-icon.png; do install -m 644 \$x $WWW/.\$x.new && mv -f $WWW/.\$x.new $WWW/\$x; done
    [ -f testeram.html ] || rm -f $WWW/testeram.html; rm -rf $ST"
}

# 4. перевірка: сторінки й кожне посилання — 200, SHA-256 завантаженого = очікуваному (want <назва>)
check() {
  local ok=1 c u n s
  for u in /download/ /download/site.css /download/logo.svg /download/favicon.ico $( [ -f "$T/page/testeram.html" ] && echo /download/testeram.html ); do
    c=$(curl -s -o /dev/null -w '%{http_code}' "$SITE$u"); echo "$SITE$u — $c"; [ "$c" = 200 ] || ok=0
  done
  for u in $(grep -o 'href="/[^"]*files/[^"]*"' "$T/page/index.html" | cut -d'"' -f2 | sort -u); do
    n=$(basename "$u"); s=$(curl -sf "$SITE$u" | sha256sum | cut -c1-64)
    if [ "$s" = "$(want "$n")" ]; then echo "✓ $u"; else echo "✗ $u (SHA-256 не збігся)"; ok=0; fi
  done
  [ $ok = 1 ]
}

if [ $PAGE_ONLY = 1 ]; then
  V=$(ssh "${O[@]}" $H "sed -n 's/^version=//p' $UPD/latest.txt")
  [[ "$V" =~ ^[0-9A-Za-z.-]+$ ]] || { echo "✗ версія в latest.txt: «$V»"; exit 1; }
  ssh "${O[@]}" $H "cd $WWW/files 2>/dev/null && for x in *; do [ -f \"\$x\" ] && echo \"\$(sha256sum \"\$x\" | cut -c1-64) \$(stat -c %s \"\$x\") \$x\"; done; true" > "$T/files.txt"
  want() { awk -v n="$1" '$3==n{print $1}' "$T/files.txt"
           awk -F= -v n="$1" '$2==n{sub(/\.file$/,"",$1); k=$1".sha256"} k&&$1==k{print $2; exit}' "$T/latest.txt"; }
  page "$T/files.txt"
  check && echo "ГОТОВО (лише сторінка): $SITE/download/ — версія $V" || { echo "✗ ПЕРЕВІРКА НЕ ПРОЙШЛА"; exit 1; }
  exit 0
fi

V=$(sed -n 1p "$R/VERSION"); CODE=$(sed -n 2p "$R/VERSION")
[[ "$V" =~ ^[0-9A-Za-z.-]+$ && "$CODE" =~ ^[0-9]+$ ]] || { echo "✗ VERSION: «$V» «$CODE»"; exit 1; }
f() { [ -f "$SRC/FT8UA-$V$1" ] && echo "FT8UA-$V$1" || true; }
# Windows: setup.exe (автооновлення) + zip лише з установником для сторінки (автор 18.11); переносний zip з FT8UA.cmd не публікуємо
APK=$(f .apk); EXE=$(f -setup.exe); ZIP=$(f -windows-setup.zip); TGZ=$(f -linux-x64.tar.gz); DMG="$(f -macos-arm64.dmg) $(f -macos-x64.dmg)" # macOS — необов'язково, без автооновлення
[ -n "$APK$EXE$ZIP$TGZ" ] || { echo "✗ у $SRC немає файлів FT8UA-$V*"; exit 1; }
# В17: latest.txt (Updates) і /download/files пишуться заново — без повного набору зникли б інші платформи (сторінка й автооновлення).
# Окрема версія для однієї платформи потребує версії на платформу в latest.txt (ретранслятор) — поки відмовляємо.
[ -n "$APK" ] && [ -n "$EXE" ] && [ -n "$ZIP" ] && [ -n "$TGZ" ] || { echo "✗ потрібен повний набір: .apk, -setup.exe, -windows-setup.zip, -linux-x64.tar.gz (інакше з сайту зникнуть інші платформи)"; exit 1; }
echo "Версія $V (код $CODE): ${APK:-—} ${EXE:-—} ${ZIP:-—} ${TGZ:-—}"
if [ -f "$SRC/SHA256SUMS" ]; then (cd "$SRC" && sha256sum --quiet -c --ignore-missing SHA256SUMS) || { echo "✗ SHA256SUMS"; exit 1; }; echo "SHA256SUMS ✓"; fi

# jar для автооновлення ПК (zip/Linux) — з tar.gz, якщо поруч немає FT8UA-<версія>.jar
JAR=$(f .jar)
if [ -z "$JAR" ] && [ -n "$TGZ" ]; then tar xzf "$SRC/$TGZ" -C "$T" FT8UA/ft8ua.jar && mv "$T/FT8UA/ft8ua.jar" "$T/FT8UA-$V.jar"; JAR="FT8UA-$V.jar"; JP="$T/$JAR"
elif [ -n "$JAR" ]; then JP="$SRC/$JAR"; fi

# примітки
NOTES=$T/notes.md
if [ -n "${2:-}" ]; then cp "$2" "$NOTES"
elif [ -f "$SRC/NOTES.md" ]; then cp "$SRC/NOTES.md" "$NOTES"
elif [ -f "$R/docs/vypusky/$V-storinka.md" ]; then
  { echo "# FT8UA $V"; echo; awk '/^## /{p=($0 ~ /^## Що нового/); next} p' "$R/docs/vypusky/$V-storinka.md" | sed '/./,$!d'; } > "$NOTES"
else echo "✗ немає приміток: аргумент, $SRC/NOTES.md або docs/vypusky/$V-storinka.md"; exit 1; fi
[ "$(grep -c '^- ' "$NOTES")" -gt 0 ] || { echo "✗ у примітках немає пунктів"; exit 1; }

# 1. файли на сервер (тимчасова тека, читається службою)
# 29.11: з докачуванням — обрив SSH (повільний канал до сайту) не починає все спочатку: кожен файл доливається з місця обриву,
# до 30 спроб; що вже лежить у теці від попереднього запуску — теж докачується. Цілість — SHA-256 нижче.
ssh "${O[@]}" $H "mkdir -p -m 755 $ST"
UP=(); for x in $APK $EXE $ZIP $TGZ $DMG; do UP+=("$SRC/$x"); done; [ -n "${JP:-}" ] && UP+=("$JP")
KEEP=$(for f in "${UP[@]}" "$NOTES"; do basename "$f"; done | tr '\n' ' ')
ssh "${O[@]}" $H "cd $ST && for f in *; do case \" $KEEP \" in *\" \$f \"*) ;; *) rm -f -- \"\$f\";; esac; done" 2>/dev/null || true
upload() { for f in "${UP[@]}" "$NOTES"; do
  n=$(basename "$f"); want=$(stat -c %s "$f"); k=0
  while :; do
    have=$(ssh "${O[@]}" $H "stat -c %s $ST/$n 2>/dev/null || echo 0" 2>/dev/null) || have=-1
    [ "$have" = "$want" ] && break
    if [ "$have" -gt "$want" ] 2>/dev/null; then ssh "${O[@]}" $H "rm -f $ST/$n"; have=0; fi
    k=$((k + 1)); [ $k -gt 30 ] && { echo "✗ не вдалося залити $n"; exit 1; }
    [ "$have" -ge 0 ] 2>/dev/null && { [ "$have" -gt 0 ] && echo "  $n: докачую з $((have / 1048576)) МБ"; tail -c +$((have + 1)) "$f" | ssh "${O[@]}" $H "cat >> $ST/$n" || sleep 10; } || sleep 10
  done
  echo "  ✓ $n"
done; }
upload
L=$(cd "$SRC" && sha256sum $APK $EXE $ZIP $TGZ $DMG; if [ -n "${JP:-}" ]; then cd "$(dirname "$JP")" && sha256sum "$JAR"; fi)
# 29.11: файл не збігся (після обриву старий запис на сервері міг дописувати паралельно) — лише його заново, один раз
BAD=$(echo "$L" | ssh "${O[@]}" $H "cd $ST && chmod 644 * && sha256sum -c - 2>/dev/null | sed -n 's/: FAILED.*//p'") || true
if [ -n "$BAD" ]; then echo "  пошкоджено: $BAD — заливаю заново"; ssh "${O[@]}" $H "cd $ST && rm -f $BAD"; upload; fi
echo "$L" | ssh "${O[@]}" $H "cd $ST && chmod 644 * && sha256sum --quiet -c -" || { echo "✗ копія на сервері пошкоджена"; exit 1; }
echo "Скопійовано на сервер, SHA-256 ✓"

# 2. автооновлення (apk, jar, setup.exe) + zip/tar.gz для сторінки + прибирання старих версій
A=""; [ -n "$APK" ] && A+=" --apk $ST/$APK"; [ -n "${JP:-}" ] && A+=" --jar $ST/$JAR"; [ -n "$EXE" ] && A+=" --exe $ST/$EXE"
ssh "${O[@]}" $H "set -e
  if [ -n '$A' ]; then sudo -u $SVC java -cp /opt/ft8ua-relay/ft8ua-relay.jar ua.ft8ua.relay.Updates $UPD $V $CODE $A --notes $ST/notes.md > /dev/null; fi
  cd $UPD; for x in FT8UA-*; do grep -qx \"[a-z]*\\.file=\$x\" latest.txt || rm -f \"\$x\"; done
  mkdir -p $WWW/files; chmod 755 /var/www/ft8ua $WWW $WWW/files
  for x in $ZIP $TGZ $DMG; do install -m 644 $ST/\$x $WWW/files/\$x; done
  cd $WWW/files; for x in *; do [ -e \"\$x\" ] || continue; case \" $ZIP $TGZ $DMG \" in *\" \$x \"*) ;; *) rm -f \"\$x\";; esac; done"
echo "Автооновлення: $(ssh "${O[@]}" $H "sed -n 2,3p $UPD/latest.txt | tr '\n' ' '")"

# 3–4. сторінка і перевірка
page "$SRC"
want() { sha256sum "$SRC/$1" | cut -c1-64; }
check && echo "ГОТОВО: $SITE/download/ — версія $V" || { echo "✗ ПЕРЕВІРКА НЕ ПРОЙШЛА"; exit 1; }
