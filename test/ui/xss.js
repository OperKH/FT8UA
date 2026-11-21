// S2: текст з ефіру, журналу, PSK, QRZ — «чужі» дані. Кожен рядок у знімку справжніх даних дописано шкідливим HTML;
// обходимо всі розділи й вікна в обох розмірах — жоден скрипт не має виконатися, жоден чужий тег не має з'явитися.
const { chromium } = require('playwright');
const path = require('path');
const { page, V } = require('./fxpage');
const UA2 = process.env.UA2_HTML || path.join(V, 'web/ua2.html');
const PAY = ['<img src=x onerror=__x(1)>', '"><svg onload=__x(2)>', "'><b id=xb onmouseover=__x(3)>", '</script><script>__x(4)</script>'];
const KEEP = /^(-?\d+([.,]\d+)?|[0-9a-f]{6,}|true|false)$/i; // числа й ключі не чіпаємо — ламаються дані, а не захист
let k = 0;
const evil = txt => JSON.stringify(JSON.parse(txt), (key, v) => typeof v === 'string' && v.length && !KEEP.test(v) && !/^(k|id|d|band|bh|hz|ms|date|time|utc|today|seq)$/.test(key) ? v + PAY[k++ % PAY.length] : v);
let fail = 0; const ok = (n, c, x) => { console.log((c ? 'OK   ' : 'FAIL ') + n + (c ? '' : ' ' + (x || ''))); if (!c) fail = 1; };
(async () => {
  const b = await chromium.launch();
  for (const [w, h] of [[384, 800], [1400, 900]]) {
    const { p } = await page(b, UA2, w, h, null, evil);
    await p.evaluate(() => { window.__hits = []; window.__x = n => window.__hits.push(n); });
    const nav = async s => { await p.evaluate(s => { const a = document.querySelector('.nav a[data-s=' + s + ']'); a && a.click(); }, s); await p.waitForTimeout(1300); };
    for (const s of ['air', 'call', 'spec', 'map', 'log', 'opt']) await nav(s);
    // вікна: діапазони, лампа, календар, редагування QSO, перша QSL, добовий звіт, кроки передачі
    const tries = ["openBands()", "openLamp()", "openCal()", "LOG[0]&&logEdit&&logEdit(LOG[0].id)", "openSteps&&openSteps()", "openDay&&openDay(utcDay())", "openVox&&openVox()"];
    for (const t of tries) { await nav('log'); await p.evaluate(t => { try { eval(t) } catch (e) { } }, t); await p.waitForTimeout(900); await p.evaluate(() => { document.querySelectorAll('#xb').forEach(e => e.dispatchEvent(new MouseEvent('mouseover'))); try { close_() } catch (e) { } }); }
    await p.evaluate(() => document.querySelectorAll('#xb').forEach(e => e.dispatchEvent(new MouseEvent('mouseover'))));
    const r = await p.evaluate(() => ({ hits: window.__hits, tags: document.querySelectorAll('img[src="x"], svg[onload], #xb, script:not([src])').length - document.querySelectorAll('head script').length }));
    ok(w + ' px: жодного виконання чужого тексту', r.hits.length === 0, r.hits.length + ' разів');
    ok(w + ' px: жодного чужого тегу на сторінці', r.tags <= 1, r.tags); // 1 — вбудований скрипт сторінки в body
    await p.close();
  }
  await b.close();
  console.log(fail ? 'XSS: ПРОВАЛЕНО' : 'XSS: УСЕ ЗЕЛЕНЕ'); process.exit(fail);
})();
