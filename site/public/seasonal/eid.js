// Eid: brass fanous lanterns stand on the download button and take light from a passing pointer.
// Small clouds lie above, one of them over the crescent. With every lantern lit, stars draw an
// eight-pointed pattern, then the lanterns cool and can be lit again.
tmStage(function (s) {
  var link = s.link, stats = link.previousElementSibling;
  var mq = window.matchMedia('(prefers-reduced-motion: reduce)');
  var GLASS = [[31, 170, 160], [214, 62, 84], [66, 122, 226], [52, 170, 92], [150, 98, 212]];
  var BRASS = '#b9852c', SHINE = '#ecc870', SHADE = '#7c5519', TAU = 6.2832;
  var lamps = [], clouds = [], stars = [], moon = null, hidden = Math.floor(Math.random() * 3);
  var found = false, answer = -1, finish = -1, wait = 0, dimmed = false;

  function lum(el) {
    var c = getComputedStyle(el).backgroundColor.match(/[\d.]+/g);
    return !c || c[3] === '0' ? 1 : (c[0] * 0.3 + c[1] * 0.59 + c[2] * 0.11) / 255;
  }
  function rgba(c, a) { return 'rgba(' + c[0] + ',' + c[1] + ',' + c[2] + ',' + a + ')'; }
  function mix(a, b, t) { return [0, 1, 2].map(function (i) { return Math.round(a[i] + (b[i] - a[i]) * t); }); }
  function ease(t) { t = Math.max(0, Math.min(1, t)); return t * t * (3 - 2 * t); }

  // Where the words of the stats row are, so a lantern under one stays short.
  function words() {
    var out = [], q = link.getBoundingClientRect(), r = document.createRange(), n;
    if (!stats) return out;
    var walk = document.createTreeWalker(stats, NodeFilter.SHOW_TEXT);
    while ((n = walk.nextNode())) {
      if (!n.textContent.trim()) continue;
      r.selectNodeContents(n);
      var b = r.getBoundingClientRect();
      out.push({ a: b.left - q.left, z: b.right - q.left, bottom: b.bottom - q.top });
    }
    return out;
  }
  function dim(on) {
    if (!stats || on === dimmed) return;
    dimmed = on;
    stats.style.transition = 'opacity .9s';
    stats.style.opacity = on ? '0.14' : '';
  }
  mq.addEventListener('change', function () { dim(false); });

  function resize() {
    var narrow = s.W < 380, text = words();
    var at = narrow ? [0.12, 0.38, 0.64, 0.88] : [0.1, 0.26, 0.56, 0.73, 0.9];
    lamps = at.map(function (f, i) {
      var x = f * s.W, h = i % 2 ? 34 : 31;
      text.forEach(function (t) {
        if (x > t.a - 8 && x < t.z + 8) h = Math.min(h, Math.max(23, -t.bottom + 2));
      });
      return { x: x, y: s.surface(x) + 1.5, h: h, c: GLASS[i], lit: false, warm: 0, tilt: 0, spin: 0 };
    });
    var homes = narrow ? [[s.W * 0.17, -76], [s.W * 0.63, -77], [s.W - 6, -74]] : [[s.W * 0.38, -87], [s.W * 0.7, -90], [s.W - 25, -50]];
    clouds = homes.map(function (p, i) {
      return { x: p[0], y: p[1], ox: 0, v: 0, size: narrow ? 32 : 42, away: found && i === hidden ? (i ? -34 : 34) : 0 };
    });
    moon = { x: homes[hidden][0] + 3, y: homes[hidden][1] - 1 };
    stars = [[0.06, -76], [0.23, -93], [0.52, -79], [0.86, -97], [0.99, -28], [0.82, -68]].map(function (p, i) {
      return { x: p[0] * s.W, y: p[1], r: 2.6 + (i % 3) * 0.7 };
    });
    finish = -1;
    dim(false);
  }

  function light(l) {
    if (l.lit || finish >= 0) return;
    l.lit = true;
    l.spin += (Math.random() < 0.5 ? -1 : 1) * 0.9;
  }
  function blow(p, push) {
    clouds.forEach(function (c) {
      var dx = c.x + c.ox + c.away - p.x;
      if (Math.abs(dx) > c.size * 0.6 || Math.abs(c.y - p.y) > c.size * 0.45) return;
      var dir = p.dx ? (p.dx > 0 ? 1 : -1) : (dx >= 0 ? 1 : -1);
      // At the edge of the sky it gives way inwards, or it could not leave what it hides.
      if (c.x + c.ox + c.away > s.W - 30 && dir > 0) dir = -1;
      if (c.x + c.ox + c.away < 30 && dir < 0) dir = 1;
      c.v = dir * Math.max(Math.abs(c.v), Math.min(190, push));
    });
  }
  function hit(p) {
    var slack = p.touch ? 6 : 2;
    return lamps.filter(function (l) {
      return Math.abs(p.x - l.x) < l.h * 0.31 + slack && p.y > l.y - l.h - 4 && p.y < l.y + 2;
    })[0];
  }
  function move(p) {
    blow(p, 110 + Math.abs(p.dx) * 8);
    s.cursor(hit(p) ? 'pointer' : '');
    if (p.y < -48 || p.y > s.H * 0.65) return;
    var from = p.x - p.dx, a = Math.min(from, p.x) - 11, z = Math.max(from, p.x) + 11;
    lamps.forEach(function (l) {
      if (l.x < a || l.x > z) return;
      if (!l.lit) light(l);
      else if (Math.abs(p.dx) > 1) l.spin += Math.max(-0.25, Math.min(0.25, p.dx * 0.02));
    });
  }
  function down(p) {
    var l = hit(p);
    if (l) {
      light(l);
      l.spin += p.x > l.x ? -1.3 : 1.3;
      return true;
    }
    if (p.touch) blow(p, 170);
    return false;
  }

  function spark(g, x, y, r, colour, a) {
    g.globalAlpha = a;
    g.fillStyle = colour;
    g.beginPath();
    for (var k = 0; k < 16; k++) {
      var q = k / 16 * TAU, d = k % 2 ? r * 0.42 : r;
      g.lineTo(x + Math.cos(q) * d, y + Math.sin(q) * d);
    }
    g.fill();
    g.globalAlpha = 1;
  }
  function halo(g, x, y, r, c, a) {
    var f = g.createRadialGradient(x, y, 0, x, y, r);
    f.addColorStop(0, rgba(c, a));
    f.addColorStop(0.45, rgba(c, a * 0.4));
    f.addColorStop(1, rgba(c, 0));
    g.fillStyle = f;
    g.fillRect(x - r, y - r, r * 2, r * 2);
  }
  // The light a lantern throws through its fretwork onto the button: kept above the words.
  function spill(g, l, warm, dark) {
    var tint = dark ? mix(l.c, [255, 214, 130], 0.55) : mix(l.c, [200, 130, 20], 0.3), r = s.H / 2;
    g.save();
    g.beginPath();
    g.moveTo(r, 0);
    g.arcTo(s.W, 0, s.W, s.H, r);
    g.arcTo(s.W, s.H, 0, s.H, r);
    g.arcTo(0, s.H, 0, 0, r);
    g.arcTo(0, 0, s.W, 0, r);
    g.clip();
    g.translate(l.x, l.y);
    g.save();
    g.scale(1, 0.45);
    halo(g, 0, 0, 34, tint, (dark ? 0.6 : 0.42) * warm);
    g.restore();
    [[3.5, 3, 11, 2], [8, 4, 19, 1.7], [12.5, 5, 27, 1.3]].forEach(function (ring, j) {
      for (var i = 0; i < ring[1]; i++) {
        var t = i / (ring[1] - 1) * 2 - 1, x = t * ring[2] * (0.6 + 0.4 * warm), y = ring[0] - t * t * ring[0] * 0.45, d = ring[3];
        g.fillStyle = rgba((i + j) % 2 ? tint : mix(tint, dark ? [255, 236, 180] : l.c, 0.6), (dark ? 0.7 : 0.6) * warm * (1 - j * 0.2));
        g.beginPath();
        g.moveTo(x, y - d); g.lineTo(x + d * 1.2, y); g.lineTo(x, y + d); g.lineTo(x - d * 1.2, y);
        g.fill();
      }
    });
    g.restore();
  }
  function shape(g, pts, fill) {
    g.fillStyle = fill;
    g.beginPath();
    for (var i = 0; i < pts.length; i += 2) g.lineTo(pts[i], pts[i + 1]);
    g.closePath();
    g.fill();
  }
  function lantern(g, l, warm) {
    var h = l.h, w = h * 0.62;
    g.save();
    g.translate(l.x, l.y);
    g.rotate(l.tilt);
    // foot
    shape(g, [-w * 0.34, 0, -w * 0.2, -h * 0.09, w * 0.2, -h * 0.09, w * 0.34, 0], SHADE);
    shape(g, [-w * 0.4, -h * 0.08, w * 0.4, -h * 0.08, w * 0.4, -h * 0.14, -w * 0.4, -h * 0.14], BRASS);
    // glass: wider at the shoulder than at the foot
    var top = -h * 0.6, bot = -h * 0.13;
    var glass = g.createRadialGradient(0, -h * 0.33, 0, 0, -h * 0.34, h * 0.34);
    glass.addColorStop(0, rgba(mix(mix(l.c, [10, 20, 30], 0.35), [255, 248, 214], warm), 1));
    glass.addColorStop(1, rgba(mix(mix(l.c, [10, 20, 30], 0.45), mix(l.c, [255, 196, 90], 0.3), warm), 1));
    shape(g, [-w * 0.34, bot, -w * 0.5, top, w * 0.5, top, w * 0.34, bot], glass);
    // ribs and the pointed arch of the front pane
    g.strokeStyle = BRASS;
    g.lineWidth = 1.1;
    g.lineJoin = g.lineCap = 'round';
    g.beginPath();
    [-1, 1].forEach(function (d) {
      g.moveTo(d * w * 0.34, bot); g.lineTo(d * w * 0.5, top);
      g.moveTo(d * w * 0.17, bot);
      g.lineTo(d * w * 0.22, top + h * 0.13);
      g.quadraticCurveTo(d * w * 0.19, top + h * 0.04, 0, top);
    });
    g.stroke();
    // collar, dome, finial and ring
    shape(g, [-w * 0.6, top + 1, -w * 0.6, top - h * 0.04, -w * 0.46, top - h * 0.08, w * 0.46, top - h * 0.08, w * 0.6, top - h * 0.04, w * 0.6, top + 1], BRASS);
    var dome = top - h * 0.08;
    g.fillStyle = BRASS;
    g.beginPath();
    g.moveTo(-w * 0.4, dome);
    g.bezierCurveTo(-w * 0.52, dome - h * 0.14, -w * 0.12, dome - h * 0.14, 0, dome - h * 0.21);
    g.bezierCurveTo(w * 0.12, dome - h * 0.14, w * 0.52, dome - h * 0.14, w * 0.4, dome);
    g.fill();
    g.strokeStyle = SHINE;
    g.lineWidth = 0.9;
    g.beginPath();
    g.moveTo(-w * 0.56, top - h * 0.015); g.lineTo(w * 0.56, top - h * 0.015);
    g.moveTo(-w * 0.26, dome - h * 0.03); g.quadraticCurveTo(-w * 0.28, dome - h * 0.1, -w * 0.06, dome - h * 0.15);
    g.moveTo(-w * 0.36, -h * 0.11); g.lineTo(w * 0.36, -h * 0.11);
    g.stroke();
    g.strokeStyle = BRASS;
    g.lineWidth = 1.3;
    g.beginPath();
    g.arc(0, dome - h * 0.25, h * 0.07, 0, TAU);
    g.stroke();
    g.restore();
  }

  function pattern(g, t, dark) {
    var R = s.W < 380 ? 41 : 50, cx = s.W / 2, cy = -R - 6;
    var fade = 1 - ease((t - 4.4) / 1.4), gold = dark ? [244, 204, 108] : [160, 108, 16];
    function at(i, r) {
      var a = i / 8 * TAU - TAU / 4;
      return [cx + Math.cos(a) * r, cy + Math.sin(a) * r];
    }
    var lines = [];
    function loop(r, step, start, span) {
      for (var i = 0; i < 8; i++) lines.push([at(i, r), at(i + step, r), start + i * 0.09, span]);
    }
    var inner = R * 0.541;
    loop(R, 3, 0.7, 0.9);
    loop(R, 1, 1.9, 0.5);
    loop(inner, 2, 2.3, 0.7);
    g.lineCap = 'round';
    halo(g, cx, cy, R * 1.3, gold, 0.16 * fade * ease(t / 2));
    lines.forEach(function (l, i) {
      var k = ease((t - l[2]) / l[3]);
      if (!k) return;
      g.strokeStyle = rgba(gold, (i > 7 && i < 16 ? 0.45 : 0.9) * fade);
      g.lineWidth = i < 8 ? 1.2 : 0.9;
      g.beginPath();
      g.moveTo(l[0][0], l[0][1]);
      g.lineTo(l[0][0] + (l[1][0] - l[0][0]) * k, l[0][1] + (l[1][1] - l[0][1]) * k);
      g.stroke();
    });
    // The stars come in from the sky to stand at the points.
    var come = ease(t / 0.9), colour = rgba(gold, 1);
    for (var i = 0; i < 8; i++) {
      var to = at(i, R), from = stars[i % stars.length];
      spark(g, from.x + (to[0] - from.x) * come, from.y + (to[1] - from.y) * come, 4.2, colour, fade);
      var b = at(i, inner);
      spark(g, b[0], b[1], 2.6, colour, fade * ease((t - 2.2) / 0.8));
    }
    spark(g, cx, cy, 6.5, colour, fade * ease((t - 2.8) / 0.8));
  }

  function frame(dt) {
    var g = s.box, live = false;
    var sky = lum(document.body) < 0.5, face = lum(link) < 0.5;
    var warmth = 0;

    if (finish >= 0) {
      finish += dt;
      live = true;
      if (finish > 4.6) dim(false);
      if (finish > 5.9) {
        finish = -1;
        lamps.forEach(function (l) { l.lit = false; });
        wait = 0;
      }
    }
    if (answer >= 0 && (answer += dt) > 2.4) answer = -1;
    var swell = answer < 0 ? 0 : Math.sin(answer / 2.4 * Math.PI);
    if (answer >= 0) live = true;

    lamps.forEach(function (l, i) {
      // They cool one after another, left first.
      var goal = l.lit ? 1 : 0, rate = l.lit ? 2 : 1.1;
      if (l.warm < goal) l.warm = Math.min(goal, l.warm + dt * rate);
      else if (l.warm > goal && (!i || lamps[i - 1].warm < 0.6)) l.warm = Math.max(goal, l.warm - dt * rate);
      if (l.warm !== goal) live = true;
      warmth += l.warm / lamps.length;
      l.spin += (-l.tilt * 90 - l.spin * 5) * dt;
      l.tilt = Math.max(-0.16, Math.min(0.16, l.tilt + l.spin * dt));
      if (Math.abs(l.tilt) > 0.002 || Math.abs(l.spin) > 0.02) live = true;
      else l.tilt = l.spin = 0;
    });
    if (finish < 0 && lamps.every(function (l) { return l.lit; })) {
      if (lamps.every(function (l) { return l.warm === 1; }) && (wait += dt) > 0.35) {
        finish = 0;
        dim(true);
      }
      live = true;
    }

    var gold = sky ? '#f2d48a' : '#b07c1c';
    stars.forEach(function (p) {
      var a = Math.max(warmth, swell);
      spark(g, p.x, p.y, p.r * (0.8 + 0.5 * a), gold, 0.3 + 0.65 * a);
    });

    var shy = clouds[hidden];
    if (!found && Math.abs(shy.ox) > shy.size * 0.55) {
      found = true;
      answer = 0;
      // It stays aside from here on.
      shy.away = (shy.x > s.W * 0.55 ? -1 : 1) * 34;
      shy.ox -= shy.away;
      live = true;
    }
    var moonArt = s.art('eid-crescent', 26);
    if (swell) halo(g, moon.x, moon.y, 32, [255, 205, 90], 0.55 * swell);
    else if (found) halo(g, moon.x, moon.y, 20, [255, 205, 90], 0.22);
    if (moonArt) g.drawImage(moonArt, moon.x - 12, moon.y - 12, 24, 24);

    var puff = s.art(sky ? 'eid-cloud-night' : 'eid-cloud', 42);
    clouds.forEach(function (c) {
      c.v += (-c.ox * 1.8 - c.v * 2.4) * dt;
      c.ox += c.v * dt;
      if (Math.abs(c.v) > 3 || Math.abs(c.ox) > 1) live = true;
      else c.ox = c.v = 0;
      if (!puff) return;
      var x = Math.max(c.size / 2 - 14, Math.min(s.W + 14 - c.size / 2, c.x + c.ox + c.away));
      g.globalAlpha = (sky ? 0.72 : 0.96) - Math.min(0.3, Math.abs(c.ox) / 100);
      // The one over the crescent has to cover it, so it is not see-through until it is found.
      if (c === shy && !found) g.globalAlpha = 1;
      g.drawImage(puff, x - c.size / 2, c.y - c.size / 2, c.size, c.size);
      g.globalAlpha = 1;
    });

    lamps.forEach(function (l) {
      var warm = Math.max(ease(l.warm), swell * 0.7);
      if (warm > 0.01) {
        spill(g, l, warm, face);
        halo(g, l.x, l.y - l.h * 0.36, l.h * 1.05, sky ? [255, 196, 96] : mix(l.c, [255, 170, 40], 0.65), (sky ? 0.5 : 0.55) * warm);
      }
    });
    lamps.forEach(function (l) { lantern(g, l, Math.max(ease(l.warm), swell * 0.7)); });

    if (finish >= 0) pattern(g, finish, sky);
    return live;
  }

  // The theme can change under a still page.
  new MutationObserver(s.wake).observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
  window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', s.wake);

  return { resize: resize, frame: frame, down: down, move: move };
});
