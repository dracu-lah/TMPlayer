import React from "react";
import { AbsoluteFill, Img, interpolate, OffthreadVideo, spring, staticFile, useCurrentFrame, useVideoConfig } from "remotion";
import { brand, SAFE_BOTTOM, SAFE_TOP } from "../brand";
import { f } from "./time";
import { useProgress } from "./motion";

export const CardBg: React.FC<{ children?: React.ReactNode }> = ({ children }) => (
  <AbsoluteFill style={{ background: brand.card }}>{children}</AbsoluteFill>
);

/** Full frame video with a slow push in. `from` is the source offset in seconds. `children` ride along with the push. */
export const Clip: React.FC<{
  src: string;
  from?: number;
  push?: [number, number];
  origin?: string;
  rate?: number;
  blur?: number;
  fit?: "cover" | "contain";
  style?: React.CSSProperties;
  children?: React.ReactNode;
}> = ({ src, from = 0, push = [1, 1], origin = "50% 50%", rate = 1, blur = 0, fit = "cover", style, children }) => {
  const p = useProgress();
  const scale = push[0] + (push[1] - push[0]) * p;
  return (
    <AbsoluteFill style={{ overflow: "hidden", background: "#0D0E10", ...style }}>
      <AbsoluteFill style={{ transform: `scale(${scale})`, transformOrigin: origin, filter: blur ? `blur(${blur}px)` : undefined }}>
        <OffthreadVideo
          src={staticFile(src)}
          trimBefore={f(from)}
          playbackRate={rate}
          muted
          style={{ width: "100%", height: "100%", objectFit: fit }}
        />
        {children}
      </AbsoluteFill>
    </AbsoluteFill>
  );
};

type Pt = [number, number];

/** CSS matrix3d that maps a w x h box (top left origin) onto the quad tl, tr, br, bl (px). Corner pinning. */
export const quadTransform = (w: number, h: number, [tl, tr, br, bl]: [Pt, Pt, Pt, Pt]): string => {
  // Homography from the unit square scaled to w x h onto the quad (Heckbert).
  const dx1 = tr[0] - br[0];
  const dx2 = bl[0] - br[0];
  const dy1 = tr[1] - br[1];
  const dy2 = bl[1] - br[1];
  const sx = tl[0] - tr[0] + br[0] - bl[0];
  const sy = tl[1] - tr[1] + br[1] - bl[1];
  const det = dx1 * dy2 - dx2 * dy1;
  const g = (sx * dy2 - dx2 * sy) / det;
  const hh = (dx1 * sy - sx * dy1) / det;
  const a = tr[0] - tl[0] + g * tr[0];
  const b = bl[0] - tl[0] + hh * bl[0];
  const c = tl[0];
  const d = tr[1] - tl[1] + g * tr[1];
  const e = bl[1] - tl[1] + hh * bl[1];
  const ff = tl[1];
  // Unit square to quad is [a b c; d e ff; g hh 1]; fold in the 1/w, 1/h scale of the box.
  const m = [a / w, d / w, 0, g / w, b / h, e / h, 0, hh / h, 0, 0, 1, 0, c, ff, 0, 1];
  return `matrix3d(${m.join(",")})`;
};

/** A clay still on the card: blurred copy behind (slow), sharp copy in front (a little faster), soft edges. */
export const Clay: React.FC<{
  src: string;
  size: number;
  /** Centre offset from the middle of the frame, px. */
  x?: number;
  y?: number;
  delay?: number;
  drift?: number;
}> = ({ src, size, x = 0, y = 0, delay = 0, drift = 14 }) => {
  const frame = useCurrentFrame();
  const { fps, width, height } = useVideoConfig();
  const p = spring({ frame: frame - delay, fps, config: { damping: 14, stiffness: 120 } });
  const t = frame / fps;
  const mask = "radial-gradient(closest-side, #000 80%, transparent 100%)";
  const base: React.CSSProperties = {
    position: "absolute",
    left: width / 2 + x - size / 2,
    top: height / 2 + y - size / 2,
    width: size,
    height: size,
  };
  return (
    <>
      <Img
        src={staticFile(src)}
        style={{
          ...base,
          opacity: 0.4 * p,
          filter: "blur(36px)",
          transform: `scale(1.6) translate(${-Math.sin(t * 0.8) * drift * 0.5}px, ${Math.cos(t * 0.7) * drift * 0.5}px)`,
          maskImage: mask,
          WebkitMaskImage: mask,
        }}
      />
      <Img
        src={staticFile(src)}
        style={{
          ...base,
          opacity: p,
          transform: `translate(${Math.sin(t * 0.9) * drift}px, ${Math.cos(t * 0.8) * drift - (1 - p) * 60}px) scale(${0.9 + 0.1 * p})`,
          maskImage: mask,
          WebkitMaskImage: mask,
        }}
      />
    </>
  );
};

