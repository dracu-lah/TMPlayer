// Writes out/<name>.srt from src/captions/<caption>.json (word level Remotion captions).
// Usage: node tools/srt.mjs <caption-file-stem> <out-file>
import { readFileSync, writeFileSync } from "node:fs";

const [stem, out] = process.argv.slice(2);
const words = JSON.parse(readFileSync(new URL(`../src/captions/${stem}.json`, import.meta.url), "utf8"));
const fmt = (ms) => {
  const h = Math.floor(ms / 3600000);
  const m = Math.floor((ms % 3600000) / 60000);
  const s = Math.floor((ms % 60000) / 1000);
  const r = Math.round(ms % 1000);
  const p = (n, l = 2) => String(n).padStart(l, "0");
  return `${p(h)}:${p(m)}:${p(s)},${p(r, 3)}`;
};
const cues = [];
let cur = [];
const flush = () => {
  if (cur.length) cues.push(cur);
  cur = [];
};
for (const w of words) {
  cur.push(w);
  const text = w.text.trim();
  const long = cur.length >= 7 || cur.map((x) => x.text).join("").length > 42;
  if (/[.?!]$/.test(text) || long) flush();
}
flush();
const body = cues
  .map((c, i) => {
    const start = c[0].startMs;
    const end = Math.max(c[c.length - 1].endMs, start + 400);
    return `${i + 1}\n${fmt(start)} --> ${fmt(end)}\n${c.map((w) => w.text).join("").trim()}\n`;
  })
  .join("\n");
writeFileSync(out, body);
console.log(`${out}: ${cues.length} cues`);
