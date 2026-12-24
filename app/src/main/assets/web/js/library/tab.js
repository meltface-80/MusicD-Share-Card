// @ts-check
/* Whether there is a Library tab: on the phone itself, once Spotify is connected. */
import { tabLibrary } from "../dom.js";
import { getJson } from "../net.js";
import { recall, remember } from "../storage.js";

/** Whether there was one the last time, so that the tabs do not move about while the server is asked. */
const KEY = "sharecard.library";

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
