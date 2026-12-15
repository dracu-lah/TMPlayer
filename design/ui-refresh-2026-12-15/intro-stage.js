// Intro stage (UR-10 mock, 2026-12-15, round 2): one fixed picture that morphs between the four pages.
// Everything here is a pure function of (pager position, idle time), so the live page, the screenshots
// and the sprite strips all draw from the same numbers. The Compose build copies these values
// (plan UR-10, "Intro stage spec"); geometry is in a 200 x 200 box (dp at the phone size).
(function () {
  const NS = "http://www.w3.org/2000/svg";
  const N = 120; // points per silhouette, sampled by arc length from the top centre, clockwise

  // ---- colour: Compose's lerp(Color, Color) works in Oklab, so the mock does too ----
  const lin = (c) => (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
  const gam = (c) => (c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1 / 2.4) - 0.055);
  function lab(hex) {
    const h = hex.replace("#", "");
    const [r, g, b] = [0, 2, 4].map((i) => lin(parseInt(h.slice(i, i + 2), 16) / 255));
    const l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
    const m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
    const s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
    return [0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s, 1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s, 0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s];
  }
  function css([L, a, b]) {
    const l = (L + 0.3963377774 * a + 0.2158037573 * b) ** 3;
    const m = (L - 0.1055613458 * a - 0.0638541728 * b) ** 3;
    const s = (L - 0.0894841775 * a - 1.291485548 * b) ** 3;
    const rgb = [4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s, -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s];
    return "rgb(" + rgb.map((c) => Math.round(Math.min(1, Math.max(0, gam(c))) * 255)).join(",") + ")";
  }
  const WHITE = lab("#FFFFFF");
  const SHADE = 0.4; // inner shade: lerp(hue, Color.Black, 0.40f) in Oklab
  const shade = (c) => c.map((v) => v * (1 - SHADE));

  // ---- easing (cubic-bezier solver, as CubicBezierEasing) ----
  function bezier(x1, y1, x2, y2) {
    const cx = 3 * x1, bx = 3 * (x2 - x1) - cx, ax = 1 - cx - bx;
    const cy = 3 * y1, by = 3 * (y2 - y1) - cy, ay = 1 - cy - by;
    const X = (t) => ((ax * t + bx) * t + cx) * t, Y = (t) => ((ay * t + by) * t + cy) * t;
    const dX = (t) => (3 * ax * t + 2 * bx) * t + cx;
    return (x) => {
      if (x <= 0) return 0; if (x >= 1) return 1;
      let t = x;
      for (let i = 0; i < 8; i++) { const e = X(t) - x; const d = dX(t); if (Math.abs(e) < 1e-6 || Math.abs(d) < 1e-6) break; t -= e / d; }
      let lo = 0, hi = 1;
      for (let i = 0; i < 30 && Math.abs(X(t) - x) > 1e-6; i++) { if (X(t) < x) lo = t; else hi = t; t = (lo + hi) / 2; }
      return Y(t);
    };
  }
  const EASE = {
    inOut: bezier(0.4, 0, 0.2, 1),      // FastOutSlowInEasing: scrub windows, the link travel, the reveal
    standard: bezier(0.2, 0, 0, 1),     // Motion.Standard
    decel: bezier(0.05, 0.7, 0.1, 1),   // Motion.Decelerate
    accel: bezier(0.3, 0, 0.8, 0.15),   // Motion.Accelerate
  };
  const clamp01 = (x) => Math.min(1, Math.max(0, x));
  const win = (f, a, b) => clamp01((f - a) / (b - a));
  const lerp = (a, b, t) => a + (b - a) * t;

  // ---- the four silhouettes (and the brand mark's), all starting at the top centre, clockwise ----
  const SIL = {
    // 1 The app's own mark (res/drawable/ic_logo.xml = AppLogo.Mark, as AppMark draws it): the 1024 tile drawn
    //   152 wide at 24,24 (k = 152 / 1024), its plate inset 21.33 units (3.17) and clipped to a corner of
    //   TILE_CORNER 0.22 x 152 = 33.44; the clip arc meets the plate's edge 16.06 from each corner.
    tile: "M100 27.17 H156.77 A33.44 33.44 0 0 1 172.83 43.23 V156.77 A33.44 33.44 0 0 1 156.77 172.83 H43.23 A33.44 33.44 0 0 1 27.17 156.77 V43.23 A33.44 33.44 0 0 1 43.23 27.17 Z",
    // 2 A chat bubble, 148 x 108, r 30, tail at the bottom start
    bubble: "M100 38 H144 A30 30 0 0 1 174 68 V116 A30 30 0 0 1 144 146 H80 C68 146 56 156 38 168 C30 160 26 148 26 128 V68 A30 30 0 0 1 56 38 Z",
    // 3 A wide screen, 168 x 100, r 24
    screen: "M100 50 H160 A24 24 0 0 1 184 74 V126 A24 24 0 0 1 160 150 H40 A24 24 0 0 1 16 126 V74 A24 24 0 0 1 40 50 Z",
    // 4 A shield, 128 wide, 148 tall
    shield: "M100 28 H140 Q164 28 164 52 V96 C164 134 138 160 100 176 C62 160 36 134 36 96 V52 Q36 28 60 28 Z",
  };
  const PTS = {};
  function sample(d) {
    const svg = document.createElementNS(NS, "svg");
    svg.setAttribute("width", "0"); svg.setAttribute("height", "0");
    svg.style.position = "absolute";
    const p = document.createElementNS(NS, "path");
    p.setAttribute("d", d); svg.appendChild(p); document.body.appendChild(svg);
    const L = p.getTotalLength(), out = new Float32Array(2 * N);
    for (let i = 0; i < N; i++) { const q = p.getPointAtLength((i / N) * L); out[2 * i] = q.x; out[2 * i + 1] = q.y; }
    svg.remove();
    return out;
  }
  function scalePts(src, k) {
    const o = new Float32Array(src.length);
    for (let i = 0; i < src.length; i++) o[i] = 100 + (src[i] - 100) * k;
    return o;
  }

  const HUES = ["#1E1E28", "#23891A", "#9550EC", "#6566EC"]; // page 1 is the logo in its own colours; then TileHue Green, Violet, Indigo
  const rr = (x, y, w, h, r, a, col, op) => ({ x, y, w, h, r, a, col, op: op == null ? 1 : op });

  // ---- idle loops: params(page, tau) -> numbers; base pose = idle at PHASE0 ----
  const IDLE = {
    // 1 The logo plays: its playhead (2/3 along, as drawn) runs to the end over 1667 ms linear (0.2 of the
    //   bar per second), the blue fill and playhead fade out 200 ms Accelerate, come back at 0 over 200 ms
    //   Decelerate, then run 0 -> 2/3 over 3333 ms. Ends on the logo exactly as drawn.
    0: { period: 5400, phase0: 0, fn(t) {
      const P = 2 / 3;
      if (t < 1667) return { p: P + (1 - P) * (t / 1667), ka: 1 };
      if (t < 1867) return { p: 1, ka: 1 - EASE.accel((t - 1667) / 200) };
      if (t < 2067) return { p: 0, ka: EASE.decel((t - 1867) / 200) };
      return { p: P * Math.min(1, (t - 2067) / 3333), ka: 1 };
    } },
    // 2 Chunks arrive ahead of the playhead: the buffer steps +0.25 every 400 ms (each step 200 ms Decelerate),
    //   the playhead runs 0 -> 1 linear over 3000 ms behind it; fade 200 out, reset, fade 200 in, hold 200.
    1: { period: 3600, phase0: 1050, fn(t) {
      const chunk = (u) => { const k = Math.floor(u / 400); const done = Math.min(4, k); const part = k < 4 ? EASE.decel(clamp01((u - 400 * k) / 200)) : 0; return Math.min(1, 0.25 * done + 0.25 * part); };
      if (t < 3000) return { pp: t / 3000, pb: chunk(t), ka: 1 };
      if (t < 3200) return { pp: 1, pb: 1, ka: 1 - EASE.accel((t - 3000) / 200) };
      if (t < 3400) return { pp: 0, pb: 0, ka: EASE.decel((t - 3200) / 200) };
      return { pp: 0, pb: 0, ka: 1 };
    } },
    // 3 The subtitle changes every 2800 ms: lines fade out 120 ms Accelerate, take the next widths, fade in 180 ms
    //   Decelerate; the language chip flips (scaleY 1 -> 0 -> 1, 150 + 150 ms) on the same beat. Three states.
    2: { period: 8400, phase0: 1400, fn(t) {
      const S = [{ w1: 104, w2: 64, b1: 16, b2: 10 }, { w1: 120, w2: 84, b1: 11, b2: 16 }, { w1: 84, w2: 108, b1: 14, b2: 7 }];
      const i = Math.floor(t / 2800) % 3, u = t - 2800 * Math.floor(t / 2800);
      const s = S[i];
      let la = 1, sy = 1;
      if (u < 180) la = EASE.decel(u / 180);
      if (u > 2680) la = 1 - EASE.accel((u - 2680) / 120);
      if (u < 150) sy = EASE.decel(u / 150);
      if (u > 2650) sy = 1 - EASE.accel((u - 2650) / 150);
      return { w1: s.w1, w2: s.w2, b1: s.b1, b2: s.b2, la, sy };
    } },
    // 4 The link: the knob travels from your videos' end to you over 1200 ms (FastOutSlowIn), the end disc
    //   pulses to 1.08 and back over 300 ms, hold 900 ms, fade 200 out, reset, fade 200 in, hold 400.
    3: { period: 3200, phase0: 600, fn(t) {
      if (t < 1200) return { k: EASE.inOut(t / 1200), ka: 1, pulse: 1 };
      if (t < 1500) return { k: 1, ka: 1, pulse: 1 + 0.08 * Math.sin(Math.PI * EASE.standard((t - 1200) / 300)) };
      if (t < 2400) return { k: 1, ka: 1, pulse: 1 };
      if (t < 2600) return { k: 1, ka: 1 - EASE.accel((t - 2400) / 200), pulse: 1 };
      if (t < 2800) return { k: 0, ka: EASE.decel((t - 2600) / 200), pulse: 1 };
      return { k: 0, ka: 1, pulse: 1 };
    } },
  };
  function params(n, tau) {
    const I = IDLE[n];
    const t = (((tau == null ? I.phase0 : tau) % I.period) + I.period) % I.period;
    return I.fn(t);
  }
  function mixParams(a, b, w) { const o = {}; for (const k in a) o[k] = lerp(a[k], b[k], w); return o; }

  // ---- poses ----
  function hidden(extra) { return Object.assign({ a: 0 }, extra); }
  function pose(n, q) {
    const H = n === 0 ? lab("#1E1E28") : lab(HUES[n]), D = n === 0 ? lab("#0E0E12") : shade(H);
    const base = {
      body: { pts: PTS[["tile", "bubble", "screen", "shield"][n]], col: H },
      chip: Object.assign(rr(134, 72, 28, 18, 6, 0, WHITE), { sy: 1, b1: 16, b2: 10, bcol: D }),
      discA: { cx: 60, cy: 98, r: 15, a: 0, col: WHITE, s: 1 },
      discB: { cx: 140, cy: 98, r: 15, a: 0, col: WHITE, s: 1, gcol: D },
    };
    if (n === 0) {
      // ic_logo's parts at k = 0.1484 (X(v) = 24 + v k): screen 64..960 x 64..746.67 r 120; the bar's caps
      // run 106.67..917.33 at y 853.33, 42.67 high; blue to 21.33 past the playhead; playhead r 85.33 at
      // (640, 874.67) = 2/3 along 128..896; play = triangle (426.67, 277.33) (618.67, 405.33) (426.67, 533.33)
      // with round joins of 21.33. Colours: plate #1E1E28, screen #0E0E12, track #3A3A46, fill #2AABEE, #EDEDF2.
      const x = 43.0 + 113.98 * q.p, LT = lab("#EDEDF2");
      return Object.assign(base, {
        panel: rr(33.5, 33.5, 133.0, 101.3, 17.81, 1, D),
        play: { x0: 87.32, yc: 84.15, w: 28.49, h: 38.0, rr: 3.17, a: 1, col: LT },
        track: rr(39.83, 150.64, 120.32, 6.33, 3.17, 1, lab("#3A3A46")),
        buf: rr(39.83, 150.64, 6.33, 6.33, 3.17, 0, WHITE, 0.5),
        fill: rr(39.83, 150.64, Math.max(6.33, x + 6.33 - 39.83), 6.33, 3.17, q.ka, lab("#2AABEE")),
        knob: { cx: x, cy: 153.81, r: 12.66, a: q.ka, col: LT },
      });
    }
    if (n === 1) {
      const xp = 42 + 116 * q.pp;
      return Object.assign(base, {
        panel: rr(42, 52, 116, 62, 14, 1, D),
        play: { x0: 90.92, yc: 83, w: 24, h: 24, rr: 1.44, a: 1, col: WHITE },
        track: rr(42, 124, 116, 8, 4, 1, D),
        buf: rr(42, 124, Math.max(8, 116 * q.pb), 8, 4, q.ka, WHITE, 0.5),
        fill: rr(42, 124, Math.max(8, xp - 42), 8, 4, q.ka, WHITE),
        knob: { cx: xp, cy: 128, r: 7, a: q.ka, col: WHITE },
      });
    }
    if (n === 2) {
      return Object.assign(base, {
        panel: rr(28, 62, 144, 76, 12, 1, D),
        play: { x0: 93.44, yc: 90, w: 18, h: 18, rr: 1.08, a: 0, col: WHITE },
        track: rr(52, 108, 96, 10, 5, 0, D),
        fill: rr(100 - q.w1 / 2, 106, q.w1, 10, 5, q.la, WHITE),
        buf: rr(100 - q.w2 / 2, 121, q.w2, 10, 5, q.la, WHITE, 1),
        knob: { cx: 148, cy: 111, r: 5, a: 0, col: WHITE },
        chip: Object.assign(rr(130, 72, 30, 20, 6, 1, WHITE), { sy: q.sy, b1: q.b1, b2: q.b2, bcol: D }),
      });
    }
    const xk = 80 + 40 * q.k;
    return Object.assign(base, {
      panel: rr(64, 94, 72, 8, 4, 0, D),
      play: { x0: 55.96, yc: 98, w: 12, h: 12, rr: 0.72, a: 1, col: D },
      track: rr(60, 94, 80, 8, 4, 1, D),
      buf: rr(60, 94, 8, 8, 4, 0, WHITE, 0.5),
      fill: rr(60, 94, xk - 60, 8, 4, q.ka, WHITE),
      knob: { cx: xk, cy: 98, r: 6, a: q.ka, col: WHITE },
      discA: { cx: 60, cy: 98, r: 15, a: 1, col: WHITE, s: 1 },
      discB: { cx: 140, cy: 98, r: 15, a: 1, col: WHITE, s: q.pulse, gcol: D },
    });
  }

  // ---- mixing two poses at fraction f of the swipe ----
  // Windows (fraction of the page travel, each eased with FastOutSlowIn): the body leads, the inner
  // panel follows, the small parts land last; a part that leaves fades and shrinks in the first 45 %,
  // a part that arrives grows from 0.6 in the last 50 %. The whole picture tilts up to 7 degrees.
  const WIN = { body: [0.1, 0.75], panel: [0.18, 0.85], part: [0.28, 0.95], out: [0, 0.45], in: [0.5, 1] };
  const TILT = 7;
  function lerpVal(a, b, t) {
    if (typeof a === "number") return lerp(a, b, t);
    if (a instanceof Float32Array) { const o = new Float32Array(a.length); for (let i = 0; i < a.length; i++) o[i] = lerp(a[i], b[i], t); return o; }
    if (Array.isArray(a)) return lerpLch(a, b, t);
    return a;
  }
  // Colours mix in OkLCh (L and C linear; Oklab's straight line goes grey between Sky and Orange, chroma
  // 0.019 half way). The hue takes the shorter arc unless it passes the pink band (hue over 330 or under 20
  // degrees), then the other arc: Sky to Orange runs through teal and green, Orange to Violet through
  // green and blue (user, 2026-12-15: no pink pass). A near-neutral end (C under 0.02) takes the other's hue.
  const inPink = (deg) => { const h = ((deg % 360) + 360) % 360; return h > 330 || h < 20; };
  function arcAvoidsPink(h1, d) { const st = Math.sign(d); for (let k = 1; k < Math.abs(d); k++) if (inPink(h1 + st * k)) return false; return true; }
  function lerpLch(a, b, t) {
    const C1 = Math.hypot(a[1], a[2]), C2 = Math.hypot(b[1], b[2]);
    let h1 = (Math.atan2(a[2], a[1]) * 180) / Math.PI, h2 = (Math.atan2(b[2], b[1]) * 180) / Math.PI;
    if (C1 < 0.02) h1 = h2; if (C2 < 0.02) h2 = h1;
    let d = h2 - h1; if (d > 180) d -= 360; if (d <= -180) d += 360;
    if (d !== 0 && !arcAvoidsPink(h1, d)) d = d > 0 ? d - 360 : d + 360;
    const L = lerp(a[0], b[0], t), C = lerp(C1, C2, t), h = ((h1 + d * t) * Math.PI) / 180;
    return [L, C * Math.cos(h), C * Math.sin(h)];
  }
  function lerpEl(A, B, t, f) {
    const o = {};
    for (const k in A) o[k] = lerpVal(A[k], B[k], t);
    if ("a" in A) {
      const out = A.a > B.a;
      const ta = out ? EASE.inOut(win(f, ...WIN.out)) : EASE.inOut(win(f, ...WIN.in));
      o.a = lerp(A.a, B.a, ta);
      const top = Math.max(A.a, B.a);
      o.pop = Math.min(A.a, B.a) === 0 && top > 0 ? 0.6 + 0.4 * (o.a / top) : 1;
    }
    return o;
  }
  function mix(A, B, f, sign) {
    const tb = EASE.inOut(win(f, ...WIN.body)), tp = EASE.inOut(win(f, ...WIN.panel)), ti = EASE.inOut(win(f, ...WIN.part));
    const P = {};
    for (const k in A) P[k] = lerpEl(A[k], B[k], k === "body" ? tb : k === "panel" ? tp : ti, f);
    return { pose: P, tilt: sign * TILT * Math.sin(Math.PI * tb) };
  }
  function still(P) { const o = {}; for (const k in P) o[k] = Object.assign({ pop: 1 }, P[k]); return { pose: o, tilt: 0 }; }

  // frame at pager position pos (0..3). tauOf(n) gives page n's idle time or null (base);
  // idleW(n) its idle weight (1 settled, 0 while dragged). sign = +1 forward, -1 back (LTR); RTL flips it.
  function frameAt(pos, o) {
    const opt = o || {};
    const p = Math.min(3, Math.max(0, pos));
    const i = Math.min(2, Math.floor(p)), f = p - i;
    const at = (n) => {
      const b = params(n, null), tau = opt.tauOf ? opt.tauOf(n) : null;
      const w = tau == null ? 0 : opt.idleW ? opt.idleW(n) : 1;
      return pose(n, w > 0 ? mixParams(b, params(n, tau), w) : b);
    };
    if (f < 1e-4) return still(at(i));
    if (f > 1 - 1e-4) return still(at(i + 1));
    return mix(at(i), at(i + 1), f, opt.sign == null ? 1 : opt.sign);
  }
  // Page 1 on open: when the loader's mark was the frame before, nothing (the logo is already there);
  // on a cold open the stage fades in and grows 0.92 -> 1 over 200 ms Decelerate. The idle starts after.
  const MORPH_IN = { hold: 0, dur: 200 };
  function morphIn(t) {
    const k = EASE.decel(clamp01(t / MORPH_IN.dur));
    const fr = still(pose(0, params(0, null)));
    fr.scale = 0.92 + 0.08 * k; fr.alpha = k;
    return fr;
  }

  // ---- drawing ----
  function el(name, attrs, parent) { const e = document.createElementNS(NS, name); for (const k in attrs) e.setAttribute(k, attrs[k]); if (parent) parent.appendChild(e); return e; }
  function rrect(e, R) {
    const r = Math.max(0, Math.min(R.r, R.w / 2, R.h / 2));
    e.setAttribute("x", R.x.toFixed(2)); e.setAttribute("y", R.y.toFixed(2));
    e.setAttribute("width", Math.max(0, R.w).toFixed(2)); e.setAttribute("height", Math.max(0, R.h).toFixed(2));
    e.setAttribute("rx", r.toFixed(2));
  }
  function popT(cx, cy, s) { return `translate(${cx} ${cy}) scale(${s}) translate(${-cx} ${-cy})`; }
  function smooth(pts) {
    // Quadratic curves through the midpoints: a closed, smooth outline from the sampled points.
    const n = pts.length / 2, P = (i) => [pts[2 * (i % n)], pts[2 * (i % n) + 1]];
    const mid = (a, b) => [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2];
    let m = mid(P(0), P(1)), d = `M${m[0].toFixed(2)} ${m[1].toFixed(2)}`;
    for (let i = 1; i <= n; i++) { const c = P(i), e = mid(P(i), P(i + 1)); d += `Q${c[0].toFixed(2)} ${c[1].toFixed(2)} ${e[0].toFixed(2)} ${e[1].toFixed(2)}`; }
    return d + "Z";
  }
  function mount(svg) {
    svg.setAttribute("viewBox", "0 0 200 200");
    svg.setAttribute("aria-hidden", "true");
    const g = el("g", {}, svg);
    const E = {
      body: el("path", {}, g), panel: el("rect", {}, g), track: el("rect", {}, g), buf: el("rect", {}, g), fill: el("rect", {}, g),
      discA: el("circle", {}, g), discBg: el("g", {}, g), knob: el("circle", {}, g), play: el("path", {}, g), chipG: el("g", {}, g),
    };
    E.discB = el("circle", {}, E.discBg);
    E.head = el("circle", {}, E.discBg);
    E.shoulders = el("path", {}, E.discBg);
    E.chip = el("rect", {}, E.chipG); E.bar1 = el("rect", { height: 3, rx: 1.5 }, E.chipG); E.bar2 = el("rect", { height: 3, rx: 1.5 }, E.chipG);
    return {
      draw(fr) {
        const P = fr.pose;
        const sc = fr.scale == null ? 1 : fr.scale;
        g.setAttribute("transform", `translate(100 100) scale(${sc}) translate(-100 -100) rotate(${fr.tilt.toFixed(3)} 100 100)`);
        g.setAttribute("opacity", fr.alpha == null ? 1 : fr.alpha.toFixed(3));
        E.body.setAttribute("d", smooth(P.body.pts)); E.body.setAttribute("fill", css(P.body.col));
        for (const k of ["panel", "track", "buf", "fill"]) {
          const R = P[k]; rrect(E[k], R); E[k].setAttribute("fill", css(R.col));
          E[k].setAttribute("opacity", (R.a * R.op).toFixed(3));
          E[k].setAttribute("transform", popT(R.x + R.w / 2, R.y + R.h / 2, R.pop));
        }
        const K = P.knob; E.knob.setAttribute("cx", K.cx.toFixed(2)); E.knob.setAttribute("cy", K.cy.toFixed(2)); E.knob.setAttribute("r", (K.r * K.pop).toFixed(2)); E.knob.setAttribute("fill", css(K.col)); E.knob.setAttribute("opacity", K.a.toFixed(3));
        const A = P.discA; E.discA.setAttribute("cx", A.cx); E.discA.setAttribute("cy", A.cy); E.discA.setAttribute("r", (A.r * A.pop * A.s).toFixed(2)); E.discA.setAttribute("fill", css(A.col)); E.discA.setAttribute("opacity", A.a.toFixed(3));
        const B = P.discB;
        E.discBg.setAttribute("transform", popT(B.cx, B.cy, B.pop * B.s)); E.discBg.setAttribute("opacity", B.a.toFixed(3));
        E.discB.setAttribute("cx", B.cx); E.discB.setAttribute("cy", B.cy); E.discB.setAttribute("r", B.r); E.discB.setAttribute("fill", css(B.col));
        E.head.setAttribute("cx", B.cx); E.head.setAttribute("cy", B.cy - 4.5); E.head.setAttribute("r", 4.2); E.head.setAttribute("fill", css(B.gcol));
        E.shoulders.setAttribute("d", `M${B.cx - 8} ${B.cy + 8.5} C${B.cx - 8} ${B.cy + 2} ${B.cx + 8} ${B.cy + 2} ${B.cx + 8} ${B.cy + 8.5} Z`); E.shoulders.setAttribute("fill", css(B.gcol));
        // Play: a sharp triangle stroked in its own colour with round joins of rr (the logo's rounded triangle).
        const Q = P.play, pc = Q.pop, w = Q.w * pc, h = Q.h * pc, x0 = Q.x0 + (Q.w - w) / 2;
        E.play.setAttribute("d", `M${x0.toFixed(2)} ${(Q.yc - h / 2).toFixed(2)}L${(x0 + w).toFixed(2)} ${Q.yc.toFixed(2)}L${x0.toFixed(2)} ${(Q.yc + h / 2).toFixed(2)}Z`);
        E.play.setAttribute("fill", css(Q.col)); E.play.setAttribute("stroke", css(Q.col)); E.play.setAttribute("stroke-width", (2 * Q.rr * pc).toFixed(2)); E.play.setAttribute("stroke-linejoin", "round"); E.play.setAttribute("opacity", Q.a.toFixed(3));
        const C = P.chip; rrect(E.chip, C); E.chip.setAttribute("fill", css(C.col));
        E.chipG.setAttribute("opacity", C.a.toFixed(3));
        E.chipG.setAttribute("transform", `translate(${C.x + C.w / 2} ${C.y + C.h / 2}) scale(${C.pop} ${(C.pop * C.sy).toFixed(3)}) translate(${-(C.x + C.w / 2)} ${-(C.y + C.h / 2)})`);
        const bx = C.x + (C.w - 16) / 2;
        E.bar1.setAttribute("x", bx); E.bar1.setAttribute("y", C.y + C.h / 2 - 4.5); E.bar1.setAttribute("width", C.b1); E.bar1.setAttribute("fill", css(C.bcol));
        E.bar2.setAttribute("x", bx); E.bar2.setAttribute("y", C.y + C.h / 2 + 1.5); E.bar2.setAttribute("width", C.b2); E.bar2.setAttribute("fill", css(C.bcol));
      },
    };
  }

  // ---- the pager's snap: Motion.HeroTurn = spring(dampingRatio 0.9, stiffness 300), in pages ----
  const SPRING = { k: 300, zeta: 0.9 };
  // The stage does not ride the pager directly: it follows the pager position through a critically damped
  // spring (stiffness 200), so a tap's turn morphs in about 330 ms and the picture trails a finger by ~70 ms.
  const FOLLOW = { k: 200, zeta: 1 };
  function springStep(s, target, dtMs, spec) {
    const sp = spec || SPRING, c = 2 * sp.zeta * Math.sqrt(sp.k);
    for (let i = 0; i < dtMs; i++) { const acc = -sp.k * (s.x - target) - c * s.v; s.v += acc / 1000; s.x += s.v / 1000; }
    return s;
  }
  function springAt(from, to, v0, tMs) { const s = { x: from, v: v0 }; return springStep(s, to, Math.round(tMs)).x; }
  // A turn from page a to b at rest: the pager on HeroTurn, the stage following it.
  function turnAt(a, b, tMs) {
    const pg = { x: a, v: 0 }, st = { x: a, v: 0 };
    for (let i = 0; i < Math.round(tMs); i++) { springStep(pg, b, 1); springStep(st, pg.x, 1, FOLLOW); }
    return { pager: pg.x, stage: st.x };
  }

  // ---- the theme toggle: a filled sun that becomes a moon (m 0 sun, 1 moon), 24 unit grid ----
  function mountToggle(svg) {
    svg.setAttribute("viewBox", "0 0 24 24"); svg.setAttribute("aria-hidden", "true");
    const id = "m" + Math.random().toString(36).slice(2, 8);
    const defs = el("defs", {}, svg); const mask = el("mask", { id }, defs);
    el("rect", { x: -4, y: -4, width: 32, height: 32, fill: "#fff" }, mask);
    const bite = el("circle", { fill: "#000" }, mask);
    const g = el("g", {}, svg);
    const core = el("circle", { cx: 12, cy: 12, fill: "currentColor", mask: `url(#${id})` }, g);
    const rays = [];
    for (let k = 0; k < 8; k++) rays.push(el("rect", { x: 11, y: 1.5, width: 2, height: 3.5, rx: 1, fill: "currentColor" }, g));
    return {
      draw(m) {
        g.setAttribute("transform", `rotate(${(-45 * m).toFixed(2)} 12 12)`);
        core.setAttribute("r", (5 + 3.8 * m).toFixed(2));
        bite.setAttribute("cx", (28 - 9.5 * m).toFixed(2)); bite.setAttribute("cy", "12"); bite.setAttribute("r", "7"); // slides in from the end; the -45 turn lands it top end
        rays.forEach((r, k) => {
          const t = clamp01(m * 1.6 - k * 0.075);
          r.setAttribute("transform", `rotate(${k * 45} 12 12) translate(12 3.25) scale(${(1 - t).toFixed(3)}) translate(-12 -3.25)`);
          r.setAttribute("opacity", (1 - t).toFixed(3));
        });
      },
    };
  }

  function init() { for (const k in SIL) PTS[k] = sample(SIL[k]); }

  window.IntroStage = { init, mount, mountToggle, frameAt, morphIn, MORPH_IN, params, IDLE, WIN, TILT, SPRING, FOLLOW, springStep, springAt, turnAt, EASE, HUES, N, SHADE };
})();
