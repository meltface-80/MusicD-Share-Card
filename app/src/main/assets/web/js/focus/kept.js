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
export function asFocus(value) {
  const list = (/** @type {any} */ v) => Array.isArray(v) ? v.filter((t) => typeof t === "string") : [];
  const number = (/** @type {any} */ v) => Number.isInteger(v) ? v : 0;
  const focus = {
    with: list(value?.with), without: list(value?.without), from: number(value?.from), to: number(value?.to)
  };
  return number(value?.saved) ? { ...focus, saved: value.saved } : focus;
}

/** @param {string} key */
export function stored(key) {
  try {
    return JSON.parse(recall(key) || "null");
  } catch {
    return null;
  }
}

export const currentFocus = () => asFocus(stored(FOCUS_KEY));

/** @param {Focus} focus */
export const setFocus = (focus) => remember(FOCUS_KEY, count(focus) ? JSON.stringify(focus) : "");

/**
 * Bookmarks under one key, in the order they were made.
 * @template {{ name: string }} T
 * @param {string} key @param {(kept: any) => Omit<T, "name">} read what is behind the name
 */
export function bookmarkShelf(key, read) {
  const all = () => {
    const list = stored(key);
    return /** @type {T[]} */ (Array.isArray(list)
      ? list.filter((b) => b && b.name).map((b) => ({ name: String(b.name), ...read(b) })) : []);
  };
  const keep = (/** @type {T[]} */ list) => remember(key, list.length ? JSON.stringify(list) : "");
  return {
    all,
    /** The same name again is saved over. @param {T} bookmark */
    add(bookmark) {
      const list = all();
      const at = list.findIndex((b) => b.name.toLowerCase() === bookmark.name.toLowerCase());
      if (at >= 0) list[at] = bookmark;
      else list.push(bookmark);
      keep(list.slice(-MOST));
    },
    /** @param {string} name */
    remove: (name) => keep(all().filter((b) => b.name !== name))
  };
}

/** @type {ReturnType<typeof bookmarkShelf<Bookmark>>} */
const shelf = bookmarkShelf(BOOKMARKS_KEY, (b) => ({ focus: asFocus(b.focus) }));
export const bookmarks = shelf.all;
/** @param {string} name @param {Focus} focus */
export const addBookmark = (name, focus) => shelf.add({ name, focus });
export const removeBookmark = shelf.remove;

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
