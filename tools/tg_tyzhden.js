// Інфографіка для Telegram: тиждень відкритого альфа-тесту 21–27.11, одна картинка (1080 × за вмістом, довга, PNG).
// node tools/tg_tyzhden.js → docs/vypusky/tg/tyzhden-2026-11-27.png
// Цифри — з журналів тестерів (~/ft8ua-logy, 21–27.11 до 16:45 UTC, без тестових станцій; 122 звіти, QSO лише проведені FT8UA)
// і docs/pravky.md (записи 21–27.11 з позначками [0.1.6] / [0.1.7]).
const pw = require('playwright'), fs = require('fs'), path = require('path');
const R = path.resolve(__dirname, '..');
const logo = fs.readFileSync(path.join(R, 'assets/logo/ft8ua_znachok.svg'), 'utf8').replace(/<svg /, '<svg class="logo" ');
const OUT = path.join(R, 'docs/vypusky/tg/tyzhden-2026-11-27.png');
const H = [3,2,0,0,0,2,2,14,0,4,8,3,1,1,4,3,1,5,3,0,13,32,21,29]; // QSO за годинами UTC
const hb = (rows, max, c) => rows.map(r => `<div class=hr><span>${r[0]}</span><i style="width:${r[1] / max * 100}%;background:${c}"></i><span class=v>${r[1]}</span></div>`).join('');
const FUN = [['встановили', 59, '#4F5A66'], ['приймають', 29, '#5BA4F0'], ['передають', 16, '#F2C12E'], ['провели QSO', 9, '#4CC38A']];
const CSS = `
*{box-sizing:border-box;margin:0}
body{width:1080px;min-height:100px;background:#0F1114;color:#ECEEF1;font-family:'Ubuntu','Noto Sans',system-ui,sans-serif;
  background-image:radial-gradient(900px 700px at 85% 8%,rgba(46,123,214,.22),transparent 70%);padding:64px 72px}
.brand{display:flex;align-items:center;gap:18px}
.logo{width:72px;height:72px}
.brand b{font-size:40px;font-weight:800}
.tag{margin-left:auto;padding:6px 16px;border:2px solid #F2C12E;border-radius:999px;color:#F2C12E;font-size:22px;font-weight:700}
h1{margin-top:40px;font-size:60px;line-height:1.08;font-weight:800}
.sub{margin-top:12px;font-size:26px;color:#A6AEB8}
.g{display:grid;grid-template-columns:1fr 1fr;gap:32px;margin-top:56px}
.c{background:#171C22;border:2px solid #232B34;border-radius:24px;padding:34px 32px}
.c.w{grid-column:1/3}
.n{font-size:76px;font-weight:800;line-height:1}
.n small{font-size:40px;color:#A6AEB8;font-weight:700}
.t{margin-top:8px;font-size:26px;font-weight:700}
.d{margin-top:6px;font-size:21px;color:#A6AEB8;line-height:1.35}
.y{color:#F2C12E}.gr{color:#4CC38A}.b{color:#5BA4F0}
.bar{display:flex;gap:4px;height:16px;border-radius:8px;overflow:hidden;margin-top:16px}
.lg{display:flex;gap:22px;margin-top:10px;font-size:20px;color:#A6AEB8}
.lg span:before{content:'';display:inline-block;width:12px;height:12px;border-radius:3px;margin-right:8px;background:var(--c)}
.row{display:flex;align-items:center;gap:28px}
.ar{font-size:48px;color:#4F5A66}
.chips{display:flex;gap:10px;flex-wrap:wrap;margin-top:14px}
.chips span{padding:6px 14px;border-radius:999px;background:#232B34;font-size:21px}
.foot{margin-top:56px;display:flex;justify-content:space-between;font-size:26px}
.foot .u{color:#F2C12E;font-weight:700}

.fn{display:grid;grid-template-columns:230px 1fr;gap:12px 18px;align-items:center;margin-top:22px}
.fn .k{font-size:22px;color:#A6AEB8}
.fn i{display:flex;align-items:center;height:40px;border-radius:8px;padding-left:14px;font-style:normal;font-size:24px;font-weight:800;color:#0F1114}
.c.w .d b{color:#ECEEF1}

.hb{display:grid;gap:12px;margin-top:20px}
.hr{display:grid;grid-template-columns:200px 1fr 60px;gap:16px;align-items:center;font-size:22px}
.hr i{display:block;height:18px;border-radius:5px}
.hr .v{text-align:right;font-weight:700}
.hrs{display:grid;grid-template-columns:repeat(24,1fr);gap:4px;align-items:end;height:150px;margin-top:22px;border-bottom:2px solid #232B34}
.hrs i{display:block;border-radius:3px 3px 0 0;background:#4F5A66}
.hrs i.e{background:#F2C12E}
.hx{display:flex;justify-content:space-between;margin-top:8px;font-size:18px;color:#A6AEB8}
.mini{display:grid;grid-template-columns:1fr 1fr;gap:20px 32px;margin-top:6px}
.mini .n{font-size:56px}
.k h1{font-size:52px;margin-top:30px}.k .sub{font-size:23px}
.k .g{gap:24px;margin-top:30px!important}.k .c{padding:26px 30px}.k .n{font-size:64px}
.k .hb{gap:8px;margin-top:14px}.k .hrs{height:110px}.k .mini .n{font-size:48px}
.c.w .t small{font-weight:400;color:#A6AEB8;font-size:21px}

.k h1{font-size:56px;margin-top:28px}
.k .g{gap:20px;margin-top:24px}.k .c{padding:26px 30px}
.k .n{font-size:58px}.k .t{font-size:23px}.k .d{font-size:19px}
.k .hb{gap:7px;margin-top:14px}.k .hr{grid-template-columns:150px 1fr 40px;gap:12px;font-size:20px}.k .hr i{height:16px}
.k .hrs{height:130px;gap:4px}.k .hx{font-size:16px}
.k .fn{grid-template-columns:170px 1fr;gap:6px 16px;margin-top:12px}.k .fn i{height:28px;font-size:21px}.k .fn .k2{font-size:20px;color:#A6AEB8}
.k4{display:grid;grid-template-columns:repeat(4,1fr);gap:0;margin-top:6px}
.k4>div{padding-right:14px}
.tl{display:grid;grid-template-columns:repeat(3,1fr);gap:16px;margin-top:18px;position:relative}
.tl:before{content:'';position:absolute;left:12px;right:12px;top:11px;height:3px;background:#232B34}
.tl>div{position:relative;padding-top:34px}
.tl>div:before{content:'';position:absolute;left:0;top:0;width:24px;height:24px;border-radius:50%;background:var(--c);box-shadow:0 0 0 5px #171C22}
.tl b{display:block;font-size:22px}.tl span{display:block;font-size:18px;color:#A6AEB8;margin-top:2px;line-height:1.35}
.st{display:flex;gap:36px;margin-top:22px;padding-top:18px;border-top:2px solid #232B34}
.st div{font-size:19px;color:#A6AEB8}.st b{display:block;font-size:40px;font-weight:800;color:#ECEEF1;line-height:1.1}
`;
const html = `<!doctype html><html lang=uk><head><meta charset=utf-8><style>${CSS}</style></head><body class=k>
<div class=brand>${logo}<b>FT8UA</b><span class=tag>Альфа 0.1.6</span></div>
<h1>Тиждень<br>відкритого тестування</h1>
<div class=sub>21–27 листопада 2026 · дані з автоматичних журналів</div>
<div class=g>
  <div class="c w">
    <div class=t>Хід тестування</div>
    <div class=tl>
      <div style="--c:#4F5A66"><b>21.11 · 0.1.5</b><span>старт відкритого тестування</span></div>
      <div style="--c:#4CC38A"><b>24.11 · 0.1.6</b><span>виправлення за відгуками, версія для macOS</span></div>
      <div style="--c:#F2C12E"><b>0.1.7</b><span>у роботі: нові трансивери, захист від хибних декодів</span></div>
    </div>
    <div class=st>
      <div><b>122</b>журнали тестерів</div>
      <div><b>34</b>правки в програмі</div>
      <div><b>21</b>з них — за відгуками</div>
      <div><b style="color:#4CC38A">0</b>падінь</div>
    </div>
  </div>
  <div class="c w"><div class=k4>
    <div><div class=n><span class=y>151</span></div><div class=t>QSO</div><div class=d>33 країни, найдальше 3422 км</div></div>
    <div><div class=n>59</div><div class=t>встановлень</div><div class=d>36 позивних</div></div>
    <div><div class=n><span class=b>1721</span></div><div class=t>станцію почули</div><div class=d>100+ країн, усі континенти</div></div>
    <div><div class=n><span class=gr>17&#8239;242</span></div><div class=t>км найдальше</div><div class=d>почули Нову Зеландію</div></div>
  </div></div>
  <div class="c w">
    <div class=t>Від встановлення до QSO</div>
    <div class=fn>${FUN.map(f => `<span class=k2>${f[0]}</span><i style="width:${f[1] / 59 * 100}%;background:${f[2]}">${f[1]}</i>`).join('')}</div>
    <div class=d style="margin-top:14px">Найчастіше бракує підключення <b style="color:#ECEEF1">трансивер → кабель → звук</b>. З 29 телефонів 23 не почули ефіру: трансивер не підключено. На телефоні потрібна USB-звукова карта (OTG) або кабель-гарнітура, на ПК — правильний порт, модель і вхід звуку.</div>
  </div>
  <div class="c w">
    <div class=t>QSO за країнами <small>· усього 33</small></div>
    <div class=hb>${hb([['Німеччина',26],['Польща',22],['Франція',14],['Італія',11],['Англія',11],['Нідерланди',7],['Бельгія',6],['Угорщина',5],['Хорватія',5]], 26, '#4CC38A')}</div>
    <div class=d style="margin-top:12px">і ще 24 країни — 44 QSO. Найдальше — ОАЕ, 3422 км; медіана — 1207 км.</div>
  </div>
  <div class="c w">
    <div class=t>Діапазони і час</div>
    <div class=chips style="margin-top:16px">${[['80 м',92],['40 м',34],['20 м',12],['12 м',5],['30 м',3],['15 м',3],['10 м',2]].map(b => `<span>${b[0]} · <b>${b[1]}</b></span>`).join('')}</div>
    <div class=hrs style="margin-top:26px">${H.map((v, h) => `<i class="${h >= 20 ? 'e' : ''}" style="height:${Math.max(2, v / 32 * 100)}%"></i>`).join('')}</div>
    <div class=hx><span>00 UTC</span><span>06</span><span>12</span><span>18</span><span>23</span></div>
    <div class=d style="margin-top:12px"><span class=y>63 %</span> QSO — увечері, 20–24 UTC, переважно на 80 м</div>
  </div>
  <div class="c w"><div class=k4>
    <div><div class=n><span class=b>8079</span></div><div class=d>різних розшифровок</div></div>
    <div><div class=n><span class=gr>5345</span></div><div class=d>разів тестерів почули (PSK Reporter)</div></div>
    <div><div class=n><span class=y>−24</span><small> дБ</small></div><div class=d>найслабше QSO — на межі FT8</div></div>
    <div><div class=n>143<small> / 8</small></div><div class=d>QSO FT8 / FT4 · 337 передач</div></div>
  </div></div>
  <div class="c w">
    <div class=t>Трансивери <small>· 30 з вибраною моделлю</small></div>
    <div class=hb>${hb([['Kenwood',14],['Icom',6],['Yaesu',3],['Wolf',3],['QRP Labs',2],['Elecraft',1],['uBITX',1]], 14, '#5BA4F0')}</div>
    <div class=d style="margin-top:12px">Працюють і SDR: FlexRadio, Malamute</div>
    <div class=bar style="margin-top:22px">${['#4CC38A','#5BA4F0','#F2C12E'].map((c, i) => `<i style="flex:${[29,28,2][i]};background:${c}"></i>`).join('')}</div>
    <div class=lg><span style="--c:#4CC38A">Android 29</span><span style="--c:#5BA4F0">Windows 28</span><span style="--c:#F2C12E">Linux 2</span></div>
    <div class=bar style="margin-top:18px">${['#4F5A66','#F2C12E','#E0734A'].map((c, i) => `<i style="flex:${[32,25,2][i]};background:${c}"></i>`).join('')}</div>
    <div class=lg><span style="--c:#4F5A66">VOX 32</span><span style="--c:#F2C12E">CAT 25</span><span style="--c:#E0734A">RTS 2</span></div>
  </div>
  <div class="c w">
    <div class=t>Програма зробила сама</div>
    <div class=k4 style="margin-top:18px">
      <div><div class=n><span class=y>82</span></div><div class=d>рази помітила, що зник звук з трансивера</div></div>
      <div><div class=n><span class=gr>33</span></div><div class=d>хибні декоди відкинула</div></div>
      <div><div class=n><span class=b>26</span></div><div class=d>попереджень про зависокий ALC</div></div>
      <div><div class=n>11</div><div class=d>разів підправила годинник за ефіром</div></div>
    </div>
  </div>
</div>
<div class=foot><span>Дякуємо всім, хто тестує!</span><span class=u>ft8ua.uaro.org.ua</span></div>
</body></html>`;

(async () => {
  const b = await pw.chromium.launch();
  const p = await b.newPage({ viewport: { width: 1080, height: 1350 } });
  await p.setContent(html);
  await p.screenshot({ path: OUT, fullPage: true });
  await b.close();
  console.log(OUT);
})();
