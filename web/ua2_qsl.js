/* FT8UA 2.0 · ua2_qsl.js — QSL-картка: фони, малювання, вікна, масове надсилання. Частина web/ua2.html: ядро вставляє файл на місце «#include» (порядок файлів = порядок виконання). */
/* ===== QSL-картка (порт 1.0 QslCard + QslBg + Latin) ===== */
/* java.util.Random — той самий ряд чисел, що в 1.0, щоб готові фони були ті самі */
function JRand(seed) {
  this.s = (BigInt.asUintN(64, BigInt(seed)) ^ 0x5DEECE66Dn) & ((1n << 48n) - 1n);
}
JRand.prototype.next = function (b) {
  this.s = (this.s * 0x5DEECE66Dn + 0xBn) & ((1n << 48n) - 1n);
  return Number(BigInt.asIntN(32, this.s >> BigInt(48 - b)));
};
JRand.prototype.nextInt = function (n) {
  if ((n & -n) === n) return Number((BigInt(n) * BigInt(this.next(31))) >> 31n);
  var b, v;
  do {
    b = this.next(31);
    v = b % n;
  } while (b - v + (n - 1) < 0 || b - v + (n - 1) > 2147483647);
  return v;
};
JRand.prototype.nextFloat = function () {
  return this.next(24) / 16777216;
};
JRand.prototype.nextDouble = function () {
  return (this.next(26) * 134217728 + this.next(27)) / 9007199254740992;
};
JRand.prototype.nextBoolean = function () {
  return this.next(1) !== 0;
};
function qc(c) {
  return 'rgba(' + ((c >>> 16) & 255) + ',' + ((c >>> 8) & 255) + ',' + (c & 255) + ',' + (((c >>> 24) & 255) / 255).toFixed(3) + ')';
}
function qa(c, al) {
  al = Math.max(0, Math.min(255, Math.round(255 * al)));
  return ((c & 0xFFFFFF) | (al << 24)) >>> 0;
}
function qmix(c0, c1, t) {
  var r = Math.round(((c0 >>> 16) & 255) * (1 - t) + ((c1 >>> 16) & 255) * t),
    g = Math.round(((c0 >>> 8) & 255) * (1 - t) + ((c1 >>> 8) & 255) * t),
    b = Math.round((c0 & 255) * (1 - t) + (c1 & 255) * t);
  return (0xFF000000 | (r << 16) | (g << 8) | b) >>> 0;
}
var QBG = {
  NAMES: ['Хвилі ефіру', 'Глобус', 'Водоспад', 'Нічна станція', 'Полярне сяйво', 'Осцилограф'],
  PAL: [
    [0xFF0B1E3A, 0xFF04080F, 0xFF4FC3F7, 0xFFF5A623],
    [0xFF102A2A, 0xFF030A0A, 0xFF4DD0B0, 0xFFE8F5A0],
    [0xFF22143A, 0xFF07040E, 0xFFB388FF, 0xFFFF8A65],
    [0xFF2A1A0C, 0xFF0A0603, 0xFFFFB74D, 0xFFFFE0B2],
    [0xFF0E2238, 0xFF03070C, 0xFF81D4FA, 0xFFA5D6A7],
    [0xFF161A22, 0xFF050608, 0xFF90A4AE, 0xFFFFCA28],
    [0xFF2A0C10, 0xFF0A0305, 0xFFFF6B6B, 0xFFFFD166],
    [0xFF0A2A5A, 0xFF030A18, 0xFF4D9DE0, 0xFFFFD500]
  ],
  PRE: [
    [0, 0],
    [0, 7],
    [0, 2],
    [1, 0],
    [1, 7],
    [1, 4],
    [2, 0],
    [2, 2],
    [2, 5],
    [3, 3],
    [3, 1],
    [3, 6],
    [4, 1],
    [4, 2],
    [4, 4],
    [5, 5],
    [5, 0],
    [5, 6],
    [0, 3],
    [2, 7],
    // 21.11 (автор: «варіантів треба більше»): ще 25 — решта поєднань вид × палітра (без схожих водоспадів і хвиль)
    [3, 7],
    [4, 7],
    [5, 7],
    [0, 4],
    [3, 4],
    [5, 4],
    [0, 1],
    [1, 1],
    [2, 1],
    [5, 1],
    [0, 6],
    [1, 6],
    [2, 6],
    [4, 6],
    [1, 3],
    [4, 3],
    [5, 3],
    [3, 0],
    [0, 5],
    [1, 5],
    [3, 5],
    [4, 5],
    [1, 2],
    [3, 2],
    [5, 2]
  ]
};
function qbgSeed(i) {
  return 1000000000 + QBG.PRE[i][1] * 1000 + i;
}
/* G — примітиви 1.0 QslBg.G на canvas */
function QG(x, W) {
  this.x = x;
  this.W = W;
}
QG.prototype = {
  grad: function (y0, y1, c0, c1) {
    var g = this.x.createLinearGradient(0, y0, 0, y1);
    g.addColorStop(0, qc(c0));
    g.addColorStop(1, qc(c1));
    this.x.fillStyle = g;
    this.x.fillRect(0, y0, this.W, y1 - y0);
  },
  glow: function (x, y, r, c) {
    var g = this.x.createRadialGradient(x, y, 0, x, y, r);
    g.addColorStop(0, qc(c));
    g.addColorStop(1, qc(c & 0xFFFFFF));
    this.x.fillStyle = g;
    this.x.beginPath();
    this.x.arc(x, y, r, 0, 7);
    this.x.fill();
  },
  circle: function (x, y, r, c) {
    this.x.fillStyle = qc(c);
    this.x.beginPath();
    this.x.arc(x, y, r, 0, 7);
    this.x.fill();
  },
  st: function (w, c) {
    var x = this.x;
    x.strokeStyle = qc(c);
    x.lineWidth = w;
    x.lineCap = 'round';
    x.lineJoin = 'round';
  },
  oval: function (x, y, rx, ry, w, c) {
    this.st(w, c);
    this.x.beginPath();
    this.x.ellipse(x, y, Math.max(rx, 0.01), Math.max(ry, 0.01), 0, 0, 7);
    this.x.stroke();
  },
  arc: function (x, y, r, s, sw, w, c) {
    this.st(w, c);
    this.x.beginPath();
    this.x.arc(x, y, r, (s * Math.PI) / 180, ((s + sw) * Math.PI) / 180);
    this.x.stroke();
  },
  line: function (x1, y1, x2, y2, w, c) {
    this.st(w, c);
    this.x.beginPath();
    this.x.moveTo(x1, y1);
    this.x.lineTo(x2, y2);
    this.x.stroke();
  },
  quad: function (x1, y1, cx, cy, x2, y2, w, c) {
    this.st(w, c);
    this.x.beginPath();
    this.x.moveTo(x1, y1);
    this.x.quadraticCurveTo(cx, cy, x2, y2);
    this.x.stroke();
  },
  path: function (xy) {
    this.x.beginPath();
    this.x.moveTo(xy[0], xy[1]);
    for (var i = 2; i + 1 < xy.length; i += 2) this.x.lineTo(xy[i], xy[i + 1]);
  },
  poly: function (xy, c) {
    this.path(xy);
    this.x.closePath();
    this.x.fillStyle = qc(c);
    this.x.fill();
  },
  polyline: function (xy, w, c) {
    this.st(w, c);
    this.path(xy);
    this.x.stroke();
  },
  rect: function (x, y, w, h, c) {
    this.x.fillStyle = qc(c);
    this.x.fillRect(x, y, w, h);
  }
};
function qbgPaint(g, kind, seed, W, H) {
  var r = new JRand(BigInt(seed) * 31n + BigInt(kind)),
    p = QBG.PAL[r.nextInt(QBG.PAL.length)];
  if (seed >= 1000000000) p = QBG.PAL[Math.floor((seed - 1000000000) / 1000) % QBG.PAL.length];
  var bg0 = p[0],
    bg1 = p[1],
    c1 = p[2],
    c2 = p[3],
    u = Math.min(W, H);
  g.grad(0, H, bg0, bg1);
  [qbWaves, qbGlobe, qbFall, qbNight, qbAurora, qbScope][((kind % 6) + 6) % 6](g, r, W, H, u, c1, c2, bg1);
  g.grad(H * 0.52, H, 0x00000000, 0xB0000000);
}
function qbStars(g, r, W, H, yMax, n, u) {
  for (var i = 0; i < n; i++) {
    var x = r.nextFloat() * W,
      y = r.nextFloat() * yMax,
      s = u * (0.0012 + r.nextFloat() * 0.0025);
    g.circle(x, y, s, qa(0xFFFFFFFF, 0.25 + r.nextFloat() * 0.6));
  }
}
function qbWaves(g, r, W, H, u, c1, c2) {
  qbStars(g, r, W, H, H * 0.7, 70, u);
  var ax = W * (0.62 + r.nextFloat() * 0.2),
    ay = H * (0.22 + r.nextFloat() * 0.12);
  g.glow(ax, ay, u * 0.55, qa(c1, 0.35));
  var n = 9 + r.nextInt(4);
  for (var i = 1; i <= n; i++) {
    var rad = u * 0.06 * i,
      al = 0.75 * (1 - i / (n + 1));
    g.arc(ax, ay, rad, -160, 140, u * 0.006, qa(i % 3 == 0 ? c2 : c1, al));
    g.arc(ax, ay, rad, 20, 140, u * 0.006, qa(i % 3 == 0 ? c2 : c1, al * 0.7));
  }
  var base = H * 0.98;
  g.line(ax, ay, ax, base, u * 0.008, qa(0xFFDDE6EE, 0.85));
  g.line(ax, ay + (base - ay) * 0.3, ax - u * 0.25, base, u * 0.003, qa(0xFFDDE6EE, 0.4));
  g.line(ax, ay + (base - ay) * 0.3, ax + u * 0.25, base, u * 0.003, qa(0xFFDDE6EE, 0.4));
  g.circle(ax, ay, u * 0.014, c2);
}
function qbGlobe(g, r, W, H, u, c1, c2) {
  qbStars(g, r, W, H, H, 90, u);
  var cx = W * (0.6 + r.nextFloat() * 0.15),
    cy = H * (0.42 + r.nextFloat() * 0.08),
    R = u * (0.4 + r.nextFloat() * 0.08);
  cx = Math.min(cx, W - R * 1.06);
  g.glow(cx, cy, R * 1.5, qa(c1, 0.3));
  g.circle(cx, cy, R, qa(qmix(c1, 0xFF000000, 0.75), 0.95));
  var tilt = (r.nextFloat() - 0.5) * 0.6,
    i;
  for (i = -5; i <= 5; i++) {
    var k = Math.cos(((Math.PI / 2) * i) / 6 + tilt);
    g.oval(cx, cy, Math.abs(R * k), R, u * 0.002, qa(c1, 0.45));
  }
  for (i = -5; i <= 5; i++) {
    var yy = cy + R * Math.sin(((Math.PI / 2) * i) / 6),
      hw = R * Math.cos(((Math.PI / 2) * i) / 6);
    g.line(cx - hw, yy, cx + hw, yy, u * 0.002, qa(c1, 0.45));
  }
  g.oval(cx, cy, R, R, u * 0.004, qa(c1, 0.8));
  var a0 = r.nextDouble() * Math.PI * 2,
    hx = cx + Math.cos(a0) * R * 0.3,
    hy = cy + Math.sin(a0) * R * 0.3,
    n = 5 + r.nextInt(4);
  for (i = 0; i < n; i++) {
    var an = r.nextDouble() * Math.PI * 2,
      d = 0.45 + r.nextDouble() * 0.5,
      tx = cx + Math.cos(an) * R * d,
      ty = cy + Math.sin(an) * R * d,
      mx = (hx + tx) / 2,
      my = (hy + ty) / 2 - R * 0.25;
    g.quad(hx, hy, mx, my, tx, ty, u * 0.004, qa(c2, 0.85));
    g.circle(tx, ty, u * 0.008, c2);
  }
  g.glow(hx, hy, u * 0.04, qa(c2, 0.9));
  g.circle(hx, hy, u * 0.011, 0xFFFFFFFF);
}
function qbHeat(v) {
  var st = [0xFF1A237E, 0xFF00ACC1, 0xFFFFEB3B, 0xFFFF5722];
  v = Math.max(0, Math.min(0.999, v)) * (st.length - 1);
  var i = Math.floor(v);
  return qmix(st[i], st[i + 1], v - i);
}
function qbFall(g, r, W, H, u, c1, c2) {
  var rows = 46,
    rh = H / rows,
    i;
  for (i = 0; i < rows; i++) g.rect(0, i * rh, W, rh, qa(qbHeat(0.05 + r.nextFloat() * 0.08), 0.35));
  var sig = 34 + r.nextInt(16),
    per = 7;
  for (var k = 0; k < sig; k++) {
    var x = r.nextFloat() * W * 0.97,
      w = W * (0.01 + r.nextFloat() * 0.006),
      str = 0.2 + r.nextFloat() * 0.8,
      par = r.nextInt(2),
      first = r.nextInt(6),
      cnt = 1 + r.nextInt(4);
    for (var q = 0; q < cnt; q++) {
      var prd = first + q * 2 + par,
        y0 = prd * per * rh,
        y1 = y0 + (per - 1) * rh;
      if (y0 > H) break;
      var v = str * (0.75 + r.nextFloat() * 0.25);
      g.rect(x - w * 0.6, y0, w * 2.2, y1 - y0, qa(qbHeat(v), 0.18));
      g.rect(x, y0, w, y1 - y0, qa(qbHeat(v), 0.9));
    }
  }
  g.rect(0, 0, W, H * 0.035, 0xCC000000);
  for (i = 1; i < 10; i++) g.line((W * i) / 10, H * 0.02, (W * i) / 10, H * 0.035, u * 0.002, qa(c1, 0.8));
}
function qbNight(g, r, W, H, u, c1, c2, bg1) {
  g.grad(H * 0.35, H * 0.8, 0x00000000, qa(qmix(c1, 0xFF000000, 0.6), 0.55));
  qbStars(g, r, W, H, H * 0.6, 160, u);
  var mx = W * (0.15 + r.nextFloat() * 0.25),
    my = H * (0.12 + r.nextFloat() * 0.1);
  g.glow(mx, my, u * 0.16, qa(0xFFFFF4D6, 0.45));
  g.circle(mx, my, u * 0.045, 0xFFFFF4D6);
  for (var layer = 0; layer < 2; layer++) {
    var n = 14,
      xy = new Array((n + 3) * 2),
      baseY = H * (0.66 + layer * 0.1);
    for (var i = 0; i <= n; i++) {
      xy[i * 2] = (W * i) / n;
      xy[i * 2 + 1] = baseY - Math.sin(i * 0.7 + r.nextFloat() * 0.6 + layer) * H * 0.05 - r.nextFloat() * H * 0.03;
    }
    xy[(n + 1) * 2] = W;
    xy[(n + 1) * 2 + 1] = H;
    xy[(n + 2) * 2] = 0;
    xy[(n + 2) * 2 + 1] = H;
    g.poly(xy, layer == 0 ? qmix(bg1, c1, 0.12) : qmix(bg1, 0xFF000000, 0.3));
  }
  var tx = W * (0.68 + r.nextFloat() * 0.15),
    top = H * 0.28,
    bot = H * 0.78,
    hw0 = u * 0.035,
    hw1 = u * 0.008,
    tc = qa(0xFFCFD8DC, 0.85);
  g.line(tx - hw0, bot, tx - hw1, top, u * 0.004, tc);
  g.line(tx + hw0, bot, tx + hw1, top, u * 0.004, tc);
  for (i = 0; i < 9; i++) {
    var t0 = i / 9,
      t1 = (i + 1) / 9,
      y0 = bot + (top - bot) * t0,
      y1 = bot + (top - bot) * t1,
      w0 = hw0 + (hw1 - hw0) * t0,
      w1 = hw0 + (hw1 - hw0) * t1;
    g.line(tx - w0, y0, tx + w1, y1, u * 0.002, tc);
    g.line(tx + w0, y0, tx - w1, y1, u * 0.002, tc);
  }
  g.line(tx, top, tx, top - H * 0.05, u * 0.004, tc);
  var ya = top - H * 0.05;
  g.line(tx - u * 0.12, ya, tx + u * 0.12, ya, u * 0.004, tc);
  for (i = -3; i <= 3; i++) g.line(tx + i * u * 0.038, ya - u * 0.04, tx + i * u * 0.038, ya + u * 0.04, u * 0.003, tc);
  g.circle(tx, top - H * 0.07, u * 0.006, 0xFFFF5252);
  for (i = 1; i <= 4; i++) g.arc(tx, ya, u * 0.07 * i, -150, 120, u * 0.004, qa(c2, 0.6 - i * 0.12));
}
function qbAurora(g, r, W, H, u, c1, c2, bg1) {
  qbStars(g, r, W, H, H * 0.75, 140, u);
  var cols = [0xFF69F0AE, r.nextBoolean() ? 0xFF64FFDA : c1, r.nextBoolean() ? 0xFFB388FF : 0xFF69F0AE];
  for (var b = 0; b < 3; b++) {
    var n = 40,
      base = H * (0.22 + b * 0.1 + r.nextFloat() * 0.05),
      amp = H * (0.05 + r.nextFloat() * 0.05),
      ph = r.nextFloat() * 6,
      fr = 1.5 + r.nextFloat() * 2,
      steps = 22;
    for (var s = 0; s < steps; s++) {
      var xy = new Array((n + 1) * 4);
      for (var i = 0; i <= n; i++) {
        var x = (W * i) / n,
          y = base + Math.sin((i / n) * fr * Math.PI + ph) * amp;
        xy[i * 2] = x;
        xy[i * 2 + 1] = y + s * H * 0.011;
        xy[(2 * n + 1 - i) * 2] = x;
        xy[(2 * n + 1 - i) * 2 + 1] = y + (s + 1) * H * 0.011;
      }
      var t = s / steps;
      g.poly(xy, qa(cols[b], (s == 0 ? 0.55 : 0.22) * (1 - t) * (1 - t)));
    }
  }
  var m = 10,
    xy2 = new Array((m + 3) * 2);
  for (var j = 0; j <= m; j++) {
    xy2[j * 2] = (W * j) / m;
    xy2[j * 2 + 1] = H * (0.62 + r.nextFloat() * 0.12) - (j % 2 == 0 ? H * 0.06 : 0);
  }
  xy2[(m + 1) * 2] = W;
  xy2[(m + 1) * 2 + 1] = H;
  xy2[(m + 2) * 2] = 0;
  xy2[(m + 2) * 2 + 1] = H;
  g.poly(xy2, qmix(bg1, 0xFF000000, 0.2));
}
function qbScope(g, r, W, H, u, c1, c2) {
  var i;
  for (i = 1; i < 12; i++) g.line((W * i) / 12, 0, (W * i) / 12, H, u * 0.0015, qa(c1, 0.12));
  for (i = 1; i < 8; i++) g.line(0, (H * i) / 8, W, (H * i) / 8, u * 0.0015, qa(c1, 0.12));
  var waves = 4 + r.nextInt(3),
    cols = [c1, c2, 0xFFFFFFFF];
  for (var k = 0; k < waves; k++) {
    var n = 220,
      xy = new Array((n + 1) * 2),
      base = H * (0.25 + r.nextFloat() * 0.3),
      amp = H * (0.04 + r.nextFloat() * 0.12),
      f1 = 2 + r.nextFloat() * 6,
      f2 = 8 + r.nextFloat() * 20,
      ph = r.nextFloat() * 6,
      am = r.nextBoolean();
    for (i = 0; i <= n; i++) {
      var t = i / n,
        env = am ? 0.55 + 0.45 * Math.sin(t * Math.PI * f1 + ph) : Math.sin(t * Math.PI);
      xy[i * 2] = W * t;
      xy[i * 2 + 1] = base + Math.sin(t * Math.PI * 2 * f2 + ph) * amp * env;
    }
    var c = cols[k % cols.length];
    g.polyline(xy, u * 0.009, qa(c, 0.12));
    g.polyline(xy, u * 0.003, qa(c, 0.75));
  }
}
function qbgCanvas(kind, seed, w, h) {
  var cv = document.createElement('canvas');
  cv.width = w;
  cv.height = h;
  qbgPaint(new QG(cv.getContext('2d'), w), kind, seed, w, h);
  return cv;
}
/* ---- картка: шаблон + таблиця + написи (1.0 QslCard.render / drawTexts) ---- */
var QHEAD = ['TO RADIO', 'DATE', 'UTC', 'MHZ', 'MODE', 'RST'],
  QW = [1.75, 1.85, 1.15, 1.75, 1.55, 1.7];
