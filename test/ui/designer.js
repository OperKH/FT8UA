// Обхід «агента-дизайнера»: проходить екран web/ua2.html як радіоаматор і робить знімки кожного кроку
// на знімку справжніх даних телефона (test/ui/fx). Перед збіркою: node test/ui/designer.js [тека] → переглянути знімки.
// Розміри: телефон 384×800 і 412×915, ПК 1400×900; теми Шек/Поле; англійська. Також друкує автоматичні зауваги:
// текст < 11 px на телефоні, кнопки < 40 px, обрізаний (переповнений) текст, накладання на нижню панель,
// контраст тексту з тлом за WCAG (< 4,5:1; великий < 3:1) — тло з урахуванням напівпрозорих шарів і opacity.
// Без сервера, без передачі. UA2_HTML=… — інший файл екрана.
const pw = require('playwright');
const BROWSER = process.env.DESIGN_BROWSER || 'chromium'; // chromium (Android WebView, Windows WebView2) або webkit (Linux WebKitGTK)
const path = require('path'), fs = require('fs');
const { page, V } = require('./fxpage');
const UA2 = process.env.UA2_HTML || path.join(V, 'web/ua2.html');
const OUT = path.resolve(process.argv[2] || path.join(V, 'test/ui/out/designer'));
const ONLY = process.env.DESIGN_ONLY || ''; // напр. «384» — лише один розмір

// водоспад з повідомлень знімка (як у realdata.js), щоб Спектр не був порожнім
async function spec(p, st) {
  let wseq = 1000;
  await p.route('**/api/spec*', r => { const now = st.utc + (Date.now() - (p.__t0 || Date.now())), sl = st.slot || 15000, c0 = Math.floor(now / sl) * sl, rows = [];
    for (let k = 0; k < 40; k++) { const b = Buffer.alloc(512); for (let i = 0; i < 512; i++) b[i] = 40 + ((i * 7 + k * 13 + wseq) % 5);
      st.msgs.slice(0, 12).forEach(m => { const c = Math.round(m.hz / 3000 * 512); for (let i = c; i < c + 8 && i < 512; i++) b[i] = 40 + Math.max(4, 24 + m.snr); }); rows.push(b.toString('base64')); }
    wseq += rows.length;
    const marks = st.msgs.slice(0, 12).map((m, i) => ({ u: c0 - sl * (1 + (i % 2)), hz: m.hz, t: m.txt, k: m.me ? 2 : m.cq ? 1 : 0, w: !!m.wk }));
    return r.fulfill({ contentType: 'application/json', body: JSON.stringify({ rows, seq: wseq, now, sl, marks, txhz: st.txhz || 0 }) }); });
  await p.route('**/api/qsl', r => r.fulfill({ contentType: 'application/json', body: JSON.stringify({ kind: 'gen', gen: '1:12345', qrzMail: false }) }));
  await p.route('**/ua2_en.json', r => r.fulfill({ contentType: 'application/json', body: fs.readFileSync(path.join(V, 'web/ua2_en.json'), 'utf8') }));
}

