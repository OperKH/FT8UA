// ЄДИНИЙ ЕКРАН web/ua2.html на ЗНІМКУ СПРАВЖНІХ ДАНИХ телефона (test/ui/fx/*.json), у двох розмірах:
// телефон 384 px і ПК / веб / сайт 1400 px. Без сервера: усі /api/… — з файлів (fxpage.js).
// Перевіряє ВМІСТ, а не лише відсутність помилок: «Виклик» = «Ефір» (стовпчики, відстань, «Приймав», мітки, місцевий час,
// без «0 км»), журнал, календар з днями, карта з сушею, діапазони, VOX через сайт, Опції; на ПК — розкладка дві колонки.
// Також: смуги дат журналу (кількість, порядок, ширина), водоспад і шкала частот, картка QSL, кожен розділ Опцій,
// жодного «undefined/null/NaN/[object Object]» на екранах і без горизонтального прокручування на 384 px.
// node realdata.js   (UA2_HTML=… — інший файл екрана)
const { chromium } = require('playwright');
const path = require('path');
const { page, fx, V } = require('./fxpage');
const UA2 = process.env.UA2_HTML || path.join(V, 'web/ua2.html');

let fail = 0; const ok = (n, c, x) => { console.log((c ? 'OK   ' : 'FAIL ') + n + (c ? '' : ' ' + (x || ''))); if (!c) fail = 1; };

