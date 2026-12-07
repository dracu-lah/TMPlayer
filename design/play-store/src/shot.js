// Draws one store image from shots.js: shot.html?id=<id>.
//
// A shot is a tonal backdrop (TONES), an optional caption and a list of items drawn in order:
// phone, tablet and tv (a thin flat outline around a capture, the phone and tablet with a drawn
// status bar reading 9:30), card (a cropped part of a capture, lifted), bare (a whole capture as a
// rounded screen with no outline), icon, text and mark (the logo and the name). Positions are in
// base units: the canvas width over the layout's base width (1080 phone, 1920 tablet, 1024 feature
// graphic, 1280 banner), so the 7 and 10 inch tablets are one design at two sizes. Captures are
// never recoloured: the tone only colours what is around them.
(function () {
  const id = new URLSearchParams(location.search).get("id");
  const spec = window.SHOTS.find((s) => s.id === id);
  const canvas = document.getElementById("canvas");
  if (!spec) { canvas.textContent = "unknown id " + id; return; }
  const [W, H] = spec.size;
  // Base width: the phone canvas, the 7 inch tablet (the 10 inch is the same design larger), the
  // feature graphic, the banner, the icon.
  const base = { 1080: 1080, 1024: 1024, 1280: 1280, 512: 512 }[W] || 1920;
  const u = W / base;
  const px = (n) => n * u + "px";
  Object.assign(canvas.style, { width: W + "px", height: H + "px" });

  // Material 3 container tones from ui/.../theme/Palette.kt (the app's accent families), lightened
  // or deepened for a backdrop. ink is the caption, key the phrase in the primary tone, frame the
  // device outline.
  const TONES = {
    "blue": { bg: "#DDF2FB", ink: "#001F28", key: "#00677F", sub: "#40484C", frame: "#2B3134", light: true },
    "teal-wash": { bg: "linear-gradient(165deg, #C4EAE3 0%, #D9F1EE 48%, #C0E8FF 100%)", ink: "#00201C", key: "#006B5F", sub: "#42655F", frame: "#1F2B29", light: true },
    "violet-dark": { bg: "#1F1830", ink: "#EBDCFF", key: "#D6BAFF", sub: "#CDC2DB", frame: "#4C4358", light: false },
    "amber": { bg: "#FFEFD3", ink: "#251A00", key: "#7A5900", sub: "#6A5D48", frame: "#2E2718", light: true },
    "coral": { bg: "#FFE3D6", ink: "#2E1500", key: "#994710", sub: "#72594C", frame: "#33261F", light: true },
    "navy-dark": { bg: "#0C1F2A", ink: "#E3F4FC", key: "#79D0F5", sub: "#AEB5BB", frame: "#3A4E59", light: false },
    "grey": { bg: "#E7ECF0", ink: "#171C1F", key: "#00677F", sub: "#40484C", frame: "#2B3134", light: true },
    "primary-dark": { bg: "#004D64", ink: "#E3F4FC", key: "#79D0F5", sub: "#BEE9FF", frame: "#3D7E94", light: false },
    "green": { bg: "#DCF3E7", ink: "#002114", key: "#006C49", sub: "#496457", frame: "#1F2B25", light: true },
    "violet": { bg: "#F0E7FF", ink: "#17065F", key: "#6C4BAD", sub: "#645A70", frame: "#2A2335", light: true },
    "teal-dark": { bg: "#0E2724", ink: "#C4EAE3", key: "#59DBC8", sub: "#A8CEC7", frame: "#2B4D47", light: false },
    "blue-deep": { bg: "#C4E8F8", ink: "#001F28", key: "#00677F", sub: "#40484C", frame: "#22292C", light: true },
    "none": { bg: "#000", ink: "#fff", key: "#fff", sub: "#fff", frame: "#000", light: false },
  };
  const tone = TONES[spec.tone || "none"];
  canvas.style.background = tone.bg;
  const lift = tone.light
    ? `0 ${px(14)} ${px(44)} rgba(16, 28, 36, 0.20), 0 ${px(2)} ${px(8)} rgba(16, 28, 36, 0.12)`
    : `0 ${px(18)} ${px(60)} rgba(0, 0, 0, 0.55), 0 0 0 ${px(1.5)} rgba(255, 255, 255, 0.10)`;

  const el = (tag, cls, parent, style) => {
    const node = document.createElement(tag);
    if (cls) node.className = cls;
    if (style) Object.assign(node.style, style);
    (parent || canvas).appendChild(node);
    return node;
  };
  const img = (src, cls, parent, style) => { const i = el("img", cls, parent, style); i.src = src; return i; };

  // "All your videos. [One home.]": the bracketed phrase takes the key tone.
  const rich = (node, text) => {
    for (const part of text.split(/(\[[^\]]+\])/)) {
      if (!part) continue;
      if (part.startsWith("[")) el("span", null, node, { color: tone.key }).textContent = part.slice(1, -1);
      else node.appendChild(document.createTextNode(part));
    }
  };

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
  const captureSize = (path) => FORMS[path.slice(SHOTS_DIR.length).split("/")[0]];
  for (const it of spec.items || []) {
    if (it.shot && !it.shot.startsWith("../")) it.shot = SHOTS_DIR + it.shot;
    if (it.shot) it.capture = captureSize(it.shot);
  }

  const place = (node, it, extra) => {
    Object.assign(node.style, { left: px(it.x), top: px(it.y), width: px(it.w), zIndex: String(it.z || 1) }, extra || {});
    if (it.rotate) node.style.transform = `rotate(${it.rotate}deg)`;
    if (it.blur) node.style.filter = `blur(${px(it.blur)})`;
    if (it.opacity != null) node.style.opacity = String(it.opacity);
    return node;
  };

  // A thin flat outline around a capture, rounded like the device; no shadow, as Google draws it.
  // Phones and tablets get the status bar; the TV shows the capture edge to edge.
  const device = (it, kind) => {
    const [cw, ch] = it.capture;
    const ratio = { phone: 0.021, tablet: 0.0105, tv: 0.009 }[kind];
    const border = it.w * ratio;
    const sw = it.w - 2 * border;
    const statusH = kind === "phone" ? sw * 0.062 : kind === "tablet" ? sw * 0.026 : 0;
    const shotH = sw * (ch / cw);
    const height = border * 2 + statusH + shotH;
    const radius = { phone: it.w * 0.115, tablet: it.w * 0.03, tv: it.w * 0.008 }[kind];
    const d = place(el("div", "device"), it, {
      height: px(height), borderWidth: px(border), borderColor: tone.frame, borderRadius: px(radius),
      boxShadow: it.shadow ? lift : "none",
    });
    const screen = el("div", "screen", d, { borderRadius: px(Math.max(radius - border, 0)) });
    if (statusH) {
      const strip = el("div", "status", screen, { height: px(statusH) });
      strip.innerHTML = STATUS(sw * u, statusH * u, kind === "tablet");
      if (kind === "phone") {
        const dot = statusH * 0.4;
        el("div", null, strip, { position: "absolute", left: px(sw / 2 - dot / 2), top: px(statusH / 2 - dot / 2 + statusH * 0.04), width: px(dot), height: px(dot), borderRadius: "50%", background: "#000" });
      }
      const image = img(it.shot, "app", screen);
      topColour(image, strip);
    } else {
      img(it.shot, "app", screen);
    }
    if (kind === "tv") {
      // A low foot under the panel, the only hint that it is a television.
      el("div", null, canvas, { position: "absolute", left: px(it.x + it.w * 0.39), top: px(it.y + height - 1), width: px(it.w * 0.22), height: px(it.w * 0.018), background: tone.frame, borderRadius: `0 0 ${px(it.w * 0.006)} ${px(it.w * 0.006)}`, zIndex: String(it.z || 1) });
    }
    return d;
  };

  // A part of a capture, [sx, sy, sw, sh] in capture pixels, drawn it.w wide and lifted.
  const card = (it) => {
    const [cw, ch] = it.capture;
    const [sx, sy, sw, sh] = it.src || [0, 0, cw, ch];
    const k = it.w / sw;
    const c = place(el("div", "card"), it, {
      height: px(sh * k), borderRadius: px(it.radius != null ? it.radius : 28), boxShadow: it.flat ? "none" : lift,
    });
    img(it.shot, null, c, { width: px(cw * k), height: px(ch * k), left: px(-sx * k), top: px(-sy * k) });
    return c;
  };

  if (spec.caption) {
    const c = spec.caption;
    const box = el("div", "cap", canvas, {
      left: px(c.x != null ? c.x : 0), top: px(c.y), width: px(c.w != null ? c.w : base), textAlign: c.align || "center",
      padding: c.x != null ? "0" : `0 ${px(70)}`,
    });
    rich(el("h1", null, box, { fontSize: px(c.size), color: tone.ink }), c.text);
    if (c.sub) el("p", null, box, { fontSize: px(c.size * 0.42), color: tone.sub, marginTop: px(c.size * 0.32) }).textContent = c.sub;
  }

  for (const it of spec.items || []) {
    if (it.type === "phone" || it.type === "tablet" || it.type === "tv") device(it, it.type);
    else if (it.type === "card") card(it);
    else if (it.type === "bare") card({ ...it, flat: !it.shadow });
    else if (it.type === "icon") place(img(it.src, "layer"), it, { height: px(it.w), borderRadius: px(it.w * 0.22) });
    else if (it.type === "text") {
      const t = place(el("div", "layer"), it, { fontSize: px(it.size), whiteSpace: "pre-line", fontWeight: String(it.weight || 500), lineHeight: String(it.lh || 1.12), letterSpacing: "-0.02em", color: tone[it.color || "ink"], textAlign: it.align || "left" });
      rich(t, it.text);
    } else if (it.type === "mark") {
      const m = place(el("div", "layer"), it, { display: "flex", alignItems: "center", gap: px(it.size * 0.36) });
      img("../../../site/public/logo.svg", null, m, { width: px(it.size * 1.3), height: px(it.size * 1.3) });
      const name = el("div", null, m, { fontSize: px(it.size), fontWeight: "600", letterSpacing: "-0.02em", color: tone.ink });
      name.textContent = "TMPlayer";
    } else if (it.type === "banner") {
      // The TV banner as drawn on 2026-12-05 (kept): its backdrop, the mark and the name.
      img(it.bg, "layer", canvas, { inset: "0", width: "100%", height: "100%", objectFit: "cover" });
      const box = el("div", "layer", canvas, { inset: "0", display: "flex", alignItems: "center", justifyContent: "center", gap: px(40) });
      img("../../../site/public/logo.svg", null, box, { width: px(220), height: px(220) });
      const name = el("div", null, box, { fontSize: px(150), fontWeight: "600", letterSpacing: "-0.03em", color: "#fff" });
      name.textContent = "TMPlayer";
    } else if (it.type === "app-icon") {
      // The plain mark, square: Play rounds the corners itself.
      const box = el("div", "layer", canvas, { inset: "0", background: "#1E1E28" });
      img("icon.svg", null, box, { width: "100%", height: "100%", display: "block" });
    }
  }
})();
