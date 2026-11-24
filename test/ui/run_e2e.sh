#!/bin/bash
# Наскрізний тест екрана 2.0 (ПК, без вікна): свіжа база, сервер 7071, Chromium. Код 0 — зелене.
V=$(cd "$(dirname "$0")/../.." && pwd); . $V/tools/env.sh
curl() { command curl -H "X-FT8UA-Key: ${FT8UA_KEY:-}" "$@"; } # 21.11 (2а): запити «з цього ПК» — з ключем власника (файл uikey у теці даних)
pkill -f "data $V/uitest/e2e" 2>/dev/null; sleep 1
rm -rf $V/uitest/e2e; mkdir -p $V/uitest/e2e $V/ref20/e2e

D=$V/uitest/e2e; quiet_wav $D/quiet.wav
$J/java -Duser.home=$D -Dft8ua.psk=http://127.0.0.1:9/query -Dstdout.encoding=UTF-8 -cp $V/cls_ui:$V/dcls_ui:$V/lib/sqlite-jdbc-3.54.1.0.jar:$V/lib/jSerialComm-2.11.4.jar:$V/lib/avaje-webview-0.10.jar ua.ft8ua.desk.DeskMain --wav $D/quiet.wav --headless --nosync --data $V/uitest/e2e --http 7071 --seconds 900 > $V/uitest/e2e.log 2>&1 &
SP=$!
for i in $(seq 1 30); do curl -s localhost:7071/api/state >/dev/null && break; sleep 0.5; done
export FT8UA_KEY=$(cat "$V/uitest/e2e/uikey" 2>/dev/null)
curl -s "localhost:7071/api/cmd?c=set&k=x.call&v=UT3UTX" >/dev/null; curl -s "localhost:7071/api/cmd?c=set&k=x.grid&v=KO50" >/dev/null
cd $V/test/ui && node e2e.js 7071 $V/ref20/e2e; R=$?
kill $SP 2>/dev/null
exit $R
