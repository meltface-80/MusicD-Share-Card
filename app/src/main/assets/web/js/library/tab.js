// @ts-check
/* Whether Spotify is there to steer: on the phone itself, once it is connected. The Library goes with it. */
import { tabLibrary } from "../dom.js";
import { getJson } from "../net.js";
import { recall, remember } from "../storage.js";

/** Whether there was one the last time, so that the tabs do not move about while the server is asked. */
const KEY = "sharecard.library";

/** Whether there is anything of Spotify's to show. */
export const hasPlayer = () => !tabLibrary.classList.contains("hidden");

export async function offerLibrary() {
  tabLibrary.classList.toggle("hidden", !recall(KEY));
  try {
    showTab(await getJson("/api/spotify"));
  } catch {
    // The tabs stay as they were.
  }
}

/** @param {{ connected: boolean, onDevice: boolean }} account */
export function showTab({ connected, onDevice }) {
  const isThere = connected && onDevice;
  remember(KEY, isThere ? "1" : "");
  tabLibrary.classList.toggle("hidden", !isThere);
}
