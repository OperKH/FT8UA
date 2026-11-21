#!/bin/bash
# run3.sh TAG SET — декодування набору ядром з /home/claude/ag_g (c_g), під flock, -Xmx900m
J=${JDK:-/usr/lib/jvm/java-25-openjdk-amd64}/bin; W=${DEC_W:-$HOME/dec_bench}; T=$1; SET=$2; shift 2
flock /tmp/ft8ua_test.lock $J/java -Xmx900m -cp $W/c_g ua.ft8ua.core.Run $W/$SET "$@" > $W/${T}_$SET.txt 2> $W/${T}_$SET.err
