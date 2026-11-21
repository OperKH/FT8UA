// Сторінка на ЗНІМКУ СПРАВЖНІХ ДАНИХ (test/ui/fx/*.json) без сервера: усі /api/… — з файлів. Спільне для realdata.js і shots.js.
const fs = require('fs'), path = require('path');
const FX = path.join(__dirname, 'fx');
const V = path.resolve(__dirname, '../..');
const LAND = path.join(V, 'assets/land_rough.json');
// Як ядро (WebApi.page): рядки «/*#include ім'я*/» → вміст модуля з тієї самої теки
const expand = f => fs.readFileSync(f, 'utf8').split('\n').map(l => { const m = /^\s*\/\*#include ([A-Za-z0-9_.-]+)\*\/\s*$/.exec(l); const g = m && path.join(path.dirname(f), m[1]); return g && fs.existsSync(g) ? fs.readFileSync(g, 'utf8').replace(/\n$/, '') : l; }).join('\n');
// CSP — та сама, що віддає ядро (Http.CSP): сторінка має працювати під нею без жодного порушення
const CSP = (() => { const j = fs.readFileSync(path.join(V, 'core/src/ua/ft8ua/core/web/Http.java'), 'utf8'); const m = /String CSP = ([^;]*(?:;[^;]*)*?);\n/.exec(j); return m ? m[1].match(/"((?:[^"\\]|\\.)*)"/g).map(x => x.slice(1, -1)).join('') : ''; })();
const fx = n => { const f = path.join(FX, 'fx_' + n + '.json'); return fs.existsSync(f) ? fs.readFileSync(f, 'utf8') : null; };

async function page(b, html, w, h, extra, evil) {
  const p = await b.newPage({ viewport: { width: w, height: h } });
  const errs = []; p.on('pageerror', e => errs.push(String(e)));
  p.on('dialog', d => d.accept());
  p.on('console', m => { if (/Content Security Policy/i.test(m.text())) errs.push('CSP: ' + m.text().slice(0, 160)); });
  const st = Object.assign(JSON.parse(evil ? evil(fx('state')) : fx('state')), { web: true, plat: 'remote' }, extra || {}); // як через сайт / мережу
  if (process.env.FX_CONTEST) st.ct = 'UKR · № 0013 · 12 QSO'; // перевірка показу режиму змагань
  if (!st.vox) st.vox = { b: st.bandHz || 7074000, t: '40 м · 7,074 МГц · USB', seq: 1 }; // чекає підтвердження VOX
  p.__vox = 0;
  await p.route('**/*', r => {
    const u = new URL(r.request().url()), a = u.pathname.replace(/^\/+/, '');
    if (a === '' || a.endsWith('.html')) return r.fulfill({ contentType: 'text/html; charset=utf-8', headers: { 'Content-Security-Policy': CSP }, body: expand(html) });
    if (a === 'api/state') {
      if (p.__down) return r.abort(); // станція недосяжна
      const t0 = p.__t0 || (p.__t0 = Date.now()), cur = Object.assign({}, st, { utc: p.__freeze ? p.__freeze : st.utc + (Date.now() - t0) }); // годинник станції йде (або «завис»)
      return r.fulfill({ contentType: 'application/json', body: JSON.stringify(p.__vox ? Object.assign(cur, { vox: undefined }) : cur) });
    }
    if (a === 'api/cmd') (p.__cmds = p.__cmds || []).push(u.searchParams.get('c') + (u.searchParams.get('o') ? ':' + u.searchParams.get('o') : '') + '/' + r.request().method());
    if (a === 'api/voxok' || (a === 'api/cmd' && u.searchParams.get('c') === 'vox')) { p.__vox = 1; return r.fulfill({ contentType: 'application/json', body: '{"ok":true}' }); }
    if (a === 'api/atlas') return r.fulfill({ contentType: 'application/json', body: fs.readFileSync(path.join(V, 'assets/countries-110m.json'), 'utf8') });
    if (a === 'api/land') return r.fulfill({ contentType: 'application/json', body: fs.readFileSync(LAND, 'utf8') });
    const n = a.replace(/^api\//, '');
    const body = fx(n) != null && evil ? evil(fx(n)) : fx(n);
    if (body != null) return r.fulfill({ contentType: 'application/json', body });
    if (/^https?:\/\/cdn\./.test(r.request().url())) return r.abort(); // без інтернету — грубий контур
    return r.fulfill({ contentType: 'application/json', body: a.startsWith('api/') ? '{}' : '' });
  });
  await p.goto('http://fx.local/'); await p.waitForTimeout(2500);
  return { p, errs, st };
}
module.exports = { page, fx, V, expand, CSP };
