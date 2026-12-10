import React from "react";
import { interpolate, spring, useCurrentFrame, useVideoConfig } from "remotion";
import { brand } from "../brand";

/** Title whose words spring in one after another. */
export const KineticTitle: React.FC<{
  text: string;
  fontSize?: number;
  stagger?: number;
  color?: string;
}> = ({ text, fontSize = 120, stagger = 4, color = brand.text }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  return (
    <div
      style={{
        fontFamily: brand.fontFamily,
        fontWeight: 700,
        fontSize,
        lineHeight: 1.05,
        color,
        display: "flex",
        flexWrap: "wrap",
        gap: `0 ${fontSize * 0.25}px`,
      }}
    >
      {text.split(" ").map((word, i) => {
        const p = spring({ frame: frame - i * stagger, fps, config: { damping: 14 } });
        return (
          <span
            key={i}
            style={{
              display: "inline-block",
              opacity: interpolate(p, [0, 1], [0, 1]),
              transform: `translateY(${interpolate(p, [0, 1], [fontSize * 0.5, 0])}px)`,
            }}
          >
            {word}
          </span>
        );
      })}
    </div>
  );
};
