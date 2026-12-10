import React from "react";
import { AbsoluteFill, Img, interpolate, spring, staticFile, useCurrentFrame, useVideoConfig } from "remotion";
import { brand } from "../brand";
import { SafeArea } from "./SafeArea";

export const EndCard: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps, width } = useVideoConfig();
  const p = spring({ frame, fps, config: { damping: 16 } });
  const logo = Math.min(width * 0.22, 260);
  return (
    <AbsoluteFill style={{ background: brand.card, fontFamily: brand.fontFamily, color: brand.text }}>
      <SafeArea>
        <div
          style={{
            flex: 1,
            display: "flex",
            flexDirection: "column",
            alignItems: "center",
            justifyContent: "center",
            gap: 28,
            textAlign: "center",
            opacity: interpolate(p, [0, 1], [0, 1]),
            transform: `scale(${interpolate(p, [0, 1], [0.92, 1])})`,
          }}
        >
          <Img src={staticFile(brand.logo)} style={{ width: logo, height: logo, borderRadius: logo * 0.22 }} />
          <div style={{ fontSize: 96, fontWeight: 700, color: brand.accent }}>TMPlayer</div>
          <div
            style={{
              background: brand.accent,
              color: brand.onAccent,
              fontSize: 56,
              fontWeight: 600,
              padding: "16px 40px",
              borderRadius: 999,
            }}
          >
            {brand.url}
          </div>
          <div style={{ fontSize: 40, fontWeight: 600 }}>{brand.legalUrl}</div>
          <div style={{ fontSize: 34, fontWeight: 400, opacity: 0.85 }}>{brand.disclaimer}</div>
        </div>
      </SafeArea>
    </AbsoluteFill>
  );
};