/** Shows a fractional region of a still in a box of `width` px. `rect` is [x, y, w, h] in 0..1 of the source. */
export const Crop: React.FC<{
  src: string;
  aspect: number;
  rect: [number, number, number, number];
  width: number;
  style?: React.CSSProperties;
  imgStyle?: React.CSSProperties;
  children?: React.ReactNode;
}> = ({ src, aspect, rect, width, style, imgStyle, children }) => {
  const [rx, ry, rw, rh] = rect;
  const imgW = width / rw;
  const imgH = imgW / aspect;
  return (
    <div style={{ position: "relative", width, height: imgH * rh, overflow: "hidden", ...style }}>
      <Img
        src={staticFile(src)}
        style={{ position: "absolute", left: -rx * imgW, top: -ry * imgH, width: imgW, height: imgH, ...imgStyle }}
      />
      {children}
    </div>
  );
};

const shadow = "0 40px 90px rgba(0, 31, 40, 0.35), 0 8px 24px rgba(0, 31, 40, 0.25)";

export const Phone: React.FC<{ width: number; children: React.ReactNode; style?: React.CSSProperties }> = ({
  width,
  children,
  style,
}) => (
  <div
    style={{
      width,
      height: width * 2,
      borderRadius: width * 0.14,
      background: "#0D0E10",
      padding: width * 0.03,
      boxShadow: shadow,
      boxSizing: "border-box",
      ...style,
    }}
  >
    <div style={{ position: "relative", width: "100%", height: "100%", borderRadius: width * 0.11, overflow: "hidden" }}>
      {children}
    </div>
  </div>
);

export const Rounded: React.FC<{ width: number; height: number; radius?: number; children: React.ReactNode; style?: React.CSSProperties }> = ({
  width,
  height,
  radius = 36,
  children,
  style,
}) => (
  <div style={{ width, height, borderRadius: radius, overflow: "hidden", position: "relative", boxShadow: shadow, background: "#0C0E10", ...style }}>
    {children}
  </div>
);

export const Browser: React.FC<{ width: number; height: number; children: React.ReactNode; style?: React.CSSProperties }> = ({
  width,
  height,
  children,
  style,
}) => (
  <div style={{ width, height, borderRadius: 28, overflow: "hidden", boxShadow: shadow, background: "#fff", ...style }}>
    <div style={{ height: 52, background: "#E4EBEF", display: "flex", alignItems: "center", gap: 12, paddingLeft: 22 }}>
      {["#E5262B", "#FFB800", "#12A150"].map((c) => (
        <div key={c} style={{ width: 16, height: 16, borderRadius: 8, background: c }} />
      ))}
    </div>
    <div style={{ position: "relative", width, height: height - 52, overflow: "hidden" }}>{children}</div>
  </div>
);

/** Pill chip. `tone` accent is white on teal, card is ink on the light blue. */
export const Chip: React.FC<{
  children: React.ReactNode;
  delay?: number;
  size?: number;
  tone?: "accent" | "card" | "ink";
}> = ({ children, delay = 0, size = 64, tone = "accent" }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const p = spring({ frame: frame - delay, fps, config: { damping: 11, stiffness: 170 } });
  const colors = {
    accent: [brand.accent, brand.onAccent],
    card: [brand.card, brand.text],
    ink: [brand.text, brand.onAccent],
  }[tone];
  return (
    <div
      style={{
        display: "inline-block",
        fontFamily: brand.fontFamily,
        fontWeight: 700,
        fontSize: size,
        lineHeight: 1,
        padding: `${size * 0.3}px ${size * 0.55}px`,
        borderRadius: 999,
        background: colors?.[0],
        color: colors?.[1],
        opacity: Math.min(1, p * 1.4),
        transform: `scale(${interpolate(p, [0, 1], [0.6, 1])})`,
        boxShadow: "0 10px 30px rgba(0, 31, 40, 0.25)",
      }}
    >
      {children}
    </div>
  );
};

/** Big text on a card coloured plate so it reads over footage. Springs in at `delay`. */
export const Plate: React.FC<{
  children: React.ReactNode;
  delay?: number;
  size?: number;
  slam?: boolean;
  tone?: "card" | "accent";
  style?: React.CSSProperties;
}> = ({ children, delay = 0, size = 96, slam = false, tone = "card", style }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const p = spring({ frame: frame - delay, fps, config: { damping: slam ? 18 : 14, stiffness: slam ? 260 : 140 } });
  const scale = slam ? interpolate(p, [0, 1], [1.15, 1]) : interpolate(p, [0, 1], [0.94, 1]);
  const y = slam ? 0 : interpolate(p, [0, 1], [size * 0.5, 0]);
  return (
    <div
      style={{
        display: "inline-block",
        fontFamily: brand.fontFamily,
        fontWeight: 700,
        fontSize: size,
        lineHeight: 1.08,
        color: tone === "card" ? brand.text : brand.onAccent,
        background: tone === "card" ? brand.card : brand.accent,
        padding: `${size * 0.16}px ${size * 0.3}px`,
        borderRadius: size * 0.3,
        opacity: Math.min(1, p * 1.6),
        transform: `translateY(${y}px) scale(${scale})`,
        boxShadow: "0 14px 40px rgba(0, 31, 40, 0.28)",
        ...style,
      }}
    >
      {children}
    </div>
  );
};

