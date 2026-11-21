#!/bin/bash
# run.sh TAG SET [поле=знач ...] — компіляція ядра (якщо c_cur старіший за код) + Run під flock
J=${JDK:-/usr/lib/jvm/java-25-openjdk-amd64}/bin; W=${DEC_W:-$HOME/dec_bench}; T=$1; SET=$2; shift 2
C=$W/c_cur
if [ ! -f $C/.stamp ] || [ -n "$(find /home/claude/ag_g/core/src $W/diag -name '*.java' -newer $C/.stamp)" ]; then
  rm -rf $C; mkdir -p $C
  $J/javac -encoding UTF-8 -nowarn -d $C $(find /home/claude/ag_g/core/src $W/diag -name '*.java') 2>&1 | grep -v "warning\|Picked\|Note" | head -20
  touch $C/.stamp
fi
flock /tmp/ft8ua_test.lock $J/java -Xmx1500m -cp $C ua.ft8ua.core.Run $W/$SET "$@" > $W/${T}_$SET.txt 2> $W/${T}_$SET.err
grep -v Picked $W/${T}_$SET.err
