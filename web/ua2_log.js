/* FT8UA 2.0 · ua2_log.js — Журнал: список QSO, фільтр, календар, редагування. Частина web/ua2.html: ядро вставляє файл на місце «#include» (порядок файлів = порядок виконання). */
/* ---- Журнал */
var LOG = [],
  logDay = '',
  edId = 0;
var BCOL = {
  '2200m': '#FF4500',
  '630m': '#1E90FF',
  '600m': '#1E90FF',
  '160m': '#7CFC00',
  '80m': '#E550E5',
  '60m': '#00008B',
  '40m': '#5959FF',
  '30m': '#62D962',
  '20m': '#F2C40C',
  '17m': '#F2F261',
  '15m': '#CCA166',
  '12m': '#B22222',
  '11m': '#00FF00',
  '10m': '#FF69B4',
  '8m': '#7F00F1',
  '6m': '#FF0000',
  '4m': '#CC0044',
  '2m': '#FF1493',
  '70cm': '#999900',
  '23cm': '#5AB8C7'
};
function bandCol(b) {
  return BCOL[(b || '').toLowerCase().replace(/\s/g, '')] || '#BDBDBD';
}
function hexA(c, a) {
  return 'rgba(' + parseInt(c.substr(1, 2), 16) + ',' + parseInt(c.substr(3, 2), 16) + ',' + parseInt(c.substr(5, 2), 16) + ',' + a + ')';
}
function fmtD(d) {
  return d && d.length >= 8 ? d.substr(6, 2) + '.' + d.substr(4, 2) + '.' + d.substr(0, 4) : d || '';
}
function fmtT(t) {
  t = (t || '').replace(/\D/g, '');
  return t.length >= 4 ? t.substr(0, 2) + ':' + t.substr(2, 2) : '';
}
function noRst(x) {
  return !x || x == '-' || x == '—';
}
function logRow(q) {
  var bc = bandCol(q.band),
    bcc = rdC(bc, cssV('--bg'), 0.15);
  var cn = (q.fl ? q.fl + ' ' : '') + (q.cn || '') + (q.obl ? ' · ' + q.obl : '');
  var tm = fmtT(q.time),
    to = fmtT(q.toff);
  if (to && to !== tm) tm += '–' + to;
  var fq = q.freq;
  var m = parseFloat((q.freq || '').replace(',', '.'));
  if (!isNaN(m)) {
    if (m > 1000) m /= 1e6;
    fq = (Math.abs(m * 1000 - Math.round(m * 1000)) > 0.01 ? m.toFixed(4) : m.toFixed(3)).replace('.', ',') + ' МГц';
  }
  var w1 = fmtD(q.date) + (tm ? '  ' + tm + ' UTC' : '') + (fq ? '  ·  ' + fq : '') + (q.mode ? '  ·  ' + q.mode : '');
  var g = q.grid && q.grid.length >= 4 ? q.grid + (q.km ? '  ·  ' + q.km + ' км' : '') : '';
  var rr = noRst(q.rcvd) ? '' : q.rcvd,
    rs = noRst(q.sent) ? '' : q.sent;
  if (rr || rs) g += (g ? '  ·  ' : '') + 'отр. ' + (rr || '—') + '  надісл. ' + (rs || '—');
  var ok = q.qsl || q.lotw,
    st = ok ? '✓ підтверджено' + (q.lotw ? ' (LoTW)' : q.qz ? ' (QRZ)' : '') : 'не підтверджено';
  return (
    '<div class="lq"><div class="r1"><span class="cl">' +
    h(q.call) +
    '</span><span class="cn">' +
    h(cn) +
    '</span>' +
    (q.band
      ? '<span class="bd" style="color:' +
        bcc +
        ';border-color:' +
        bcc +
        ';background:' +
        hexA(bc, 0.15) +
        '">' +
        h(q.band.replace('m', ' м')) +
        '</span>'
      : '') +
    '</div>' +
    '<div class="w1">' +
    h(w1) +
    '</div>' +
    (g ? '<div class="w2">' + h(g) + '</div>' : '') +
    (q.cm ? '<div class="cm">' + h(q.cm) + '</div>' : '') +
    '<div class="r5"><span class="st' +
    (ok ? ' ok' : '') +
    '">' +
    st +
    '</span>' +
    (q.mailed ? '<span class="eqm" title="QSL-картку надіслано поштою">QSL ✉</span>' : '') + /* окремо від статусу: той обрізається «…» на телефоні, мітка — ніколи */
    (q.call.length >= 3
      ? '<button class="lbt" style="color:var(--blue);border-color:var(--blue)" data-c="' +
        h(q.call) +
        '" onclick="qrzOpen(this.dataset.c)">' + /* Д4: позивний — у data-атрибуті, не в коді обробника */
        ic('globe') +
        'QRZ</button>'
      : '') +
    '<button class="lbt" style="color:var(--ac);border-color:var(--ac)" onclick="logQsl(' +
    q.id +
    ')">' +
    ic('card') +
    'QSL</button><button class="lbt" style="color:var(--tx);border-color:var(--mut)" onclick="logEdit(' +
    q.id +
    ')">' +
    ic('pen') +
    'Ред.</button></div></div>'
  );
}
/* Смуга між датами (автор 13.11): «Пʼятниця · 13.11.2026 · 6 QSO»; дата — UTC, як у журналі */
var WDAY = ['Неділя', 'Понеділок', 'Вівторок', 'Середа', 'Четвер', 'Пʼятниця', 'Субота'];
function dayHead(d, n) {
  var t = utcDay(),
    y = new Date(Date.now() - 864e5).toISOString().substr(0, 10).replace(/-/g, ''),
    w = d.length >= 8 ? WDAY[new Date(Date.UTC(+d.substr(0, 4), +d.substr(4, 2) - 1, +d.substr(6, 2))).getUTCDay()] : '';
  return (
    '<div class="lday">' + h(d === t ? 'Сьогодні' : d === y ? 'Вчора' : w) + (d ? ' · ' + h(fmtD(d)) : '') + ' <i>· ' + n + ' QSO</i></div>'
  );
}
function logDays(L) {
  var o = [],
    n = {};
  L.forEach(function (q) {
    n[q.date || ''] = (n[q.date || ''] || 0) + 1;
  });
  var last = null;
  L.forEach(function (q) {
    var d = q.date || '';
    if (d !== last) {
      o.push(dayHead(d, n[d]));
      last = d;
    }
    o.push(logRow(q));
  });
  return o.join('');
}
function logLoad() {
  api('api/qsl', function (I) {
    $('lmb').style.display = I && I.qrzMail ? '' : 'none';
  });
  api(
    'api/log?q=' + encodeURIComponent($('lq').value) + '&d=' + logDay + '&cf=' + LF.cf + '&b=' + encodeURIComponent(LF.b) + '&m=' + LF.m,
    function (r) {
      LOG = r.list || [];
      $('logB').innerHTML = LOG.length ? logDays(LOG) : '';
    }
  );
} // 1.0: порожній журнал — порожній список
function qrzOpen(c) {
  var p = c.split('/'),
    b = c.indexOf('/') >= 0 ? (p[0].length >= 3 ? p[0] : p[1]) : c;
  extOpen('https://www.qrz.com/db/' + encodeURIComponent(b));
}
function logEdit(id) {
  var q = LOG.filter(function (x) {
    return x.id == id;
  })[0];
  if (!q) return;
  edId = id;
  $('eC').value = q.call;
  $('eS').value = q.sent;
  $('eR').value = q.rcvd;
  $('eM').value = q.cm == 'ТЕСТ' ? '' : q.cm;
  $('dEd').classList.add('on');
}
function logSave() {
  close_();
  api(
    'api/cmd?c=logedit&id=' +
      edId +
      '&call=' +
      encodeURIComponent($('eC').value) +
      '&sent=' +
      encodeURIComponent($('eS').value) +
      '&rcvd=' +
      encodeURIComponent($('eR').value) +
      '&cm=' +
      encodeURIComponent($('eM').value),
    function (r) {
      if (r && r.msg) toast(r.msg);
      logLoad();
    }
  );
}
function logDel() {
  if (!confirm('Видалити це QSO?')) return;
  close_();
  api('api/cmd?c=logdel&id=' + edId, function (r) {
    if (r && r.msg) toast(r.msg);
    logLoad();
  });
}

