// Lunar New Year on the download button, loaded by app.js after stage.js (tmEvents). Unlit paper
// lanterns hang from a garland above the top edge: a tap lights and swings one, and with all of them
// lit a paper dance dragon crosses, chases the pointer and drops a red envelope of coins. A lantern
// pulled off its string floats away as a sky lantern, once.
window.tmStage(function (s) {
  var FINISH = 6, G = 800;
  var lamps = [], coins = [], size = 25, knot = -19;
  var held = null, sky = null, skied = false, dragon = null, env = null, enveloped = false;
  var mouse = { x: 0, y: -90, at: -99 };

  function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }

  function resize() {
    var wide = s.W >= 420, n = wide ? 7 : 5, pad = wide ? 36 : 30;
    size = wide ? 25 : 22;
    // Low enough that the string stays under the stats' words.
    knot = wide ? -19 : -17;
    lamps = Array.apply(null, Array(n)).map(function (_, i) {
      var old = lamps[i] || {};
      return { x: pad + i * (s.W - pad * 2) / (n - 1), lit: !!old.lit, glow: old.lit ? 1 : 0, a: 0, v: 0, gone: 0, pop: 1 };
    });
    held = dragon = env = null;
    coins = [];
    ['lunar-lantern', 'lunar-lantern-off'].forEach(function (name) { s.art(name, size); });
    s.art('envelope', 34);
    s.art('lunar-coin', 16);
  }

  function at(p) {
    var best = null, reach = p.touch ? 17 : 14, low = knot + size + (p.touch ? 2 : 4);
    lamps.forEach(function (l) {
      var d = Math.abs(p.x - l.x);
      if (!l.gone && d <= reach && p.y >= knot - 6 && p.y <= low) { best = l; reach = d; }
    });
    return best;
  }

  function down(p) {
    var l = at(p);
    if (!l) return false;
    l.lit = true;
    l.v += (p.x < l.x ? 1 : -1) * 3.2;
    held = { l: l, sx: p.x, sy: p.y, x: p.x, y: p.y, off: false };
    s.cursor('grabbing');
    return true;
  }
  function move(p) {
    mouse.x = p.x; mouse.y = p.y; mouse.at = s.clock;
    if (held) {
      held.x = p.x; held.y = p.y;
      // Pulled far enough, the string lets go.
      if (!skied && !dragon && Math.hypot(p.x - held.sx, p.y - held.sy) > 34) held.off = true;
      return;
    }
    var l = at(p);
    if (!p.touch) s.cursor(l ? 'grab' : '');
    lamps.forEach(function (o) {
      if (!o.gone && p.y > knot - 8 && p.y < knot + size + 8 && Math.abs(p.x - o.x) < 20) {
        o.v = clamp(o.v + clamp(p.dx, -12, 12) * 0.09, -5, 5);
      }
    });
  }
  function up() {
    if (!held) return;
    if (held.off) {
      skied = true;
      sky = { x: held.x, y: held.y, vx: clamp((held.x - held.sx) * 0.3, -30, 30), t: 0 };
      held.l.gone = 3;
      held.l.a = held.l.v = 0;
    }
    held = null;
    s.cursor('');
  }

  // Drawn once: a new gradient for every lantern in every frame is slow on a phone.
  var halo = document.createElement('canvas');
  (function () {
    halo.width = halo.height = 128;
    var g = halo.getContext('2d'), f = g.createRadialGradient(64, 64, 0, 64, 64, 64);
    f.addColorStop(0, 'rgba(255,170,40,0.75)');
    f.addColorStop(0.45, 'rgba(255,120,30,0.3)');
    f.addColorStop(1, 'rgba(255,90,20,0)');
    g.fillStyle = f;
    g.fillRect(0, 0, 128, 128);
  })();
  function glow(g, x, y, r, alpha) {
    var was = g.globalAlpha;
    g.globalAlpha = was * alpha;
    g.drawImage(halo, x - r, y - r, r * 2, r * 2);
    g.globalAlpha = was;
  }
  // One lantern hanging from (x, y), turned by a, with its tassel trailing the swing.
  function lantern(g, x, y, a, sz, lit, v) {
    if (lit > 0) glow(g, x + Math.sin(a) * sz * 0.6, y + Math.cos(a) * sz * 0.6, sz * 0.95, lit);
    g.save();
    g.translate(x, y);
    g.rotate(-a);
    g.strokeStyle = '#B8862F';
    g.lineWidth = 1.2;
    g.beginPath();
    g.moveTo(0, 0);
    g.lineTo(0, 3);
    g.stroke();
    var off = s.art('lunar-lantern-off', size), on = s.art('lunar-lantern', size);
    if (off) g.drawImage(off, -sz / 2, 2.5, sz, sz);
    if (on && lit > 0) {
      g.globalAlpha *= lit;
      g.drawImage(on, -sz / 2, 2.5, sz, sz);
      g.globalAlpha /= lit;
    }
    var end = 2.5 + sz * 0.96, trail = clamp(v * 0.9, -4, 4);
    g.strokeStyle = lit > 0.5 ? '#E8A317' : '#A88443';
    g.beginPath();
    for (var k = -1; k <= 1; k++) {
      g.moveTo(0, end);
      g.quadraticCurveTo(k, end + 3, k * 2.2 + trail, end + 6.5);
    }
    g.stroke();
    g.restore();
  }

  function garland(g) {
    var n = lamps.length, a = 11, b = s.W - 11;
    g.strokeStyle = '#B8862F';
    g.lineWidth = 1.3;
    g.beginPath();
    g.moveTo(a, s.surface(a) + 1);
    g.quadraticCurveTo(a + 1, knot + 1, lamps[0].x, knot);
    for (var i = 1; i < n; i++) g.quadraticCurveTo((lamps[i - 1].x + lamps[i].x) / 2, knot + 9, lamps[i].x, knot);
    g.quadraticCurveTo(b - 1, knot + 1, b, s.surface(b) + 1);
    g.stroke();
    g.fillStyle = '#E8A317';
    [a, b].forEach(function (x) {
      g.beginPath();
      g.arc(x, s.surface(x), 2.8, 0, 6.2832);
      g.fill();
    });
  }

  function summon() {
    var wide = s.W >= 420, gap = wide ? 9 : 7, n = wide ? 24 : 18;
    var x = -s.left - 30, y = -75;
    dragon = { t: 0, u: wide ? 1 : 0.78, gap: gap, vx: 260, vy: 0, nodes: [] };
    for (var i = 0; i < n; i++) dragon.nodes.push({ x: x - i * gap, y: y });
  }
  function steer(dt) {
    var d = dragon, h = d.nodes[0], t = d.t, tx, ty, top = 320;
    if (t > 4.9) {
      tx = s.w - s.left + 400; ty = -110; top = 900;
    } else {
      if (t > 1 && s.clock - mouse.at < 2) { tx = mouse.x; ty = mouse.y - 26; }
      else { tx = s.W / 2 + Math.sin((t - 1) * 1.9) * s.W * 0.52; ty = -80 + Math.sin(t * 3.8) * 26; }
      tx = clamp(tx, Math.max(30 - s.left, -110), Math.min(s.w - s.left - 30, s.W + 110)) + Math.cos(t * 4.6) * 34;
      ty = clamp(ty, -150, -52) + Math.sin(t * 4.6) * 24;
    }
    var dx = tx - h.x, dy = ty - h.y, far = Math.hypot(dx, dy) || 1;
    var speed = clamp(far * 3.5, 130, top), turn = Math.min(1, dt * 5);
    d.vx += (dx / far * speed - d.vx) * turn;
    d.vy += (dy / far * speed - d.vy) * turn;
    h.x += d.vx * dt;
    // Never down over the button.
    h.y = Math.min(-32, h.y + d.vy * dt);
    for (var i = 1; i < d.nodes.length; i++) {
      var p = d.nodes[i - 1], q = d.nodes[i], len = Math.hypot(q.x - p.x, q.y - p.y) || 1;
      q.x = p.x + (q.x - p.x) / len * d.gap;
      q.y = p.y + (q.y - p.y) / len * d.gap;
    }
    lamps.forEach(function (l) {
      if (Math.abs(h.x - l.x) < 14) l.v = clamp(l.v + d.vx * dt * 0.06, -4, 4);
    });
  }

  function drawDragon(g) {
    var d = dragon, u = d.u, n = d.nodes.length, i, p, q;
    g.save();
    g.translate(s.left, s.top);
    g.globalAlpha = clamp((FINISH - d.t) / 0.4, 0, 1);
    // The bearers' poles.
    g.strokeStyle = '#A9741F';
    g.lineWidth = 2 * u;
    g.lineCap = g.lineJoin = 'round';
    g.beginPath();
    for (i = 4; i < n - 2; i += 6) {
      p = d.nodes[i];
      g.moveTo(p.x, p.y);
      g.lineTo(p.x + Math.sin(d.t * 6 + i) * 3, p.y + 20 * u);
    }
    g.stroke();
    for (i = n - 1; i > 0; i--) {
      p = d.nodes[i]; q = d.nodes[i - 1];
      var a = Math.atan2(q.y - p.y, q.x - p.x), r = (i > n - 8 ? 3 + (n - i) * 1.1 : 11) * u;
      g.save();
      g.translate(p.x, p.y);
      g.rotate(a);
      if (Math.cos(a) < 0) g.scale(1, -1);
      if (i === n - 1) {
        g.fillStyle = '#F2B01E';
        g.beginPath();
        g.moveTo(3, 0);
        g.quadraticCurveTo(-10 * u, -14 * u, -22 * u, -9 * u);
        g.quadraticCurveTo(-12 * u, -3 * u, -18 * u, 1);
        g.quadraticCurveTo(-12 * u, 3 * u, -20 * u, 11 * u);
        g.quadraticCurveTo(-6 * u, 11 * u, 3, 0);
        g.fill();
      }
      if (i % 2) {
        g.fillStyle = '#1F9D63';
        g.beginPath();
        g.moveTo(-6 * u, -r + 2);
        g.quadraticCurveTo(-4 * u, -r - 6 * u, -9 * u, -r - 8 * u);
        g.quadraticCurveTo(3 * u, -r - 5 * u, 5 * u, -r + 1);
        g.fill();
      }
      g.fillStyle = i % 2 ? '#E0262B' : '#C61D28';
      g.beginPath();
      g.ellipse(0, 0, d.gap * 0.85, r, 0, 0, 6.2832);
      g.fill();
      // A gold hoop, and the pale belly under it.
      g.strokeStyle = '#FFC93C';
      g.lineWidth = 1.8 * u;
      g.beginPath();
      g.ellipse(0, 0, d.gap * 0.45, r - 0.6, 0, -1.5708, 1.5708);
      g.stroke();
      g.strokeStyle = '#FFE7A0';
      g.lineWidth = 2.6 * u;
      g.beginPath();
      g.moveTo(-d.gap * 0.6, r * 0.66);
      g.lineTo(d.gap * 0.6, r * 0.66);
      g.stroke();
      g.restore();
    }
    drawHead(g, d.nodes[0], Math.atan2(d.vy, d.vx), u, d.t);
    g.restore();
  }

  function path(g, fill, pts) {
    g.fillStyle = fill;
    g.beginPath();
    g.moveTo(pts[0], pts[1]);
    for (var i = 2; i < pts.length; i += 4) g.quadraticCurveTo(pts[i], pts[i + 1], pts[i + 2], pts[i + 3]);
    g.closePath();
    g.fill();
  }
  function dot(g, fill, x, y, r) {
    g.fillStyle = fill;
    g.beginPath();
    g.arc(x, y, r, 0, 6.2832);
    g.fill();
  }
  function drawHead(g, p, a, u, t) {
    var jaw = 3 + Math.sin(t * 9) * 2.5, wave = Math.sin(t * 8) * 3;
    g.save();
    g.translate(p.x, p.y);
    g.rotate(a);
    if (Math.cos(a) < 0) g.scale(1, -1);
    g.scale(u, u);
    // Mane and horns behind the face.
    path(g, '#1F9D63', [4, -10, -10, -26, -26, -22 + wave, -12, -12, -30, -8 + wave, -12, -1, -28, 9 - wave, -10, 9, -20, 22 - wave, 2, 13]);
    path(g, '#FFC93C', [2, -12, -6, -30, -20, -30, -8, -24, -5, -10]);
    path(g, '#F2B01E', [10, -13, 6, -28, -5, -34, 3, -24, 2, -12]);
    // Lower jaw, mouth, tongue.
    path(g, '#C61D28', [-4, 6, 8, 12 + jaw, 24, 8 + jaw, 20, 16 + jaw, -2, 14]);
    path(g, '#5A0B12', [-2, 3, 12, 8, 26, 4, 18, 8 + jaw, -2, 8]);
    path(g, '#FF7A8A', [8, 8, 22, 3 + jaw, 34, 8 + jaw + wave * 0.5, 22, 10 + jaw, 8, 10]);
    path(g, '#E0262B', [-12, -6, -6, -18, 10, -14, 18, -8, 27, -9, 36, -5, 29, 5, 14, 3, 2, 8, -12, 7, -10, 0]);
    path(g, '#FFF7E0', [15, 3, 17, 9, 19, 3]);
    path(g, '#FFF7E0', [23, 3.5, 24.5, 9, 27, 3.5]);
    path(g, '#FFC93C', [-6, 5, 6, -1, 29, 4, 12, 7, -4, 9]);
    dot(g, '#FFC93C', 31, -7, 3.6);
    dot(g, '#7A1016', 32, -7, 1.2);
    dot(g, '#FFC93C', 7, -11, 7);
    dot(g, '#FFFFFF', 7, -11, 5.4);
    dot(g, '#1B1B1F', 9, -11, 2.8);
    dot(g, '#FFFFFF', 10, -12, 1);
    g.strokeStyle = '#F2B01E';
    g.lineWidth = 1.8;
    g.beginPath();
    g.moveTo(31, -3);
    g.bezierCurveTo(44, -4 + wave, 36, 14, 24 - wave, 24);
    g.moveTo(26, -10);
    g.bezierCurveTo(34, -22, 20, -26 - wave, 24, -32);
    g.stroke();
    g.restore();
  }

  function burst() {
    env.open = 0.001;
    for (var i = 0; i < 22; i++) {
      coins.push({ x: env.x + (Math.random() - 0.5) * 10, y: env.y - 8, vx: (Math.random() - 0.5) * 240, vy: -110 - Math.random() * 190,
        r: 5 + Math.random() * 3, a: Math.random() * 6.28, age: -i * 0.018 });
    }
  }
  function stepEnvelope(dt) {
    var e = env, rest;
    if (!e.landed) {
      e.vy += 560 * dt;
      e.x += (clamp(e.x, 70, s.W - 70) - e.x) * Math.min(1, dt * 5);
      e.y += e.vy * dt;
      e.a = Math.sin(e.y * 0.06) * 0.35;
      rest = s.surface(e.x) - 16;
      if (e.y >= rest) {
        e.y = rest;
        if (e.vy > 90) e.vy = -e.vy * 0.35;
        else { e.landed = 0.001; e.a = 0; }
      }
    } else {
      e.landed += dt;
      if (e.open) e.open += dt;
      else if (e.landed > 0.3) burst();
      if (e.open > 1.6) env = null;
    }
  }
  function stepCoins(dt) {
    coins = coins.filter(function (c) {
      c.age += dt;
      if (c.age < 0) return true;
      c.vy += G * dt;
      c.x += c.vx * dt;
      c.y += c.vy * dt;
      c.a += c.vx * dt * 0.06 + dt * 4;
      var floor = s.surface(c.x) - c.r;
      // Only one still above the edge bounces; past the rounded ends it falls on.
      if (c.x > 2 && c.x < s.W - 2 && c.vy > 0 && c.y > floor && c.y - c.vy * dt <= floor + 3) {
        c.y = floor;
        c.vy *= -0.55;
        c.vx = c.vx * 0.85 + (c.x < s.W / 2 ? -1 : 1) * 14;
      }
      return c.age < 2.6;
    });
  }

  function drawEnvelope(g) {
    var e = env, pic = s.art('envelope', 34);
    if (!pic) return;
    var squash = e.landed && !e.open ? 1 - Math.sin(e.landed * 10.5) * 0.12 : 1;
    g.save();
    g.translate(s.left + e.x, s.top + e.y);
    g.rotate(e.a || 0);
    g.globalAlpha = e.open ? clamp((1.6 - e.open) / 0.4, 0, 1) : 1;
    g.translate(0, 16);
    g.scale(2 - squash, squash);
    if (e.open) {
      var lift = Math.min(1, e.open / 0.15) * 13;
      path(g, '#AE0D1A', [-10, -30, -7, -30 - lift, 1, -31 - lift, 8, -30 - lift, 11, -30]);
      dot(g, '#FBBC01', 0.5, -30 - lift * 0.6, 2.4);
    }
    g.drawImage(pic, -17, -33, 34, 34);
    g.restore();
  }

  function drawCoins(g) {
    var pic = s.art('lunar-coin', 16);
    if (!pic) return;
    coins.forEach(function (c) {
      if (c.age < 0) return;
      g.save();
      g.translate(s.left + c.x, s.top + c.y);
      g.scale(Math.max(0.2, Math.abs(Math.cos(c.a))), 1);
      g.globalAlpha = clamp((2.6 - c.age) / 0.5, 0, 1);
      g.drawImage(pic, -c.r, -c.r, c.r * 2, c.r * 2);
      g.restore();
    });
  }

  function frame(dt) {
    var g = s.box, moving = false;
    lamps.forEach(function (l) {
      if (l.gone > 0) {
        moving = true;
        l.gone -= dt;
        if (l.gone <= 0) { l.gone = 0; l.pop = 0; l.lit = true; l.glow = 1; }
        return;
      }
      if (l.pop < 1) { l.pop = Math.min(1, l.pop + dt * 4); moving = true; }
      var want = l.lit ? 1 : 0;
      if (l.glow !== want) { l.glow = want ? Math.min(1, l.glow + dt * 4) : Math.max(0, l.glow - dt * 3); moving = true; }
      if (held && held.l === l) {
        // In the hand the string follows the pointer; let go, it swings from there.
        var pull = clamp(Math.atan2(held.x - l.x, Math.max(8, held.y - knot)), -1.1, 1.1);
        if (Math.hypot(held.x - held.sx, held.y - held.sy) > 4) {
          l.v = (pull - l.a) * 8;
          l.a += (pull - l.a) * Math.min(1, dt * 14);
          moving = true;
          return;
        }
      }
      l.v += (-34 * Math.sin(l.a) - l.v * 1.5) * dt;
      l.a += l.v * dt;
      if (Math.abs(l.a) > 0.006 || Math.abs(l.v) > 0.04) moving = true;
      else l.a = l.v = 0;
    });

    if (!dragon && !held && lamps.every(function (l) { return l.lit && !l.gone && l.glow === 1; })) summon();

    garland(g);
    lamps.forEach(function (l) {
      if (l.gone || (held && held.off && held.l === l)) return;
      var sz = size * (1 + Math.sin(l.pop * 3.14) * 0.2) * (0.3 + 0.7 * l.pop);
      lantern(g, l.x, knot, l.a, sz, l.glow, l.v);
    });

    if (held && held.off) lantern(s.page, s.left + held.x, s.top + held.y - size * 0.6, 0, size * 1.15, 1, 0);

    if (sky) {
      moving = true;
      sky.t += dt;
      sky.y -= Math.min(55, 12 + sky.t * 30) * dt;
      sky.x += (sky.vx * Math.exp(-sky.t) + Math.sin(sky.t * 1.7) * 14) * dt;
      var big = size * (1.15 + Math.min(1, sky.t / 1.5) * 0.45);
      var x = s.left + sky.x, y = s.top + sky.y - big * 0.6, sway = Math.sin(sky.t * 1.7 + 1) * 0.1;
      var fade = clamp(Math.min((y + 30) / 90, (10 - sky.t) / 2), 0, 1);
      s.page.save();
      s.page.globalAlpha = fade;
      glow(s.page, x, y + big, big * 0.7, 1);
      lantern(s.page, x, y, sway, big, 1, 0);
      dot(s.page, '#FFD45A', x - Math.sin(sway) * big, y + big + 4, 2.4 + Math.sin(sky.t * 9) * 0.4);
      s.page.restore();
      if (fade <= 0) sky = null;
    }

    if (dragon) {
      moving = true;
      var before = dragon.t;
      dragon.t += dt;
      steer(dt);
      if (!enveloped && before < 1.8 && dragon.t >= 1.8) {
        var n = dragon.nodes[6];
        enveloped = true;
        env = { x: n.x, y: n.y, vy: 0, a: 0, landed: 0, open: 0 };
      }
    }
    if (env) { moving = true; stepEnvelope(dt); }
    if (coins.length) { moving = true; stepCoins(dt); }
    if (dragon) {
      drawDragon(s.page);
      // The lights go out one after another, ready to be lit again.
      lamps.forEach(function (l, i) { if (dragon.t > 5.2 + i * 0.1) l.lit = false; });
      if (dragon.t >= FINISH) {
        lamps.forEach(function (l) { l.lit = false; });
        dragon = null;
      }
    }
    if (env) drawEnvelope(s.page);
    drawCoins(s.page);
    return moving;
  }

  return { resize: resize, frame: frame, down: down, move: move, up: up };
});
