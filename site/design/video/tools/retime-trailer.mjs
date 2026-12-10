// T6: whisper timed a few trailer phrases wrongly (found against the VO silences with ffmpeg silencedetect).
// Re-spreads the words of those phrases across the real speech spans, in place.
import { readFileSync, writeFileSync } from "node:fs";

const file = new URL("../src/captions/trailer.json", import.meta.url);
const words = JSON.parse(readFileSync(file, "utf8"));
// [first word, last word, start s, end s]
const spans = [
  ["This", "TMPlayer.", 5.06, 6.5],
  ["Press", "play.", 16.6, 17.5],
  ["It", "seconds.", 17.9, 19.1],
  ["MKV", "sound?", 23.6, 26.8],
  ["TV,", "web.", 34.6, 37.4],
];
for (const [a, b, s, e] of spans) {
  const i = words.findIndex((w) => w.text.trim() === a && w.startMs / 1000 < s + 3 && w.endMs / 1000 > s - 25);
  const j = words.findIndex((w, k) => k >= i && w.text.trim() === b);
  if (i < 0 || j < 0) throw new Error(`span ${a}..${b} not found`);
  const n = j - i + 1;
  const weights = words.slice(i, j + 1).map((w) => Math.max(2, w.text.trim().length));
  const total = weights.reduce((x, y) => x + y, 0);
  let t = s * 1000;
  for (let k = 0; k < n; k++) {
    const d = ((e - s) * 1000 * weights[k]) / total;
    words[i + k].startMs = Math.round(t);
    words[i + k].endMs = Math.round(t + d);
    words[i + k].timestampMs = Math.round(t + d / 2);
    t += d;
  }
}
writeFileSync(file, JSON.stringify(words, null, 2) + "\n");