var LF = { cf: 0, b: '', m: '' },
  fsel = {};
function utcDay() {
  var d = new Date();
  return d.toISOString().substr(0, 10).replace(/-/g, '');
}
function chips(id, labels, sel) {
  return (
    '<div class="chips" data-g="' +
    id +
    '">' +
    labels
      .map(function (l, i) {
        return '<span class="' + (l === null ? 'x' : i === sel ? 'on' : '') + '" data-i="' + i + '">' + h(l || '') + '</span>';
      })
      .join('') +
    '</div>'
  );
}
function openLogFlt() {
  api('api/logbands', function (r) {
    var bl = [''].concat(r.bands || []);
    fsel = {
      dy: logDay && logDay === utcDay() ? 1 : 0,
      cf: LF.cf,
      m: LF.m == 'FT8' ? 1 : LF.m == 'FT4' ? 2 : 0,
      b: Math.max(0, bl.indexOf(LF.b)),
      bl: bl
    };
    var html =
      '<div class="fh">Дата</div>' +
      chips('dy', ['Усі дні', 'Сьогодні'], fsel.dy) +
      '<div class="fh">Підтвердження</div>' +
      chips('cf', ['Усі', 'Непідтверджені', 'Підтверджені'], fsel.cf) +
      '<div class="fh">Вид</div>' +
      chips('m', ['Усі', 'FT8', 'FT4'], fsel.m) +
      '<div class="fh">Діапазон</div>';
    for (var i = 0; i < bl.length; i += 4) {
      var lab = [];
      for (var k = 0; k < 4; k++) lab.push(i + k < bl.length ? bl[i + k] || 'Усі' : null);
      html += chips('b' + i, lab, fsel.b >= i && fsel.b < i + 4 ? fsel.b - i : -1);
    }
    $('fltB').innerHTML = html;
    $('fltB').onclick = function (e) {
      var sp = e.target.closest('.chips span');
      if (!sp || sp.classList.contains('x')) return;
      var g = sp.parentNode.dataset.g,
        i = +sp.dataset.i;
      if (g[0] == 'b' && g !== 'b') {
        fsel.b = +g.substr(1) + i;
        document.querySelectorAll('#fltB .chips[data-g^="b"] span').forEach(function (x) {
          x.classList.remove('on');
        });
      } else {
        fsel[g] = i;
        sp.parentNode.querySelectorAll('span').forEach(function (x) {
          x.classList.remove('on');
        });
      }
      sp.classList.add('on');
    };
    $('dFlt').classList.add('on');
  });
}
function fltApply() {
  close_();
  var t = utcDay();
  if (fsel.dy == 1) logDay = t;
  else if (logDay === t) logDay = '';
  LF.cf = fsel.cf;
  LF.m = ['', 'FT8', 'FT4'][fsel.m] || '';
  LF.b = fsel.bl[fsel.b] || '';
  logPaint();
  logLoad();
}
function fltReset() {
  close_();
  LF = { cf: 0, b: '', m: '' };
  logDay = '';
  logPaint();
  logLoad();
}
function logPaint() {
  var on = LF.cf || LF.b || LF.m;
  $('lfb').classList.toggle('on', !!on);
  $('lcb').classList.toggle('on', !!logDay);
  $('lcd').textContent = logDay ? logDay.substr(6, 2) + '.' + logDay.substr(4, 2) : '';
}
var MON = [
    'Січень',
    'Лютий',
    'Березень',
    'Квітень',
    'Травень',
    'Червень',
    'Липень',
    'Серпень',
    'Вересень',
    'Жовтень',
    'Листопад',
    'Грудень'
  ],
  CM = null,
  CSEL = null,
  CCNT = {};
