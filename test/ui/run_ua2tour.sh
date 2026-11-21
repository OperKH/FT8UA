#!/bin/bash
# Екран 2.0 (телефон, емуляція Pixel 7): усі вікна, Шек/Поле, англійська.
V=$(cd "$(dirname "$0")/../.." && pwd); . $V/tools/env.sh; D=$V/uitest/tour; P=7080; M=7098
curl() { command curl -H "X-FT8UA-Key: ${FT8UA_KEY:-}" "$@"; } # 21.11 (2а): запити «з цього ПК» — з ключем власника (файл uikey у теці даних)
CP="$CP_UI"
pkill -f "data $D" 2>/dev/null; pkill -f "http.server $M" 2>/dev/null; sleep 1; rm -rf $D; mkdir -p $D/psk $V/ref20/tour
# PSK Reporter — мок (без мережі й без справжніх звітів позивного): свіжі прийоми з кількох країн для рядка «Чують за 15 хв»
N=$(( $(date +%s) - 300 )); { echo '<receptionReports>'; for r in DL1ABC:JO62 DK5XY:JN58 DJ2QQ:JO31 LZ1ZZ:KN22 SP5ABC:KO02 W1AW:FN31; do
  echo "<receptionReport receiverCallsign=\"${r%%:*}\" receiverLocator=\"${r##*:}\" frequency=\"7075000\" sNR=\"-12\" mode=\"FT8\" flowStartSeconds=\"$N\"/>"; done; echo '</receptionReports>'; } > $D/psk/query
python3 -m http.server $M --bind 127.0.0.1 -d $D/psk > /dev/null 2>&1 & MP=$!

quiet_wav $D/quiet.wav
$J/java -Duser.home=$D -Dft8ua.psk=http://127.0.0.1:$M/query -Dstdout.encoding=UTF-8 -cp $CP ua.ft8ua.desk.DeskMain --wav $D/quiet.wav --headless --nosync --data $D --http $P --seconds 400 > $V/uitest/tour.log 2>&1 & SP=$!
for i in $(seq 1 40); do curl -s localhost:$P/api/state >/dev/null && break; sleep 0.5; done
export FT8UA_KEY=$(cat "$D/uikey" 2>/dev/null)
curl -s "localhost:$P/api/cmd?c=set&k=x.call&v=UT3UTX" >/dev/null; curl -s "localhost:$P/api/cmd?c=set&k=x.grid&v=KO50" >/dev/null
sed "s/20261109/$(date -u +%Y%m%d)/g" $V/test/ui/day_test.adi > $D/today.adi; curl -s -F "file1=@$D/today.adi" localhost:$P/importLogData >/dev/null; sleep 3
cd $V/test/ui && node ua2tour.js $P $V/ref20/tour; R=$?
kill $SP $MP 2>/dev/null; exit $R
