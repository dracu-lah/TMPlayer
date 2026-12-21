// Seasonal falling snow (local Dec 1 to Jan 6). One fixed canvas, no layout cost, no input.
// Off for prefers-reduced-motion, paused while the tab is hidden, flake count capped by area.
(function () {
  var d = new Date(), m = d.getMonth(), day = d.getDate();
  if (!((m === 11) || (m === 0 && day <= 6))) return;
  var mq = window.matchMedia('(prefers-reduced-motion: reduce)');
  if (mq.matches || !window.requestAnimationFrame) return;

  var cv = document.createElement('canvas');
  cv.setAttribute('aria-hidden', 'true');
  cv.style.cssText = 'position:fixed;inset:0;width:100%;height:100%;pointer-events:none;z-index:2147483000;contain:strict';
  var ctx = cv.getContext('2d');
  if (!ctx) return;
  document.body.appendChild(cv);

  var w = 0, h = 0, flakes = [], raf = 0, last = 0;
  function size() {
    w = cv.width = window.innerWidth;
    h = cv.height = window.innerHeight;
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
  }
  function start() { if (!raf) { last = 0; raf = requestAnimationFrame(frame); } }
  function stop() { if (raf) { cancelAnimationFrame(raf); raf = 0; } }
  function sync() { if (document.hidden || mq.matches) { stop(); if (mq.matches) cv.remove(); } else start(); }

  size();
  window.addEventListener('resize', size, { passive: true });
  document.addEventListener('visibilitychange', sync);
  mq.addEventListener('change', sync);
  sync();
})();
