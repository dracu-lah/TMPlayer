// Halloween, on stage.js. Pumpkins stand on the download box: a pointer passing lights them, they
// can be picked up, thrown and rolled, and a press that does not move lets bats out. A cobweb hangs
// in the start corner. All lit at once, a moon rises and bats cross it. A ghost peeks up now and
// then; a loop drawn round it pops it into sweets.
window.tmStage(function (s) {
  var G = 1300, LIT = 12, SIZES = [27, 30, 25, 31, 28], END = 6;
  var TAU = Math.PI * 2;
  var pumps = [], bats = [], sweets = [], trail = [], held = null, grip = null;
  var rtl = false, dark = true, finish = -1;
  var web = { x: 0, y: 0, vx: 0, vy: 0 }, spider = { len: 9, v: 0, down: 0 };
  var ghost = { x: 0, up: 0, out: false, t: 0, gone: false, pop: -1, turn: 0, at: null, moved: 0, timer: 0 };

  function rand(a, b) { return a + Math.random() * (b - a); }
  function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }
  function mx(x) { return rtl ? s.W - x : x; }
  function theme() {
    var c = getComputedStyle(document.body).backgroundColor.match(/[\d.]+/g);
    dark = !c || c[0] * 0.3 + c[1] * 0.6 + c[2] * 0.1 < 128;
  }
  new MutationObserver(s.wake).observe(document.documentElement, { attributes: true });
  window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', s.wake);

  function floor(p) { return s.surface(p.x) - p.r + 1; }
  function make(i, x) {
    var size = SIZES[i % SIZES.length];
    var p = { x: x, home: x, y: 0, vx: 0, vy: 0, a: 0, va: 0, size: size, r: size * 0.44, lit: 0, time: 0, away: 0, phase: rand(0, TAU) };
    p.y = floor(p);
    return p;
  }

  // The ghost comes on its own timer, so the frame loop can rest in between.
  function later(sec) {
    clearTimeout(ghost.timer);
    if (ghost.gone) return;
    ghost.timer = setTimeout(function () {
      if (document.hidden || finish >= 0 || held) return later(3);
      ghost.x = place();
      ghost.out = true;
      ghost.t = 0;
      ghost.turn = 0;
      ghost.at = null;
      s.wake();
    }, sec * 1000);
  }
  // The widest gap between the pumpkins.
  function place() {
    var xs = pumps.filter(function (p) { return !p.away; }).map(function (p) { return p.x; }).sort(function (a, b) { return a - b; });
    xs = [20].concat(xs, [s.W - 20]);
    var gaps = [];
    for (var i = 1; i < xs.length; i++) gaps.push([xs[i] - xs[i - 1] + rand(0, 8), (xs[i] + xs[i - 1]) / 2]);
    gaps.sort(function (a, b) { return b[0] - a[0]; });
    return clamp(gaps[0][1], 56, s.W - 56);
  }

  /* Pumpkins */
  function light(p) {
    if (p.away) return;
    p.time = LIT;
    if (finish < 0 && pumps.every(function (q) { return q.time > 0 && !q.away; })) {
      finish = 0;
      ghost.out = false;
      pumps.forEach(function (q) { q.time = END; });
    }
  }
  function under(x, y, slack) {
    for (var i = pumps.length - 1; i >= 0; i--) {
      var p = pumps[i];
      if (!p.away && Math.hypot(x - p.x, y - p.y) < p.r + slack) return p;
    }
    return null;
  }
  function step(p, dt) {
    if (p.away) {
      p.away -= dt;
      if (p.away <= 0) {
        p.away = 0;
        p.x = p.home;
        p.y = -90;
        p.vx = p.vy = p.va = p.a = 0;
      }
      return true;
    }
    var was = p.x, ground = floor(p), inside = p.x > 2 && p.x < s.W - 2;
    if (p === held) {
      var pull = 1 - Math.exp(-16 * dt), tx = grip.x - grip.ox, ty = grip.y - grip.oy;
      p.vx = clamp((tx - p.x) * pull / Math.max(dt, 0.004), -1100, 1100);
      p.vy = clamp((ty - p.y) * pull / Math.max(dt, 0.004), -900, 700);
      p.x += (tx - p.x) * pull;
      p.y += (ty - p.y) * pull;
      ground = floor(p);
      inside = p.x > 2 && p.x < s.W - 2;
      // Dragged low it stays on the box and rolls along it.
      if (inside && p.y > ground && p.y < ground + p.r * 2) p.y = ground;
      if (p.y >= ground - 2) p.a += (p.x - was) / p.r;
      else p.a += p.vx / p.r * 0.12 * dt;
      return true;
    }
    var grounded = inside && Math.abs(p.y - ground) < 1.5 && p.vy >= 0;
    if (grounded) {
      p.vx += (s.surface(p.x + 1) - s.surface(p.x - 1)) * 450 * dt;
      p.vx *= Math.exp(-1.9 * dt);
      p.x += p.vx * dt;
      p.y = floor(p);
      p.vy = 0;
      p.a += (p.x - was) / p.r;
      if (Math.abs(p.vx) < 22) {
        // Weighted at the bottom: it rocks back upright.
        var lean = p.a - Math.round(p.a / TAU) * TAU;
        p.va += (-70 * lean - 6 * p.va) * dt;
        p.a += p.va * dt;
        if (Math.abs(p.vx) < 4) p.vx = 0;
        if (Math.abs(lean) < 0.01 && Math.abs(p.va) < 0.05) { p.va = 0; p.a -= lean; }
      } else p.va = 0;
      return p.vx !== 0 || p.va !== 0;
    }
    var from = p.y;
    p.vy += G * dt;
    p.x += p.vx * dt;
    p.y += p.vy * dt;
    p.a += p.vx / p.r * dt * 0.7;
    ground = floor(p);
    // Only from above does it land: one already lower passes in front of the box.
    if (p.x > 2 && p.x < s.W - 2 && p.y >= ground && from <= ground + 6 && p.vy > 0) {
      p.y = ground;
      p.vy = p.vy > 140 ? -p.vy * 0.34 : 0;
      p.vx *= 0.82;
    }
    if (p.y + s.top > s.h + 60 || p.x + s.left < -60 || p.x + s.left > s.w + 60) {
      p.away = 1.4;
      p.time = p.lit = 0;
    }
    return true;
  }
  function bump() {
    for (var i = 0; i < pumps.length; i++) {
      for (var j = i + 1; j < pumps.length; j++) {
        var a = pumps[i], b = pumps[j];
        if (a.away || b.away) continue;
        var dx = b.x - a.x, dy = b.y - a.y, d = Math.hypot(dx, dy) || 1, over = a.r + b.r - d;
        if (over <= 0) continue;
        var nx = dx / d, ny = dy / d, wa = a === held ? 0 : b === held ? 1 : 0.5;
        a.x -= nx * over * wa; a.y -= ny * over * wa;
        b.x += nx * over * (1 - wa); b.y += ny * over * (1 - wa);
        var rel = (b.vx - a.vx) * nx + (b.vy - a.vy) * ny;
        if (rel < 0) {
          if (a !== held) { a.vx += rel * nx * 0.75; a.vy += rel * ny * 0.75; }
          if (b !== held) { b.vx -= rel * nx * 0.75; b.vy -= rel * ny * 0.75; }
        }
      }
    }
  }
  function pumpkin(p, dim) {
    var fly = p === held || p.y < -88 || p.y > s.H || p.x < 0 || p.x > s.W;
    var g = fly ? s.page : s.box, x = p.x + (fly ? s.left : 0), y = p.y + (fly ? s.top : 0);
    var size = p.size, off = s.art('halloween-unlit', size), on = s.art('halloween-lit', size);
    var flame = p.lit * dim * (0.9 + 0.07 * Math.sin(s.clock * 7 + p.phase) + 0.05 * Math.sin(s.clock * 13 + p.phase * 3));
    if (flame > 0.02) {
      var R = size * 1.25, glow = g.createRadialGradient(x, y, 2, x, y, R);
      glow.addColorStop(0, 'rgba(255,170,30,' + (dark ? 0.55 : 0.6) * flame + ')');
      glow.addColorStop(0.45, 'rgba(255,135,10,' + (dark ? 0.24 : 0.28) * flame + ')');
      glow.addColorStop(1, 'rgba(255,120,0,0)');
      g.fillStyle = glow;
      g.fillRect(x - R, y - R, R * 2, R * 2);
    }
    if (!off || !on) return;
    g.save();
    g.translate(x, y);
    g.rotate(p.a);
    var top = p.r - size * 0.94;
    g.drawImage(off, -size / 2, top, size, size);
    if (p.lit > 0.01) {
      g.globalAlpha = p.lit * (0.7 + 0.3 * Math.min(1, flame));
      g.drawImage(on, -size / 2, top, size, size);
    }
    g.restore();
  }

  /* Bats */
  function bat(x, y, vx, vy, size, life, wild) {
    bats.push({ x: x, y: y, vx: vx, vy: vy, size: size, age: 0, life: life, wild: wild, kick: 0, flap: rand(0, TAU), rate: rand(17, 23) });
  }
  function release(p) {
    var n = 2 + (Math.random() < 0.5);
    for (var i = 0; i < n; i++) {
      var side = i % 2 ? 1 : -1;
      bat(p.x + s.left, p.y + s.top - 4, side * rand(50, 130), -rand(90, 190), rand(9, 13), rand(2.4, 3.2), 1);
    }
    p.va += rand(-6, 6);
    if (p.y >= floor(p) - 2) p.vy = -120;
  }
  function flyBat(b, dt) {
    b.age += dt;
    b.kick -= dt;
    if (b.kick <= 0 && b.wild) {
      b.kick = rand(0.12, 0.3);
      b.vx = clamp(b.vx + rand(-150, 150), -190, 190);
      b.vy = clamp(b.vy + rand(-150, 110), -200, 70);
    }
    b.flap += b.rate * dt;
    b.x += b.vx * dt;
    b.y += (b.vy + Math.sin(b.flap * 0.5) * 30) * dt;
    return b.age < b.life;
  }
  // A silhouette: the wing tips rise and fall, scalloped underneath.
  function drawBat(g, b) {
    var k = b.size, lift = Math.sin(b.flap);
    g.save();
    g.translate(b.x, b.y);
    g.rotate(clamp(b.vx / 700, -0.3, 0.3));
    g.globalAlpha = clamp((b.life - b.age) / 0.5, 0, 1) * clamp(b.age / 0.12, 0, 1);
    g.beginPath();
    [-1, 1].forEach(function (d) {
      var tx = d * k * (1.55 - 0.25 * Math.abs(lift)), ty = -lift * k * 0.85;
      g.moveTo(0, -k * 0.22);
      g.quadraticCurveTo(d * k * 0.65, ty * 0.6 - k * 0.65, tx, ty);
      g.quadraticCurveTo(d * k * 1.15, ty * 0.5 + k * 0.05, d * k * 1.02, ty * 0.55 + k * 0.38);
      g.quadraticCurveTo(d * k * 0.72, ty * 0.3 + k * 0.08, d * k * 0.55, ty * 0.25 + k * 0.42);
      g.quadraticCurveTo(d * k * 0.3, k * 0.18, 0, k * 0.36);
      g.closePath();
    });
    g.fillStyle = dark ? '#5b4788' : '#2f2147';
    g.strokeStyle = dark ? 'rgba(198,176,255,0.85)' : 'rgba(255,255,255,0.7)';
    g.lineWidth = 0.9;
    g.stroke();
    g.fill();
    g.beginPath();
    g.moveTo(-k * 0.28, -k * 0.2);
    g.lineTo(-k * 0.24, -k * 0.62);
    g.lineTo(0, -k * 0.36);
    g.lineTo(k * 0.24, -k * 0.62);
    g.lineTo(k * 0.28, -k * 0.2);
    g.ellipse(0, k * 0.02, k * 0.3, k * 0.42, 0, -0.5, Math.PI + 0.5);
    g.closePath();
    g.stroke();
    g.fill();
    g.fillStyle = '#ffd34d';
    [-1, 1].forEach(function (d) {
      g.beginPath();
      g.arc(d * k * 0.11, -k * 0.14, Math.max(0.8, k * 0.07), 0, TAU);
      g.fill();
    });
    g.restore();
  }

  /* The cobweb and its spider */
  function webPoint(sx, sy, t) {
    var hx = -6, hy = -19, x = hx + (sx - hx) * t, y = hy + (sy - hy) * t, k = Math.sin(t * Math.PI) + t * (1 - t);
    return [mx(x) + web.x * k, y + web.y * k];
  }
  function drawWeb() {
    var g = s.box;
    var ends = [[52, 0], [35, 0], [21, s.surface(21)], [10, s.surface(10)], [3, s.surface(3)], [-6, 36]];
    g.strokeStyle = dark ? 'rgba(215,224,245,0.55)' : 'rgba(65,72,100,0.55)';
    g.lineWidth = 0.8;
    g.beginPath();
    ends.forEach(function (e) {
      for (var t = 0; t <= 1.001; t += 0.1) {
        var q = webPoint(e[0], e[1], t);
        if (t) g.lineTo(q[0], q[1]); else g.moveTo(q[0], q[1]);
      }
    });
    [0.28, 0.48, 0.68, 0.87].forEach(function (t) {
      var q = webPoint(ends[0][0], ends[0][1], t);
      g.moveTo(q[0], q[1]);
      for (var i = 1; i < ends.length; i++) {
        var a = webPoint(ends[i - 1][0], ends[i - 1][1], t), b = webPoint(ends[i][0], ends[i][1], t), h = webPoint(-6, -19, 0);
        q = [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2];
        // Each span sags towards the hub.
        g.quadraticCurveTo(q[0] + (h[0] - q[0]) * 0.18, q[1] + (h[1] - q[1]) * 0.18, b[0], b[1]);
      }
    });
    g.stroke();
  }
  function drawSpider() {
    var g = s.box, top = webPoint(6, s.surface(6), 0.8), swing = web.x * 1.2 * Math.min(1, spider.len / 30);
    var x = top[0] + swing, y = top[1] + spider.len, busy = Math.min(1, Math.abs(spider.v) / 40);
    g.strokeStyle = dark ? 'rgba(215,224,245,0.6)' : 'rgba(65,72,100,0.6)';
    g.lineWidth = 0.8;
    g.beginPath();
    g.moveTo(top[0], top[1]);
    g.lineTo(x, y - 3);
    g.stroke();
    g.strokeStyle = dark ? '#b9a8e6' : '#2a2038';
    g.lineWidth = 1.1;
    g.lineJoin = 'round';
    g.beginPath();
    [-1, 1].forEach(function (d) {
      for (var i = 0; i < 4; i++) {
        var wig = Math.sin(s.clock * 16 + i * 1.7 + d) * busy, ky = y - 4.5 + i * 2.6 + wig;
        g.moveTo(x, y + i * 0.8 - 1);
        g.lineTo(x + d * 5, ky);
        g.lineTo(x + d * 7.2, ky + (i < 2 ? 1 : 4));
      }
    });
    g.stroke();
    g.fillStyle = dark ? '#6b55a0' : '#2a2038';
    g.strokeStyle = dark ? '#b9a8e6' : '#ffffff';
    g.lineWidth = 0.8;
    g.beginPath();
    g.arc(x, y - 2.5, 2.8, 0, TAU);
    g.stroke();
    g.fill();
    g.beginPath();
    g.ellipse(x, y + 2.6, 4, 4.6, 0, 0, TAU);
    g.stroke();
    g.fill();
    g.fillStyle = '#ffb02e';
    g.fillRect(x - 2.1, y - 2.2, 1.4, 1.4);
    g.fillRect(x + 0.7, y - 2.2, 1.4, 1.4);
  }
  function stepWeb(dt) {
    web.vx += (-90 * web.x - 3.2 * web.vx) * dt;
    web.vy += (-90 * web.y - 3.2 * web.vy) * dt;
    web.x += web.vx * dt;
    web.y += web.vy * dt;
    spider.down -= dt;
    var want = spider.down > 0 ? 36 : 9;
    spider.v += ((want - spider.len) * (spider.down > 0 ? 60 : 9) - spider.v * (spider.down > 0 ? 7 : 6)) * dt;
    spider.len += spider.v * dt;
    var still = Math.abs(web.x) + Math.abs(web.y) < 0.15 && Math.abs(web.vx) + Math.abs(web.vy) < 2;
    if (still) web.x = web.y = web.vx = web.vy = 0;
    return !still || spider.down > 0 || Math.abs(want - spider.len) > 0.3 || Math.abs(spider.v) > 1;
  }

  /* The ghost and its sweets */
  function ghostY() {
    var u = ghost.up;
    return 22 - 39 * u * u * (3 - 2 * u) + Math.sin(s.clock * 2.6) * 1.8 * u;
  }
  function loop(p) {
    if (!ghost.out || ghost.up < 0.5) return;
    var dx = p.x - ghost.x, dy = p.y + 15, d = Math.hypot(dx, dy);
    if (d > 95 || d < 9) { ghost.at = null; ghost.turn = 0; return; }
    var a = Math.atan2(dy, dx);
    if (ghost.at !== null && s.clock - ghost.moved < 0.7) {
      var turn = a - ghost.at;
      turn -= Math.round(turn / TAU) * TAU;
      ghost.turn = Math.abs(turn) > 2.2 ? 0 : ghost.turn + turn;
    } else ghost.turn = 0;
    ghost.at = a;
    ghost.moved = s.clock;
    trail.push({ x: p.x, y: p.y, age: 0 });
    if (trail.length > 60) trail.shift();
    if (ghost.t > 2) ghost.t = 2;
    if (Math.abs(ghost.turn) > TAU * 0.92) pop();
  }
  function pop() {
    var y = ghostY();
    ghost.out = false;
    ghost.gone = true;
    ghost.up = 0;
    ghost.pop = 0;
    clearTimeout(ghost.timer);
    var colours = ['#ff6f91', '#7b5cff', '#21b8a6', '#ff9f1c', '#4aa8ff'];
    for (var i = 0; i < 16; i++) {
      var kind = i < 3 ? 'halloween-candy' : i < 5 ? 'halloween-lollipop' : '';
      sweets.push({ x: ghost.x + rand(-8, 8), y: y + rand(-10, 6), vx: rand(-170, 170), vy: -rand(120, 420), a: rand(0, TAU), age: 0,
        kind: kind, size: kind ? rand(19, 23) : rand(8.5, 11), colour: colours[i % colours.length] });
    }
  }
  function stepSweet(c, dt) {
    var r = c.size * (c.kind ? 0.36 : 0.55), from = c.y;
    c.age += dt;
    c.vy += 900 * dt;
    c.x += c.vx * dt;
    c.y += c.vy * dt;
    var ground = s.surface(c.x) - r;
    if (c.x > 0 && c.x < s.W && c.y >= ground && from <= ground + 8 && c.vy > 0) {
      c.y = ground;
      c.vy = c.vy > 90 ? -c.vy * 0.5 : 0;
      c.vx *= c.vy ? 0.85 : 1;
      // On the flat they keep trundling for the nearer end, then drop off it.
      var way = c.x < s.W / 2 ? -1 : 1;
      c.vx += (way * (c.age > 1.2 ? 130 : 30) + (s.surface(c.x + 1) - s.surface(c.x - 1)) * 450) * dt;
    }
    c.a += c.vx / r * dt;
    return c.y + s.top < s.h + 30 && c.age < 7;
  }
  function drawSweet(c) {
    var g = s.page, k = c.size;
    g.save();
    g.translate(c.x + s.left, c.y + s.top);
    g.rotate(c.a);
    g.globalAlpha = clamp((7 - c.age) / 0.6, 0, 1);
    if (c.kind) {
      var img = s.art(c.kind, c.size);
      if (img) g.drawImage(img, -k / 2, -k / 2, k, k);
    } else {
      g.fillStyle = c.colour;
      g.strokeStyle = 'rgba(40,20,60,0.45)';
      g.lineWidth = 0.8;
      g.beginPath();
      [-1, 1].forEach(function (d) {
        g.moveTo(d * k * 0.4, 0);
        g.lineTo(d * k, -k * 0.42);
        g.lineTo(d * k * 0.86, 0);
        g.lineTo(d * k, k * 0.42);
        g.closePath();
      });
      g.fill();
      g.stroke();
      g.beginPath();
      g.ellipse(0, 0, k * 0.62, k * 0.5, 0, 0, TAU);
      g.fill();
      g.stroke();
      g.strokeStyle = 'rgba(255,255,255,0.75)';
      g.lineWidth = 1.6;
      g.beginPath();
      g.moveTo(-k * 0.2, k * 0.42);
      g.lineTo(k * 0.2, -k * 0.42);
      g.stroke();
    }
    g.restore();
  }
  function drawGhost() {
    var img = s.art('halloween-ghost', 36), g = s.box;
    if (!img || ghost.up <= 0) return;
    var shiver = Math.min(1, Math.abs(ghost.turn) / TAU) * Math.sin(s.clock * 38) * 2.2;
    g.save();
    g.beginPath();
    g.rect(-14, -120, s.W + 28, 120);
    g.clip();
    g.translate(ghost.x + shiver, ghostY());
    g.rotate(Math.sin(s.clock * 1.9) * 0.1);
    if (!dark) { g.shadowColor = 'rgba(50,40,100,0.6)'; g.shadowBlur = 5; }
    g.drawImage(img, -18, -18, 36, 36);
    g.restore();
  }

  /* The finish */
  function moonAt(t) {
    var up = clamp((t - 0.7) / 1.5, 0, 1), down = clamp((t - 4.8) / 1.2, 0, 1);
    var e = 1 - Math.pow(1 - up, 3) - down * down;
    return { x: mx(s.W - 42), y: 44 - 84 * e, e: e };
  }
  function drawMoon() {
    var m = moonAt(finish), g = s.box, img = s.art('halloween-moon', 74), x;
    if (m.e <= 0 || !img) return;
    g.save();
    g.beginPath();
    g.moveTo(-14, -120);
    g.lineTo(s.W + 14, -120);
    for (x = s.W + 14; x >= -14; x -= 4) g.lineTo(x, s.surface(x));
    g.lineTo(-14, s.surface(0));
    g.clip();
    var halo = g.createRadialGradient(m.x, m.y, 30, m.x, m.y, 54);
    halo.addColorStop(0, dark ? 'rgba(255,224,140,0.42)' : 'rgba(62,44,120,0.5)');
    halo.addColorStop(1, dark ? 'rgba(255,224,140,0)' : 'rgba(62,44,120,0)');
    g.fillStyle = halo;
    g.globalAlpha = clamp(m.e * 1.4, 0, 1);
    g.fillRect(m.x - 54, m.y - 54, 108, 108);
    g.drawImage(img, m.x - 37, m.y - 37, 74, 74);
    g.restore();
  }
  function flock() {
    var m = { x: moonAt(3).x + s.left, y: moonAt(3).y + s.top }, way = rtl ? -1 : 1;
    for (var i = 0; i < 6; i++) {
      var speed = rand(105, 125), lead = 1.5 + i * 0.28;
      bat(m.x - way * speed * lead, m.y + rand(-22, 18) + 14, way * speed, -14, i ? rand(8, 12) : 14, lead + 1.7, 0);
    }
  }

  return {
    resize: function () {
      rtl = getComputedStyle(s.link).direction === 'rtl';
      var n = s.W >= 420 ? 5 : s.W >= 260 ? 4 : 3, first = 50, gap = (s.W - first * 2) / (n - 1);
      pumps = [];
      for (var i = 0; i < n; i++) pumps.push(make(i, mx(first + gap * i)));
      bats = []; sweets = []; trail = [];
      held = null;
      finish = -1;
      ghost.out = false;
      ghost.up = 0;
      later(4);
    },

    down: function (p) {
      var hit = under(p.x, p.y, p.touch ? 8 : 3);
      // By the top edge between two pumpkins a finger still means the button.
      if (hit && !(p.touch && p.y > 6)) {
        held = hit;
        grip = { x: p.x, y: p.y, ox: p.x - hit.x, oy: p.y - hit.y, px: p.px, py: p.py, far: 0 };
        hit.va = 0;
        light(hit);
        s.cursor('grabbing');
        return true;
      }
      if (ghost.out && ghost.up > 0.5 && p.y < 0 && Math.hypot(p.x - ghost.x, p.y + 15) < 62) {
        ghost.at = null;
        loop(p);
        return true;
      }
      return false;
    },

    move: function (p) {
      var len = Math.hypot(p.dx, p.dy);
      if (held) {
        grip.x = p.x;
        grip.y = p.y;
        grip.far = Math.max(grip.far, Math.hypot(p.px - grip.px, p.py - grip.py));
        return;
      }
      if (!p.touch) s.cursor(under(p.x, p.y, 3) ? 'grab' : ghost.out && p.y < 0 && Math.hypot(p.x - ghost.x, p.y + 15) < 30 ? 'crosshair' : '');
      // The whole stretch since the last move, so a quick sweep misses none.
      var n = len < 220 ? Math.ceil(len / 6) || 1 : 1;
      for (var i = 0; i < n; i++) {
        var f = n === 1 ? 0 : i / n, hit = under(p.x - p.dx * f, p.y - p.dy * f, 4);
        if (hit) light(hit);
      }
      var wx = mx(p.x);
      if (wx > -32 && wx < 58 && p.y > -48 && p.y < 36 && len) {
        web.vx = clamp(web.vx + p.dx * 7, -110, 110);
        web.vy = clamp(web.vy + p.dy * 7, -110, 110);
        spider.down = 2.4;
      }
      loop(p);
    },

    up: function () {
      if (!held) return;
      if (grip.far < 6) {
        held.vx = 0;
        held.vy = 0;
        release(held);
      }
      held = null;
      s.cursor('');
    },

    frame: function (dt) {
      if (!pumps.length) return false;
      theme();
      var busy = stepWeb(dt), dim = 1, i;

      if (finish >= 0) {
        busy = true;
        if (finish < 1.5 && finish + dt >= 1.5) flock();
        finish += dt;
        // One slow fade down and back, never a flash.
        if (finish < 2) dim = 1 - 0.75 * Math.pow(Math.sin(Math.PI * clamp((finish - 0.2) / 1.8, 0, 1)), 2);
        if (finish >= END) {
          finish = -1;
          pumps.forEach(function (q) { q.time = 0; });
          later(6);
        }
      }

      if (ghost.out || ghost.up > 0) {
        busy = true;
        ghost.t += dt;
        if (ghost.out && ghost.t > 4.5) { ghost.out = false; later(rand(7, 13)); }
        ghost.up = clamp(ghost.up + (ghost.out ? dt * 2.4 : -dt * 3.2), 0, 1);
      }

      for (i = 0; i < pumps.length; i++) {
        var p = pumps[i];
        if (step(p, dt)) busy = true;
        if (p.time > 0) p.time = Math.max(0, p.time - dt);
        var lit = clamp(p.lit + (p.time > 0 ? dt * 5 : -dt * 1.4), 0, 1);
        if (lit !== p.lit || lit > 0) busy = true;
        p.lit = lit;
      }
      bump();

      if (finish >= 0) drawMoon();
      drawGhost();
      drawWeb();
      drawSpider();
      for (i = 0; i < pumps.length; i++) if (!pumps[i].away && pumps[i] !== held) pumpkin(pumps[i], dim);
      if (held) pumpkin(held, dim);

      for (i = trail.length - 1; i >= 0; i--) {
        var t = trail[i];
        t.age += dt;
        if (t.age > 0.7) { trail.splice(i, 1); continue; }
        busy = true;
        s.page.fillStyle = 'rgba(' + (dark ? '190,160,255,' : '110,70,200,') + (1 - t.age / 0.7) * 0.8 + ')';
        s.page.beginPath();
        s.page.arc(t.x + s.left, t.y + s.top, 2.6 * (1 - t.age), 0, TAU);
        s.page.fill();
      }
      for (i = sweets.length - 1; i >= 0; i--) {
        if (stepSweet(sweets[i], dt)) drawSweet(sweets[i]);
        else sweets.splice(i, 1);
      }
      if (ghost.pop >= 0) {
        // A ring of mist where the ghost was.
        ghost.pop += dt;
        var k = ghost.pop / 0.5;
        if (k >= 1) ghost.pop = -1;
        else {
          s.page.fillStyle = 'rgba(' + (dark ? '225,230,255,' : '130,120,180,') + (1 - k) * 0.6 + ')';
          for (i = 0; i < 9; i++) {
            s.page.beginPath();
            s.page.arc(ghost.x + s.left + Math.cos(i * 0.7) * (8 + k * 34), s.top - 16 + Math.sin(i * 0.7) * (6 + k * 26), 7 * (1 - k) + 1, 0, TAU);
            s.page.fill();
          }
        }
        busy = true;
      }
      for (i = bats.length - 1; i >= 0; i--) {
        if (flyBat(bats[i], dt)) drawBat(s.page, bats[i]);
        else bats.splice(i, 1);
      }
      return busy || sweets.length > 0 || bats.length > 0;
    }
  };
});
