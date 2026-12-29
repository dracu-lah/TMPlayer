/** How long a card just past the screen waits before it asks. */
export const NEAR_MS = 150

/** How far past the screen a card asks for its picture: nothing where data or the device is short. */
export function askMargin(o: { saveData: boolean; fast: boolean; tv: boolean }): number {
    return o.saveData || o.fast || o.tv ? 0 : 600
}
