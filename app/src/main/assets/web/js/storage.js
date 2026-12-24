// @ts-check
/* What this device remembers for itself, as text under a name. */

/**
 * For a private window, where storage throws: what is remembered then lasts as
 * long as the page does.
 * @type {Record<string, string>}
 */
const held = {};

/** @param {string} key @returns {string} "" for nothing kept */
export function recall(key) {
  if (key in held) return held[key];
  try {
    return localStorage.getItem(key) || "";
  } catch {
    return "";
  }
}

/** @param {string} key @param {string} value "" forgets it */
export function remember(key, value) {
  held[key] = value;
  try {
    if (value) localStorage.setItem(key, value);
    else localStorage.removeItem(key);
  } catch {
    // Kept in `held` for this visit.
  }
}
