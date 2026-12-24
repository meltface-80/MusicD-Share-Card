// @ts-check
/* Playing a record from its first song, on whatever Spotify is playing on. */
import { errEl } from "../dom.js";
import { state } from "../state.js";
import { errorText, send } from "../net.js";
import { askWhere, closeWhere } from "./where.js";

/** @typedef {import("./row.js").Answer} Answer */

/**
 * @param {{ album: string, artist: string, uri?: string }} record
 * @param {(is: "starting" | "waiting" | "playing", said: string) => void} show how far it is, on the button
 * @param {(answer: Answer) => void} [started]
 * @param {string} [device] where, once somebody has been asked
 */
export async function playNow(record, show, started, device) {
  const mine = state.token;
  errEl.textContent = "";
  closeWhere();
  show("starting", "Starting…");
  try {
    /** @type {Answer} */
    const answer = await send("/api/spotify/play", { ...record, device });
    if (mine !== state.token) return;
    if (answer.choose) {
      show("waiting", "Play now");
      askWhere("Where should it play?", answer.choose, (id) => playNow(record, show, started, id));
      return;
    }
    show("playing", answer.said);
    started?.(answer);
  } catch (e) {
    if (mine !== state.token) return;
    show("waiting", "Play now");
    errEl.textContent = errorText(e);
  }
}
