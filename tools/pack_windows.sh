#!/bin/bash
# Установник FT8UA для Windows x64, збирається на Linux: jar (desk/build.sh) + мінімальна Java (jlink з Temurin для Windows) → NSIS.
# Потрібно: makensis (sudo apt install nsis), curl, unzip, sha256sum, python3.
#   tools/pack_windows.sh            — зібрати jar (лише з дозволу автора) і установник
#   NOBUILD=1 tools/pack_windows.sh  — узяти вже зібраний desk/out/ft8ua.jar (версія в ньому має збігатися з VERSION)
# Вихід: $OUT (типово desk/out/windows)/FT8UA-<версія>-setup.exe — ОДИН файл для користувачів (Program Files, UAC, тихо: /S)
#        і FT8UA-<версія>-windows-setup.zip — той самий установник у zip (для сторінки завантаження).
# Без підпису коду (ключа немає) — SmartScreen попередить.
# Temurin з api.adoptium.net: jmods для Windows + JDK для Linux того самого випуску (jlink має бути тієї ж версії, що й jmods;
# з JDK 24 jmods у самому JDK немає — окремий пакет), перевірка SHA-256, кеш ~/.cache/ft8ua/. Інший випуск: FT8UA_JDK_REL=jdk-25.0.5+8.
set -eu
R=$(cd "$(dirname "$0")/.." && pwd); cd "$R"
V=$(sed -n 1p VERSION | tr -d "\r "); CODE=$(sed -n 2p VERSION | tr -d "\r ")
OUT=${OUT:-$R/desk/out/windows}; C=${FT8UA_CACHE:-$HOME/.cache/ft8ua}; mkdir -p "$C"
command -v makensis > /dev/null || { echo "ПОМИЛКА: немає makensis — sudo apt install nsis"; exit 1; }

if [ "${NOBUILD:-0}" = 1 ]; then
  jv=$(unzip -p desk/out/ft8ua.jar META-INF/MANIFEST.MF 2>/dev/null | sed -n 's/^Implementation-Version: *//p' | tr -d '\r ')
  [ "$jv" = "$V" ] || { echo "ПОМИЛКА: desk/out/ft8ua.jar версії '${jv:-?}', а VERSION — $V (зберіть без NOBUILD=1)"; exit 1; }
else
  bash desk/build.sh
fi

# Temurin: <os> <jdk|jmods> → тека розпакованого пакета в кеші
jdk() {
  local os=$1 it=$2 q url sum name rel d
  if [ -n "${FT8UA_JDK_REL:-}" ]; then
    q="https://api.adoptium.net/v3/assets/release_name/eclipse/$(python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.argv[1]))' "$FT8UA_JDK_REL")?os=$os&architecture=x64&image_type=$it"
  else
    q="https://api.adoptium.net/v3/assets/latest/25/hotspot?os=$os&architecture=x64&image_type=$it&vendor=eclipse"
  fi
  read -r rel name sum url < <(curl -fsSL "$q" | python3 -c '
import json,sys
a=json.load(sys.stdin); a=a if isinstance(a,list) else [a]
for x in a:
    for b in (x.get("binaries") or [x.get("binary")]):
        p=b["package"]; print(x["release_name"], p["name"], p["checksum"], p["link"]); sys.exit()')
  d=$C/temurin-$os-$it-$rel
  if [ ! -d "$d" ]; then
    [ -f "$C/$name" ] && echo "$sum  $C/$name" | sha256sum -c --quiet 2>/dev/null || { echo "Завантажую $name…" >&2; curl -fsSL -o "$C/$name" "$url"; }
    echo "$sum  $C/$name" | sha256sum -c --quiet || { echo "ПОМИЛКА: SHA-256 $name не збігається" >&2; rm -f "$C/$name"; exit 1; }
    rm -rf "$d.tmp"; mkdir -p "$d.tmp"
    case $name in *.zip) unzip -q "$C/$name" -d "$d.tmp" ;; *) tar -C "$d.tmp" -xzf "$C/$name" ;; esac
    mv "$d.tmp"/*/ "$d"; rm -rf "$d.tmp"  # у архіві одна тека верхнього рівня
  fi
  echo "$d"
}
WM=$(jdk windows jmods); LJ=$(jdk linux jdk)
[ -f "$WM/java.base.jmod" ] || { echo "ПОМИЛКА: у $WM немає java.base.jmod"; exit 1; }

S=$OUT/stage; rm -rf "$OUT"; mkdir -p "$S"
cp desk/out/ft8ua.jar "$S/"; cp -r desk/out/lib "$S/lib"; cp desk/res/ft8ua.ico "$S/"
# В15: webview.dll — у теку програми (Program Files, запис лише адміністратору); avaje бере наявний файл з робочої теки
unzip -p "$S"/lib/avaje-webview-*.jar io/avaje/webview/nativelib/windows_nt/x86_64/webview.dll > "$S/webview.dll"
[ -s "$S/webview.dll" ] || { echo "ПОМИЛКА: немає webview.dll в avaje-webview"; exit 1; }
# модулі — як у pack_linux.sh; jlink з Linux-JDK того самого випуску, jmods — віндові
"$LJ/bin/jlink" --module-path "$WM" \
  --add-modules java.base,java.datatransfer,java.xml,java.prefs,java.desktop,java.logging,java.management,java.security.sasl,java.naming,java.net.http,java.sql,jdk.crypto.ec,jdk.unsupported \
  --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output "$S/runtime"
[ -f "$S/runtime/bin/javaw.exe" ] || { echo "ПОМИЛКА: jlink не дав Windows-runtime"; exit 1; }
cp "$S/runtime/bin/javaw.exe" "$S/runtime/bin/FT8UA.exe"  # той самий запускач Java під іменем програми (диспетчер задач, брандмауер)
python3 "$R/tools/exe_rename.py" "$S/runtime/bin/FT8UA.exe" "$V" || exit 1  # 21.11: сповіщення Windows підписані «FT8UA», не «OpenJDK Platform binary»

# VIProductVersion — лише числа: 2.0.0-test46 / 246 → 2.0.0.246
NV=$(echo "$V" | grep -o '^[0-9]*\.[0-9]*\.[0-9]*').$CODE
SZ=$(du -sk "$S" | cut -f1)
makensis -V2 -INPUTCHARSET UTF8 -DVER="$V" -DNVER="$NV" -DSTAGE="$S" -DSIZEKB="$SZ" \
  -DOUTFILE="$OUT/FT8UA-$V-setup.exe" desk/win/ft8ua.nsi
# 18.11 (автор): zip лише з установником (браузери й пошта легше пропускають zip, ніж .exe); переносний zip з FT8UA.cmd — не робимо
rm -f "$OUT/FT8UA-$V-windows-x64.zip" "$OUT/FT8UA-$V-windows-setup.zip"
(cd "$OUT" && zip -q -9 "FT8UA-$V-windows-setup.zip" "FT8UA-$V-setup.exe")
rm -rf "$S"
ls -la "$OUT"/FT8UA-"$V"-* | awk '{print $5, $9}'
