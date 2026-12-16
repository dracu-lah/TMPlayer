import React from "react";
import { getInputProps, Html5Audio, Sequence, staticFile, useVideoConfig } from "remotion";

/** `--props '{"stem":"vo"}'` (or "music", or "nomusic" = voice and SFX without the bed) renders only that part of the mix, for level checks. */
const stem = (getInputProps() as { stem?: string }).stem;
const inStem = (src: string) =>
  !stem ||
  (stem === "vo"
    ? src.startsWith("audio/vo-user/")
    : stem === "music"
      ? src.startsWith("audio/music-styles/")
      : stem === "nomusic"
        ? !src.startsWith("audio/music-styles/")
        : true);

/** dB to a linear gain. */
export const db = (d: number) => 10 ** (d / 20);

/** Piecewise linear envelope through [seconds, dB] points, flat outside them. */
export const env = (pts: [number, number][]) => (t: number) => {
  if (t <= pts[0][0]) return db(pts[0][1]);
  for (let i = 1; i < pts.length; i++) {
    const [t1, v1] = pts[i];
    const [t0, v0] = pts[i - 1];
    if (t <= t1) return db(v0 + ((v1 - v0) * (t - t0)) / (t1 - t0));
  }
  return db(pts[pts.length - 1][1]);
};

/**
 * One sound at `at` seconds. `onset` is where the transient sits inside the file, so the hit lands
 * exactly on `at` (a cut, a click). `from` skips into the file, `dur` cuts it off (with a 40 ms
 * fade so nothing clicks), `gain` is in dB or a function of video seconds.
 */
export const Snd: React.FC<{
  src: string;
  at: number;
  gain?: number | ((t: number) => number);
  onset?: number;
  from?: number;
  dur?: number;
  rate?: number;
  loop?: boolean;
}> = ({ src, at, gain = 0, onset = 0, from = 0, dur, rate = 1, loop }) => {
  const { fps } = useVideoConfig();
  if (!inStem(src)) return null;
  const start = at - onset / rate;
  const skip = Math.max(0, -start) * rate;
  const startF = Math.round(Math.max(0, start) * fps);
  const frames = dur ? Math.max(1, Math.round((dur - Math.max(0, -start)) * fps)) : undefined;
  const g = (f: number) => {
    const t = startF / fps + f / fps;
    const base = typeof gain === "number" ? db(gain) : gain(t);
    const tail = frames ? Math.min(1, (frames - f) / (0.04 * fps)) : 1;
    return Math.max(0, base * tail);
  };
  return (
    <Sequence from={startF} durationInFrames={frames} layout="none">
      <Html5Audio
        src={staticFile(src)}
        trimBefore={Math.round((from + skip) * fps)}
        playbackRate={rate}
        loop={loop}
        volume={g}
      />
    </Sequence>
  );
};

/** Speech windows in video seconds, for ducking. */
export type Windows = [number, number][];

/**
 * Music gain that dips `depth` dB under speech: 120 ms attack before the first word, 350 ms
 * release after the last, so the bed breathes between lines instead of pumping per word.
 */
export const duck = (speech: Windows, depth: number) => (t: number) => {
  let amount = 0;
  for (const [a, b] of speech) {
    let v = 0;
    if (t >= a - 0.12 && t <= b) v = Math.min(1, (t - (a - 0.12)) / 0.12);
    else if (t > b && t < b + 0.35) v = 1 - (t - b) / 0.35;
    amount = Math.max(amount, v);
  }
  return db(-depth * amount);
};
