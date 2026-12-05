// Draws one store image from shots.js: shot.html?id=<id>. Layouts: phone (portrait device under a
// caption), land (a phone on its side), scene (a full bleed lifestyle picture with a caption),
// tablet (landscape device under a caption), feature (the 1024x500 graphic), banner (TV banner),
// icon (the 512 icon). Everything is measured in --u, the canvas width over the layout's base
// width, so the 7 and 10 inch tablet sets are the same design at two sizes.
(function () {
  const id = new URLSearchParams(location.search).get("id");
  const spec = window.SHOTS.find((s) => s.id === id);
  const canvas = document.getElementById("canvas");
  if (!spec) { canvas.textContent = "unknown id " + id; return; }
  const [W, H] = spec.size;
  const base = { phone: 1080, land: 1080, scene: 1080, tablet: 1920, tscene: 1920, feature: 1024, banner: 1280, icon: 512 }[spec.layout];
  const u = W / base;
  const px = (n) => n * u + "px";
  document.documentElement.style.setProperty("--u", String(u));
  Object.assign(canvas.style, { width: W + "px", height: H + "px" });

  const el = (tag, cls, parent, style) => {
    const node = document.createElement(tag);
    if (cls) node.className = cls;
    if (style) Object.assign(node.style, style);
    (parent || canvas).appendChild(node);
    return node;
  };
  const img = (src, cls, parent, style) => { const i = el("img", cls, parent, style); i.src = src; return i; };
  const BG = (name) => "../art/raw/" + name + ".jpg";

  // A generic status bar: 9:41, signal, wifi, a full battery. No carrier, no alarm, no notification.
  const STATUS = (w, h) => `
    <svg viewBox="0 0 ${w} ${h}" width="${w}" height="${h}" xmlns="http://www.w3.org/2000/svg" style="width:100%;height:100%">
      <text x="${h * 1.1}" y="${h * 0.68}" font-family="Poppins" font-weight="500" font-size="${h * 0.5}" fill="#fff">9:41</text>
      <g transform="translate(${w - h * 3.9} ${h * 0.27})" fill="#fff">
        <path d="M0 ${h * 0.46} L${h * 0.46} 0 L${h * 0.46} ${h * 0.46} Z"/>
      </g>
      <g transform="translate(${w - h * 3.15} ${h * 0.24})" fill="#fff">
        <path d="M${h * 0.27} ${h * 0.5} L0 ${h * 0.17} A${h * 0.42} ${h * 0.42} 0 0 1 ${h * 0.54} ${h * 0.17} Z"/>
      </g>
      <g transform="translate(${w - h * 2.35} ${h * 0.3})">
        <rect x="0" y="0" width="${h * 0.72}" height="${h * 0.4}" rx="${h * 0.08}" fill="none" stroke="#fff" stroke-width="${h * 0.05}"/>
        <rect x="${h * 0.07}" y="${h * 0.07}" width="${h * 0.58}" height="${h * 0.26}" rx="${h * 0.04}" fill="#fff"/>
        <rect x="${h * 0.75}" y="${h * 0.13}" width="${h * 0.05}" height="${h * 0.14}" rx="${h * 0.02}" fill="#fff"/>
      </g>
    </svg>`;

  // The strip under the status bar takes the capture's own top colour, so the app's background
  // simply continues up into it.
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

  const caption = (top, h1, p, size = 92, sub = 40) => {
    const cap = el("div", "cap", canvas, { top: px(top) });
    const h = el("h1", null, cap, { fontSize: px(size) });
    h.textContent = spec.title;
    if (spec.sub) { const s = el("p", null, cap, { fontSize: px(sub) }); s.textContent = spec.sub; }
    return cap;
  };

  // A device: bezel, rounded glass, our status bar (optional) and the capture.
  const device = ({ left, top, width, height, pad, radius, inner, shot, status, statusRatio }) => {
    const d = el("div", "device", canvas, { left: px(left), top: px(top), width: px(width), height: height ? px(height) : "auto", padding: px(pad), borderRadius: px(radius) });
    const screen = el("div", "screen", d, { borderRadius: px(inner), height: height ? "100%" : "auto" });
    let image;
    if (status) {
      const sh = (width - 2 * pad) * u * statusRatio;
      const strip = el("div", "status", screen, { height: sh + "px", padding: 0 });
      strip.innerHTML = STATUS(Math.round((width - 2 * pad) * u), Math.round(sh));
      image = img(shot, "app", screen);
      topColour(image, strip);
    } else {
      image = img(shot, "app", screen);
    }
    if (spec.crop) Object.assign(image.style, { marginTop: px(-spec.crop) });
    return d;
  };

  const L = spec.layout;
  if (L === "phone") {
    img(BG(spec.bg), "bg");
    caption(118, spec.title, spec.sub);
    const width = spec.width || 780;
    device({ left: (1080 - width) / 2, top: spec.top || 560, width, height: spec.full ? (width - 40) * (2400 / 1080) + 40 + (width - 40) * 0.058 : null, pad: 20, radius: 100, inner: 82, shot: spec.shot, status: true, statusRatio: 0.058 });
  } else if (L === "land") {
    img(BG(spec.bg), "bg");
    caption(118, spec.title, spec.sub);
    const width = spec.width || 1000;
    device({ left: (1080 - width) / 2, top: spec.top || 760, width, pad: 18, radius: 74, inner: 58, shot: spec.shot, status: false });
  } else if (L === "scene" || L === "tscene") {
    const pic = img(spec.scene, "bg");
    if (spec.position) pic.style.objectPosition = spec.position;
    if (spec.transform) pic.style.transform = spec.transform;
    el("div", "shade", canvas, { background: `linear-gradient(180deg, rgba(6,6,10,0.9) 0%, rgba(6,6,10,0.62) ${spec.shadeTo || 30}%, rgba(6,6,10,0) ${(spec.shadeTo || 30) + 18}%)` });
    if (L === "scene") caption(118, spec.title, spec.sub);
    else caption(56, spec.title, spec.sub, 84, 40);
  } else if (L === "tablet") {
    img(BG(spec.bg), "bg");
    caption(56, spec.title, spec.sub, 84, 40);
    const width = spec.width || 1180;
    device({ left: (1920 - width) / 2, top: spec.top || 250, width, pad: 24, radius: 52, inner: 30, shot: spec.shot, status: true, statusRatio: 0.025 });
  } else if (L === "feature") {
    const pic = img(spec.scene, "bg");
    if (spec.position) pic.style.objectPosition = spec.position;
    if (spec.transform) pic.style.transform = spec.transform;
    el("div", "shade", canvas, { background: spec.shade });
    const box = el("div", null, canvas, { position: "absolute", top: "0", bottom: "0", display: "flex", flexDirection: "column", justifyContent: "center", zIndex: 3, ...(spec.side === "left" ? { left: px(64) } : { right: px(64), alignItems: "flex-end", textAlign: "right" }) });
    const mark = el("div", "mark", box, { gap: px(18) });
    img("../../../site/public/logo.svg", null, mark, { width: px(64), height: px(64) });
    const name = el("div", null, mark, { fontSize: px(50), fontWeight: "600", letterSpacing: "-0.02em" });
    name.textContent = "TMPlayer";
    const line = el("div", null, box, { fontSize: px(30), fontWeight: "500", marginTop: px(18), lineHeight: "1.2", maxWidth: px(spec.textWidth || 440) });
    line.textContent = spec.title;
  } else if (L === "banner") {
    img(BG(spec.bg), "bg");
    const box = el("div", null, canvas, { position: "absolute", inset: "0", display: "flex", alignItems: "center", justifyContent: "center", gap: px(40) });
    img("../../../site/public/logo.svg", null, box, { width: px(220), height: px(220) });
    const name = el("div", null, box, { fontSize: px(150), fontWeight: "600", letterSpacing: "-0.03em" });
    name.textContent = "TMPlayer";
  } else if (L === "icon") {
    // The plain mark, square: Play rounds the corners itself.
    const box = el("div", null, canvas, { position: "absolute", inset: "0", background: "#1E1E28" });
    img("icon.svg", null, box, { width: "100%", height: "100%", display: "block" });
  }
})();
