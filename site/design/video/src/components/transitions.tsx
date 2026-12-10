import React from "react";
import { TransitionSeries, linearTiming } from "@remotion/transitions";
import { fade } from "@remotion/transitions/fade";
import { slide } from "@remotion/transitions/slide";
import { wipe } from "@remotion/transitions/wipe";

export { TransitionSeries, linearTiming, fade, slide, wipe };

/** Cross-fade between scenes. Total length = sum of scene frames minus overlaps. */
export const FadeBetween: React.FC<{ frames?: number }> = ({ frames = 12 }) => (
  <TransitionSeries.Transition presentation={fade()} timing={linearTiming({ durationInFrames: frames })} />
);

export const SlideBetween: React.FC<{ frames?: number }> = ({ frames = 12 }) => (
  <TransitionSeries.Transition
    presentation={slide({ direction: "from-right" })}
    timing={linearTiming({ durationInFrames: frames })}
  />
);
