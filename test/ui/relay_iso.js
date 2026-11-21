// К1 (20.11): ізоляція станцій на спільному домені ретранслятора без піддоменів — сесія в шляху /d/<id>/s/<токен>/, cookie немає.
// Справжній Chromium: вхід на станцію-жертву, її сторінка працює; сторінка станції-зловмисника на тому ж домені сесію жертви не отримує.
// Запуск: node relay_iso.js <java> <classpath>   (test_quick передає J і класи)
const { chromium } = require('playwright');
const { spawn } = require('child_process');

const java = process.argv[2] || 'java', cp = process.argv[3];
let fails = 0;
const ok = (w, c, got) => { console.log((c ? '  ✓ ' : '  ✗ ') + w + (c ? '' : ' → ' + got)); if (!c) fails++; };

(async () => {
  const h = spawn(java, ['-cp', cp, 'RelayIsoHarness'], { stdio: ['pipe', 'pipe', 'inherit'] });
  const port = await new Promise((res, rej) => {
    let buf = '';
    h.stdout.on('data', d => { buf += d; const m = buf.match(/PORT (\d+)/); if (m) res(m[1]); });
    setTimeout(() => rej(new Error('стенд не стартував')), 30000);
  });
  const R = 'http://localhost:' + port;
  const b = await chromium.launch({ args: ['--disable-dev-shm-usage'] });
  try {
    const ctx = await b.newContext();
    const pg = await ctx.newPage();
    await pg.goto(R + '/');
    await pg.fill('input[name=call]', 'UT1VIC');
    await pg.fill('input[type=password]', 'victim-pass-4321');
    await Promise.all([pg.waitForNavigation(), pg.press('input[type=password]', 'Enter')]);
    const own = pg.url();
    ok('вхід → /d/victimdev01/s/<токен>/', /\/d\/victimdev01\/s\/[A-Za-z0-9_-]{16,128}\/$/.test(own), own);
    await pg.waitForFunction(() => document.getElementById('o').textContent !== '…', null, { timeout: 10000 });
    const ownTxt = await pg.textContent('#o');
    ok('своя сторінка станції читає свій стан (відносні адреси)', ownTxt.includes('VICTIM-STATE-42'), ownTxt);
    const cookies = await ctx.cookies();
    ok('браузер не тримає cookie сесії', !cookies.some(c => c.name === 'ft8ua_s'), JSON.stringify(cookies));
    // зловмисник входить на СВОЮ станцію (окремий браузер) і дає жертві посилання на свою сторінку
    const ac = await b.newContext(), ap = await ac.newPage();
    await ap.goto(R + '/');
    await ap.fill('input[name=call]', 'UT9ROG');
    await ap.fill('input[type=password]', 'rogue-pass-9999');
    await Promise.all([ap.waitForNavigation(), ap.press('input[type=password]', 'Enter')]);
    const link = ap.url();
    await ac.close();
    const rg = await ctx.newPage();
    await rg.goto(link);
    await rg.waitForFunction(() => document.getElementById('o').textContent.startsWith('DONE'), null, { timeout: 15000 });
    const t = await rg.textContent('#o');
    ok('сторінка чужої станції не читає стан жертви', !t.includes('VICTIM-STATE-42'), t);
    ok('запити чужої сторінки до жертви — 401 (без сесії)', /^DONE 401:.* \| 401:.* \| POST401$/.test(t), t);
  } catch (e) {
    ok('сценарій', false, e.message);
  } finally {
    await b.close();
    h.stdin.end();
  }
  console.log(fails === 0 ? 'ІЗОЛЯЦІЯ СТАНЦІЙ: УСЕ ЗЕЛЕНЕ' : 'ІЗОЛЯЦІЯ СТАНЦІЙ: ПРОВАЛЕНО ' + fails);
  process.exit(fails === 0 ? 0 : 1);
})();
