import React from "react";
import { useCurrentFrame, useVideoConfig } from "remotion";
import type { Caption } from "@remotion/captions";
import { brand } from "../brand";

/** Word-by-word captions. `words` is a JSON array of Caption (text, startMs, endMs, timestampMs, confidence). */
export const Captions: React.FC<{
  words: Caption[];
  fontSize?: number;
  /** Words shown around the active one. */
  windowSize?: number;
  /** Light plate behind the line so it stays readable over footage. */
  plate?: boolean;
}> = ({ words, fontSize = 64, windowSize = 6, plate = true }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const ms = (frame / fps) * 1000;
  let active = words.findIndex((w) => ms >= w.startMs && ms < w.endMs);
  if (active === -1) {
    active = words.filter((w) => w.startMs <= ms).length - 1;
  }
  if (active < 0) return null;
  const start = Math.floor(active / windowSize) * windowSize;
  const page = words.slice(start, start + windowSize);
  return (
    <div
      style={{
        background: plate ? "rgba(173, 225, 246, 0.94)" : undefined,
        borderRadius: 28,
        padding: plate ? "14px 22px" : undefined,
        boxShadow: plate ? "0 10px 30px rgba(0, 31, 40, 0.25)" : undefined,
        fontFamily: brand.fontFamily,
        fontWeight: 700,
        fontSize,
        lineHeight: 1.2,
        textAlign: "center",
        color: brand.text,
        whiteSpace: "pre-wrap",
      }}
    >
      {page.map((w, i) => (
        <span
          key={start + i}
          style={{
            color: start + i === active ? brand.onAccent : brand.text,
            background: start + i === active ? brand.accent : "transparent",
            borderRadius: 12,
            padding: "0 10px",
          }}
        >
          {w.text.trim()}{" "}
        </span>
      ))}
    </div>
  );
};
