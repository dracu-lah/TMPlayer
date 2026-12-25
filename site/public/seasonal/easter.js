// Easter: grass along the download box's top edge with painted eggs nestled in it. The pointer
// bends the grass and flicks the eggs, which roll unevenly, knock into each other and drop off the
// round ends; they can also be picked up and thrown. One golden egg, somewhere else each visit,
// cracks when pressed twice or dropped, and lets a chick out. When the painted eggs are all gone a
// rabbit looks over the edge and throws new ones back.
tmStage(function (s) {
  var TAU = 6.2832, G = 1300, FLOOR = 22;
  var PAINTS = [['#f48fb1', '#ffffff'], ['#62bdee', '#fff3b0'], ['#b39df0', '#ffffff'],
    ['#5fd09c', '#ffffff'], ['#ff9f6e', '#fff3d6'], ['#f06c8f', '#ffd9e4'], ['#4fc7cf', '#ffffff']];
  var eggs = [], blades = [], bits = [], held = null, rabbit = null, chick = null, hatched = false;
  var mouse = { px: 0, py: 0, at: -9 }, trail = null, over = false, RX = 9, RY = 12, goldAt = Math.random();

  function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }
  // How high an egg's middle is above what it rests on, turned by a.
  function lift(a) { return Math.hypot(RX * Math.sin(a), RY * Math.cos(a)); }
  // Its middle when it sits in the grass at x.
  function seat(x, a) { return s.surface(x) - lift(a) + 3; }

  function outline(g, rx, ry) {
    g.beginPath();
    g.moveTo(0, -ry);
    g.bezierCurveTo(rx * 0.7, -ry, rx, -ry * 0.25, rx, ry * 0.2);
    g.bezierCurveTo(rx, ry * 0.7, rx * 0.6, ry, 0, ry);
    g.bezierCurveTo(-rx * 0.6, ry, -rx, ry * 0.7, -rx, ry * 0.2);
    g.bezierCurveTo(-rx, -ry * 0.25, -rx * 0.7, -ry, 0, -ry);
    g.closePath();
  }
  function zigzag(g, y, amp, step) {
    g.beginPath();
    for (var i = 0, x = -RX - step; x <= RX + step; x += step, i++) g.lineTo(x, y + (i % 2 ? amp : -amp));
    g.stroke();
  }
  function paint(e) {
    var c = document.createElement('canvas'), k = 3, g = c.getContext('2d'), i;
    c.width = Math.ceil((RX + 2) * 2 * k);
    c.height = Math.ceil((RY + 2) * 2 * k);
    g.scale(k, k);
    g.translate(RX + 2, RY + 2);
    outline(g, RX, RY);
    if (e.gold) {
      var gold = g.createRadialGradient(-RX * 0.4, -RY * 0.4, 1, 0, 0, RY * 1.2);
      gold.addColorStop(0, '#fff6bd');
      gold.addColorStop(0.45, '#ffc928');
      gold.addColorStop(1, '#b97800');
      g.fillStyle = gold;
    } else g.fillStyle = PAINTS[e.paint][0];
    g.fill();
    g.save();
    g.clip();
    g.strokeStyle = g.fillStyle = e.gold ? '#fff3b5' : PAINTS[e.paint][1];
    g.lineCap = g.lineJoin = 'round';
    if (e.gold) {
      g.lineWidth = 1.1;
      zigzag(g, RY * 0.3, 1.4, RX / 2.5);
      // A small four-pointed sparkle tells it from the painted ones.
      g.fillStyle = '#ffffff';
      g.beginPath();
      for (i = 0; i < 8; i++) {
        var r = i % 2 ? 1 : RY * 0.34, a = i * TAU / 8;
        g.lineTo(RX * 0.18 + Math.sin(a) * r, -RY * 0.22 - Math.cos(a) * r);
      }
      g.fill();
    } else if (e.pattern === 0) {
      g.lineWidth = RY * 0.17;
      [-0.38, 0.2, 0.68].forEach(function (y) {
        g.beginPath();
        g.moveTo(-RX - 1, RY * y);
        g.quadraticCurveTo(0, RY * (y + 0.2), RX + 1, RY * y);
        g.stroke();
      });
    } else if (e.pattern === 1) {
      [[-0.45, -0.4], [0.35, -0.55], [0.55, 0.05], [-0.1, -0.02], [-0.65, 0.3], [-0.2, 0.55], [0.4, 0.55], [0.05, -0.8]].forEach(function (d) {
        g.beginPath();
        g.arc(d[0] * RX, d[1] * RY, RX * 0.17, 0, TAU);
        g.fill();
      });
    } else {
      g.lineWidth = 1.8;
      zigzag(g, -RY * 0.18, 2.2, RX / 2.2);
      zigzag(g, RY * 0.42, 2.2, RX / 2.2);
    }
    g.fillStyle = 'rgba(0,0,0,0.13)';
    g.beginPath();
    g.ellipse(RX * 0.55, RY * 0.45, RX * 0.9, RY * 0.8, 0, 0, TAU);
    g.fill();
    g.fillStyle = 'rgba(255,255,255,0.65)';
    g.beginPath();
    g.ellipse(-RX * 0.45, -RY * 0.42, RX * 0.17, RY * 0.24, 0.55, 0, TAU);
    g.fill();
    g.restore();
    outline(g, RX, RY);
    g.strokeStyle = e.gold ? '#7d5200' : 'rgba(40,30,60,0.45)';
    g.lineWidth = 1;
    g.stroke();
    e.picture = c;
  }

  function make(x, i) {
    var e = { x: x, home: x, y: 0, v: 0, vx: 0, vy: 0, w: 0, a: 0, tilt: (Math.random() - 0.5) * 0.5, state: 'edge',
      paint: i % PAINTS.length, pattern: i % 3, cracks: 0, fade: 1, t: 0 };
    e.a = e.tilt;
    e.y = seat(x, e.a);
    return e;
  }

  function resize() {
    RY = s.H >= 62 ? 12 : 10.5;
    RX = RY * 0.76;
    var n = clamp(Math.round(s.W / 68), 4, 8), from = 34, span = s.W - 68, i;
    var cracks = eggs.length && eggs[0].gold ? eggs[0].cracks : 0, gold = Math.floor(goldAt * n);
    eggs = [];
    for (i = 0; i < n; i++) {
      var e = make(from + span * (i + 0.5) / n + (Math.random() - 0.5) * 12, i);
      if (i === gold && !hatched) { e.gold = true; e.cracks = cracks; }
      paint(e);
      // The golden one is kept first.
      if (e.gold) eggs.unshift(e); else eggs.push(e);
    }
    held = rabbit = chick = null;
    bits = [];
    blades = [];
    for (var x = 11, k = 0; x <= s.W - 11; x += 2.6, k++) {
      var front = k % 3 === 0, edge = clamp((Math.min(x, s.W - x) - 3) / 24, 0.45, 1);
      var wave = Math.sin(x / 13) * 0.6 + Math.sin(x / 5.1 + 2) * 0.4;
      blades.push({
        x: x + Math.random() * 1.6, front: front, h: edge * (front ? 6 + wave * 1.6 + Math.random() * 2 : 10.5 + wave * 3 + Math.random() * 3),
        // Those on the round ends fan outwards.
        lean: (Math.random() - 0.5) * 5 + clamp(s.surface(x + 1) - s.surface(x - 1), -2, 2) * 2, b: 0, v: 0, tone: front ? (k % 2 ? 0 : 1) : (k % 2 ? 2 : 3)
      });
    }
    s.art('easter-rabbit', 50);
    s.art('easter-chick', 34);
  }

  function brush(x, push, reach) {
    for (var i = 0; i < blades.length; i++) {
      var b = blades[i], d = b.x - x;
      if (Math.abs(d) > reach) continue;
      var want = (d < 0 ? -1 : 1) * push * (1 - Math.abs(d) / reach);
      if (Math.abs(want) > Math.abs(b.b)) b.v += (want - b.b) * 9;
    }
  }

  function shell(x, y, n, colour) {
    for (var i = 0; i < n; i++) {
      bits.push({ x: x + (Math.random() - 0.5) * RX, y: y + (Math.random() - 0.5) * RY, vx: (Math.random() - 0.5) * 190,
        vy: -60 - Math.random() * 170, a: Math.random() * TAU, w: (Math.random() - 0.5) * 14, r: 2 + Math.random() * 2.6, t: 0, colour: colour });
    }
  }
  // One step of the golden egg's cracking: the second lets the chick out.
  function crack(e) {
    e.cracks++;
    shell(e.x, e.y, 5, '#ffc928');
    if (e.cracks < 2) { e.w += e.a > e.tilt ? -7 : 7; return; }
    hatched = true;
    e.state = 'gone';
    if (held === e) held = null;
    shell(e.x, e.y, 12, '#ffd65a');
    var x = clamp(e.x, 30, s.W - 30);
    chick = { x: e.x, y: Math.min(e.y + RY, s.H + FLOOR), fx: e.x, fy: Math.min(e.y + RY, s.H + FLOOR), tx: x, ty: s.surface(x) + 2,
      t: 0, dur: 0.6, high: 40, age: 0, wait: 0, dir: x < s.W / 2 ? 1 : -1, leaving: false, fade: 1 };
  }

  // An arc to a place on the edge, for the rabbit's eggs and the golden one coming home.
  function toss(e, x0, y0, x1, dur) {
    e.state = 'toss';
    e.fx = e.x = x0;
    e.fy = e.y = y0;
    e.tx = x1;
    e.t = 0;
    e.dur = dur;
    e.fade = 1;
  }

  // A turned egg settles upright again, rocking as it goes.
  function rock(e, dt) {
    var rest = Math.round((e.a - e.tilt) / TAU) * TAU + e.tilt;
    e.w += (rest - e.a) * 90 * dt;
    e.w *= Math.exp(-3.2 * dt);
    e.a += e.w * dt;
    if (Math.abs(e.w) < 0.08 && Math.abs(rest - e.a) < 0.012) { e.a = rest; e.w = 0; return false; }
    return true;
  }

  function stepEgg(e, dt) {
    if (e.state === 'gone') return false;
    if (e.state === 'edge') {
      var slope = (s.surface(e.x + 1) - s.surface(e.x - 1)) / 2, moving = false;
      if (slope || Math.abs(e.v) > 9) {
        e.v += slope * 700 * dt;
        e.v *= Math.exp(-1.3 * dt);
        // Not a ball: it hurries over its narrow side and lags on its flat one.
        var dx = e.v * dt * (1 + 0.45 * Math.sin(2 * e.a));
        e.x += dx;
        e.a += dx / (RY * 0.85);
        e.w = e.v / (RY * 1.6);
        brush(e.x, e.v > 0 ? 7 : -7, RX + 3);
        moving = true;
      } else {
        e.v = 0;
        moving = rock(e, dt);
      }
      e.y = seat(e.x, e.a);
      if (e.x < 9 || e.x > s.W - 9) {
        e.state = 'air';
        e.vx = (e.x < 9 ? -1 : 1) * clamp(Math.abs(e.v), 55, 220);
        e.vy = -40;
        e.bounces = 0;
        e.off = true;
        moving = true;
      }
      return moving;
    }
    if (e.state === 'held') {
      var pull = 1 - Math.exp(-18 * dt), step = Math.max(dt, 0.004);
      var tx = mouse.px - s.left, ty = mouse.py - s.top - (mouse.touch ? 18 : 0);
      e.vx = clamp((tx - e.x) * pull / step, -1100, 1100);
      e.vy = clamp((ty - e.y) * pull / step, -900, 800);
      e.x += (tx - e.x) * pull;
      e.y += (ty - e.y) * pull;
      var lean = clamp(e.vx / 500, -0.9, 0.9) + Math.round(e.a / TAU) * TAU;
      e.a += (lean - e.a) * pull;
      return Math.abs(tx - e.x) + Math.abs(ty - e.y) > 0.3;
    }
    if (e.state === 'toss') {
      e.t = Math.min(1, e.t + dt / e.dur);
      var end = s.surface(e.tx) - RY + 3;
      e.x = e.fx + (e.tx - e.fx) * e.t;
      e.y = e.fy + (end - e.fy) * e.t - 46 * 4 * e.t * (1 - e.t);
      e.a = e.tilt + (1 - e.t) * TAU * (e.tx < e.fx ? 1 : -1);
      if (e.t === 1) {
        e.state = 'edge';
        e.a = e.tilt;
        e.v = 0;
        e.w = 3.5;
        e.y = end;
        brush(e.x, 9, 18);
      }
      return true;
    }
    if (e.state === 'floor') {
      e.t += dt;
      e.v *= Math.exp(-2.5 * dt);
      e.x += e.v * dt;
      e.a += e.v * dt / RY;
      e.y = s.H + FLOOR - lift(e.a);
      if (e.gold && e.t > 0.8) toss(e, e.x, e.y, clamp(e.x, 40, s.W - 40), 0.75);
      else if (e.t > 0.7) {
        e.fade = Math.max(0, 1 - (e.t - 0.7) / 0.4);
        if (!e.fade) e.state = 'gone';
      }
      return true;
    }
    // In the air.
    var was = e.y;
    e.vy += G * dt;
    e.x += e.vx * dt;
    e.y += e.vy * dt;
    e.a += e.vx / (RY * 1.4) * dt;
    var bottom = lift(e.a);
    if (e.x < RX - s.left) { e.x = RX - s.left; e.vx = Math.abs(e.vx) * 0.5; }
    if (e.x > s.w - s.left - RX) { e.x = s.w - s.left - RX; e.vx = -Math.abs(e.vx) * 0.5; }
    for (var i = 0; i < eggs.length; i++) {
      var o = eggs[i];
      if (o === e || o.state !== 'edge' || Math.hypot(o.x - e.x, o.y - e.y) > RX * 2.1) continue;
      var side = e.x < o.x ? 1 : -1;
      o.v = clamp(o.v + e.vx * 0.5 + side * (40 + e.vy * 0.25), -280, 280);
      e.vx = -side * Math.max(40, Math.abs(e.vx) * 0.4);
      e.vy = -Math.abs(e.vy) * 0.3;
    }
    var ground = s.surface(e.x) + 3 - bottom;
    // Only from above, and only over the box: one that is already lower drops past it.
    if (!e.off && e.vy > 0 && e.x > 12 && e.x < s.W - 12 && was <= ground + 4 && e.y >= ground) {
      var hard = e.vy;
      e.y = ground;
      brush(e.x, 10, 20);
      if (e.gold && hard > 330) {
        crack(e);
        if (e.state === 'gone') return true;
      }
      if (hard > 380) { e.vy = -hard * 0.3; e.vx *= 0.7; }
      else {
        e.state = 'edge';
        e.v = clamp(e.vx * 0.55, -240, 240);
        e.w = e.vx / 90;
      }
    }
    var floor = s.H + FLOOR - bottom;
    if (e.state === 'air' && e.vy > 0 && e.y >= floor && was <= floor + 8) {
      e.y = floor;
      if (e.gold && !e.bounces) {
        crack(e);
        if (e.state === 'gone') return true;
      }
      e.bounces++;
      if (e.bounces < 3 && e.vy > 90) { e.vy *= -0.42; e.vx *= 0.75; }
      else { e.state = 'floor'; e.t = 0; e.v = e.vx; }
    }
    if (e.y > s.h - s.top + 40) {
      if (e.gold) toss(e, e.x, e.y, s.W / 2, 0.8);
      else e.state = 'gone';
    }
    return true;
  }

  function knock() {
    var row = eggs.filter(function (e) { return e.state === 'edge'; }).sort(function (a, b) { return a.x - b.x; });
    for (var i = 1; i < row.length; i++) {
      var a = row[i - 1], b = row[i], gap = RX * 2 + 0.5 - (b.x - a.x);
      if (gap <= 0) continue;
      a.x -= gap / 2;
      b.x += gap / 2;
      if (a.v > b.v) {
        var va = a.v, vb = b.v;
        a.v = va * 0.1 + vb * 0.9;
        b.v = vb * 0.1 + va * 0.9;
        // A push too weak to roll it still sets it rocking.
        a.w += (a.v - va) / 60;
        b.w += (b.v - vb) / 60;
      }
      a.y = seat(a.x, a.a);
      b.y = seat(b.x, b.a);
    }
  }

  function stepRabbit(dt) {
    var r = rabbit;
    r.t += dt;
    var rise = clamp((r.t - 0.15) / 0.45, 0, 1), sink = clamp((r.t - r.end) / 0.4, 0, 1);
    // A little past its place and back, as a head popping up does.
    r.up = (rise < 1 ? rise * (1.7 - 0.7 * rise) + Math.sin(rise * 3.14) * 0.12 : 1) * (1 - sink * sink);
    while (r.next < r.queue.length && r.t > 1.3 + r.next * 0.32) {
      var e = r.queue[r.next++];
      toss(e, r.x + (e.home < r.x ? -12 : 12), -16, e.home, 0.6);
      r.nod = r.t;
    }
    if (sink === 1) rabbit = null;
  }

  function stepChick(dt) {
    var c = chick;
    c.age += dt;
    if (c.wait > 0) { c.wait -= dt; return; }
    c.t = Math.min(1, c.t + dt / c.dur);
    c.x = c.fx + (c.tx - c.fx) * c.t;
    c.y = c.fy + (c.ty - c.fy) * c.t - c.high * 4 * c.t * (1 - c.t);
    if (c.leaving) c.fade = clamp((1 - c.t) * 3, 0, 1);
    if (c.t < 1) return;
    if (c.leaving) { chick = null; return; }
    brush(c.x, 11, 20);
    c.fx = c.x;
    c.fy = c.y;
    c.t = 0;
    var next = c.x + c.dir * 30;
    if (c.age > 4.6 || next < 24 || next > s.W - 24) {
      c.leaving = true;
      c.tx = c.dir > 0 ? s.W + 34 : -34;
      c.ty = s.H + FLOOR;
      c.dur = 0.7;
      c.high = 34;
      c.wait = 0.3;
    } else {
      c.tx = next;
      c.ty = s.surface(next) + 2;
      c.dur = 0.34;
      c.high = 11;
      c.wait = c.age < 1.4 ? 0.7 : 0.32;
    }
  }

  var TONES = ['#63bd3c', '#86cf45', '#2f8a35', '#3fa03a'];
  function grass(g, front) {
    for (var tone = front ? 0 : 2; tone < (front ? 2 : 4); tone++) {
      g.fillStyle = TONES[tone];
      g.beginPath();
      for (var i = 0; i < blades.length; i++) {
        var b = blades[i];
        if (b.tone !== tone) continue;
        var y = s.surface(b.x) + (front ? 3 : 2), lean = b.lean + b.b, top = y - Math.sqrt(Math.max(4, b.h * b.h - b.b * b.b * 0.55));
        g.moveTo(b.x - 1.8, y);
        g.quadraticCurveTo(b.x - 0.8 + lean * 0.15, (y + top) / 2, b.x + lean, top);
        g.quadraticCurveTo(b.x + 1.2 + lean * 0.3, (y + top) / 2, b.x + 1.8, y);
      }
      g.fill();
    }
  }

  function drawEgg(g, e, x, y) {
    var w = RX + 2, h = RY + 2;
    g.save();
    g.globalAlpha = e.fade;
    g.translate(x, y);
    g.rotate(e.a);
    g.drawImage(e.picture, -w, -h, w * 2, h * 2);
    if (e.cracks) {
      g.strokeStyle = '#4d3200';
      g.lineWidth = 1.2;
      g.lineJoin = 'bevel';
      g.beginPath();
      [[-1, 0.02], [-0.62, -0.2], [-0.3, 0.08], [0.02, -0.18], [0.34, 0.1], [0.68, -0.14], [1, 0.04]].forEach(function (p) { g.lineTo(p[0] * RX, p[1] * RY); });
      g.moveTo(0.02 * RX, -0.18 * RY);
      g.lineTo(0.16 * RX, -0.48 * RY);
      g.lineTo(-0.06 * RX, -0.66 * RY);
      g.stroke();
    }
    g.restore();
  }

  function drawRabbit(g) {
    var pic = s.art('easter-rabbit', 50), r = rabbit;
    if (!pic || r.up <= 0) return;
    var look = s.clock - mouse.at < 2 ? clamp((mouse.px - s.left - r.x) / 160, -1, 1) : Math.sin(r.t * 4) * 0.8;
    var nod = Math.max(0, 1 - (r.t - r.nod) / 0.2) * 3;
    g.save();
    g.beginPath();
    g.rect(r.x - 40, -80, 80, 82);
    g.clip();
    g.translate(r.x, 8 + 46 * (1 - r.up) + nod);
    g.rotate(look * 0.16);
    g.drawImage(pic, -25 + look * 2, -50, 50, 50);
    g.restore();
  }

  function drawChick(g) {
    var pic = s.art('easter-chick', 34), c = chick;
    if (!pic) return;
    var dx = mouse.px - s.left - c.x, dy = mouse.py - s.top - (c.y - 24);
    if (s.clock - mouse.at > 3) { dx = c.dir * 60; dy = 0; }
    var far = Math.max(60, Math.hypot(dx, dy)), lx = dx / far, ly = dy / far, squash = c.wait > 0 ? 1 - Math.min(0.12, c.wait * 0.3) : 1.04;
    g.save();
    g.globalAlpha = c.fade;
    g.translate(c.x, c.y + 1);
    g.rotate(lx * 0.14);
    g.scale(2 - squash, squash);
    g.drawImage(pic, -17, -33, 34, 34);
    var k = 34 / 128;
    [46.4, 82].forEach(function (ex) {
      var x = -17 + ex * k + lx * 2.2, y = -33 + 37 * k + ly * 1.6;
      g.fillStyle = '#2e302d';
      g.beginPath();
      g.arc(x, y, 1.6, 0, TAU);
      g.fill();
      g.fillStyle = '#ffffff';
      g.beginPath();
      g.arc(x - 0.5, y - 0.6, 0.5, 0, TAU);
      g.fill();
    });
    g.restore();
  }

  function frame(dt) {
    var g = s.box, moving = false, i, b;
    if (rabbit) { stepRabbit(dt); moving = true; }
    eggs.forEach(function (e) { if (stepEgg(e, dt)) moving = true; });
    knock();
    if (chick) { stepChick(dt); moving = true; }
    // All the painted eggs gone: the rabbit brings them back.
    if (!rabbit) {
      var lost = eggs.filter(function (e) { return !e.gold && e.state === 'gone'; });
      if (lost.length && lost.length === eggs.filter(function (e) { return !e.gold; }).length) {
        var x = s.W * (0.35 + Math.random() * 0.3);
        rabbit = { x: x, t: 0, up: 0, next: 0, nod: -9, queue: lost, end: 1.3 + lost.length * 0.32 + 0.5 };
        lost.forEach(function (e) { e.off = false; });
        moving = true;
      }
    }
    for (i = 0; i < blades.length; i++) {
      b = blades[i];
      if (!b.b && !b.v) continue;
      b.v += -b.b * 110 * dt;
      b.v *= Math.exp(-7 * dt);
      b.b += b.v * dt;
      if (Math.abs(b.b) < 0.15 && Math.abs(b.v) < 1) b.b = b.v = 0;
      else moving = true;
    }
    for (i = bits.length - 1; i >= 0; i--) {
      b = bits[i];
      b.t += dt;
      b.vy += 700 * dt;
      b.x += b.vx * dt;
      b.y += b.vy * dt;
      b.a += b.w * dt;
      if (b.t > 0.9) bits.splice(i, 1);
      moving = true;
    }

    grass(g, false);
    if (rabbit) drawRabbit(g);
    eggs.forEach(function (e) {
      if (e.state === 'edge') drawEgg(g, e, e.x, e.y);
    });
    grass(g, true);
    eggs.forEach(function (e) {
      if (e.state !== 'edge' && e.state !== 'gone') drawEgg(s.page, e, s.left + e.x, s.top + e.y);
    });
    if (chick) drawChick(g);
    bits.forEach(function (k) {
      var c = s.page;
      c.save();
      c.globalAlpha = Math.min(1, (0.9 - k.t) * 3);
      c.translate(s.left + k.x, s.top + k.y);
      c.rotate(k.a);
      c.fillStyle = k.colour;
      c.strokeStyle = '#8a5a00';
      c.lineWidth = 0.7;
      c.beginPath();
      c.moveTo(-k.r, k.r * 0.7);
      c.lineTo(0, -k.r);
      c.lineTo(k.r, k.r * 0.5);
      c.closePath();
      c.fill();
      c.stroke();
      c.restore();
    });
    return moving;
  }

  // The egg under the pointer. Never low enough to take a press meant for the words.
  function under(p) {
    var slack = p.touch ? 9 : 3, best = null, far = 1e9;
    if (p.y > 13) return null;
    eggs.forEach(function (e) {
      if (e.state !== 'edge') return;
      var dx = Math.abs(p.x - e.x), dy = Math.abs(p.y - e.y), d = Math.hypot(dx, dy);
      if (dx < RX + slack && dy < RY + slack && d < far) { best = e; far = d; }
    });
    return best;
  }
  function remember(p) {
    mouse.px = p.px;
    mouse.py = p.py;
    mouse.touch = p.touch;
    mouse.at = s.clock;
  }

  function move(p) {
    var was = trail, now = performance.now();
    remember(p);
    trail = { x: p.x, y: p.y, at: now };
    if (held) {
      if (Math.hypot(p.px - held.px, p.py - held.py) > 6) held.dragged = true;
      return;
    }
    if (!p.touch) {
      var on = !!under(p);
      if (on !== over) { over = on; s.cursor(on ? 'grab' : ''); }
    }
    if (!was || now - was.at > 100 || p.y < -30 || p.y > s.H * 0.55) return;
    var dx = p.x - was.x, speed = dx / Math.max(8, now - was.at) * 1000;
    if (p.y > -22) brush(p.x, dx < 0 ? -10 : 10, 26);
    // Only a flick rolls an egg: a hand coming slowly to pick one up leaves it where it is.
    if (p.down || Math.abs(speed) < 320 || p.y > 14) return;
    eggs.forEach(function (e) {
      if (e.state !== 'edge' || (e.x - was.x) * dx <= 0 || (p.x + (dx > 0 ? RX : -RX) - e.x) * dx < 0) return;
      e.v = clamp(speed * 0.45, -340, 340);
    });
  }

  function down(p) {
    var e = under(p);
    trail = null;
    if (!e) return false;
    remember(p);
    held = e;
    e.state = 'held';
    e.off = false;
    e.px = p.px;
    e.py = p.py;
    e.at = performance.now();
    e.fromX = e.x;
    e.dragged = false;
    e.vx = e.vy = 0;
    s.cursor('grabbing');
    return true;
  }

  function up() {
    if (!held) return;
    var e = held;
    held = null;
    over = false;
    s.cursor('');
    if (!e.dragged && performance.now() - e.at < 450) {
      // A press without a drag: it jumps in its seat, and the golden one cracks.
      e.state = 'edge';
      e.x = e.fromX;
      e.v = 0;
      e.w = e.x > s.W / 2 ? -6 : 6;
      e.y = seat(e.x, e.a);
      brush(e.x, 9, 22);
      if (e.gold) crack(e);
    } else {
      e.state = 'air';
      e.bounces = 0;
    }
  }

  return { resize: resize, frame: frame, down: down, move: move, up: up };
});
