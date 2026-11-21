#!/bin/bash
# K11: замір покриття коду тестами (JaCoCo) — ЛИШЕ ЗВІТ, без порогу (червоним не робить).
# Ганяє тести ядра без екрана (ті самі, що в test_quick, + LogDataTest і FuzzTest) з агентом JaCoCo
# і пише звіт: coverage/html/index.html, coverage/jacoco.csv і підсумок за пакетами в stdout.
# Класи — з tools/test_quick.sh ($V/cls, $V/tcls); якщо їх немає — компілює сам.
# JaCoCo 0.8.14 (EPL-2.0) — з $JACOCO_HOME або завантаження з Maven Central у .cache/ (перевірка SHA-1). Немає мережі — «пропущено».
set -u
V=$(cd "$(dirname "$0")/.." && pwd); . "$V/tools/env.sh"
JV=0.8.14; JSHA=93f2e83229e20e02c556e412b041eff31132e60b
JH=${JACOCO_HOME:-$V/.cache/jacoco-$JV}
if [ ! -f "$JH/lib/jacocoagent.jar" ]; then
  mkdir -p "$V/.cache"; z="$V/.cache/jacoco-$JV.zip"
  curl -sSfL -o "$z" "https://repo1.maven.org/maven2/org/jacoco/jacoco/$JV/jacoco-$JV.zip" 2>/dev/null || { echo "⚠ пропущено: покриття (немає JaCoCo і мережі; JACOCO_HOME=…)"; exit 0; }
  [ "$(sha1sum "$z" | cut -d' ' -f1)" = "$JSHA" ] || { echo "⚠ пропущено: покриття (SHA-1 JaCoCo не збігся)"; rm -f "$z"; exit 0; }
  rm -rf "$JH"; mkdir -p "$JH" && (cd "$JH" && unzip -q "$z" lib/jacocoagent.jar lib/jacococli.jar) || { echo "⚠ пропущено: покриття (unzip)"; exit 0; }
