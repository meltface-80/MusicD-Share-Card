// @ts-check
/* The tiles on Home: each is a way in, with a few sleeves of what is behind it. */
import { escapeHtml } from "../dom.js";
import { icon } from "../icons.js";
import { element } from "../tiles.js";

/** @typedef {"played" | "added" | "marks" | "playlists" | "discover" | "random"} Way */

/** @type {[Way, string, import("../icons.js").Icon][]} the picture is for one that has no sleeves */
const WAYS = [
  ["played", "Recently played", "again"], ["added", "Recently added", "heart"], ["marks", "Bookmarks", "ribbon"],
  ["playlists", "Playlists", "list"], ["discover", "Discover", "disc"], ["random", "Random albums", "shuffle"]
];

/** @param {Record<Way, () => void>} opens @returns {Record<Way, HTMLElement>} */
export function tiles(opens) {
  return /** @type {Record<Way, HTMLElement>} */ (Object.fromEntries(WAYS.map(([way, name, picture]) => {
    const one = element('<button class="home-tile"><span class="home-sleeves"></span>' +
      `<span class="home-words"><b>${name}</b><span></span></span></button>`);
    one.firstElementChild?.append(icon(picture));
    one.onclick = () => opens[way]();
    return [way, one];
  })));
}

/** Four sleeves in a square, or one that fills it where there are fewer. @param {HTMLElement} tile @param {string[]} sleeves @param {string} line */
export function drawTile(tile, sleeves, line) {
  const words = tile.querySelector(".home-words > span");
  if (words) words.textContent = line;
  const square = /** @type {HTMLElement} */ (tile.firstElementChild);
  const some = sleeves.length < 4 ? sleeves.slice(0, 1) : sleeves.slice(0, 4);
  const html = some.map((art) => `<img src="${escapeHtml(art)}" alt="">`).join("");
  // Left as it is while it says the same, or every sleeve would blink with each answer.
  if (!html || square.dataset.html === html) return;
  square.dataset.html = html;
  square.innerHTML = html;
  square.classList.toggle("four", some.length === 4);
}
