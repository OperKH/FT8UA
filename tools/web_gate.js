#!/usr/bin/env node
// Ворота екрана (K10): web/ua2_*.js і ua2*.css — розбираються без помилок і не «мінімізовані».
//  1) кожен JS-модуль — синтаксично правильний (розбір без виконання);
//  2) рядок коду/стилю ≤ 400 символів. Виняток — рядок, що є одним рядковим літералом (дані: логотип base64, текст довідки)
//     або коментарем. Форматування: JS — prettier --single-quote --print-width 140 --trailing-comma none --arrow-parens avoid --quote-props preserve;
//     CSS — tools/css_fmt.js (лише переноси, без зміни токенів).
// node tools/web_gate.js         код виходу 0 — усе в межах
const fs = require('fs'), path = require('path'), vm = require('vm');
const W = path.join(__dirname, '..', 'web'), MAX = 400;
const files = fs.readdirSync(W).filter(f => /^ua2.*\.(js|css)$/.test(f)).sort();
let bad = 0, nJs = 0;
const lit = l => /^\s*(['"`]).*\1\s*[,;+)]*\s*$/.test(l) || /^\s*(\/\/|\/\*|\*)/.test(l);
for (const f of files) {
  const src = fs.readFileSync(path.join(W, f), 'utf8');
  if (f.endsWith('.js')) {
    nJs++;
    try { new vm.Script(src, { filename: f }); } catch (e) { bad++; console.log('✗ ' + f + ': ' + e.message); }
  }
  src.split('\n').forEach((l, i) => {
    const n = [...l].length;
    if (n > MAX && !lit(l)) { bad++; console.log('✗ ' + f + ':' + (i + 1) + ' — рядок ' + n + ' символів (межа ' + MAX + '): розгорнути'); }
  });
}
console.log(bad ? 'ЕКРАН: ' + bad + ' ЗАУВАГ' : 'ЕКРАН: JS РОЗБИРАЄТЬСЯ, РЯДКИ НЕ МІНІМІЗОВАНІ (JS ' + nJs + ', CSS ' + (files.length - nJs) + ')');
process.exit(bad ? 1 : 0);
