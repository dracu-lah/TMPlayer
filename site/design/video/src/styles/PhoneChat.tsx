import React from "react";
import { AbsoluteFill, interpolate, useCurrentFrame, useVideoConfig } from "remotion";
import { Cap, Clip } from "./kit/Plate";

/*
 * The family group on your own phone, seen from the sofa (style 03, shots S1, S2, S4, S12). A
 * generic chat drawn here, not a real app: names and avatars are grey bars and soft blobs, the
 * only readable thing is the video message. No real Telegram UI, so nothing to blur.
 */

const W = 640;
const H = 1290;

const Bar: React.FC<{ w: number; c?: string; h?: number }> = ({ w, c = "rgba(255,255,255,0.22)", h = 14 }) => (
  <div style={{ width: w, height: h, borderRadius: h / 2, background: c, filter: "blur(1.5px)" }} />
);

const Bubble: React.FC<{ lines: number[]; me?: boolean; name?: string }> = ({ lines, me, name }) => (
  <div
    style={{
      alignSelf: me ? "flex-end" : "flex-start",
      display: "flex",
      gap: 12,
      alignItems: "flex-end",
      flexDirection: me ? "row-reverse" : "row",
    }}
  >
    {me ? null : <div style={{ width: 44, height: 44, borderRadius: 22, background: "#8d7a63", filter: "blur(3px)" }} />}
    <div
      style={{
        padding: "16px 20px",
        borderRadius: 22,
        background: me ? "#2f6b55" : "#23272c",
        display: "flex",
        flexDirection: "column",
        gap: 10,
      }}
    >
      {name ? <Bar w={90} c={name} h={12} /> : null}
      {lines.map((w, i) => (
        <Bar key={i} w={w} />
      ))}
    </div>
  </div>
);

/** `playing`: seconds after which the video message plays inside its bubble (tiny, as in L03). */
export const Screen: React.FC<{ playing?: number; tapAt?: number }> = ({ playing, tapAt }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const t = frame / fps;
  const tap = tapAt === undefined ? 0 : interpolate(t - tapAt, [0, 0.08, 0.35], [0, 1, 0], { extrapolateLeft: "clamp", extrapolateRight: "clamp" });
  const on = playing !== undefined && t >= playing;
  return (
    <AbsoluteFill style={{ background: "#121417", fontFamily: "Anek Latin", color: "#e9edf1" }}>
      <div style={{ height: 120, display: "flex", alignItems: "center", gap: 18, padding: "40px 26px 0", background: "#1a1d21" }}>
        <div style={{ fontSize: 40, opacity: 0.8 }}>{"<"}</div>
        <div style={{ width: 58, height: 58, borderRadius: 29, background: "#c78b4a", filter: "blur(2px)" }} />
        <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
          <div style={{ fontSize: 34, fontWeight: 600 }}>Family</div>
          <Bar w={150} h={10} c="rgba(255,255,255,0.18)" />
        </div>
      </div>
      <div style={{ display: "flex", flexDirection: "column", gap: 20, padding: "26px 22px" }}>
        <Bubble lines={[300, 210]} name="#e7a35a" />
        <Bubble lines={[180]} me />
        <Bubble lines={[340, 260, 120]} name="#7fb6e8" />
        <Bubble lines={[230]} name="#e7a35a" />
        <Bubble lines={[150]} me />
        <div style={{ alignSelf: "flex-start", display: "flex", gap: 12, alignItems: "flex-end" }}>
          <div style={{ width: 44, height: 44, borderRadius: 22, background: "#a46b8a", filter: "blur(3px)" }} />
          <div style={{ borderRadius: 22, overflow: "hidden", background: "#23272c", width: 470 }}>
            <div style={{ padding: "12px 18px" }}>
              <Bar w={110} c="#c69be0" h={12} />
            </div>
            <div style={{ position: "relative", width: 470, height: 264, overflow: "hidden", background: "#000" }}>
              <div style={{ position: "absolute", left: -10, top: -6, width: 1920, height: 1080, scale: `${490 / 1920}`, transformOrigin: "0 0" }}>
                {on ? <Cap src="assets/footage/01-sheru-boss/clean-playing.mp4" from={1} /> : <Cap src="assets/footage/01-sheru-boss/clean-playing.mp4" from={1} hold={0} />}
              </div>
              {on ? null : (
                <AbsoluteFill style={{ alignItems: "center", justifyContent: "center", background: "rgba(0,0,0,0.25)" }}>
                  <div style={{ width: 84, height: 84, borderRadius: 42, background: "rgba(0,0,0,0.55)", display: "flex", alignItems: "center", justifyContent: "center" }}>
                    <div style={{ width: 0, height: 0, borderLeft: "30px solid #fff", borderTop: "18px solid transparent", borderBottom: "18px solid transparent", marginLeft: 8 }} />
                  </div>
                </AbsoluteFill>
              )}
              <div style={{ position: "absolute", left: 12, top: 12, fontSize: 22, padding: "2px 10px", borderRadius: 10, background: "rgba(0,0,0,0.55)" }}>
                {on ? "0:0" + Math.min(9, Math.floor(t - playing)) : "18:42"}
              </div>
              <div style={{ position: "absolute", left: 235 - 70, top: 132 - 70, width: 140, height: 140, borderRadius: 70, background: "rgba(255,255,255,0.35)", opacity: tap }} />
            </div>
            <div style={{ padding: "10px 18px 14px", display: "flex", justifyContent: "flex-end", fontSize: 22, opacity: 0.6 }}>9:41 PM</div>
          </div>
        </div>
      </div>
      <div style={{ position: "absolute", left: 0, right: 0, bottom: 0, height: 110, background: "#1a1d21", display: "flex", alignItems: "center", padding: "0 24px", gap: 16 }}>
        <div style={{ flex: 1, height: 64, borderRadius: 32, background: "#25292e" }} />
        <div style={{ width: 64, height: 64, borderRadius: 32, background: "#2f6b55" }} />
      </div>
    </AbsoluteFill>
  );
};

