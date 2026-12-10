import React from "react";
import { AbsoluteFill, Img, interpolate, spring, staticFile, useCurrentFrame, useVideoConfig } from "remotion";
import { brand } from "../brand";
import { SafeArea } from "./SafeArea";

/** End card on the card colour. Landscape puts the clay art beside the text, portrait stacks it. */
export const EndCard: React.FC<{
  /** Extra lines under the links (for example "Free and open source, GPL-3.0"). */
  extra?: string[];
  /** Optional clay art (relative to public/), landscape only. */
  art?: string;
}> = ({ extra = [], art }) => {
  const frame = useCurrentFrame();
  const { fps, width, height } = useVideoConfig();
  const wide = width > height;
  const p = spring({ frame, fps, config: { damping: 16 } });
  const logo = wide ? 180 : Math.min(width * 0.22, 240);
  const mask = "radial-gradient(closest-side, #000 80%, transparent 100%)";
  return (
    <AbsoluteFill style={{ background: brand.card, fontFamily: brand.fontFamily, color: brand.text }}>
      <SafeArea>
        <div
          style={{
            flex: 1,
            display: "flex",
            flexDirection: wide ? "row" : "column",
            alignItems: "center",
            justifyContent: "center",
            gap: wide ? 60 : 0,
            opacity: interpolate(p, [0, 1], [0, 1]),
            transform: `translateY(${interpolate(p, [0, 1], [24, 0])}px)`,
            paddingBottom: wide ? 110 : 0,
          }}
        >
          {wide && art ? (
            <Img src={staticFile(art)} style={{ width: 600, height: 600, maskImage: mask, WebkitMaskImage: mask }} />
          ) : null}
          <div
            style={{
              display: "flex",
              flexDirection: "column",
              alignItems: wide ? "flex-start" : "center",
              gap: wide ? 20 : 26,
              textAlign: wide ? "left" : "center",
            }}
          >
            <Img src={staticFile(brand.logo)} style={{ width: logo, height: logo, borderRadius: logo * 0.22 }} />
            <div style={{ fontSize: wide ? 110 : 96, fontWeight: 700, color: brand.accent, lineHeight: 1 }}>TMPlayer</div>
            <div
              style={{
                background: brand.accent,
                color: brand.onAccent,
                fontSize: wide ? 64 : 56,
                fontWeight: 600,
                padding: "14px 40px",
                borderRadius: 999,
              }}
            >
              {brand.url}
            </div>
            <div style={{ fontSize: wide ? 44 : 40, fontWeight: 600 }}>{brand.legalUrl}</div>
            {extra.map((line) => (
              <div key={line} style={{ fontSize: wide ? 38 : 34, fontWeight: 600 }}>
                {line}
              </div>
            ))}
            <div style={{ fontSize: wide ? 34 : 32, fontWeight: 400, opacity: 0.85 }}>{brand.disclaimer}</div>
          </div>
        </div>
      </SafeArea>
    </AbsoluteFill>
  );
};
