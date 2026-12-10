import React from "react";
import { AbsoluteFill, Freeze, OffthreadVideo, staticFile, useCurrentFrame, useVideoConfig } from "remotion";
import { grow, matrix3d, type Quad } from "./homography";

/** Screen corners per source frame, written by tools/styles/track_screens.py. */
export type Track = { fps: number; frames: number[][][] };

/**
 * The corners of the plate frame on screen at `t`: the nearest source frame, held, never a blend of
 * two (a 24 fps plate holds each frame over 30 fps output, so blending would slide the picture
 * against the plate between its frames).
 */
const quadAt = (track: Track, t: number): Quad => {
  const i = Math.max(0, Math.min(track.frames.length - 1, Math.round(t * track.fps)));
  return track.frames[i] as Quad;
};

/** Smooth value noise in [-1, 1]: two detuned sines per axis, so no two shots drift alike. */
const wobble = (t: number, seed: number) =>
  0.62 * Math.sin(t * (1.3 + (seed % 5) * 0.17) + seed * 1.7) + 0.38 * Math.sin(t * (2.9 + (seed % 3) * 0.41) + seed * 0.6);

export type Handheld = {
  /** Drift in px (phone hand sway). 0 = locked off. */
  amp?: number;
  /** Roll in degrees. */
  roll?: number;
  seed?: number;
  /** Scale at the start and end of the shot (a slow push or a pull). */
  push?: [number, number];
  origin?: string;
  /** Frames (shot-local) that get a short decaying jolt, e.g. a slam. */
  jolts?: number[];
  joltPx?: number;
};

/** The camera: sway, roll, push and jolts for everything inside (plate, screen, matte move as one). */
export const Camera: React.FC<Handheld & { children: React.ReactNode; durationInFrames: number }> = ({
  amp = 3,
  roll = 0.25,
  seed = 1,
  push = [1.04, 1.07],
  origin = "50% 50%",
  jolts = [],
  joltPx = 6,
  durationInFrames,
  children,
}) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const t = frame / fps;
  const p = Math.min(1, frame / Math.max(1, durationInFrames - 1));
  const ease = p < 0.5 ? 2 * p * p : 1 - (-2 * p + 2) ** 2 / 2;
  let jx = 0;
  let jy = 0;
  for (const j of jolts) {
    const d = frame - j;
    if (d >= 0 && d < 9) {
      const e = Math.exp(-d / 2.2) * joltPx;
      jx += e * Math.sin(d * 2.4 + j);
      jy += e * Math.cos(d * 3.1 + j);
    }
  }
  const x = amp * wobble(t, seed) + jx;
  const y = amp * 0.8 * wobble(t + 7.3, seed + 3) + jy;
  const r = roll * wobble(t * 0.7 + 2.1, seed + 5);
  const s = push[0] + (push[1] - push[0]) * ease;
  return (
    <AbsoluteFill style={{ overflow: "hidden", background: "#050505" }}>
      <AbsoluteFill style={{ translate: `${x}px ${y}px`, rotate: `${r}deg`, scale: `${s}`, transformOrigin: origin }}>
        {children}
      </AbsoluteFill>
    </AbsoluteFill>
  );
};

/** A clip from public/ at `from` seconds and `rate`, muted, filling the frame. */
export const Clip: React.FC<{ src: string; from?: number; rate?: number; style?: React.CSSProperties; transparent?: boolean }> = ({
  src,
  from = 0,
  rate = 1,
  style,
  transparent,
}) => {
  const { fps } = useVideoConfig();
  return (
    <OffthreadVideo
      src={staticFile(src)}
      trimBefore={Math.round(from * fps)}
      playbackRate={rate}
      muted
      transparent={transparent}
      style={{ position: "absolute", inset: 0, width: "100%", height: "100%", objectFit: "cover", ...style }}
    />
  );
};

/** One app capture (1920x1080) at `from` seconds; `hold` freezes it after that many seconds. */
export const Cap: React.FC<{ src: string; from?: number; rate?: number; hold?: number }> = ({ src, from = 0, rate = 1, hold }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const video = <Clip src={src} from={from} rate={rate} />;
  return hold !== undefined && frame >= hold * fps ? <Freeze frame={Math.round(hold * fps)}>{video}</Freeze> : video;
};

