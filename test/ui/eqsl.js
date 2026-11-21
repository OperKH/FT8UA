// eQSL як людина (див. run_eqsl.sh). node eqsl.js <port> <data-dir>
const KEY = process.env.FT8UA_KEY ? '#k=' + process.env.FT8UA_KEY : ''; // 21.11 (2а): ключ власника — як у вікна ПК в режимі браузера
const { chromium } = require('playwright');
const fs = require('fs');
const port = process.argv[2] || 7074, D = process.argv[3] || '.', MAIL = D + '/mail.txt';
let fails = 0; const ok = (c, m) => { console.log((c ? 'OK   ' : 'FAIL ') + m); if (!c) fails++; };
const mails = () => { try { return fs.readFileSync(MAIL, 'utf8').split('\n').filter(Boolean); } catch (e) { return []; } };
// усі тости, які людина бачила (текст у момент показу)
const spy = () => { window.__toasts = []; const t = document.getElementById('toast');
  new MutationObserver(() => { if (t.style.display === 'block' && t.textContent) window.__toasts.push(t.textContent); }).observe(t, { attributes: true, childList: true, characterData: true, subtree: true }); };
const toasts = p => p.evaluate(() => window.__toasts.splice(0));
// рядок журналу з позивним і часом; мітка «QSL ✉» видима й не обрізана
const row = (p, call, hm) => p.evaluate(([call, hm]) => {
  const r = [...document.querySelectorAll('#logB .lq')].find(x => x.querySelector('.cl').textContent === call && x.textContent.includes(hm));
  if (!r) return null;
  const e = [...r.querySelectorAll('*')].find(x => !x.children.length && /QSL ✉/.test(x.textContent)), box = r.querySelector('.r5') || r;
  let seen = false;
  if (e) { // мітка повністю в рядку, не обрізана «…» і не перекрита кнопками
    e.scrollIntoView({ block: 'center' });
    const a = e.getBoundingClientRect(), b = box.getBoundingClientRect(), c = e.closest('.st');
    const top = document.elementFromPoint(a.left + a.width / 2, a.top + a.height / 2);
    seen = a.width > 0 && a.left >= b.left - 1 && a.right <= b.right + 1 && (!c || c.scrollWidth <= c.clientWidth) && (top === e || e.contains(top)) && getComputedStyle(e).visibility !== 'hidden';
  }
  return { eqsl: !!e, seen, text: box.textContent };
}, [call, hm]);
async function openLog(p) { if (await p.isVisible('#dVox.on')) await p.click('#dVox .a button'); /* «Пізніше» */ await p.click('.nav a[data-s="log"]'); await p.waitForTimeout(1500); }
async function qslOf(p, call, hm) {
  await p.evaluate(([call, hm]) => { const r = [...document.querySelectorAll('#logB .lq')].find(x => x.querySelector('.cl').textContent === call && x.textContent.includes(hm));
    [...r.querySelectorAll('button')].find(b => /QSL/.test(b.textContent)).click(); }, [call, hm]);
  await p.waitForSelector('#dQsl.on'); await p.waitForFunction(() => !/шукаю/.test(document.getElementById('qsM').textContent), null, { timeout: 8000 });
  return p.evaluate(() => { const m = document.getElementById('qsM'); return { text: m.textContent, disabled: m.disabled }; });
}
(async () => {
  const b = await chromium.launch();
  const phone = await (await b.newContext({ viewport: { width: 384, height: 800 }, isMobile: true, hasTouch: true, deviceScaleFactor: 2 })).newPage();
  const errs = []; phone.on('pageerror', e => errs.push(String(e)));
  await phone.goto(`http://127.0.0.1:${port}/` + KEY); await phone.waitForTimeout(3000); await phone.evaluate(spy);
  await openLog(phone);
  let r0 = await row(phone, 'HA5XX', '09:30');
  ok(r0 && !r0.eqsl, '[384] журнал: HA5XX 09:30 є, QSL поштою ще не надсилали' + (r0 ? '' : ' (рядка немає)'));
  let m = await qslOf(phone, 'HA5XX', '09:30');
  ok(/ha5xx@example\.com/.test(m.text) && !m.disabled, '[384] вікно QSL: кнопка «E-mail: ha5xx@…» — ' + m.text.trim());
  await phone.click('#qsM'); await phone.waitForTimeout(2500);
  let t = await toasts(phone);
  ok(mails().length === 1 && /ha5xx@example\.com/.test(mails()[0]), '[384] пошту відкрито один раз (заглушка): ' + mails().length);
  ok(t.some(x => /QSL поштою для HA5XX: лист відкрито/.test(x)), '[384] тост «QSL поштою для HA5XX: лист відкрито …»: ' + JSON.stringify(t));
  m = await phone.evaluate(() => document.getElementById('qsM').textContent);
  ok(/Вже надіслано \d\d\.\d\d \d\d:\d\d/.test(m), '[384] кнопка в QSL: «Вже надіслано ДД.ММ ЧЧ:ММ» — ' + m.trim());
  await phone.click('#dQsl .a button'); await phone.waitForTimeout(800);
  r0 = await row(phone, 'HA5XX', '09:30');
  ok(r0 && r0.eqsl && r0.seen, '[384] журнал одразу: «QSL ✉» видно й не обрізано — ' + (r0 && r0.text));
  const r1 = await row(phone, 'HA5XX', '08:15');
  ok(r1 && !r1.eqsl, '[384] інше QSO з HA5XX (08:15) — без мітки');
  // повтор — лише після підтвердження
  m = await qslOf(phone, 'HA5XX', '09:30');
  ok(/Вже надіслано/.test(m.text), '[384] повторне відкриття QSL: «Вже надіслано …» — ' + m.text.trim());
  await phone.click('#qsM'); await phone.waitForTimeout(1500);
  const hold = await phone.evaluate(() => document.getElementById('dHold').classList.contains('on') ? document.getElementById('hdB').textContent : '');
  ok(/вже надсилали/.test(hold), '[384] повтор: спершу підтвердження — ' + JSON.stringify(hold));
  ok(mails().length === 1, '[384] без підтвердження другого листа немає: ' + mails().length);
  await phone.click('#dHold .a button'); await phone.waitForTimeout(500);
  // помилка пошти — зрозумілий тост, мітки немає
  fs.writeFileSync(MAIL + '.fail', '1'); await toasts(phone);
  await qslOf(phone, 'OK1AB', '10:15'); await phone.click('#qsM'); await phone.waitForTimeout(2500);
  t = await toasts(phone);
  ok(t.some(x => /не вдалося|помилка/i.test(x)), '[384] збій пошти — тост з причиною: ' + JSON.stringify(t));
  fs.unlinkSync(MAIL + '.fail');
  await phone.click('#dQsl .a button'); await phone.waitForTimeout(800);
  r0 = await row(phone, 'OK1AB', '10:15'); ok(r0 && !r0.eqsl, '[384] після збою OK1AB — без мітки');
  // масове: надіслані позначені й не вибрані
  await phone.click('#lmb'); await phone.waitForSelector('#dQb.on');
  const qb = await phone.evaluate(() => [...document.querySelectorAll('#qbL label')].map(l => ({ t: l.textContent, c: l.querySelector('input').checked })));
  const ha = qb.find(x => /HA5XX/.test(x.t) && /09:30/.test(x.t)), okb = qb.find(x => /OK1AB/.test(x.t));
  ok(ha && /вже надіслано/i.test(ha.t) && !ha.c, '[384] масове: HA5XX 09:30 позначено «вже надіслано» і не вибрано — ' + (ha && ha.t));
  await phone.click('text=Сьогодні, ще не надсилали'); await phone.waitForTimeout(300);
  const sel = await phone.evaluate(() => [...document.querySelectorAll('#qbL label')].filter(l => l.querySelector('input').checked).map(l => l.textContent));
  ok(sel.length === 2 && !sel.some(x => /09:30/.test(x)) && okb, '[384] «Сьогодні, ще не надсилали» — лише ненадіслані: ' + JSON.stringify(sel));
  ok(errs.length === 0, '[384] без помилок JS' + (errs.length ? ': ' + errs[0] : ''));
  // ПК 1400
  const pc = await (await b.newContext({ viewport: { width: 1400, height: 900 } })).newPage();
  await pc.goto(`http://127.0.0.1:${port}/` + KEY); await pc.waitForTimeout(3000); await openLog(pc);
  r0 = await row(pc, 'HA5XX', '09:30');
  ok(r0 && r0.eqsl && r0.seen, '[1400] журнал: «QSL ✉» видно — ' + (r0 && r0.text));
  await b.close();
  console.log(fails ? 'ПРОВАЛЕНО: ' + fails : 'eQSL: УСЕ ЗЕЛЕНЕ'); process.exit(fails ? 1 : 0);
})();
