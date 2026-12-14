/**
 * Whether the page runs on a device with little memory: the Android TV app
 * says so through its bridge (`TiagoTVNative.lowMemory`, under 1.5 GB of
 * RAM, like the ViewSonic M2e). The LG build has no bridge: never low.
 * There the page loads pictures only once the remote stops moving
 * (image-queue.ts) and keeps fewer cards and rows ready off screen
 * (row.ts, vpage.ts): Chromium 48 runs inside the app's own process, and
 * moving fast through the menu got the app closed.
 */
let cached: boolean | null = null;

export function lowMemory(): boolean {
    if (cached === null) {
        cached = ask();
    }
    return cached;
}

function ask(): boolean {
    const bridge = (window as unknown as { TiagoTVNative?: { lowMemory?: () => boolean } }).TiagoTVNative;
    try {
        return !!bridge && typeof bridge.lowMemory === 'function' && bridge.lowMemory() === true;
    } catch (error) {
        return false;
    }
}

/** For tests: forget the answer. */
export function resetLowMemory(value: boolean | null = null): void {
    cached = value;
}