function qMhz(f) {
  var v = parseFloat(f);
  if (isNaN(v)) return f || '';
  if (v > 1000) v /= 1e6;
  return Math.abs(v * 1000 - Math.round(v * 1000)) > 0.01 ? v.toFixed(4) : v.toFixed(3);
}
function qRst(r) {
  r = (r || '').trim();
  if (r === '-100' || r === '-120') return '';
  var v = parseInt(r);
  return isNaN(v) ? r : v > 0 ? '+' + v : '' + v;
}
function qZones(W, H, tall) {
  var gap = Math.max(2, W * 0.004),
    rowH = Math.max(H * 0.068, W * 0.05) * (tall ? 1.3 : 1),
    T = H - 2 * rowH - gap - gap;
  return [
    [W * 0.012, T - H * 0.25, W * 0.4, T - H * 0.008],
    [W * 0.4, T - H * 0.21, W * 0.99, T - H * 0.008],
    [0, T, W, H]
  ];
}
/* стиль написів (1.0 textPaint): [шрифт, колір, тінь(розмиття, dx, dy, колір), розрядка] */
function qPaint(g, ts, size, bold, acc) {
  var f = (bold ? '700 ' : '400 ') + size + 'px sans-serif',
    c = '#FFFFFF',
    sb = Math.max(2, size * 0.12),
    sx = 0,
    sy = size * 0.05,
    sc = 'rgba(0,0,0,.8)',
    ls = 0.06;
  switch (ts) {
    case 1:
      f = '700 ' + size + 'px serif';
      c = bold ? '#F3CB6B' : '#FFF1D6';
      sb = Math.max(2, size * 0.14);
      sy = size * 0.06;
      sc = 'rgba(42,26,0,.87)';
      break;
    case 2:
      f = '700 ' + size + 'px sans-serif';
      sb = 0;
      sy = 0;
      sc = 'rgba(0,0,0,0)';
      break;
    case 4:
      f = '700 ' + size + 'px monospace';
      c = '#FFE6B0';
      ls = 0.1;
      sb = Math.max(2, size * 0.1);
      sx = size * 0.06;
      sy = size * 0.06;
      sc = 'rgba(58,34,0,.8)';
      break;
    case 5:
      f = (bold ? '700 ' : 'italic 400 ') + size + 'px serif';
      ls = bold ? 0.08 : 0.03;
      sb = Math.max(3, size * 0.2);
      sy = 0;
      sc = 'rgba(0,0,0,.67)';
      break;
    case 6:
      f = '700 ' + size + 'px sans-serif';
      c = bold ? acc : '#FFF4E0';
      sb = Math.max(4, size * 0.35);
      sy = 0;
      sc = acc;
      break;
    case 7:
      f = '300 ' + size + 'px sans-serif';
      ls = bold ? 0.2 : 0.12;
      sb = Math.max(2, size * 0.08);
      sy = size * 0.03;
      sc = 'rgba(0,0,0,.6)';
      break;
    case 8:
      f = '900 ' + size + 'px sans-serif';
      ls = 0.02;
      sb = Math.max(3, size * 0.18);
      sx = size * 0.05;
      sy = size * 0.08;
      sc = 'rgba(0,0,0,.93)';
      break;
    case 9:
      f = '400 ' + size + 'px "Courier New",monospace';
      c = '#F2F2F2';
      ls = 0.04;
      sb = Math.max(2, size * 0.1);
      sy = size * 0.04;
      sc = 'rgba(0,0,0,.8)';
      break;
  }
  return { f: f, c: c, sb: sb, sx: sx, sy: sy, sc: sc, ls: ls, size: size };
}
function qSet(g, p) {
  g.font = p.f.replace(/[\d.]+px/, p.size + 'px');
  try {
    g.letterSpacing = p.ls * p.size + 'px';
  } catch (e) {}
}
function qFit(g, p, s, maxW) {
  qSet(g, p);
  while (p.size > 6 && g.measureText(s).width > maxW) {
    p.size -= 1;
    qSet(g, p);
  }
}
var QM = null;
function qDraw(g, p, s, x, y, al, ts) {
  qSet(g, p);
  g.textAlign = al || 'left';
  if (QM) {
    var w = g.measureText(s).width,
      l = al === 'center' ? x - w / 2 : al === 'right' ? x - w : x,
      a = QM.acc[QM.side];
    var r = [l, y - p.size * 0.92 * 0.93, l + w, y + p.size * 0.6 * 0.21];
    QM.acc[QM.side] = a ? [Math.min(a[0], r[0]), Math.min(a[1], r[1]), Math.max(a[2], r[2]), Math.max(a[3], r[3])] : r;
    return;
  }
  if (ts === 2) {
    g.save();
    g.lineWidth = Math.max(2, p.size * 0.12);
    g.lineJoin = 'round';
    g.strokeStyle = '#000';
    g.strokeText(s, x, y);
    g.restore();
  }
  g.save();
  g.shadowBlur = p.sb;
  g.shadowOffsetX = p.sx;
  g.shadowOffsetY = p.sy;
  g.shadowColor = p.sc;
  g.fillStyle = p.c;
  g.fillText(s, x, y);
  g.restore();
}
function qTexts(g, W, H, I, ts, acc) {
  var z = qZones(W, H, I.tall),
    L = z[0],
    R = z[1],
    y = L[3],
    p;
  QM && (QM.side = 0);
  if (I.sign) {
    p = qPaint(g, ts, H * 0.05, true, acc);
    qFit(g, p, I.sign, L[2] - L[0]);
    qDraw(g, p, I.sign, L[0], y, 'left', ts);
    y -= p.size * 1.15;
  }
  var sm = H * 0.022;
  for (var i = I.left.length - 1; i >= 0; i--) {
    p = qPaint(g, ts, sm, false, acc);
    qFit(g, p, I.left[i], L[2] - L[0]);
    qDraw(g, p, I.left[i], L[0], y, 'left', ts);
    y -= sm * 1.3;
  }
  QM && (QM.side = 1);
  var cx = (R[0] + R[2]) / 2,
    ty = R[3],
    tw = R[2] - R[0];
  for (i = I.title.length - 1; i >= 0; i--) {
    p = qPaint(g, ts, H * 0.019, false, acc);
    p.ls = 0.15;
    qFit(g, p, I.title[i], tw);
    qDraw(g, p, I.title[i], cx, ty, 'center', ts);
    ty -= H * 0.019 * 1.35;
  }
  if (I.full) {
    p = qPaint(g, ts, H * 0.034, false, acc);
    qFit(g, p, I.full, tw);
    ty -= I.title.length ? H * 0.006 : 0;
    qDraw(g, p, I.full, cx, ty, 'center', ts);
    ty -= p.size * 1.25;
  }
  if (I.callOn && I.my) {
    p = qPaint(g, ts, H * 0.06, true, acc);
    p.ls = 0.1;
    qFit(g, p, I.my.toUpperCase(), tw);
    qDraw(g, p, I.my.toUpperCase(), cx, ty, 'center', ts);
  }
}
/* q: {call,date(yyyyMMdd),time(HHmmss),freq,mode,sent}; bg — canvas або img */
function qslRender(I, q, bg) {
  var W = bg.naturalWidth || bg.width,
    H = bg.naturalHeight || bg.height,
    s = Math.min(1, 2400 / Math.max(W, H));
  W = Math.round(W * s);
  H = Math.round(H * s);
  var cv = document.createElement('canvas');
  cv.width = W;
  cv.height = H;
  var g = cv.getContext('2d');
  g.drawImage(bg, 0, 0, W, H);
  g.textBaseline = 'alphabetic';
  var d = (q.date || '').replace(/\D/g, ''),
    t = (q.time || '').replace(/\D/g, ''),
    val = [
      (q.call || '').toUpperCase(),
      d.length >= 8 ? d.substr(6, 2) + '/' + d.substr(4, 2) + '/' + d.substr(0, 4) : '',
      t.length >= 4 ? t.substr(0, 2) + ':' + t.substr(2, 2) : '',
      qMhz(q.freq),
      (q.mode || '').toUpperCase(),
      qRst(q.sent)
    ];
  var gap = Math.max(2, W * 0.004),
    rowH = Math.max(H * 0.068, W * 0.05) * (I.tall ? 1.3 : 1),
    top = H - 2 * rowH - gap,
    st = I.tst;
  g.fillStyle = st == 1 ? 'rgba(0,0,0,.6)' : '#000';
  g.fillRect(0, top - gap, W, H - top + gap);
  var sum = QW.reduce(function (a, b) {
      return a + b;
    }, 0),
    avail = W - gap * (QW.length + 1);
  for (var row = 0; row < 2; row++) {
    var y0 = top + row * (rowH + gap),
      y1 = y0 + rowH,
      x = gap;
    for (var i = 0; i < QW.length; i++) {
      var w = (avail * QW[i]) / sum;
      g.fillStyle = st == 1 ? 'rgba(255,255,255,.2)' : '#FFF';
      g.fillRect(x, y0, w, rowH);
      var s2 = row == 0 ? QHEAD[i] : val[i],
        size = rowH * 0.42;
      g.font = size + 'px sans-serif';
      try {
        g.letterSpacing = '0px';
      } catch (e) {}
      while (size > 6 && g.measureText(s2).width > w * 0.92) {
        size -= 1;
        g.font = size + 'px sans-serif';
      }
      g.fillStyle = st == 1 ? '#FFF' : '#000';
      g.textAlign = 'center';
      g.textBaseline = 'middle';
      g.fillText(s2, x + w / 2, (y0 + y1) / 2);
      g.textBaseline = 'alphabetic';
      x += w + gap;
    }
  }
  if (I.text) {
    var acc = '#F5A623',
      ts = I.ts;
    if (ts === 3) {
      QM = { acc: [null, null], side: 0 };
      qTexts(g, W, H, I, ts, acc);
      var a = QM.acc;
      QM = null;
      var rr = H * 0.022,
        px = H * 0.022,
        py = H * 0.016,
        lim = top - gap - H * 0.012;
      g.fillStyle = 'rgba(0,0,0,.55)';
      a.forEach(function (b) {
        if (!b) return;
        var l = Math.max(W * 0.012, b[0] - px),
          r = Math.min(W * 0.988, b[2] + px),
          tt = b[1] - py,
          bb = Math.min(b[3] + py, lim);
        g.beginPath();
        g.roundRect ? g.roundRect(l, tt, r - l, bb - tt, rr) : g.rect(l, tt, r - l, bb - tt);
        g.fill();
      });
    }
    qTexts(g, W, H, I, ts, acc);
  }
  return cv;
}
/* ---- QSL: вікна (1.0 QslCard.show / pickTemplate / QslBg.chooser / preview) ---- */
var QI = null,
  QCV = null,
  QQ = null,
  QBGI = null,
  QNAME = '';
