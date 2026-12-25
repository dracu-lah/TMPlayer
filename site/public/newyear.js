// Fireworks, loaded by app.js while the newyear event runs (tmEvents). No layout cost, no sound.
// Off for prefers-reduced-motion, paused while the tab is hidden, at most two bursts a second.
// On the home page a quiet show plays behind the hero text, and small rockets stand on the hero's
// download box: a pointer passing one lights its fuse, a press and pull aims it like a slingshot,
// and lighting them all in one sweep writes the year. At midnight any open page gets a finale.
(function () {
  var mq = window.matchMedia('(prefers-reduced-motion: reduce)');
  if (mq.matches || !window.requestAnimationFrame) return;
  var night = window.matchMedia('(prefers-color-scheme: dark)'), root = document.documentElement;

  // GAP is over half a second, so no second holds a third burst (WCAG 2.3.1), queued ones included.
  var GAP = 0.51, FUSE = 0.8, SWEEP = 1.5, FINALE = 6;
  var clock = 0, lastBurst = -9, raf = 0, last = 0, off = false;

  function makeCanvas(css) {
    var c = document.createElement('canvas');
    c.setAttribute('aria-hidden', 'true');
    c.style.cssText = 'pointer-events:none;max-width:none;' + css;
    return c;
  }
  var cv = makeCanvas('position:fixed;inset:0;width:100%;height:100%;z-index:2147483000;contain:strict');
  var ctx = cv.getContext('2d');
  if (!ctx) return;
  document.body.appendChild(cv);

  // The page canvas works in page coordinates, so what it draws scrolls with the page.
  var front = { g: ctx, rockets: [], sparks: [], w: 0, h: 0 };
  function size() {
    var dpr = Math.min(1.5, window.devicePixelRatio || 1);
    front.w = window.innerWidth;
    front.h = window.innerHeight;
    cv.width = Math.round(front.w * dpr);
    cv.height = Math.round(front.h * dpr);
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    wake();
  }

  function dark() {
    var t = root.getAttribute('data-theme');
    return t ? t === 'dark' : night.matches;
  }
  // Brand blue, white and gold. White and gold vanish on the pale ground, so light uses deeper ones.
  function colour(i) { return (dark() ? ['#79d0f5', '#ffffff', '#ffd36b'] : ['#00677f', '#4a55b0', '#b06a00'])[i % 3]; }
  function year() {
    var d = new Date();
    return d.getFullYear() + (d.getMonth() === 0 && d.getDate() <= 2 ? 0 : 1);
  }

  function launch(layer, x, y, vx, vy, hue, life) {
    layer.rockets.push({ x: x, y: y, vx: vx, vy: vy, hue: hue, age: 0, life: life });
    wake();
  }
  function burst(layer, x, y, hue, scale) {
    lastBurst = clock;
    for (var i = 0; i < 60 && layer.sparks.length < 900; i++) {
      var a = i / 60 * 6.2832 + Math.random() * 0.2;
      var v = (i % 3 ? 120 + Math.random() * 30 : 40 + Math.random() * 60) * scale;
      var max = 1 + Math.random() * 0.6;
      layer.sparks.push({ x: x, y: y, vx: Math.cos(a) * v, vy: Math.sin(a) * v, age: 0, max: max, hue: i % 9 ? hue : hue + 1 });
    }
  }

  // Steps and draws one canvas's rockets and sparks. ox and oy take its coordinates to the canvas's.
  function step(layer, dt, ox, oy) {
    var g = layer.g, i, r, s;
    g.lineCap = 'round';
    for (i = 0; i < layer.rockets.length; i++) {
      r = layer.rockets[i];
      r.age += dt;
      var sx = r.x - ox, sy = r.y - oy;
      var due = r.age > r.life || r.vy > -60 || (sy < 60 && r.vy < 0) || sx < 24 || sx > layer.w - 24;
      if (due) {
        if (clock - lastBurst >= GAP) {
          layer.rockets.splice(i--, 1);
          burst(layer, r.x, r.y, r.hue, layer === front ? 1 : 0.85);
          continue;
        }
        // Its turn has not come: it hangs where it is, still burning.
        var slow = Math.exp(-7 * dt);
        r.vx *= slow;
        r.vy = Math.min(-61, r.vy * slow);
      } else r.vy += 300 * dt;
      r.x += r.vx * dt;
      r.y += r.vy * dt;
      if (Math.random() < dt * 40) {
        layer.sparks.push({ x: r.x, y: r.y, vx: (Math.random() - 0.5) * 30, vy: 20 + Math.random() * 40, age: 0, max: 0.35, hue: 2 });
      }
      rocket(g, r.x - ox, r.y - oy, Math.atan2(r.vx, -r.vy), r.hue, 1, false);
    }
    g.lineWidth = dark() ? 2 : 2.4;
    for (i = layer.sparks.length - 1; i >= 0; i--) {
      s = layer.sparks[i];
      s.age += dt;
      if (s.age >= s.max) { layer.sparks.splice(i, 1); continue; }
      var drag = Math.exp(-1.7 * dt);
      s.vx *= drag;
      s.vy = s.vy * drag + 80 * dt;
      s.x += s.vx * dt;
      s.y += s.vy * dt;
      g.globalAlpha = Math.min(1, (1 - s.age / s.max) * 1.8);
      g.strokeStyle = colour(s.hue);
      g.beginPath();
      g.moveTo(s.x - ox - s.vx * 0.05, s.y - oy - s.vy * 0.05);
      g.lineTo(s.x - ox, s.y - oy);
      g.stroke();
    }
    g.globalAlpha = 1;
  }

  // A firework rocket, 20 px from the foot of its stick to the tip of its nose, turned by a about
  // its foot. burning draws the flame at the foot of the body.
  function rocket(g, x, y, a, hue, grown, fuse) {
    var dim = dark(), line = dim ? 'rgba(0,0,0,0.55)' : 'rgba(20,35,50,0.75)';
    g.save();
    g.translate(x, y);
    g.rotate(a);
    g.scale(grown, grown);
    g.lineJoin = g.lineCap = 'round';
    g.strokeStyle = dim ? '#b79a78' : '#8a6a48';
    g.lineWidth = 1.6;
    g.beginPath();
    g.moveTo(-2.5, 0);
    g.lineTo(-2.5, -6);
    g.stroke();
    g.lineWidth = 1;
    g.strokeStyle = line;
    g.fillStyle = colour(hue + 2);
    g.beginPath(); // fins
    g.moveTo(-4.5, -10); g.lineTo(-8.5, -3); g.lineTo(-4.5, -4.5);
    g.moveTo(4.5, -10); g.lineTo(8.5, -3); g.lineTo(4.5, -4.5);
    g.fill();
    g.stroke();
    g.fillStyle = hue % 3 === 1 ? (dim ? '#f2f4f5' : '#ffffff') : colour(hue);
    g.beginPath();
    g.rect(-4.5, -13, 9, 9);
    g.fill();
    g.stroke();
    g.fillStyle = colour(hue % 3 === 2 ? 0 : 2);
    g.fillRect(-4, -10, 8, 2.8);
    g.beginPath(); // nose
    g.moveTo(-6, -13); g.quadraticCurveTo(-3.5, -18, 0, -20.5); g.quadraticCurveTo(3.5, -18, 6, -13);
    g.closePath();
    g.fillStyle = colour(hue % 3 === 1 ? 0 : hue + 2);
    g.fill();
    g.stroke();
    if (fuse !== false) {
      g.strokeStyle = dim ? '#d8d0c4' : '#5b4a38';
      g.beginPath();
      g.moveTo(1, -4);
      g.quadraticCurveTo(3, 0, 7, -1);
      g.stroke();
    }
    if (fuse === true) {
      g.strokeStyle = colour(2);
      g.lineWidth = 1.7;
      g.beginPath();
      for (var k = 0; k < 5; k++) {
        var q = Math.random() * 6.2832, l = 3.5 + Math.random() * 3.5;
        g.moveTo(7, -1);
        g.lineTo(7 + Math.cos(q) * l, -1 + Math.sin(q) * l);
      }
      g.stroke();
    }
    g.restore();
  }

  // The year in sparks: dots of a 5 by 7 figure, thrown out from the middle, held, then let fall.
  var FIGURES = ['0e11131519110e', '040c040404040e', '0e11010204081f', '1f02040201110e', '02060a121f0202',
    '1f101e0101110e', '0608101e11110e', '1f010204080808', '0e11110e11110e', '0e11110f01020c'];
  var written = null;
  // x and y are the middle, in page coordinates.
  function write(x, y, gap) {
    var text = String(year()), dots = [], cols = text.length * 6 - 1;
    for (var i = 0; i < text.length; i++) {
      for (var row = 0; row < 7; row++) {
        var bits = parseInt(FIGURES[+text[i]].substr(row * 2, 2), 16);
        for (var col = 0; col < 5; col++) {
          if (bits & (16 >> col)) dots.push({ x: (i * 6 + col - (cols - 1) / 2) * gap, y: (row - 3) * gap, hue: i % 2 ? 0 : 2, p: Math.random() * 6.28 });
        }
      }
    }
    written = { x: x, y: y, gap: gap, w: cols * gap, dots: dots, age: 0 };
    lastBurst = clock;
    wake();
  }
  function drawYear(dt, ox, oy) {
    var y = written;
    y.age += dt;
    if (y.age > 4) { written = null; return; }
    var out = 1 - Math.pow(1 - Math.min(1, y.age / 0.6), 3), fade = Math.min(1, (4 - y.age) / 1.1);
    var fall = Math.max(0, y.age - 2.9), x = y.x - ox, mid = y.y - oy;
    // A soft patch of the page's own ground, so the figures read over the words behind them.
    var ground = dark() ? '12,14,16' : '246,250,253';
    ctx.save();
    ctx.translate(x, mid);
    ctx.scale(1, 0.52);
    var shade = ctx.createRadialGradient(0, 0, 0, 0, 0, y.w * 0.8);
    shade.addColorStop(0, 'rgba(' + ground + ',0.96)');
    shade.addColorStop(0.65, 'rgba(' + ground + ',0.88)');
    shade.addColorStop(1, 'rgba(' + ground + ',0)');
    ctx.globalAlpha = Math.min(out, fade);
    ctx.fillStyle = shade;
    ctx.fillRect(-y.w, -y.w, y.w * 2, y.w * 2);
    ctx.restore();
    y.dots.forEach(function (d) {
      ctx.globalAlpha = fade * (0.82 + 0.18 * Math.sin(y.age * 9 + d.p));
      ctx.fillStyle = colour(d.hue);
      ctx.beginPath();
      ctx.arc(x + d.x * out + Math.sin(d.p) * fall * 12, mid + d.y * out + fall * fall * (30 + 10 * d.p), y.gap * 0.36, 0, 6.2832);
      ctx.fill();
    });
    ctx.globalAlpha = 1;
  }

  // The rockets on the download box stand in a canvas inside the link, so they scroll with it. One
  // in the hand or in the air is drawn on the page's canvas.
  function makeRow(box) {
    var TOP = 32, LOW = 6, PULL = 90;
    var c = makeCanvas('position:absolute'), g = c.getContext('2d'), area = box.parentNode;
    if (!g) return null;
    box.style.position = 'relative';
    box.draggable = false;
    box.appendChild(c);

    var W = 0, H = 0, slots = [], held = null, dirty = true, pressed = false, near = false, played = false;
    var was = null, swept = [], sweptAt = -9, wrote = false, wanted = false;

    // How far the box's round end lies below its top edge at x.
    function surface(x) {
      var R = H / 2, e = Math.max(0, R - Math.max(0, Math.min(x, W - x)));
      return R - Math.sqrt(Math.max(0, R * R - e * e));
    }
    function measure() {
      var nw = box.offsetWidth, nh = box.offsetHeight;
      if (!nw || (nw === W && nh === H)) return;
      W = nw; H = nh;
      var n = Math.max(4, Math.min(7, Math.round(W / 70))), from = Math.min(H / 2, W / 6);
      slots = [];
      for (var i = 0; i < n; i++) {
        var x = from + (W - from * 2) * i / (n - 1);
        slots.push({ x: x, y: surface(x) + 1, a: (i % 2 ? 1 : -1) * 0.09, hue: i, gone: 0, lit: 0, grown: 1 });
      }
      held = null;
      swept = [];
      var dpr = Math.min(2, window.devicePixelRatio || 1);
      c.width = Math.round(W * dpr);
      c.height = Math.round((TOP + H / 2) * dpr);
      // Offsets count from inside the border, the rockets from its outer edge.
      c.style.left = -box.clientLeft + 'px';
      c.style.top = -TOP - box.clientTop + 'px';
      c.style.width = W + 'px';
      c.style.height = TOP + H / 2 + 'px';
      g.setTransform(dpr, 0, 0, dpr, 0, TOP * dpr);
      dirty = true;
      wake();
    }

    function spot(x, y, slack, low) {
      for (var i = 0; i < slots.length; i++) {
        var s = slots[i];
        if (!s.gone && Math.abs(x - s.x) <= slack && y >= s.y - 23 && y <= Math.min(low, s.y + LOW)) return s;
      }
      return null;
    }
    // Counts a rocket towards a sweep of the whole row.
    function count(s) {
      if (clock - sweptAt > SWEEP) swept = [];
      sweptAt = clock;
      if (swept.indexOf(s) < 0) swept.push(s);
      if (!wrote && swept.length === slots.length) wrote = wanted = true;
    }
    function light(s) {
      if (s.lit || s.gone || s.grown < 1) return;
      s.lit = FUSE;
      count(s);
      dirty = true;
      wake();
    }
    function leave(s) {
      s.gone = 4 + Math.random() * 2;
      s.lit = 0;
      dirty = true;
    }
    function fire(s) {
      var q = box.getBoundingClientRect();
      launch(front, q.left + window.scrollX + s.x, q.top + window.scrollY + s.y,
        (Math.random() - 0.5) * 120 + (s.x - W / 2) * 0.35, -430 - Math.random() * 90, s.hue, 2);
      leave(s);
    }
    // Where the held rocket's foot is, and the way it will go.
    function aim() {
      var dx = held.px - held.x0, dy = held.py - held.y0, d = Math.hypot(dx, dy), k = d > PULL ? PULL / d : 1;
      return { dx: dx * k, dy: dy * k, d: Math.min(d, PULL) };
    }

    var shape = '';
    function cursor(name) {
      if (name === shape) return;
      shape = name;
      box.style.cursor = area.style.cursor = name;
      root.style.cursor = name === 'grabbing' ? name : '';
    }
    function move(e) {
      if (held) {
        if (e.pointerId !== held.id) return;
        held.px = e.clientX; held.py = e.clientY;
        if (Math.hypot(held.px - held.x0, held.py - held.y0) > 12) played = true;
        return;
      }
      if (e.pointerType !== 'mouse') return;
      var q = box.getBoundingClientRect(), x = e.clientX - q.left, y = e.clientY - q.top, from = was;
      was = { x: x, y: y };
      cursor(spot(x, y, 8, H) ? 'grab' : '');
      if (e.buttons || !from) return;
      // A quick pointer skips pixels, so the way it came is walked too.
      var steps = Math.min(120, Math.ceil(Math.hypot(x - from.x, y - from.y) / 4)) || 1;
      for (var i = 1; i <= steps; i++) {
        var s = spot(from.x + (x - from.x) * i / steps, from.y + (y - from.y) * i / steps, 7, H);
        if (s) light(s);
      }
    }
    function down(e) {
      played = false;
      if (e.button || !e.isPrimary || !area.contains(e.target)) return;
      pressed = true;
      var q = box.getBoundingClientRect(), x = e.clientX - q.left, y = e.clientY - q.top, mouse = e.pointerType === 'mouse';
      near = y > -34 && y < 12;
      // A finger takes a rocket only above the box, so a tap on the box itself still downloads.
      var s = spot(x, y, mouse ? 9 : 16, mouse ? H : -1);
      if (!s) return;
      held = { s: s, id: e.pointerId, x0: e.clientX, y0: e.clientY, px: e.clientX, py: e.clientY, above: y < 0 };
      s.lit = 0;
      dirty = true;
      if (mouse) { played = true; cursor('grabbing'); }
      wake();
    }
    function release(e) {
      pressed = false;
      if (!held || (e && e.pointerId !== undefined && e.pointerId !== held.id)) return;
      var s = held.s, p = aim();
      cursor('');
      if (e && e.type === 'pointerup') {
        count(s);
        if (p.d < 8) fire(s);
        else {
          var q = box.getBoundingClientRect();
          launch(front, q.left + window.scrollX + s.x + p.dx, q.top + window.scrollY + s.y + p.dy,
            -p.dx * 7, Math.min(-120, -p.dy * 8), s.hue, 0.5 + p.d / 110);
          leave(s);
        }
      }
      held = null;
      dirty = true;
      wake();
    }

    window.addEventListener('pointermove', move, { passive: true });
    window.addEventListener('pointerdown', down, { passive: true });
    window.addEventListener('pointerup', release);
    window.addEventListener('pointercancel', release);
    window.addEventListener('blur', function () { release(); });
    // A held rocket does not scroll the page, and a press by the rockets selects no text.
    area.addEventListener('touchstart', function (e) { if (held && held.above) e.preventDefault(); }, { passive: false });
    document.addEventListener('selectstart', function (e) { if (held || (pressed && near)) e.preventDefault(); });
    // A press that played with a rocket is not a download.
    window.addEventListener('click', function (e) {
      if (played && e.detail && area.contains(e.target)) { e.preventDefault(); e.stopImmediatePropagation(); }
      played = false;
    }, true);
    if (window.ResizeObserver) new ResizeObserver(measure).observe(box);
    else { measure(); window.addEventListener('resize', measure, { passive: true }); }

    function draw() {
      g.clearRect(0, -TOP, W, TOP + H / 2);
      slots.forEach(function (s) {
        if (!s.gone && !(held && held.s === s)) rocket(g, s.x, s.y, s.a, s.hue, s.grown, s.lit ? true : undefined);
      });
    }
    function drawHeld() {
      var q = box.getBoundingClientRect(), s = held.s, p = aim();
      var x = q.left + s.x, y = q.top + s.y, hx = x + p.dx, hy = y + p.dy;
      var a = p.d < 8 ? s.a : Math.atan2(-p.dx, Math.max(p.dy, 15));
      if (p.d >= 8) {
        ctx.strokeStyle = colour(2);
        ctx.lineWidth = 1.5;
        ctx.beginPath();
        ctx.moveTo(x - 9, y - 6);
        ctx.lineTo(hx + Math.sin(a) * 8, hy - Math.cos(a) * 8);
        ctx.lineTo(x + 9, y - 6);
        ctx.stroke();
        ctx.fillStyle = colour(0);
        for (var i = 1; i <= 5; i++) {
          var t = i * 0.055;
          ctx.globalAlpha = 1 - i * 0.15;
          ctx.beginPath();
          ctx.arc(hx - p.dx * 7 * t, hy + Math.min(-120, -p.dy * 8) * t + 150 * t * t - 20, 2.2, 0, 6.2832);
          ctx.fill();
        }
        ctx.globalAlpha = 1;
      }
      rocket(ctx, hx, hy, a, s.hue, 1.15, true);
    }

    return {
      redraw: function () { dirty = true; },
      // Returns true while anything on the box is moving or about to.
      step: function (dt) {
        var busy = false;
        slots.forEach(function (s) {
          if (s.gone) {
            busy = true;
            s.gone = Math.max(0, s.gone - dt);
            if (!s.gone) { s.grown = 0.1; dirty = true; }
          } else if (s.grown < 1) {
            busy = dirty = true;
            s.grown = Math.min(1, s.grown + dt * 4);
          } else if (s.lit) {
            busy = dirty = true;
            s.lit -= dt;
            if (s.lit <= 0) fire(s);
          }
        });
        if (dirty) { dirty = false; draw(); }
        if (held) { busy = true; drawHeld(); }
        // The year follows the sweep's own rockets, once they are all gone.
        if (wanted) {
          busy = true;
          var lit = slots.some(function (s) { return s.lit; });
          if (!lit && !held && !front.rockets.length && clock - lastBurst >= GAP) {
            var q = box.getBoundingClientRect(), gap = Math.min(10, (front.w - 48) / 23);
            wanted = false;
            write(q.left + window.scrollX + q.width / 2, window.scrollY + Math.max(gap * 5, q.top - 130), gap);
          }
        }
        return busy;
      }
    };
  }

  // The show behind the hero's words: a rocket every few seconds, two in the air at most, on its own
  // canvas under the text, only while the hero is on screen.
  function makeSky(hero) {
    var text = hero.querySelector('.hero-inner'), wrap = text && text.parentNode.parentNode;
    var c = makeCanvas('position:absolute;left:0;top:0;width:100%'), g = c.getContext('2d');
    if (!text || !g) return null;
    var layer = { g: g, rockets: [], sparks: [], w: 0, h: 0 };
    var x0 = 0, x1 = 0, timer = 0, seen = true, turn = 0;
    wrap.style.position = 'relative';
    wrap.style.zIndex = '1';
    hero.insertBefore(c, hero.firstChild);

    function measure() {
      var h = hero.getBoundingClientRect(), t = text.getBoundingClientRect();
      var dpr = Math.min(1.5, window.devicePixelRatio || 1);
      layer.w = hero.clientWidth;
      layer.h = Math.min(hero.clientHeight, Math.round(t.bottom - h.top));
      x0 = t.left - h.left;
      x1 = t.right - h.left;
      c.width = Math.round(layer.w * dpr);
      c.height = Math.round(layer.h * dpr);
      c.style.height = layer.h + 'px';
      g.setTransform(dpr, 0, 0, dpr, 0, 0);
      wake();
    }
    function fire() {
      if (layer.rockets.length < 2) {
        var x = x0 + (x1 - x0) * (0.15 + Math.random() * 0.7);
        var rise = layer.h * (0.45 + Math.random() * 0.3);
        launch(layer, x, layer.h, (Math.random() - 0.5) * 60, -Math.sqrt(600 * rise), turn++, 3);
      }
    }
    function plan(wait) {
      clearTimeout(timer);
      timer = 0;
      if (off || document.hidden || !seen) return;
      timer = setTimeout(function () { fire(); plan(3000 + Math.random() * 2000); }, wait);
    }
    if (window.ResizeObserver) new ResizeObserver(measure).observe(hero);
    else measure();
    if (window.IntersectionObserver) {
      new IntersectionObserver(function (entries) {
        seen = entries[entries.length - 1].isIntersecting;
        plan(1200);
        wake();
      }).observe(c);
    }
    plan(1200);

    return {
      remove: function () { clearTimeout(timer); c.remove(); },
      pause: function () { plan(1200); },
      step: function (dt) {
        if (!seen || (!layer.rockets.length && !layer.sparks.length && !layer.dirty)) return false;
        g.clearRect(0, 0, layer.w, layer.h);
        step(layer, dt, 0, 0);
        // One more frame after the last spark, to clear it.
        layer.dirty = layer.rockets.length > 0 || layer.sparks.length > 0;
        return layer.dirty;
      }
    };
  }

  // Once, if the page is open as the old year turns: six seconds over the whole window.
  var finale = null, midnight = 0, alarm = 0;
  function watch() {
    clearTimeout(alarm);
    if (!midnight || off || document.hidden) return;
    var left = midnight - Date.now();
    // A timer can sleep with the machine, so it never waits longer than a minute.
    if (left > 0) { alarm = setTimeout(watch, Math.min(60000, left)); return; }
    midnight = 0;
    if (left > -600000) { finale = { age: 0, next: 0.6, n: 0, year: true }; wake(); }
  }
  function show(dt) {
    var f = finale, x = window.scrollX, y = window.scrollY;
    f.age += dt;
    if (f.year && f.age > 0.1 && clock - lastBurst >= GAP) {
      f.year = false;
      var gap = Math.min(18, (front.w - 40) / 23);
      write(x + front.w / 2, y + front.h * 0.42, gap);
    }
    if (f.age > f.next) {
      f.next += 0.55;
      var at = [0.18, 0.82, 0.34, 0.68, 0.1, 0.9][f.n % 6] * front.w;
      launch(front, x + at, y + front.h, (Math.random() - 0.5) * 80, -Math.sqrt(600 * front.h * (0.55 + Math.random() * 0.25)), f.n++, 3);
    }
    if (f.age > FINALE - 1) finale = null;
  }

  var hero = document.getElementById('showcase'), box = document.getElementById('hero-download');
  var row = null, sky = null, clear = true;

  function frame(t) {
    raf = requestAnimationFrame(frame);
    var dt = last ? Math.min(0.05, Math.max(0, (t - last) / 1000)) : 0.016;
    last = t;
    clock += dt;
    var busy = false;
    // The page canvas is cleared only while it has, or has just had, something on it.
    if (!clear) ctx.clearRect(0, 0, front.w, front.h);
    if (finale) show(dt);
    if (row) busy = row.step(dt);
    if (front.rockets.length || front.sparks.length) step(front, dt, window.scrollX, window.scrollY);
    if (written) drawYear(dt, window.scrollX, window.scrollY);
    var drawn = busy || !!(finale || written || front.rockets.length || front.sparks.length);
    clear = !drawn;
    if (sky && sky.step(dt)) drawn = true;
    if (!drawn) stop();
  }
  function wake() { if (!raf && !off && !document.hidden) { last = 0; raf = requestAnimationFrame(frame); } }
  function stop() { if (raf) { cancelAnimationFrame(raf); raf = 0; } }

  function sync() {
    if (mq.matches) {
      off = true;
      stop();
      clearTimeout(alarm);
      cv.remove();
      if (sky) sky.remove();
      if (box && box.querySelector('canvas')) box.querySelector('canvas').remove();
      return;
    }
    if (off) return;
    if (document.hidden) stop();
    if (sky) sky.pause();
    watch();
    wake();
  }
  function repaint() { if (row) row.redraw(); wake(); }

  size();
  if (box) row = makeRow(box);
  if (hero) sky = makeSky(hero);
  var now = new Date();
  if (now.getMonth() === 11 && now.getDate() === 31) midnight = new Date(now.getFullYear() + 1, 0, 1).getTime();
  window.addEventListener('resize', size, { passive: true });
  window.addEventListener('scroll', function () { if (front.rockets.length || front.sparks.length || written) wake(); }, { passive: true });
  document.addEventListener('visibilitychange', sync);
  mq.addEventListener('change', sync);
  night.addEventListener('change', repaint);
  if (window.MutationObserver) new MutationObserver(repaint).observe(root, { attributes: true, attributeFilter: ['data-theme'] });
  watch();
  wake();
})();
