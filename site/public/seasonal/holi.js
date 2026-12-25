// Holi on the download button. Small heaps of powder stand on its top edge: a pointer swept through
// them throws soft clouds and ploughs one colour into the next, a press scoops a handful that is
// thrown on release, and four colours mixed paint a rainbow along the bottom rim. A water balloon
// sits among the heaps; thrown at the button it washes everything off.
tmStage(function (s) {
  var COLOURS = ['#ec1e79', '#f5b400', '#2fae4a', '#1e90ff', '#ff6a13'], K = 5;
  var RAINBOW = [0, 4, 1, 2, 3];
  var STEP = 2, MAX = 30, PARTS = 360, WATER = '#38b6ff';
  var n = 0, amt, home, full, grain;
  var parts = [], stains = [], drops = [], met = {}, slot = Math.floor(Math.random() * 6);
  var hand = null, was = null, mouse = null, show = null, wash = null, ball = null;
  var washed = false, growing = false, sliding = false, wait = 0, pause = 0;

  var sprites = COLOURS.map(function (colour) {
    var c = document.createElement('canvas');
    c.width = c.height = 64;
    var g = c.getContext('2d'), f = g.createRadialGradient(32, 32, 0, 32, 32, 32);
    f.addColorStop(0, colour);
    f.addColorStop(0.45, colour + 'a0');
    f.addColorStop(1, colour + '00');
    g.fillStyle = f;
    g.fillRect(0, 0, 64, 64);
    return c;
  });

  function cell(x) { return Math.max(0, Math.min(n - 1, Math.round(x / STEP))); }
  function depth(i) { var j = i * K; return amt[j] + amt[j + 1] + amt[j + 2] + amt[j + 3] + amt[j + 4]; }
  function top(x) { return s.surface(x) - depth(cell(x)); }
  function inside(x) { return x > 8 && x < s.W - 8; }
  function rand(a, b) { return a + Math.random() * (b - a); }

  function resize() {
    // A swipe that starts just above the button sweeps too, so it must not pan the page sideways.
    s.link.parentNode.style.touchAction = 'pan-y pinch-zoom';
    n = Math.floor(s.W / STEP) + 1;
    amt = new Float32Array(n * K);
    home = new Uint8Array(n);
    full = new Float32Array(n);
    grain = [];
    parts = []; stains = []; drops = []; met = {};
    hand = show = wash = null;
    var edge = Math.max(14, s.H * 0.22), wide = (s.W - edge * 2) / 6;
    var half = Math.min(32, wide * 0.46), high = Math.min(26, half * 1.15);
    var k = 0;
    for (var h = 0; h < 6; h++) {
      var mid = edge + wide * (h + 0.5);
      if (h === slot) { ball = washed ? null : rest(mid); continue; }
      for (var i = cell(mid - half); i <= cell(mid + half); i++) {
        var d = Math.abs(i * STEP - mid) / half;
        if (d >= 1) continue;
        home[i] = k;
        full[i] = high * Math.pow(1 - d, 1.1) * (1 + 0.06 * Math.sin(i * 1.7));
        amt[i * K + k] = full[i];
      }
      k++;
    }
    for (var g = 0; g < n * 4; g++) grain.push({ x: rand(-1.4, 1.4), y: Math.random(), pick: Math.random(), light: Math.random() });
  }
  function rest(x) {
    return { home: x, x: x, y: s.surface(x) - 14, vx: 0, vy: 0, state: 'sit', squash: 0, speed: 0, tilt: 0, born: 1, away: 0 };
  }

  // Lays powder around x, spread over a few columns so it lands as a soft bump.
  function add(x, k, mass) {
    var at = cell(x), share = [0.1, 0.22, 0.36, 0.22, 0.1];
    for (var o = -2; o <= 2; o++) {
      var i = at + o;
      if (i < 0 || i >= n || !inside(i * STEP)) continue;
      var v = Math.min(mass * share[o + 2] / STEP, MAX - depth(i));
      if (v > 0) amt[i * K + k] += v;
      mixed(i);
    }
    sliding = true;
  }
  function mixed(i) {
    var found = [], k;
    for (k = 0; k < K; k++) if (amt[i * K + k] > 3.5) found.push(k);
    if (found.length > 1) found.forEach(function (c) { met[c] = true; });
  }
  function puff(x, y, k, vx, vy, mass, r) {
    if (parts.length >= PARTS) parts.shift();
    parts.push({ x: x, y: y, k: k, vx: vx, vy: vy, m: mass, r: r || rand(4, 7), grow: rand(13, 24) * (s.H < 64 ? 0.75 : 1), age: 0, life: rand(1.4, 2.7), seed: rand(0, 6.28) });
  }
  // A colour out of a mixture, as likely as its share of it.
  function choose(mix) {
    var all = 0, k;
    for (k = 0; k < K; k++) all += mix[k];
    var at = Math.random() * all;
    for (k = 0; k < K - 1; k++) if ((at -= mix[k]) <= 0) break;
    return k;
  }

  // The sweep: what lies between the last and the new pointer place is pushed ahead, mixing on the
  // way, and some of it goes up as a cloud.
  function plough(from, to, speed) {
    var dir = to > from ? 1 : -1, got = [0, 0, 0, 0, 0], all = 0, i, k;
    var a = cell(Math.min(from, to + dir * 6)), z = cell(Math.max(from, to + dir * 6));
    for (i = a; i <= z; i++) {
      for (k = 0; k < K; k++) {
        got[k] += amt[i * K + k];
        all += amt[i * K + k];
        amt[i * K + k] = 0;
      }
    }
    if (all < 0.5) return;
    var up = Math.min(0.3, Math.abs(to - from) / 500), flying = all * STEP * up;
    var count = Math.min(18, Math.ceil(flying / 6));
    for (i = 0; i < count; i++) {
      k = choose(got);
      puff(to + rand(-6, 10) * dir, s.surface(to) - rand(4, 18), k, dir * rand(20, 120) + speed * rand(0, 0.25), -rand(40, 190), flying / count);
    }
    // Ahead of the pointer it piles into a lumpy hump.
    var left = all * (1 - up), at = cell(to + dir * 8), step = 0;
    var peak = Math.min(22, Math.sqrt(left * STEP * 1.2) + 2), wide = Math.ceil(left * 1.57 / peak) + 1;
    while (left > 0.05) {
      i = at + dir * step;
      if (i < 0 || i >= n || !inside(i * STEP)) break;
      var want = step < wide ? peak * Math.sin(Math.PI * (step + 0.5) / wide) * (0.8 + grain[i * 4].y * 0.4) : 5;
      var room = Math.max(0, Math.min(left, want, MAX - depth(i)));
      for (k = 0; k < K; k++) amt[i * K + k] += got[k] / all * room;
      mixed(i);
      left -= room;
      step++;
    }
    // Off the end of the button it falls as dust.
    for (i = 0; left > 1 && i < 5; i++) {
      puff(dir > 0 ? s.W - 8 : 8, s.surface(8) - 6, choose(got), dir * rand(30, 120), -rand(10, 80), 0);
    }
    sliding = true;
  }

  function onHeap(p) {
    var d = depth(cell(p.x)), y = s.surface(p.x);
    return inside(p.x) && d > 5 && p.y > y - d - (p.touch ? 7 : 3) && p.y < y + (p.touch ? 3 : 1);
  }
  function onBall(p) {
    return ball && ball.state === 'sit' && ball.born >= 1 && Math.hypot(p.x - ball.x, p.y - ball.y) < (p.touch ? 18 : 14);
  }

  function down(p) {
    mouse = { x: p.x, y: p.y, vx: 0, vy: 0, at: performance.now(), touch: p.touch };
    was = null;
    if (onBall(p)) {
      ball.state = 'held';
      ball.squash = 0.25;
      s.cursor('grabbing');
      return true;
    }
    if (!onHeap(p)) return false;
    var mix = [0, 0, 0, 0, 0], mass = 0;
    for (var i = cell(p.x - 22); i <= cell(p.x + 22); i++) {
      var near = 0.85 * Math.max(0, 1 - Math.pow((i * STEP - p.x) / 24, 2));
      for (var k = 0; k < K; k++) {
        var v = amt[i * K + k] * near;
        amt[i * K + k] -= v;
        mix[k] += v;
        mass += v * STEP;
      }
    }
    hand = { mix: mix, mass: mass, x: p.x, y: p.y };
    for (var c = 0; c < 8; c++) puff(p.x + rand(-10, 10), s.surface(p.x) - rand(4, 12), choose(mix), rand(-70, 70), -rand(20, 100), 0);
    s.cursor('grabbing');
    sliding = true;
    return true;
  }

  function move(p) {
    var now = performance.now();
    if (mouse) {
      var dt = Math.max(8, now - mouse.at) / 1000;
      mouse.vx = mouse.vx * 0.4 + (p.x - mouse.x) / dt * 0.6;
      mouse.vy = mouse.vy * 0.4 + (p.y - mouse.y) / dt * 0.6;
      mouse.x = p.x; mouse.y = p.y; mouse.at = now; mouse.touch = p.touch;
    } else mouse = { x: p.x, y: p.y, vx: 0, vy: 0, at: now, touch: p.touch };
    if (hand || (ball && ball.state === 'held')) { was = null; return; }
    if (!p.touch) s.cursor(onBall(p) || onHeap(p) ? 'grab' : '');
    var from = was;
    was = null;
    // Only low and sideways does it plough, so coming down on a heap to grab it leaves it alone.
    if (p.y < (p.touch ? -24 : -15) || p.y > s.H * 0.45 || p.x < -30 || p.x > s.W + 30) return;
    was = { x: p.x, y: p.y, at: now };
    if (!from || now - from.at > 120) return;
    var dx = p.x - from.x, speed = dx / Math.max(8, now - from.at) * 1000;
    if (Math.abs(dx) < Math.abs(p.y - from.y) || Math.abs(speed) < 70) return;
    plough(from.x, p.x, Math.max(-700, Math.min(700, speed)));
  }

  function up(p) {
    var idle = !mouse || performance.now() - mouse.at > 90;
    var vx = idle ? 0 : mouse.vx, vy = idle ? 0 : mouse.vy;
    var quick = Math.hypot(vx, vy), slow = Math.min(1, 1500 / (quick || 1));
    vx *= slow; vy *= slow;
    if (hand) {
      var count = 60, gentle = quick < 130;
      for (var i = 0; i < count; i++) {
        var a = rand(0, 6.28), spread = Math.sqrt(Math.random()) * (gentle ? 150 : 90 + quick * 0.18), go = rand(0.45, 1.15);
        puff(hand.x + rand(-5, 5), hand.y + rand(-5, 5), choose(hand.mix),
          (gentle ? 0 : vx * go) + Math.cos(a) * spread, (gentle ? -190 : vy * go) + Math.sin(a) * spread,
          hand.mass / count, rand(4, 8));
      }
      hand = null;
    }
    if (ball && ball.state === 'held') {
      ball.state = 'air';
      ball.away = 0;
      // Let go without a swing it hops, so that a click bursts it too.
      ball.vx = quick < 130 ? (s.W / 2 - ball.x) * 0.4 : vx;
      ball.vy = quick < 130 ? -330 : vy;
    }
    mouse = was = null;
    s.cursor('');
  }

  function burst(x, y, onButton) {
    for (var i = 0; i < 46; i++) {
      var a = rand(0, 6.28), v = rand(60, 360);
      drops.push({ x: x, y: y, vx: Math.cos(a) * v, vy: Math.sin(a) * v * 0.7 - 110, r: rand(1.6, 3.8), age: 0, life: rand(0.6, 1.3), colour: WATER });
    }
    drops.push({ x: x, y: y, ring: true, age: 0, life: 0.45 });
    if (onButton) {
      washed = true;
      wash = { x: x, r: 14, age: 0 };
      ball = null;
      met = {};
      pause = 2.2;
    } else {
      ball = rest(ball.home);
      ball.born = -2.5;
    }
  }

  function flyBall(dt) {
    var b = ball;
    if (b.born < 1) b.born += dt * (b.born < 0 ? 1 : 3);
    if (b.state === 'held' && mouse) {
      var pull = 1 - Math.exp(-18 * dt), lift = mouse.touch ? 26 : 4;
      var dx = (mouse.x - b.x) * pull, dy = (mouse.y - lift - b.y) * pull;
      b.x += dx; b.y += dy;
      b.vx = dx / Math.max(dt, 0.004); b.vy = dy / Math.max(dt, 0.004);
    } else if (b.state === 'air') {
      b.away += dt;
      b.vy += 1100 * dt;
      var from = b.y;
      b.x += b.vx * dt;
      b.y += b.vy * dt;
      var hit = s.surface(b.x) - 9;
      // It bursts coming down on the edge, or thrown at the button from below or the side.
      var onTop = b.vy > 0 && b.away > 0.12 && b.x > -6 && b.x < s.W + 6 && b.y >= hit && from <= hit + 12;
      var inFace = b.away > 0.12 && b.x > 0 && b.x < s.W && b.y > hit + 12 && b.y < s.H;
      if (onTop || inFace) return burst(b.x, b.y, true);
      var px = b.x + s.left, py = b.y + s.top;
      // The window's sides turn it back, so a hard throw on a narrow screen is not wasted.
      if ((px < 10 && b.vx < 0) || (px > s.w - 10 && b.vx > 0)) b.vx *= -0.6;
      if (py > s.h - 8 || b.away > 4) return burst(b.x, b.y, false);
    }
    // A full skin: it stretches with speed and shivers back.
    var v = b.state === 'sit' ? 0 : Math.hypot(b.vx, b.vy);
    b.speed += (-(b.squash - Math.min(0.28, v / 2600)) * 420 - b.speed * 7) * dt;
    b.squash += b.speed * dt;
    var lean = b.state === 'sit' ? 0 : Math.max(-0.6, Math.min(0.6, b.vx / 900));
    b.tilt += (lean - b.tilt) * Math.min(1, dt * 9);
    return b.state !== 'sit' || b.born < 1 || Math.abs(b.speed) + Math.abs(b.squash) + Math.abs(b.tilt) > 0.02;
  }

  // Heaps grow back and strays drift off, in ten small steps a second.
  function regrow(step) {
    growing = false;
    for (var i = 0; i < n; i++) {
      var h = home[i], k;
      for (k = 0; k < K; k++) {
        var j = i * K + k, want = k === h ? full[i] : 0;
        if (amt[j] > want) amt[j] = Math.max(want, amt[j] - step * 0.55);
        else if (amt[j] < want && depth(i) < MAX) amt[j] = Math.min(want, amt[j] + step * 1.1);
        if (Math.abs(amt[j] - want) > 0.01) growing = true;
      }
    }
  }
  // Powder steeper than it can stand slides down.
  function slide() {
    var limit = STEP * 1.5;
    sliding = false;
    for (var i = 1; i < n; i++) {
      var fall = depth(i) - depth(i - 1);
      if (Math.abs(fall) <= limit) continue;
      var hi = fall > 0 ? i : i - 1, lo = fall > 0 ? i - 1 : i;
      if (!inside(lo * STEP)) continue;
      var part = (Math.abs(fall) - limit) * 0.3 / depth(hi);
      for (var k = 0; k < K; k++) {
        var v = amt[hi * K + k] * part;
        amt[hi * K + k] -= v;
        amt[lo * K + k] += v;
      }
      if (part > 0.004) sliding = true;
    }
  }

  function step(dt) {
    var i, p;
    var drag = Math.exp(-2.8 * dt);
    for (i = parts.length - 1; i >= 0; i--) {
      p = parts[i];
      p.age += dt;
      p.vx *= drag;
      p.vy = p.vy * drag + 190 * dt;
      var from = p.y;
      p.x += (p.vx + Math.sin(p.seed + p.age * 4) * 9) * dt;
      p.y += p.vy * dt;
      p.r += (p.grow - p.r) * Math.min(1, dt * 2.6);
      if (p.vy > 0 && inside(p.x)) {
        var floor = top(p.x);
        if (from <= floor && p.y > floor && Math.random() < 0.7) {
          if (p.m) add(p.x, p.k, p.m * 0.9);
          if (stains.length > 90) stains.shift();
          stains.push({ x: p.x, y: s.surface(p.x) + rand(0, 6), r: rand(6, 13), k: p.k, a: 0.34 });
          p.age = Math.max(p.age, p.life - 0.25);
          p.m = 0;
          p.vx *= 0.2; p.vy = 4;
        }
      }
      if (p.age >= p.life) parts.splice(i, 1);
    }
    for (i = stains.length - 1; i >= 0; i--) if ((stains[i].a -= dt * 0.085) <= 0) stains.splice(i, 1);
    for (i = drops.length - 1; i >= 0; i--) {
      p = drops[i];
      p.age += dt;
      if (!p.ring) {
        p.vy += (p.run ? 90 : 800) * dt;
        p.x += p.vx * dt;
        p.y += p.vy * dt;
      }
      if (p.age >= p.life) drops.splice(i, 1);
    }
    if (wash) {
      wash.age += dt;
      wash.r += 520 * dt;
      for (i = 0; i < n; i++) {
        var x = i * STEP;
        if (Math.abs(x - wash.x) > wash.r || depth(i) < 0.1) continue;
        if (i % 4 === 0) {
          var mix = amt.subarray(i * K, i * K + K);
          drops.push({ x: x, y: s.surface(x) + 1, vx: 0, vy: rand(5, 40), r: rand(1.6, 2.8), age: 0, life: rand(0.5, 1.1), colour: COLOURS[choose(mix)], run: true });
        }
        for (var k = 0; k < K; k++) amt[i * K + k] = 0;
        growing = true;
      }
      stains = stains.filter(function (t) { return Math.abs(t.x - wash.x) > wash.r; });
      parts = parts.filter(function (t) { return Math.abs(t.x - wash.x) > wash.r || t.y > s.H; });
      if (wash.age > 1.4) wash = null;
    }
    if (!show && Object.keys(met).length >= 4) show = { age: 0, popped: 0 };
    if (show) {
      show.age += dt;
      // Each colour pops up in turn along the edge as the rainbow runs under it.
      while (show.popped < K && show.age > show.popped * 0.22) {
        var at = s.W * (0.14 + 0.18 * show.popped);
        for (i = 0; i < 12; i++) puff(at + rand(-6, 6), s.surface(at) - 8, RAINBOW[show.popped], rand(-110, 110), -rand(60, 220), 0, rand(3, 6));
        show.popped++;
      }
      if (show.age > 6) { show = null; met = {}; }
    }
    if (pause > 0) pause -= dt;
    else {
      wait += dt;
      if (wait > 0.1) { regrow(wait); wait = 0; }
    }
    if (sliding) slide();
  }

  function heaps(g) {
    var i, k, x, d, from = -1;
    for (i = 0; i <= n; i++) {
      d = i < n ? depth(i) : 0;
      if (d > 0.25) { if (from < 0) from = i; continue; }
      if (from >= 0) heap(g, Math.max(0, from - 1), Math.min(n - 1, i));
      from = -1;
    }
    for (i = 0; i < n; i++) {
      d = depth(i);
      if (d < 0.25) continue;
      var mix = amt.subarray(i * K, i * K + K);
      for (k = 0; k < Math.min(3, Math.ceil(d / 6)); k++) {
        var q = grain[i * 4 + k], c = 0, at = q.pick * d;
        while (c < K - 1 && (at -= mix[c]) > 0) c++;
        x = i * STEP + q.x;
        g.fillStyle = COLOURS[c];
        g.fillRect(x - 0.8, s.surface(x) - q.y * (d + 1.5) - 0.8, 1.7, 1.7);
        if (q.light > 0.72) {
          g.fillStyle = 'rgba(255,255,255,0.45)';
          g.fillRect(x, s.surface(x) - q.y * d, 1, 1);
        }
      }
    }
    // Loose grains lie scattered at the foot of each heap.
    for (i = 3; i < n; i += 3) {
      d = depth(i);
      if (d < 0.25 || d > 4) continue;
      var near = amt.subarray(i * K, i * K + K), most = 0;
      for (k = 1; k < K; k++) if (near[k] > near[most]) most = k;
      g.fillStyle = COLOURS[most];
      g.fillRect(i * STEP + grain[i * 4].x * 3, s.surface(i * STEP) - grain[i * 4].y * 2.5, 1.6, 1.6);
    }
  }
  function heap(g, a, z) {
    var i, k, x, span = Math.max(STEP, (z - a) * STEP);
    var fill = g.createLinearGradient(a * STEP, 0, a * STEP + span, 0);
    for (i = a; i <= z; i++) {
      var d = depth(i) || depth(i > a ? i - 1 : i + 1), r = 0, gr = 0, b = 0, sum = 0;
      for (k = 0; k < K; k++) {
        var w = amt[i * K + k] * amt[i * K + k], hex = parseInt(COLOURS[k].slice(1), 16);
        sum += w;
        r += w * (hex >> 16); gr += w * (hex >> 8 & 255); b += w * (hex & 255);
      }
      if (sum && d) fill.addColorStop((i - a) * STEP / span, 'rgb(' + Math.round(r / sum) + ',' + Math.round(gr / sum) + ',' + Math.round(b / sum) + ')');
    }
    g.beginPath();
    for (i = a; i <= z; i++) { x = i * STEP; g.lineTo(x, s.surface(x) - depth(i) - (depth(i) > 1 ? grain[i * 4 + 3].y * 0.9 : 0)); }
    for (i = z; i >= a; i--) { x = i * STEP; g.lineTo(x, s.surface(x) + Math.min(2, depth(i) / 3)); }
    g.closePath();
    g.fillStyle = fill;
    g.fill();
    var shade = g.createLinearGradient(0, -24, 0, 4);
    shade.addColorStop(0, 'rgba(255,255,255,0.38)');
    shade.addColorStop(0.55, 'rgba(255,255,255,0)');
    shade.addColorStop(1, 'rgba(60,0,40,0.2)');
    g.fillStyle = shade;
    g.fill();
  }

  function face(g) {
    var r = s.H / 2;
    g.beginPath();
    g.arc(r, r, r, Math.PI / 2, Math.PI * 1.5);
    g.arc(s.W - r, r, r, -Math.PI / 2, Math.PI / 2);
    g.closePath();
  }
  function rainbow(g) {
    var run = Math.min(1, show.age / 1.3), end = 4 + (s.W - 8) * (run * run * (3 - 2 * run));
    g.globalAlpha = Math.min(1, (6 - show.age) / 1.2);
    g.lineCap = 'round';
    g.lineWidth = 2.6;
    for (var b = 0; b < K; b++) {
      g.strokeStyle = COLOURS[RAINBOW[b]];
      g.beginPath();
      for (var x = 4; x <= end; x += 3) g.lineTo(x, s.H - s.surface(x) - 1 + b * 2.2);
      g.stroke();
    }
    g.globalAlpha = 1;
  }

  function drawBall(g) {
    var b = ball, size = s.H < 64 ? 33 : 38, img = s.art('holi-balloon', size);
    if (!img || b.born <= 0) return;
    var grown = Math.min(1, b.born), sq = b.squash;
    g.save();
    // It turns and squashes about its knot, which stays on the edge.
    g.translate(s.left + b.x, s.top + b.y + 14);
    g.rotate(b.tilt);
    g.scale(grown * (1 - sq * 0.7), grown * (1 + sq));
    g.drawImage(img, -size / 2, 3 - size, size, size);
    g.restore();
  }

  function draw() {
    var g = s.box, page = s.page, i, p;
    if (stains.length) {
      g.save();
      face(g);
      g.clip();
      stains.forEach(function (t) {
        g.globalAlpha = Math.min(0.26, t.a);
        g.drawImage(sprites[t.k], t.x - t.r * 1.5, t.y - t.r * 0.6, t.r * 3, t.r * 1.2);
      });
      g.restore();
    }
    if (show) rainbow(g);
    heaps(g);
    for (i = 0; i < parts.length; i++) {
      p = parts[i];
      var fade = Math.min(1, (p.life - p.age) / (p.life * 0.65));
      // Over the words it thins out, so they stay readable.
      var words = p.y + p.r * 0.4 > 14 && p.y < s.H && p.x > 0 && p.x < s.W;
      page.globalAlpha = fade * (words ? 0.14 : 0.52);
      page.drawImage(sprites[p.k], s.left + p.x - p.r, s.top + p.y - p.r, p.r * 2, p.r * 2);
      page.globalAlpha = fade * (words ? 0.3 : 0.95);
      page.fillStyle = COLOURS[p.k];
      var sx = Math.cos(p.seed + p.age) * p.r * 0.5, sy = Math.sin(p.seed * 2 + p.age) * p.r * 0.5;
      page.fillRect(s.left + p.x + sx, s.top + p.y + sy, 1.6, 1.6);
      page.fillRect(s.left + p.x - sy, s.top + p.y + sx, 1.3, 1.3);
    }
    page.globalAlpha = 1;
    if (hand) {
      var x = s.left + hand.x, y = s.top + hand.y;
      for (i = 0; i < 26; i++) {
        var q = grain[i * 4], c = 0, at = q.pick * (hand.mix[0] + hand.mix[1] + hand.mix[2] + hand.mix[3] + hand.mix[4]);
        while (c < K - 1 && (at -= hand.mix[c]) > 0) c++;
        var gx = x + q.x * 7, gy = y + (q.y - 0.5) * 11 * (1.2 - Math.abs(q.x) / 2);
        page.drawImage(sprites[c], gx - 7, gy - 7, 14, 14);
        page.fillStyle = COLOURS[c];
        page.fillRect(gx - 1, gy - 1, 2, 2);
        page.fillRect(x + q.x * 12, y + q.y * 18 - 8, 1.6, 1.6);
      }
    }
    if (ball) drawBall(page);
    for (i = 0; i < drops.length; i++) {
      p = drops[i];
      var left = 1 - p.age / p.life, dx = s.left + p.x, dy = s.top + p.y;
      if (p.ring) {
        page.globalAlpha = left * 0.8;
        page.strokeStyle = WATER;
        page.lineWidth = 3 * left;
        page.beginPath();
        page.ellipse(dx, dy, 10 + p.age * 130, 5 + p.age * 60, 0, 0, 6.2832);
        page.stroke();
        continue;
      }
      // A teardrop: a round head with a tail drawn out behind the way it goes.
      var v = Math.hypot(p.vx, p.vy) || 1, ux = p.vx / v, uy = p.run ? 1 : p.vy / v;
      var tail = p.r * (p.run ? 4 : 1.6 + Math.min(2.4, v / 180));
      page.globalAlpha = Math.min(1, left * 2) * (p.run ? 0.42 : 0.92);
      page.fillStyle = p.colour;
      page.beginPath();
      page.moveTo(dx - ux * tail, dy - uy * tail);
      page.arc(dx, dy, p.r, Math.atan2(uy, ux) - Math.PI / 2, Math.atan2(uy, ux) + Math.PI / 2);
      page.closePath();
      page.fill();
      if (!p.run) {
        page.fillStyle = '#e8f7ff';
        page.fillRect(dx - 1, dy - 1, 1.6, 1.6);
      }
    }
    page.globalAlpha = 1;
  }

  function frame(dt) {
    var alive = false;
    if (hand && mouse) {
      hand.x += (mouse.x - hand.x) * Math.min(1, dt * 22);
      hand.y += (mouse.y - (mouse.touch ? 28 : 0) - hand.y) * Math.min(1, dt * 22);
    }
    if (ball) alive = flyBall(dt);
    step(dt);
    draw();
    return !!(alive || hand || show || wash || parts.length || stains.length || drops.length || growing || sliding || pause > 0);
  }

  return { resize: resize, frame: frame, down: down, move: move, up: up };
});
