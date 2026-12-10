import React from "react";
import { AbsoluteFill, Img, interpolate, staticFile, useCurrentFrame, useVideoConfig } from "remotion";
import { brand } from "../../brand";

/**
 * Film grain: fractal noise re-seeded every frame, drawn at half size and scaled up so the grain
 * reads like a phone sensor at night, not a fine digital dither. `amount` is the overlay opacity.
 */
export const Grain: React.FC<{ amount: number; seed?: number }> = ({ amount, seed = 0 }) => {
  const frame = useCurrentFrame();
  const id = `g${seed}`;
  return (
    <AbsoluteFill style={{ pointerEvents: "none", opacity: amount, mixBlendMode: "overlay" }}>
      <svg width={540} height={960} style={{ width: 1080, height: 1920 }}>
        <filter id={id} x="0" y="0" width="100%" height="100%">
          <feTurbulence type="fractalNoise" baseFrequency="0.85" numOctaves={2} seed={(frame * 7 + seed) % 997} />
          <feColorMatrix type="saturate" values="0" />
        </filter>
        <rect width="100%" height="100%" filter={`url(#${id})`} />
      </svg>
    </AbsoluteFill>
  );
};

/** Radial darkening of the corners. */
export const Vignette: React.FC<{ strength: number; inner?: number }> = ({ strength, inner = 42 }) => (
  <AbsoluteFill
    style={{
      pointerEvents: "none",
      background: `radial-gradient(ellipse 75% 62% at 50% 48%, rgba(0,0,0,0) ${inner}%, rgba(0,0,0,${strength}) 100%)`,
    }}
  />
);

/** A flat colour layer in a blend mode (tints, lifts, split toning). */
export const Wash: React.FC<{ color: string; mode: React.CSSProperties["mixBlendMode"]; opacity?: number }> = ({
  color,
  mode,
  opacity = 1,
}) => <AbsoluteFill style={{ pointerEvents: "none", background: color, mixBlendMode: mode, opacity }} />;

/** The small TMPlayer mark, top right at y 260, 70 % opacity, from `from` seconds. Shared by all four styles. */
export const LogoBug: React.FC<{ from: number; until: number }> = ({ from, until }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const o = interpolate(frame, [from * fps, from * fps + 5, until * fps - 4, until * fps], [0, 0.7, 0.7, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  return (
    <Img
      src={staticFile(brand.logo)}
      style={{ position: "absolute", top: 260, right: 64, width: 48, height: 48, borderRadius: 11, opacity: o }}
    />
  );
};

/**
 * The shared 2 s end card: ink background, logo, the comment-for-the-link ask and the disclaimer.
 * No URL on screen (links go in the post text). `ml` puts the ask in Malayalam with English under
 * it. Fades in over 6 frames.
 */
export const InkEndCard: React.FC<{ ml?: boolean }> = ({ ml }) => {
  const frame = useCurrentFrame();
  const o = interpolate(frame, [0, 6], [0, 1], { extrapolateRight: "clamp" });
  return (
    <AbsoluteFill
      style={{
        background: "#0D0E10",
        opacity: o,
        fontFamily: brand.fontFamily,
        color: "#F2F3F5",
        alignItems: "center",
        justifyContent: "center",
        textAlign: "center",
        padding: "0 80px 150px",
      }}
    >
      <Img src={staticFile(brand.logo)} style={{ width: 216, height: 216, borderRadius: 48 }} />
      {ml ? (
        <>
          <div style={{ marginTop: 46, fontFamily: "Anek Malayalam", fontSize: 76, fontWeight: 700, lineHeight: 1.2 }}>
            TMPLAYER എന്ന് കമന്റ് ചെയ്യൂ
          </div>
          <div style={{ marginTop: 14, fontFamily: "Anek Malayalam", fontSize: 44, fontWeight: 500, opacity: 0.9 }}>ലിങ്ക് അയച്ചു തരാം</div>
          <div style={{ marginTop: 22, fontSize: 34, fontWeight: 500, opacity: 0.78 }}>Comment TMPLAYER, we'll send you the link</div>
        </>
      ) : (
        <>
          <div style={{ marginTop: 46, fontSize: 92, fontWeight: 700, letterSpacing: -1, lineHeight: 1.1 }}>Comment TMPLAYER</div>
          <div style={{ marginTop: 22, fontSize: 42, fontWeight: 500, opacity: 0.86 }}>We'll send you the link</div>
        </>
      )}
      <div style={{ marginTop: 44, fontSize: 30, fontWeight: 400, opacity: 0.62 }}>{`${brand.disclaimer}.`}</div>
    </AbsoluteFill>
  );
};