/**
 * The phone held low in front of you, the sofa soft behind. `lean` tips it back (degrees); `push`
 * is a scale ramp over the shot for the slow push in of S12.
 */
export const PhonePov: React.FC<{
  playing?: number;
  tapAt?: number;
  lean?: number;
  push?: [number, number];
  durationInFrames: number;
}> = ({ playing, tapAt, lean = 14, push = [1, 1], durationInFrames }) => {
  const frame = useCurrentFrame();
  const p = Math.min(1, frame / Math.max(1, durationInFrames - 1));
  const z = push[0] + (push[1] - push[0]) * p;
  const sway = Math.sin(frame / 23) * 0.6;
  return (
    <AbsoluteFill style={{ background: "#2a2018", overflow: "hidden" }}>
      {/* the room: the sofa plate, far out of focus and warm */}
      <AbsoluteFill style={{ filter: "blur(26px) brightness(0.8) saturate(1.1)", scale: "1.15" }}>
        <Clip src="assets/footage/03-family-skit/gen-s5-palm.mp4" from={0} rate={0.2} />
      </AbsoluteFill>
      <AbsoluteFill style={{ perspective: 1400, alignItems: "center", justifyContent: "center", paddingTop: 260 }}>
        <div
          style={{
            width: W,
            height: H,
            borderRadius: 64,
            padding: 16,
            background: "linear-gradient(160deg, #2b2e33, #0c0d0f 40%)",
            boxShadow: "0 60px 120px rgba(0,0,0,0.55), inset 0 0 0 2px rgba(255,255,255,0.08)",
            transform: `scale(${z}) rotateX(${lean}deg) rotateZ(${-3 + sway}deg)`,
            transformOrigin: "50% 70%",
          }}
        >
          <div style={{ position: "relative", width: "100%", height: "100%", borderRadius: 50, overflow: "hidden", filter: "blur(0.4px)" }}>
            <Screen playing={playing} tapAt={tapAt} />
            <AbsoluteFill style={{ background: "linear-gradient(125deg, rgba(255,255,255,0.10) 0%, rgba(255,255,255,0) 40%)" }} />
          </div>
        </div>
      </AbsoluteFill>
    </AbsoluteFill>
  );
};
