#!/bin/bash
# bench.sh TAG  — компілює ядро з /home/claude/ag_g, декодує набори syn(140,seed1) і fade(120)
J=${JDK:-/usr/lib/jvm/java-25-openjdk-amd64}/bin; W=${DEC_W:-$HOME/dec_bench}; T=$1
rm -rf $W/c_$T; mkdir -p $W/c_$T $W/t
$J/javac -encoding UTF-8 -nowarn -source 8 -target 8 -d $W/c_$T $(find /home/claude/ag_g/core/src -name '*.java') 2>&1 | grep -v "warning\|Picked\|Note" | head
$J/javac -encoding UTF-8 -nowarn -cp $W/c_$T -d $W/c_$T /home/claude/ag_g/test/DecoderBench.java 2>&1 | grep -v "Picked\|Note"|head
for set in ${SETS:-syn fade}; do
  flock /tmp/ft8ua_test.lock $J/java -Xmx1500m -cp $W/c_$T DecoderBench decode $W/$set > $W/${T}_$set.txt 2> $W/${T}_$set.err
  echo "$set: $(tail -1 $W/${T}_$set.err)"
done
