#!/bin/bash
# 0.1.7: міст rigctld (core Rigctl) проти справжнього Hamlib rigctld: модель Dummy, потім TS-480 поверх імітації Kenwood (fake_rig.py) на віртуальному порту.
# test/cat/run_rigctld.sh <тека класів ядра> <тека класів мосту> <jSerialComm.jar> [java]. Немає rigctld — код 2, «пропущено».
V=$(cd "$(dirname "$0")/../.." && pwd); C=$1; O=$2; JS=$3; JAVA=${4:-java}
command -v rigctld >/dev/null || { echo "⚠ rigctld: пропущено (немає Hamlib)"; exit 2; }
T=$(mktemp -d); F=0; P=45320
cleanup() { kill $R1 $R2 $FR $SO 2>/dev/null; rm -rf $T; }
trap cleanup EXIT
run() { "$JAVA" --enable-native-access=ALL-UNNAMED -cp "$O:$C:$JS" ua.ft8ua.desk.DeskRigctlTest "$@" 2>&1 | grep -E "✗|RIGCTLD"; return ${PIPESTATUS[0]}; }
rigctld -m 1 -t $P > $T/r1.log 2>&1 & R1=$!
for i in $(seq 20); do (echo > /dev/tcp/127.0.0.1/$P) 2>/dev/null && break; sleep 0.2; done
run $P dummy || F=1
kill $R1 2>/dev/null
if command -v socat >/dev/null && python3 -c "import serial" 2>/dev/null; then
  socat pty,raw,echo=0,link=$T/ttyA pty,raw,echo=0,link=$T/ttyB 2> $T/socat.log & SO=$!; sleep 1
  python3 -I "$V/test/cat/fake_rig.py" $T/ttyB kenwood > $T/rig.log 2>&1 & FR=$!
  rigctld -m 2028 -r "$(readlink -f $T/ttyA)" -s 115200 -t $((P+1)) > $T/r2.log 2>&1 & R2=$!
  for i in $(seq 30); do (echo > /dev/tcp/127.0.0.1/$((P+1))) 2>/dev/null && break; sleep 0.2; done
  run $((P+1)) ts480 || { F=1; tail -5 $T/r2.log; tail -5 $T/rig.log; }
  grep -q "PTT ON" $T/rig.log && grep -q "PTT OFF" $T/rig.log && grep -q "FREQ 14074000" $T/rig.log && echo "  rigctld → трансивер: частота й PTT дійшли" || { echo "  ✗ rigctld → трансивер: $(tr '\n' ' ' < $T/rig.log | cut -c1-200)"; F=1; }
else echo "⚠ rigctld TS-480: пропущено (немає socat або pyserial)"; fi
exit $F
