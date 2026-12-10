import React from "react";
import { AbsoluteFill } from "remotion";
import { brand } from "../brand";

export const Placeholder: React.FC<{ label: string }> = ({ label }) => (
  <AbsoluteFill
    style={{
      background: brand.card,
      color: brand.accent,
      fontFamily: brand.fontFamily,
      fontWeight: 700,
      fontSize: 96,
      justifyContent: "center",
      alignItems: "center",
    }}
  >
    {label}
  </AbsoluteFill>
);
