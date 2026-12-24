// @ts-check
/* The focus Discover is on and the bookmarks, kept on this device. */
import { recall, remember } from "../storage.js";
import { getJson } from "../net.js";
import { count, everything, same } from "./choices.js";

/** @typedef {import("./choices.js").Focus} Focus @typedef {{ name: string, focus: Focus }} Bookmark */

const FOCUS_KEY = "sharecard.focus";
const BOOKMARKS_KEY = "sharecard.bookmarks";

/** Enough to choose from, and no more than the bar can be scrolled through. */
const MOST = 20;

/** @param {any} value @returns {Focus} whatever was stored, as a focus */
function asFocus(value) {
  const list = (/** @type {any} */ v) => Array.isArray(v) ? v.filter((t) => typeof t === "string") : [];
  const decade = (/** @type {any} */ v) => Number.isInteger(v) ? v : 0;
  return {
    with: list(value?.with), without: list(value?.without), from: decade(value?.from), to: decade(value?.to)
  };
}

/** @param {string} key */
function stored(key) {
  try {
    return JSON.parse(recall(key) || "null");
  } catch {
    return null;
  }
}

export const currentFocus = () => asFocus(stored(FOCUS_KEY));

/** @param {Focus} focus */
export const setFocus = (focus) => remember(FOCUS_KEY, count(focus) ? JSON.stringify(focus) : "");

/** @returns {Bookmark[]} in the order they were made */
export function bookmarks() {
  const list = stored(BOOKMARKS_KEY);
  return Array.isArray(list)
    ? list.filter((b) => b && b.name).map((b) => ({ name: String(b.name), focus: asFocus(b.focus) })) : [];
}

/** @param {Bookmark[]} list */
const keep = (list) => remember(BOOKMARKS_KEY, list.length ? JSON.stringify(list) : "");

/** Keep a focus under a name. The same name again is saved over. @param {string} name @param {Focus} focus */
export function addBookmark(name, focus) {
  const list = bookmarks();
  const at = list.findIndex((b) => b.name.toLowerCase() === name.toLowerCase());
  if (at >= 0) list[at] = { name, focus };
  else list.push({ name, focus });
  keep(list.slice(-MOST));
}

/** @param {string} name */
export const removeBookmark = (name) => keep(bookmarks().filter((b) => b.name !== name));

/** A bookmark tapped: its focus, or everything again when it was on already. @param {Bookmark} bookmark */
export function toggleBookmark(bookmark) {
  setFocus(same(currentFocus(), bookmark.focus) ? everything() : bookmark.focus);
}

/** @typedef {{ genres: import("./choices.js").Genre[], decades: number[] }} ToChooseFrom */

/** @type {ToChooseFrom | null} it does not change while the page is open */
let known = null;

/** @returns {Promise<ToChooseFrom>} */
export async function toChooseFrom() {
  if (!known) {
    const { genres = [], decades = [] } = await getJson("/api/genres");
    known = { genres, decades };
  }
  return known;
}
