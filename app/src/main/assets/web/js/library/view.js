// @ts-check
/* How each shelf of the library is shown, its order and its focus, and the bookmarks of both. */
import { remember } from "../storage.js";
import { asQuery, count, everything, inWords, same } from "../focus/choices.js";
import { asFocus, bookmarkShelf, stored } from "../focus/kept.js";

/**
 * @typedef {import("../focus/choices.js").Focus} Focus
 * @typedef {object} View
 * @property {Focus} focus
 * @property {string} sort
 * @property {boolean} down from the end of the order: Z to A, or the newest first
 * @property {number} seed which shuffle it is
 *
 * @typedef {object} Order one way to sort
 * @property {string} id as the server calls it
 * @property {string} name
 * @property {boolean} [down] the way it goes at first
 * @property {[string, string]} [ways] what going up and going down mean. A shuffle goes neither way
 *
 * @typedef {{ name: string, view: View }} Bookmark
 */

const LETTERS = /** @type {[string, string]} */ (["A to Z", "Z to A"]);

/** @type {Record<string, Order[]>} the first of each is how Spotify gives it */
export const ORDERS = {
  albums: [
    { id: "added", name: "Recently added", down: true, ways: ["Oldest first", "Newest first"] },
    { id: "name", name: "Album", ways: LETTERS },
    { id: "by", name: "Artist", ways: LETTERS },
    { id: "released", name: "Release date", down: true, ways: ["Oldest first", "Newest first"] },
    { id: "random", name: "Random" }
  ],
  playlists: [
    { id: "added", name: "As in Spotify", down: true, ways: ["From the end", "From the top"] },
    { id: "name", name: "Name", ways: LETTERS },
    { id: "by", name: "Whose it is", ways: LETTERS },
    { id: "songs", name: "Number of songs", down: true, ways: ["Fewest first", "Most first"] },
    { id: "random", name: "Random" }
  ]
};

const VIEW_KEY = "sharecard.library.view.";

/** @returns {View} the shelf as Spotify gives it */
export const asItIs = () => ({ focus: everything(), sort: "added", down: true, seed: 0 });

/** @param {any} value @param {string} shelf @returns {View} whatever was stored, as a view */
function asView(value, shelf) {
  if (!ORDERS[shelf].some((o) => o.id === value?.sort)) return { ...asItIs(), focus: asFocus(value?.focus) };
  return { focus: asFocus(value.focus), sort: value.sort, down: !!value.down, seed: Number(value.seed) || 0 };
}

/** @param {string} shelf */
export const currentView = (shelf) => asView(stored(VIEW_KEY + shelf), shelf);

/** @param {string} shelf @param {View} view */
export const setView = (shelf, view) =>
  remember(VIEW_KEY + shelf, sameView(view, asItIs()) ? "" : JSON.stringify(view));

/** Another shuffle is the same view. @param {View} a @param {View} b */
export const sameView = (a, b) => a.sort === b.sort && (a.down === b.down || a.sort === "random") && same(a.focus, b.focus);

/** @param {string} shelf @param {View} view @returns {Order} */
export const orderOf = (shelf, view) => ORDERS[shelf].find((o) => o.id === view.sort) || ORDERS[shelf][0];

/**
 * The view after an order was tapped. The one that is on goes the other way, or is shuffled again.
 * @param {View} view @param {Order} order @returns {View}
 */
export function sorted(view, order) {
  const isOn = view.sort === order.id;
  const seed = order.ways ? view.seed : view.seed + 1 + Math.floor(Math.random() * 1e6);
  return { ...view, sort: order.id, down: isOn && order.ways ? !view.down : !!order.down, seed };
}

/** @param {View} view */
export const arrow = (view) => view.sort === "random" ? "" : view.down ? "↓" : "↑";

/** "Artist ↑ · Jazz, 1980s". @param {View} view @param {import("../focus/choices.js").Genre[]} genres */
export const viewInWords = (view, genres) =>
  [`${orderOf("albums", view).name} ${arrow(view)}`.trim(), count(view.focus) ? inWords(view.focus, genres) : ""]
    .filter(Boolean).join(" · ");

/** What to ask the server for this view with. @param {View} view */
export function viewQuery(view) {
  const order = view.sort === "added" && view.down ? ""
    : `sort=${view.sort}&way=${view.down ? "down" : "up"}` + (view.sort === "random" ? `&seed=${view.seed}` : "");
  return [order, asQuery(view.focus)].filter(Boolean).join("&");
}

/** Of the albums only: a playlist has nothing to focus on. @type {ReturnType<typeof bookmarkShelf<Bookmark>>} */
export const marks = bookmarkShelf("sharecard.library.bookmarks", (b) => ({ view: asView(b.view, "albums") }));
