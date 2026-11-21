#!/bin/bash
# Попередження компілятора (K13): javac -Xlint:all без -nowarn для ядра (Java 8), ретранслятора, ПК і оболонки Android.
# Поріг — tools/lint_max.txt (лише знижувати, мета 0). Більше за поріг — червоне; менше — підказка знизити.
#   tools/lint_gate.sh          — перевірити (код 0 — у межах)
#   tools/lint_gate.sh --list   — показати всі попередження
# Android — проти android.jar з $ANDROID_JAR або $FT8UA_TOOLS (немає — Android пропущено); classfile-шум android.jar не рахується.
set -u
V=$(cd "$(dirname "$0")/.." && pwd); . "$V/tools/env.sh"
MAX=$(grep -v '^#' "$V/tools/lint_max.txt" | head -1 | tr -d '\r ')
T=$(mktemp -d "${TMPDIR:-/tmp}/ft8ua_lint.XXXXXX"); trap 'rm -rf "$T"' EXIT
L="-encoding UTF-8 -Xlint:all,-options,-classfile -Xmaxwarns 10000"
mkdir -p "$T/c" "$T/a"
"$J/javac" --release 8 $L -d "$T/c" $(find "$V/core/src" -name '*.java') > "$T/core.txt" 2>&1
"$J/javac" $L -cp "$T/c:$DL" -d "$T/c" $(find "$V/relay/src" "$V/desk/src" -name '*.java') > "$T/rd.txt" 2>&1
AJ=${ANDROID_JAR:-${FT8UA_TOOLS:-$V/../tools}/aosp/android-33/android.jar}
if [ -f "$AJ" ]; then
  "$J/javac" --release 8 $L -cp "$AJ:$V/lib/usbserial/usb-serial-for-android-3.8.1.jar" -d "$T/a" $(find "$V/core/src" "$V/android/app/src" -name '*.java') 2>&1 | grep -v "^$V/core/\|^core/" > "$T/and.txt"
else echo "  ⚠ Android пропущено: немає android.jar"; : > "$T/and.txt"; fi
cat "$T/core.txt" "$T/rd.txt" "$T/and.txt" | grep "warning:" | sed "s|^$V/||" > "$T/all.txt"
N=$(wc -l < "$T/all.txt" | tr -d ' ')
if [ "${1:-}" = "--list" ]; then cat "$T/all.txt"; fi
sed -E 's/.*warning: \[([a-z-]+)\].*/\1/' "$T/all.txt" | sort | uniq -c | sort -rn | awk '{printf "  %s: %s\n", $2, $1}'
if [ "$N" -gt "$MAX" ]; then
  grep -v "deprecation" "$T/all.txt" | head -20
  echo "ПОПЕРЕДЖЕННЯ: ✗ $N > $MAX (tools/lint_max.txt) — виправте нові (tools/lint_gate.sh --list)"; exit 1
fi
[ "$N" -lt "$MAX" ] && echo "  можна знизити поріг у tools/lint_max.txt: $MAX → $N"
echo "ПОПЕРЕДЖЕННЯ: $N ≤ $MAX — у межах"
