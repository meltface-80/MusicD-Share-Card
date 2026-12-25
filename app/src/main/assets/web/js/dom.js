// @ts-check
/* The page's fixed elements, and the few ways it makes new ones. */

/** @param {string} id */
export function el(id) {
  const found = document.getElementById(id);
  if (!found) throw new Error("the page has no #" + id);
  return found;
}

export const stage = el("stage");
export const wrap = /** @type {HTMLElement} */ (document.querySelector(".wrap"));
export const nowEl = el("now");
export const actions = el("actions");
export const hintEl = el("hint");
export const errEl = el("err");
export const zoneSel = /** @type {HTMLSelectElement} */ (el("zone"));
export const zoneWrap = el("zone-wrap");
export const updateEl = el("update");
export const tracksEl = el("tracks");
export const linksEl = el("links");
export const simEl = el("similar");
export const refresh = /** @type {HTMLButtonElement} */ (el("refresh"));
export const settingsBtn = el("settings");
export const headerEl = el("bar");
export const backBtn = el("back");
export const miniEl = el("mini");
export const tabHome = el("tab-home");
export const tabCard = el("tab-card");
export const tabNew = el("tab-new");
export const tabLibrary = el("tab-library");
export const tabSearch = el("tab-search");

const ENTITIES = { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" };

/**
 * Anything put into markup goes through here first: room names, albums and
 * artists all come off the network.
 * @param {unknown} value
 */
export function escapeHtml(value) {
  return String(value).replace(/[&<>"']/g,
    (c) => ENTITIES[/** @type {keyof typeof ENTITIES} */ (c)]);
}

/** @param {string} className @param {string} label */
export function button(className, label) {
  const b = document.createElement("button");
  b.className = className;
  b.appendChild(span(label));
  return b;
}

/**
 * A plain link, with no `target`: on Android the shell hands anything that is
 * not this server to the app that claims it, and on iOS an https link does the
 * same. A new window would open nothing in the WebView.
 * @param {string} href @param {string} label @param {string} className
 */
export function link(href, label, className) {
  const a = document.createElement("a");
  a.href = href;
  a.rel = "noreferrer";
  a.className = className;
  a.appendChild(span(label));
  return a;
}

/** @param {string} text */
function span(text) {
  const s = document.createElement("span");
  s.textContent = text;
  return s;
}

/** The words on a button or link made here. @param {Element} b @param {string} text */
export function relabel(b, text) {
  const s = b.querySelector("span");
  if (s) s.textContent = text;
}

/** Say something on a button for a moment, then what it said before. @param {Element} b @param {string} text */
export function flash(b, text) {
  const s = b.querySelector("span");
  if (!s) return;
  const was = s.textContent;
  s.textContent = text;
  setTimeout(() => { s.textContent = was; }, 1800);
}

/** @param {string} id @param {() => void} fn */
export function bind(id, fn) {
  const found = document.getElementById(id);
  if (found) found.onclick = () => fn();
}
