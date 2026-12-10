// Writes an English .srt for a style video from src/styles/cues/<style>.json: one cue per line,
// the English gloss where the line is Malayalam, timed where the line plays in the video.
// Usage: node tools/styles/srt.mjs <style> <out-file>
import { readFileSync, writeFileSync } from "node:fs";

const [style, out] = process.argv.slice(2);
const { lines } = JSON.parse(readFileSync(new URL(`../../src/styles/cues/${style}.json`, import.meta.url), "utf8"));
const fmt = (sec) => {
  const ms = Math.round(sec * 1000);
  const p = (n, l = 2) => String(n).padStart(l, "0");
  return `${p(Math.floor(ms / 3600000))}:${p(Math.floor((ms % 3600000) / 60000))}:${p(Math.floor((ms % 60000) / 1000))},${p(ms % 1000, 3)}`;
};
// stage notes in a gloss ("(...)") go, unless the gloss is only one ("(laughs)")
const english = (l) => (l.gloss ? l.gloss.replace(/\s*\([^)]*\)/g, "").trim() || l.gloss : l.text);
const body = lines
  .map((l, i) => `${i + 1}\n${fmt(l.at)} --> ${fmt(l.at + l.dur)}\n${english(l)}\n`)
  .join("\n");
writeFileSync(out, body);
console.log(`srt: ${out} (${lines.length} cues)`);
