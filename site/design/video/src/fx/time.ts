import { FPS } from "../brand";

/** Seconds to frames at the project frame rate. */
export const f = (seconds: number): number => Math.round(seconds * FPS);