function openCal() {
  api('api/logdays', function (r) {
    CCNT = {};
    (r.days || []).forEach(function (x) {
      CCNT[x.d] = x.n;
    });
    CSEL = logDay || null;
    var b = CSEL || utcDay();
    CM = [+b.substr(0, 4), +b.substr(4, 2) - 1];
    calDraw();
    $('dCal').classList.add('on');
  });
}
function calMove(d) {
  CM[1] += d;
  if (CM[1] < 0) {
    CM[1] = 11;
    CM[0]--;
  }
  if (CM[1] > 11) {
    CM[1] = 0;
    CM[0]++;
  }
  calDraw();
}
function calDraw() {
  $('calT').textContent = MON[CM[1]] + ' ' + CM[0];
  var html = ['Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб', 'Нд']
    .map(function (w) {
      return '<div class="wd">' + w + '</div>';
    })
    .join('');
  var f = new Date(Date.UTC(CM[0], CM[1], 1)),
    dow = (f.getUTCDay() + 6) % 7,
    days = new Date(Date.UTC(CM[0], CM[1] + 1, 0)).getUTCDate(),
    t = utcDay();
  for (var i = 0; i < dow; i++) html += '<div></div>';
  for (var d = 1; d <= days; d++) {
    var k = '' + CM[0] + (CM[1] < 9 ? '0' : '') + (CM[1] + 1) + (d < 10 ? '0' : '') + d,
      n = CCNT[k];
    html +=
      '<div class="dd' +
      (n ? ' h' : '') +
      (k === CSEL ? ' s' : '') +
      (k === t && k !== CSEL ? ' t' : '') +
      '"' +
      (n ? ' onclick="CSEL=CSEL===\'' + k + "'?null:'" + k + '\';calDraw()"' : '') +
      '>' +
      d +
      (n ? '<small>' + n + ' QSO</small>' : '') +
      '</div>';
  }
  $('calG').innerHTML = html;
  var rd = CSEL || t;
  $('calRep').innerHTML = 'Добовий звіт' + (CSEL && CSEL !== t ? '<br>' + fmtD(CSEL) : '');
  $('calRep').style.opacity = CCNT[rd] ? 1 : 0.35;
}
function calCancel() {
  CSEL = null;
  logDay = '';
  close_();
  logPaint();
  logLoad();
}
function calOk() {
  logDay = CSEL || '';
  close_();
  logPaint();
  logLoad();
}
