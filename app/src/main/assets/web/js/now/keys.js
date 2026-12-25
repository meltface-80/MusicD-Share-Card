// @ts-check
/* The volume keys of this phone, for as long as the slider is open. */
import { getJson } from "../net.js";
import { wait } from "../wait.js";
import { askControls } from "./ask.js";
import { going, nowOn, on } from "./on.js";

/** The slider is open until it is aborted. @type {AbortSignal | null} */
let whileOpen = null;

/** How often Android has told how loud it is. */
let told = 0;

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
        told++;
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

/** After the last press. By then Android has told of it, where it does. */
const TOLD_MS = 800;
/** And after that. Android takes a step back when the player did not follow it, and Spotify may hear of one late. */
const SETTLED_MS = 1200;

let presses = 0;

/** A key was pressed, as the app itself saw. Where Android does not tell how loud it is then, Spotify is asked. */
export async function keyPressed() {
  const signal = whileOpen;
  const mine = ++presses;
  const isLast = () => mine === presses && !!signal && !signal.aborted;
  const before = told;
  await wait(TOLD_MS);
  if (!isLast()) return;
  const isUntold = told === before;
  if (isUntold && await spotifyKnows()) return;
  const settled = told;
  await wait(SETTLED_MS);
  if (isLast() && (isUntold || told !== settled)) await askControls();
}

/** Whether it says something else than the slider does. */
async function spotifyKnows() {
  const was = on.controls?.volume;
  await askControls();
  return on.controls?.volume !== was;
}