async function check(b, w, h, tag) {
  const OPEN = 'Чують за 15 хв: 3 станції · Європа 3 — Польща 2, Німеччина 1';
  const { p, errs, st } = await page(b, UA2, w, h, { open: OPEN });
  const T = s => tag + ': ' + s;
  // Водоспад зі знімка: частоти й тексти — справжні повідомлення знімка (msgs), рядки 512 смуг як у ядра (Waterfall.BINS), шум + сигнали на їхніх частотах
  let wseq = 1000;
  await p.route('**/api/spec*', r => { const now = st.utc + (Date.now() - (p.__t0 || Date.now())), sl = st.slot || 15000, c0 = Math.floor(now / sl) * sl, rows = [];
    for (let k = 0; k < 40; k++) { const b = Buffer.alloc(512); for (let i = 0; i < 512; i++) b[i] = 40 + ((i * 7 + k * 13 + wseq) % 5);
      st.msgs.slice(0, 12).forEach(m => { const c = Math.round(m.hz / 3000 * 512); for (let i = c; i < c + 8 && i < 512; i++) b[i] = 40 + Math.max(4, 24 + m.snr); }); rows.push(b.toString('base64')); }
    wseq += rows.length;
    const marks = st.msgs.slice(0, 12).map((m, i) => ({ u: c0 - sl * (1 + (i % 2)), hz: m.hz, t: m.txt, k: m.me ? 2 : m.cq ? 1 : 0, w: !!m.wk }));
    return r.fulfill({ contentType: 'application/json', body: JSON.stringify({ rows, seq: wseq, now, sl, marks, txhz: st.txhz || 0 }) }); });
  // QSL: тло, згенероване програмою (kind gen), — без файла шаблону
  await p.route('**/api/qsl', r => r.fulfill({ contentType: 'application/json', body: JSON.stringify({ kind: 'gen', gen: '1:12345', qrzMail: false }) }));
  const nav = async s => { await p.evaluate(s => { const a = document.querySelector('.nav a[data-s=' + s + ']'); a && a.click(); }, s); await p.waitForTimeout(1500); };
  const wide = w > 900;
  // людина не має бачити службових слів: undefined / null / NaN / [object Object]; на телефоні — без горизонтального прокручування сторінки
  const BAD = /\bundefined\b|\bnull\b|\bNaN\b|\[object Object\]/;
  const scan = async name => {
    const r = await p.evaluate(src => { const re = new RegExp(src); const t = document.body.innerText; const m = re.exec(t);
      const vals = [...document.querySelectorAll('input,textarea,select')].filter(e => e.offsetParent && re.test(e.value)).map(e => e.id || e.name || e.className);
      return { bad: m ? t.substr(Math.max(0, m.index - 40), 90).replace(/\s+/g, ' ') : '', vals, sw: document.documentElement.scrollWidth, cw: document.documentElement.clientWidth }; }, BAD.source);
    ok(T(name + ': без «undefined/null/NaN/[object Object]»'), !r.bad && !r.vals.length, r.bad + ' ' + JSON.stringify(r.vals));
    if (!wide) ok(T(name + ': без горизонтального прокручування'), r.sw <= r.cw + 1, r.sw + ' > ' + r.cw);
  };
  ok(T('розкладка ' + (wide ? 'широка' : 'телефона')), await p.evaluate(() => document.body.classList.contains('wide')) === wide);

  await nav('air');
  const air = await p.evaluate(() => ({ n: document.querySelectorAll('#listA .m').length, h: [...document.querySelectorAll('#s-air .hdr span:not(.t)')].map(x => x.textContent.trim()), lt: [...document.querySelectorAll('#listA .m .ut small')].filter(x => x.textContent.trim()).length }));
  ok(T('Ефір: рядків ≈ повідомлень у знімку (' + st.msgs.length + ')'), air.n >= Math.min(st.msgs.length, 5), air.n);
  ok(T('Ефір: місцевий час під UTC'), air.lt >= Math.min(st.msgs.length, 5), air.lt);
  await scan('Ефір');
  if (wide) ok(T('ПК: «Ефір» і «Виклик» поруч (дві колонки)'), await p.evaluate(() => { const a = document.getElementById('s-air').getBoundingClientRect(), c = document.getElementById('s-call').getBoundingClientRect(); return a.width > 300 && c.width > 300 && c.left >= a.right - 1 && Math.abs(a.top - c.top) < 2; }));
  if (wide) ok(T('ПК: ОДИН спільний верх над двома колонками (діапазон, гучність, смітник, RX/АВТО/TX — один раз)'), await p.evaluate(() => { const vis = e => e && e.offsetHeight > 0; const tops = [...document.querySelectorAll('.top')].filter(vis), u = tops[0], r = u && u.getBoundingClientRect();
    return tops.length === 1 && [...document.querySelectorAll('.band')].filter(vis).length === 1 && ['rx', 'auto', 'tx'].every(i => u.contains(document.getElementById(i))) && r.width > innerWidth * 0.9; }));
  ok(T('діапазон у два рядки («40 м» над частотою)'), await p.evaluate(() => { const b = [...document.querySelectorAll('.band')].find(e => e.offsetHeight > 0), x = b && b.querySelector('b'), f = b && b.querySelector('.fq'); return !!(x && f) && x.getBoundingClientRect().bottom <= f.getBoundingClientRect().top + 2; }));

  await nav('call');
  const call = await p.evaluate(() => ({ n: document.querySelectorAll('#listC .m').length, h: [...document.querySelectorAll('#s-call .hdr span:not(.t)')].map(x => x.textContent.trim()),
    dst: [...document.querySelectorAll('#listC .m .ds')].filter(x => /км/.test(x.textContent)).length, zero: [...document.querySelectorAll('#listC .m .ds')].some(x => x.textContent.trim() === '0 км'),
    hm: document.querySelectorAll('#listC .m .hm').length, tag: [...document.querySelectorAll('#listC .m .tg')].filter(x => /вже є|сьогодні ще ні|нова/.test(x.textContent)).length,
    lt: [...document.querySelectorAll('#listC .m .ut small')].filter(x => x.textContent.trim()).length, txp: !!document.querySelector('#s-call .txp') && document.querySelector('#s-call .txp').offsetHeight > 50 }));
  ok(T('Виклик: ті самі стовпчики, що й Ефір'), JSON.stringify(call.h) === JSON.stringify(air.h), JSON.stringify(call.h) + ' ≠ ' + JSON.stringify(air.h));
  ok(T('Виклик: рядки є (' + st.mycall.length + ' у знімку)'), st.mycall.length === 0 || call.n > 0, call.n);
  const otherM = st.mycall.filter(m => m.from && m.from !== st.my && m.dist && m.dist !== '0 км');
  ok(T('Виклик: відстань у км для чужих станцій'), otherM.length === 0 || call.dst > 0, call.dst);
  ok(T('Виклик: свої повідомлення без «0 км»'), !call.zero);
  ok(T('Виклик: «Приймав N тому», якщо є у даних'), !st.mycall.some(m => m.hm) || call.hm > 0, call.hm);
  ok(T('Виклик: мітки «вже є / сьогодні ще ні», якщо є у даних'), !st.mycall.some(m => m.tagA) || call.tag > 0, call.tag);
  ok(T('Виклик: місцевий час під UTC'), call.n === 0 || call.lt > 0, call.lt);
  ok(T('Виклик: панель «Передача» видно'), call.txp);
  await scan('Виклик');
  if (process.env.FX_CONTEST) ok(T('показ режиму змагань'), /UKR · № 0013/.test(await p.evaluate(() => document.body.innerText)));

  await nav('log');
  const lg = JSON.parse(fx('log'));
  const lrows = await p.evaluate(() => document.querySelectorAll('#logB .lq').length);
  ok(T('Журнал: рядки є (' + (lg.total || (lg.list || []).length) + ' у знімку)'), lrows > 0, lrows);
  if (wide) ok(T('ПК: журнал кількома колонками'), await p.evaluate(() => { const r = [...document.querySelectorAll('#logB .lq')].slice(0, 2).map(e => e.getBoundingClientRect()); return r.length < 2 || Math.abs(r[0].top - r[1].top) < 2; }));
  // смуги між датами: є, «N QSO» = рядкам цього дня, дати спадають; на ПК — на всю ширину сітки
  const ld = await p.evaluate(() => { const B = document.getElementById('logB'), g = []; let c = null;
    for (const e of B.children) { if (e.classList.contains('lday')) { const m = /(\d\d)\.(\d\d)\.(\d{4})/.exec(e.textContent), n = /(\d+)\s*QSO/.exec(e.textContent);
        c = { d: m ? m[3] + m[2] + m[1] : '', n: n ? +n[1] : -1, rows: 0, w: e.getBoundingClientRect().width }; g.push(c); }
      else if (e.classList.contains('lq') && c) c.rows++; }
    return { g, first: B.firstElementChild && B.firstElementChild.className, bw: B.clientWidth }; });
  const days = [...new Set(lg.list.map(q => q.date))];
  ok(T('Журнал: смуга перед першим рядком'), ld.first === 'lday', ld.first);
  ok(T('Журнал: смуга на кожен день (' + days.length + ')'), ld.g.length === days.length, ld.g.length);
  ok(T('Журнал: «N QSO» у смузі = рядкам дня'), ld.g.length > 0 && ld.g.every(x => x.n === x.rows && x.n > 0), JSON.stringify(ld.g.filter(x => x.n !== x.rows)));
  ok(T('Журнал: дати смуг спадають'), ld.g.every((x, i) => /^\d{8}$/.test(x.d) && (i === 0 || x.d < ld.g[i - 1].d)), ld.g.map(x => x.d).join(','));
  if (wide) ok(T('ПК: смуга дати на всю ширину сітки'), ld.g.every(x => x.w >= ld.bw * 0.95), JSON.stringify(ld.g.map(x => Math.round(x.w))) + ' / ' + ld.bw);
  // QSL з журналу: картка малюється (тло — згенероване, як «Своє тло» без файла)
  await p.evaluate(() => { const q = LOG[0]; logQsl(q.id); }); await p.waitForTimeout(2500);
  const qs = await p.evaluate(() => { const on = !!document.querySelector('#dQsl.on'), im = document.getElementById('qsI');
    if (!window.QCV) return { on, w: 0 }; const c = QCV, g = c.getContext('2d'), d = g.getImageData(0, 0, c.width, c.height).data, set = new Set();
    for (let i = 0; i < d.length; i += 4 * 997) set.add((d[i] >> 4) + ',' + (d[i + 1] >> 4) + ',' + (d[i + 2] >> 4));
    return { on, w: c.width, h: c.height, col: set.size, img: im && im.naturalWidth, t: (document.getElementById('qsT') || {}).textContent }; });
  ok(T('QSL: вікно відкрито для ' + lg.list[0].call), qs.on && /QSL для/.test(qs.t || ''), JSON.stringify(qs));
  ok(T('QSL: картка намальована (не порожня)'), qs.w > 100 && qs.col > 20 && qs.img > 100, JSON.stringify(qs));
  await scan('QSL'); await p.evaluate(() => close_());
  await scan('Журнал');
  await p.evaluate(() => openCal()); await p.waitForTimeout(1200);
  const cal = await p.evaluate(() => document.querySelectorAll('#calG .dd.h').length);
  await p.evaluate(() => close_());
  ok(T('Журнал: календар позначає дні з QSO'), cal > 0, cal);

  // Спектр: водоспад малюється, шкала частот над ним, мітки циклів
  await nav('spec'); await p.waitForTimeout(2500);
  const sp = await p.evaluate(() => { const px = (id, y0, y1) => { const c = document.getElementById(id); if (!c || !c.width || !c.height) return { w: 0 }; const g = c.getContext('2d'), H = c.height,
      d = g.getImageData(0, Math.floor(H * y0), c.width, Math.max(1, Math.floor(H * (y1 - y0)))).data, set = new Set(); let lit = 0;
      for (let i = 0; i < d.length; i += 4 * 7) { set.add((d[i] >> 3) + ',' + (d[i + 1] >> 3) + ',' + (d[i + 2] >> 3)); if (d[i + 3] && (d[i] + d[i + 1] + d[i + 2]) > 60) lit++; }
      return { w: c.width, h: H, col: set.size, lit }; };
    return { wf: px('wf', 0, 0.3), scale: px('spc', 0, 0.36), over: px('wfo', 0, 1), gray: (() => { const c = document.getElementById('spc'), d = c.getContext('2d').getImageData(0, 0, c.width, Math.floor(c.height * 0.36)).data; let n = 0; for (let i = 0; i < d.length; i += 4) if (Math.abs(d[i] - 158) < 30 && Math.abs(d[i + 1] - 158) < 30 && Math.abs(d[i + 2] - 158) < 30) n++; return n; })() }; });
  ok(T('Спектр: водоспад намальовано (не порожній)'), sp.wf.w > 100 && sp.wf.col > 2 && sp.wf.lit > 50, JSON.stringify(sp.wf));
  ok(T('Спектр: підписи частот над водоспадом'), sp.gray > 30, sp.gray);
  ok(T('Спектр: межі циклів і мітки повідомлень'), sp.over.lit > 20, JSON.stringify(sp.over));
  await scan('Спектр');
  await nav('map'); await p.waitForTimeout(1200);
  const mp = await p.evaluate(() => ({ land: (MAP.land || []).length, w: document.getElementById('mapc').getBoundingClientRect().width }));
  ok(T('Карта: є суша'), mp.land > 5, mp.land);
  ok(T('Карта: докладні контури країн зі станції (api/atlas, без CDN)'), mp.land > 150, mp.land);
  ok(T('Карта: на всю ширину'), mp.w > w * 0.9, mp.w);
  await scan('Карта');

  await p.evaluate(() => openBands()); await p.waitForTimeout(1200);
  const bn = await p.evaluate(() => document.querySelectorAll('#bandB .bi').length);
  ok(T('Діапазони: список частот'), bn > 5, bn);
  await p.evaluate(() => close_());

  // VOX через сайт: смужка «Встановлено» → підтвердження (api/cmd?c=vox)
  if (st.vox) {
    const bar = await p.evaluate(() => getComputedStyle(document.getElementById('voxw')).display !== 'none');
    ok(T('VOX: смужка підтвердження через сайт'), bar);
    if (bar) { await p.click('#voxw button'); await p.waitForTimeout(1200); ok(T('VOX: «Встановлено» підтверджує'), p.__vox === 1); }
  }

  await nav('opt'); await p.waitForTimeout(800);
  if (wide) {
    const o = await p.evaluate(() => ({ menu: document.querySelectorAll('#optB .omenu .sh').length, sel: document.querySelectorAll('#optB .omenu .sh.sel').length, items: document.querySelectorAll('#optB .obody .sb.on > *').length }));
    ok(T('Опції: меню розділів зліва (' + o.menu + ')'), o.menu >= 8, o.menu);
    ok(T('Опції: вибраний розділ справа не порожній'), o.sel === 1 && o.items > 0, JSON.stringify(o));
    await p.evaluate(() => { const x = [...document.querySelectorAll('#optB .omenu .sh')].find(e => /Трансивер/.test(e.textContent)); x && x.click(); }); await p.waitForTimeout(500);
    ok(T('Опції: інший розділ відкривається справа'), /Трансивер/.test(await p.evaluate(() => (document.querySelector('#optB .obody h2') || {}).textContent || '')));
  } else {
    const o = await p.evaluate(() => ({ sh: document.querySelectorAll('#optB .sh').length, on: document.querySelectorAll('#optB .sb.on > *').length }));
    ok(T('Опції: розділи і відкритий розділ не порожній'), o.sh >= 8 && o.on > 0, JSON.stringify(o));
  }
  // кожен розділ Опцій відкривається і не порожній; значення без undefined/null/NaN
  const secs = JSON.parse(fx('opts')).sections.map(x => x.id);
  const empty = [], badv = [];
  for (const id of secs) {
    const r = await p.evaluate(id => { if (!document.getElementById('sb_' + id) && !document.querySelector('#optB .sh[onclick*="\'' + id + '\'"]')) return { skip: 1 };
      const b0 = document.getElementById('sb_' + id); if (!b0 || !b0.classList.contains('on')) secTog(id);
      const b = document.getElementById('sb_' + id); if (!b) return { n: -1 };
      return { n: b.children.length, on: b.classList.contains('on'), t: b.innerText, vals: [...b.querySelectorAll('input,select')].map(e => e.value) }; }, id);
    await p.waitForTimeout(150);
    if (r.skip) continue;
    if (!(r.on && r.n > 0 && r.t.trim())) empty.push(id + ':' + r.n);
    if (BAD.test(r.t) || r.vals.some(v => BAD.test(v))) badv.push(id);
    if (!wide) await scan('Опції/' + id);
  }
  ok(T('Опції: кожен розділ відкривається і не порожній (' + secs.length + ')'), !empty.length, empty.join(' '));
  ok(T('Опції: значення без undefined/null/NaN'), !badv.length, badv.join(' '));
  if (wide) await scan('Опції');
  // C2: куди відкрито зараз
  await nav('air');
  const op = await p.evaluate(w => { const v = document.getElementById(w ? 'openC' : 'openA'); return { a: v.textContent, va: v.offsetHeight > 0, c: document.getElementById('openC').textContent }; }, wide); // ПК: один спільний верх (рядок «Виклику»)
  ok(T('«Куди відкрито»: рядок у Ефірі й Виклику'), op.va && op.a.indexOf(OPEN) >= 0 && op.c.indexOf(OPEN) >= 0, JSON.stringify(op));
  await p.click(wide ? '#openC' : '#openA'); await p.waitForTimeout(800);
  ok(T('«Куди відкрито»: дотик — карта «мене чули»'), await p.evaluate(() => cur === 'map' && MAP.heard === true));
  // F1: швидкі клавіші як у WSJT-X
  await nav('call'); p.__cmds = [];
  for (const k of ['F1', 'F3', 'F6']) await p.keyboard.press(k);
  await p.keyboard.press('Escape'); await p.waitForTimeout(800);
  ok(T('клавіші: F1/F3/F6 — кроки Виклик/Рапорт/73, Esc — стоп (усе POST)'), JSON.stringify(p.__cmds) === JSON.stringify(['fn:6/POST', 'fn:2/POST', 'fn:5/POST', 'stop/POST']), JSON.stringify(p.__cmds));
  await p.evaluate(() => openBands()); await p.waitForTimeout(500); p.__cmds = []; await p.keyboard.press('Escape'); await p.waitForTimeout(500);
  ok(T('клавіші: Esc при відкритому вікні — лише закрити вікно'), p.__cmds.length === 0 && await p.evaluate(() => !document.querySelector('#dBand.on')), JSON.stringify(p.__cmds));
  // W2: зв'язок зі станцією
  const lv = () => p.evaluate(() => { const e = document.getElementById('live'); return { cls: e.className, vis: getComputedStyle(e).display !== 'none', t: e.textContent }; });
  let L = await lv(); ok(T('зв\'язок: «на зв\'язку» (через сайт — крапка)'), L.cls === 'ok' && L.vis, JSON.stringify(L));
  p.__down = 1; await p.waitForTimeout(8000); L = await lv();
  ok(T('зв\'язок: станція недосяжна — «Перепідключаюсь…»'), L.cls === 're' && /Перепідключаюсь/.test(L.t), JSON.stringify(L));
  p.__down = 0; await p.waitForTimeout(4000); L = await lv(); ok(T('зв\'язок: відновився — знову «на зв\'язку»'), L.cls === 'ok', JSON.stringify(L));
  p.__freeze = st.utc; await p.waitForTimeout(12500); L = await lv(); ok(T('зв\'язок: час станції стоїть — «Дані застарілі»'), L.cls === 'st' && /застарілі/.test(L.t), JSON.stringify(L));
  p.__freeze = 0;
  ok(T('помилок JavaScript: ' + errs.length), errs.length === 0, JSON.stringify(errs.slice(0, 3)));
  await p.close();
}

(async () => {
  const b = await chromium.launch();
  await check(b, 384, 800, 'Телефон 384');
  await check(b, 1400, 900, 'ПК 1400');
  await b.close();
  console.log(fail ? 'СПРАВЖНІ ДАНІ: ПРОВАЛЕНО' : 'СПРАВЖНІ ДАНІ: УСЕ ЗЕЛЕНЕ'); process.exit(fail);
})();
