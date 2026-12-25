// Falling snow, loaded by app.js while the christmas event runs (tmEvents). One fixed canvas, no layout cost, no input.
// Off for prefers-reduced-motion, paused while the tab is hidden, flake count capped by area.
// On the home page snow also lies on the hero's download box: a pointer moving through it rolls
// up a ball, which can be picked up, thrown and stacked into a snowman, and the snow grows back.
// A snowman left standing is given a scarf and a hat, and a ball thrown at him knocks the hat off.
(function () {
  var mq = window.matchMedia('(prefers-reduced-motion: reduce)');
  if (mq.matches || !window.requestAnimationFrame) return;

  var cv = document.createElement('canvas');
  cv.setAttribute('aria-hidden', 'true');
  cv.style.cssText = 'position:fixed;inset:0;width:100%;height:100%;pointer-events:none;z-index:2147483000;contain:strict';
  var ctx = cv.getContext('2d');
  if (!ctx) return;
  document.body.appendChild(cv);

  var w = 0, h = 0, flakes = [], raf = 0, last = 0, cap = null;
  function size() {
    var dpr = Math.min(1.5, window.devicePixelRatio || 1);
    w = window.innerWidth;
    h = window.innerHeight;
    cv.width = Math.round(w * dpr);
    cv.height = Math.round(h * dpr);
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    var n = Math.max(18, Math.min(70, Math.round(w * h / 22000)));
    while (flakes.length < n) flakes.push(make(true));
    flakes.length = n;
  }
  function make(anywhere) {
    return {
      x: Math.random() * w,
      y: anywhere ? Math.random() * h : -8,
      r: 1 + Math.random() * 2.2,
      v: 18 + Math.random() * 32,   // px per second
      p: Math.random() * 6.28,      // drift phase
      s: 0.4 + Math.random() * 0.8  // drift speed
    };
  }
  function frame(t) {
    raf = requestAnimationFrame(frame);
    var dt = Math.min(0.05, (t - (last || t)) / 1000);
    last = t;
    ctx.clearRect(0, 0, w, h);
    ctx.fillStyle = 'rgba(255,255,255,0.8)';
    ctx.strokeStyle = 'rgba(100,130,170,0.35)';
    ctx.lineWidth = 0.75;
    for (var i = 0; i < flakes.length; i++) {
      var f = flakes[i];
      f.y += f.v * dt;
      f.p += f.s * dt;
      var x = f.x + Math.sin(f.p) * 14;
      if (f.y > h + 8) { flakes[i] = f = make(false); f.x = Math.random() * w; }
      ctx.beginPath();
      ctx.arc(x, f.y, f.r, 0, 6.2832);
      ctx.fill();
      ctx.stroke();
    }
    if (cap) cap(dt);
  }

  // A slightly lumpy snowball, so its turning shows.
  function ball(c, b) {
    c.beginPath();
    for (var k = 0; k < 24; k++) {
      var a = k / 24 * 6.2832, r = b.r * (1 + 0.03 * Math.sin(a * 3 + 1) + 0.02 * Math.sin(a * 5));
      c.lineTo(b.x + Math.cos(a + b.a) * r, b.y + Math.sin(a + b.a) * r);
    }
    c.closePath();
    c.fillStyle = '#f4f7fa';
    c.strokeStyle = 'rgba(100,130,170,0.45)';
    c.lineWidth = 1;
    c.fill();
    c.stroke();
  }

  // The snow on the download box. It is a row of depths along the top edge, drawn in a canvas inside
  // the link so it scrolls with it. A ball lies on the box (balls, in the box's coordinates) or is in
  // the hand or the air (loose, in the window's, drawn on the page's canvas). A ball on a bigger one
  // makes a snowman, a bigger one crushes what it lands on into a heap, and a heap holds a ball fast.
  // Returns the step the frame loop runs.
  function snowCap(box) {
    var STEP = 3, TOP = 100, SIDE = 14, BOTTOM = 34, EDGE = 6, MAX_R = 17, HEAP = 14, DRESS = 60;
    var c = document.createElement('canvas'), g = c.getContext('2d'), area = box.parentNode;
    if (!g) return null;
    c.setAttribute('aria-hidden', 'true');
    c.style.cssText = 'position:absolute;pointer-events:none;max-width:none';
    box.style.position = 'relative';
    box.style.touchAction = 'pan-y pinch-zoom'; // a sideways swipe ploughs, an upright one scrolls
    box.draggable = false;
    box.appendChild(c);

    var W = 0, H = 0, n = 0, full = [], depth = [], rest = [], rising = [];
    var balls = [], loose = [], crumbs = [], shed = [], held = null, dirty = true, wait = 0, clock = 0;
    var px = null, movedAt = 0, pressed = false, near = false, played = 0, mouse = { x: 0, y: 0, at: -9 };

    function wave(x, a, b, d) { return Math.sin(x / a + 1) * 0.5 + Math.sin(x / b + 4) * 0.3 + Math.sin(x / d) * 0.2; }
    function cell(x) { return Math.max(0, Math.min(n - 1, Math.round(x / STEP))); }
    // How far the box's round end lies below its top edge at x.
    function surface(x) {
      var R = H / 2, e = Math.max(0, R - Math.max(0, Math.min(x, W - x)));
      return R - Math.sqrt(Math.max(0, R * R - e * e));
    }
    function measure() {
      var nw = box.offsetWidth, nh = box.offsetHeight;
      if (!nw || (nw === W && nh === H)) return;
      W = nw; H = nh; n = Math.floor(W / STEP) + 1;
      full = []; rest = []; rising = []; balls = []; loose = []; crumbs = []; shed = []; held = null;
      for (var i = 0; i < n; i++) {
        var x = i * STEP, e = Math.max(0, Math.min(1, (Math.min(x, W - x) - 7) / 20));
        e = e * (2 - e);
        full[i] = e * (9.5 + 3 * wave(x, 37, 19, 71));
        rest[i] = e * Math.max(0.4, 1.4 + 1.6 * wave(x, 11, 6, 23));
        rising[i] = 0;
      }
      depth = full.slice();
      var dpr = Math.min(2, window.devicePixelRatio || 1);
      c.width = Math.round((W + SIDE * 2) * dpr);
      c.height = Math.round((TOP + BOTTOM) * dpr);
      // Offsets count from inside the border, the depths from its outer edge.
      c.style.left = -SIDE - box.clientLeft + 'px';
      c.style.top = -TOP - box.clientTop + 'px';
      c.style.width = W + SIDE * 2 + 'px';
      c.style.height = TOP + BOTTOM + 'px';
      g.setTransform(dpr, 0, 0, dpr, SIDE * dpr, TOP * dpr);
      dirty = true;
    }

    function crumb(x, y, vx, vy) {
      if (crumbs.length < 40) crumbs.push({ x: x, y: y, vx: vx, vy: vy, r: 0.8 + Math.random() * 1.8 });
    }
    // Takes the loose snow between two points and returns how much there was.
    function dig(from, to, dir) {
      var a = Math.max(0, Math.ceil(Math.min(from, to) / STEP)), z = Math.min(n - 1, Math.floor(Math.max(from, to) / STEP)), got = 0;
      for (var i = a; i <= z; i++) {
        var take = depth[i] - rest[i];
        if (take <= 0.2) continue;
        depth[i] = rest[i];
        rising[i] = 0;
        got += take * STEP;
        if (take > 3 && Math.random() < 0.3) crumb(i * STEP, surface(i * STEP) - take, -dir * (10 + Math.random() * 50), -40 - Math.random() * 70);
      }
      return got;
    }
    function grow(b, mass) {
      b.mass += mass;
      b.r = Math.min(MAX_R, 2.5 + Math.sqrt(b.mass * 0.3 / Math.PI));
    }
    function roll(b, to) {
      var dir = to > b.x ? 1 : -1;
      grow(b, dig(b.x, to + dir * b.r * 0.5, dir));
      b.a += (to - b.x) / b.r;
      b.x = to;
    }
    // Turns an amount of snow into a heap around x.
    function heap(x, amount, r) {
      var s = r * 1.35, i;
      for (i = 0; i < n; i++) {
        var d = (i * STEP - x) / s;
        rising[i] += amount / (s * 2.5) * Math.exp(-d * d / 2) * Math.min(1, full[i] / 6);
      }
      for (i = 0; i < 16; i++) {
        var side = i % 2 ? 1 : -1;
        crumb(x + side * r * (0.5 + Math.random()), surface(x) - r * (0.6 + Math.random()), side * (30 + Math.random() * 110), -60 - Math.random() * 130);
      }
      dirty = true;
    }
    function size(b) { return Math.PI * b.r * b.r + (b.head ? size(b.head) : 0); }

    // How far a piece of clothing still hangs above its place while it is being put on.
    function above(b, late) {
      var u = Math.max(0, Math.min(1, (clock - b.dress - late) / 1.1));
      return { y: -34 * Math.pow(1 - u, 3), alpha: Math.min(1, u * 3), done: u === 1 };
    }
    function hatAt(b) { var t = b.head; return { x: t.x + b.look * t.r * 0.12, y: t.y - t.r * 0.72 }; }
    function hat(x, y, r, a, alpha) {
      g.save();
      g.globalAlpha = alpha;
      g.translate(x, y);
      g.rotate(a);
      // The pale edge keeps a dark hat visible on the dark page.
      g.strokeStyle = 'rgba(165,185,210,0.9)';
      g.fillStyle = '#343c4a';
      g.lineWidth = 1;
      g.lineJoin = 'round';
      g.beginPath();
      g.moveTo(-r * 0.62, 0);
      g.lineTo(-r * 0.7, -r * 1.05);
      g.lineTo(r * 0.7, -r * 1.05);
      g.lineTo(r * 0.62, 0);
      g.fill();
      g.stroke();
      g.fillStyle = '#d0473c';
      g.fillRect(-r * 0.65, -r * 0.4, r * 1.3, r * 0.3);
      g.fillStyle = '#343c4a';
      g.beginPath();
      g.ellipse(0, 0, r * 1.08, Math.max(1.4, r * 0.18), 0, 0, 6.2832);
      g.fill();
      g.stroke();
      g.restore();
    }
    function scarf(x, y, r, a, alpha) {
      var wide = Math.max(2.6, r * 0.36);
      g.save();
      g.globalAlpha = alpha;
      g.translate(x, y);
      g.rotate(a);
      g.lineCap = 'round';
      [['#8f2a25', 1.2], ['#d0473c', 0]].forEach(function (coat) {
        g.strokeStyle = coat[0];
        g.lineWidth = wide + coat[1];
        g.beginPath();
        g.moveTo(-r * 0.74, -r * 0.2);
        g.quadraticCurveTo(0, r * 0.34, r * 0.74, -r * 0.2);
        g.moveTo(r * 0.36, r * 0.08);
        g.lineTo(r * 0.62, r * 0.9);
        g.stroke();
      });
      g.strokeStyle = '#f4f7fa';
      g.lineCap = 'butt';
      g.lineWidth = wide;
      g.beginPath();
      g.moveTo(r * 0.52, r * 0.58);
      g.lineTo(r * 0.56, r * 0.71);
      g.stroke();
      g.restore();
    }
    // A snowman coming apart drops what he wears.
    function undress(b) {
      if (b.dress === undefined) return;
      var t = b.head, w = hatAt(b), o = b.off;
      shed.push({ hat: true, x: o ? o.x : w.x, y: o ? o.y : w.y + above(b, 0.35).y, r: t.r,
        a: o ? o.a : 0, vx: o ? 0 : -25, vy: o ? 0 : -50, va: o ? 0 : -2.5, t: 0 });
      shed.push({ x: t.x, y: t.y + t.r * 0.8 + above(b, 0).y, r: t.r, a: 0, vx: 30, vy: -30, va: 1.8, t: 0 });
      b.dress = b.off = undefined;
      dirty = true;
    }
    function tumble(k, dt) {
      k.t += dt;
      k.vy += 700 * dt;
      k.x = Math.max(EDGE + 6, Math.min(W - EDGE - 6, k.x + k.vx * dt));
      k.y += k.vy * dt;
      k.a += k.va * dt;
      var floor = surface(k.x) - depth[cell(k.x)];
      if (k.y < floor) return;
      k.y = floor;
      k.vy = k.vy > 60 ? -k.vy * 0.25 : 0;
      k.vx *= Math.exp(-6 * dt);
      // It settles leaning, on whichever side it was turning to.
      k.va = 0;
      k.a = Math.atan2(Math.sin(k.a), Math.cos(k.a));
      k.a += ((k.a < 0 ? -0.35 : 0.35) - k.a) * Math.min(1, dt * 10);
    }
    // The hat lies where it fell for a few seconds, then hops back over his head.
    function retrieve(b, dt) {
      var o = b.off;
      if (o.t < 3.2) { tumble(o, dt); o.from = null; return; }
      o.t += dt;
      if (!o.from) o.from = { x: o.x, y: o.y, a: o.a };
      var u = Math.min(1, (o.t - 3.2) / 1.1), e = u * u * (3 - 2 * u), to = hatAt(b);
      o.x = o.from.x + (to.x - o.from.x) * e;
      o.y = o.from.y + (to.y - o.from.y) * e - Math.sin(Math.PI * u) * 34;
      o.a = o.from.a * (1 - e);
      if (u === 1) b.off = undefined;
    }
    // A ball thrown at a dressed head takes the hat and bursts. One far bigger than the head
    // is not stopped by a hat.
    function knock(b, x, y, dt) {
      var dx = b.vx * dt, dy = b.vy * dt;
      for (var i = 0; i < balls.length; i++) {
        var o = balls[i], t = o.head;
        if (!t || o.off || o.dress === undefined || !above(o, 0.35).done || b.r > t.r * 1.5) continue;
        // The whole step is tried, so a fast ball cannot jump over him.
        var cx = t.x, cy = t.y - t.r * 0.3;
        var u = Math.max(0, Math.min(1, ((cx - x + dx) * dx + (cy - y + dy) * dy) / (dx * dx + dy * dy || 1)));
        if (Math.hypot(x - dx + dx * u - cx, y - dy + dy * u - cy) > t.r * 1.6 + b.r) continue;
        var side = b.vx < 0 ? -1 : 1, w = hatAt(o);
        o.off = { hat: true, x: w.x, y: w.y, r: t.r, a: 0, vx: side * 80, vy: -190, va: side * 9, t: 0 };
        for (var k = 0; k < 14; k++) {
          crumb(cx + (Math.random() - 0.5) * t.r, cy + (Math.random() - 0.5) * t.r, (Math.random() - 0.3 * side) * side * 140, -20 - Math.random() * 140);
        }
        dirty = true;
        return true;
      }
      return false;
    }

    // Where a ball coming down at x comes to rest, and on which ball.
    function support(x, r) {
      var on = null, y = surface(x) - depth[cell(x)] - r;
      balls.forEach(function (o) {
        var t = o.head || o, reach = r + t.r, dx = x - t.x;
        if (Math.abs(dx) > reach * 0.6) return;
        var top = t.y - Math.sqrt(reach * reach - dx * dx);
        if (top < y) { y = top; on = o; }
      });
      return { y: y, on: on };
    }
    function land(b, on) {
      var hard = b.vy > 850;
      if (on) {
        if (hard || on.head || b.r > on.r * (on.fixed ? 1.2 : 1.06)) {
          undress(on);
          balls.splice(balls.indexOf(on), 1);
          heap(on.x, size(b) + size(on), Math.max(b.r, on.r));
          return;
        }
        on.fixed = true;
        on.v = 0;
        on.head = b;
        on.born = clock;
        on.look = 0;
        b.x = on.x;
        b.y = on.y - (on.r + b.r) * 0.82;
        b.a = 0;
      } else {
        var d = depth[cell(b.x)];
        if (hard) { heap(b.x, size(b), b.r); return; }
        b.fixed = d > HEAP;
        b.v = b.fixed ? 0 : b.vx * 0.5;
        b.y = surface(b.x) - (b.fixed ? d - b.r * 0.35 : d * 0.8) - b.r;
        balls.push(b);
      }
      dirty = true;
    }

    function toss(b, q) {
      b.x += q.left;
      b.y += q.top;
      b.fixed = b.thrown = false;
      b.vx = b.vx || 0;
      b.vy = 0;
      loose.push(b);
      dirty = true;
    }
    function under(x, y, slack) {
      for (var i = balls.length - 1; i >= 0; i--) {
        var b = balls[i], t = b.head;
        if (t && Math.hypot(x - t.x, y - t.y) < t.r + slack) return { ball: b, head: true };
        if (Math.hypot(x - b.x, y - b.y) < b.r + slack) return { ball: b };
      }
      return null;
    }
    function onSnow(x, y) {
      if (x < 12 || x > W - 12) return false;
      var d = depth[cell(x)], top = surface(x);
      return d > 4 && y > top - d - 3 && y < top + 3;
    }
    function grab(e, q, x, y) {
      var touch = e.pointerType !== 'mouse', hit = under(x, y, touch ? 10 : 2), b;
      if (hit && hit.head) {
        undress(hit.ball);
        b = hit.ball.head;
        hit.ball.head = null;
      } else if (hit) {
        b = hit.ball;
        undress(b);
        balls.splice(balls.indexOf(b), 1);
        if (b.head) { toss(b.head, q); b.head = null; }
      } else if (!touch && onSnow(x, y)) {
        b = { x: x, y: y, r: 2.5, a: 0, v: 0, mass: 0 };
        grow(b, dig(x - 24, x + 24, 0));
      } else return;
      b.vx = 0;
      toss(b, q);
      held = b;
    }

    var shape = '';
    function cursor(name) {
      if (name === shape) return;
      shape = name;
      box.style.cursor = area.style.cursor = name;
      document.documentElement.style.cursor = name === 'grabbing' ? name : '';
    }
    function move(e) {
      var q = box.getBoundingClientRect(), x = e.clientX - q.left, y = e.clientY - q.top, was = px;
      mouse.x = e.clientX; mouse.y = e.clientY; mouse.at = clock;
      px = null;
      if (held) return;
      if (e.pointerType === 'mouse') cursor(under(x, y, 2) || onSnow(x, y) ? 'grab' : '');
      // Only low down does it plough: higher up it would push away the ball it is reaching for.
      if (y < -11 || y > H * 0.6 || x < -30 || x > W + 30) return;
      px = x;
      if (was === null || x === was) return;
      var dir = x > was ? 1 : -1, hit = null, gap = e.timeStamp - movedAt;
      var speed = gap > 100 ? dir * 60 : Math.max(-900, Math.min(900, (x - was) / Math.max(8, gap) * 1000));
      movedAt = e.timeStamp;
      balls.forEach(function (b) {
        if (!b.fixed && (b.x - was) * dir > 0 && (x - b.x) * dir > -b.r - 3) hit = b;
      });
      if (!hit && balls.length < 6 && depth[cell(was)] - rest[cell(was)] > 2) {
        hit = { x: was, y: 0, r: 2.5, a: 0, v: 0, mass: 0 };
        balls.push(hit);
      }
      if (hit) {
        roll(hit, x + dir * (hit.r + 2));
        hit.v = speed;
      } else dig(was, x, dir);
      if (pressed) played += Math.abs(x - was);
      dirty = true;
    }
    function release(e) {
      if (e.isPrimary === false) return;
      pressed = false;
      if (held) {
        held.thrown = Math.hypot(held.vx, held.vy) > 140;
        held = null;
        cursor('');
      }
    }

    window.addEventListener('pointermove', move, { passive: true });
    window.addEventListener('pointerdown', function (e) {
      px = null; played = 0;
      if (mq.matches || e.button || !e.isPrimary || !area.contains(e.target)) return;
      pressed = true;
      var q = box.getBoundingClientRect();
      near = Math.abs(e.clientY - q.top + 10) < 20;
      grab(e, q, e.clientX - q.left, e.clientY - q.top);
      move(e);
      if (held) { played = 99; if (e.pointerType === 'mouse') cursor('grabbing'); }
    }, { passive: true });
    window.addEventListener('pointerup', release);
    window.addEventListener('pointercancel', release);
    window.addEventListener('blur', release);
    // A held ball does not scroll the page, and a press by the snow selects no text.
    area.addEventListener('touchstart', function (e) { if (held) e.preventDefault(); }, { passive: false });
    document.addEventListener('selectstart', function (e) { if (held || (pressed && near)) e.preventDefault(); });
    // A press that played with the snow is not a download.
    window.addEventListener('click', function (e) {
      if (played > 12 && e.detail && area.contains(e.target)) { e.preventDefault(); e.stopImmediatePropagation(); }
      played = 0;
    }, true);
    if (window.ResizeObserver) new ResizeObserver(measure).observe(box);
    else { measure(); window.addEventListener('resize', measure, { passive: true }); }

    function twig(x, y, side, r, grown) {
      var ex = x + side * r * 0.75 * grown, ey = y - r * 0.35 * grown;
      g.moveTo(x, y); g.lineTo(ex, ey);
      g.lineTo(ex + side * r * 0.12, ey - r * 0.32 * grown);
      g.moveTo(ex, ey); g.lineTo(ex + side * r * 0.32 * grown, ey - r * 0.08);
    }
    function snowman(b) {
      var h = b.head, r = h.r, grown = Math.min(1, (clock - b.born) / 0.25), look = b.look;
      g.strokeStyle = '#8a6f5a';
      g.lineWidth = 1.8;
      g.lineCap = g.lineJoin = 'round';
      g.beginPath();
      twig(b.x - b.r * 0.85, b.y - b.r * 0.2, -1, b.r, grown);
      twig(b.x + b.r * 0.85, b.y - b.r * 0.2, 1, b.r, grown);
      g.stroke();
      ball(g, b);
      ball(g, h);
      var fx = h.x + look * r * 0.32, fy = h.y - r * 0.08;
      g.fillStyle = '#25282b';
      [-1, 1].forEach(function (side) {
        g.beginPath();
        g.arc(fx + side * r * 0.34, fy - r * 0.2, Math.max(1.1, r * 0.12) * grown, 0, 6.2832);
        g.fill();
      });
      g.fillStyle = '#e07a3f';
      g.beginPath();
      g.moveTo(fx - look * r * 0.05, fy);
      g.lineTo(fx + (look * 0.95 - 0.08) * r * grown, fy + r * (0.42 - 0.22 * Math.abs(look)) * grown);
      g.lineTo(fx + look * r * 0.05, fy + r * 0.24);
      g.lineTo(fx - r * 0.12, fy + r * 0.12);
      g.closePath();
      g.fill();
      if (b.dress === undefined) return;
      var on = above(b, 0), top = above(b, 0.35), w = hatAt(b);
      scarf(h.x + look * r * 0.12, h.y + r * 0.8 + on.y, r, 0, on.alpha);
      if (!b.off) hat(w.x, w.y + top.y, r, -0.08 + look * 0.06, top.alpha);
    }
    function draw() {
      var i, x;
      g.clearRect(-SIDE, -TOP, W + SIDE * 2, TOP + BOTTOM);
      balls.forEach(function (b) { if (b.head) snowman(b); else ball(g, b); });
      g.beginPath();
      for (i = 0; i < n; i++) { x = i * STEP; g.lineTo(x, surface(x) - depth[i]); }
      for (i = n - 1; i >= 0; i--) {
        x = i * STEP;
        g.lineTo(x, surface(x) + Math.min(1, depth[i] / 6) * (3 + 2 * wave(x, 29, 13, 47)));
      }
      g.closePath();
      var shade = g.createLinearGradient(0, -12, 0, 8);
      shade.addColorStop(0, '#ffffff');
      shade.addColorStop(1, '#dde6ef');
      g.fillStyle = shade;
      g.strokeStyle = 'rgba(100,130,170,0.45)';
      g.lineWidth = 1;
      g.fill();
      g.stroke();
      g.fillStyle = '#f4f7fa';
      crumbs.forEach(function (k) {
        g.beginPath();
        g.arc(k.x, k.y, k.r, 0, 6.2832);
        g.fill();
      });
      // Fallen clothes lie on top of the snow.
      balls.forEach(function (b) { if (b.off) hat(b.off.x, b.off.y, b.off.r, b.off.a, 1); });
      shed.forEach(function (k) {
        (k.hat ? hat : scarf)(k.x, k.y - (k.hat ? 0 : k.r * 0.3), k.r, k.a, Math.min(1, (3 - k.t) / 1.5));
      });
    }

    // Steps the balls in the hand and in the air.
    function fly(dt) {
      var q = box.getBoundingClientRect();
      for (var i = loose.length - 1; i >= 0; i--) {
        var b = loose[i], from = b.y - q.top;
        if (b === held) {
          // It trails the hand a little, and keeps that speed when let go.
          var pull = 1 - Math.exp(-14 * dt), step = Math.max(dt, 0.004);
          b.vx = Math.max(-1100, Math.min(1100, (mouse.x - b.x) * pull / step));
          b.vy = Math.max(-900, Math.min(700, (mouse.y - b.y) * pull / step));
          b.x += (mouse.x - b.x) * pull;
          b.y += (mouse.y - b.y) * pull;
          b.a += b.vx / b.r * 0.15 * dt;
        } else {
          b.vy += 1300 * dt;
          b.x += b.vx * dt;
          b.y += b.vy * dt;
          b.a += b.vx / b.r * dt;
        }
        var x = b.x - q.left, y = b.y - q.top;
        if (x > EDGE && x < W - EDGE) {
          var s = support(x, b.r);
          if (b !== held && b.thrown && knock(b, x, y, dt)) {
            loose.splice(i, 1);
            continue;
          }
          // From above it stops on the snow; one already lower passes in front of the box.
          if (y >= s.y && (from <= s.y + 4 || y < surface(x))) {
            if (b === held) { b.y = s.y + q.top; b.vy = 0; }
            else if (b.vy >= 0) {
              loose.splice(i, 1);
              b.x = x; b.y = s.y;
              land(b, s.on);
              continue;
            }
          }
        }
        if (b !== held && b.y > h + 40) loose.splice(i, 1);
        else ball(ctx, b);
      }
    }

    return function (dt) {
      if (!W) return;
      var i, b;
      clock += dt;
      if (loose.length) fly(dt);
      for (i = balls.length - 1; i >= 0; i--) {
        b = balls[i];
        if (b.head) {
          if (b.dress === undefined && clock - b.born >= DRESS) b.dress = clock;
          if (b.dress !== undefined && clock - b.dress < 1.6) dirty = true;
          // It watches the pointer, and glances about once that rests.
          var q = box.getBoundingClientRect();
          var want = clock - mouse.at < 2.5 ? Math.max(-1, Math.min(1, (mouse.x - q.left - b.x) / 120)) : Math.round(Math.sin(Math.floor(clock / 3) * 2.4));
          if (b.off) {
            // It looks left and right for its hat.
            want = Math.sin(b.off.t * 3.4) > 0 ? 1 : -1;
            retrieve(b, dt);
            dirty = true;
          }
          var turn = (want - b.look) * Math.min(1, dt * 7);
          if (Math.abs(turn) > 0.001 || clock - b.born < 0.4) { b.look += turn; dirty = true; }
        }
        if (b.fixed) continue;
        // The round ends are a slope: a ball that reaches one goes over by itself.
        b.v += (surface(b.x + 1) - surface(b.x - 1)) * 500 * dt;
        b.v *= Math.exp(-2.2 * dt);
        if (Math.abs(b.v) > 3) { roll(b, b.x + b.v * dt); dirty = true; }
        b.y = surface(b.x) - depth[cell(b.x)] * 0.8 - b.r;
        if (b.x < EDGE || b.x > W - EDGE) {
          balls.splice(i, 1);
          b.vx = (b.x < EDGE ? -1 : 1) * Math.max(70, Math.min(260, Math.abs(b.v)));
          toss(b, box.getBoundingClientRect());
        }
      }
      for (i = crumbs.length - 1; i >= 0; i--) {
        b = crumbs[i];
        b.vy += 500 * dt;
        b.x += b.vx * dt;
        b.y += b.vy * dt;
        if (b.y > surface(b.x)) crumbs.splice(i, 1);
        dirty = true;
      }
      for (i = shed.length - 1; i >= 0; i--) {
        tumble(shed[i], dt);
        if (shed[i].t > 3) shed.splice(i, 1);
        dirty = true;
      }
      var lift = Math.min(1, dt * 14);
      for (i = 0; i < n; i++) {
        if (rising[i] > 0.05) { depth[i] += rising[i] * lift; rising[i] -= rising[i] * lift; dirty = true; }
        // Snow steeper than it can stand slides down a little.
        var fall = i ? depth[i] - depth[i - 1] : 0;
        if (Math.abs(fall) > STEP * 1.7) {
          var slip = (Math.abs(fall) - STEP * 1.7) * 0.2 * (fall > 0 ? 1 : -1);
          depth[i] -= slip; depth[i - 1] += slip;
          if (Math.abs(slip) > 0.02) dirty = true;
        }
      }
      // Growing back takes about half a minute, so ten small steps a second are enough.
      wait += dt;
      if (wait > 0.1) {
        for (i = 0; i < n; i++) {
          if (depth[i] < full[i]) { depth[i] = Math.min(full[i], depth[i] + 0.35 * wait); dirty = true; }
        }
        wait = 0;
      }
      if (dirty) { dirty = false; draw(); }
    };
  }
  function start() { if (!raf) { last = 0; raf = requestAnimationFrame(frame); } }
  function stop() { if (raf) { cancelAnimationFrame(raf); raf = 0; } }
  function sync() { if (document.hidden || mq.matches) { stop(); if (mq.matches) { cv.remove(); if (capBox) capBox.querySelector('canvas').remove(); } } else start(); }

  size();
  var capBox = document.getElementById('hero-download');
  if (capBox) cap = snowCap(capBox);
  window.addEventListener('resize', size, { passive: true });
  document.addEventListener('visibilitychange', sync);
  mq.addEventListener('change', sync);
  sync();
})();
