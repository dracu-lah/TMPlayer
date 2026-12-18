// Draws one store image from shots.js: shot.html?id=<id>.
//
// The system (after the Google TV phone set, see design/store-references/ANALYSIS.md): a near black
// ground, a thin strip in two or four of the app's accent tones along the top edge with a faint haze
// under it, a large centred white caption in regular weight, a plain vector device lower in the
// frame and cropped at the bottom, and one section of the real screen lifted out of it as a larger
// card with a glow outline in one accent tone, so the eye lands on that section.
//
// Items, drawn in order: phone, tablet and tv (a capture inside a drawn device, phone and tablet with
// a status bar reading 9:30), glow (a cropped part of a capture, lifted, with a glow outline), tile
// (a cropped part of a capture, rounded, for the first shot's wall), bare (a whole capture with no
// device), mark (the logo and the name) and text. Positions are in base units: the canvas width over
// the layout's base width (1080 phone, 1920 tablet, 1024 feature graphic, 1280 banner), so the 7 and
// 10 inch tablets are one design at two sizes. Captures are never recoloured.
(function () {
  const id = new URLSearchParams(location.search).get("id");
  const spec = window.SHOTS.find((s) => s.id === id);
  const canvas = document.getElementById("canvas");
  if (!spec) { canvas.textContent = "unknown id " + id; return; }
  const [W, H] = spec.size;
  const base = { 1080: 1080, 1024: 1024, 1280: 1280, 512: 512 }[W] || 1920;
  const u = W / base;
  const px = (n) => n * u + "px";
  Object.assign(canvas.style, { width: W + "px", height: H + "px", background: "#050507" });

  // The dark theme primaries of the app's accent families (ui/.../theme/Palette.kt): the default
  // blue, Violet, Orange (coral), Emerald and Amber. The strip uses the first four.
  const TONES = {
    blue: "#79D0F5", violet: "#D6BAFF", coral: "#FFB68D", green: "#65DCA8", amber: "#F0BF5E", white: "#F2F4F5",
  };
  const STRIP = ["blue", "violet", "coral", "green"];
  const INK = "#F2F4F5";
  const rgba = (hex, a) => {
    const n = parseInt(hex.slice(1), 16);
    return `rgba(${n >> 16}, ${(n >> 8) & 255}, ${n & 255}, ${a})`;
  };

  const el = (tag, cls, parent, style) => {
    const node = document.createElement(tag);
    if (cls) node.className = cls;
    if (style) Object.assign(node.style, style);
    (parent || canvas).appendChild(node);
    return node;
  };
  const img = (src, cls, parent, style) => { const i = el("img", cls, parent, style); i.src = src; return i; };

  // The strip along the top edge, and the same colours as a haze fading out below it.
  if (spec.strip) {
    const names = spec.strip === "all" ? STRIP : spec.strip;
    const grad = `linear-gradient(90deg, ${names.map((n) => TONES[n]).join(", ")})`;
    const haze = spec.haze != null ? spec.haze : 0.22;
    el("div", "layer", canvas, {
      left: "0", top: "0", width: "100%", height: H * 0.12 + "px", background: grad, opacity: String(haze),
      maskImage: "linear-gradient(180deg, #000 0%, rgba(0,0,0,0.35) 35%, transparent 100%)",
      webkitMaskImage: "linear-gradient(180deg, #000 0%, rgba(0,0,0,0.35) 35%, transparent 100%)",
    });
    el("div", "layer", canvas, { left: "0", top: "0", width: "100%", height: Math.max(4, Math.round(H * 0.0055)) + "px", background: grad, zIndex: "6" });
  }

  // A generic Android status bar: 9:30, wifi, signal and a full battery. No carrier, no alarm,
  // no notification icon.
  const STATUS = (w, h, tablet) => {
    const f = h * (tablet ? 0.5 : 0.44), y = h * 0.66, r = w - h * (tablet ? 0.9 : 1.1);
    const s = h * 0.36;
    return `<svg viewBox="0 0 ${w} ${h}" xmlns="http://www.w3.org/2000/svg">
      <text x="${h * (tablet ? 0.9 : 1.1)}" y="${y}" font-family="Poppins" font-weight="500" font-size="${f}" fill="#fff">9:30</text>
      <g fill="#fff">
        <path d="M${r - s * 3.95} ${y + s * 0.02} L${r - s * 3.95 - s * 0.98} ${y - s * 0.96} A${s * 1.39} ${s * 1.39} 0 0 1 ${r - s * 3.95 + s * 0.98} ${y - s * 0.96} Z"/>
        <path d="M${r - s * 2.55} ${y} L${r - s * 1.3} ${y} L${r - s * 1.3} ${y - s * 1.25} Z"/>
        <rect x="${r - s * 0.78}" y="${y - s * 1.32}" width="${s * 0.62}" height="${s * 1.34}" rx="${s * 0.12}"/>
        <rect x="${r - s * 0.6}" y="${y - s * 1.44}" width="${s * 0.26}" height="${s * 0.14}" rx="${s * 0.04}"/>
      </g>
    </svg>`;
  };

  // The strip under the status bar takes the capture's own top colour, so the app's background
  // continues up into it.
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

  // Capture sizes per form factor, as tools/capture.py takes them: build/shots/<form>/<name>.png.
  const FORMS = {
    "phone": [1080, 2400], "phone-land": [2400, 1080], "tablet-7": [1920, 1200], "tablet-10": [2560, 1600],
    "tablet-7-wide": [1920, 1080], "tablet-10-wide": [2560, 1440], "tv": [1920, 1080],
  };
  const SHOTS_DIR = "../../../build/shots/";
  for (const it of spec.items || []) {
    if (it.shot && !it.shot.startsWith("../")) it.shot = SHOTS_DIR + it.shot;
    if (it.shot) it.capture = FORMS[it.shot.slice(SHOTS_DIR.length).split("/")[0]];
  }

  const place = (node, it, extra) => {
    Object.assign(node.style, { left: px(it.x), top: px(it.y), width: px(it.w), zIndex: String(it.z || 1) }, extra || {});
    return node;
  };

  // A plain vector device: a thin grey rim, a black bezel and the screen, rounded like the device.
  // No brand, no shadow. The phone gets a punch-hole camera and a side key, the TV a low foot.
  const device = (it, kind) => {
    const [cw, ch] = it.capture;
    const rim = it.w * { phone: 0.009, tablet: 0.005, tv: 0.004 }[kind];
    const bezel = it.w * { phone: 0.025, tablet: 0.018, tv: 0.007 }[kind];
    const sw = it.w - 2 * (rim + bezel);
    const statusH = kind === "phone" ? sw * 0.062 : kind === "tablet" ? sw * 0.026 : 0;
    const height = 2 * (rim + bezel) + statusH + sw * (ch / cw);
    const radius = { phone: it.w * 0.115, tablet: it.w * 0.034, tv: it.w * 0.01 }[kind];
    const z = String(it.z || 1);
    if (kind === "phone") {
      el("div", null, canvas, { position: "absolute", left: px(it.x + it.w - rim * 0.4), top: px(it.y + it.w * 0.42), width: px(rim * 1.6), height: px(it.w * 0.15), borderRadius: px(rim), background: "#3A3C41", zIndex: z });
    }
    const d = place(el("div", "device"), it, {
      height: px(height), padding: px(rim), borderRadius: px(radius),
      background: "linear-gradient(155deg, #4A4C51 0%, #242528 30%, #18191B 70%, #2F3134 100%)",
    });
    const bez = el("div", "bezel", d, { padding: px(bezel), borderRadius: px(radius - rim) });
    const screen = el("div", "screen", bez, { borderRadius: px(Math.max(radius - rim - bezel, 0)) });
    if (statusH) {
      const strip = el("div", "status", screen, { height: px(statusH) });
      strip.innerHTML = STATUS(sw * u, statusH * u, kind === "tablet");
      if (kind === "phone") {
        const dot = statusH * 0.42;
        el("div", null, strip, { position: "absolute", left: px(sw / 2 - dot / 2), top: px(statusH / 2 - dot / 2 + statusH * 0.04), width: px(dot), height: px(dot), borderRadius: "50%", background: "#000", boxShadow: `0 0 0 ${px(dot * 0.12)} #1B1C1F` });
      }
      topColour(img(it.shot, "app", screen), strip);
    } else {
      img(it.shot, "app", screen);
    }
    if (kind === "tv") {
      el("div", null, canvas, { position: "absolute", left: px(it.x + it.w * 0.36), top: px(it.y + height), width: px(it.w * 0.28), height: px(it.w * 0.014), background: "linear-gradient(180deg, #2C2E32, #1D1E21)", borderRadius: `0 0 ${px(it.w * 0.006)} ${px(it.w * 0.006)}`, zIndex: z });
    }
    return d;
  };

  // A part of a capture, [sx, sy, sw, sh] in capture pixels, drawn it.w wide. padb adds that many
  // capture pixels of the card's own fill under the crop, for a section that ends right above a bar.
  const crop = (it, extra) => {
    const [cw, ch] = it.capture;
    const [sx, sy, sw, sh] = it.src || [0, 0, cw, ch];
    const k = it.w / sw;
    const c = place(el("div", "card"), it, { height: px((sh + (it.padb || 0)) * k), borderRadius: px(it.radius != null ? it.radius : 28), ...extra });
    img(it.shot, null, c, { width: px(cw * k), height: px(ch * k), left: px(-sx * k), top: px(-sy * k) });
    if (it.padb) el("div", null, c, { position: "absolute", left: "0", right: "0", bottom: "0", top: px(sh * k), background: "inherit" });
    return c;
  };

  // The lifted section: a solid outline of 3 to 4 px in the accent tone just outside the crop, so it
  // never covers the section, a soft glow in the same tone and a deep shadow that lifts it off the
  // device.
  const glow = (it) => {
    const col = TONES[it.glow || "blue"];
    const line = it.line != null ? it.line : W > 2000 ? 4 : 3.5;
    return crop(it, {
      boxShadow: [
        `0 0 0 ${line}px ${col}`,
        `0 0 ${px(18)} ${line}px ${rgba(col, 0.7)}`,
        `0 0 ${px(64)} ${px(10)} ${rgba(col, 0.3)}`,
        `0 ${px(26)} ${px(70)} rgba(0, 0, 0, 0.85)`,
      ].join(", "),
      background: "#0C0E10",
    });
  };

  if (spec.caption) {
    const c = spec.caption;
    const box = el("div", "cap", canvas, { left: "0", top: px(c.y), width: "100%", textAlign: "center", padding: `0 ${px(c.pad != null ? c.pad : 60)}` });
    el("h1", null, box, { fontSize: px(c.size), color: INK }).textContent = c.text;
  }

  for (const it of spec.items || []) {
    if (it.type === "phone" || it.type === "tablet" || it.type === "tv") device(it, it.type);
    else if (it.type === "glow") glow(it);
    else if (it.type === "tile") crop(it, { boxShadow: `0 ${px(14)} ${px(40)} rgba(0, 0, 0, 0.7)` });
    else if (it.type === "bare") crop(it);
    else if (it.type === "text") {
      place(el("div", "layer"), it, { fontSize: px(it.size), whiteSpace: "pre-line", fontWeight: String(it.weight || 400), lineHeight: String(it.lh || 1.2), letterSpacing: "-0.01em", color: INK, textAlign: it.align || "left" }).textContent = it.text;
    } else if (it.type === "mark") {
      const m = place(el("div", "layer"), it, { display: "flex", alignItems: "center", justifyContent: it.align === "center" ? "center" : "flex-start", gap: px(it.size * 0.4) });
      img("../../../site/public/logo.svg", null, m, { width: px(it.size * 1.4), height: px(it.size * 1.4) });
      el("div", null, m, { fontSize: px(it.size), fontWeight: "500", letterSpacing: "-0.02em", color: INK }).textContent = "TMPlayer";
    } else if (it.type === "banner") {
      // The TV banner as drawn on 2026-12-05 (kept): its backdrop, the mark and the name.
      img(it.bg, "layer", canvas, { inset: "0", width: "100%", height: "100%", objectFit: "cover" });
      const box = el("div", "layer", canvas, { inset: "0", display: "flex", alignItems: "center", justifyContent: "center", gap: px(40) });
      img("../../../site/public/logo.svg", null, box, { width: px(220), height: px(220) });
      el("div", null, box, { fontSize: px(150), fontWeight: "600", letterSpacing: "-0.03em", color: "#fff" }).textContent = "TMPlayer";
    } else if (it.type === "app-icon") {
      // The gray card on the soft white ground, square: Play rounds the corners itself.
      const box = el("div", "layer", canvas, { inset: "0", background: "#F6F7FB" });
      img("icon.svg", null, box, { width: "100%", height: "100%", display: "block" });
    }
  }
})();
