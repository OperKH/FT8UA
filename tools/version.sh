#!/bin/bash
# Один номер версії для всіх платформ. Джерело — файл VERSION (рядок 1 — назва, рядок 2 — код для Android).
# З нього: ядро (core/.../Version.java → App.VERSION: екран, звіт, PSK Reporter, Cabrillo, сайт), Android (маніфест і apktool.yml),
# ПК (те саме ядро). Примітки до випуску — з рядків docs/pravky.md, доданих після попередньої версії.
#
#   tools/version.sh                       — показати версію й перевірити, що всюди однакова (код 1 — розбіжність)
#   tools/version.sh set 0.1.0 [код] — нова версія всюди (лише N.N.N, SimVersion) (код типово = попередній + 1) і примітки docs/vypusky/<версія>.md
#   tools/version.sh notes [коміт [попередня]] — примітки до нової версії в stdout (від коміту, де востаннє мінявся VERSION, або від заданого)
# Лише bash, sed, awk, git — працює і в Git Bash на Windows. Збірку НЕ запускає.
set -u
V=$(cd "$(dirname "$0")/.." && pwd)
VF=$V/VERSION; JV=$V/core/src/ua/ft8ua/core/Version.java
MF=$V/android/app/proj/AndroidManifest.xml; AY=$V/android/app/proj/apktool.yml

cur_name() { sed -n 1p "$VF" | tr -d '\r '; }
cur_code() { sed -n 2p "$VF" | tr -d '\r '; }

check() {
  local n c ok=0; n=$(cur_name); c=$(cur_code)
  local jn jc mn mc an ac
  jn=$(sed -n 's/.*String NAME = "\([^"]*\)".*/\1/p' "$JV"); jc=$(sed -n 's/.*int CODE = \([0-9]*\).*/\1/p' "$JV")
  mn=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$MF"); mc=$(sed -n 's/.*android:versionCode="\([0-9]*\)".*/\1/p' "$MF")
  an=$(sed -n "s/.*versionName: '\([^']*\)'.*/\1/p" "$AY"); ac=$(sed -n "s/.*versionCode: '\([0-9]*\)'.*/\1/p" "$AY")
  echo "Версія $n (код $c)"
  for x in "ядро:$jn:$jc" "Android маніфест:$mn:$mc" "apktool.yml:$an:$ac"; do
    IFS=: read -r w xn xc <<< "$x"
    if [ "$xn" = "$n" ] && [ "$xc" = "$c" ]; then echo "  ✓ $w"; else echo "  ✗ $w: $xn ($xc)"; ok=1; fi
  done
  return $ok
}

apply() { # apply <назва> <код>
  local n=$1 c=$2
  printf '%s\n%s\n' "$n" "$c" > "$VF"
  cat > "$JV" <<EOF
package ua.ft8ua.core;

/** Номер версії для всіх платформ. ЗГЕНЕРОВАНО tools/version.sh з файла VERSION — не правити вручну. */
public final class Version {
    private Version() { }
    public static final String NAME = "$n";
    public static final int CODE = $c;
}
EOF
  sed -i "s/android:versionCode=\"[0-9]*\"/android:versionCode=\"$c\"/; s/android:versionName=\"[^\"]*\"/android:versionName=\"$n\"/" "$MF"
  sed -i "s/versionCode: '[0-9]*'/versionCode: '$c'/; s/versionName: '[^']*'/versionName: '$n'/" "$AY"
}

notes() { # notes <нова назва> [від коміту] [назва попередньої]
  local n=$1 base=${2:-} prev=${3:-}
  [ -n "$base" ] || base=$(cd "$V" && git log -1 --format=%H -- VERSION 2>/dev/null)
  [ -n "$base" ] || { echo "Немає попередньої версії в історії VERSION — задайте коміт: tools/version.sh notes <коміт>" >&2; return 1; }
  [ -n "$prev" ] || prev=$(cd "$V" && git show "$base:VERSION" 2>/dev/null | sed -n 1p | tr -d '\r ')
  echo "# FT8UA $n — що нового"
  echo
  echo "Дата: $(date +%d.%m.%Y). Попередня версія: ${prev:-див. журнал правок}. Повний список — docs/pravky.md."
  (cd "$V" && git diff -U100000 "$base" -- docs/pravky.md) | awk '
    /^\+\+\+/ { next }
    /^[ +]## / { h = substr($0, 5); sub(/ *\(Claude Code\)/, "", h); sub(/, не зібрано$/, "", h); pend = h; next }  # найближчий заголовок (і старий, і новий)
    /^\+- / {
      t = substr($0, 4)
      if (t ~ /^Тести/ || t ~ /^Знімки/ || t ~ /^Знайдено швидким/) next   # службове — у повному журналі
      if (pend != "") { print ""; print "## " pend; pend = "" }
      gsub(/\[обидві\] */, "Усі платформи: ", t); gsub(/\[android\] */, "Android: ", t); gsub(/\[win\] */, "ПК: ", t)
      print "- " t
    }'
}

case "${1:-}" in
  "") check ;;
  notes) notes "$(cur_name)" "${2:-}" "${3:-}" ;;
  set)
    n=${2:?"вкажіть номер: tools/version.sh set 0.1.0"}; c=${3:-$(( $(cur_code) + 1 ))}
    [[ $n =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "Номер лише N.N.N (SimVersion, AGENTS.md правило 8): $n"; exit 2; }
    mkdir -p "$V/docs/vypusky"
    notes "$n" > "$V/docs/vypusky/$n.md" || exit 1
    apply "$n" "$c"
    check && echo "Примітки: docs/vypusky/$n.md" ;;
  apply) apply "$(cur_name)" "$(cur_code)"; check ;;  # після ручної правки VERSION
  *) sed -n '2,10p' "$0"; exit 2 ;;
esac
