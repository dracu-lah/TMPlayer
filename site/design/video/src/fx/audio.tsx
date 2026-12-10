import React, { useMemo } from "react";
import { Html5Audio, Sequence, staticFile } from "remotion";
import type { Caption } from "@remotion/captions";
import { FPS } from "../brand";
import { f } from "./time";

/** About -8 dB. */
const DUCK_GAIN = 0.4;
const ATTACK_S = 0.15;
const RELEASE_S = 0.45;

/** Per-frame music gain: dips under every spoken word (fast attack, slower release), full otherwise. */
const buildDuck = (words: Caption[], frames: number): number[] => {
  const out: number[] = [];
  for (let i = 0; i < frames; i++) {
    const t = i / FPS;
    let amount = 0;
    for (const w of words) {
      const a = w.startMs / 1000;
      const b = w.endMs / 1000;
      let v = 0;
      if (t >= a - ATTACK_S && t <= b) v = Math.min(1, (t - (a - ATTACK_S)) / ATTACK_S);
      else if (t > b && t < b + RELEASE_S) v = 1 - (t - b) / RELEASE_S;
      if (v > amount) amount = v;
      if (amount === 1) break;
    }
    out.push(1 - (1 - DUCK_GAIN) * amount);
  }
  return out;
};

/** Voice over, plus the music bed ducked by about 8 dB while the voice speaks. */
export const Soundtrack: React.FC<{
  vo: string;
  music: string;
  words: Caption[];
  frames: number;
  musicGain?: number;
}> = ({ vo, music, words, frames, musicGain = 1 }) => {
  const duck = useMemo(() => buildDuck(words, frames), [words, frames]);
  return (
    <>
      <Html5Audio src={staticFile(vo)} volume={1} />
      <Html5Audio src={staticFile(music)} volume={(frame) => (duck[Math.min(frame, frames - 1)] ?? 1) * musicGain} />
    </>
  );
};

/** One sound effect placed at `at` seconds. `id` is the file name without extension, e.g. "X3-clay-pop". */
export const Sfx: React.FC<{ at: number; id: string; volume?: number }> = ({ at, id, volume = 0.5 }) => (
  <Sequence from={f(at)} layout="none">
    <Html5Audio src={staticFile(`assets/sfx/${id}.ogg`)} volume={volume} />
  </Sequence>
);

export const sfx = {
  remote: "X1-remote-click",
  tvOn: "X2-tv-power-hum",
  pop: "X3-clay-pop",
  chime: "X4-confirm-chime",
  tick: "X5-dpad-tick",
  ok: "X6-ok-click",
  whoosh: "X7-whoosh",
  scrub: "X8-scrub-ticks",
  chip: "X9-chip-pop",
  lock: "X10-lock-click",
  counter: "X11-counter-roll",
  sparkle: "X12-sparkle",
  glassTap: "X13-glass-tap",
  error: "X14-error-blip",
  hum: "X15-low-hum",
  scratch: "X16-scratch-stop",
  ding: "X17-success-ding",
  tap: "X18-soft-tap",
  thump: "X19-soft-thump",
  keys: "X20-keyboard-taps",
} as const;
