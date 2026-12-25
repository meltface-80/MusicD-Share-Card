// @ts-check
/* Whether Spotify is there to steer: on the phone itself, once it is connected. Home, the Library and Search go with it. */
import { tabCard, tabHome, tabLibrary, tabSearch } from "../dom.js";
import { getJson } from "../net.js";
import { recall, remember } from "../storage.js";

/** Whether there was one the last time, so that the tabs do not move about while the server is asked. */
const KEY = "sharecard.library";

/** Whether there is anything of Spotify's to show. */
export const hasPlayer = () => !tabLibrary.classList.contains("hidden");

export async function offerLibrary() {
  offer(!!recall(KEY));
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
  offer(isThere);
}

/** @param {boolean} isThere */
function offer(isThere) {
  for (const tab of [tabHome, tabLibrary, tabSearch]) tab.classList.toggle("hidden", !isThere);
  tabCard.classList.toggle("hidden", isThere);
}
