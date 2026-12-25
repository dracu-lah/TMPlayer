// Diwali: a row of clay lamps on the download button. The first burns from the start and the
// pointer lights the others; a flame held by the pointer is carried from wick to wick. All lit,
// sparkler fountains rise at both ends and a rangoli draws itself above.
tmStage(function (s) {
  var TAU = Math.PI * 2, FINISH = 6, GOLD = ['#ffb300', '#ff8a00', '#e8890c'];
  var lamps = [], bits = [], size = 40, hand = null, press = null, finish = -1;
  var now = 0, timer = 0, mouse = { x: -99, y: -99, at: 0 }, shape = '';

  function clock() { return window.performance.now() / 1000; }
  function cursor(name) {
    if (name === shape) return;
    shape = name;
    s.cursor(name);
    document.documentElement.style.cursor = name === 'grabbing' ? name : '';
  }

  function sprite(rgb, r) {
    var c = document.createElement('canvas'), g = c.getContext('2d');
    c.width = c.height = r * 2;
    var fill = g.createRadialGradient(r, r, 0, r, r, r);
    fill.addColorStop(0, 'rgba(' + rgb + ',1)');
    fill.addColorStop(0.45, 'rgba(' + rgb + ',0.35)');
    fill.addColorStop(1, 'rgba(' + rgb + ',0)');
    g.fillStyle = fill;
    g.fillRect(0, 0, r * 2, r * 2);
    return c;
  }
  var warm = sprite('255,150,30', 64), bright = sprite('255,205,90', 32);
  function glow(c, pic, x, y, rx, ry, alpha) {
    c.globalAlpha = alpha;
    c.drawImage(pic, x - rx, y - ry, rx * 2, ry * 2);
    c.globalAlpha = 1;
  }

  function place() {
    var n = s.W >= 440 ? 7 : 5, was = lamps, inset = s.W >= 440 ? 34 : 29;
    size = s.W >= 440 ? 42 : 37;
    lamps = [];
    for (var i = 0; i < n; i++) {
      var x = inset + (s.W - inset * 2) * i / (n - 1), flip = i > (n - 1) / 2;
      var base = s.surface(x) + 4, k = size / 128, old = was[i];
      lamps.push({
        x: x, base: base, flip: flip,
        wx: x + (flip ? -1 : 1) * 37 * k, wy: base - 45 * k,
        lit: old ? old.lit : i === 0, grow: old ? old.grow : i === 0 ? 1 : 0,
        lean: 0, lv: 0, phase: i * 2.3 + 1
      });
    }
    bits = [];
    hand = press = null;
    // A narrower box can drop the last dark lamps.
    if (finish < 0 && lamps.every(function (l) { return l.lit; })) finish = 0;
  }

  function spark(x, y, vx, vy, life, fall, r) {
    if (bits.length < 420) bits.push({ x: x, y: y, vx: vx, vy: vy, t: 0, life: life, fall: fall, r: r, c: GOLD[Math.random() * 3 | 0] });
  }
  function light(l) {
    if (l.lit) return;
    l.lit = true;
    l.grow = 0.01;
    for (var i = 0; i < 12; i++) {
      var a = -Math.PI * (0.05 + Math.random() * 0.9), v = 30 + Math.random() * 80;
      spark(l.wx + s.left, l.wy + s.top - 3, Math.cos(a) * v, Math.sin(a) * v, 0.3 + Math.random() * 0.35, 160, 1.3);
    }
    if (finish < 0 && lamps.every(function (o) { return o.lit; })) finish = 0;
  }
  // A wick catches from a flame or a passing pointer anywhere over its lamp's mouth.
  function touchWicks(x, y, reach) {
    if (finish >= 0) return;
    lamps.forEach(function (l) {
      if (!l.lit && Math.abs(x - l.wx) < reach && y > l.wy - reach - 8 && y < l.wy + reach * 0.6) light(l);
    });
  }
  function under(p) {
    var side = p.touch ? 21 : 18;
    for (var i = 0; i < lamps.length; i++) {
      var l = lamps[i];
      if (Math.abs(p.x - l.x) < side && p.y > l.wy - (p.touch ? 24 : 20) && p.y < s.surface(l.x) + 6) return l;
    }
    return null;
  }
  function carried() {
    // A finger would hide the flame, so it rides above it.
    return { x: mouse.x, y: mouse.y - (hand.touch ? 34 : 0) };
  }
  function take() {
    hand = { touch: press.touch, lean: 0, lv: 0, trail: 0 };
    press = null;
    cursor('grabbing');
  }

  // One teardrop of fire, its round foot at (0, 0) and its tip pushed sideways by bend.
  function drop(c, w, h, bend, colour) {
    c.beginPath();
    c.moveTo(bend, -h);
    c.bezierCurveTo(bend * 0.6 + w * 0.25, -h * 0.68, w, -h * 0.42, w, -h * 0.2);
    c.bezierCurveTo(w, h * 0.12, -w, h * 0.12, -w, -h * 0.2);
    c.bezierCurveTo(-w, -h * 0.42, bend * 0.6 - w * 0.25, -h * 0.68, bend, -h);
    c.fillStyle = colour;
    c.fill();
  }
  function flame(c, x, y, k, lean, phase) {
    var flick = Math.sin(now * 11 + phase) * 0.5 + Math.sin(now * 17.3 + phase * 2) * 0.3 + Math.sin(now * 5.1 + phase) * 0.2;
    var h = 18 * k * (1 + flick * 0.09) * (1 - Math.min(0.3, Math.abs(lean) / 60)), w = 5.6 * k * (1 - flick * 0.06);
    var bend = lean * k + Math.sin(now * 7 + phase) * 0.9 * k;
    glow(c, warm, x + bend * 0.3, y - h * 0.4, 20 * k, 20 * k, 0.42 + flick * 0.04);
    c.save();
    c.translate(x, y);
    drop(c, w, h, bend, '#e8500e');
    c.translate(0, -0.6 * k);
    drop(c, w * 0.76, h * 0.78, bend * 0.75, '#ff9d0a');
    drop(c, w * 0.5, h * 0.55, bend * 0.5, '#ffd83d');
    drop(c, w * 0.26, h * 0.32, bend * 0.3, '#fffbe6');
    c.fillStyle = 'rgba(70,110,255,0.55)';
    c.beginPath();
    c.ellipse(0, 0, w * 0.4, 1.3 * k, 0, 0, TAU);
    c.fill();
    c.restore();
  }
  function sway(f, dt) {
    f.lv = Math.max(-220, Math.min(220, f.lv + (-f.lean * 90 - f.lv * 9) * dt));
    f.lean = Math.max(-13, Math.min(13, f.lean + f.lv * dt));
  }

  function fountains(dt) {
    var power = Math.min(1, finish / 0.4) * Math.min(1, Math.max(0, (3 - finish) / 0.6));
    if (power <= 0) return;
    [4, s.W - 4].forEach(function (x, side) {
      var y = s.surface(x) + 8, out = side ? 1 : -1;
      for (var n = Math.floor(power * 130 * dt + Math.random()); n > 0; n--) {
        var v = 120 + Math.random() * 120;
        spark(s.left + x, s.top + y, out * 14 + (Math.random() - 0.5) * 90, -v, 0.55 + Math.random() * 0.6, 230, 1 + Math.random());
      }
      glow(s.page, bright, s.left + x, s.top + y, 22, 22, 0.75 * power);
    });
  }
  function drawBits(dt) {
    var c = s.page;
    c.lineCap = 'round';
    for (var i = bits.length - 1; i >= 0; i--) {
      var b = bits[i];
      b.t += dt;
      if (b.t > b.life) { bits.splice(i, 1); continue; }
      b.vy += b.fall * dt;
      b.x += b.vx * dt;
      b.y += b.vy * dt;
      var fade = Math.min(1, (1 - b.t / b.life) * 2);
      c.globalAlpha = fade;
      c.strokeStyle = b.c;
      c.lineWidth = b.r * 1.5;
      c.beginPath();
      c.moveTo(b.x - b.vx * 0.04, b.y - b.vy * 0.04);
      c.lineTo(b.x, b.y);
      c.stroke();
      c.fillStyle = '#ffe9a3';
      c.beginPath();
      c.arc(b.x, b.y, b.r * 0.55, 0, TAU);
      c.fill();
    }
    c.globalAlpha = 1;
  }

  // The rangoli: each stroke is drawn eight times round the centre at once, led by a point of light.
  var strokes = [
    { from: 0, colour: '#e0246f', width: 2.4, path: petal(0.3, 1, 0.34, 0) },
    { from: 0.25, colour: '#f28a00', width: 2, path: petal(0.3, 0.74, 0.19, 0) },
    { from: 0.45, colour: '#0f9f8c', width: 2.2, path: petal(0.34, 0.8, 0.2, 0.5) },
    { from: 0.65, colour: '#7a4be0', width: 1.8, path: function (u) { var a = u / 8 * TAU, r = 1.04 + 0.13 * Math.sin(u * Math.PI); return [Math.sin(a) * r, -Math.cos(a) * r]; } },
    { from: 0.15, colour: '#e8890c', width: 2, path: function (u) { var a = u / 8 * TAU; return [Math.sin(a) * 0.3, -Math.cos(a) * 0.3]; } }
  ];
  // A petal from radius a to radius b, half wide at its middle, turned by part of an eighth.
  function petal(a, b, wide, turn) {
    return function (u) {
      var side = u < 0.5 ? 1 : -1, v = u < 0.5 ? u * 2 : 2 - u * 2, t = turn / 8 * TAU;
      var x = Math.sin(v * Math.PI) * wide * side * (0.4 + 0.6 * v), y = -(a + (b - a) * v);
      return [x * Math.cos(t) - y * Math.sin(t), x * Math.sin(t) + y * Math.cos(t)];
    };
  }
  function rangoli() {
    var t = finish - 2.2;
    if (t < 0) return;
    var c = s.page, R = Math.max(40, Math.min(46, s.W * 0.11));
    var cx = s.left + s.W / 2, cy = s.top - R * 1.17 - 22;
    var fade = Math.min(1, Math.max(0, (FINISH - finish) / 0.9));
    var gather = Math.min(1, t / 0.8), ease = 1 - Math.pow(1 - gather, 3);
    c.lineCap = c.lineJoin = 'round';
    glow(c, warm, cx, cy, R * 1.7, R * 1.7, 0.2 * fade * ease);
    // The dots it is drawn on fly in from the lamps.
    for (var i = 0; i < 25; i++) {
      var ring = i === 0 ? 0 : i < 9 ? 0.54 : 0.92, a = (i % 8 + (i > 16 ? 0.5 : 0)) / 8 * TAU;
      if (i > 8 && i < 17) ring = 1.27;
      var l = lamps[i % lamps.length];
      var x = s.left + l.wx + (cx + Math.sin(a) * ring * R - s.left - l.wx) * ease;
      var y = s.top + l.wy + (cy - Math.cos(a) * ring * R - s.top - l.wy) * ease;
      glow(c, bright, x, y, 7, 7, 0.8 * fade);
      c.globalAlpha = fade;
      c.fillStyle = '#f29100';
      c.beginPath();
      c.arc(x, y, i ? 1.8 : 3.4, 0, TAU);
      c.fill();
    }
    strokes.forEach(function (st) {
      var done = Math.min(1, (t - 0.6 - st.from) / 1.3);
      if (done <= 0) return;
      for (var k = 0; k < 8; k++) {
        var turn = k / 8 * TAU, cos = Math.cos(turn) * R, sin = Math.sin(turn) * R, x = 0, y = 0;
        c.beginPath();
        for (var j = 0; j <= 28; j++) {
          var p = st.path(done * j / 28);
          x = cx + p[0] * cos - p[1] * sin;
          y = cy + p[0] * sin + p[1] * cos;
          c.lineTo(x, y);
        }
        c.strokeStyle = st.colour;
        c.globalAlpha = 0.18 * fade;
        c.lineWidth = st.width * 3;
        c.stroke();
        c.globalAlpha = fade;
        c.lineWidth = st.width;
        c.stroke();
        if (done < 1) glow(c, bright, x, y, 8, 8, 1);
      }
      c.globalAlpha = 1;
    });
    c.globalAlpha = 1;
  }

  function frame() {
    var t = clock(), dt = Math.min(0.1, t - (now || t)), c = s.box, busy = false;
    now = t;
    clearTimeout(timer);
    if (press && t - press.at > 0.18) take();
    if (finish >= 0) {
      finish += dt;
      if (finish >= FINISH) {
        finish = -1;
        lamps.forEach(function (l, i) { if (i) l.lit = false; });
      }
    }

    // Light pooled on the button's top edge, kept above the words.
    c.save();
    c.beginPath();
    var r = s.H / 2;
    c.moveTo(r, 0);
    c.arc(s.W - r, r, r, -Math.PI / 2, Math.PI / 2);
    c.arc(r, r, r, Math.PI / 2, Math.PI * 1.5);
    c.clip();
    lamps.forEach(function (l) {
      if (l.grow > 0) glow(c, warm, l.x, l.base - 2, 46, 22, l.grow * (0.3 + 0.03 * Math.sin(now * 9 + l.phase)));
    });
    c.restore();

    var pic = s.art('diwali-lamp', size);
    lamps.forEach(function (l) {
      var goal = l.lit ? 1 : 0;
      if (l.grow !== goal) {
        l.grow += (goal - l.grow) * Math.min(1, dt * (l.lit ? 9 : 5));
        if (Math.abs(goal - l.grow) < 0.02) l.grow = goal;
        busy = true;
      }
      sway(l, dt);
      if (Math.abs(l.lean) > 0.15 || Math.abs(l.lv) > 2) busy = true;
      if (l.grow > 0) glow(c, warm, l.x, l.base - 6, size * 0.62, size * 0.4, 0.45 * l.grow);
      if (pic) {
        c.save();
        c.translate(l.x, l.base);
        if (l.flip) c.scale(-1, 1);
        c.drawImage(pic, -55 * size / 128, -125 * size / 128, size, size);
        c.restore();
      }
      if (l.grow > 0) {
        // The catch flares a little over its size before it settles.
        flame(c, l.wx, l.wy, l.grow * 1.14 * (1 + (l.lit ? Math.sin(l.grow * Math.PI) * 0.45 : 0)), l.lean, l.phase);
      } else {
        c.strokeStyle = '#4a2a18';
        c.lineWidth = 2;
        c.lineCap = 'round';
        c.beginPath();
        c.moveTo(l.wx, l.wy + 1);
        c.lineTo(l.wx + (l.flip ? -1.5 : 1.5), l.wy - 3.5);
        c.stroke();
      }
    });

    if (hand) {
      var q = carried();
      busy = true;
      sway(hand, dt);
      hand.trail += dt * 45;
      for (; hand.trail > 1; hand.trail--) {
        spark(s.left + q.x + (Math.random() - 0.5) * 6, s.top + q.y - 6, (Math.random() - 0.5) * 24, -10 - Math.random() * 30, 0.4 + Math.random() * 0.6, 60, 0.8 + Math.random());
      }
      flame(s.page, s.left + q.x, s.top + q.y, 1.45, hand.lean, 4);
      touchWicks(q.x, q.y - 4, 15);
    }
    if (finish >= 0) {
      busy = true;
      fountains(dt);
      rangoli();
    }
    if (bits.length) busy = true;
    drawBits(dt);

    if (busy || press) return true;
    // Flames only flickering: a few frames a second are enough, and fewer out of sight.
    var seen = s.top + s.H + 20 > 0 && s.top - 60 < s.h;
    timer = setTimeout(s.wake, seen ? 70 : 500);
    return false;
  }

  return {
    resize: place,
    frame: frame,
    down: function (p) {
      var l = finish < 0 && under(p);
      if (!l) return false;
      mouse.x = p.x;
      mouse.y = p.y;
      if (l.lit) press = { x: p.x, y: p.y, at: clock(), touch: p.touch };
      else light(l);
      return true;
    },
    move: function (p) {
      var t = clock(), gap = t - mouse.at;
      var vx = gap < 0.1 ? (p.x - mouse.x) / Math.max(0.008, gap) : 0;
      mouse = { x: p.x, y: p.y, at: t };
      var push = Math.max(-260, Math.min(260, vx * 0.22));
      if (hand) {
        hand.lv -= push * 0.6;
        return;
      }
      if (press) {
        if (Math.hypot(p.x - press.x, p.y - press.y) > 6) take();
        return;
      }
      if (Math.abs(vx) > 220) {
        lamps.forEach(function (l) {
          if (l.lit && Math.abs(p.x - l.wx) < 40 && Math.abs(p.y - l.wy + 6) < 40) l.lv += push * 0.7;
        });
      }
      // A finger that is only scrolling lights nothing.
      if (!p.touch || p.down) touchWicks(p.x, p.y, 13);
      var on = !p.touch && finish < 0 && under(p);
      cursor(on ? (on.lit ? 'grab' : 'pointer') : '');
    },
    up: function () {
      if (hand) {
        var q = carried();
        for (var i = 0; i < 10; i++) spark(s.left + q.x, s.top + q.y - 6, (Math.random() - 0.5) * 70, -20 - Math.random() * 60, 0.35 + Math.random() * 0.3, 120, 1);
      }
      hand = press = null;
      cursor('');
    }
  };
});
