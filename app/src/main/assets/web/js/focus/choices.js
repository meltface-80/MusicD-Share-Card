// @ts-check
/*
 * What Discover is narrowed to. A choice is a genre ("jazz") or one style of it
 * ("alt:Shoegaze"), to have or to leave out. A style without a choice of its own
 * goes with its genre; the server reads the two lists by the same rule.
 */

/**
 * @typedef {{ with: string[], without: string[] }} Focus
 * @typedef {"on" | "not" | "off"} Choice
 * @typedef {{ key: string, title: string, styles: string[] }} Genre
 */

/** @returns {Focus} */
export const everything = () => ({ with: [], without: [] });

/** @param {Focus} focus */
export const count = (focus) => focus.with.length + focus.without.length;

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
  const after = { with: focus.with.filter(keep), without: focus.without.filter(keep) };
  if (next !== genre) {
    if (next === "on") after.with.push(token);
    if (next === "not") after.without.push(token);
  }
  return after;
}

/** @param {Focus} a @param {Focus} b */
export const same = (a, b) =>
  sorted(a.with) === sorted(b.with) && sorted(a.without) === sorted(b.without);

/** @param {string[]} tokens */
const sorted = (tokens) => [...tokens].sort().join(",");

/** The focus as a name for itself: "Jazz, Shoegaze, no Metal". @param {Focus} focus @param {Genre[]} genres */
export function inWords(focus, genres) {
  const name = (/** @type {string} */ t) =>
    t.includes(":") ? t.slice(t.indexOf(":") + 1) : genres.find((g) => g.key === t)?.title || t;
  return [...focus.with.map(name), ...focus.without.map((t) => "no " + name(t))].join(", ");
}

/** What to ask the server for new records with. @param {Focus} focus */
export function asQuery(focus) {
  return ["with", "without"].map((side) => {
    const tokens = focus[/** @type {keyof Focus} */ (side)];
    return tokens.length ? `${side}=${encodeURIComponent(tokens.join(","))}` : "";
  }).filter(Boolean).join("&");
}
