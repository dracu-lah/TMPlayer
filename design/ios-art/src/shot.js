// Draws one iPhone or iPad picture from shots.js: shot.html?id=<id>.
//
// Apple's style (design/store-references/ANALYSIS.md): a flat ground per picture (F2F2F2, black or
// one brand colour), a caption of a bold line and a regular line, and a drawn device: a vector
// iPhone with the Dynamic Island and thin bezels, or a landscape iPad Pro. A soft grey shadow only on
// light grounds. Positions are canvas pixels. Captures (build/ios-shots, scripts/ios-store-pictures.py)
// are never recoloured.
//
// The hook (the one photo) composites our own capture onto the screen of a photo the owner makes in
// Gemini (design/ios-art/PROMPTS.md): the screen is flat chroma green, keyed out, and the capture is
// warped onto its four corners. Until the photo exists the picture draws its fallback layout.
(function () {
  const params = new URLSearchParams(location.search);
  const spec = window.SHOTS.find((s) => s.id === params.get("id"));
  const canvas = document.getElementById("canvas");
  if (!spec) { canvas.textContent = "unknown id " + params.get("id"); return; }
  const [W, H] = spec.size;
  Object.assign(canvas.style, { width: W + "px", height: H + "px", background: spec.bg || "#000" });

  const SHOTS_DIR = "../../../build/ios-shots/";
  // Caption colours per ground. key is TMPlayer's accent: the app's sky blue on dark grounds, the
  // brand blue on light ones (site/ --primary), plain white on the brand ground and on the photo.
  const TONES = {
    light: { bold: "#1D1D1F", regular: "#6E6E73", key: "#1B64DA" },
    dark: { bold: "#FFFFFF", regular: "#A1A1A6", key: "#79D0F5" },
    brand: { bold: "#FFFFFF", regular: "rgba(255,255,255,0.84)", key: "#FFFFFF" },
    photo: { bold: "#FFFFFF", regular: "rgba(255,255,255,0.80)", key: "#FFFFFF" },
  };

  const el = (tag, cls, parent, style) => {
    const node = document.createElement(tag);
    if (cls) node.className = cls;
    if (style) Object.assign(node.style, style);
    (parent || canvas).appendChild(node);
    return node;
  };
  const px = (n) => n + "px";

  // "Every chat, [a library.]": the bracketed phrase takes the key colour.
  const rich = (node, text, key) => {
    for (const part of text.split(/(\[[^\]]+\])/)) {
      if (!part) continue;
      if (part.startsWith("[")) el("span", null, node, { color: key }).textContent = part.slice(1, -1);
      else node.appendChild(document.createTextNode(part));
    }
  };

  const caption = (c) => {
    const tone = TONES[c.tone];
    const box = el("div", "cap", canvas, {
      left: px(c.x != null ? c.x : 0), width: px(c.w != null ? c.w : W), textAlign: c.align || "center",
      padding: c.x != null ? "0" : `0 ${px(W * 0.07)}`,
    });
    if (c.bottom != null) box.style.bottom = px(c.bottom); else box.style.top = px(c.y);
    if (c.bold) rich(el("p", "bold", box, { fontSize: px(c.size), color: tone.bold }), c.bold, tone.key);
    if (c.regular) rich(el("p", "regular", box, { fontSize: px(c.size), color: tone.regular }), c.regular, tone.key);
  };

  // iOS status bars, white, in points: iPhone 440 x 62 (9:41 beside the Dynamic Island, signal, wifi,
  // a full battery), iPad 1376 x 24 (9:41 and the date, wifi, 100% and the battery). No carrier.
  const wifi = (cx, base, s) => {
    const arc = (r) => `M${cx - r * 0.7071} ${base - r * 0.7071} A${r} ${r} 0 0 1 ${cx + r * 0.7071} ${base - r * 0.7071}`;
    return `<path d="M${cx} ${base} L${cx - 2.6 * s} ${base - 2.6 * s} A${3.68 * s} ${3.68 * s} 0 0 1 ${cx + 2.6 * s} ${base - 2.6 * s} Z"/>
      <g fill="none" stroke="#fff" stroke-width="${1.9 * s}" stroke-linecap="round"><path d="${arc(7.1 * s)}"/><path d="${arc(10.6 * s)}"/></g>`;
  };
  const battery = (x, cy, s) => `
      <rect x="${x}" y="${cy - 6 * s}" width="${24.5 * s}" height="${12 * s}" rx="${3.6 * s}" fill="none" stroke="#fff" stroke-opacity="0.4" stroke-width="${1 * s}"/>
      <rect x="${x + 2 * s}" y="${cy - 4 * s}" width="${20.5 * s}" height="${8 * s}" rx="${2 * s}"/>
      <rect x="${x + 25.6 * s}" y="${cy - 2.1 * s}" width="${1.5 * s}" height="${4.2 * s}" rx="${0.7 * s}" fill-opacity="0.4"/>`;
  const STATUS = {
    iphone: () => {
      const cy = 29.7, base = cy + 5.6;
      const bars = [4, 6.3, 8.7, 11].map((h, i) => `<rect x="${324 + i * 4.9}" y="${base - h}" width="3.1" height="${h}" rx="0.9"/>`).join("");
      return { w: 440, h: 62, svg: `
        <text x="79" y="${cy + 6.2}" text-anchor="middle" font-family="Poppins" font-weight="600" font-size="17" fill="#fff">9:41</text>
        <g fill="#fff">${bars}${wifi(354, base, 1)}${battery(368, cy, 1)}</g>` };
    },
    ipad: () => {
      const cy = 12.5;
      return { w: 1376, h: 24, svg: `
        <text x="22" y="${cy + 4.6}" font-family="Poppins" font-weight="600" font-size="13.5" fill="#fff">9:41<tspan dx="7" font-weight="500">Tue Jan 9</tspan></text>
        <g fill="#fff">${wifi(1286, cy + 5, 0.9)}
        <text x="1300" y="${cy + 4.6}" font-family="Poppins" font-weight="500" font-size="12.5">100%</text>
        ${battery(1329, cy, 0.9)}</g>` };
    },
  };

  // The capture's own top colour, for the status strip above a capture taken below the status bar.
  const topColour = (image, strip) => {
    const probe = () => {
      const c = document.createElement("canvas");
      c.width = image.naturalWidth; c.height = 6;
      const g = c.getContext("2d");
      g.drawImage(image, 0, 0);
      const d = g.getImageData(0, 0, c.width, 6).data;
      let r = 0, gr = 0, b = 0, n = 0;
      for (let i = 0; i < d.length; i += 4 * 7) { r += d[i]; gr += d[i + 1]; b += d[i + 2]; n++; }
      strip.style.background = `rgb(${r / n | 0},${gr / n | 0},${b / n | 0})`;
    };
    if (image.complete && image.naturalWidth) probe(); else image.addEventListener("load", probe);
  };

  // What a screen shows: the capture and, by `status`, the status bar in a strip above it ("strip",
  // for a capture taken below the status bar), over it ("over", Home's picture runs under it) or none
  // (the player, where iOS hides it). `indicator` draws the home indicator.
  const screenContent = (parent, sw, sh, s) => {
    const landscape = !!s.landscape;
    const points = s.kind === "ipad" ? 1376 : landscape ? 956 : 440;
    const pt = sw / points;
    const bar = s.status && s.status !== "none" ? STATUS[s.kind]() : null;
    const barH = bar ? bar.h * pt : 0;
    const image = el("img", "app", parent, { top: px(s.status === "strip" ? barH : 0) });
    image.src = SHOTS_DIR + s.shot;
    if (s.status === "strip") {
      const strip = el("div", "abs", parent, { left: "0", top: "0", width: "100%", height: px(barH + 1) });
      topColour(image, strip);
    }
    if (bar) {
      const svg = el("div", "abs", parent, { left: "0", top: "0", width: "100%", height: px(barH), zIndex: "2" });
      svg.innerHTML = `<svg viewBox="0 0 ${bar.w} ${bar.h}" width="${sw}" height="${barH}" xmlns="http://www.w3.org/2000/svg">${bar.svg}</svg>`;
    }
    if (s.indicator) {
      const iw = (s.kind === "ipad" ? 320 : landscape ? 210 : 140) * pt;
      el("div", "abs", parent, { left: px((sw - iw) / 2), top: px(sh - 13 * pt), width: px(iw), height: px(5 * pt), borderRadius: px(3 * pt), background: "rgba(255,255,255,0.92)", zIndex: "2" });
    }
  };

  // A vector device around a screen. iPhone 17 Pro Max proportions (screen 440 x 956 points, a
  // titanium edge, a thin black border, the Dynamic Island 126 x 37 points, 11 from the top, side
  // buttons); iPad Pro 13 inch in landscape (screen 1376 x 1032 points, even bezels, the front
  // camera in the long top bezel). it.w is the drawn width. Shadow on light grounds only.
  const device = (it) => {
    const ipad = it.type === "ipad";
    const landscape = ipad || !!it.landscape;
    let short, edge, border, radius, sw, sh, DW, DH;
    if (ipad) {
      DW = it.w; edge = DW * 0.0045; border = DW * 0.0265;
      sw = DW - 2 * (edge + border); sh = sw * 1032 / 1376; DH = sh + 2 * (edge + border);
      radius = DW * 0.042;
    } else {
      // Width of the phone held upright: the drawn width, or the drawn height when on its side.
      const bezel = 0.011 + 0.019;
      short = landscape ? it.w / ((1 - 2 * bezel) * 956 / 440 + 2 * bezel) : it.w;
      edge = short * 0.011; border = short * 0.019;
      const a = short - 2 * (edge + border), b = a * 956 / 440;
      [sw, sh] = landscape ? [b, a] : [a, b];
      DW = sw + 2 * (edge + border); DH = sh + 2 * (edge + border);
      radius = short * 0.152;
    }
    const dark = it.ground === "dark";
    const wrap = el("div", "abs", canvas, { left: px(it.x), top: px(it.y), width: px(DW), height: px(DH), zIndex: String(it.z || 1) });
    const metal = dark
      ? "linear-gradient(135deg, #6B6B70 0%, #3A3A3D 22%, #57575B 50%, #2E2E31 78%, #5C5C60 100%)"
      : "linear-gradient(135deg, #5A5A5E 0%, #2C2C2E 22%, #48484C 50%, #232325 78%, #4A4A4E 100%)";
    // Side buttons, behind the body: [side, start, length] as fractions of the long side.
    if (!ipad) {
      const nub = short * 0.0075;
      const buttons = [["a", 0.168, 0.034], ["a", 0.238, 0.062], ["a", 0.318, 0.062], ["b", 0.262, 0.095]];
      for (const [side, start, length] of buttons) {
        const style = { background: metal, borderRadius: px(nub) };
        if (!landscape) Object.assign(style, { top: px(DH * start), height: px(DH * length), width: px(nub * 2), left: side === "a" ? px(-nub) : px(DW - nub) });
        else Object.assign(style, { left: px(DW * start), width: px(DW * length), height: px(nub * 2), top: side === "a" ? px(DH - nub) : px(-nub) });
        el("div", "abs", wrap, style);
      }
    } else {
      // Top button and volume keys on the iPad's edges, as thin as the edge allows.
      const nub = DW * 0.0035;
      el("div", "abs", wrap, { left: px(DW * 0.06), top: px(-nub), width: px(DW * 0.045), height: px(nub * 2), background: metal, borderRadius: px(nub) });
      el("div", "abs", wrap, { left: px(DW - nub), top: px(DH * 0.09), width: px(nub * 2), height: px(DH * 0.07), background: metal, borderRadius: px(nub) });
      el("div", "abs", wrap, { left: px(DW - nub), top: px(DH * 0.175), width: px(nub * 2), height: px(DH * 0.07), background: metal, borderRadius: px(nub) });
    }
    const body = el("div", "abs", wrap, {
      inset: "0", borderRadius: px(radius), background: metal,
      boxShadow: it.shadow ? "0 18px 36px rgba(0,0,0,0.13)" : dark ? "inset 0 0 0 1px rgba(255,255,255,0.10)" : "none",
    });
    const black = el("div", "abs", body, { inset: px(edge), borderRadius: px(radius - edge), background: "#000" });
    const screen = el("div", "screen", black, { left: px(border), top: px(border), width: px(sw), height: px(sh), borderRadius: px(Math.max(radius - edge - border, 0)) });
    screenContent(screen, sw, sh, { ...it, kind: ipad ? "ipad" : "iphone", landscape });
    if (!ipad) {
      const iw = sw / (landscape ? 956 : 440) * 126, ih = sw / (landscape ? 956 : 440) * 37.33, gap = sw / (landscape ? 956 : 440) * 11;
      const island = landscape
        ? { left: px(border + gap), top: px(border + (sh - iw) / 2), width: px(ih), height: px(iw) }
        : { left: px(border + (sw - iw) / 2), top: px(border + gap), width: px(iw), height: px(ih) };
      el("div", "abs", black, { ...island, borderRadius: px(ih / 2), background: "#000", zIndex: "3" });
    } else {
      const dot = DW * 0.0036;
      el("div", "abs", black, { left: px((DW - 2 * edge - dot) / 2), top: px((border - dot) / 2), width: px(dot), height: px(dot), borderRadius: "50%", background: "#1A1C22", boxShadow: "inset 0 0 0 1px #2A2D36" });
    }
    return wrap;
  };

  // A capture full bleed, no frame (Apple's bare UI shots), with the status bar when asked.
  const full = (it) => {
    const screen = el("div", "screen", canvas, { left: "0", top: "0", width: px(W), height: px(H) });
    screenContent(screen, W, H, it);
  };

  // Text light: four device glyphs drawn for the purpose, each beside its word ("Phone. Tablet. TV.
  // Computer."). Flat near-black bodies, each screen in the brand blue with a play mark. Not any
  // maker's product. it.rows are the rows' centres in canvas pixels.
  const wall = (it) => {
    const ink = "#1D1D1F", gx = 350, tx = 680;
    const play = (cx, cy, r) => `<circle cx="${cx}" cy="${cy}" r="${r}" fill="rgba(255,255,255,0.16)"/><path d="M${cx - r * 0.32} ${cy - r * 0.46} L${cx + r * 0.5} ${cy} L${cx - r * 0.32} ${cy + r * 0.46} Z" fill="#fff" stroke="#fff" stroke-width="${r * 0.1}" stroke-linejoin="round"/>`;
    const slab = (cx, cy, w, h, r, inset, sr) => `
      <rect x="${cx - w / 2}" y="${cy - h / 2}" width="${w}" height="${h}" rx="${r}" fill="${ink}"/>
      <rect x="${cx - w / 2 + inset}" y="${cy - h / 2 + inset}" width="${w - 2 * inset}" height="${h - 2 * inset}" rx="${sr}" fill="url(#screen)"/>`;
    const glyphs = {
      phone: (cy) => slab(gx, cy, 214, 436, 46, 11, 36) + `<rect x="${gx - 23}" y="${cy - 207}" width="46" height="14" rx="7" fill="${ink}"/>` + play(gx, cy, 44),
      tablet: (cy) => slab(gx, cy, 336, 446, 32, 17, 16) + play(gx, cy, 52),
      tv: (cy) => slab(gx, cy - 14, 520, 293, 16, 12, 6) + `<rect x="${gx - 22}" y="${cy + 132}" width="44" height="20" fill="${ink}"/><rect x="${gx - 100}" y="${cy + 150}" width="200" height="14" rx="7" fill="${ink}"/>` + play(gx, cy - 14, 56),
      computer: (cy) => slab(gx, cy - 14, 450, 290, 20, 14, 6) + `<path d="M${gx - 262} ${cy + 131} H${gx + 262} V${cy + 145} Q${gx + 262} ${cy + 157} ${gx + 250} ${cy + 157} H${gx - 250} Q${gx - 262} ${cy + 157} ${gx - 262} ${cy + 145} Z" fill="#3A3A3C"/><rect x="${gx - 40}" y="${cy + 131}" width="80" height="8" rx="4" fill="${ink}"/>` + play(gx, cy - 14, 52),
    };
    const words = { phone: "Phone.", tablet: "Tablet.", tv: "TV.", computer: "Computer." };
    const rows = Object.keys(glyphs).map((k, i) => glyphs[k](it.rows[i]) +
      `<text x="${tx}" y="${it.rows[i] + 37}" font-family="Poppins" font-weight="700" font-size="104" letter-spacing="-1.5" fill="${ink}">${words[k]}</text>`).join("");
    const box = el("div", "abs", canvas, { left: "0", top: "0", width: px(W), height: px(H) });
    box.innerHTML = `<svg viewBox="0 0 ${W} ${H}" width="${W}" height="${H}" xmlns="http://www.w3.org/2000/svg">
      <defs><linearGradient id="screen" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#2E7BEF"/><stop offset="1" stop-color="#0F4BB0"/></linearGradient></defs>
      ${rows}</svg>`;
  };

  const draw = (items) => {
    for (const it of items || []) {
      if (it.type === "iphone" || it.type === "ipad") device(it);
      else if (it.type === "full") full(it);
      else if (it.type === "wall") wall(it);
    }
  };

  // Solves the 3x3 projective map taking the rectangle w x h onto the quad p (top left, top right,
  // bottom right, bottom left) and returns it as a CSS matrix3d.
  const homography = (w, h, p) => {
    const src = [[0, 0], [w, 0], [w, h], [0, h]];
    const A = [], B = [];
    for (let i = 0; i < 4; i++) {
      const [x, y] = src[i], [u, v] = p[i];
      A.push([x, y, 1, 0, 0, 0, -u * x, -u * y]); B.push(u);
      A.push([0, 0, 0, x, y, 1, -v * x, -v * y]); B.push(v);
    }
    for (let c = 0; c < 8; c++) {
      let best = c;
      for (let r = c + 1; r < 8; r++) if (Math.abs(A[r][c]) > Math.abs(A[best][c])) best = r;
      [A[c], A[best]] = [A[best], A[c]]; [B[c], B[best]] = [B[best], B[c]];
      for (let r = 0; r < 8; r++) {
        if (r === c) continue;
        const f = A[r][c] / A[c][c];
        for (let k = c; k < 8; k++) A[r][k] -= f * A[c][k];
        B[r] -= f * B[c];
      }
    }
    const m = B.map((b, i) => b / A[i][i]);
    return `matrix3d(${m[0]},${m[3]},0,${m[6]},${m[1]},${m[4]},0,${m[7]},0,0,1,0,${m[2]},${m[5]},0,1)`;
  };

  // The hook: the owner's photo (cover fit), its chroma green screen keyed out and our capture warped
  // onto the screen's corners beneath it, so fingers over the glass stay in front. `corners` in the
  // spec (photo pixels, TL TR BR BL) replaces the green search for a photo with a plain black screen.
  const photo = (p, onMissing) => {
    const image = new Image();
    image.onerror = onMissing;
    image.onload = () => {
      const pw = image.naturalWidth, ph = image.naturalHeight;
      const c = document.createElement("canvas");
      c.width = pw; c.height = ph;
      const g = c.getContext("2d");
      g.drawImage(image, 0, 0);
      const data = g.getImageData(0, 0, pw, ph);
      const d = data.data;
      let corners = p.corners, keyed = 0;
      const ext = [[Infinity], [-Infinity], [-Infinity], [-Infinity]]; // min x+y, max x-y, max x+y, max y-x
      for (let i = 0, n = 0; i < d.length; i += 4, n++) {
        const r = d[i], gr = d[i + 1], b = d[i + 2];
        const spill = gr - Math.max(r, b);
        if (spill > 30) {
          const x = n % pw, y = (n / pw) | 0;
          d[i + 3] = Math.round(255 * Math.max(0, Math.min(1, (90 - spill) / 60)));
          d[i + 1] = Math.max(r, b);
          if (spill > 90) {
            keyed++;
            if (x + y < ext[0][0]) ext[0] = [x + y, x, y];
            if (x - y > ext[1][0]) ext[1] = [x - y, x, y];
            if (x + y > ext[2][0]) ext[2] = [x + y, x, y];
            if (y - x > ext[3][0]) ext[3] = [y - x, x, y];
          }
        }
      }
      if (!corners && keyed > pw * ph * 0.01) {
        // The extreme green points sit on the screen's rounded corners, inside the true corners:
        // push them 4 percent out from the centre. The photo's bezel covers any overshoot.
        const found = ext.map((e) => [e[1], e[2]]);
        const cx = found.reduce((a, q) => a + q[0], 0) / 4, cy = found.reduce((a, q) => a + q[1], 0) / 4;
        corners = found.map(([x, y]) => [cx + (x - cx) * 1.04, cy + (y - cy) * 1.04]);
      }
      if (!corners) { onMissing(); return; }
      g.putImageData(data, 0, 0);
      const k = Math.max(W / pw, H / ph), ox = (W - pw * k) / 2, oy = (H - ph * k) / 2;
      const quad = corners.map(([x, y]) => [ox + x * k, oy + y * k]);
      const [cw, ch] = p.screen.landscape ? [2868, 1320] : [1320, 2868];
      const sw = p.screen.kind === "ipad" ? 2752 : cw, sh = p.screen.kind === "ipad" ? 2064 : ch;
      const screen = el("div", "screen", canvas, { left: "0", top: "0", width: px(sw), height: px(sh), transformOrigin: "0 0", transform: homography(sw, sh, quad), zIndex: "1" });
      screenContent(screen, sw, sh, p.screen);
      const front = el("img", "abs", canvas, { left: px(ox), top: px(oy), width: px(pw * k), height: px(ph * k), zIndex: "2" });
      front.src = c.toDataURL("image/png");
      // A soft dark fade under the bottom caption.
      el("div", "abs", canvas, { left: "0", right: "0", bottom: "0", height: px(H * 0.34), zIndex: "3", background: "linear-gradient(to bottom, rgba(0,0,0,0), rgba(0,0,0,0.62))" });
    };
    image.src = p.src;
  };

  if (spec.caption) caption(spec.caption);
  if (spec.photo && params.get("photo") !== "0") photo(spec.photo, () => draw(spec.fallback));
  else if (spec.photo) draw(spec.fallback);
  draw(spec.items);
})();
