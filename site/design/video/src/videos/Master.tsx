import React from "react";
import { AbsoluteFill, useVideoConfig } from "remotion";
import type { Caption } from "@remotion/captions";
import { Captions } from "../components/Captions";
import { SafeArea } from "../components/SafeArea";
import { Soundtrack } from "../fx/audio";
import { Grain } from "../fx/motion";

/** Shared shell: picture on the bottom, then grain, burned in captions, voice and music (ducked). */
export const Master: React.FC<{
  name: string;
  words: Caption[];
  frames: number;
  grain?: number;
  captionSize?: number;
  children: React.ReactNode;
}> = ({ name, words, frames, grain = 0.045, captionSize, children }) => {
  const { width, height } = useVideoConfig();
  const vertical = height > width;
  return (
    <AbsoluteFill style={{ background: "#ADE1F6" }}>
      {children}
      {grain > 0 ? <Grain opacity={grain} /> : null}
      {vertical ? (
        <SafeArea>
          <div style={{ flex: 1, display: "flex", flexDirection: "column", justifyContent: "flex-end", alignItems: "center" }}>
            <Captions words={words} fontSize={captionSize ?? 56} windowSize={4} />
          </div>
        </SafeArea>
      ) : (
        <AbsoluteFill style={{ justifyContent: "flex-end", alignItems: "center", paddingBottom: 54 }}>
          <div style={{ maxWidth: 1500 }}>
            <Captions words={words} fontSize={captionSize ?? 52} windowSize={7} />
          </div>
        </AbsoluteFill>
      )}
      <Soundtrack vo={`audio/vo/${name}.wav`} music={`audio/music/${name}.wav`} words={words} frames={frames} />
    </AbsoluteFill>
  );
};
