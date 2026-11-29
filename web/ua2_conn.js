// «Без трансивера» — localStorage ua_norig: лампа не червоніє через трансивер і звук. 29.11: майстер першого запуску прибрано (рішення автора).
var CN_RIG = ['Керування', 'Звук з трансивера', 'Вхід звуку', 'Станції в ефірі', 'Декодування'];
function noRig() {
  try {
    return localStorage.getItem('ua_norig') === '1';
  } catch (e) {
    return false;
  }
}
/** Рівень лампи: у режимі «без трансивера» перевірки трансивера і звуку не рахуються. */
function lampLv() {
  var L = S.lamp || {};
  if (!noRig() || !L.lv) return L.lv || 0;
  var m = 0;
  (L.chk || []).forEach(function (k) {
    if (CN_RIG.indexOf(k[1]) < 0 && k[0] > m) m = k[0];
  });
  return m;
}
// 0.1.7 (А3): Опції → Звук — вхід і вихід однієї карти разом; монітор/HDMI нижче з позначкою «не трансивер» (макет Zvuk).
var SND_TRX = /usb|codec|cm10[0-9]|cm11[0-9]|c-media|signalink|digirig|ic-|ft-|ts-|icom|yaesu|kenwood|qdx|trusdx|malamute/i,
  SND_MON = /hdmi|display|monitor|displayport|nvidia|amd high definition|монітор/i,
  SNDP = [];
function sndKey(n) {
  var m = /\(([^()]+)\)\s*$/.exec(n);
  return (m ? m[1] : n).replace(/^\s*\d+\s*-\s*/, '').trim().toLowerCase();
}
function sndItem(k) {
  var r = null;
  (OPT.sections || []).forEach(function (s) {
    (s.items || []).forEach(function (it) {
      if (it.k === k) r = it;
    });
  });
  return r;
}
function sndPick(i) {
  var p = SNDP[i];
  if (!p) return;
  if (p[0] == null) return optSet('w.out', p[1]);
  api('api/cmd?c=set&k=w.in&v=' + encodeURIComponent(p[0]), function () {
    optSet('w.out', p[1]);
  });
}
function sndPairs() {
  var I = sndItem('w.in'),
    O = sndItem('w.out');
  if (!I || !O) return '';
  var outs = (O.o || []).map(function (o) { return String(o[0]); }).filter(Boolean),
    ins = (I.o || []).map(function (o) { return String(o[0]); }).filter(Boolean),
    trx = [],
    oth = [],
    used = {};
  SNDP = [];
  ins.forEach(function (a) {
    var k = sndKey(a);
    for (var j = 0; j < outs.length; j++)
      if (!used[outs[j]] && sndKey(outs[j]) === k) {
        used[outs[j]] = 1;
        (SND_TRX.test(a) ? trx : oth).push([a, outs[j], k]);
        return;
      }
  });
  outs.forEach(function (b) {
    if (!used[b] && SND_MON.test(b)) oth.push([null, b, sndKey(b)]);
  });
  if (!trx.length && !oth.length) return '';
  oth.sort(function (x, y) { return (x[0] == null) - (y[0] == null); });
  function rw(p) {
    var i = SNDP.push(p) - 1,
      sel = String(O.v) === p[1] && (p[0] == null || String(I.v) === p[0]);
    var nm = p[0] == null ? p[1] : /\(([^()]+)\)\s*$/.test(p[0]) ? /\(([^()]+)\)\s*$/.exec(p[0])[1] : p[0];
    return (
      '<div class="cnst"><div class="cni' + (sel ? ' ok' : '') + '">' + (sel ? '✓' : '') + '</div><div><b>' + h(nm) + '</b><span>' +
      (p[0] == null ? 'Лише вихід · не трансивер' : SND_TRX.test(p[0]) ? 'Вхід і вихід разом' : 'Вхід і вихід · лінійний кабель') + '</span></div>' +
      (sel ? '' : '<button class="cnb' + (p[0] != null && SND_TRX.test(p[0]) ? ' f' : '') + '" onclick="sndPick(' + i + ')">Вибрати</button>') + '</div>'
    );
  }
  var w = SND_MON.test(String(O.v || ''))
    ? '<div class="cnw"><b>Вихід звуку — монітор</b><span>FT8 в ефір не піде. Виберіть звукову карту трансивера.</span></div>'
    : '';
  return (
    '<div class="cnc snd">' + w +
    (trx.length ? '<p>Схоже на трансивер</p>' + trx.slice(0, 4).map(rw).join('') : '') +
    (oth.length ? '<p>Інші пристрої</p>' + oth.slice(0, 6).map(rw).join('') : '') +
    '<p>Окремі вхід і вихід можна вибрати нижче, як і раніше.</p></div>'
  );
}
