import React from "react";
import { AbsoluteFill, useVideoConfig } from "remotion";
import { SAFE_BOTTOM, SAFE_TOP } from "../brand";

/** Keeps children out of the platform UI zones on 9:16 (top 250px, bottom 400px). Landscape gets a plain gutter. */
export const SafeArea: React.FC<{ children: React.ReactNode; gutter?: number }> = ({
  children,
  gutter = 72,
}) => {
  const { width, height } = useVideoConfig();
  const vertical = height > width;
  return (
    <AbsoluteFill
      style={{
        paddingTop: vertical ? SAFE_TOP : gutter,
        paddingBottom: vertical ? SAFE_BOTTOM : gutter,
        paddingLeft: gutter,
        paddingRight: gutter,
      }}
    >
      {children}
    </AbsoluteFill>
  );
};