// автоматичні зауваги до того, що зараз видно
const AUDIT = () => {
  const vis = e => { const r = e.getBoundingClientRect(), s = getComputedStyle(e); return r.width > 0 && r.height > 0 && s.visibility !== 'hidden' && s.display !== 'none' && r.bottom > 0 && r.top < innerHeight && r.right > 0 && r.left < innerWidth; };
  const top = e => { const r = e.getBoundingClientRect(), x = r.left + r.width / 2, y = r.top + r.height / 2; const t = document.elementFromPoint(Math.min(innerWidth - 1, Math.max(0, x)), Math.min(innerHeight - 1, Math.max(0, y))); return t && (t === e || e.contains(t) || t.contains(e)); };
  const nm = e => (e.id ? '#' + e.id : e.tagName.toLowerCase() + (e.className && typeof e.className === 'string' ? '.' + e.className.split(' ')[0] : '')) + ' «' + (e.innerText || e.value || e.getAttribute('aria-label') || '').trim().slice(0, 24).replace(/\s+/g, ' ') + '»';
  const small = [], tiny = [], clip = [], low = [];
  const P = s => { const m = /rgba?\(([^)]+)\)/.exec(s); if (!m) return null; const a = m[1].split(/[ ,\/]+/).filter(Boolean).map(parseFloat); return [a[0], a[1], a[2], a.length > 3 ? a[3] : 1]; };
  const Lu = c => c.slice(0, 3).reduce((s, v, i) => { v /= 255; v = v <= .03928 ? v / 12.92 : Math.pow((v + .055) / 1.055, 2.4); return s + v * [.2126, .7152, .0722][i]; }, 0);
  const ov = (a, b) => [0, 1, 2].map(i => a[i] * a[3] + b[i] * (1 - a[3])).concat(1);
  const bgOf = e => { const st = []; for (let x = e; x && x.nodeType === 1; x = x.parentElement) { const c = P(getComputedStyle(x).backgroundColor); if (c && c[3] > 0) { st.push(c); if (c[3] >= 1) break; } } let b = P(getComputedStyle(document.body).backgroundColor) || [0, 0, 0, 1]; for (let i = st.length - 1; i >= 0; i--) b = ov(st[i], b); return b; };
  const phone = innerWidth <= 900;
  document.querySelectorAll('body *').forEach(e => {
    if (!vis(e) || !top(e)) return;
    const own = [...e.childNodes].some(n => n.nodeType === 3 && n.textContent.trim());
    const s = getComputedStyle(e);
    if (own && phone && parseFloat(s.fontSize) < 11) small.push(nm(e) + ' ' + s.fontSize);
    if (own && !e.closest(':disabled') && !(e.matches('.calc .dd') && !e.matches('.h,.s'))) { // недоступні дні календаря — навмисно бліді
      let op = 1; for (let x = e; x && x.nodeType === 1; x = x.parentElement) op *= parseFloat(getComputedStyle(x).opacity);
      const bg = bgOf(e), c = P(s.color); if (c && op > .2) { const fg = ov([c[0], c[1], c[2], c[3] * op], bg), l1 = Lu(fg), l2 = Lu(bg), cr = (Math.max(l1, l2) + .05) / (Math.min(l1, l2) + .05);
        const fs = parseFloat(s.fontSize), big = fs >= 24 || (parseInt(s.fontWeight) >= 700 && fs >= 18.66); if (cr < (big ? 3 : 4.5)) low.push(nm(e) + ' ' + cr.toFixed(2) + ':1'); } }
    if (own && (e.scrollWidth > e.clientWidth + 2) && (s.overflow === 'hidden' || s.textOverflow === 'ellipsis') && s.whiteSpace === 'nowrap') clip.push(nm(e));
    const tap = e.matches('button,a,[onclick],input[type=range],.sw,.sh,.pill');
    if (tap && phone) { const r = e.getBoundingClientRect(); if (Math.min(r.width, r.height) < 32) tiny.push(nm(e) + ' ' + Math.round(r.width) + '×' + Math.round(r.height)); }
  });
  const u = a => [...new Set(a)].slice(0, 12);
  return { small: u(small), tiny: u(tiny), clip: u(clip), low: u(low) };
};

