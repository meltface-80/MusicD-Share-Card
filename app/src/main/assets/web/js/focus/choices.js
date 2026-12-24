// @ts-check
/*
 * What Discover or the library is narrowed to. A choice is a genre ("jazz") or one style of it
 * ("alt:Shoegaze"), to have or to leave out. A style without a choice of its own
 * goes with its genre; the server reads the two lists by the same rule. The years
 * are two decades, "from" the start of one "to" the end of the other, and 0 is an
 * open end. The library can also be narrowed to what was saved in the last so many days.
 */

/**
 * @typedef {{ with: string[], without: string[], from: number, to: number, saved?: number }} Focus
 * @typedef {"from" | "to"} End
 * @typedef {"on" | "not" | "off"} Choice
 * @typedef {{ key: string, title: string, styles: string[] }} Genre
 */

/** @returns {Focus} */
export const everything = () => ({ with: [], without: [], from: 0, to: 0 });

/** [days, how that is said] */
export const SAVED = /** @type {[number, string][]} */ (
  [[30, "month"], [90, "3 months"], [180, "6 months"], [365, "year"]]);

/** The years are one choice, however many ends they have. @param {Focus} focus */
export const count = (focus) =>
  focus.with.length + focus.without.length + (focus.from || focus.to ? 1 : 0) + (focus.saved ? 1 : 0);

/** @param {string} key @param {string} [style] */
const tokenOf = (key, style) => style ? `${key}:${style}` : key;

/** @param {Focus} focus @param {string} token @returns {Choice} */
function own(focus, token) {
  if (focus.without.includes(token)) return "not";
  return focus.with.includes(token) ? "on" : "off";
}

/** Whether a genre, or a style of it, is wanted. @param {Focus} focus @param {string} key @param {string} [style] */
export function choiceOf(focus, key, style) {
  const said = own(focus, tokenOf(key, style));
  return style && said === "off" ? own(focus, key) : said;
}

/** How many of a genre's styles have a choice of their own. @param {Focus} focus @param {string} key */
export const stylesChosen = (focus, key) =>
  [...focus.with, ...focus.without].filter((t) => t.startsWith(key + ":")).length;

/**
 * The focus after a tap. A genre goes from wanted to left out to neither, and
 * takes its styles with it. A style under a chosen genre goes in and out of it,
 * and the genre stays as it is.
 * @param {Focus} focus @param {string} key @param {string} [style] @returns {Focus}
 */
export function tapped(focus, key, style) {
  const now = choiceOf(focus, key, style);
  const genre = style ? own(focus, key) : "off";
  /** @type {Choice} */
  let next = now === "off" ? "on" : now === "on" ? "not" : "off";
  if (next === "off" && genre !== "off") next = "on";
  const token = tokenOf(key, style);
  const keep = (/** @type {string} */ t) => t !== token && (!!style || !t.startsWith(key + ":"));
  const after = { ...focus, with: focus.with.filter(keep), without: focus.without.filter(keep) };
  if (next !== genre) {
    if (next === "on") after.with.push(token);
    if (next === "not") after.without.push(token);
  }
  return after;
}

/**
 * The focus with one end of its years moved. The other end goes along rather than be passed.
 * @param {Focus} focus @param {End} end @param {number} decade 0 for an open end @returns {Focus}
 */
export function dated(focus, end, decade) {
  const after = { ...focus, [end]: decade };
  if (!after.from || !after.to || after.from <= after.to) return after;
  return { ...after, from: decade, to: decade };
}

/** @param {Focus} a @param {Focus} b */
export const same = (a, b) => a.from === b.from && a.to === b.to && (a.saved || 0) === (b.saved || 0) &&
  sorted(a.with) === sorted(b.with) && sorted(a.without) === sorted(b.without);

/** @param {string[]} tokens */
const sorted = (tokens) => [...tokens].sort().join(",");

/** @param {Focus} focus "1980s to 2010s", or nothing for any year */
function yearsInWords({ from, to }) {
  if (from && to) return from === to ? `${from}s` : `${from}s to ${to}s`;
  return from ? `from the ${from}s` : to ? `to the ${to}s` : "";
}

/** The focus as a name for itself: "Jazz, no Metal, 1980s to 2010s". @param {Focus} focus @param {Genre[]} genres */
export function inWords(focus, genres) {
  const name = (/** @type {string} */ t) =>
    t.includes(":") ? t.slice(t.indexOf(":") + 1) : genres.find((g) => g.key === t)?.title || t;
  const saved = SAVED.find(([days]) => days === focus.saved);
  return [...focus.with.map(name), ...focus.without.map((t) => "no " + name(t)), yearsInWords(focus),
    saved && `saved in the last ${saved[1]}`]
    .filter(Boolean).join(", ");
}

/** What to ask the server with. @param {Focus} focus */
export function asQuery(focus) {
  const asked = {
    with: focus.with.join(","), without: focus.without.join(","), from: focus.from || "", to: focus.to || "",
    saved: focus.saved || ""
  };
  return Object.entries(asked).filter(([, value]) => value)
    .map(([name, value]) => `${name}=${encodeURIComponent(value)}`).join("&");
}