/** Plain text (on the card background, no plate). */
export const Text: React.FC<{
  children: React.ReactNode;
  delay?: number;
  size?: number;
  color?: string;
  weight?: number;
  align?: "left" | "center";
  style?: React.CSSProperties;
}> = ({ children, delay = 0, size = 72, color = brand.text, weight = 700, align = "center", style }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const p = spring({ frame: frame - delay, fps, config: { damping: 14, stiffness: 140 } });
  return (
    <div
      style={{
        fontFamily: brand.fontFamily,
        fontWeight: weight,
        fontSize: size,
        lineHeight: 1.1,
        color,
        textAlign: align,
        opacity: Math.min(1, p * 1.6),
        transform: `translateY(${interpolate(p, [0, 1], [size * 0.4, 0])}px)`,
        ...style,
      }}
    >
      {children}
    </div>
  );
};

/** Counts from 0 to `to` over `seconds` (ease out), formatted by `format`. */
export const Counter: React.FC<{ to: number; seconds: number; format: (n: number) => string }> = ({ to, seconds, format }) => {
  const frame = useCurrentFrame();
  const t = Math.min(1, frame / f(seconds));
  return <>{format(Math.round(to * (1 - (1 - t) ** 3)))}</>;
};

/** An outline ring moving between rects (focus or highlight). Rects are [x, y, w, h]; `at` frames per stop. */
export const FocusRing: React.FC<{ stops: [number, number, number, number][]; times: number[]; radius?: number; color?: string; weight?: number }> = ({
  stops,
  times,
  radius = 22,
  color = "#79D0F5",
  weight = 6,
}) => {
  const frame = useCurrentFrame();
  const at = (i: 0 | 1 | 2 | 3) =>
    interpolate(frame, times, stops.map((s) => s[i]), {
      extrapolateLeft: "clamp",
      extrapolateRight: "clamp",
      easing: (x) => 1 - (1 - x) ** 3,
    });
  return (
    <div
      style={{
        position: "absolute",
        left: at(0),
        top: at(1),
        width: at(2),
        height: at(3),
        borderRadius: radius,
        border: `${weight}px solid ${color}`,
        boxShadow: `0 0 40px ${color}`,
      }}
    />
  );
};

/** Two column chat grid from the real TV chats still, re-laid out without the two film like rows. 1920x1080 space. */
export const TV_CARDS = {
  studyHub: [99, 441, 828, 165],
  nature: [975, 441, 834, 165],
  weekend: [99, 636, 828, 165],
  family: [975, 636, 834, 165],
} as const satisfies Record<string, [number, number, number, number]>;

export const TvChats: React.FC<{ children?: React.ReactNode }> = ({ children }) => (
  <div style={{ position: "absolute", left: 0, top: 0, width: 1920, height: 1080, background: "#0C0E10" }}>
    <Crop src="assets/captures/trailer-C3.webp" aspect={16 / 9} rect={[0, 0, 1, 0.4]} width={1920} style={{ position: "absolute", left: 0, top: 0 }} />
    <Crop src="assets/captures/trailer-C3.webp" aspect={16 / 9} rect={[0, 0.595, 1, 0.36]} width={1920} style={{ position: "absolute", left: 0, top: 432 }} />
    {children}
  </div>
);

/** Maps the 1920x1080 TV space onto the composition (scale to width, anchored to the top left). */
export const TvSpace: React.FC<{ scale?: number; x?: number; y?: number; origin?: string; children: React.ReactNode }> = ({
  scale = 1,
  x = 0,
  y = 0,
  origin = "50% 50%",
  children,
}) => (
  <AbsoluteFill style={{ overflow: "hidden", background: "#0C0E10" }}>
    <div style={{ position: "absolute", inset: 0, transform: `translate(${x}px, ${y}px) scale(${scale})`, transformOrigin: origin }}>{children}</div>
  </AbsoluteFill>
);

/** Content column for 9:16 shots: inside the platform safe zones and above the caption line. */
export const Body: React.FC<{
  children: React.ReactNode;
  justify?: "flex-start" | "center" | "flex-end";
  gap?: number;
}> = ({ children, justify = "flex-start", gap = 28 }) => (
  <AbsoluteFill
    style={{
      paddingTop: SAFE_TOP,
      paddingBottom: SAFE_BOTTOM + 200,
      paddingLeft: 72,
      paddingRight: 72,
      display: "flex",
      flexDirection: "column",
      alignItems: "center",
      justifyContent: justify,
      gap,
    }}
  >
    {children}
  </AbsoluteFill>
);

/** Clay art sized and placed for the 9:16 card; `y` is the offset from the frame centre. */
export const clayY = 40;
