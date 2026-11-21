// Екран 2.0 (телефон, емуляція): усі вікна, обидві теми, англійська — без помилок JS і 4xx/5xx; англійською — без неперекладених рядків. node ua2tour.js <port> <shots>
const KEY = process.env.FT8UA_KEY ? '#k=' + process.env.FT8UA_KEY : ''; // 21.11 (2а): ключ власника — як у вікна ПК в режимі браузера
const { chromium, devices } = require('playwright');
const port = process.argv[2] || 7080, out = process.argv[3] || '.';
// Видимий текст, підказки й поля з кирилицею (англійською їх бути не має)
const untr = () => { const R = /[А-Яа-яЇїІіЄєҐґ]/, out = new Set(), vis = e => e && e.getClientRects().length && getComputedStyle(e).visibility !== 'hidden';
  const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT); let n;
  while ((n = w.nextNode())) { const t = n.nodeValue.trim(), e = n.parentElement; if (t && R.test(t) && vis(e) && !/^(SCRIPT|STYLE|TEXTAREA)$/.test(e.tagName)) out.add(t); }
  document.querySelectorAll('[placeholder],[title],input[readonly]').forEach(e => { if (!vis(e)) return; for (const v of [e.placeholder, e.title, e.readOnly ? e.value : '']) if (v && R.test(v)) out.add(v.trim()); });
  return [...out]; };
let fails = 0; const ok = (c, m) => { console.log((c ? 'OK   ' : 'FAIL ') + m); if (!c) fails++; };
(async () => {
  const b = await chromium.launch();
  for (const [theme, en] of [['', 0], ['pole', 0], ['', 1]]) {
    const tag = (theme || 'shek') + (en ? '-en' : '');
    const p = await (await b.newContext({ ...devices['Pixel 7'] })).newPage();
    const errs = [], bad = [];
    p.on('pageerror', e => errs.push(String(e)));
    p.on('response', r => { const u = r.url(); if (r.status() >= 400 && /127\.0\.0\.1/.test(u)) bad.push(r.status() + ' ' + u.replace(/^https?:\/\/[^/]+/, '')); });
    const miss = new Map();
    p.on('dialog', d => { if (en && /[А-Яа-яЇїІіЄєҐґ]/.test(d.message())) miss.set(d.message(), 'діалог'); d.dismiss(); });
    await p.goto(`http://127.0.0.1:${port}/` + KEY); await p.waitForTimeout(3000);
    await p.evaluate(([t, e]) => { api('api/cmd?c=set&k=p.theme&v=' + (t ? 1 : 0)); api('api/cmd?c=set&k=p.lang&v=' + e); }, [theme, en]);
    await p.waitForTimeout(2500); await p.reload(); await p.waitForTimeout(3500);
    ok((await p.evaluate(() => document.documentElement.dataset.theme || '')) === theme, `[${tag}] тема ${theme || 'Шек'}`);
    if (en) ok(await p.evaluate(() => /Air|Call|Log|Options/.test(document.querySelector('.nav').textContent)), `[${tag}] меню англійською`);
    const steps = [['Ефір', "show('air')"], ['Виклик', "show('call')"], ['Спектр', "show('spec')"], ['Карта', "show('map')"], ['Журнал', "show('log')"], ['Опції', "show('opt')"],
      ['Лампа', 'openLamp()'], ['Гучність', 'openVol()'], ['Діапазони', 'openBands()'], ['Кроки QSO', 'openSteps()'], ['Календар', 'openCal()'], ['DXCC', 'openDxcc()'],
      ['Підсумок журналу', 'openSum(0)'], ['Підсумок дня', "openDay(new Date().toISOString().slice(0,10).replace(/-/g,''))"], ['Оформлення QSL', 'qslDesign()'],
      ['Перегляд QSL', 'qslPreview()'], ['QRZ', 'openQrz()'], ['Карта діапазонів', 'openBandsMap()'], ['Вимкнення', 'openQuit()']];
    for (const [n, js] of steps) {
      const e0 = errs.length;
      await p.evaluate(js => { try { document.querySelectorAll('.dim.on').forEach(d => { if (d.id !== 'dVox') d.classList.remove('on') }); } catch (e) { } try { (0, eval)(js) } catch (e) { window.__e = String(e) } }, js.replace(/^show\('(\w+)'\)$/, "document.querySelector('.nav a[data-s=\"$1\"]').click()"));
      await p.waitForTimeout(n === 'Підсумок журналу' || n === 'Підсумок дня' || n === 'Карта' ? 3000 : 900);
      const thrown = await p.evaluate(() => { const x = window.__e; window.__e = null; return x; });
      ok(!thrown && errs.length === e0, `[${tag}] ${n}` + (thrown ? ': ' + thrown : errs.length > e0 ? ': ' + errs[errs.length - 1] : ''));
      if (en) for (const t of await p.evaluate(untr)) if (!miss.has(t)) miss.set(t, n);
      if (theme === 'pole' || en) await p.screenshot({ path: `${out}/tour_${tag}_${n.replace(/\s/g, '_')}.png` });
    }
    if (en) { for (const [t, n] of miss) console.log('  неперекладене [' + n + ']: ' + JSON.stringify(t)); ok(miss.size === 0, `[${tag}] немає неперекладених рядків` + (miss.size ? ': ' + miss.size : '')); }
    ok(bad.length === 0, `[${tag}] без 4xx/5xx` + (bad.length ? ': ' + [...new Set(bad)].slice(0, 5).join(' | ') : ''));
    await p.evaluate(() => { api('api/cmd?c=set&k=p.theme&v=0'); api('api/cmd?c=set&k=p.lang&v=0'); });
    await p.waitForTimeout(500); await p.close();
  }
  await b.close();
  console.log(fails ? 'ПРОВАЛЕНО: ' + fails : 'УСЕ ЗЕЛЕНЕ'); process.exit(fails ? 1 : 0);
})();
