#!/bin/bash
# FT8UA — збирає ft8ua-relay.jar з поточних джерел (ядро core/ + relay/, Java 8, без бібліотек).
# bash relay/server/pack.sh [тека виходу, типово out/relay] → <тека>/ft8ua-relay.jar і .sha256. Опис — docs/rozghortannia-relay.md.
set -eu
V=$(cd "$(dirname "$0")/../.." && pwd)
O=$(mkdir -p "${1:-$V/out/relay}" && cd "${1:-$V/out/relay}" && pwd)
J=${JDK:-/usr/lib/jvm/java-25-openjdk-amd64}/bin
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
"$J/javac" --release 8 -encoding UTF-8 -Xlint:-options -nowarn -d "$T/c" $(find "$V/core/src" "$V/relay/src" -name '*.java') 2>&1 | grep -v "Picked\|Note" || true
[ -f "$T/c/ua/ft8ua/relay/RelayServer.class" ] || { echo "✗ ретранслятор не компілюється"; exit 1; }
printf 'Main-Class: ua.ft8ua.relay.RelayServer\nImplementation-Version: %s\n' "$(git -C "$V" rev-parse --short HEAD 2>/dev/null || echo dev)" > "$T/m.txt"
"$J/jar" --create --file "$O/ft8ua-relay.jar" --manifest "$T/m.txt" -C "$T/c" .
(cd "$O" && sha256sum ft8ua-relay.jar > ft8ua-relay.jar.sha256)
echo "Готово: $O/ft8ua-relay.jar ($(du -h "$O/ft8ua-relay.jar" | cut -f1)), $(cat "$O/ft8ua-relay.jar.sha256" | cut -c1-16)…"
