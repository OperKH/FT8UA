#!/bin/bash
# Пакет FT8UA для macOS (запускати НА macOS: jpackage не збирає під іншу ОС; GitHub Actions — .github/workflows/macos.yml).
#   JDK=<JDK 25> bash tools/pack_mac.sh  →  desk/out/mac/FT8UA-<версія>-macos-<arm64|x64>.dmg
# Без підпису Apple (альфа): ad-hoc підпис; перший запуск — Системні параметри → Конфіденційність і безпека → «Все одно відкрити».
# -XstartOnFirstThread: вікно (avaje-webview, Cocoa) — лише в головному потоці; java.awt.headless: AWT не перехоплює головний потік.
set -e
R=$(cd "$(dirname "$0")/.." && pwd); cd "$R"
[ "$(uname)" = Darwin ] || { echo "ПОМИЛКА: лише на macOS"; exit 1; }
J=${JDK:-${JAVA_HOME:?JDK або JAVA_HOME}}
V=$(sed -n 1p VERSION | tr -d "\r "); A=$(uname -m); [ "$A" = x86_64 ] && A=x64
OUT=${OUT:-$R/desk/out/mac}; T=$OUT/tmp
JDK="$J" bash desk/build.sh
rm -rf "$OUT"; mkdir -p "$T/in" "$T/icon.iconset"
cp desk/out/ft8ua.jar "$T/in/"; cp -r desk/out/lib "$T/in/lib"
# значок .icns з 256-піксельного PNG
for s in 16 32 64 128 256 512; do
  sips -z $s $s desk/linux/ft8ua.png --out "$T/icon.iconset/icon_${s}x${s}.png" > /dev/null
  h=$((s * 2)); [ $h -le 512 ] && sips -z $h $h desk/linux/ft8ua.png --out "$T/icon.iconset/icon_${s}x${s}@2x.png" > /dev/null
done
iconutil -c icns "$T/icon.iconset" -o "$T/FT8UA.icns"
# jpackage приймає лише N.N.N (і перше число > 0) — версія пакета 1.<x>.<y>, показана версія — з VERSION у програмі
PV="1.$(echo "$V" | cut -d. -f2-3)"
"$J/bin/jpackage" --type app-image --name FT8UA --app-version "$PV" --input "$T/in" --main-jar ft8ua.jar \
  --main-class ua.ft8ua.desk.DeskMain --icon "$T/FT8UA.icns" --dest "$T/app" \
  --java-options "-XstartOnFirstThread -Djava.awt.headless=true --enable-native-access=ALL-UNNAMED" \
  --add-modules java.base,java.datatransfer,java.xml,java.prefs,java.desktop,java.logging,java.management,java.security.sasl,java.naming,java.net.http,java.sql,jdk.crypto.ec,jdk.unsupported \
  --mac-package-identifier org.uaro.ft8ua --mac-package-name FT8UA
APP="$T/app/FT8UA.app"; PL="$APP/Contents/Info.plist"
M="FT8UA приймає звук з трансивера (вхід звукової карти) для розшифровки FT8/FT4."
/usr/libexec/PlistBuddy -c "Set :NSMicrophoneUsageDescription $M" "$PL" 2>/dev/null || /usr/libexec/PlistBuddy -c "Add :NSMicrophoneUsageDescription string $M" "$PL"  # jpackage уже додає типовий
/usr/libexec/PlistBuddy -c "Set :LSMinimumSystemVersion 12.0" "$PL" 2>/dev/null || /usr/libexec/PlistBuddy -c "Add :LSMinimumSystemVersion string 12.0" "$PL"  # jpackage уже ставить 10.11 — Add мовчки не спрацьовував
/usr/libexec/PlistBuddy -c "Set :CFBundleShortVersionString $V" "$PL"   # показувати 0.x.y, а не 1.x.y пакета
/usr/libexec/PlistBuddy -c "Add :LSAppNapIsDisabled bool true" "$PL"   # фонове вікно не сповільнювати (таймери передачі)
codesign --force --deep --sign - "$APP"   # ad-hoc: Apple Silicon без підпису взагалі не запускає
codesign --verify --deep "$APP"
mkdir -p "$T/dmg" && cp -R "$APP" "$T/dmg/" && ln -s /Applications "$T/dmg/Applications"
sed "s/@VER@/$V/g" desk/mac/README.txt > "$T/dmg/README.txt"
hdiutil create -quiet -volname "FT8UA $V" -srcfolder "$T/dmg" -ov -format UDZO "$OUT/FT8UA-$V-macos-$A.dmg"
rm -rf "$T"
echo "$OUT/FT8UA-$V-macos-$A.dmg"