function qslInfo(cb) {
  api('api/qsl', function (I) {
    QI = I;
    if (I.kind === 'img')
      api('api/qsltpl', function (r) {
        var im = new Image();
        im.onload = function () {
          QBGI = im;
          cb(I);
        };
        im.onerror = function () {
          QBGI = null;
          cb(I);
        };
        im.src = r.d;
      });
    else if (I.kind === 'gen') {
      var p = I.gen.split(':');
      QBGI = qbgCanvas(+p[0], +p[1], 1800, 1200);
      cb(I);
    } else {
      QBGI = null;
      cb(I);
    }
  });
}
/* q: рядок журналу {call,date,time,freq,mode,sent,band} */
function openQsl(q, preview) {
  qslInfo(function (I) {
    if (!QBGI) {
      qslNoTpl(q, preview);
      return;
    }
    QQ = q;
    QCV = qslRender(I, q, QBGI);
    QNAME = 'QSL_' + (q.call || '').replace(/\//g, '-') + '_' + (q.date || '') + '_' + (q.time || '') + '.jpg';
    $('qsT').textContent = preview ? 'Попередній перегляд' : 'QSL для ' + q.call;
    $('qsI').src = QCV.toDataURL('image/jpeg', 0.9);
    $('qsBtns').style.display = preview ? 'none' : 'flex';
    var m = $('qsM'),
      n = $('qsN');
    m.style.display = 'none';
    n.textContent = '';
    if (!preview && I.qrzMail && !q.test) {
      m.style.display = 'block';
      m.disabled = true;
      m.className = 'qsm';
      m.innerHTML = ic('mail') + ' ' + h(T('шукаю…'));
      api('api/qslmail?call=' + encodeURIComponent(q.call) + '&date=' + encodeURIComponent(q.date) + '&time=' + encodeURIComponent(q.time), function (r) {
        var ok = r && r.mail;
        m.disabled = !ok;
        m.className = 'qsm' + (ok ? ' on' : '');
        if (ok && r.at) qslSentBtn(r.at, r.mail);
        else m.innerHTML = ic('mail') + ' ' + h(ok ? 'E-mail: ' + r.mail : T('E-mail недоступний'));
        n.textContent = ok ? (r.at ? 'Повторно — лише після підтвердження' : '') : (r && r.err) || '';
      });
    }
    close_();
    $('dQsl').classList.add('on');
  });
}
function qslNoTpl(q, preview) {
  var again = function () {
    openQsl(q, preview);
  };
  $('qnPick').onclick = function () {
    close_();
    qslPick(again);
  };
  $('qnBg').onclick = function () {
    qslBgChooser(again);
  };
  close_();
  $('dQnt').classList.add('on');
}
var QAFTER = null;
function qslPick(after) {
  QAFTER = after || null;
  $('qslF').click();
}
function qslFile(inp) {
  var f = inp.files[0];
  if (!f) return;
  var fr = new FileReader();
  fr.onload = function () {
    var im = new Image();
    im.onload = function () {
      var s = Math.min(1, 2400 / Math.max(im.width, im.height)),
        c = document.createElement('canvas');
      c.width = Math.round(im.width * s);
      c.height = Math.round(im.height * s);
      c.getContext('2d').drawImage(im, 0, 0, c.width, c.height);
      var d = c.toDataURL('image/jpeg', 0.92),
        x = new XMLHttpRequest();
      x.open('POST', 'api/qsltpl');
      x.onload = function () {
        try {
          var r = JSON.parse(x.responseText);
          toast(r.msg);
        } catch (e) {}
        inp.value = '';
        loadOpts();
        if (QAFTER) {
          var a = QAFTER;
          QAFTER = null;
          a();
        }
      };
      x.send(d);
    };
    im.onerror = function () {
      toast('Не вдалося відкрити зображення');
    };
    im.src = fr.result;
  };
  fr.readAsDataURL(f);
}
function qslBgChooser(after) {
  var h2 = '';
  for (var i = 0; i < QBG.PRE.length; i++) h2 += '<canvas class="qbg" data-i="' + i + '" width="300" height="200"></canvas>';
  $('qbG').innerHTML = h2;
  [].forEach.call($('qbG').querySelectorAll('canvas'), function (c) {
    var i = +c.dataset.i,
      k = QBG.PRE[i][0],
      g = new QG(c.getContext('2d'), 1800);
    c.getContext('2d').scale(300 / 1800, 200 / 1200);
    qbgPaint(g, k, qbgSeed(i), 1800, 1200);
    c.onclick = function () {
      api('api/qslbg?k=' + k + '&s=' + qbgSeed(i), function (r) {
        if (r && r.msg) toast(r.msg);
        close_();
        loadOpts();
        if (after) after();
      });
    };
  });
  close_();
  $('dQbg').classList.add('on');
}
function qslOut(share) {
  if (!QCV) return;
  QCV.toBlob(
    function (b) {
      if (S.web) {
        saveBlob(b, QNAME);
        return;
      }
      var x = new XMLHttpRequest();
      x.open('POST', 'api/img?name=' + encodeURIComponent(QNAME) + (share ? '&share=1' : ''));
      x.onload = function () {
        try {
          var r = JSON.parse(x.responseText);
          if (r.msg) toast(r.msg);
        } catch (e) {}
      };
      x.send(b);
    },
    'image/jpeg',
    0.92
  );
}
/* Картку QQ — листом: POST картки в ядро → пошта (Android — Gmail, ПК — поштова програма). Відповідь будь-яка — людина бачить тост;
   успіх — мітка «QSL ✉» у журналі одразу і «Вже надіслано …» на кнопці (14.11: раніше Android повертав "" і екран мовчав). */
function qslQuery(q) {
  return (
    'api/qslmail?call=' + encodeURIComponent(q.call) + '&date=' + encodeURIComponent(q.date) + '&time=' + encodeURIComponent(q.time) +
    '&freq=' + encodeURIComponent(q.freq || '') + '&band=' + encodeURIComponent(q.band || '') + '&mode=' + encodeURIComponent(q.mode || '') +
    '&rst=' + encodeURIComponent(q.sent || '') + '&name=' + encodeURIComponent(QNAME)
  );
}
function qslPost(q, cv, done) {
  var fail = function (why) {
    toast('QSL поштою для ' + q.call + ': ' + why);
    done(false, null);
  };
  cv.toBlob(
    function (b) {
      if (!b) return fail('не вдалося підготувати картку');
      var x = new XMLHttpRequest();
      x.open('POST', qslQuery(q));
      x.timeout = 60000;
      x.onerror = function () {
        fail('немає зв’язку з програмою — картку не надіслано');
      };
      x.ontimeout = function () {
        fail('програма не відповіла — перевірте журнал перед повтором');
      };
      x.onload = function () {
        var r = null;
        try {
          r = JSON.parse(x.responseText);
        } catch (e) {
          r = null;
        }
        if (!r) return fail('помилка ' + x.status + ' — картку не надіслано');
        toast(r.msg || (r.ok ? 'QSL поштою для ' + q.call + ': лист відкрито' : 'QSL поштою для ' + q.call + ': не надіслано'));
        if (r.ok) qslMarked(q, r.at);
        done(!!r.ok, r);
      };
      x.send(b);
    },
    'image/jpeg',
    0.92
  );
}
/* Позначка одразу: рядок журналу (без очікування перезавантаження) і повний журнал з ядра */
function qslMarked(q, at) {
  (LOG || []).forEach(function (x) {
    if (x.call === q.call && x.date === q.date && x.time === q.time) x.mailed = true;
  });
  if (typeof logLoad === 'function' && $('logB')) logLoad();
  if (QQ === q && $('dQsl').classList.contains('on')) {
    qslSentBtn(at || '', null);
    $('qsN').textContent = 'Повторно — лише після підтвердження';
  }
}
function qslSentBtn(at, mail) {
  var m = $('qsM');
  m.className = 'qsm on sent';
  m.innerHTML = ic('mail') + ' ' + h('Вже надіслано ' + at) + (mail ? '<small> · ' + h(mail) + '</small>' : '');
}
function qslMail() {
  if (!QCV || !QQ) return;
  var q = QQ,
    cv = QCV,
    m = $('qsM'),
    send = function () {
      m.disabled = true;
      qslPost(q, cv, function () {
        m.disabled = false;
      });
    };
  api('api/qslmail?call=' + encodeURIComponent(q.call) + '&sent=1&date=' + encodeURIComponent(q.date) + '&time=' + encodeURIComponent(q.time), function (r) {
    if (r && r.when) {
      holdConfirm(
        'QSL уже надіслано',
        'Картку для ' + q.call + ' вже надсилали на e-mail ' + r.when + '. Надіслати ще раз?',
        'Надіслати ще раз',
        send
      );
    } else send();
  });
}
function qslPreview() {
  openQsl(
    {
      call: 'UR5ABC',
      date: new Date().toISOString().slice(0, 10).replace(/-/g, ''),
      time: '123000',
      freq: '14.074',
      mode: 'FT8',
      sent: '-07',
      band: '20m',
      test: 1
    },
    true
  );
}
function logQsl(id) {
  var q = (LOG || []).filter(function (x) {
    return x.id == id;
  })[0];
  if (!q) return;
  openQsl({ call: q.call, date: q.date, time: q.time, freq: q.freq, mode: q.mode, sent: q.sent, band: q.band, test: q.cm === 'ТЕСТ' });
}
/* ---- масове надсилання QSL (1.0 QslBatch): нічого само — лише відмічені; перед початком утримати; кожен лист надсилаєте ви ---- */
var QB = null,
  QBQ = [],
  QBP = 0,
  QBT = null,
  QBN = 0,
  QBNO = [],
  QBW = false;
function qslBatch() {
  api('api/qslbatch', function (r) {
    if (!r) return;
    if (r.why) {
      $('hdT').textContent = 'Масове надсилання QSL';
      toast(r.why);
      return;
    }
    if (!r.list.length) {
      toast('Журнал порожній');
      return;
    }
    QB = r;
    $('qbL').innerHTML = r.list
      .map(function (it, i) {
        var d = it.date.substr(6, 2) + '.' + it.date.substr(4, 2),
          t = it.time.substr(0, 2) + ':' + it.time.substr(2, 2);
        return (
          '<label><input type="checkbox" data-i="' +
          i +
          '"' +
          (it.noMail ? ' disabled' : '') +
          ' onchange="qbCnt()"><span>' +
          h(it.call) +
          ' <small>' +
          d +
          ' ' +
          t +
          ' · ' +
          h(it.band) +
          ' ' +
          h(it.mode) +
          (it.noMail ? ' · ✗ немає e-mail' : '') +
          (it.mailed ? ' · <b class="eqm">✓ QSL поштою вже надіслано' + (it.at ? ' ' + h(it.at) : '') + '</b>' : '') +
          '</small></span></label>'
        );
      })
      .join('');
    qbCnt();
    close_();
    $('dQb').classList.add('on');
  });
}
function qbBoxes() {
  return [].slice.call($('qbL').querySelectorAll('input'));
}
function qbCnt() {
  var n = qbBoxes().filter(function (b) {
    return b.checked;
  }).length;
  $('qbGo').textContent = 'Далі' + (n ? ' (' + n + ')' : '');
  $('qbGo').disabled = !n;
  $('qbGo').style.opacity = n ? 1 : 0.4;
}
function qbToday() {
  qbBoxes().forEach(function (b) {
    var it = QB.list[+b.dataset.i];
    b.checked = !b.disabled && it.date === QB.today && !it.mailed;
  });
  qbCnt();
}
function qbNone() {
  qbBoxes().forEach(function (b) {
    b.checked = false;
  });
  qbCnt();
}
function qbNext() {
  var items = qbBoxes()
    .filter(function (b) {
      return b.checked;
    })
    .map(function (b) {
      return QB.list[+b.dataset.i];
    });
  if (!items.length) return;
  var again = items.filter(function (x) {
    return x.mailed;
  }).length;
  holdConfirm(
    'Надіслати QSL?',
    'Карток: ' +
      items.length +
      (again ? ', з них повторно: ' + again : '') +
      '\n\n' +
      items
        .map(function (x) {
          return x.call + (x.mailed ? ' (повторно)' : '');
        })
        .join(', ') +
      '\n\nКожен лист відкриється в пошті — надсилаєте ви. Повернулись у програму — за 10 с відкриється наступний (можна зупинити). Станції без e-mail на QRZ буде пропущено.',
    'Почати',
    function () {
      qbStart(items);
    }
  );
}
function qbStart(items) {
  QBQ = items;
  QBP = 0;
  QBN = 0;
  QBNO = [];
  close_();
  qslInfo(function () {
    qbGo();
  });
}
function qbGo() {
  clearInterval(QBT);
  $('dQc').classList.remove('on');
  if (QBP >= QBQ.length) {
    qbFinish();
    return;
  }
  var it = QBQ[QBP];
  api('api/qslmail?call=' + encodeURIComponent(it.call), function (r) {
    if (!r || !r.mail) {
      QBNO.push(it.call);
      QBP++;
      qbGo();
      return;
    }
    var q = { call: it.call, date: it.date, time: it.time, freq: it.freq, mode: it.mode, sent: it.sent, band: it.band };
    QQ = q;
    QCV = qslRender(QI, q, QBGI);
    QNAME = 'QSL_' + it.call.replace(/\//g, '-') + '_' + it.date + '_' + it.time + '.jpg';
    qslPost(q, QCV, function (ok) {
      if (ok) QBN++;
      QBP++;
      if (!ok) {
        qbGo();
        return;
      }
      QBW = document.hidden;
      setTimeout(function () {
        if (!document.hidden && !QBW) qbCount();
      }, 1500);
    });
  });
}
document.addEventListener('visibilitychange', function () {
  if (QBW && !document.hidden) {
    QBW = false;
    qbCount();
  } else if (document.hidden && QBQ.length && QBP < QBQ.length) QBW = true;
});
function qbCount() {
  if (QBP >= QBQ.length) {
    qbFinish();
    return;
  }
  var left = 10;
  var up = function () {
    $('qcT').textContent = 'Наступна картка: ' + QBQ[QBP].call + ' (' + (QBP + 1) + ' з ' + QBQ.length + ')\nчерез ' + left + ' с';
  };
  up();
  $('dQc').classList.add('on');
  clearInterval(QBT);
  QBT = setInterval(function () {
    left--;
    if (left <= 0) {
      qbGo();
    } else up();
  }, 1000);
}
function qbStop() {
  clearInterval(QBT);
  $('dQc').classList.remove('on');
  var was = QBN;
  QBQ = [];
  qbFinish(true, was);
}
function qbSkip() {
  clearInterval(QBT);
  QBP++;
  qbGo();
}
function qbNow() {
  qbGo();
}
function qbFinish(stopped) {
  clearInterval(QBT);
  $('dQc').classList.remove('on');
  var msg = 'Відкрито листів: ' + QBN + (QBNO.length ? '\n\nБез e-mail на QRZ (пропущено): ' + QBNO.join(', ') : '');
  if (stopped && !QBN) msg = 'Надсилання зупинено';
  QBQ = [];
  $('hdT').textContent = 'Масове надсилання QSL';
  $('hdB').textContent = msg;
  var g = $('hdGo');
  g.textContent = 'Готово';
  g.onmousedown = g.ontouchstart = g.onmouseup = g.onmouseleave = g.ontouchend = g.ontouchcancel = null;
  g.onclick = function () {
    close_();
  };
  close_();
  $('dHold').classList.add('on');
  logLoad();
}
