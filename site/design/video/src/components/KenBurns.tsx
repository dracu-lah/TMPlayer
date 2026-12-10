import React from "react";
import { AbsoluteFill, Img, interpolate, staticFile, useCurrentFrame, useVideoConfig } from "remotion";

/** Slow zoom and pan over a still. `src` is relative to public/. */
export const KenBurns: React.FC<{
  src: string;
  fromScale?: number;
  toScale?: number;
  /** Pan in px at the end (x, y). */
  pan?: [number, number];
  children?: React.ReactNode;
}> = ({ src, fromScale = 1, toScale = 1.15, pan = [0, 0], children }) => {
  const frame = useCurrentFrame();
  const { durationInFrames } = useVideoConfig();
  const t = interpolate(frame, [0, durationInFrames - 1], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const scale = fromScale + (toScale - fromScale) * t;
  return (
    <AbsoluteFill style={{ overflow: "hidden" }}>
      <AbsoluteFill style={{ transform: `translate(${pan[0] * t}px, ${pan[1] * t}px) scale(${scale})` }}>
        <Img src={staticFile(src)} style={{ width: "100%", height: "100%", objectFit: "cover" }} />
      </AbsoluteFill>
      {children}
    </AbsoluteFill>
  );
};
