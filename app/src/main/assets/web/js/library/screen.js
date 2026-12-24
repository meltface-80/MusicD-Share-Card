// @ts-check
/* The Library tab: the albums and playlists saved at Spotify, to choose one and play it. */
import { button, errEl, stage } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson } from "../net.js";
import { claimStage, clearCardRows, selectTab, showNode, spinnerHtml } from "../stage.js";
import { recall, remember } from "../storage.js";
import { element, says, tile } from "../tiles.js";
import { signInAgain } from "../settings/spotify.js";
import { showKept } from "./record.js";
import { matches } from "./search.js";

/**
 * @typedef {import("../state.js").Pick & { uri: string, isPlaylist: boolean }} Kept
 * @typedef {{ items: Kept[], total: number, next: number | null, signIn?: boolean }} Part
 */

const SHELVES = [["albums", "Albums"], ["playlists", "Playlists"]];
const SHELF_KEY = "sharecard.shelf";

/**
 * @typedef {object} Wall one shelf as it is on the screen, kept so that Back finds it as it was
 * @property {string} shelf
 * @property {HTMLElement} node
 * @property {Element} grid
 * @property {Element} end
 * @property {HTMLInputElement} search
 * @property {Map<Element, Kept>} tiles
 * @property {number | null} next where the rest of the shelf starts, or null when all of it is here
 * @property {number} top how far down it was
 */

/** @type {Wall | null} */
let wall = null;

/** What was saved or taken out is on it, or not on it, the next time. */
export function forgetLibrary() {
  wall = null;
}

/** @param {boolean} force read the library again rather than showing it as it was */
export async function showLibrary(force) {
  const mine = claimStage();
  clearCardRows();
  selectTab("library");
  const shelf = recall(SHELF_KEY) || "albums";
  const isKept = !force && wall?.shelf === shelf;
  if (!isKept) wall = newWall(shelf);
  const here = /** @type {Wall} */ (wall);
  showNode(here.node);
  stage.scrollTop = here.top;
  stage.onscroll = () => { if (mine === state.token) here.top = stage.scrollTop; };
  await fill(mine, here, force);
}

/** The rest of the shelf, part by part, each drawn as it comes. @param {number} mine @param {Wall} here @param {boolean} force */
async function fill(mine, here, force) {
  for (let again = force; here.next !== null; again = false) {
    /** @type {Part} */
    let part;
    try {
      part = await getJson(`/api/spotify/library?shelf=${here.shelf}&from=${here.next}${again ? "&refresh=1" : ""}`);
    } catch (e) {
      if (mine !== state.token) return;
      errEl.textContent = errorText(e);
      here.end.replaceChildren(...(here.tiles.size ? [] : [says("Your library could not be read.", "")]));
      return;
    }
    if (mine !== state.token) return;
    if (part.signIn) return askToSignIn(here);
    add(here, part.items);
    here.next = part.next;
  }
  sayHowMany(here);
}

/** @param {Wall} here @param {Kept[]} items */
function add(here, items) {
  const tiles = items.map((item) => {
    const one = tile(item, item.isPlaylist ? item.released || "" : "", () => showKept(item));
    here.tiles.set(one, item);
    return one;
  });
  here.grid.append(...tiles);
  find(here);
}

/** @param {string} shelf @returns {Wall} */
function newWall(shelf) {
  const node = element('<div class="newwall"><div class="newgrid"></div><div class="newwall-end"></div></div>');
  const [grid, end] = node.children;
  end.innerHTML = spinnerHtml("Reading your library…");
  const search = document.createElement("input");
  search.className = "library-search";
  search.type = "search";
  search.placeholder = "Search";
  search.setAttribute("aria-label", "Search your library");
  search.autocomplete = "off";
  /** @type {Wall} */
  const made = { shelf, node, grid, end, search, tiles: new Map(), next: 0, top: 0 };
  search.oninput = () => find(made);
  node.prepend(bar(shelf, search));
  return made;
}

/** @param {string} shelf @param {HTMLInputElement} search */
function bar(shelf, search) {
  const row = document.createElement("div");
  row.className = "focusbar library-bar";
  for (const [id, name] of SHELVES) {
    const pill = button("focus-pill" + (id === shelf ? " on" : ""), name);
    pill.setAttribute("aria-pressed", String(id === shelf));
    pill.onclick = () => {
      remember(SHELF_KEY, id);
      showLibrary(false);
    };
    row.append(pill);
  }
  row.append(search);
  return row;
}

/** Leaves only what was searched for. @param {Wall} here */
function find(here) {
  const wanted = matches(here.search.value);
  for (const [one, item] of here.tiles) one.classList.toggle("hidden", !wanted(item));
  if (here.next === null) sayHowMany(here);
}

/** @param {Wall} here */
function sayHowMany(here) {
  const isNone = !here.grid.querySelector(":scope > :not(.hidden)");
  const why = here.tiles.size ? "Nothing in your library is called that." : "Nothing is saved here yet.";
  here.end.replaceChildren(...(isNone ? [says(why, "")] : []));
}

/** Signed in before there was a library here, so Spotify has to ask once more. @param {Wall} here */
function askToSignIn(here) {
  const ask = button("primary", "Sign in to Spotify");
  ask.onclick = () => signInAgain();
  const why = says("Spotify has to ask you once more.",
    "It needs your permission to show this app what you have saved, and to save albums. It takes one tap.");
  why.append(ask);
  here.end.replaceChildren(why);
  forgetLibrary();
}
