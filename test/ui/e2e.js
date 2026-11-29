// Наскрізний тест екрана 2.0 як користувач: тестовий ефір, QSO, журнал, карта, опції, звіт. node e2e.js <port> <shots-dir>
const KEY = process.env.FT8UA_KEY ? '#k=' + process.env.FT8UA_KEY : ''; // 21.11 (2а): ключ власника — як у вікна ПК в режимі браузера
const { chromium } = require('playwright');
const port = process.argv[2] || 7070, out = process.argv[3] || '.';
let fails = 0; const ok = (c, m) => { console.log((c ? 'OK   ' : 'FAIL ') + m); if (!c) fails++; };
(async () => {
  const b = await chromium.launch();
  const ctx = await b.newContext({ viewport: { width: 384, height: 750 }, deviceScaleFactor: 1, acceptDownloads: true });
  const p = await ctx.newPage();
  const errs = []; p.on('pageerror', e => errs.push(String(e)));
  const st = () => p.evaluate(() => fetch('/api/state').then(r => r.json()));
  await p.goto(`http://127.0.0.1:${port}/` + KEY); await p.waitForTimeout(5500);
  ok(await p.isVisible('#dVox.on'), 'VOX: вікно підтвердження частоти на старті');
  await p.click('#dVox .a button'); // Пізніше
  // Опції → Довідка і звіт → 7 торкань по версії → Розробник → Тестовий ефір
  await p.click('.nav a[data-s="opt"]'); await p.waitForTimeout(800);
  ok(await p.isVisible('.sh >> text=Станція'), 'Опції: розділ «Станція»');
  ok(await p.isVisible('.helpb >> text=Довідка і звіт'), 'Опції: кнопка «Довідка і звіт»');
  await p.click('.helpb'); await p.waitForTimeout(300);
  ok(await p.isVisible('#dHelp >> text=автоматично'), 'Довідка: перемикач журналу автору');
  for (let i = 0; i < 7; i++) await p.click('#dHelp .ver');
  await p.waitForTimeout(800);
  ok(await p.isVisible('#dDev.on'), 'Розробник: 7 торкань по версії');
  if (!(await st()).dev) await p.click('#devB .oc.osw');
  await p.waitForTimeout(800); await p.click('#dDev .a button'); await p.evaluate(() => close_());
  ok((await st()).dev === true, 'Тестовий ефір увімкнено');
  await p.click('.nav a[data-s="air"]');
  // чекаємо CQ і кличемо
  let k = null;
  for (let i = 0; i < 40; i++) { await p.waitForTimeout(1500); k = await p.evaluate(() => { const r = [...document.querySelectorAll('#listA .m.cq')].find(e => /CQ/.test(e.textContent)); return r && document.querySelectorAll('#listA .m').length > 3 ? r.dataset.k : null; }); if (k) break; }
  ok(!!k, 'Ефір: є рядки CQ');
  const rows = await p.evaluate(() => document.querySelectorAll('#listA .m').length); ok(rows > 3, 'Ефір: рядків ' + rows);
  ok(await p.evaluate(() => /нова країна|нова на діапазоні|вже є|сьогодні ще ні/.test(document.getElementById('listA').textContent)), 'Ефір: мітки біля країн');
  await p.screenshot({ path: out + '/e2e_efir.png' });
  // 27.11 (тестер): опція «Після QSO»
  const aq = await p.evaluate(async () => { const g = () => fetch('/api/opts').then(r => r.text()); const a = await g(); await fetch('/api/cmd?c=set&k=x.after_qso&v=stop'); const b = await g(); await fetch('/api/cmd?c=set&k=x.after_qso&v=cq'); return [a.indexOf('x.after_qso') >= 0, /"x\.after_qso"[^}]*"v":"stop"/.test(b)]; });
  ok(aq[0] && aq[1], 'Опції: «Після QSO» є і зберігається');
  // 27.11 (тестер): позивний копіюється правою кнопкою, виклику при цьому немає
  try { await ctx.grantPermissions(['clipboard-read', 'clipboard-write']); } catch (e) {}
  const t0 = (await st()).target, cc = await p.evaluate(() => { const r = document.querySelector('#listA .m[data-c]:not([data-c=""])'); return r ? r.dataset.c : ''; });
  await p.click('#listA .m[data-c="' + cc + '"]', { button: 'right' }); await p.waitForTimeout(400);
  const tt = await p.evaluate(() => document.getElementById('toast').textContent);
  const clip = await p.evaluate(() => navigator.clipboard ? navigator.clipboard.readText().catch(() => '?') : Promise.resolve('?'));
  ok(!!cc && tt.indexOf('Скопійовано: ' + cc) >= 0 && (clip === cc || clip === '?') && (await st()).target === t0, 'Права кнопка: скопійовано ' + cc + ' (буфер: ' + clip + '), без виклику');
  const q0 = (await st()).qs;
  await p.evaluate(k => cmd('call', '&k=' + encodeURIComponent(k)), k);
  await p.click('.nav a[data-s="call"]');
  let logged = false;
  for (let i = 0; i < 70 && !logged; i++) { await p.waitForTimeout(2000); logged = (await st()).qs > q0; }
  ok(logged, 'QSO у тестовому ефірі записано в журнал');
  await p.screenshot({ path: out + '/e2e_vyklyk.png' });
  await p.click('.nav a[data-s="log"]'); await p.waitForTimeout(1200);
  const lrows = await p.evaluate(() => document.querySelectorAll('#logB .lq').length); ok(lrows >= 1, 'Журнал: QSO на екрані (' + lrows + ')');
  ok(await p.evaluate(() => /ТЕСТ/.test(document.getElementById('logB').textContent)), 'Журнал: тестове QSO позначено «ТЕСТ»');
  ok(await p.evaluate(() => !/[<>]/.test([...document.querySelectorAll('#logB .cl')].map(e => e.textContent).join(''))), 'Журнал: позивні без <…>');
  await p.screenshot({ path: out + '/e2e_zhurnal.png' });
  await p.click('#lfb'); await p.waitForTimeout(500); ok(await p.isVisible('#dFlt.on'), 'Журнал: фільтр'); await p.evaluate(() => close_());
  await p.click('#lcb'); await p.waitForTimeout(500); ok(await p.isVisible('#dCal.on'), 'Журнал: календар'); await p.evaluate(() => close_());
  await p.click('.nav a[data-s="map"]'); await p.waitForTimeout(2500);
  ok(await p.evaluate(() => MAP.data && MAP.data.q.length >= 1), 'Карта: QSO на карті');
  await p.screenshot({ path: out + '/e2e_karta.png' });
  // Спектр
  await p.click('.nav a[data-s="spec"]'); await p.waitForTimeout(3000);
  ok(await p.evaluate(() => { const c = document.getElementById('wf'), x = c.getContext('2d').getImageData(0, 0, c.width, 5).data; let s = 0; for (let i = 0; i < x.length; i += 4) s += x[i] + x[i + 1] + x[i + 2]; return s > 0; }), 'Спектр: водоспад малюється');
  // лампа
  await p.click('.nav a[data-s="air"]'); await p.click('#infoA'); await p.waitForTimeout(400);
  ok(await p.isVisible('#dLamp.on') && await p.evaluate(() => /Точний час/.test(document.getElementById('lampB').textContent)), 'Лампа: «Стан станції»');
  await p.evaluate(() => close_());
  // звіт
  const r = await p.evaluate(() => fetch('/api/report').then(r => r.text()));
  ok(/FT8UA2.0/.test(r) && /QSO записано/.test(r), 'Звіт: є журнал подій і QSO');
  ok(!/qrz\.pass|password\s*=\s*\S+/.test(r), 'Звіт: без паролів');
  // вимкнути тестовий ефір — тестові QSO прибрано
  await p.evaluate(() => fetch('/api/dev?on=0')); await p.waitForTimeout(500);
  const l2 = await p.evaluate(() => fetch('/api/log').then(r => r.json()));
  ok(!l2.list.some(q => q.cm === 'ТЕСТ'), 'Тестові QSO видалено після вимкнення');
  ok(errs.length === 0, 'Помилок JavaScript: ' + errs.length + (errs.length ? ' ' + errs.join(' | ') : ''));
  await b.close();
  console.log(fails ? 'ПРОВАЛЕНО: ' + fails : 'УСЕ ЗЕЛЕНЕ');
  process.exit(fails ? 1 : 0);
})();
