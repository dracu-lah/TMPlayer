import React from "react";
import { AbsoluteFill, OffthreadVideo, staticFile } from "remotion";

/** Full-frame clip. `src` is relative to public/ (e.g. assets/captures/a.mp4). */
export const VideoClip: React.FC<{
  src: string;
  startFromFrame?: number;
  volume?: number;
  fit?: "cover" | "contain";
}> = ({ src, startFromFrame = 0, volume = 0, fit = "cover" }) => (
  <AbsoluteFill>
    <OffthreadVideo
      src={staticFile(src)}
      trimBefore={startFromFrame}
      volume={volume}
      style={{ width: "100%", height: "100%", objectFit: fit }}
    />
  </AbsoluteFill>
);
