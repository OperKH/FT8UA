#!/bin/bash
# «Добовий звіт» на ПК без вікна: свіжа база, 15 QSO за 09.11.2026, картинка й збереження.
V=$(cd "$(dirname "$0")/../.." && pwd); . $V/tools/env.sh; D=$V/uitest/dayt; P=7075
curl() { command curl -H "X-FT8UA-Key: ${FT8UA_KEY:-}" "$@"; } # 21.11 (2а): запити «з цього ПК» — з ключем власника (файл uikey у теці даних)
pkill -f "data $D" 2>/dev/null; sleep 1; rm -rf $D; mkdir -p $D;
quiet_wav $D/quiet.wav
HOME=$D $J/java -Duser.home=$D -Dft8ua.psk=http://127.0.0.1:9/query -cp $V/cls_ui:$V/dcls_ui:$V/lib/sqlite-jdbc-3.54.1.0.jar:$V/lib/jSerialComm-2.11.4.jar:$V/lib/avaje-webview-0.10.jar ua.ft8ua.desk.DeskMain --wav $D/quiet.wav --headless --nosync --data $D --http $P --seconds 200 > $V/uitest/dayt.log 2>&1 &
SP=$!
for i in $(seq 1 30); do curl -s localhost:$P/api/state >/dev/null && break; sleep 0.5; done
export FT8UA_KEY=$(cat "$D/uikey" 2>/dev/null)
curl -s "localhost:$P/api/cmd?c=set&k=x.call&v=UT3UTX" >/dev/null; curl -s "localhost:$P/api/cmd?c=set&k=x.grid&v=KO50" >/dev/null
curl -s -F file1=@$V/test/ui/day_test.adi localhost:$P/importLogData >/dev/null; sleep 3
cd $V/test/ui && node day.js $P; R=$?
[ -f $D/Pictures/FT8UA/FT8UA_20261109.png ] && echo "OK   файл Зображення/FT8UA/FT8UA_20261109.png" || { echo "FAIL файл не збережено"; R=1; }
kill $SP 2>/dev/null; exit $R
