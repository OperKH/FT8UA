/* FT8UA 2.0 · ua2_draw.js — Картинки: добовий звіт, карта-трофей, загальний підсумок. Частина web/ua2.html: ядро вставляє файл на місце «#include» (порядок файлів = порядок виконання). */
/* Добовий звіт — порт 1.0 DaySummary.render (картинка 1080 px) */
var UA_LOGO =
    'data:image/png;base64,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',
  UA_LOGO_I = null;
var DS = {
  BG: '#0E1A2B',
  CARD: '#13243A',
  CARD2: '#1B3354',
  TXT: '#F2F5FA',
  MUT: '#8394AD',
  SUB: '#C9D4E3',
  GOLD: '#FFD24A',
  BLUE: '#4D8DFF',
  TEAL: '#29B6C6',
  SEA: '#12243B',
  LAND: '#1B3354',
  COAST: '#2A4A75',
  HEARD: 'rgba(142,187,242,0.70)',
  HEDGE: '#0E3A40'
};
function dsPl(n, a, b, c) {
  var x = Math.abs(n) % 100,
    y = x % 10;
  if (x >= 11 && x <= 14) return c;
  if (y == 1) return a;
  if (y >= 2 && y <= 4) return b;
  return c;
}
function dsKm(v) {
  return String(Math.round(v)).replace(/\B(?=(\d{3})+(?!\d))/g, ' ');
}
function dsHm(t) {
  t = (t || '').replace(/[^0-9]/g, '');
  return t.length >= 4 ? t.substr(0, 2) + ':' + t.substr(2, 2) : '';
}
var DS_MON = ['січня', 'лютого', 'березня', 'квітня', 'травня', 'червня', 'липня', 'серпня', 'вересня', 'жовтня', 'листопада', 'грудня'];
function dsLong(d) {
  return +d.substr(6, 2) + ' ' + DS_MON[+d.substr(4, 2) - 1] + ' ' + d.substr(0, 4);
}
function dsBandOrd(b) {
  var n = parseInt((b || '').replace(/[^0-9]/g, '')) || 0;
  return /cm$/.test(b) ? -n : n * 100;
}
function dsF(sz, bold) {
  return (bold ? '700 ' : '400 ') + sz + 'px "FT8UA Flags",sans-serif';
}
function dsBlk(sz) {
  return '900 ' + sz + 'px "FT8UA Flags",sans-serif';
}
function dsFit(g, s, x, y, w, font, col, al) {
  var m = /(\d+)px/.exec(font),
    sz = +m[1];
  g.font = font;
  g.fillStyle = col;
  g.textAlign = al || 'left';
  while (g.measureText(s).width > w && sz > 14) {
    sz--;
    g.font = font.replace(/\d+px/, sz + 'px');
  }
  g.fillText(s, x, y);
  g.textAlign = 'left';
}
function dsRR(g, x, y, w, h, r) {
  g.beginPath();
  g.roundRect ? g.roundRect(x, y, w, h, r) : g.rect(x, y, w, h);
}
function dsCard(g, x, y, w, h) {
  g.fillStyle = DS.CARD;
  dsRR(g, x, y, w, h, 26);
  g.fill();
}
function dsBig(g, n, lab, x, y, w, col) {
  dsFit(g, n, x, y, w, dsBlk(104), col);
  dsFit(g, lab, x, y + 44, w, dsF(28), DS.MUT);
}
function dsBar(g, x, y, w, fr, col) {
  g.fillStyle = DS.CARD2;
  dsRR(g, x, y, w, 16, 8);
  g.fill();
  g.fillStyle = col;
  dsRR(g, x, y, Math.max(16, w * Math.min(1, fr)), 16, 8);
  g.fill();
}
function dsHead(g, s, x, y) {
  g.font = dsF(22, 1);
  g.fillStyle = DS.MUT;
  try {
    g.letterSpacing = '2.6px';
  } catch (e) {}
  g.fillText(s.toUpperCase(), x, y);
  try {
    g.letterSpacing = '0px';
  } catch (e) {}
}
function dsModeCol(m) {
  return m == 'FT8' ? DS.BLUE : m == 'FT4' ? DS.TEAL : m == 'SSB' ? '#F5A623' : '#9AA4B1';
}
function dsW180(x) {
  while (x > 180) x -= 360;
  while (x < -180) x += 360;
  return x;
}
/* карта «трофей» (1.0 LogTools.drawMap, trophyMap): Меркатор, центр — мій QTH, масштаб за точками */
function dsGc(la1, lo1, la2, lo2) {
  var r = Math.PI / 180,
    a1 = la1 * r,
    b1 = lo1 * r,
    a2 = la2 * r,
    b2 = lo2 * r,
    d = 2 * Math.asin(Math.sqrt(Math.pow(Math.sin((a2 - a1) / 2), 2) + Math.cos(a1) * Math.cos(a2) * Math.pow(Math.sin((b2 - b1) / 2), 2)));
  if (d < 1e-6) return null;
  var out = [];
  for (var i = 0; i <= 64; i++) {
    var f = i / 64,
      A = Math.sin((1 - f) * d) / Math.sin(d),
      B = Math.sin(f * d) / Math.sin(d),
      X = A * Math.cos(a1) * Math.cos(b1) + B * Math.cos(a2) * Math.cos(b2),
      Y = A * Math.cos(a1) * Math.sin(b1) + B * Math.cos(a2) * Math.sin(b2),
      Z = A * Math.sin(a1) + B * Math.sin(a2);
    out.push([Math.atan2(Z, Math.sqrt(X * X + Y * Y)) / r, Math.atan2(Y, X) / r]);
  }
  return out;
}
function dsMap(g, X, Y, W, H, qs, hd, me) {
  var all = qs.concat(hd).filter(function (q) {
      return q.lat != null;
    }),
    c = me || [50, 30],
    lonC = c[1],
    minX = 0,
    maxX = 0,
    minY = merc(c[0]),
    maxY = minY;
  all.forEach(function (q) {
    var x = dsW180(q.lon - lonC),
      y = merc(q.lat);
    minX = Math.min(minX, x);
    maxX = Math.max(maxX, x);
    minY = Math.min(minY, y);
    maxY = Math.max(maxY, y);
  });
  var sX = Math.max(maxX - minX, 36),
    sY = Math.max(maxY - minY, 22),
    mX = (maxX + minX) / 2,
    mY = (maxY + minY) / 2,
    s = Math.min(W / (sX * 1.3), H / (sY * 1.35));
  s = Math.max(s, W / 360);
  var ox = X + W / 2 - mX * s,
    oy = Y + H / 2 + mY * s,
    px = function (dl) {
      return ox + dl * s;
    },
    py = function (la) {
      return oy - merc(la) * s;
    },
    u = Math.min(W, H);
  g.fillStyle = DS.SEA;
  g.fillRect(X, Y, W, H);
  g.strokeStyle = 'rgba(255,255,255,0.063)';
  g.lineWidth = Math.max(1, u / 900);
  g.beginPath();
  for (var lo = -180; lo < 180; lo += 30)
    for (var k = -1; k <= 1; k++) {
      var xx = px(dsW180(lo - lonC) + 360 * k);
      if (xx >= X && xx <= X + W) {
        g.moveTo(xx, Y);
        g.lineTo(xx, Y + H);
      }
    }
  for (var la = -60; la <= 80; la += 20) {
    g.moveTo(X, py(la));
    g.lineTo(X + W, py(la));
  }
  g.stroke();
  if (MAP.land) {
    g.fillStyle = DS.LAND;
    g.strokeStyle = DS.COAST;
    g.lineWidth = Math.max(1, u / 1100);
    MAP.land.forEach(function (f) {
      for (var k = -1; k <= 1; k++) {
        var off = -lonC + 360 * k,
          mn = 1e9,
          mx = -1e9;
        for (var j = 0; j < f.length; j += 2) {
          var x = px(f[j] + off);
          mn = Math.min(mn, x);
          mx = Math.max(mx, x);
        }
        if (mx < X || mn > X + W) continue;
        g.beginPath();
        for (j = 0; j < f.length; j += 2) {
          x = px(f[j] + off);
          var y = py(f[j + 1]);
          j ? g.lineTo(x, y) : g.moveTo(x, y);
        }
        g.closePath();
        g.fill();
        g.stroke();
      }
    });
  }
  var r = Math.max(3.5, u / 170);
  g.lineCap = 'round';
  if (me)
    qs.forEach(function (q) {
      if (q.lat == null) return;
      var p = dsGc(me[0], me[1], q.lat, q.lon);
      if (!p) return;
      var prev = 0,
        pts = [];
      for (var i = 0; i < p.length; i++) {
        var dl = dsW180(p[i][1] - lonC);
        if (i) {
          while (dl - prev > 180) dl -= 360;
          while (dl - prev < -180) dl += 360;
        }
        prev = dl;
        pts.push([px(dl), py(p[i][0])]);
      }
      [
        ['rgba(0,0,0,0.4)', Math.max(2.4, u / 220)],
        ['rgba(255,210,74,0.8)', Math.max(1.4, u / 360)]
      ].forEach(function (st) {
        g.strokeStyle = st[0];
        g.lineWidth = st[1];
        g.beginPath();
        pts.forEach(function (t, i) {
          i ? g.lineTo(t[0], t[1]) : g.moveTo(t[0], t[1]);
        });
        g.stroke();
      });
    });
  var xy = function (la, lo) {
    return [ox + dsW180(lo - lonC) * s, oy - merc(la) * s];
  };
  hd.forEach(function (q) {
    if (q.lat == null) return;
    var t = xy(q.lat, q.lon);
    g.beginPath();
    g.arc(t[0], t[1], r * 0.9, 0, 7);
    g.fillStyle = DS.HEARD;
    g.fill();
    g.strokeStyle = DS.HEDGE;
    g.lineWidth = Math.max(1.2, r * 0.35);
    g.stroke();
  });
  var wl = Math.max(1.5, r * 0.45);
  qs.forEach(function (q) {
    if (q.lat == null) return;
    var t = xy(q.lat, q.lon);
    g.beginPath();
    g.arc(t[0], t[1], r * 1.15, 0, 7);
    g.fillStyle = DS.GOLD;
    g.fill();
    g.strokeStyle = '#fff';
    g.lineWidth = wl;
    g.stroke();
    g.beginPath();
    g.arc(t[0], t[1], r * 1.15 + wl / 2, 0, 7);
    g.strokeStyle = DS.BG;
    g.lineWidth = Math.max(1.2, r * 0.35);
    g.stroke();
  });
  if (me) {
    var t = xy(me[0], me[1]);
    g.beginPath();
    g.arc(t[0], t[1], r * 2.6, 0, 7);
    g.fillStyle = 'rgba(77,141,255,0.4)';
    g.fill();
    g.beginPath();
    g.arc(t[0], t[1], r * 1.2, 0, 7);
    g.fillStyle = '#fff';
    g.fill();
    g.beginPath();
    g.arc(t[0], t[1], r * 1.9, 0, 7);
    g.strokeStyle = '#fff';
    g.lineWidth = r * 0.45;
    g.stroke();
  }
}
function dsRender(D) {
  var W = 1080,
    M = 56,
    CW = W - 2 * M,
    ac = DS.GOLD,
    cv = document.createElement('canvas');
  cv.width = W;
  cv.height = 3400;
  var g = cv.getContext('2d');
  g.fillStyle = DS.BG;
  g.fillRect(0, 0, W, 3400);
  g.textBaseline = 'alphabetic';
  var qs = D.q || [],
    hd = D.hd || [],
    i,
    ctry = {},
    cont = {},
    sq = {},
    cq = {},
    itu = {},
    bands = {},
    modes = {},
    farQ = null;
  qs.forEach(function (q) {
    if (q.dx) ctry[q.dx] = 1;
    if (q.cont) cont[q.cont] = 1;
    if (/^[A-R]{2}[0-9]{2}/.test(q.grid)) sq[q.grid.substr(0, 4)] = 1;
    if (q.cq > 0) cq[q.cq] = 1;
    if (q.itu > 0) itu[q.itu] = 1;
    if (q.km != null && (!farQ || q.km > farQ.km)) farQ = q;
    if (q.band) bands[q.band] = (bands[q.band] || 0) + 1;
    var m = q.mode || 'FT8';
    modes[m] = (modes[m] || 0) + 1;
  });
  var nQ = qs.length,
    nC = Object.keys(ctry).length,
    nS = Object.keys(sq).length,
    nCq = Object.keys(cq).length,
    nItu = Object.keys(itu).length,
    far = farQ ? farQ.km : -1;
  var bk = Object.keys(bands).sort(function (a, b) {
      return dsBandOrd(b) - dsBandOrd(a);
    }),
    mk = Object.keys(modes).sort(function (a, b) {
      var ra = a == 'FT8' ? 0 : a == 'FT4' ? 1 : 2,
        rb = b == 'FT8' ? 0 : b == 'FT4' ? 1 : 2;
      return ra != rb ? ra - rb : a < b ? -1 : a > b ? 1 : 0;
    });
  var pr = {},
    p8 = {},
    p4 = {},
    pFar = -1;
  hd.forEach(function (q) {
    pr[q.call] = 1;
    (q.mode == 'FT4' ? p4 : p8)[q.call] = 1;
    pFar = Math.max(pFar, q.km || 0);
  });
  var pskN = Object.keys(pr).length,
    pFt8 = Object.keys(p8).length,
    pFt4 = Object.keys(p4).length;
  var heard = D.heard || 0,
    heardCtry = D.heardCtry || 0,
    y;
  // шапка
  var date = dsLong(D.day);
  g.font = dsBlk(40);
  g.fillStyle = ac;
  g.textAlign = 'right';
  g.fillText(date, W - M, 104);
  var dw1 = g.measureText(date).width;
  var bm = bk
      .map(function (b) {
        return b.replace('m', ' м');
      })
      .join(' · '),
    md = mk.join(' / ');
  if (md) bm += (bm ? ' · ' : '') + md;
  g.font = dsF(26, 1);
  g.fillStyle = DS.MUT;
  if (bm) g.fillText(bm, W - M, 148);
  var dateW = Math.max(dw1, g.measureText(bm).width);
  g.textAlign = 'left';
  dsFit(g, (D.my || '').toUpperCase(), M, 132, CW - dateW - 30, dsBlk(96), DS.TXT);
  g.font = dsF(30, 1);
  g.fillStyle = DS.MUT;
  g.fillText((D.grid ? D.grid + ' · ' : '') + 'Підсумок дня', M, 182);
  y = 182;
  var st = [];
  if ((D.rig || '').trim()) st.push(D.rig.trim());
  if ((D.pwr || '').trim()) st.push(D.pwr.trim().replace(/\s*w$/i, '') + ' W');
  if ((D.ant || '').trim()) st.push(D.ant.trim());
  if (st.length) {
    y += 40;
    dsFit(g, st.join(' · '), M, y, CW, dsF(25), DS.SUB);
  }
  // карта
  y += 34;
  var mh = 540;
  g.save();
  dsRR(g, M, y, CW, mh, 28);
  g.clip();
  dsMap(g, M, y, CW, mh, qs, hd, D.me || null);
  var l1 = "зв'язок",
    l2 = 'мене чули (PSK Reporter)';
  g.font = dsF(23);
  var lw = 16 + 24 + g.measureText(l1).width + (hd.length ? 26 + 24 + g.measureText(l2).width : 0) + 16,
    lx = M + 18,
    ly = y + mh - 16 - 46;
  g.fillStyle = 'rgba(14,26,43,0.85)';
  dsRR(g, lx, ly, lw, 46, 12);
  g.fill();
  var cx = lx + 24,
    cy = ly + 23;
  g.beginPath();
  g.arc(cx, cy, 8, 0, 7);
  g.fillStyle = ac;
  g.fill();
  g.strokeStyle = '#fff';
  g.lineWidth = 2.5;
  g.stroke();
  g.fillStyle = DS.TXT;
  g.fillText(l1, cx + 16, cy + 8);
  if (hd.length) {
    cx += 16 + g.measureText(l1).width + 26 + 8;
    g.beginPath();
    g.arc(cx, cy, 8, 0, 7);
    g.fillStyle = DS.HEARD;
    g.fill();
    g.fillStyle = DS.TXT;
    g.fillText(l2, cx + 16, cy + 8);
  }
  g.restore();
  y += mh + 36;
  // три великі числа
  var cw3 = (CW - 32) / 3;
  if (nQ == 0) {
    y += 70;
    g.font = dsBlk(52);
    g.fillStyle = DS.TXT;
    g.fillText("Зв'язків цього дня ще немає", M, y);
    y += 50;
  } else {
    y += 92;
    dsBig(g, '' + nQ, dsPl(nQ, "зв'язок", "зв'язки", "зв'язків"), M, y, cw3, DS.TXT);
    dsBig(g, '' + nC, dsPl(nC, 'країна', 'країни', 'країн'), M + cw3 + 16, y, cw3, DS.TXT);
    if (far > 0) dsBig(g, dsKm(far), 'км — найдальший', M + 2 * (cw3 + 16), y, cw3 + 20, ac);
    else dsBig(g, '' + nS, dsPl(nS, 'квадрат', 'квадрати', 'квадратів'), M + 2 * (cw3 + 16), y, cw3, DS.TXT);
    y += 44 + 36;
  }
  // трофей дня
  if (farQ && far > 0) {
    var th = 196,
      rx = M + CW - 300;
    g.strokeStyle = ac;
    g.lineWidth = 3;
    dsRR(g, M + 1.5, y + 1.5, CW - 3, th - 3, 26);
    g.stroke();
    g.setLineDash([10, 8]);
    g.beginPath();
    g.moveTo(rx, y + 14);
    g.lineTo(rx, y + th - 14);
    g.stroke();
    g.setLineDash([]);
    g.font = dsF(20, 1);
    g.fillStyle = ac;
    try {
      g.letterSpacing = '4px';
    } catch (e) {}
    g.fillText('ТРОФЕЙ ДНЯ', M + 32, y + 50);
    try {
      g.letterSpacing = '0px';
    } catch (e) {}
    dsFit(g, farQ.call, M + 32, y + 116, rx - M - 60, dsBlk(58), DS.TXT);
    var cn = farQ.c || '',
      g4 = (farQ.grid || '').substr(0, 4);
    dsFit(g, cn + (g4 ? (cn ? ' · ' : '') + g4 : ''), M + 32, y + 160, rx - M - 60, dsF(28), DS.SUB);
    var bmo = [];
    if (farQ.band) bmo.push(farQ.band.replace('m', ' м'));
    if (farQ.mode) bmo.push(farQ.mode);
    var t = dsHm(farQ.time),
      ry = y + 66;
    if (bmo.length) {
      dsFit(g, bmo.join(' · '), rx + 32, ry, 250, dsF(29, 1), DS.TXT);
      ry += 46;
    }
    if (t) {
      g.font = dsF(29, 1);
      g.fillStyle = DS.TXT;
      g.fillText(t + ' UTC', rx + 32, ry);
      ry += 46;
    }
    g.font = dsF(29, 1);
    g.fillStyle = ac;
    g.fillText(dsKm(far) + ' км', rx + 32, ry);
    y += th + 24;
  }
  // Режими / Ефір
  var psk = pskN > 0,
    swl = heard > 0;
  if (mk.length || psk || swl) {
    var mrows = Math.min(4, mk.length),
      hw = (CW - 24) / 2,
      hL = 76 + Math.max(1, mrows) * 66 + 10,
      hR = 76 + (psk ? (pFt4 > 0 || pFar > 0 ? 90 : 56) : 0) + (swl ? 56 : 0) + (nCq > 0 || nItu > 0 ? 44 : 0) + 10,
      ch = Math.max(hL, hR);
    dsCard(g, M, y, hw, ch);
    dsHead(g, 'Режими', M + 28, y + 50);
    var maxN = 1;
    mk.forEach(function (m) {
      maxN = Math.max(maxN, modes[m]);
    });
    var ry2 = y + 100;
    mk.slice(0, mrows).forEach(function (m) {
      g.font = dsF(28, 1);
      g.fillStyle = DS.TXT;
      g.fillText(m, M + 28, ry2);
      g.textAlign = 'right';
      g.fillText('' + modes[m], M + hw - 28, ry2);
      g.textAlign = 'left';
      dsBar(g, M + 28, ry2 + 14, hw - 56, modes[m] / maxN, dsModeCol(m));
      ry2 += 66;
    });
    var bx = M + hw + 24;
    dsCard(g, bx, y, hw, ch);
    dsHead(g, 'Ефір', bx + 28, y + 50);
    var yy = y + 100;
    if (psk) {
      g.font = dsBlk(40);
      g.fillStyle = DS.TXT;
      var n = '' + pskN,
        nw = g.measureText(n).width;
      g.fillText(n, bx + 28, yy);
      dsFit(g, ' ' + dsPl(pskN, 'станція чула', 'станції чули', 'станцій чули') + ' мене', bx + 28 + nw, yy, hw - 60 - nw, dsF(26), DS.SUB);
      yy += 40;
      var sb = [];
      if (pFt4 > 0) sb.push('FT8 ' + pFt8 + ' · FT4 ' + pFt4);
      if (pFar > 0) sb.push('до ' + dsKm(pFar) + ' км');
      if (sb.length) {
        dsFit(g, sb.join(' · '), bx + 28, yy, hw - 56, dsF(24), DS.MUT);
        yy += 50;
      } else yy += 16;
    }
    if (swl) {
      g.font = dsBlk(40);
      g.fillStyle = DS.TXT;
      n = '' + heard;
      nw = g.measureText(n).width;
      g.fillText(n, bx + 28, yy);
      dsFit(
        g,
        ' чув я' + (heardCtry > 0 ? ' · ' + heardCtry + ' ' + dsPl(heardCtry, 'країна', 'країни', 'країн') : ''),
        bx + 28 + nw,
        yy,
        hw - 60 - nw,
        dsF(26),
        DS.SUB
      );
      yy += 56;
    }
    if (nCq > 0 || nItu > 0)
      dsFit(
        g,
        nCq + ' ' + dsPl(nCq, 'зона', 'зони', 'зон') + ' CQ · ' + nItu + ' ' + dsPl(nItu, 'зона', 'зони', 'зон') + ' ITU',
        bx + 28,
        yy,
        hw - 56,
        dsF(24),
        DS.MUT
      );
    y += ch + 24;
  }
  // діапазони
  if (bk.length > 1) {
    var rows = Math.min(6, bk.length),
      bh = 76 + rows * 56 + 6,
      mb = 1;
    dsCard(g, M, y, CW, bh);
    dsHead(g, 'Діапазони', M + 28, y + 50);
    bk.forEach(function (b) {
      mb = Math.max(mb, bands[b]);
    });
    var by = y + 104;
    bk.slice(0, rows).forEach(function (b) {
      g.font = dsF(28, 1);
      g.fillStyle = DS.TXT;
      g.fillText(b.replace('m', ' м'), M + 28, by);
      g.textAlign = 'right';
      g.fillText('' + bands[b], M + CW - 28, by);
      g.textAlign = 'left';
      dsBar(g, M + 150, by - 18, CW - 150 - 110, bands[b] / mb, ac);
      by += 56;
    });
    y += bh + 24;
  }
  // позивні-жетони
  var calls = [];
  qs.forEach(function (q) {
    var c = (q.call || '').toUpperCase();
    if (c && calls.indexOf(c) < 0) calls.push(c);
  });
  if (farQ) {
    var fi = calls.indexOf((farQ.call || '').toUpperCase());
    if (fi >= 0) calls.splice(fi, 1);
  }
  if (calls.length) {
    g.font = dsF(27, 1);
    var x = M,
      cy2 = y,
      shown = 0;
    for (i = 0; i < calls.length; i++) {
      var cw = g.measureText(calls[i]).width + 36;
      if (x + cw > M + CW) {
        x = M;
        cy2 += 62;
      }
      if (cy2 > y + 62 * 3) break;
      g.fillStyle = DS.CARD2;
      dsRR(g, x, cy2, cw, 50, 14);
      g.fill();
      g.fillStyle = DS.TXT;
      g.fillText(calls[i], x + 18, cy2 + 35);
      x += cw + 12;
      shown++;
    }
    y = cy2 + 50 + 20;
    if (shown < calls.length) {
      g.font = dsF(24, 1);
      g.fillStyle = DS.MUT;
      g.fillText('+' + (calls.length - shown), M, y + 10);
      y += 30;
    }
  }
  var names = [],
    seen = {};
  qs.forEach(function (q) {
    if (q.dx && !seen[q.dx] && q.c) {
      seen[q.dx] = 1;
      names.push(q.c);
    }
  });
  if (names.length) {
    y += 16;
    g.font = dsF(25);
    g.fillStyle = DS.SUB;
    var line = '',
      ly2 = y + 10;
    names.forEach(function (nm) {
      var p = (line ? ' · ' : '') + nm;
      if (line && g.measureText(line + p).width > CW) {
        g.fillText(line, M, ly2);
        ly2 += 38;
        line = '';
        p = nm;
      }
      line += p;
    });
    if (line) {
      g.fillText(line, M, ly2);
      ly2 += 38;
    }
    y = ly2;
  }
  // підвал
  y += 36;
  var t1 = 'FT8UA',
    t2 = 'ГО «Оператори аматорських радіостанцій України»';
  g.font = dsBlk(28);
  var w1 = g.measureText(t1).width;
  g.font = dsF(22);
  var tw = Math.max(w1, g.measureText(t2).width),
    x0 = (W - (64 + 18 + tw)) / 2;
  if (UA_LOGO_I && UA_LOGO_I.complete) g.drawImage(UA_LOGO_I, x0, y, 64, 64);
  g.font = dsBlk(28);
  g.fillStyle = DS.GOLD;
  g.fillText(t1, x0 + 82, y + 28);
  g.font = dsF(22);
  g.fillStyle = DS.MUT;
  g.fillText(t2, x0 + 82, y + 58);
  y += 64 + 44;
  var H = Math.min(3400, Math.round(y)),
    out = document.createElement('canvas');
  out.width = W;
  out.height = H;
  out.getContext('2d').drawImage(cv, 0, 0);
  return out;
}
var DAY_CV = null,
  DAY_D = '',
  DAY_NAME = 'FT8UA.png';
