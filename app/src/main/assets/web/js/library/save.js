// @ts-check
/* Saving an album to the library at Spotify, and taking it out again. */
import { button, errEl, relabel } from "../dom.js";
import { state } from "../state.js";
import { errorText, send } from "../net.js";
import { forgetLibrary } from "./screen.js";

/** @typedef {{ album: string, artist: string, uri?: string }} Album */

/**
 * Shown as done at once, and put back with the reason when it is not.
 * @param {Album} album @param {boolean} saved @param {(saved: boolean) => void} show
 * @returns {Promise<boolean>} whether it is
 */
export async function save({ album, artist, uri }, saved, show) {
  const mine = state.token;
  errEl.textContent = "";
  show(saved);
  try {
    await send("/api/spotify/save", { album, artist, uri, saved });
    forgetLibrary();
    return true;
  } catch (e) {
    if (mine === state.token) {
      show(!saved);
      errEl.textContent = errorText(e);
    }
    return false;
  }
}

/** The same as a button with words. @param {Album & { saved?: boolean }} album */
export function saveButton(album) {
  const b = button("", "");
  const show = (/** @type {boolean} */ saved) => {
    relabel(b, saved ? "Saved to Spotify ✓" : "Save to Spotify");
    b.setAttribute("aria-pressed", String(saved));
  };
  show(!!album.saved);
  b.onclick = async () => {
    const saved = b.getAttribute("aria-pressed") !== "true";
    // Kept with the album too, which is opened again from the wall it is on.
    if (await save(album, saved, show)) album.saved = saved;
  };
  return b;
}
