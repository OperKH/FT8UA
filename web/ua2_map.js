/* FT8UA 2.0 · ua2_map.js — Карта QSO і «мене чули». Частина web/ua2.html: ядро вставляє файл на місце «#include» (порядок файлів = порядок виконання). */
/* ---- Карта: перенесено з 1.0 (той самий малюнок, проєкція й дані) */
var clockOff = 0;
function fl(f) {
  return f;
}
var tab = '';
var MAP = { land: null, data: null, band: '', day: '24h', s: 1, x: 0, y: 0, heard: true, hd: null };
try {
  MAP.heard = localStorage.getItem('ua_heard') !== '0';
  var _pd = localStorage.getItem('ua_period');
  if (_pd !== null && ['10m', '1h', '3h', '12h', '24h', 'run', 'clr', '7d', '30d', 'y', ''].indexOf(_pd) >= 0) MAP.day = _pd;
} catch (e) {}
var PERIODS = [
  ['10m', '10 хвилин'],
  ['1h', '1 година'],
  ['3h', '3 години'],
  ['12h', '12 годин'],
  ['24h', 'За добу'],
  ['run', 'З запуску програми'],
  ['clr', 'Після «Очистити карту»'],
  ['7d', '7 днів'],
  ['30d', '30 днів'],
  ['y', 'Цей рік'],
  ['', 'Весь час']
];
function setPeriod(v) {
  MAP.day = v;
  try {
    localStorage.setItem('ua_period', v);
  } catch (e) {}
  loadMapData();
  if (MAP.heard) loadHeard(true);
}
/* «Очистити карту»: прибрати всі значки — далі показуються лише нові QSO і звіти «мене чули» */
function mapClear() {
  api('api/mapclear', function (r) {
    if (r && r.msg) toast(r.msg);
    setPeriod('clr');
  });
}
function spotKey(q) {
  return (q.band || '') + '|' + Math.round(q.lat * 4) + ',' + Math.round(q.lon * 4);
}
var BC = {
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
function bcolD(b) {
  var c = bcol(b),
    r = parseInt(c.substr(1, 2), 16),
    g = parseInt(c.substr(3, 2), 16),
    bl = parseInt(c.substr(5, 2), 16),
    l = 0.299 * r + 0.587 * g + 0.114 * bl;
  if (l >= 110) return c;
  var k = Math.min(0.75, (110 - l) / 140 + 0.25);
  r = Math.round(r + (255 - r) * k);
  g = Math.round(g + (255 - g) * k);
  bl = Math.round(bl + (255 - bl) * k);
  return 'rgb(' + r + ',' + g + ',' + bl + ')';
}
function dotc(b) {
  var c = bcol(b),
    r = parseInt(c.substr(1, 2), 16) / 255,
    g = parseInt(c.substr(3, 2), 16) / 255,
    bl = parseInt(c.substr(5, 2), 16) / 255,
    mx = Math.max(r, g, bl),
    mn = Math.min(r, g, bl),
    d = mx - mn,
    h = 0;
  if (d) {
    h = mx == r ? ((g - bl) / d) % 6 : mx == g ? (bl - r) / d + 2 : (r - g) / d + 4;
    h *= 60;
    if (h < 0) h += 360;
  }
  var s = mx ? d / mx : 0,
    v = mx,
    pole = !MAP.sat;
  if (pole) {
    s = Math.max(s, 0.6);
    v = Math.min(v, 0.75);
  } else {
    s = Math.min(s, 0.55);
    v = Math.max(v, 0.88);
  }
  return (
    'hsl(' +
    Math.round(h) +
    ',' +
    Math.round(100 * ((v * s) / (1 - Math.abs(2 * v - v * s - 1) || 1))) +
    '%,' +
    Math.round(100 * (v - (v * s) / 2)) +
    '%)'
  );
}
function bcol(b) {
  return BC[(b || '').toLowerCase().replace(/\s/g, '')] || '#BDBDBD';
}
function heardList() {
  if (!MAP.heard || !MAP.hd) return [];
  return MAP.hd.spots.filter(function (q) {
    return !MAP.band || q.band == MAP.band;
  });
}
MAP.sat = false;
/* «Схема» — завжди при відкритті; «Супутник» — кнопкою */ fetch('api/clabels.txt')
  .then(function (r) {
    return r.text();
  })
  .then(function (t) {
    MAP.cl = t
      .trim()
      .split('\n')
      .map(function (l) {
        return l.split(';');
      })
      .sort(function (a, b) {
        return b[2] - a[2];
      });
    drawMap();
  })
  .catch(function () {});
var TL = { c: {}, q: 0 },
  TURL = [
    'https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/',
    'https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/'
  ];
function toggleSat() {
  MAP.sat = !MAP.sat;
  loadMapData();
  drawMap();
}
function tile(l, z, x, y) {
  var k = l + '/' + z + '/' + x + '/' + y,
    t = TL.c[k];
  if (t) return t.ok ? t.im : null;
  t = TL.c[k] = { im: new Image(), ok: false };
  t.im.onload = function () {
    t.ok = true;
    if (!TL.q) {
      TL.q = 1;
      requestAnimationFrame(function () {
        TL.q = 0;
        drawMap();
      });
    }
  };
  t.im.onerror = function () {
    setTimeout(function () {
      delete TL.c[k];
    }, 30000);
  };
  t.im.src = TURL[l] + z + '/' + y + '/' + x;
  return null;
}
function drawTiles(x, W, H) {
  var bx0 = -MAP.x / MAP.s,
    bx1 = (W - MAP.x) / MAP.s,
    by0 = -MAP.y / MAP.s,
    by1 = (H - MAP.y) / MAP.s,
    ppd = PJ.s * MAP.s;
  var zf = Math.log2((ppd * 360) / 256),
    z = Math.ceil(zf - 0.35);
  if (TL.z && Math.abs(zf - (TL.z - 0.15)) < 0.8) z = TL.z;
  z = Math.max(1, Math.min(13, z));
  TL.z = z;
  var n = 1 << z,
    td = 360 / n,
    dl0 = (bx0 - PJ.ox) / PJ.s,
    dl1 = (bx1 - PJ.ox) / PJ.s,
    m0 = (PJ.oy - by1) / PJ.s,
    m1 = (PJ.oy - by0) / PJ.s;
  var ty0 = Math.max(0, Math.floor((0.5 - m1 / 360) * n)),
    ty1 = Math.min(n - 1, Math.floor((0.5 - m0 / 360) * n)),
    tx0 = Math.floor((dl0 + PJ.lc + 180) / td),
    tx1 = Math.floor((dl1 + PJ.lc + 180) / td);
  if ((tx1 - tx0 + 1) * (ty1 - ty0 + 1) > 160) return;
  x.imageSmoothingEnabled = true;
  if (z > 3)
    for (var cy = ty0 >> 3; cy <= ty1 >> 3; cy++)
      for (var cx = tx0 >> 3; cx <= tx1 >> 3; cx++) {
        var cn = 1 << (z - 3);
        tile(0, z - 3, ((cx % cn) + cn) % cn, cy);
      }
  var have = {};
  for (var l = 0; l < 2; l++)
    for (var ty = ty0; ty <= ty1; ty++)
      for (var tx = tx0; tx <= tx1; tx++) {
        if (l == 1 && !have[tx + ',' + ty]) continue;
        var tm = ((tx % n) + n) % n,
          lonL = tx * td - 180,
          mT = (0.5 - ty / n) * 360,
          X = PX(lonL - PJ.lc),
          Y = PJ.oy - mT * PJ.s,
          S = td * PJ.s + 0.6 / MAP.s,
          im = tile(l, z, tm, ty);
        if (im) {
          x.drawImage(im, X, Y, S, S);
          if (!l) have[tx + ',' + ty] = 1;
          continue;
        }
        if (l == 1) continue;
        var any = 0;
        for (var q = 0; q < 4; q++) {
          var ct = TL.c[l + '/' + (z + 1) + '/' + (tm * 2 + (q & 1)) + '/' + (ty * 2 + (q >> 1))];
          if (ct && ct.ok) {
            x.drawImage(ct.im, X + ((q & 1) * S) / 2, Y + ((q >> 1) * S) / 2, S / 2, S / 2);
            any = 1;
          }
        }
        if (any) {
          if (!l) have[tx + ',' + ty] = 1;
          continue;
        }
        for (var up = 1; up <= 4 && z - up >= 1; up++) {
          var pz = z - up,
            px = tm >> up,
            py = ty >> up,
            pt = TL.c[l + '/' + pz + '/' + px + '/' + py];
          if (!pt || !pt.ok) continue;
          var sub = 1 << up,
            sw = 256 / sub;
          x.drawImage(pt.im, (tm - (px << up)) * sw, (ty - (py << up)) * sw, sw, sw, X, Y, S, S);
          if (!l) have[tx + ',' + ty] = 1;
          break;
        }
      }
}
function toggleHeard() {
  MAP.heard = !MAP.heard;
  try {
    localStorage.setItem('ua_heard', MAP.heard ? '1' : '0');
  } catch (e) {}
  if (MAP.heard) loadHeard(false);
  else loadMapData();
}
var PJ = null;
function merc(l) {
  l = Math.max(-82, Math.min(84, l));
  return (Math.log(Math.tan(Math.PI / 4 + (l * Math.PI) / 360)) * 180) / Math.PI;
}
function w180(d) {
  while (d < -180) d += 360;
  while (d >= 180) d -= 360;
  return d;
}
function mkProj(W, H) {
  var me = (MAP.data && MAP.data.me) || [50, 30],
    lc = me[1],
    x0 = 0,
    x1 = 0,
    y0 = merc(me[0]),
    y1 = y0;
  if (MAP.data)
    MAP.data.q.concat(heardList()).forEach(function (q) {
      if (q.lat == null) return;
      var x = w180(q.lon - lc),
        y = merc(q.lat);
      x0 = Math.min(x0, x);
      x1 = Math.max(x1, x);
      y0 = Math.min(y0, y);
      y1 = Math.max(y1, y);
    });
  var sx = Math.max(x1 - x0, 36),
    sy = Math.max(y1 - y0, 22),
    s = Math.max(Math.min(W / (sx * 1.3), H / (sy * 1.35)), W / 360);
  PJ = { lc: lc, s: s, ox: W / 2 - ((x0 + x1) / 2) * s, oy: H / 2 + ((y0 + y1) / 2) * s, me: me };
}
function PX(dl) {
  return PJ.ox + dl * PJ.s;
}
function PY(lat) {
  return PJ.oy - merc(lat) * PJ.s;
}
function P0(lon, lat) {
  return [PX(w180(lon - PJ.lc)), PY(lat)];
}
function P(lon, lat) {
  var p = P0(lon, lat);
  return [p[0] * MAP.s + MAP.x, p[1] * MAP.s + MAP.y];
}
function ago(q) {
  if (!q.ts) return '';
  var m = Math.max(0, Math.floor((Date.now() + clockOff - q.ts) / 60000));
  return m < 60 ? m + ' ' + T('хв') : m < 2880 ? Math.floor(m / 60) + ' ' + T('год') : Math.floor(m / 1440) + ' ' + T('дн');
}
function qts(q) {
  var d = (q.date || '').replace(/\D/g, ''),
    t = ((q.time || '') + '000000').replace(/\D/g, '');
  if (d.length < 8) return 0;
  return Date.UTC(+d.substr(0, 4), +d.substr(4, 2) - 1, +d.substr(6, 2), +t.substr(0, 2), +t.substr(2, 2), +t.substr(4, 2));
}
function zoomAt(k, cx, cy) {
  var ns = Math.max(1, Math.min(40, MAP.s * k));
  k = ns / MAP.s;
  MAP.x = cx - (cx - MAP.x) * k;
  MAP.y = cy - (cy - MAP.y) * k;
  MAP.s = ns;
  syncZoom();
  drawMap();
}
function syncZoom() {
  var z = $('mz');
  if (z) z.value = Math.round((Math.log(MAP.s) / Math.log(40)) * 100);
}
function cvar(n) {
  return getComputedStyle(document.body).getPropertyValue(n).trim();
}
function drawMap() {
  var c = $('mapc');
  if (!c) return;
  var cr = $('mcred');
  if (cr) cr.style.display = MAP.sat ? 'block' : 'none';
  var sb = $('msat');
  if (sb) {
    var sv = MAP.sat ? ic('map') + ' ' + h(T('Схема')) : ic('sat') + ' ' + h(T('Супутник'));
    if (sb._v !== sv) {
      sb._v = sv;
      sb.innerHTML = sv;
    }
  }
  var x = c.getContext('2d'),
    W = c.width,
    H = c.height,
    ac = getComputedStyle(document.body).getPropertyValue('--ac').trim() || '#F5A623',
    cw = c.getBoundingClientRect().width || W,
    k1 = Math.max(1, Math.min(W / cw, H / (c.getBoundingClientRect().height || H))) / MAP.s;
  mkProj(W, H);
  x.setTransform(1, 0, 0, 1, 0, 0);
  x.fillStyle = MAP.sat ? cvar('--sat') : cvar('--sea');
  x.fillRect(0, 0, W, H);
  x.setTransform(MAP.s, 0, 0, MAP.s, MAP.x, MAP.y);
  if (MAP.sat) drawTiles(x, W, H);
  else {
    x.strokeStyle = 'rgba(255,255,255,.18)';
    x.lineWidth = k1;
    for (var lo = -180; lo < 180; lo += 30)
      for (var k = -1; k <= 1; k++) {
        var xx = PX(w180(lo - PJ.lc) + 360 * k);
        x.beginPath();
        x.moveTo(xx, -1e4);
        x.lineTo(xx, 1e4);
        x.stroke();
      }
    for (var la = -60; la <= 80; la += 20) {
      x.beginPath();
      x.moveTo(-1e5, PY(la));
      x.lineTo(1e5, PY(la));
      x.stroke();
    }
    if (MAP.land) {
      if (!MAP.lp || MAP.lpSrc !== MAP.land) {
        var lp = new Path2D();
        MAP.land.forEach(function (r) {
          for (var i = 0; i < r.length; i += 2) {
            var X = r[i],
              Y = merc(r[i + 1]);
            i ? lp.lineTo(X, Y) : lp.moveTo(X, Y);
          }
          lp.closePath();
        });
        MAP.lp = lp;
        MAP.lpSrc = MAP.land;
      }
      x.fillStyle = cvar('--land');
      x.strokeStyle = cvar('--coast');
      for (var k = -1; k <= 1; k++) {
        x.save();
        x.transform(PJ.s, 0, 0, -PJ.s, PJ.ox + (360 * k - PJ.lc) * PJ.s, PJ.oy);
        x.lineWidth = k1 / PJ.s;
        x.fill(MAP.lp);
        x.stroke(MAP.lp);
        x.restore();
      }
    }
  }
  if (!MAP.sat && MAP.cl) drawCNames(x, W, H, k1);
  if (MAP.data) {
    x.fillStyle = ac;
    x.globalAlpha = 0.25;
    var seen = {};
    MAP.data.q.forEach(function (q) {
      var gg = (q.grid || '').toUpperCase();
      if (gg.length < 4 || seen[gg.substr(0, 4)]) return;
      seen[gg.substr(0, 4)] = 1;
      var lo = (gg.charCodeAt(0) - 65) * 20 - 180 + +gg[2] * 2,
        la = (gg.charCodeAt(1) - 65) * 10 - 90 + +gg[3];
      var a = P0(lo, la + 1);
      x.fillRect(a[0], a[1], 2 * PJ.s, PY(la) - a[1]);
    });
    x.globalAlpha = 1;
  }
  if (!MAP.data) {
    x.setTransform(1, 0, 0, 1, 0, 0);
    return;
  }
  var me = PJ.me;
  var uq = {},
    nu = 0;
  MAP.data.q.forEach(function (q) {
    if (q.lat != null && !uq[spotKey(q)]) {
      uq[spotKey(q)] = 1;
      nu++;
    }
  });
  var dense = nu > 150;
  uq = {};
  if (!dense)
    MAP.data.q.forEach(function (q) {
      if (q.lat == null || uq[spotKey(q)]) return;
      uq[spotKey(q)] = 1;
      var pts = gcPts(me[0], me[1], q.lat, q.lon);
      if (!pts) return;
      x.beginPath();
      pts.forEach(function (p, i) {
        i ? x.lineTo(p[0], p[1]) : x.moveTo(p[0], p[1]);
      });
      x.strokeStyle = MAP.sat ? 'rgba(0,0,0,.5)' : 'rgba(255,255,255,.6)';
      x.lineWidth = 5 * k1;
      x.stroke();
      x.strokeStyle = cvar('--qline');
      x.lineWidth = 2.8 * k1;
      x.stroke();
    });
  x.font = 'bold ' + 13 * k1 + 'px Roboto,Arial';
  x.lineJoin = 'round';
  var hl = heardList(),
    lab = hl.length <= 250;
  var labs = [];
  hl.forEach(function (q) {
    var p = P0(q.lon, q.lat);
    x.beginPath();
    x.arc(p[0], p[1], 5 * k1, 0, 7);
    x.fillStyle = dotc(q.band);
    x.fill();
    x.strokeStyle = cvar('--dotedge');
    x.lineWidth = 1.6 * k1;
    x.stroke();
    if (q.ts) labs.push({ p: p, ts: q.ts, d: 8 });
  });
  var dr = {},
    rq = dense ? 4.5 : 6.5;
  MAP.data.q.forEach(function (q) {
    if (q.lat == null || dr[spotKey(q)]) return;
    dr[spotKey(q)] = 1;
    var p = P0(q.lon, q.lat);
    x.beginPath();
    x.arc(p[0], p[1], rq * k1, 0, 7);
    x.fillStyle = dotc(q.band);
    x.fill();
    x.strokeStyle = '#fff';
    x.lineWidth = (dense ? 1.4 : 2.4) * k1;
    x.stroke();
    x.beginPath();
    x.arc(p[0], p[1], (rq + 1.3) * k1, 0, 7);
    x.strokeStyle = '#2A2A2A';
    x.lineWidth = 1 * k1;
    x.stroke();
  });
  var lq = {};
  MAP.data.q.forEach(function (q) {
    if (q.lat == null) return;
    var k = spotKey(q),
      t = qts(q);
    if (!lq[k] || t > lq[k].ts) lq[k] = { p: P0(q.lon, q.lat), ts: t, d: rq + 5, qso: 1 };
  });
  // підписи «скільки тому»: спершу QSO, потім «мене чули», від найсвіжіших; підпис, що налазить на вже намальований, пропускаємо
  var cand = Object.keys(lq)
    .map(function (k) {
      return lq[k];
    })
    .filter(function (e) {
      return e.ts > 0;
    })
    .sort(function (a, b) {
      return b.ts - a.ts;
    })
    .concat(
      labs.sort(function (a, b) {
        return b.ts - a.ts;
      })
    );
  x.font = 'bold ' + 12 * k1 + 'px Roboto,Arial';
  var boxes = [],
    sx = MAP.s,
    cw2 = W / MAP.s,
    ch2 = H / MAP.s,
    ox = -MAP.x / MAP.s,
    oy = -MAP.y / MAP.s;
  cand.forEach(function (e) {
    if (Date.now() + clockOff - e.ts > 432e5) return;
    /* 8.11: підписи лише до 12 год */ var t = ago({ ts: e.ts });
    if (!t) return;
    var tx = e.p[0] + e.d * k1,
      ty = e.p[1] + 4.5 * k1;
    if (tx > ox + cw2 || ty < oy || e.p[0] < ox - 20 * k1 || ty - 14 * k1 > oy + ch2) return;
    var w = x.measureText(t).width,
      b = [tx - 2 * k1, ty - 12 * k1, tx + w + 2 * k1, ty + 3 * k1];
    for (var i = 0; i < boxes.length; i++) {
      var o = boxes[i];
      if (b[0] < o[2] && b[2] > o[0] && b[1] < o[3] && b[3] > o[1]) return;
    }
    for (var j = 0; j < cand.length; j++) {
      var d = cand[j];
      if (d === e) continue;
      var rr = 5 * k1;
      if (b[0] < d.p[0] + rr && b[2] > d.p[0] - rr && b[1] < d.p[1] + rr && b[3] > d.p[1] - rr) return;
    }
    boxes.push(b);
    x.strokeStyle = 'rgba(255,255,255,.92)';
    x.lineWidth = 3.5 * k1;
    x.strokeText(t, tx, ty);
    x.fillStyle = e.qso ? '#1E1E1E' : '#3A3A3A';
    x.fillText(t, tx, ty);
  });
  var m = P0(me[1], me[0]);
  x.beginPath();
  x.arc(m[0], m[1], 10 * k1, 0, 7);
  x.fillStyle = '#1E1E1E';
  x.fill();
  x.strokeStyle = '#fff';
  x.lineWidth = 2.5 * k1;
  x.stroke();
  x.beginPath();
  x.arc(m[0], m[1], 6 * k1, 0, 7);
  x.fillStyle = ac;
  x.fill();
  x.setTransform(1, 0, 0, 1, 0, 0);
}
function drawCNames(x, W, H, k1) {
  var en = !!(S && S.en);
  x.font = 11 * k1 + 'px Roboto,Arial';
  x.textAlign = 'center';
  x.lineJoin = 'round';
  var boxes = [],
    deg = PJ.s * MAP.s,
    ox = -MAP.x / MAP.s,
    oy = -MAP.y / MAP.s,
    cw2 = W / MAP.s,
    ch2 = H / MAP.s;
  MAP.cl.forEach(function (l) {
    var nm = en ? l[4] : l[3],
      w = x.measureText(nm).width;
    if (Math.sqrt(+l[2]) * deg * 1.25 < w * MAP.s) return;
    var p = P0(+l[1], +l[0]);
    if (p[0] < ox - w || p[0] > ox + cw2 + w || p[1] < oy || p[1] > oy + ch2) return;
    var b = [p[0] - w / 2 - 2 * k1, p[1] - 12 * k1, p[0] + w / 2 + 2 * k1, p[1] + 3 * k1];
    for (var i = 0; i < boxes.length; i++) {
      var o = boxes[i];
      if (b[0] < o[2] && b[2] > o[0] && b[1] < o[3] && b[3] > o[1]) return;
    }
    boxes.push(b);
    x.strokeStyle = cvar('--halo');
    x.lineWidth = 2.5 * k1;
    x.strokeText(nm, p[0], p[1]);
    x.fillStyle = cvar('--names');
    x.fillText(nm, p[0], p[1]);
  });
  x.textAlign = 'left';
}
function gcPts(la1, lo1, la2, lo2) {
  var r = Math.PI / 180,
    a1 = la1 * r,
    b1 = lo1 * r,
    a2 = la2 * r,
    b2 = lo2 * r,
    d = 2 * Math.asin(Math.sqrt(Math.pow(Math.sin((a2 - a1) / 2), 2) + Math.cos(a1) * Math.cos(a2) * Math.pow(Math.sin((b2 - b1) / 2), 2)));
  if (d < 1e-6) return null;
  var out = [],
    prev = 0;
  for (var i = 0; i <= 64; i++) {
    var f = i / 64,
      A = Math.sin((1 - f) * d) / Math.sin(d),
      B = Math.sin(f * d) / Math.sin(d),
      X = A * Math.cos(a1) * Math.cos(b1) + B * Math.cos(a2) * Math.cos(b2),
      Y = A * Math.cos(a1) * Math.sin(b1) + B * Math.cos(a2) * Math.sin(b2),
      Z = A * Math.sin(a1) + B * Math.sin(a2);
    var la = Math.atan2(Z, Math.sqrt(X * X + Y * Y)) / r,
      lo = Math.atan2(Y, X) / r,
      dl = w180(lo - PJ.lc);
    if (i) {
      while (dl - prev > 180) dl -= 360;
      while (dl - prev < -180) dl += 360;
    }
    prev = dl;
    out.push([PX(dl), PY(la)]);
  }
  return out;
}
function bindMap() {
  var c = $('mapc'),
    drag = null,
    moved = false;
  c.onwheel = function (e) {
    e.preventDefault();
    var r = c.getBoundingClientRect(),
      mx = ((e.clientX - r.left) * c.width) / r.width,
      my = ((e.clientY - r.top) * c.height) / r.height;
    zoomAt(e.deltaY < 0 ? 1.2 : 1 / 1.2, mx, my);
  };
  c.onmousedown = function (e) {
    drag = [e.clientX, e.clientY];
    moved = false;
  };
  window.onmouseup = function (e) {
    if (drag && !moved) tipAt(e);
    drag = null;
  };
  c.onmousemove = function (e) {
    if (!drag) return;
    var r = c.getBoundingClientRect(),
      dx = ((e.clientX - drag[0]) * c.width) / r.width,
      dy = ((e.clientY - drag[1]) * c.height) / r.height;
    if (Math.abs(dx) + Math.abs(dy) > 4) moved = true;
    MAP.x += dx;
    MAP.y += dy;
    drag = [e.clientX, e.clientY];
    drawMap();
  };
}
function tipAt(e) {
  var c = $('mapc'),
    t = $('mtip');
  if (!c || !MAP.data) return;
  var r = c.getBoundingClientRect(),
    k = c.width / r.width,
    mx = (e.clientX - r.left) * k,
    my = (e.clientY - r.top) * k,
    best = null,
    bd = 1e9;
  MAP.data.q.concat(heardList()).forEach(function (q) {
    if (q.lat == null) return;
    var p = P(q.lon, q.lat),
      d = (p[0] - mx) * (p[0] - mx) + (p[1] - my) * (p[1] - my);
    if (d < bd) {
      bd = d;
      best = q;
    }
  });
  var lim = 16 * k;
  if (!best || bd > lim * lim) {
    t.style.display = 'none';
    return;
  }
  var html =
    best.snr !== undefined
      ? '<b style="color:' +
        bcolD(best.band) +
        '">' +
        h(best.call) +
        '</b> · ' +
        h(best.grid) +
        '<br>' +
        T('чув мене') +
        (best.snr ? ' <b>' + h(best.snr) + ' dB</b>' : '') +
        ' · ' +
        h(best.band.replace('m', ' ' + T('м'))) +
        (best.mode ? ' · ' + h(best.mode) : '') +
        (best.km > 0 ? ' · ' + +best.km + ' ' + T('км') : '') +
        '<br>' +
        (ago(best) || '') +
        (best.time ? ' · ' + h(best.time.substr(0, 2)) + ':' + h(best.time.substr(2, 2)) + ' UTC' : '') +
        ' · PSK Reporter'
      : '<b style="color:' +
        bcolD(best.band) +
        '">' +
        h(best.call) +
        '</b> · ' +
        h(best.grid) +
        '<br>' +
        (best.f ? fl(best.f) + ' ' : '') +
        h(best.c || '') +
        '<br>' +
        h((best.band || '').replace('m', ' ' + T('м'))) +
        (best.rcvd ? ' · ' + h(best.rcvd) + ' dB' : '') +
        (best.km > 0 ? ' · ' + +best.km + ' ' + T('км') : '') +
        '<br>' +
        h(best.date || '') +
        ' ' +
        h((best.time || '').substr(0, 2)) +
        ':' +
        h((best.time || '').substr(2, 2)) +
        ' UTC' +
        (qts(best) ? ' · ' + ago({ ts: qts(best) }) + ' ' + T('тому') : '');
  t.innerHTML = html;
  t.style.display = 'block';
  var px = e.clientX - r.left + 14,
    py = e.clientY - r.top + 14;
  if (px + t.offsetWidth > r.width) px = e.clientX - r.left - t.offsetWidth - 14;
  if (py + t.offsetHeight > r.height) py = e.clientY - r.top - t.offsetHeight - 14;
  t.style.left = px + 'px';
  t.style.top = py + 'px';
}
function fitMapCanvas() {
  var c = $('mapc');
  if (!c) return;
  var r = c.getBoundingClientRect(),
    d = window.devicePixelRatio || 1;
  if (r.width > 0) {
    c.width = Math.round(r.width * d);
    c.height = Math.round(r.height * d);
  }
}
window.addEventListener('resize', function () {
  if (cur == 'map') {
    fitMapCanvas();
    drawMap();
  }
});
function loadHeard(quiet) {
  api('api/heard?d=' + encodeURIComponent(MAP.day || ''), function (r) {
    MAP.hd = r;
    if (r.err && !quiet) toast(r.err);
    if (cur == 'map') loadMapData();
  });
}
var MAPI = false;
setInterval(function () {
  if (cur == 'map' && MAPI) loadHeard(true);
}, 60000); // «мене чули»: карта сама підтягує свіже (PSK Reporter опитується не частіше 5 хв — його правило)
function showMap() {
  if (!MAPI) {
    MAPI = true;
    bindMap();
    bindTouch();
    landLoad();
    fetch('api/clabels.txt')
      .then(function (r) {
        return r.text();
      })
      .then(function (t) {
        MAP.cl = t
          .trim()
          .split('\n')
          .map(function (l) {
            return l.split(';');
          })
          .sort(function (a, b) {
            return b[2] - a[2];
          });
        drawMap();
      })
      .catch(function () {});
  }
  MAP.s = 1;
  MAP.x = 0;
  MAP.y = 0;
  fitMapCanvas();
  loadMapData();
  if (MAP.heard) loadHeard(true);
}
function topo(t) {
  var tr = t.transform,
    sx = tr.scale[0],
    sy = tr.scale[1],
    tx = tr.translate[0],
    ty = tr.translate[1],
    arcs = t.arcs.map(function (a) {
      var x = 0,
        y = 0;
      return a.map(function (p) {
        x += p[0];
        y += p[1];
        return [x * sx + tx, y * sy + ty];
      });
    }),
    out = [];
  var o = t.objects.countries || t.objects[Object.keys(t.objects)[0]];
  (o.geometries || [o]).forEach(function (g) {
    var polys = g.type == 'Polygon' ? [g.arcs] : g.type == 'MultiPolygon' ? g.arcs : [];
    polys.forEach(function (rings) {
      rings.forEach(function (ring) {
        var pts = [];
        ring.forEach(function (idx, k) {
          var a = arcs[idx < 0 ? ~idx : idx],
            n = a.length;
          for (var q = 0; q < n; q++) {
            if (k > 0 && q == 0) continue;
            var p = a[idx < 0 ? n - 1 - q : q];
            pts.push(p[0], p[1]);
          }
        });
        if (pts.length >= 6)
          unwrapL(pts).forEach(function (u) {
            out.push(u);
          });
      });
    });
  });
  return out;
}
function unwrapL(u) {
  u = u.slice();
  var mn = u[0],
    mx = u[0],
    j = false;
  for (var i = 2; i < u.length; i += 2) {
    var d = u[i] - u[i - 2],
      sh = d > 180 ? -360 : d < -180 ? 360 : 0;
    if (sh) {
      j = true;
      for (var k = i; k < u.length; k += 2) u[k] += sh;
    }
    mn = Math.min(mn, u[i]);
    mx = Math.max(mx, u[i]);
  }
  var r = [u];
  if (!j) return r;
  function sh2(d) {
    return u.map(function (v, i) {
      return i % 2 ? v : v + d;
    });
  }
  if (mn < -180) r.push(sh2(360));
  if (mx > 180) r.push(sh2(-360));
  return r;
}
function landLoad() {
  var c = null;
  try {
    c = localStorage.getItem('ua2_land');
  } catch (e) {}
  if (c) {
    try {
      MAP.land = topo(JSON.parse(c));
      drawMap();
      return;
    } catch (e) {}
  }
  api('api/land', function (l) {
    if (!MAP.land) {
      MAP.land = l.map(function (r) {
        var f = [];
        r.forEach(function (p) {
          f.push(p[0], p[1]);
        });
        return f;
      });
      drawMap();
    }
  });
  fetch('api/atlas')
    .then(function (r) {
      return r.text();
    })
    .then(function (t) {
      var j = JSON.parse(t),
        l = topo(j);
      if (l.length > 10) {
        MAP.land = l;
        try {
          localStorage.setItem('ua2_land', t);
        } catch (e) {}
        drawMap();
      }
    })
    .catch(function () {});
}
var PN = { '24h': 'За добу', '7d': '7 днів', '30d': '30 днів', 'y': 'Цей рік', '': 'Весь час' };
function openPer() {
  $('chH').textContent = 'Період';
  var o = PERIODS;
  $('chB').innerHTML =
    o
      .map(function (p, j) {
        return '<div class="bi' + (MAP.day == p[0] ? ' sel' : '') + '" data-j="' + j + '">' + h(p[1]) + '</div>';
      })
      .join('') +
    '<div class="bi" data-j="clear" style="color:var(--ac);font-weight:700">' +
    ic('erase') +
    ' Очистити карту — далі лише нові</div>';
  $('chB').onclick = function (e) {
    var d = e.target.closest('.bi');
    if (!d) return;
    close_();
    if (d.dataset.j === 'clear') mapClear();
    else setPeriod(o[+d.dataset.j][0]);
  };
  $('dCh').classList.add('on');
}
function openBandsMap() {
  var b = (MAP.data && MAP.data.bands) || [],
    o = [['', 'Усі діапазони']].concat(
      b.map(function (x) {
        return [x, x.replace('m', ' м')];
      })
    );
  $('chH').textContent = 'Діапазон';
  $('chB').innerHTML = o
    .map(function (p, j) {
      return '<div class="bi' + (MAP.band == p[0] ? ' sel' : '') + '" data-j="' + j + '">' + h(p[1]) + '</div>';
    })
    .join('');
  $('chB').onclick = function (e) {
    var d = e.target.closest('.bi');
    if (!d) return;
    close_();
    MAP.band = o[+d.dataset.j][0];
    loadMapData();
  };
  $('dCh').classList.add('on');
}
function loadMapData() {
  api('api/qsomap?band=' + encodeURIComponent(MAP.band) + '&d=' + MAP.day, function (d) {
    MAP.data = d;
    $('mapf').innerHTML =
      '<button class="' +
      (MAP.heard ? 'on' : 'off') +
      '" onclick="toggleHeard()">Мене чули (PSK)</button><button onclick="openBandsMap()">' +
      (MAP.band ? '<span style="color:' + bcolD(MAP.band) + '">●</span> ' + h(MAP.band.replace('m', ' м')) : 'Усі діапазони') +
      '</button><button onclick="openPer()">' +
      h(PN[MAP.day] || 'За добу') +
      '  <span style="font-size:calc(11px*var(--fz))">▾</span></button>';
    var sq = {},
      ct = {},
      far = 0;
    d.q.forEach(function (q) {
      if (q.grid && q.grid.length >= 4) sq[q.grid.substr(0, 4)] = 1;
      if (q.dx) ct[q.dx] = 1;
      if (q.km > far) far = q.km;
    });
    var hl = heardList(),
      rx = {},
      rx4 = {},
      hf = 0;
    hl.forEach(function (q) {
      (q.mode == 'FT4' ? rx4 : rx)[q.call] = 1;
      if (q.km > hf) hf = q.km;
    });
    // легенда: що означають лінії й точки (огляд 13.11: «0 мене чули» при 14 лініях плутало)
    $('maps').innerHTML =
      '<span><i class="lgl"></i><b>' +
      d.q.length +
      '</b>QSO — лінії</span>' +
      (MAP.heard
        ? '<span><i class="lgd"></i>мене чули (PSK): <b>' +
          Object.keys(rx).length +
          '</b>FT8 · <b>' +
          Object.keys(rx4).length +
          '</b>FT4</span>' +
          (hf > 0 ? '<span>найдалі мене чули: <b>' + hf.toLocaleString('uk-UA') + '</b>км</span>' : '')
        : '<span><b>' +
          Object.keys(sq).length +
          '</b>квадратів</span><span><b>' +
          Object.keys(ct).length +
          '</b>країн</span>' +
          (far > 0 ? '<span>найдальше: <b>' + far.toLocaleString('uk-UA') + '</b>км</span>' : ''));
    fitMapCanvas();
    drawMap();
  });
}
function bindTouch() {
  var c = $('mapc'),
    t0 = null,
    d0 = 0,
    s0 = 1,
    moved = false;
  function pt(e, i) {
    var r = c.getBoundingClientRect(),
      k = c.width / r.width;
    return [(e.touches[i].clientX - r.left) * k, (e.touches[i].clientY - r.top) * k];
  }
  c.addEventListener(
    'touchstart',
    function (e) {
      e.preventDefault();
      moved = false;
      if (e.touches.length == 1) t0 = pt(e, 0);
      else if (e.touches.length == 2) {
        var a = pt(e, 0),
          b = pt(e, 1);
        d0 = Math.hypot(a[0] - b[0], a[1] - b[1]);
        s0 = MAP.s;
        t0 = [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2];
      }
    },
    { passive: false }
  );
  c.addEventListener(
    'touchmove',
    function (e) {
      e.preventDefault();
      if (e.touches.length == 1 && t0) {
        var p = pt(e, 0);
        if (Math.abs(p[0] - t0[0]) + Math.abs(p[1] - t0[1]) > 6) moved = true;
        MAP.x += p[0] - t0[0];
        MAP.y += p[1] - t0[1];
        t0 = p;
        drawMap();
      } else if (e.touches.length == 2) {
        moved = true;
        var a = pt(e, 0),
          b = pt(e, 1),
          d = Math.hypot(a[0] - b[0], a[1] - b[1]),
          m = [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2];
        zoomAt((s0 * d) / d0 / MAP.s, m[0], m[1]);
        MAP.x += m[0] - t0[0];
        MAP.y += m[1] - t0[1];
        t0 = m;
        drawMap();
      }
    },
    { passive: false }
  );
  c.addEventListener('touchend', function (e) {
    if (!moved && e.changedTouches.length == 1 && e.touches.length == 0) {
      var tt = e.changedTouches[0];
      tipAt({ clientX: tt.clientX, clientY: tt.clientY });
    }
    if (e.touches.length == 1) t0 = pt(e, 0);
  });
}
