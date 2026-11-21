#!/usr/bin/env node
// Розгортання CSS без зміни токенів (K10): лише переноси й відступи між правилами/оголошеннями; перед «}» — «;», якщо бракує.
// node tools/css_fmt.js web/ua2.css web/ua2_wide.css
// Рядки, коментарі й вміст дужок (url(data:…;…), calc(…)) не чіпаються.
const fs = require('fs');
function fmt(s) {
  let o = '', d = 0, par = 0, i = 0;
  const nl = () => { o = o.replace(/[ \t]+$/, ''); o += '\n' + '  '.repeat(d); };
  while (i < s.length) {
    const c = s[i];
    if (c === '/' && s[i + 1] === '*') { const e = s.indexOf('*/', i + 2) + 2; o += s.slice(i, e); i = e; continue; }
    if (c === '"' || c === "'") { let j = i + 1; while (s[j] !== c) j += s[j] === '\\' ? 2 : 1; o += s.slice(i, j + 1); i = j + 1; continue; }
    if (c === '(') par++; if (c === ')') par--;
    if (par > 0) { o += c; i++; continue; }
    if (c === '\n') { // існуючий перенос: лишити один, з правильним відступом
      while (s[i + 1] === ' ' || s[i + 1] === '\t') i++;
      if (s[i + 1] === '}') { i++; continue; }
      nl(); i++; continue;
    }
    if (c === '{') { o += '{'; d++; nl(); i++; while (s[i] === ' ' || s[i] === '\n') i++; continue; }
    if (c === ';') { o += ';'; i++; while (s[i] === ' ') i++; if (s[i] === '\n') i++; if (s[i] === '}' ) continue; if (i < s.length) { while (s[i] === ' ' || s[i] === '\t') i++; nl(); } continue; }
    if (c === '}') { d = Math.max(0, d - 1); o = o.replace(/\s+$/, ''); if (!/[;{}]$|\*\/$/.test(o)) o += ';'; nl(); o += '}'; i++; while (s[i] === ' ') i++;
      if (s[i] === '\n') i++; while (s[i] === ' ' || s[i] === '\t') i++; if (i < s.length && s[i] !== '}') nl(); continue; }
    o += c; i++;
  }
  return o.replace(/\n{3,}/g, '\n\n').replace(/[ \t]+\n/g, '\n');
}
for (const f of process.argv.slice(2)) fs.writeFileSync(f, fmt(fs.readFileSync(f, 'utf8')));
