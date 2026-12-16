import React from "react";
import { loadFont } from "@remotion/fonts";
import { staticFile } from "remotion";
import { Snd, type Windows } from "./Sound";

// Variable OFL fonts from Google Fonts (and GitHub's Monaspace), in public/fonts, licences beside them.
const fonts = [
  ["Anek Malayalam", "AnekMalayalam.ttf"],
  ["Noto Sans Tamil", "NotoSansTamil.ttf"],
  ["Anek Latin", "AnekLatin.ttf"],
  ["Cinzel", "Cinzel.ttf"],
  ["TikTok Sans", "TikTokSans.ttf"],
  ["Mona Sans", "MonaSans.ttf"],
  ["Monaspace Neon", "MonaspaceNeon.ttf"],
] as const;
for (const [family, file] of fonts) {
  loadFont({ family, url: staticFile(`fonts/${file}`), weight: "100 900" }).catch((e) =>
    console.error("font load failed", file, e),
  );
}

export type Word = { text: string; s: number; e: number };
export type Line = {
  id: string;
  role?: string | null;
  /** Video seconds where the line file starts playing. */
  at: number;
  file: string;
  /** Seconds skipped into the file. */
  from?: number;
  dur: number;
  text: string;
  gloss?: string;
  words?: Word[];
};
export type Cues = { style: string; lines: Line[] };

/** Every line of a style's voice, each file placed at its own time (J and L cuts live in the cues). */
export const Voice: React.FC<{ cues: Cues; gain?: number; gains?: Record<string, number> }> = ({ cues, gain = 0, gains = {} }) => (
  <>
    {cues.lines.map((l) => (
      <Snd
        key={l.id}
        src={`audio/vo-user/${cues.style}/${l.file}`}
        at={l.at}
        from={l.from ?? 0}
        dur={l.dur + 0.05}
        gain={gain + (gains[l.id] ?? 0)}
      />
    ))}
  </>
);

/** Speech windows (video seconds) for ducking and for keeping captions honest. */
export const speech = (cues: Cues): Windows => cues.lines.map((l) => [l.at, l.at + l.dur]);

export type Phrase = { text: string; start: number; end: number; words: Word[] };

/**
 * Splits each line into on-screen phrases (sentence or comma ends, at most `max` words) in video
 * seconds. Word times come from the line's whisper words when they match the script words one to
 * one; otherwise they are shared out by length across the line.
 */
export const phrases = (cues: Cues, max = 6): Phrase[] => {
  const out: Phrase[] = [];
  for (const l of cues.lines) {
    const toks = l.text.split(/\s+/).filter(Boolean);
    let times: Word[];
    if (l.words && l.words.length === toks.length) {
      times = toks.map((t, i) => ({ text: t, s: l.at + l.words![i].s, e: l.at + l.words![i].e }));
    } else {
      const a = l.words?.length ? l.words[0].s : 0.05;
      const span = l.dur - a - 0.05;
      const total = toks.reduce((n, t) => n + t.length + 1, 0);
      let acc = 0;
      times = toks.map((t) => {
        const s = l.at + a + (span * acc) / total;
        acc += t.length + 1;
        return { text: t, s, e: l.at + a + (span * acc) / total };
      });
    }
    let cur: Word[] = [];
    const flush = () => {
      if (cur.length) out.push({ text: cur.map((w) => w.text).join(" "), start: cur[0].s, end: cur[cur.length - 1].e, words: cur });
      cur = [];
    };
    for (const w of times) {
      cur.push(w);
      if (/[.?!,]['’"]?$/.test(w.text) || /\.\.\.$/.test(w.text) || cur.length >= max) flush();
    }
    flush();
  }
  return out;
};
