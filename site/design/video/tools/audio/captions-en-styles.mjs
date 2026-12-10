// English style videos: whisper.cpp medium.en word times for public/audio/vo-user/<v>/vo.wav, aligned per line to the script words
// (lines.json from post_styles.py). Run from site/design/video: node tools/audio/captions-en-styles.mjs 02-tv-remote 04-founder-reply
import path from "node:path";
import {execFileSync} from "node:child_process";
import {readFileSync, writeFileSync, mkdirSync} from "node:fs";
import {transcribe, toCaptions} from "@remotion/install-whisper-cpp";

const to = path.join(process.cwd(), "whisper.cpp");
const norm = (s) => s.toLowerCase().replace(/[^a-z0-9]/g, "");
function align(a, b) { // returns for each b index the matched a index or -1
  const n = a.length, m = b.length, d = Array.from({length: n + 1}, () => new Array(m + 1).fill(0));
  for (let i = 0; i <= n; i++) d[i][0] = i; for (let j = 0; j <= m; j++) d[0][j] = j;
  for (let i = 1; i <= n; i++) for (let j = 1; j <= m; j++) d[i][j] = Math.min(d[i-1][j]+1, d[i][j-1]+1, d[i-1][j-1] + (a[i-1] === b[j-1] ? 0 : 1));
  const map = new Array(m).fill(-1); let i = n, j = m;
  while (i > 0 && j > 0) {
    if (a[i-1] === b[j-1] && d[i][j] === d[i-1][j-1]) { map[j-1] = i-1; i--; j--; }
    else if (d[i][j] === d[i-1][j-1] + 1) { i--; j--; } else if (d[i][j] === d[i-1][j] + 1) i--; else j--;
  }
  return map;
}
for (const v of process.argv.slice(2)) {
  const dir = `public/audio/vo-user/${v}`, J = JSON.parse(readFileSync(`${dir}/lines.json`, "utf8"));
  const tmp = path.join(to, `${v}-16k.wav`);
  execFileSync("ffmpeg", ["-y", "-v", "error", "-i", `${dir}/vo.wav`, "-ar", "16000", "-ac", "1", tmp]);
  const out = await transcribe({model: "medium.en", whisperPath: to, whisperCppVersion: "1.5.5", inputPath: tmp, tokenLevelTimestamps: true});
  const raw = toCaptions({whisperCppOutput: out}).captions, words = [];
  for (const c of raw) { if (words.length && !c.text.startsWith(" ")) { const w = words.at(-1); w.text += c.text; w.endMs = c.endMs; w.confidence = Math.min(w.confidence, c.confidence); } else words.push({...c}); }
  const caps = []; let interp = 0;
  for (const l of J.lines) {
    const ws = l.text.split(/\s+/), s0 = l.start * 1000 - 150, e0 = l.end * 1000 + 150;
    const inl = words.filter((w) => (w.startMs + w.endMs) / 2 >= s0 && (w.startMs + w.endMs) / 2 <= e0 && norm(w.text));
    const map = align(inl.map((w) => norm(w.text)), ws.map((w) => norm(w.replace("one point twenty-nine", "129"))));
    const r = ws.map(() => ({s: Infinity, e: -Infinity, c: 1, hit: 0}));
    map.forEach((ai, bj) => { if (ai < 0) return; const w = inl[ai]; r[bj].s = w.startMs; r[bj].e = w.endMs; r[bj].c = w.confidence; r[bj].hit = 1; });
    for (let i = 0; i < ws.length; i++) { if (r[i].hit) continue; interp++;
      let p = i - 1; while (p >= 0 && !r[p].hit) p--; let n = i + 1; while (n < ws.length && !r[n].hit) n++;
      const a = p >= 0 ? r[p].e : l.start * 1000, b = n < ws.length ? r[n].s : l.end * 1000, gap = n - p, k = i - p;
      r[i].s = a + (b - a) * (k - 1) / gap; r[i].e = a + (b - a) * k / gap; r[i].c = 0.5; r[i].hit = 1; r[i].x = 1; }
    ws.forEach((w, i) => { const s = Math.round(r[i].s), e = Math.max(Math.round(r[i].e), s + 80);
      caps.push({text: (caps.length ? " " : "") + w, startMs: s, endMs: e, timestampMs: Math.round((s + e) / 2), confidence: Math.round(r[i].c * 1000) / 1000}); });
  }
  for (let i = 1; i < caps.length; i++) if (caps[i].startMs < caps[i-1].endMs) caps[i-1].endMs = Math.max(caps[i].startMs, caps[i-1].startMs + 40);
  mkdirSync("src/captions/styles", {recursive: true});
  writeFileSync(`src/captions/styles/${v}.json`, JSON.stringify(caps, null, 2) + "\n");
  console.log(v, caps.length, "words,", interp, "interpolated, ends", (caps.at(-1).endMs / 1000).toFixed(2), "s");
}
