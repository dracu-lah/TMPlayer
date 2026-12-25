// What the seasonal events share: a canvas on the hero's download box, one over the page, the frame
// loop and the pointer. app.js loads it before the event's own script, which calls
//   tmStage(function (s) { return { resize, frame, down, move, up }; })
// All handlers are optional. Coordinates are the box's (0, 0 is its outer top left corner), in CSS
// pixels; add s.left and s.top for the page canvas.
//   s.W, s.H, s.w, s.h  the box's size and the window's
//   s.box, s.page       the two drawing contexts, cleared before every frame() that draws them
//   s.clock             seconds since the start, stopped while the tab is hidden
//   s.surface(x)        how far the box's round end lies below its top edge at x
//   s.art(name, size)   a picture from art/, drawn once at that size; null until it has loaded
//   s.wake()            draw again; frame(dt) returns true for as long as something moves
//   s.cursor(name)      the pointer's shape over the box
// down(p) returns true to take the press: it then is no download, scrolls nothing and selects no
// text until up(p). p is { x, y, px, py, touch, down, dx, dy }; px and py are the window's.
window.tmStage = function (start) {
  var TOP = 120, SIDE = 14, BOTTOM = 60;
  var link = document.getElementById('hero-download');
  var mq = window.matchMedia('(prefers-reduced-motion: reduce)');
  if (!link || mq.matches || !window.ResizeObserver) return;
  var area = link.parentNode, own = document.createElement('canvas'), over = document.createElement('canvas');
  var boxDpr = Math.min(2, window.devicePixelRatio || 1), pageDpr = Math.min(1.5, window.devicePixelRatio || 1);
  var raf = 0, last = 0, held = false, played = false, was = null, event = null, pictures = {};
  var s = { W: 0, H: 0, w: 0, h: 0, left: 0, top: 0, clock: 0, link: link, box: own.getContext('2d'), page: over.getContext('2d') };

  own.setAttribute('aria-hidden', 'true');
  over.setAttribute('aria-hidden', 'true');
  own.style.cssText = 'position:absolute;pointer-events:none;max-width:none';
  over.style.cssText = 'position:fixed;inset:0;width:100%;height:100%;pointer-events:none;z-index:2147483000;contain:strict';
  link.style.position = 'relative';
  link.style.touchAction = 'pan-y pinch-zoom';
  link.draggable = false;
  link.appendChild(own);
  document.body.appendChild(over);

  s.surface = function (x) {
    var r = s.H / 2, e = Math.max(0, r - Math.max(0, Math.min(x, s.W - x)));
    return r - Math.sqrt(Math.max(0, r * r - e * e));
  };
  s.art = function (name, size) {
    var key = name + '@' + Math.ceil(size), p = pictures[key];
    if (!p) {
      p = pictures[key] = { canvas: null };
      var img = new Image();
      img.onload = function () {
        var c = document.createElement('canvas');
        c.width = c.height = Math.ceil(size * 2);
        c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
        p.canvas = c;
        s.wake();
      };
      img.src = '/seasonal/art/' + name + '.svg';
    }
    return p.canvas;
  };
  s.cursor = function (name) { link.style.cursor = area.style.cursor = name; };
  s.wake = function () {
    if (!raf && s.W && event && !document.hidden && !mq.matches) { last = 0; raf = requestAnimationFrame(frame); }
  };

  function place() {
    var q = link.getBoundingClientRect();
    s.left = q.left;
    s.top = q.top;
  }
  function frame(t) {
    // The first frame after a rest counts as a full one, or what it starts would look still and stop.
    var dt = last ? Math.min(0.05, (t - last) / 1000) : 1 / 60;
    last = t;
    s.clock += dt;
    place();
    s.box.clearRect(-SIDE, -TOP, s.W + SIDE * 2, s.H + TOP + BOTTOM);
    s.page.clearRect(0, 0, s.w, s.h);
    raf = 0;
    if (event.frame && event.frame(dt) && !document.hidden && !mq.matches) raf = requestAnimationFrame(frame);
  }
  function size() {
    s.w = window.innerWidth;
    s.h = window.innerHeight;
    over.width = Math.round(s.w * pageDpr);
    over.height = Math.round(s.h * pageDpr);
    s.page.setTransform(pageDpr, 0, 0, pageDpr, 0, 0);
    s.wake();
  }
  function measure() {
    var nw = link.offsetWidth, nh = link.offsetHeight;
    if (!nw || (nw === s.W && nh === s.H)) return;
    s.W = nw;
    s.H = nh;
    own.width = Math.round((nw + SIDE * 2) * boxDpr);
    own.height = Math.round((nh + TOP + BOTTOM) * boxDpr);
    own.style.left = -SIDE - link.clientLeft + 'px';
    own.style.top = -TOP - link.clientTop + 'px';
    own.style.width = nw + SIDE * 2 + 'px';
    own.style.height = nh + TOP + BOTTOM + 'px';
    s.box.setTransform(boxDpr, 0, 0, boxDpr, SIDE * boxDpr, TOP * boxDpr);
    if (!event) event = start(s) || {};
    if (event.resize) event.resize();
    s.wake();
  }
  function point(e) {
    place();
    var p = { x: e.clientX - s.left, y: e.clientY - s.top, px: e.clientX, py: e.clientY, touch: e.pointerType !== 'mouse', down: held, dx: 0, dy: 0 };
    if (was) { p.dx = p.x - was.x; p.dy = p.y - was.y; }
    was = p;
    return p;
  }
  function up(e) {
    if (e.isPrimary === false) return;
    if (held && event.up) event.up(e.clientX === undefined ? was : point(e));
    held = false;
    if (e.pointerType !== 'mouse') was = null;
    s.wake();
  }

  window.addEventListener('pointermove', function (e) {
    if (!event || !e.isPrimary) return;
    var p = point(e);
    if (event.move) { event.move(p); s.wake(); }
  }, { passive: true });
  window.addEventListener('pointerdown', function (e) {
    played = false;
    was = null;
    if (!event || mq.matches || e.button || !e.isPrimary || !area.contains(e.target)) return;
    held = played = !!(event.down && event.down(point(e)));
    s.wake();
  }, { passive: true });
  window.addEventListener('pointerup', up);
  window.addEventListener('pointercancel', up);
  window.addEventListener('blur', up);
  area.addEventListener('touchstart', function (e) { if (held) e.preventDefault(); }, { passive: false });
  document.addEventListener('selectstart', function (e) { if (held) e.preventDefault(); });
  window.addEventListener('click', function (e) {
    if (played && e.detail && area.contains(e.target)) { e.preventDefault(); e.stopImmediatePropagation(); }
    played = false;
  }, true);
  window.addEventListener('resize', size, { passive: true });
  window.addEventListener('scroll', s.wake, { passive: true });
  document.addEventListener('visibilitychange', s.wake);
  mq.addEventListener('change', function () { own.hidden = over.hidden = mq.matches; s.wake(); });
  size();
  new ResizeObserver(measure).observe(link);
};
