// Onam, loaded after stage.js while the event runs (tmEvents). Flowers and petals lie along the top
// of the download button. Swept or thrown, they flutter down into a pookalam under it, which grows
// ring by ring from the middle; full, it turns once while a snake boat rows along the edge.
tmStage(function (s) {
  var TAU = Math.PI * 2, FINISH = 6;
  // white thumba, yellow and orange marigold, magenta, violet, green leaf, red
  var FILL = ['#fbfaf0', '#ffc81c', '#ff7a12', '#de1f78', '#8445d6', '#2f9e48', '#d92b30'];
  var EDGE = ['#6f7a5c', '#b77d00', '#b64a00', '#8e0c48', '#4c2390', '#15602a', '#8c1218'];
  var DISC = 'disc', S = 'star', L = 'lobe';
  // Each ring: outer radius, colour, outline, points round.
  var PATTERNS = [
    [[0.16, 0, DISC], [0.36, 1, S, 8], [0.56, 2, DISC], [0.7, 5, L, 16], [0.86, 3, S, 16], [1, 0, L, 32]],
    [[0.18, 2, DISC], [0.34, 0, L, 8], [0.58, 4, S, 6], [0.72, 1, DISC], [0.86, 6, L, 12], [1, 5, L, 24]],
    [[0.15, 6, DISC], [0.32, 1, L, 6], [0.48, 0, DISC], [0.72, 3, S, 12], [0.86, 2, L, 24], [1, 4, DISC]],
    [[0.2, 4, L, 8], [0.36, 0, DISC], [0.54, 2, S, 8], [0.74, 1, S, 8], [0.86, 5, DISC], [1, 6, L, 32]],
    [[0.14, 1, DISC], [0.4, 3, L, 5], [0.52, 0, L, 10], [0.7, 5, S, 10], [0.86, 2, DISC], [1, 1, L, 30]],
    [[0.18, 0, L, 6], [0.4, 6, S, 4], [0.56, 1, L, 8], [0.7, 4, DISC], [0.86, 0, S, 24], [1, 2, L, 24]]
  ];
  var visit;
  try {
    visit = (+localStorage.getItem('tm-onam') || 0) % PATTERNS.length;
    localStorage.setItem('tm-onam', visit + 1);
  } catch (e) {
    visit = Math.floor(Math.random() * PATTERNS.length);
  }
  var rings = PATTERNS[visit];

  var items = [], settle = [], held = [], mat = document.createElement('canvas'), mg = mat.getContext('2d');
  var slots = [], shown = 0, want = 0, landed = 0, finish = -1;
  var cx = 0, cy = 0, rx = 0, ry = 0, hand = { x: 0, y: 0, vx: 0, vy: 0, t: 0 }, sprites = {};

  function rand(a, b) { return a + Math.random() * (b - a); }
  function ease(t) { return t < 0.5 ? 2 * t * t : 1 - 2 * (1 - t) * (1 - t); }

  function petal(g, len, wide, c) {
    g.beginPath();
    g.moveTo(-len / 2, 0);
    g.bezierCurveTo(-len / 4, -wide * 0.55, len / 2, -wide * 0.8, len / 2, 0);
    g.bezierCurveTo(len / 2, wide * 0.8, -len / 4, wide * 0.55, -len / 2, 0);
    g.fillStyle = FILL[c];
    g.strokeStyle = EDGE[c];
    g.lineWidth = 0.8;
    g.fill();
    g.stroke();
  }
  function ruffle(g, x, y, r, n, deep, fill, edge) {
    g.beginPath();
    for (var k = 0; k <= n * 6; k++) {
      var a = k / (n * 6) * TAU, q = r * (1 - deep + deep * Math.abs(Math.sin(a * n / 2)));
      g.lineTo(x + Math.cos(a) * q, y + Math.sin(a) * q);
    }
    g.fillStyle = fill;
    g.strokeStyle = edge;
    g.lineWidth = 0.8;
    g.fill();
    g.stroke();
  }
  // A flower head, drawn once: marigold, thumba sprig or a five-petal bloom.
  function flower(kind, c) {
    var key = kind + c, cv = sprites[key];
    if (cv) return cv;
    cv = sprites[key] = document.createElement('canvas');
    cv.width = cv.height = 72;
    var g = cv.getContext('2d'), i;
    g.scale(3, 3);
    g.translate(12, 12);
    if (kind === 'marigold') {
      ruffle(g, 0, 0, 10.5, 13, 0.16, FILL[c], EDGE[c]);
      ruffle(g, 0, -0.6, 7.6, 10, 0.2, c === 1 ? '#ffd84a' : '#ff9420', EDGE[c]);
      ruffle(g, 0, -1.2, 4.8, 7, 0.26, FILL[c], EDGE[c]);
      ruffle(g, 0, -1.6, 2.2, 5, 0.3, c === 1 ? '#ffe788' : '#ffb445', EDGE[c]);
    } else if (kind === 'thumba') {
      g.save(); g.translate(-1, 5); g.rotate(0.5); petal(g, 13, 6, 5); g.restore();
      [[-4.5, 0, 4.6], [4, 1.5, 4.4], [0, -5, 4.8]].forEach(function (f) {
        ruffle(g, f[0], f[1], f[2], 4, 0.55, FILL[0], EDGE[0]);
        ruffle(g, f[0], f[1], 1.2, 4, 0.1, '#e4ecb0', EDGE[0]);
      });
    } else {
      for (i = 0; i < 6; i++) {
        g.save();
        g.rotate(i / 6 * TAU);
        g.translate(5.2, 0);
        g.rotate(Math.PI);
        petal(g, 10, 8, c);
        g.restore();
      }
      ruffle(g, 0, 0, 2.8, 6, 0.2, '#ffd32a', '#a86d00');
    }
    return cv;
  }

  // Loose things lie in clumps with clear edge between them, so a tap there is still the button.
  function layout() {
    var n = Math.max(4, Math.round(s.W / 74)), i;
    var heads = [['marigold', 2], ['bloom', 3], ['thumba', 0], ['marigold', 1], ['bloom', 4], ['thumba', 0]];
    items = [];
    for (i = 0; i < n; i++) {
      var x = 24 + (s.W - 48) * i / (n - 1), h = heads[i % heads.length];
      var petals = [[2, 1, 6], [5, 3, 1], [1, 4, 2], [3, 2, 5], [0, 4, 3], [5, 1, 2]][i % 6];
      add(i, x - 11, -2.5, petals[0], -0.35);
      add(i, x + 12, -3, petals[1], 0.4);
      add(i, x, -8.5, h[1], rand(-0.3, 0.3), h[0]);
      add(i, x + rand(-6, 6), -2, petals[2], rand(-0.2, 0.2));
    }
  }
  function add(clump, x, dy, c, ang, kind) {
    var y = s.surface(x) + dy;
    items.push({ clump: clump, hx: x, hy: y, ha: ang, x: x, y: y, a: ang, c: c, kind: kind, state: 'rest', t: 0, vx: 0, vy: 0, spin: 0, flip: 0, k: 1 });
  }

  // Room under the button: the pookalam lies there as a flat ellipse, clear of whatever comes next.
  function room() {
    var q = s.link.getBoundingClientRect(), gap = 70;
    Array.prototype.forEach.call(document.querySelectorAll('.hd-panel, .runs-chip'), function (e) {
      var o = e.getBoundingClientRect();
      if (o.width && o.top >= q.bottom && o.left < q.right && o.right > q.left) gap = Math.min(gap, o.top - q.bottom);
    });
    ry = Math.max(13, Math.min(27, (Math.min(gap, 60) - 5) / 2));
    rx = Math.min(ry * 4.3, s.W / 2 - 8);
    cx = s.W / 2;
    cy = s.H + Math.max(ry + 2, Math.min(gap / 2, 58 - ry));
  }

  function outline(ring, a) {
    var r = ring[0], n = ring[3];
    if (ring[2] === S) return r * (0.84 + 0.3 * Math.abs(((a * n / TAU) % 1) - 0.5));
    if (ring[2] === L) return r * (0.9 + 0.1 * Math.abs(Math.sin(a * n / 2)));
    return r;
  }
  // Every petal of the finished pookalam, in the order it is laid: ring by ring, round each ring.
  function plan() {
    var step = 6, i, j, k;
    slots = [];
    for (i = 0; i < rings.length; i++) {
      var ring = rings[i], inner = i ? rings[i - 1] : null, sym = ring[3] || (inner && inner[3]) || 8;
      var n = Math.max(1, Math.round(TAU * ring[0] * rx / step / sym)) * sym;
      var batch = [];
      for (j = 0; j < n; j++) {
        var a = j / n * TAU, from = inner ? outline(inner, a) * rx : 0, to = outline(ring, a) * rx;
        var rows = Math.max(1, Math.round((to - from) / step));
        for (k = 0; k < rows; k++) {
          var r = from + (to - from) * (k + 0.5) / rows;
          if (!inner && r * n < 3 * step * sym && j % 2) continue;
          batch.push({ x: Math.cos(a) * r, y: Math.sin(a) * r, a: a + rand(-0.4, 0.4), c: ring[1], order: j + rand(0, 3) });
        }
      }
      batch.sort(function (p, q) { return p.order - q.order; });
      slots = slots.concat(batch);
    }
  }
  function clearMat() {
    var d = 2 * (rx + 8);
    mat.width = mat.height = Math.ceil(d * 2);
    mg.setTransform(2, 0, 0, 2, d, d);
    shown = 0;
  }
  function lay(slot) {
    mg.save();
    mg.translate(slot.x, slot.y);
    mg.rotate(slot.a);
    petal(mg, 9.5, 8, slot.c);
    mg.restore();
  }

  function toss(p, vx, vy) {
    p.state = 'air';
    p.t = rand(0, 0.25);
    p.vx = vx + rand(-50, 50);
    p.vy = vy + rand(-50, 30);
    p.spin = rand(-5, 5);
  }
  function aim(p) {
    if (!rx) return;
    p.state = 'fly';
    p.t = 0;
    var a = rand(0, TAU), r = Math.sqrt(Math.random()) * 0.8;
    p.from = { x: p.x, y: p.y };
    p.to = { x: cx + Math.cos(a) * r * rx, y: cy + Math.sin(a) * r * ry };
    p.dur = Math.max(0.8, Math.min(1.6, Math.hypot(p.to.x - p.x, p.to.y - p.y) / 130)) + rand(0, 0.25);
    p.phase = rand(0, TAU);
  }
  function land(p) {
    p.state = 'gone';
    landed++;
    want = Math.round(slots.length * landed / items.length);
    for (var i = 0; i < 3; i++) settle.push({ x: p.x + rand(-9, 9), y: p.y + rand(-3, 3), c: p.c, a: rand(0, TAU), t: 0 });
  }

  function step(p, dt) {
    if (p.state === 'air') {
      // A petal falls slowly and rocks as it goes.
      p.t += dt;
      p.vx *= Math.exp(-2.2 * dt);
      p.vy += 420 * dt;
      p.vy = Math.min(p.vy, 46);
      p.x += (p.vx + Math.sin(p.t * 8 + p.hx) * 36) * dt;
      p.y += p.vy * dt;
      p.a += p.spin * dt;
      p.flip += dt * 9;
      p.x = Math.max(-s.left + 8, Math.min(s.w - s.left - 8, p.x));
      if (p.t > 0.75) aim(p);
    } else if (p.state === 'fly') {
      p.t = Math.min(1, p.t + dt / p.dur);
      var e = ease(p.t), loose = Math.sin(p.t * Math.PI);
      p.x = p.from.x + (p.to.x - p.from.x) * e + Math.sin(p.t * 9 + p.phase) * 18 * loose;
      p.y = p.from.y + (p.to.y - p.from.y) * e - 14 * loose + Math.sin(p.t * 17 + p.phase) * 3 * loose;
      p.a += p.spin * dt;
      p.flip += dt * 8 * (1 - p.t * 0.5);
      p.k = 1 - 0.45 * e;
      if (p.t >= 1) land(p);
    } else if (p.state === 'return') {
      p.t += dt;
      var u = Math.max(0, Math.min(1, p.t));
      p.y = p.hy - 70 * (1 - ease(u));
      p.x = p.hx + Math.sin(u * 9) * 7 * (1 - u);
      p.a = p.ha + Math.sin(u * 7) * (1 - u);
      p.flip = (1 - u) * 6;
      p.k = Math.min(1, u * 4);
      if (u >= 1) { p.state = 'rest'; p.x = p.hx; p.flip = 0; }
    }
  }

  function draw(g, p, ox, oy) {
    if (p.state === 'gone' || (p.state === 'return' && p.t <= 0)) return;
    g.save();
    g.translate(p.x + ox, p.y + oy);
    g.rotate(p.a);
    var turn = p.flip ? Math.cos(p.flip) : 1;
    g.scale(p.k, p.k * (Math.abs(turn) < 0.18 ? 0.18 : turn));
    if (p.kind) g.drawImage(flower(p.kind, p.c), -12, -12, 24, 24);
    else petal(g, p.c === 5 ? 15 : 13, p.c === 5 ? 7.5 : 9, p.c);
    g.restore();
  }

  function pookalam(g, alpha, angle) {
    var d = mat.width / 2;
    g.save();
    g.globalAlpha = alpha;
    g.translate(cx, cy);
    g.scale(1, ry / rx);
    // The swept ground and its ring say how far it has to grow; white petals show on it in light.
    g.beginPath();
    g.arc(0, 0, rx + 3, 0, TAU);
    g.fillStyle = 'rgba(122,92,58,0.34)';
    g.fill();
    g.strokeStyle = 'rgba(214,150,30,0.6)';
    g.lineWidth = 3;
    g.stroke();
    g.rotate(angle);
    g.drawImage(mat, -d / 2, -d / 2, d, d);
    g.restore();
  }

  function umbrella(g, x, y) {
    g.strokeStyle = '#f0b43c';
    g.lineWidth = 1.2;
    g.beginPath(); g.moveTo(x, -4); g.lineTo(x, y); g.stroke();
    g.beginPath(); g.arc(x, y + 1, 8, Math.PI, 0); g.closePath();
    g.fillStyle = FILL[6]; g.fill(); g.stroke();
    g.fillStyle = '#f0b43c';
    for (var i = -8; i <= 8; i += 4) { g.beginPath(); g.arc(x + i, y + 3, 1.2, 0, TAU); g.fill(); }
  }
  // The vallam, stern (high and curled) on the left, rowing to the right.
  function boat(g, t) {
    var len = Math.max(160, Math.min(250, s.W * 0.55)), u = (t - 0.2) / 5.3;
    if (u <= 0 || u >= 1) return;
    var x = -8 + (s.W - len + 16) * u, ph = t * TAU * 1.3, n = Math.floor((len - 66) / 17), i;
    g.save();
    g.globalAlpha = Math.min(1, u * 9, (1 - u) * 9);
    g.translate(x, 3 + Math.sin(ph) * 0.7);
    g.lineJoin = g.lineCap = 'round';
    umbrella(g, 24, -23);
    for (i = 0; i < n; i++) {
      var sx = 42 + i * 17, lean = Math.sin(ph) * 2.4;
      g.strokeStyle = '#f0b43c';
      g.lineWidth = 6.4;
      g.beginPath(); g.moveTo(sx, -4); g.lineTo(sx + lean, -11); g.stroke();
      g.strokeStyle = '#7a3c1a';
      g.lineWidth = 4.6;
      g.stroke();
      g.beginPath(); g.arc(sx + lean * 1.5, -16, 3.2, 0, TAU);
      g.fillStyle = '#7a3c1a'; g.fill();
      g.strokeStyle = '#f0b43c'; g.lineWidth = 0.9; g.stroke();
      g.strokeStyle = '#fbfaf0'; g.lineWidth = 1.4;
      g.beginPath(); g.moveTo(sx + lean * 1.5 - 3, -17.5); g.lineTo(sx + lean * 1.5 + 3, -17.5); g.stroke();
    }
    g.beginPath();
    g.moveTo(-2, -31);
    g.bezierCurveTo(10, -30, 10, -7, 30, -5);
    g.lineTo(len - 24, -5);
    g.quadraticCurveTo(len - 8, -5, len + 4, -11);
    g.quadraticCurveTo(len - 10, 4, len - 34, 4);
    g.lineTo(28, 4);
    g.bezierCurveTo(8, 3, 2, -14, -2, -31);
    g.fillStyle = '#7a3c1a';
    g.strokeStyle = '#f0b43c';
    g.lineWidth = 1.2;
    g.fill();
    g.stroke();
    g.beginPath(); g.moveTo(20, -1); g.lineTo(len - 22, -1); g.stroke();
    g.fillStyle = '#f0b43c';
    g.beginPath(); g.arc(-2, -31, 2.6, 0, TAU); g.fill();
    for (i = 0; i < n; i++) {
      var hx = 42 + i * 17 + Math.sin(ph) * 2, bx = hx - 2 + Math.cos(ph) * 7, by = 7 + Math.sin(ph) * 4;
      g.strokeStyle = '#7a3c1a'; g.lineWidth = 2.8;
      g.beginPath(); g.moveTo(hx + 2, -10); g.lineTo(bx, by); g.stroke();
      g.strokeStyle = '#f0b43c'; g.lineWidth = 1.2; g.stroke();
      g.beginPath(); g.ellipse(bx, by, 1.8, 3.6, 0.3, 0, TAU);
      g.fillStyle = '#f0b43c'; g.fill();
      if (Math.sin(ph) > 0.2) {
        g.strokeStyle = 'rgba(70,160,215,0.9)'; g.lineWidth = 1.3;
        g.beginPath(); g.arc(bx - 4, by + 1, 3 + Math.sin(ph) * 2, Math.PI * 1.05, Math.PI * 1.9); g.stroke();
      }
    }
    g.restore();
  }

  function near(p) {
    var reach = p.touch ? 9 : 4, best = null, d = 1e9;
    items.forEach(function (o) {
      if (o.state !== 'rest' && !(o.state === 'air' && o.y < s.surface(o.x))) return;
      var q = Math.hypot(p.x - o.x, p.y - o.y) - (o.kind ? 10 : 6);
      if (q < reach && q < d) { best = o; d = q; }
    });
    // Lower than this are the button's words.
    return best && p.y < s.surface(p.x) + (p.touch ? 8 : 6) ? best : null;
  }

  return {
    resize: function () {
      held = [];
      settle = [];
      landed = want = 0;
      finish = -1;
      rx = 0;
      layout();
    },
    down: function (p) {
      if (finish >= 0) return false;
      var hit = near(p);
      if (!hit) return false;
      if (!rx) { room(); plan(); clearMat(); }
      held = items.filter(function (o) { return o === hit || (o.clump === hit.clump && o.state === 'rest'); });
      held.forEach(function (o) {
        o.state = 'held';
        o.ox = (o.x - hit.x) * 0.6;
        o.oy = (o.y - hit.y) * 0.6 + (o === hit ? 0 : rand(-6, 6));
      });
      hand.x = p.x; hand.y = p.y; hand.vx = hand.vy = 0; hand.t = performance.now();
      s.cursor('grabbing');
      return true;
    },
    move: function (p) {
      var now = performance.now(), gap = Math.max(8, now - (hand.t || 0));
      hand.t = now;
      var vx = gap > 100 ? 0 : p.dx / gap * 1000, vy = gap > 100 ? 0 : p.dy / gap * 1000;
      hand.vx += (vx - hand.vx) * 0.5;
      hand.vy += (vy - hand.vy) * 0.5;
      hand.x = p.x; hand.y = p.y;
      if (held.length) return;
      if (!p.touch) s.cursor(finish < 0 && near(p) ? 'grab' : '');
      // A slow pointer is reaching for one; only a sweep blows them off.
      if (finish >= 0 || Math.hypot(vx, vy) < (p.touch ? 80 : 320)) return;
      var x0 = p.x - p.dx, y0 = p.y - p.dy, len = p.dx * p.dx + p.dy * p.dy || 1;
      items.forEach(function (o) {
        if (o.state !== 'rest') return;
        var k = Math.max(0, Math.min(1, ((o.x - x0) * p.dx + (o.y - y0) * p.dy) / len));
        if (Math.hypot(o.x - x0 - p.dx * k, o.y - y0 - p.dy * k) > 15) return;
        if (!rx) { room(); plan(); clearMat(); }
        toss(o, Math.max(-420, Math.min(420, vx * 0.4)), -150 - Math.min(130, Math.abs(vx) * 0.12));
      });
    },
    up: function () {
      var still = performance.now() - hand.t > 120;
      held.forEach(function (o) {
        var vx = still ? 0 : Math.max(-800, Math.min(800, hand.vx));
        var vy = still ? 0 : Math.max(-700, Math.min(500, hand.vy));
        toss(o, vx * 0.8, vy * 0.8 - 110);
      });
      held = [];
      s.cursor('');
    },
    frame: function (dt) {
      var g = s.box, busy = false, i, alpha = 1, angle = 0;
      held.forEach(function (o, n) {
        var pull = 1 - Math.exp(-(18 - n * 2) * dt);
        o.x += (hand.x + o.ox - o.x) * pull;
        o.y += (hand.y + o.oy - o.y) * pull;
        o.flip = 0;
        o.a = o.ha + Math.max(-0.6, Math.min(0.6, (hand.x + o.ox - o.x) * 0.04));
        if (Math.hypot(hand.x + o.ox - o.x, hand.y + o.oy - o.y) > 0.5) busy = true;
      });
      items.forEach(function (o) {
        step(o, dt);
        if (o.state === 'air' || o.state === 'fly' || o.state === 'return') busy = true;
      });
      if (shown < want) {
        var next = Math.min(want, shown + Math.ceil(slots.length * dt * 0.45));
        while (shown < next) lay(slots[shown++]);
        busy = true;
      }
      if (finish < 0 && landed && landed === items.length && shown >= slots.length) finish = 0;
      if (finish >= 0) {
        finish += dt;
        busy = true;
        angle = TAU * ease(Math.min(1, finish / 5.4));
        alpha = Math.min(1, (FINISH - finish) / 0.6);
        if (finish >= FINISH) {
          finish = -1;
          alpha = 0;
          landed = want = 0;
          settle = [];
          clearMat();
          items.forEach(function (o) { o.state = 'return'; o.t = -o.clump * 0.09 - rand(0, 0.15); o.k = 0; o.y = o.hy - 70; });
        }
      }
      if (rx && (shown || settle.length)) pookalam(g, Math.max(0, alpha), angle);
      for (i = settle.length - 1; i >= 0; i--) {
        var q = settle[i];
        q.t += dt;
        if (q.t > 0.9) { settle.splice(i, 1); continue; }
        g.save();
        g.globalAlpha = Math.min(1, (0.9 - q.t) * 3);
        g.translate(q.x, q.y);
        g.scale(1, 0.55);
        g.rotate(q.a);
        petal(g, 8, 6, q.c);
        g.restore();
        busy = true;
      }
      items.forEach(function (o) {
        if (o.state === 'rest') draw(g, o, 0, 0);
        else draw(s.page, o, s.left, s.top);
      });
      if (finish >= 0) boat(g, finish);
      return busy;
    }
  };
});
