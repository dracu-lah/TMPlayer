// Mock helpers: theme and font scale from the query (?theme=light&fs=1.3&still=1), and the icons.
(function () {
  const q = new URLSearchParams(location.search);
  const root = document.documentElement;
  root.dataset.theme = q.get("theme") === "light" ? "light" : "dark";
  const fs = parseFloat(q.get("fs") || "1");
  if (fs > 0 && fs < 3) { root.style.setProperty("--fs", String(fs)); root.style.setProperty("--fs-root", String(fs)); }
  if (q.get("still") === "1") root.dataset.still = "";
  if (q.get("dir") === "rtl") root.dir = "rtl";

  const NS = "http://www.w3.org/2000/svg";
  // Draws a TmIcons glyph: 24 unit grid, 1.5 unit round strokes, in currentColor.
  window.tmIcon = function (name, opts) {
    const o = opts || {};
    const parts = (window.TM_ICONS || {})[name] || [];
    const svg = document.createElementNS(NS, "svg");
    svg.setAttribute("viewBox", "0 0 24 24");
    svg.setAttribute("class", "icon" + (o.cls ? " " + o.cls : ""));
    svg.setAttribute("aria-hidden", "true");
    svg.setAttribute("fill", "none");
    for (const [kind, d] of parts) {
      let el;
      if (kind === "cs" || kind === "cf") {
        const [cx, cy, r] = d.split(",");
        el = document.createElementNS(NS, "circle");
        el.setAttribute("cx", cx); el.setAttribute("cy", cy); el.setAttribute("r", r);
        kind === "cf" ? el.setAttribute("fill", "currentColor") : stroke(el);
      } else {
        el = document.createElementNS(NS, "path");
        el.setAttribute("d", d);
        if (kind === "f") el.setAttribute("fill", "currentColor");
        if (kind === "s" || kind === "sf") stroke(el);
        if (kind === "sf") el.setAttribute("fill", "currentColor");
      }
      if (o.draw) el.setAttribute("pathLength", "1");
      svg.appendChild(el);
    }
    return svg;
  };
  function stroke(el) {
    el.setAttribute("stroke", "currentColor");
    el.setAttribute("stroke-width", "1.5");
    el.setAttribute("stroke-linecap", "round");
    el.setAttribute("stroke-linejoin", "round");
  }
  window.tmIcons = function (scope) {
    (scope || document).querySelectorAll("i[data-icon]").forEach((i) => {
      const svg = tmIcon(i.dataset.icon, { draw: i.hasAttribute("data-draw"), cls: i.className });
      i.replaceWith(svg);
    });
  };
  document.addEventListener("DOMContentLoaded", () => tmIcons());
})();