export type ScreenLook = {
  /** Depth of field: the TV is soft when the focus is on the hand. */
  blur?: number;
  brightness?: number;
  /** Glow colour around the panel (light the screen throws on the wall). */
  glow?: string;
  /** Picture size relative to the tracked panel (1.0 = exact). */
  grow?: number;
};

/**
 * A generated plate with an app capture warped onto its TV (tracked corners, CSS matrix3d), a glow,
 * a faint reflection, and optionally the plate's foreground (hand, remote) matted back on top.
 */
export const Plate: React.FC<{
  src: string;
  from?: number;
  rate?: number;
  track?: Track;
  matte?: string;
  look?: ScreenLook;
  /** What the TV shows, drawn at `size` (1920x1080 unless a phone). */
  screen?: React.ReactNode;
  size?: [number, number];
}> = ({ src, from = 0, rate = 1, track, matte, look = {}, screen, size = [1920, 1080] }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const t = Math.round(from * fps) / fps + (frame / fps) * rate;
  const q = track ? grow(quadAt(track, t), look.grow ?? 1.012) : null;
  return (
    <AbsoluteFill>
      <Clip src={src} from={from} rate={rate} />
      {q && screen ? (
        <div
          style={{
            position: "absolute",
            left: 0,
            top: 0,
            width: size[0],
            height: size[1],
            transformOrigin: "0 0",
            transform: matrix3d(size[0], size[1], q),
            overflow: "hidden",
            background: "#06070a",
            boxShadow: `0 0 90px 30px ${look.glow ?? "rgba(120,150,200,0.22)"}`,
            filter: `blur(${look.blur ?? 0.8}px) brightness(${look.brightness ?? 1}) contrast(0.93) saturate(0.92)`,
          }}
        >
          {screen}
          <AbsoluteFill
            style={{
              background: "linear-gradient(118deg, rgba(255,255,255,0.09) 0%, rgba(255,255,255,0.025) 38%, rgba(255,255,255,0) 58%)",
            }}
          />
        </div>
      ) : null}
      {matte ? <Clip src={matte} from={from} rate={rate} transparent /> : null}
    </AbsoluteFill>
  );
};

/**
 * A phone pointed straight at the TV, close: the capture fills the frame on a slightly turned plane,
 * the panel's edge and bezel just visible, dark room around, vignette. Used where a plate's TV is
 * too small or soft to read. `focus` is the capture point (px) kept in the middle; `zoom` its scale.
 */
export const TvClose: React.FC<{
  children: React.ReactNode;
  focus?: [number, number];
  zoom?: number;
  zoomEnd?: number;
  turn?: number;
  tilt?: number;
  durationInFrames: number;
}> = ({ children, focus = [960, 540], zoom = 1.35, zoomEnd, turn = -7, tilt = 3, durationInFrames }) => {
  const frame = useCurrentFrame();
  const p = Math.min(1, frame / Math.max(1, durationInFrames - 1));
  const z = zoom + ((zoomEnd ?? zoom) - zoom) * (p * p * (3 - 2 * p));
  return (
    <AbsoluteFill style={{ background: "#08090b", perspective: 1600, overflow: "hidden" }}>
      <div
        style={{
          position: "absolute",
          left: 540 - focus[0],
          top: 960 - focus[1],
          width: 1920,
          height: 1080,
          transformOrigin: `${focus[0]}px ${focus[1]}px`,
          transform: `scale(${z}) rotateY(${turn}deg) rotateX(${tilt}deg)`,
          outline: "18px solid #0a0a0b",
          boxShadow: "0 0 0 19px #1b1c1f, 0 0 140px 40px rgba(110,140,190,0.18)",
          filter: "blur(0.5px) contrast(0.94) saturate(0.93)",
        }}
      >
        {children}
        <AbsoluteFill
          style={{ background: "linear-gradient(110deg, rgba(255,255,255,0.07) 0%, rgba(255,255,255,0) 45%)" }}
        />
      </div>
    </AbsoluteFill>
  );
};