fi
if [ ! -f "$V/tcls/ua/ft8ua/core/LogDataTest.class" ] || [ ! -f "$V/cls/ua/ft8ua/core/App.class" ]; then
  rm -rf "$V/cls" "$V/tcls"; mkdir -p "$V/cls" "$V/tcls"
  "$J/javac" --release 8 -encoding UTF-8 -nowarn -d "$V/cls" $(find "$V/core/src" -name '*.java') 2>&1 | grep -v "Picked\|Note"
  "$J/javac" --release 8 -encoding UTF-8 -nowarn -cp "$V/cls:$SQ" -d "$V/cls" $(find "$V/relay/src" -name '*.java') "$V/desk/src/ua/ft8ua/desk/JdbcDb.java" 2>&1 | grep -v "Picked\|Note"
  "$J/javac" -encoding UTF-8 -nowarn -cp "$V/cls" -d "$V/tcls" $(ls "$V"/test/*.java | grep -v "DecParity\|DecoderBench\|Golden\|RoundTrip\|Dump") 2>&1 | grep -v "Picked\|Note"
fi
O="$V/coverage"; rm -rf "$O"; mkdir -p "$O"
EXEC="$O/jacoco.exec"; W="$O/work"; mkdir -p "$W"
AG="-javaagent:$JH/lib/jacocoagent.jar=destfile=$EXEC,append=true,includes=ua.ft8ua.*"
bad=0
cov() { local name=$1; shift; timeout 600 "$J/java" "$AG" -Dstdout.encoding=UTF-8 -cp "$V/cls:$V/tcls:$SQ" "$@" > "$W/$name.txt" 2>&1 || { bad=$((bad + 1)); echo "  (тест $name під агентом — не зелений; див. $W/$name.txt)"; }; }
echo "Покриття: тести ядра під JaCoCo $JV…"
cov core CoreTest; cov vox ua.ft8ua.core.VoxCheckTest; cov psk PskTest; cov clock ua.ft8ua.core.ClockTest
cov contest ua.ft8ua.core.ContestTest "$V/test/contest"; cov open ua.ft8ua.core.OpenNowTest "$V/assets"; cov tx ua.ft8ua.core.TxSignalTest; cov robust Robust
cov cat CatTest "$V/test/cat/cat_cmds.txt"; cov catparse CatParseTest "$V/test/cat/cat_parse.txt"; cov guard ua.ft8ua.core.CatGuardTest; cov jdbc JdbcDbTest
cov qsosim QsoSim; cov auto AutopilotTest; cov free ua.ft8ua.core.FreeFreqTest; cov weak ua.ft8ua.core.HeardWeakTest; cov stress QsoStress 7 3000 0.3
cov air8 AirSim ft8 0; cov air4 AirSim ft4 400; cov app AppTest "$W/apptest" "$V/assets" "$V/web"; cov remote RemoteTest
cov relay RelayLoginTest; cov rate RelayRateTest; cov net ua.ft8ua.core.NetRobustTest; cov upd ua.ft8ua.core.UpdateTest; cov rep ua.ft8ua.core.ReportTest "$V"
cov logdata ua.ft8ua.core.LogDataTest "$W/logdata" "$V/assets"; cov fuzz FuzzTest "$W/fuzz" 2000
[ -f "$EXEC" ] || { echo "⚠ покриття: немає даних (jacoco.exec)"; exit 0; }
"$J/java" -jar "$JH/lib/jacococli.jar" report "$EXEC" --classfiles "$V/cls/ua" --sourcefiles "$V/core/src" --sourcefiles "$V/relay/src" --sourcefiles "$V/desk/src" \
  --html "$O/html" --csv "$O/jacoco.csv" --name "FT8UA $(cat "$V/VERSION" 2>/dev/null | head -1)" 2>&1 | grep -v "Picked\|^\[INFO\]"
[ -f "$O/jacoco.csv" ] || { echo "⚠ покриття: звіт не створено"; exit 0; }
# CSV: GROUP,PACKAGE,CLASS,INSTRUCTION_MISSED,INSTRUCTION_COVERED,BRANCH_MISSED,BRANCH_COVERED,LINE_MISSED,LINE_COVERED,…
awk -F, 'NR > 1 { lm[$2] += $8; lc[$2] += $9; bm[$2] += $6; bc[$2] += $7; LM += $8; LC += $9; BM += $6; BC += $7 }
  END { for (p in lm) printf "%-26s %7.1f%% %7.1f%%\n", p, 100 * lc[p] / (lm[p] + lc[p] + 1e-9), 100 * bc[p] / (bm[p] + bc[p] + 1e-9);
        printf "%-26s %7.1f%% %7.1f%%\n", "РАЗОМ", 100 * LC / (LM + LC + 1e-9), 100 * BC / (BM + BC + 1e-9) }' "$O/jacoco.csv" | sort -k1,1 | sed 's/^/  /' | { printf "  %-31s %11s %11s\n" "Пакет" "рядки" "гілки"; grep -v "РАЗОМ"; }
awk -F, 'NR > 1 { LM += $8; LC += $9; BM += $6; BC += $7 } END { printf "  %-31s %7.1f%% %7.1f%%\n", "РАЗОМ", 100 * LC / (LM + LC + 1e-9), 100 * BC / (BM + BC + 1e-9) }' "$O/jacoco.csv"
echo "  найменше покриті класи (рядків не покрито):"
awk -F, 'NR > 1 && $8 > 0 { printf "    %5d  %s.%s (%.0f%%)\n", $8, $2, $3, 100 * $9 / ($8 + $9) }' "$O/jacoco.csv" | sort -rn | head -10
echo "ПОКРИТТЯ: звіт coverage/html/index.html (без порогу; тестів під агентом не зелених: $bad)"
exit 0
