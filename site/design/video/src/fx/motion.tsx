import React from "react";
import { AbsoluteFill, Easing, interpolate, Sequence, useCurrentFrame, useVideoConfig } from "remotion";
import { f } from "./time";

export type EnterKind = "cut" | "fade" | "slideLeft" | "slideUp" | "wipeUp" | "whip" | "zoom";

const ease = Easing.out(Easing.cubic);

/** Animates its children in over `frames` (local frame 0 is the scene start). */
export const Enter: React.FC<{ kind: EnterKind; frames: number; children: React.ReactNode }> = ({
  kind,
  frames,
  children,
}) => {
  const frame = useCurrentFrame();
  const { width, height } = useVideoConfig();
  if (kind === "cut") return <AbsoluteFill>{children}</AbsoluteFill>;
  const p = interpolate(frame, [0, frames], [0, 1], { extrapolateRight: "clamp", easing: ease });
  const style: React.CSSProperties = {};
  if (kind === "fade") style.opacity = p;
  if (kind === "slideLeft") style.transform = `translateX(${(1 - p) * width}px)`;
  if (kind === "slideUp") style.transform = `translateY(${(1 - p) * height}px)`;
  if (kind === "wipeUp") style.clipPath = `inset(${(1 - p) * 100}% 0 0 0)`;
  if (kind === "zoom") {
    style.opacity = Math.min(1, p * 2);
    style.transform = `scale(${1.25 - 0.25 * p})`;
  }
  if (kind === "whip") {
    // Fast slide with a horizontal blur that follows the speed (cheap motion blur).
    const speed = (1 - p) ** 2;
    style.transform = `translateX(${(1 - p) * width * 1.1}px) scale(${1 + 0.06 * (1 - p)})`;
    style.filter = `blur(${speed * 26}px)`;
  }
  return <AbsoluteFill style={style}>{children}</AbsoluteFill>;
};

/** A shot: starts at `at` seconds, shows until `until` plus a tail so the next shot can enter over it. */
export const Shot: React.FC<{
  at: number;
  until: number;
  enter?: EnterKind;
  enterFrames?: number;
  last?: boolean;
  children: React.ReactNode;
}> = ({ at, until, enter = "cut", enterFrames = 10, last = false, children }) => {
  const tail = last ? 0 : 12;
  return (
    <Sequence from={f(at)} durationInFrames={f(until) - f(at) + tail} premountFor={30}>
      <Enter kind={enter} frames={enterFrames}>
        {children}
      </Enter>
    </Sequence>
  );
};

/** Progress 0..1 across the length of the enclosing sequence. */
export const useProgress = (): number => {
  const frame = useCurrentFrame();
  const { durationInFrames } = useVideoConfig();
  return interpolate(frame, [0, Math.max(1, durationInFrames - 1)], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
};

/** Light film grain: a few frames of fractal noise at low opacity. */
export const Grain: React.FC<{ opacity?: number }> = ({ opacity = 0.05 }) => {
  const frame = useCurrentFrame();
  const seed = Math.floor(frame / 2) % 7;
  return (
    <AbsoluteFill style={{ pointerEvents: "none", opacity, mixBlendMode: "overlay" }}>
      <svg width="100%" height="100%">
        <filter id={`grain${seed}`}>
          <feTurbulence type="fractalNoise" baseFrequency="0.8" numOctaves="2" seed={seed} stitchTiles="stitch" />
          <feColorMatrix type="saturate" values="0" />
        </filter>
        <rect width="100%" height="100%" filter={`url(#grain${seed})`} />
      </svg>
    </AbsoluteFill>
  );
};

/** One short 4 px shake (a few frames) starting `at` frames into the enclosing sequence. */
export const Shake: React.FC<{ at: number; children: React.ReactNode }> = ({ at, children }) => {
  const frame = useCurrentFrame();
  const k = frame - at;
  const on = k >= 0 && k < 6;
  const dx = on ? (k % 2 === 0 ? 4 : -4) * (1 - k / 6) : 0;
  const dy = on ? (k % 2 === 0 ? -2 : 2) * (1 - k / 6) : 0;
  return <AbsoluteFill style={{ transform: `translate(${dx}px, ${dy}px)` }}>{children}</AbsoluteFill>;
};