function openDay(day) {
  if (!UA_LOGO_I) {
    UA_LOGO_I = new Image();
    UA_LOGO_I.src = UA_LOGO;
  }
  api('api/day?d=' + day, function (D) {
    if (!D || !(D.q || []).length) {
      toast('За ' + fmtD(day) + ' QSO в журналі немає');
      return;
    }
    var go = function () {
      DAY_CV = dsRender(D);
      DAY_D = D.day;
      DAY_NAME = 'FT8UA_' + D.day + '.png';
      $('dySw').style.display = 'none';
      $('dyT').textContent = 'Підсумок за ' + fmtD(D.day);
      $('dyI').src = DAY_CV.toDataURL('image/png');
      close_();
      $('dDay').classList.add('on');
    };
    var n = 0,
      wt = function () {
        if ((MAP.land || n++ > 25) && UA_LOGO_I.complete) go();
        else setTimeout(wt, 150);
      };
    if (!MAP.land)
      try {
        landLoad();
      } catch (e) {}
    wt();
  });
}
function dayOut(share) {
  if (!DAY_CV) return;
  DAY_CV.toBlob(function (b) {
    if (S.web) {
      saveBlob(b, DAY_NAME);
      return;
    }
    var x = new XMLHttpRequest();
    x.open('POST', 'api/img?name=' + encodeURIComponent(DAY_NAME) + (share ? '&share=1' : ''));
    x.onload = function () {
      try {
        var r = JSON.parse(x.responseText);
        if (r.msg) toast(r.msg);
      } catch (e) {}
    };
    x.send(b);
  }, 'image/png');
}
/* «Загальний підсумок журналу» / «Підсумок станції за даними QRZ» — порт 1.0 LogSummary.render */
var SUM_MC = [
  '#4D8DFF',
  '#29B6C6',
  '#F5A623',
  '#B98CFF',
  '#FF6B9A',
  '#E0C35A',
  '#5FD38D',
  '#FF8A4C',
  '#7C7CFF',
  '#D46BE0',
  '#9AA4B1',
  '#4FC3F7',
  '#C0CA33',
  '#EF5350'
];
function sumN(v) {
  return String(v).replace(/\B(?=(\d{3})+(?!\d))/g, ' ');
}
function sumPct(a, b) {
  if (b <= 0) return '0%';
  var p = Math.round((a * 100) / b);
  return (p == 0 && a > 0 ? '<1' : p) + '%';
}
function sumBandM(b) {
  var k = (b || '').trim().toLowerCase(),
    v;
  if (/cm$/.test(k)) return parseFloat(k) / 100;
  if (/mm$/.test(k)) return parseFloat(k) / 1000;
  if (/m$/.test(k)) {
    v = parseFloat(k);
    return v > 0 ? v : -1;
  }
  return -1;
}
function sumDark(b) {
  var c = BC[(b || '').toLowerCase()] || '#9E9E9E',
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
function sumSorted(m) {
  return Object.keys(m)
    .map(function (k) {
      return [k, m[k]];
    })
    .sort(function (a, b) {
      return b[1] - a[1];
    });
}
function sumGrid2(g, title, rows, total, x, y, cw, colors, bandNames) {
  var top = 1;
  rows.forEach(function (e) {
    top = Math.max(top, e[1]);
  });
  var rr = Math.ceil(rows.length / 2),
    rowH = 58,
    ch = 76 + rr * rowH + 12,
    colW = (cw - 56 - 44) / 2,
    other = 0;
  dsCard(g, x, y, cw, ch);
  dsHead(g, title, x + 28, y + 50);
  rows.forEach(function (e, i) {
    var cx = x + 28 + Math.floor(i / rr) * (colW + 44),
      cy = y + 100 + (i % rr) * rowH,
      k = e[0],
      name = bandNames
        ? sumBandM(k) < 0
          ? 'невідомо'
          : /cm$/.test(k)
            ? k.replace('cm', ' см')
            : k.replace('m', ' м')
        : k == '?'
          ? 'невідомо'
          : k,
      col = DS.GOLD;
    if (colors) {
      col = k == 'FT8' ? colors[0] : k == 'FT4' ? colors[1] : k == 'SSB' ? colors[2] : colors[3 + (other++ % (colors.length - 3))];
    } else if (bandNames) col = sumDark(k);
    var num = sumN(e[1]) + ' · ' + sumPct(e[1], total);
    g.font = dsF(23);
    g.fillStyle = DS.SUB;
    g.textAlign = 'right';
    g.fillText(num, cx + colW, cy);
    var nw = g.measureText(num).width;
    g.textAlign = 'left';
    dsFit(g, name, cx, cy, colW - nw - 16, dsF(25, 1), DS.TXT);
    dsBar(g, cx, cy + 12, colW, e[1] / top, col);
  });
  return y + ch;
}
function sumMap(g, X, Y, W, H, pts, me) {
  var qs = pts.map(function (p) {
      return { lat: p[0], lon: p[1] };
    }),
    c = me || [50, 30],
    lonC = c[1],
    minX = 0,
    maxX = 0,
    minY = merc(c[0]),
    maxY = minY;
  qs.forEach(function (q) {
    var x = dsW180(q.lon - lonC),
      y = merc(q.lat);
    minX = Math.min(minX, x);
    maxX = Math.max(maxX, x);
    minY = Math.min(minY, y);
    maxY = Math.max(maxY, y);
  });
  var sX = Math.max(maxX - minX, 36),
    sY = Math.max(maxY - minY, 22),
    mX = (maxX + minX) / 2,
    mY = (maxY + minY) / 2,
    s = Math.min(W / (sX * 1.3), H / (sY * 1.35));
  s = Math.max(s, W / 360);
  var ox = X + W / 2 - mX * s,
    oy = Y + H / 2 + mY * s,
    px = function (dl) {
      return ox + dl * s;
    },
    py = function (la) {
      return oy - merc(la) * s;
    },
    u = Math.min(W, H);
  g.fillStyle = DS.SEA;
  g.fillRect(X, Y, W, H);
  g.strokeStyle = 'rgba(255,255,255,0.063)';
  g.lineWidth = Math.max(1, u / 900);
  g.beginPath();
  for (var lo = -180; lo < 180; lo += 30)
    for (var k = -1; k <= 1; k++) {
      var xx = px(dsW180(lo - lonC) + 360 * k);
      if (xx >= X && xx <= X + W) {
        g.moveTo(xx, Y);
        g.lineTo(xx, Y + H);
      }
    }
  for (var la = -60; la <= 80; la += 20) {
    g.moveTo(X, py(la));
    g.lineTo(X + W, py(la));
  }
  g.stroke();
  if (MAP.land) {
    g.fillStyle = DS.LAND;
    g.strokeStyle = DS.COAST;
    g.lineWidth = Math.max(1, u / 1100);
    MAP.land.forEach(function (f) {
      for (var k = -1; k <= 1; k++) {
        var off = -lonC + 360 * k,
          mn = 1e9,
          mx = -1e9;
        for (var j = 0; j < f.length; j += 2) {
          var x = px(f[j] + off);
          mn = Math.min(mn, x);
          mx = Math.max(mx, x);
        }
        if (mx < X || mn > X + W) continue;
        g.beginPath();
        for (j = 0; j < f.length; j += 2) {
          x = px(f[j] + off);
          var y = py(f[j + 1]);
          j ? g.lineTo(x, y) : g.moveTo(x, y);
        }
        g.closePath();
        g.fill();
        g.stroke();
      }
    });
  }
  var r = Math.max(3.5, u / 170),
    wl = Math.max(1.5, r * 0.45);
  qs.forEach(function (q) {
    var t = [ox + dsW180(q.lon - lonC) * s, oy - merc(q.lat) * s];
    g.beginPath();
    g.arc(t[0], t[1], r * 1.15, 0, 7);
    g.fillStyle = DS.GOLD;
    g.fill();
    g.strokeStyle = '#fff';
    g.lineWidth = wl;
    g.stroke();
    g.beginPath();
    g.arc(t[0], t[1], r * 1.15 + wl / 2, 0, 7);
    g.strokeStyle = DS.BG;
    g.lineWidth = Math.max(1.2, r * 0.35);
    g.stroke();
  });
  if (me) {
    var t = [ox, oy - merc(me[0]) * s];
    g.beginPath();
    g.arc(t[0], t[1], r * 2.6, 0, 7);
    g.fillStyle = 'rgba(77,141,255,0.4)';
    g.fill();
    g.beginPath();
    g.arc(t[0], t[1], r * 1.2, 0, 7);
    g.fillStyle = '#fff';
    g.fill();
    g.beginPath();
    g.arc(t[0], t[1], r * 1.9, 0, 7);
    g.strokeStyle = '#fff';
    g.lineWidth = r * 0.45;
    g.stroke();
  }
}
function sumRender(S, me) {
  var W = 1080,
    M = 56,
    CW = W - 2 * M,
    ac = DS.GOLD,
    cv = document.createElement('canvas');
  cv.width = W;
  cv.height = 4800;
  var g = cv.getContext('2d');
  g.fillStyle = DS.BG;
  g.fillRect(0, 0, W, 4800);
  var yk = Object.keys(S.years)
      .map(Number)
      .sort(function (a, b) {
        return a - b;
      }),
    yrs = '';
  if (yk.length) {
    var y0 = yk[0],
      y1 = yk[yk.length - 1];
    yrs = y0 == y1 ? '' + y0 : y0 + ' – ' + y1;
  }
  g.font = dsBlk(40);
  g.fillStyle = ac;
  g.textAlign = 'right';
  g.fillText(yrs, W - M, 112);
  var yw = g.measureText(yrs).width;
  g.textAlign = 'left';
  dsFit(g, (S.my || '').toUpperCase(), M, 132, CW - yw - 30, dsBlk(96), DS.TXT);
  g.font = dsF(30, 1);
  g.fillStyle = DS.MUT;
  g.fillText(S.ft8 ? 'Загальний підсумок журналу' : 'Підсумок станції за даними QRZ', M, 182);
  var d = new Date(S.asOf),
    ds = '' + d.getFullYear() + ('0' + (d.getMonth() + 1)).slice(-2) + ('0' + d.getDate()).slice(-2),
    src =
      'станом на ' +
      dsLong(ds) +
      (S.ft8 ? ' · журнал FT8UA, ' + (S.fto ? 'FT8 і FT4' : 'усі режими') : S.fromQrz ? ' · дані QRZ Logbook' : ' · журнал програми');
  dsFit(g, src, M, 224, CW, dsF(24), DS.MUT);
  var y = 224,
    nc = Object.keys(S.countries).length;
  y += 190;
  var leftW = CW * 0.56;
  dsFit(g, sumN(S.total), M, y, leftW, dsBlk(180), ac);
  g.font = dsF(30, 1);
  g.fillStyle = DS.TXT;
  g.fillText(dsPl(S.total, "зв'язок", "зв'язки", "зв'язків") + ' у журналі', M, y + 52);
  var side = [
      ['' + nc, dsPl(nc, 'країна', 'країни', 'країн')],
      [sumN(S.calls), dsPl(S.calls, 'позивний', 'позивні', 'позивних')],
      ['' + S.cont, dsPl(S.cont, 'континент', 'континенти', 'континентів')]
    ],
    sx = M + leftW + 24,
    sy = y - 128;
  side.forEach(function (r) {
    g.font = dsBlk(56);
    g.fillStyle = DS.TXT;
    g.fillText(r[0], sx, sy);
    var w = g.measureText(r[0]).width;
    dsFit(g, r[1], sx + w + 14, sy, CW + M - sx - w - 14, dsF(26), DS.MUT);
    sy += 72;
  });
  y += 52 + 34;
  var mh = 520;
  g.save();
  dsRR(g, M, y, CW, mh, 28);
  g.clip();
  sumMap(g, M, y, CW, mh, S.pts || [], me);
  g.restore();
  y += mh + 24;
  // підтверджено
  var ch = 230;
  dsCard(g, M, y, CW, ch);
  dsHead(g, 'Підтверджено', M + 28, y + 50);
  var rr = 66,
    cx = M + 28 + rr + 6,
    cy = y + 76 + (ch - 76) / 2;
  g.lineWidth = 18;
  g.strokeStyle = DS.CARD2;
  g.beginPath();
  g.arc(cx, cy, rr, 0, 7);
  g.stroke();
  var sw = S.total > 0 ? (360 * S.conf) / S.total : 0;
  if (sw > 0) {
    g.strokeStyle = ac;
    g.lineCap = 'round';
    g.beginPath();
    g.arc(cx, cy, rr, -Math.PI / 2, -Math.PI / 2 + (Math.max(2, sw) * Math.PI) / 180);
    g.stroke();
    g.lineCap = 'butt';
  }
  g.font = dsBlk(32);
  g.fillStyle = DS.TXT;
  g.textAlign = 'center';
  g.fillText(sumPct(S.conf, S.total), cx, cy + 11);
  g.textAlign = 'left';
  var tx = cx + rr + 34;
  g.font = dsBlk(42);
  g.fillText(sumN(S.conf) + ' з ' + sumN(S.total), tx, cy - 16);
  var vx = tx;
  [
    ['LoTW', sumN(S.lotw)],
    ['QRZ', sumN(S.qrz)],
    ['Паперові QSL', sumN(S.paper)]
  ].forEach(function (v) {
    g.font = dsF(24);
    g.fillStyle = DS.SUB;
    g.fillText(v[0], vx, cy + 30);
    var a = g.measureText(v[0]).width;
    g.font = dsF(26, 1);
    g.fillStyle = DS.TXT;
    g.fillText(v[1], vx, cy + 62);
    vx += Math.max(a, g.measureText(v[1]).width) + 44;
  });
  y += ch + 24;
  var modes = sumSorted(S.modes);
  if (modes.length) y = sumGrid2(g, 'Режими · ' + modes.length, modes, S.total, M, y, CW, SUM_MC, false) + 24;
  var bands = Object.keys(S.bands)
    .map(function (k) {
      return [k, S.bands[k]];
    })
    .sort(function (a, b) {
      return sumBandM(b[0]) - sumBandM(a[0]);
    });
  if (bands.length) y = sumGrid2(g, 'Діапазони · ' + bands.length, bands, S.total, M, y, CW, null, true) + 24;
  // за роками
  if (yk.length) {
    var y0 = yk[0],
      y1 = yk[yk.length - 1],
      ny = y1 - y0 + 1,
      top = 1;
    yk.forEach(function (k) {
      top = Math.max(top, S.years[k]);
    });
    ch = 76 + 300 + 70;
    dsCard(g, M, y, CW, ch);
    var act = yk.length,
      span = y0 == y1 ? '' + y0 : y0 + '–' + y1;
    dsHead(
      g,
      'За роками · ' + span + ' · ' + ny + ' ' + dsPl(ny, 'рік', 'роки', 'років') + (act < ny ? ', QSO у ' + act : ''),
      M + 28,
      y + 50
    );
    var gx = M + 28,
      gw = CW - 56,
      base = y + 76 + 300,
      slot = gw / ny,
      bw = Math.max(6, Math.min(44, slot * 0.7));
    g.strokeStyle = DS.CARD2;
    g.lineWidth = 2;
    g.beginPath();
    g.moveTo(gx, base);
    g.lineTo(gx + gw, base);
    g.stroke();
    var bestY = y0,
      bestV = -1;
    yk.forEach(function (k) {
      if (S.years[k] > bestV) {
        bestV = S.years[k];
        bestY = k;
      }
    });
    var lblE = slot >= 34 ? 1 : slot >= 17 ? 2 : 5;
    for (var i = 0; i < ny; i++) {
      var yr = y0 + i,
        v = S.years[yr],
        ccx = gx + slot * i + slot / 2;
      if (v > 0) {
        var hg = Math.max(4, (250 * v) / top);
        g.fillStyle = yr == bestY ? ac : 'rgba(255,210,74,0.6)';
        dsRR(g, ccx - bw / 2, base - hg, bw, hg, 6);
        g.fill();
        g.font = dsF(slot >= 40 ? 20 : 16, yr == bestY);
        g.fillStyle = yr == bestY ? ac : DS.SUB;
        g.textAlign = 'center';
        var vs = v >= 1000 ? Math.floor(v / 100) / 10 + 'k' : '' + v;
        if (yr == bestY || g.measureText(vs).width <= slot - 3) g.fillText(vs, ccx, base - hg - 8);
        g.textAlign = 'left';
      }
      if (i % lblE == 0 || i == ny - 1) {
        g.font = dsF(18);
        g.fillStyle = v != null ? DS.TXT : DS.MUT;
        g.textAlign = 'center';
        g.fillText(ny > 12 ? '’' + ('0' + (yr % 100)).slice(-2) : '' + yr, ccx, base + 30);
        g.textAlign = 'left';
      }
    }
    y += ch + 24;
  }
  // найчастіші країни
  var tc = sumSorted(S.countries),
    nt = Math.min(20, tc.length);
  if (nt > 0) {
    var r2 = Math.ceil(nt / 2),
      colW = (CW - 56 - 40) / 2;
    ch = 76 + r2 * 46 + 10;
    dsCard(g, M, y, CW, ch);
    dsHead(g, 'Найчастіші країни · усього ' + tc.length, M + 28, y + 50);
    for (i = 0; i < nt; i++) {
      var e = tc[i],
        qx = M + 28 + Math.floor(i / r2) * (colW + 40),
        qy = y + 100 + (i % r2) * 46,
        num = sumN(e[1]);
      g.font = dsF(27, 1);
      g.fillStyle = ac;
      g.textAlign = 'right';
      g.fillText(num, qx + colW, qy);
      var nw = g.measureText(num).width;
      g.textAlign = 'left';
      dsFit(g, e[0], qx, qy, colW - 20 - nw, dsF(27, 1), DS.TXT);
    }
    y += ch + 24;
  }
  var zl = [];
  if (S.cq > 0) zl.push('Зон CQ ' + S.cq);
  if (S.itu > 0) zl.push('зон ITU ' + S.itu);
  if (S.sq > 0) zl.push('квадратів ' + sumN(S.sq));
  if (zl.length) {
    y += 20;
    dsFit(g, zl.join(' · '), M, y, CW, dsF(27, 1), DS.SUB);
  }
  y += 40;
  var t1 = 'FT8UA',
    t2 = 'ГО «Оператори аматорських радіостанцій України»';
  g.font = dsBlk(28);
  var w1 = g.measureText(t1).width;
  g.font = dsF(22);
  var tw = Math.max(w1, g.measureText(t2).width),
    x0 = (W - (64 + 18 + tw)) / 2;
  if (UA_LOGO_I && UA_LOGO_I.complete) g.drawImage(UA_LOGO_I, x0, y, 64, 64);
  g.font = dsBlk(28);
  g.fillStyle = DS.GOLD;
  g.fillText(t1, x0 + 82, y + 28);
  g.font = dsF(22);
  g.fillStyle = DS.MUT;
  g.fillText(t2, x0 + 82, y + 58);
  y += 64 + 44;
  var H = Math.min(4800, Math.round(y)),
    out = document.createElement('canvas');
  out.width = W;
  out.height = H;
  out.getContext('2d').drawImage(cv, 0, 0);
  return out;
}
var SUM_FT = 1;
function openSum(ft, ftset) {
  SUM_FT = ft;
  if (!UA_LOGO_I) {
    UA_LOGO_I = new Image();
    UA_LOGO_I.src = UA_LOGO;
  }
  toast('Рахую весь журнал…');
  api('api/logsum?ft=' + ft + (ftset != null ? '&ftset=' + ftset : ''), function (S) {
    if (!S || !S.total) {
      toast(ft ? 'Журнал порожній' : 'Журнал порожній — спершу «Завантажити журнал з QRZ Logbook»');
      return;
    }
    var go = function () {
      api('api/day', function (D) {
        DAY_CV = sumRender(S, D && D.me);
        var my = (S.my || '').toUpperCase().replace(/\//g, '-'),
          t = new Date();
        DAY_D = null;
        DAY_NAME =
          'FT8UA_' + my + '_log_' + t.getFullYear() + ('0' + (t.getMonth() + 1)).slice(-2) + ('0' + t.getDate()).slice(-2) + '.png';
        $('dyT').textContent = S.ft8 ? 'Загальний підсумок журналу' : 'Підсумок станції за даними QRZ';
        $('dySw').style.display = S.ft8 ? 'flex' : 'none';
        $('dySw').children[0].className = S.fto ? '' : 'on';
        $('dySw').children[1].className = S.fto ? 'on' : '';
        $('dyI').src = DAY_CV.toDataURL('image/png');
        close_();
        $('dDay').classList.add('on');
      });
    };
    var n = 0,
      wt = function () {
        if ((MAP.land || n++ > 25) && UA_LOGO_I.complete) go();
        else setTimeout(wt, 150);
      };
    if (!MAP.land)
      try {
        landLoad();
      } catch (e) {}
    wt();
  });
}
