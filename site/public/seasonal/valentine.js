// Paper hearts on the hero's download box, loaded while the valentine event runs (tmEvents). A quick
// sweep rolls and bounces them, two that touch join into a bigger one that floats up and pops, and
// the fifth join folds into a paper plane. Pulling one away from its neighbour finds a thread.
tmStage(function (s) {
  var TINTS = ['red', 'rose', 'blush', 'plum'], COLOURS = ['#f4433c', '#ef5090', '#ff8fa3', '#ac5bd0'];
  var SIZES = [24, 20, 29, 22, 26], ART = 48, GOAL = 5, TAU = 6.2832;
  var g = s.box, o = s.page;
  var hearts = [], risers = [], bits = [], full = 0, joins = 0, wait = 0, made = 0;
  var held = null, tie = null, tied = false, plane = null, seen = null, sweptFrom = null, shape = '';

  function heart(x, y) {
    var k = made++;
    return { x: x, y: y, vx: 0, vy: 0, d: SIZES[k % SIZES.length], t: (k + (k >> 2)) % 4, a: 0, lean: (Math.random() - 0.5) * 0.8, age: 1, hit: 0, air: false, squash: 0 };
  }
  // Where the middle of a heart is while it lies on the edge.
  function floor(h) { return s.surface(h.x) - h.d * 0.36; }
  function cursor(name) { if (name !== shape) s.cursor(shape = name); }

  function lay() {
    full = Math.max(5, Math.min(12, Math.round((s.W - 40) / 40)));
    hearts = []; risers = []; bits = []; joins = 0; wait = 0; held = tie = plane = null;
    var gap = (s.W - 48) / (full - 1);
    for (var i = 0; i < full; i++) {
      var h = heart(24 + i * gap + (Math.random() - 0.5) * 3, 0);
      h.a = h.lean;
      h.y = floor(h);
      hearts.push(h);
    }
  }
  // A new heart drops into the widest gap.
  function refill() {
    var xs = hearts.map(function (h) { return h.x; }).concat([0, s.W]).sort(function (a, b) { return a - b; });
    var best = 0, x = s.W / 2;
    for (var i = 1; i < xs.length; i++) {
      if (xs[i] - xs[i - 1] > best) { best = xs[i] - xs[i - 1]; x = (xs[i] + xs[i - 1]) / 2; }
    }
    var h = heart(Math.max(22, Math.min(s.W - 22, x)), -70);
    h.air = true;
    h.age = 0;
    hearts.push(h);
  }

  function burst(x, y, n, speed, tint) {
    for (var i = 0; i < n && bits.length < 70; i++) {
      var a = i / n * TAU + Math.random() * 0.5, v = speed * (0.6 + Math.random() * 0.7);
      bits.push({ x: x, y: y, vx: Math.cos(a) * v, vy: Math.sin(a) * v - speed * 0.5, size: 5 + Math.random() * 6, a: (Math.random() - 0.5), t: i % 3 ? tint : (tint + 1) % 4, life: 0.8 + Math.random() * 0.5 });
    }
  }
  function join(a, b) {
    hearts.splice(hearts.indexOf(a), 1);
    hearts.splice(hearts.indexOf(b), 1);
    if (held === a || held === b) { held = null; cursor(''); }
    if (tie && (tie.a === a || tie.a === b)) tie = null;
    var x = Math.max(26, Math.min(s.W - 26, (a.x + b.x) / 2)), y = Math.min((a.y + b.y) / 2, -14);
    var last = !plane && ++joins >= GOAL;
    var r = { x: x, x0: x, y: y, y0: y, d: Math.min(42, (a.d + b.d) * 0.72 + joins * 2), t: a.d > b.d ? a.t : b.t, age: 0, last: last };
    risers.push(r);
    burst(x, y, 5, 70, r.t);
    if (last) plane = { r: r, at: -1, trail: [] };
  }

  // Two that are tied snap together and join.
  function snap() {
    var a = tie.a, b = tie.b;
    tie.snap = 0.001;
    tie.from = [a.x, a.y, b.x, b.y];
    held = null;
    a.vx = a.vy = b.vx = b.vy = 0;
    cursor('');
  }

  function under(p) {
    var slack = p.touch ? 6 : 3, best = null, near = 1e9;
    for (var i = 0; i < hearts.length; i++) {
      var h = hearts[i], d = Math.hypot(p.x - h.x, p.y - h.y);
      // One that lies on the edge is never taken from low down, where the words are.
      if (d < h.d / 2 + slack && d < near && (h.air || p.y < s.surface(p.x) + 5) && !(tie && tie.snap)) { best = h; near = d; }
    }
    return best;
  }

  function down(p) {
    sweptFrom = p.y < 8 ? p.px : null;
    var h = under(p);
    if (!h) return false;
    held = h;
    h.air = true;
    h.gx = p.px;
    h.gy = p.py;
    h.sx = p.px;
    h.sy = p.py;
    h.vx = h.vy = 0;
    if (!tied && !plane) {
      var best = 75;
      hearts.forEach(function (b) {
        var d = Math.hypot(b.x - h.x, b.y - h.y);
        if (b !== h && !b.air && d < best) { best = d; tie = { a: h, b: b, on: false, snap: 0 }; }
      });
    }
    cursor('grabbing');
    return true;
  }

  function move(p) {
    var now = performance.now(), was = seen;
    seen = { x: p.x, y: p.y, at: now };
    if (held) { held.gx = p.px; held.gy = p.py; return; }
    if (!p.touch) cursor(under(p) ? 'grab' : '');
    if (!was || now - was.at > 120) return;
    var dx = p.x - was.x, speed = dx / Math.max(8, now - was.at) * 1000;
    // Only a quick sideways sweep pushes: a pointer coming to take one must find it where it was.
    if (Math.abs(speed) < 260 || Math.abs(dx) < Math.abs(p.y - was.y) || p.y < -36 || p.y > s.H * 0.6) return;
    var v = Math.max(-620, Math.min(620, speed));
    hearts.forEach(function (h) {
      var dir = dx > 0 ? 1 : -1;
      if (h.hit > 0 || h.air && h.y < -40 || (h.x - was.x) * dir < -h.d / 2 || (p.x - h.x) * dir < -h.d / 2) return;
      h.hit = 0.3;
      h.vx = v * (0.25 + Math.random() * 0.55);
      h.vy = -(70 + Math.random() * 190);
      h.air = true;
    });
  }

  function up() {
    var h = held;
    if (!h) return;
    held = null;
    cursor('');
    if (tie && tie.on) { snap(); return; }
    tie = null;
    // A tap makes it hop.
    if (Math.hypot(h.gx - h.sx, h.gy - h.sy) < 6) { h.vy = -260; h.vx = (Math.random() - 0.5) * 200; }
    h.vx = Math.max(-600, Math.min(600, h.vx));
    h.vy = Math.max(-600, Math.min(500, h.vy));
    if (h.x > 0 && h.x < s.W && h.y > floor(h)) { h.y = floor(h); h.vy = Math.min(h.vy, -180); }
  }

  // Keeps the click from a mouse sweep that began on the top edge from being a download.
  s.link.addEventListener('click', function (e) {
    if (e.detail && sweptFrom !== null && Math.abs(e.clientX - sweptFrom) > 30) { e.preventDefault(); e.stopImmediatePropagation(); }
    sweptFrom = null;
  }, true);

  function step(dt) {
    var moving = false, i, j, h;
    for (i = hearts.length - 1; i >= 0; i--) {
      h = hearts[i];
      h.hit -= dt;
      h.age += dt;
      if (h.squash > 0) { h.squash = Math.max(0, h.squash - dt * 4); moving = true; }
      if (tie && tie.snap && (h === tie.a || h === tie.b)) continue;
      if (h === held) {
        var k = 1 - Math.exp(-18 * dt), tx = h.gx - s.left, ty = h.gy - s.top, t = Math.max(dt, 0.008);
        h.vx = (tx - h.x) * k / t;
        h.vy = (ty - h.y) * k / t;
        h.x += (tx - h.x) * k;
        h.y += (ty - h.y) * k;
        h.a += (Math.max(-0.6, Math.min(0.6, h.vx / 700)) - h.a) * k;
        moving = true;
        continue;
      }
      var over = h.x > -4 && h.x < s.W + 4;
      if (h.air) {
        moving = true;
        var from = h.y;
        h.vy += 1100 * dt;
        h.x += h.vx * dt;
        h.y += h.vy * dt;
        h.a += h.vx / h.d * dt;
        over = h.x > -4 && h.x < s.W + 4;
        if (over && h.vy > 0 && h.y >= floor(h) && from <= floor(h) + 8) {
          h.y = floor(h);
          h.squash = Math.min(1, h.vy / 500);
          if (h.vy > 110) { h.vy *= -0.45; h.vx *= 0.8; }
          else { h.vy = 0; h.air = false; }
        }
        if (h.y + s.top > s.h + 40) { hearts.splice(i, 1); continue; }
      } else {
        var slope = (s.surface(h.x + 1) - s.surface(h.x - 1)) * 160;
        h.vx = (h.vx + slope * dt) * Math.exp(-3 * dt);
        if (Math.abs(h.vx) > 6) {
          h.x += h.vx * dt;
          h.a += h.vx / (h.d * 0.55) * dt;
          moving = true;
        } else {
          // Coming to rest it tips back over to its own lean.
          h.vx = 0;
          var turn = Math.atan2(Math.sin(h.lean - h.a), Math.cos(h.lean - h.a));
          if (Math.abs(turn) > 0.01) { h.a += turn * Math.min(1, dt * 9); moving = true; }
        }
        h.y = floor(h);
      }
      // The ends of the box hold them in, so a sweep piles them up.
      if (over && h.y > -50 && (h.x < 14 && h.vx < 0 || h.x > s.W - 14 && h.vx > 0)) {
        h.x = Math.max(14, Math.min(s.W - 14, h.x));
        h.vx *= -0.55;
      }
    }

    if (tie) {
      var a = tie.a, b = tie.b;
      if (hearts.indexOf(a) < 0 || hearts.indexOf(b) < 0) tie = null;
      else if (tie.snap) {
        moving = true;
        tie.snap += dt;
        var u = Math.min(1, tie.snap / 0.42), e = u * u * u, f = tie.from;
        var mx = (f[0] + f[2]) / 2, my = Math.min((f[1] + f[3]) / 2, -18);
        a.x = f[0] + (mx - f[0]) * e; a.y = f[1] + (my - f[1]) * e;
        b.x = f[2] + (mx - f[2]) * e; b.y = f[3] + (my - f[3]) * e;
        if (u >= 1) { join(a, b); burst(mx, my, 10, 130, 0); tie = null; }
      } else {
        var far = Math.hypot(a.x - b.x, a.y - b.y);
        if (!tie.on && far > 70) tie.on = tied = true;
        if (tie.on) {
          if (far > 120) {
            var pull = (far - 120) / far * Math.min(1, dt * 12);
            b.x += (a.x - b.x) * pull;
            b.y += (a.y - b.y) * pull;
            b.air = true;
            b.vx = b.vy = 0;
          }
          if (b.air) b.vy = Math.min(b.vy, 60);
          if (far > 210) snap();
        }
      }
    }

    // Two that touch join.
    if (!plane) {
      for (i = 0; i < hearts.length; i++) {
        for (j = i + 1; j < hearts.length; j++) {
          var p = hearts[i], q = hearts[j];
          if (p.age < 0.5 || q.age < 0.5 || tie && (p === tie.a || p === tie.b || q === tie.a || q === tie.b)) continue;
          if (Math.hypot(p.x - q.x, p.y - q.y) < (p.d + q.d) * 0.42) { join(p, q); moving = true; i = hearts.length; break; }
        }
      }
    }

    for (i = risers.length - 1; i >= 0; i--) {
      var r = risers[i];
      r.age += dt;
      moving = true;
      var rise = Math.max(0, Math.min(1, (r.age - 0.3) / 1.1));
      r.y = r.y0 + (Math.min(r.y0, r.last ? -66 : -72) - r.y0) * rise * (2 - rise);
      r.x = r.x0 + Math.sin(rise * 7) * 7 * (1 - rise * (r.last ? 1 : 0));
      if (r.age > (r.last ? 1.7 : 1.45)) {
        risers.splice(i, 1);
        if (r.last && plane) takeOff();
        else burst(r.x, r.y, 11, 120, r.t);
      }
    }

    if (plane && plane.at >= 0) { fly(dt); moving = true; }

    for (i = bits.length - 1; i >= 0; i--) {
      var m = bits[i];
      m.life -= dt;
      m.vy += 330 * dt;
      m.vx *= Math.exp(-1.4 * dt);
      m.x += m.vx * dt;
      m.y += m.vy * dt;
      // They go out as they reach the edge, so the button's words stay clear.
      if (m.y > -4 && m.vy > 0) m.life = Math.min(m.life, 0.12);
      if (m.life <= 0) bits.splice(i, 1);
      moving = true;
    }

    if (!plane && hearts.length < full) {
      wait += dt;
      if (wait > (hearts.length < full - 3 ? 0.35 : 1.6)) { refill(); wait = 0; }
      moving = true;
    } else wait = 0;
    return moving;
  }

  // The fifth big heart folds into a plane that loops once and leaves past the farther half of the box.
  function takeOff() {
    var r = plane.r, dir = r.x > s.W / 2 ? -1 : 1;
    plane.at = 0;
    plane.dir = dir;
    plane.x = r.x;
    plane.y = r.y;
    plane.far = (dir > 0 ? s.w - s.left - r.x : s.left + r.x) + 60;
    burst(r.x, r.y, 14, 150, r.t);
  }
  function path(u) {
    var far = plane.far, radius = Math.max(28, Math.min(44, far * 0.07));
    var c = Math.max(0, Math.min(1, (u - 0.16) / 0.36)), th = TAU * c * c * (3 - 2 * c);
    var along = far * (0.22 * u + 0.78 * u * u * u) + radius * Math.sin(th);
    return { x: plane.x + plane.dir * along, y: plane.y - radius * (1 - Math.cos(th)) - 46 * u * u + Math.sin(u * 9) * 3 };
  }
  function fly(dt) {
    plane.at += dt;
    var u = Math.min(1, plane.at / 3.6);
    if (plane.at < 3.6) {
      var at = path(u), last = plane.trail[plane.trail.length - 1];
      // Dots every few pixels, also between two frames.
      if (!last) plane.trail.push({ x: at.x, y: at.y, born: plane.at });
      else {
        var d = Math.hypot(at.x - last.x, at.y - last.y);
        for (var k = 11; k <= d; k += 11) plane.trail.push({ x: last.x + (at.x - last.x) * k / d, y: last.y + (at.y - last.y) * k / d, born: plane.at });
      }
    }
    if (plane.at > 4.3) { plane = null; joins = 0; }
  }

  function picture(c, x, y, size, tint, a, sx, sy) {
    var art = s.art('valentine-' + TINTS[tint], ART);
    if (!art) return;
    var w = size * 1.14;
    c.save();
    c.translate(x, y);
    c.rotate(a);
    c.scale(sx || 1, sy || 1);
    c.drawImage(art, -w / 2, -w / 2, w, w);
    c.restore();
  }
  // Nose to the right, its two wings and the keel below.
  function paper(x, y, a, size, dir) {
    o.save();
    o.translate(x + s.left, y + s.top);
    o.rotate(a);
    if (dir < 0) o.scale(1, -1);
    o.scale(size, size);
    o.lineJoin = 'round';
    o.lineWidth = 1;
    o.strokeStyle = '#7d879c';
    [['#c9cfdd', 18, 0, -16, -13, -8, -1], ['#aab2c6', 18, 0, -8, -1, -11, 9], ['#ffffff', 18, 0, -17, 4, -8, -1]].forEach(function (f) {
      o.beginPath();
      o.moveTo(f[1], f[2]);
      o.lineTo(f[3], f[4]);
      o.lineTo(f[5], f[6]);
      o.closePath();
      o.fillStyle = f[0];
      o.fill();
      o.stroke();
    });
    o.restore();
  }

  function draw() {
    var i, h;
    for (i = 0; i < hearts.length; i++) {
      h = hearts[i];
      if (!h.air) {
        g.fillStyle = 'rgba(20,10,30,0.22)';
        g.beginPath();
        g.ellipse(h.x, s.surface(h.x) + 1.5, h.d * 0.36, 2, 0, 0, TAU);
        g.fill();
      }
    }
    if (tie && tie.on) {
      var a = tie.a, b = tie.b, far = Math.hypot(a.x - b.x, a.y - b.y);
      o.beginPath();
      o.moveTo(a.x + s.left, a.y + s.top);
      o.quadraticCurveTo((a.x + b.x) / 2 + s.left, (a.y + b.y) / 2 + s.top + (tie.snap ? Math.sin(tie.snap * 60) * 7 : Math.max(0, 130 - far) * 0.7), b.x + s.left, b.y + s.top);
      o.lineCap = 'round';
      o.lineWidth = Math.max(1.4, 3 - far / 130);
      o.strokeStyle = '#e5384f';
      o.stroke();
    }
    hearts.forEach(function (h) {
      // Out of the box's own canvas it is drawn on the page's.
      var out = h === held || h.y < -90 || h.x < 0 || h.x > s.W || h.y > s.H + 30;
      var sq = h.squash * 0.22, big = h === held ? 1.18 : 1;
      picture(out ? o : g, h.x + (out ? s.left : 0), h.y + (out ? s.top : 0) + sq * h.d * 0.3, h.d * big, h.t, h.a, 1 + sq, 1 - sq);
    });
    risers.forEach(function (r) {
      // A soft squash as the two become one, then a slow beat.
      var k = Math.min(1, r.age / 0.45), wobble = Math.sin(k * 9.4) * (1 - k) * 0.35;
      var size = r.d * (0.65 + 0.35 * k) * (1 + Math.sin(r.age * 11) * 0.04);
      var fold = r.last ? Math.max(0.08, Math.min(1, (1.7 - r.age) / 0.3)) : 1;
      picture(g, r.x, r.y, size, r.t, Math.sin(r.age * 4) * 0.12, (1 + wobble) * fold, 1 - wobble);
    });
    bits.forEach(function (m) {
      var z = m.size;
      g.save();
      g.translate(m.x, m.y);
      g.rotate(m.a);
      g.globalAlpha = Math.min(1, m.life * 3);
      g.fillStyle = COLOURS[m.t];
      g.beginPath();
      g.moveTo(0, z * 0.55);
      g.bezierCurveTo(-z * 0.95, -z * 0.1, -z * 0.45, -z * 0.75, 0, -z * 0.25);
      g.bezierCurveTo(z * 0.45, -z * 0.75, z * 0.95, -z * 0.1, 0, z * 0.55);
      g.fill();
      g.restore();
    });
    if (plane && plane.at >= 0) {
      o.fillStyle = '#ef5090';
      plane.trail.forEach(function (d) {
        o.globalAlpha = Math.max(0, Math.min(1, 2.4 - (plane.at - d.born), (4.3 - plane.at) / 0.8));
        o.beginPath();
        o.arc(d.x + s.left, d.y + s.top, 2.2, 0, TAU);
        o.fill();
      });
      o.globalAlpha = 1;
      if (plane.at < 3.6) {
        var u = plane.at / 3.6, p = path(u), q = path(u + 0.004);
        paper(p.x, p.y, Math.atan2(q.y - p.y, q.x - p.x), 0.3 + 1.1 * Math.min(1, plane.at / 0.3), plane.dir);
      }
    }
  }

  return {
    resize: lay,
    down: down,
    move: move,
    up: up,
    frame: function (dt) {
      var moving = step(dt);
      draw();
      return moving;
    }
  };
});