async function walk(b, w, h, tag, opt) {
  const { p, errs, st } = await page(b, UA2, w, h, opt.extra);
  await spec(p, st);
  if (opt.theme) await p.evaluate(t => { document.documentElement.dataset.theme = t; }, opt.theme);
  if (opt.en) { await p.evaluate(() => l10nOn()); await p.waitForTimeout(1500); }
  await p.waitForTimeout(800);
  const pfx = tag + '_' + w;
  let n = 0;
  const shot = async (name, notes) => {
    const f = path.join(OUT, pfx + '_' + String(++n).padStart(2, '0') + '_' + name + '.png');
    await p.screenshot({ path: f, animations: 'disabled', timeout: 60000 });
    const a = await p.evaluate(AUDIT);
    const lines = [];
    if (a.small.length) lines.push('  дрібний текст: ' + a.small.join('; '));
    if (a.tiny.length) lines.push('  малі цілі: ' + a.tiny.join('; '));
    if (a.clip.length) lines.push('  обрізано: ' + a.clip.join('; '));
    if (a.low.length) lines.push('  контраст: ' + a.low.join('; '));
    console.log(path.basename(f) + (notes ? ' — ' + notes : '')); lines.forEach(l => console.log(l));
  };
  const nav = async s => { await p.evaluate(s => { close_(); const a = document.querySelector('.nav a[data-s=' + s + ']'); a && a.click(); }, s); await p.waitForTimeout(/map/.test(s) ? 6000 : 1200); };
  const ev = async (js, ms, arg) => { try { await p.evaluate(js, arg); } catch (e) { console.log('  ! ' + String(e).slice(0, 120)); } await p.waitForTimeout(ms || 900); };

  // 1. Перший погляд на Ефір (і смужка VOX через сайт)
  await nav('air'); await shot('efir');
  if (opt.full) {
    await ev(() => openVox()); await shot('vox_vikno'); await ev(() => close_(), 300);
    await ev(() => openLamp()); await shot('lampa'); await ev(() => close_(), 300);
  }
  // 2. Знайти і покликати: Виклик, кроки, що передаю
  await nav('call'); await shot('vyklyk');
  if (opt.full) {
    await ev(() => openSteps()); await shot('kroky'); await ev(() => close_(), 300);
    await ev(() => openVol()); await shot('guchnist'); await ev(() => close_(), 300);
    await ev(() => openBands()); await shot('diapazon'); await ev(() => close_(), 300);
  }
  // 3. Спектр, Карта
  await nav('spec'); await p.waitForTimeout(1500); await shot('spektr');
  await nav('map'); await shot('karta');
  // 4. Журнал: список, пошук, фільтр, календар, редагування, QSL
  await nav('log'); await shot('zhurnal');
  if (opt.full) {
    await p.fill('#lq', 'SP'); await p.waitForTimeout(900); await shot('zhurnal_poshuk'); await p.fill('#lq', ''); await p.waitForTimeout(600);
    await ev(() => openLogFlt()); await shot('filtr'); await ev(() => close_(), 300);
    await ev(() => openCal()); await shot('kalendar'); await ev(() => close_(), 300);
    await ev(() => { const r = document.querySelector('#logB [onclick^="logEdit"]'); r && r.click(); }); await shot('redaguvaty'); await ev(() => close_(), 300);
    await ev(() => { const r = document.querySelector('#logB [onclick^="logQsl"]'); r && r.click(); }, 1800); await shot('qsl'); await ev(() => close_(), 300);
  }
  // 5. Опції — кожен розділ
  await nav('opt'); await shot('opcii');
  if (opt.full) {
    const secs = await p.evaluate(() => [...document.querySelectorAll('#optB .sh')].map(e => (/secTog\('([^']+)'\)/.exec(e.getAttribute('onclick') || '') || [])[1]).filter(Boolean));
    for (const id of secs) {
      await ev(id => { const hd = document.querySelector('#optB .sh[onclick*="\'' + id + '\'"]'), b0 = document.getElementById('sb_' + id);
        if (hd && (!b0 || !b0.classList.contains('on'))) hd.click(); }, 500, id);
      await ev(id => { const hd = document.querySelector('#optB .sh[onclick*="\'' + id + '\'"]'), o = document.getElementById('optB');
        if (hd && o && innerWidth <= 900) o.scrollTop += hd.getBoundingClientRect().top - o.getBoundingClientRect().top; }, 300, id);
      await shot('opcii_' + id);
      if (w <= 900) await ev(id => { const hd = document.querySelector('#optB .sh[onclick*="\'' + id + '\'"]'), b0 = document.getElementById('sb_' + id); if (hd && b0 && b0.classList.contains('on')) hd.click(); }, 200, id);
    }
  }
  if (errs.length) console.log('Помилки JS:', errs.slice(0, 3));
  await p.close();
}

(async () => {
  fs.mkdirSync(OUT, { recursive: true });
  const b = await pw[BROWSER].launch();
  const runs = [
    ['shek', 384, 800, { full: 1 }], ['shek', 412, 915, { full: 1 }], ['shek', 1400, 900, { full: 1 }],
    ['pole', 384, 800, { theme: 'pole', full: 1 }], ['en', 384, 800, { en: 1 }], ['en', 1400, 900, { en: 1 }],
  ].filter(r => !ONLY || String(r[1]) === ONLY || r[0] === ONLY);
  for (const [tag, w, h, o] of runs) { console.log('== ' + tag + ' ' + w + '×' + h); await walk(b, w, h, tag, o); }
  await b.close();
  console.log('Знімки: ' + OUT);
})();
