// Aligns the whisper words to the script's words so the caption text is exactly the script.
// node fix-captions.mjs  (reads src/captions/<v>.raw.json, writes src/captions/<v>.json)
import {readFileSync, writeFileSync} from "node:fs";

const SPOKEN = {};
const norm = (s) => s.toLowerCase().replace(/[^a-z0-9]/g, "");

function scriptWords(v) {
  const t = readFileSync(`scripts/${v}.md`, "utf8");
  const blocks = [...t.matchAll(/```\n([\s\S]*?)```/g)];
  return blocks.at(-1)[1].replace(/\((beat|pause)\)/g, " ").split(/\s+/).filter(Boolean);
}

// Levenshtein style alignment on token arrays, returns for each b index the matched a index or -1.
function align(a, b) {
  const n = a.length, m = b.length;
  const d = Array.from({length: n + 1}, () => new Array(m + 1).fill(0));
  for (let i = 0; i <= n; i++) d[i][0] = i;
  for (let j = 0; j <= m; j++) d[0][j] = j;
  for (let i = 1; i <= n; i++) for (let j = 1; j <= m; j++)
    d[i][j] = Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
  const map = new Array(m).fill(-1);
  let i = n, j = m;
  while (i > 0 && j > 0) {
    if (a[i - 1] === b[j - 1] && d[i][j] === d[i - 1][j - 1]) { map[j - 1] = i - 1; i--; j--; }
    else if (d[i][j] === d[i - 1][j - 1] + 1) { i--; j--; }
    else if (d[i][j] === d[i - 1][j] + 1) i--;
    else j--;
  }
  return map;
}

const report = [];
for (const v of ["trailer", "short-04-wont-play", "short-05-how-it-works", "short-06-open-source"]) {
  const raw = JSON.parse(readFileSync(`src/captions/${v}.raw.json`, "utf8"));
  // merge whisper sub tokens into words (a token starting with a space begins a word)
  const words = [];
  const cut = raw.findIndex((c, i) => c.text.trim() === "[" && /BL|MUSIC|AUD/.test(raw[i + 1]?.text ?? ""));
  for (const c of cut >= 0 ? raw.slice(0, cut) : raw) {
    if (words.length && !c.text.startsWith(" ")) {
      const w = words.at(-1); w.text += c.text; w.endMs = c.endMs; w.confidence = Math.min(w.confidence, c.confidence);
    } else words.push({...c});
  }
  // whisper writes "dot" and "slash" as "." and "/" inside one word: split them back into words
  for (let i = 0; i < words.length; i++) {
    const m = words[i].text.match(/^(\s?[A-Za-z0-9']+)([./])([A-Za-z0-9].*)$/);
    if (!m) continue;
    const w = words[i], parts = [m[1], m[2] === "." ? " dot" : " slash", " " + m[3]];
    const len = parts.reduce((a, p) => a + p.length, 0); let t = w.startMs;
    const split = parts.map((p) => { const d = ((w.endMs - w.startMs) * p.length) / len; const o = {...w, text: p, startMs: Math.round(t), endMs: Math.round(t + d)}; t += d; return o; });
    words.splice(i, 1, ...split); i += 2;
  }
  const sw = scriptWords(v);
  const spoken = []; // {tok, wi}
  sw.forEach((w, wi) => {
    const core = w.replace(/[^A-Za-z0-9']/g, "");
    const toks = SPOKEN[core] ?? [norm(w)];
    toks.forEach((t) => t && spoken.push({tok: t, wi}));
  });
  // whisper words may be "tmplayer" or "tm": expand into letters when they match the spoken group
  const ctoks = []; // {tok, ci}
  words.forEach((w, ci) => { const n = norm(w.text); if (n) ctoks.push({tok: n, ci}); });
  const flat = (arr) => arr.map((x) => x.tok);
  // join spoken single-letter runs so "tmplayer" or "tm player" can match: compare on a concatenated string basis
  const A = flat(ctoks), B = flat(spoken);
  const map = align(A, B);
  const rng = sw.map(() => ({s: Infinity, e: -Infinity, c: 1, hit: 0}));
  map.forEach((ai, bj) => {
    if (ai < 0) return;
    const w = words[ctoks[ai].ci], r = rng[spoken[bj].wi];
    r.s = Math.min(r.s, w.startMs); r.e = Math.max(r.e, w.endMs); r.c = Math.min(r.c, w.confidence); r.hit++;
  });
  // fill unmatched words by interpolating between matched neighbours (or the audio ends)
  const total = words.at(-1).endMs;
  for (let i = 0; i < sw.length; i++) {
    if (rng[i].hit) continue;
    let p = i - 1; while (p >= 0 && !rng[p].hit) p--;
    let n = i + 1; while (n < sw.length && !rng[n].hit) n++;
    const s0 = p >= 0 ? rng[p].e : 0, e0 = n < sw.length ? rng[n].s : total;
    const gap = n - p, k = i - p;
    rng[i].s = Math.round(s0 + ((e0 - s0) * (k - 1)) / (gap - 1 || 1));
    rng[i].e = Math.round(s0 + ((e0 - s0) * k) / (gap - 1 || 1));
    rng[i].c = 0.5; rng[i].interp = true;
  }
  const out = sw.map((w, i) => {
    const s = Math.round(rng[i].s), e = Math.max(Math.round(rng[i].e), s + 80);
    return {text: (i ? " " : "") + w, startMs: s, endMs: e, timestampMs: Math.round((s + e) / 2), confidence: Math.round(rng[i].c * 1000) / 1000};
  });
  for (let i = 1; i < out.length; i++) if (out[i].startMs < out[i - 1].endMs) out[i - 1].endMs = Math.max(out[i].startMs, out[i - 1].startMs + 40);
  writeFileSync(`src/captions/${v}.json`, JSON.stringify(out, null, 2) + "\n");
  const diffs = sw.filter((w, i) => rng[i].interp).length;
  report.push(`${v}: ${out.length} words, ${diffs} interpolated, ends ${(out.at(-1).endMs / 1000).toFixed(2)} s`);
}
console.log(report.join("\n"));
