// @ts-check
/* The volume keys of this phone, for as long as the slider is open. */
import { getJson } from "../net.js";
import { askControls } from "./ask.js";
import { going, nowOn, on } from "./on.js";

/** The slider is open until it is aborted. @type {AbortSignal | null} */
let whileOpen = null;

/**
 * Android tells of each step while one question waits for it. Where it does not, Spotify is asked
 * once how loud it is by now.
 * @param {AbortSignal} signal
 */
export async function followKeys(signal) {
  whileOpen = signal;
  /** @type {number | null} */
  let have = null;
  let isTold = false;
  try {
    for (let follows = true; follows;) {
      const answer = await getJson("/api/spotify/volume" + (have === null ? "" : "?have=" + have), { signal });
      const isNews = answer.have !== have;
      ({ have, follows } = answer);
      if (isNews && answer.volume !== null) {
        isTold = true;
        if (on.controls) nowOn({ controls: { ...going(on.controls), volume: answer.volume } });
      }
      if (!isTold) {
        isTold = true;
        askControls();
      }
    }
  } catch {
    // Closed, or the server is gone. The slider stays where it is.
  }
}

/**
 * How long after the last press to look, and then how long after that. Android takes a step back
 * after a second when the player did not follow it, and Spotify may hear of one a moment late.
 */
const LOOK_MS = [800, 1200];

let timer = 0;
/** How loud it was before the first of the presses, or null when the last look is over. @type {number | null} */
let before = null;

const volume = () => on.controls?.volume ?? null;

/** A key was pressed, as the app itself saw. Where the slider does not go with it, Spotify is asked. */
export function keyPressed() {
  if (!whileOpen) return;
  before ??= volume();
  lookIn(0, null, whileOpen);
}

/** @param {number} time @param {number | null} seen at the look before this one @param {AbortSignal} signal */
function lookIn(time, seen, signal) {
  clearTimeout(timer);
  const mine = window.setTimeout(async () => {
    const was = volume();
    const isLost = !signal.aborted && (was === before || seen !== null && was !== seen);
    if (isLost) await askControls();
    const isAnswered = isLost && volume() !== was;
    // A key that was pressed meanwhile has a look of its own to come.
    if (timer !== mine) before = isAnswered ? volume() : before;
    else if (isAnswered || signal.aborted || time + 1 === LOOK_MS.length) before = null;
    else lookIn(time + 1, was, signal);
  }, LOOK_MS[time]);
  timer = mine;
}
