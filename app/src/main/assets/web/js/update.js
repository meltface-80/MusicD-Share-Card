// @ts-check
/* Updating the app from inside it. Offered only on the device that runs it. */
import { getJson, send } from "./net.js";

/**
 * @typedef {object} UpdateState
 * @property {boolean} onDevice whether this page is on the device the app runs on
 * @property {string} current
 * @property {boolean} available
 * @property {string | null} latest
 * @property {string | null} blocked why Android could not install it
 * @property {{ name: string, error: string | null }} phase
 * @property {number} [progress] how much of it has arrived, in percent
 * @property {boolean} [supported] false in a build that cannot update itself
 */

const POLL_MS = 700;

/** @returns {Promise<UpdateState>} */
export const status = () => getJson("/api/update/status");

/** @returns {Promise<UpdateState>} */
export const check = () => send("/api/update/check", "POST");

/** @param {UpdateState} s */
export const isWorking = (s) => ["checking", "downloading", "verifying"].includes(s.phase.name);

/** What is happening, or "" when nothing is. @param {UpdateState} s */
export function progressText(s) {
  switch (s.phase.name) {
    case "checking": return "Checking…";
    case "downloading":
      return s.progress ? `Downloading ${s.latest}… ${s.progress}%` : `Downloading ${s.latest}…`;
    case "verifying": return "Checking the download…";
    case "installing": return "Android is asking you to confirm. Tap Update there.";
    default: return "";
  }
}

/**
 * Download and hand over to Android, telling `shown` each step until it is over.
 * @param {(s: UpdateState) => boolean} shown false once nobody is looking
 */
export async function install(shown) {
  let s = await send("/api/update/apply", "POST");
  while (shown(s) && isWorking(s)) {
    await new Promise((resolve) => { setTimeout(resolve, POLL_MS); });
    s = await status();
  }
}
