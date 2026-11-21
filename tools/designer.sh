#!/bin/bash
# Агент-дизайнер перед збіркою: обхід екрана 2.0 як людина (телефон 384/412, ПК 1400, Шек/Поле, англійська) і знімки кожного кроку.
# tools/designer.sh [тека знімків]  → потім переглянути знімки (docs/review/ui-*.md — останній огляд).
cd "$(dirname "$0")/.." && exec flock /tmp/ft8ua_test.lock node test/ui/designer.js "${1:-test/ui/out/designer}"
