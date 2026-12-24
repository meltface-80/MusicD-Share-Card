// @ts-check
/* The Library tab: the albums and playlists saved at Spotify, to choose one and play it. */
import { button, errEl, stage } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson } from "../net.js";
import { claimStage, clearCardRows, selectScreen, showNode, spinnerHtml } from "../stage.js";
import { recall, remember } from "../storage.js";
import { element, says, tile } from "../tiles.js";
import { count } from "../focus/choices.js";
import { signInAgain } from "../settings/spotify.js";
import { libraryBar } from "./bar.js";
import { showKept } from "./record.js";
import { currentView, viewQuery } from "./view.js";

/**
 * @typedef {import("../state.js").Pick & { uri: string, isPlaylist: boolean }} Kept
 *
 * @typedef {object} Part what the server answers with
 * @property {Kept[]} items
 * @property {number} matches how many there are in this view, of which these are some
 * @property {string} note what there is to say about them
 * @property {boolean} more whether this view will change, and `have` is what to wait with for that
 * @property {number} have
 * @property {boolean} [signIn]
 */

const SHELF_KEY = "sharecard.shelf";

/** How many sleeves are asked for at a time, and how far from the last one the next are. */
const MANY = 60;
const AHEAD_PX = 1500;
const TYPING_MS = 150;

/**
 * @typedef {object} Wall one shelf as it is on the screen, kept so that Back finds it as it was
 * @property {string} shelf
 * @property {string} query how it is shown, in the words the server is asked with
 * @property {HTMLElement} node
 * @property {HTMLElement} note
 * @property {Element} grid
 * @property {Element} end
 * @property {HTMLInputElement} search
 * @property {Map<string, { one: HTMLElement, item: Kept }>} tiles by address, in the order they are shown
 * @property {number} matches how many there are in all
 * @property {number} turn which question is the last one, so that an answer to another is let go
 * @property {boolean} isAdding
 * @property {number} top how far down it was
 */

/** @type {Wall | null} */
let wall = null;

/** What was saved or taken out is on it, or not on it, the next time. */
export function forgetLibrary() {
  wall = null;
}

/** @param {boolean} force have Spotify asked what is new, rather than showing it as it was */
export async function showLibrary(force) {
  const mine = claimStage();
  clearCardRows();
  selectScreen("library");
  const shelf = recall(SHELF_KEY) === "playlists" ? "playlists" : "albums";
  const query = viewQuery(currentView(shelf));
  const typed = wall?.shelf === shelf ? wall.search.value : "";
  const isKept = !force && wall?.shelf === shelf && wall.query === query;
  if (!isKept) wall = newWall(shelf, query, typed);
  const here = /** @type {Wall} */ (wall);
  here.node.firstElementChild?.replaceWith(libraryBar(shelf, here.search, (id) => {
    remember(SHELF_KEY, id);
    showLibrary(false);
  }, () => showLibrary(true)));
  showNode(here.node);
  stage.scrollTop = here.top;
  stage.onscroll = () => {
    if (mine !== state.token) return;
    here.top = stage.scrollTop;
    add(mine, here);
  };
  let typing = 0;
  here.search.oninput = () => {
    clearTimeout(typing);
    // An empty field is not half a word, so nothing more is to be waited for.
    typing = window.setTimeout(() => {
      if (mine !== state.token) return;
      stage.scrollTop = 0;
      follow(mine, here, "", MANY);
    }, here.search.value ? TYPING_MS : 0);
  };
  await follow(mine, here, force ? "&refresh=1" : "", Math.max(MANY, here.tiles.size));
}

/**
 * What is in the view now, and then whatever changes in it, for as long as the server is still
 * reading or looking things up. @param {number} mine @param {Wall} here @param {string} asked @param {number} many
 */
async function follow(mine, here, asked, many) {
  const turn = ++here.turn;
  // What was waited for until now would keep one of the browser's few connections.
  state.requests?.abort();
  state.requests = new AbortController();
  for (let isMore = true; isMore;) {
    const part = await fetchPart(mine, here, turn, `${asked}&many=${many}`);
    if (!part) return;
    if (asked.startsWith("&have") && here.tiles.size > many) {
      // More were scrolled to while it was waited for, and are not to be taken away again.
      asked = "";
    } else {
      draw(here, part, 0);
      // Somebody at the end of what there was does not have to scroll for the rest.
      add(mine, here);
      isMore = part.more;
      asked = `&have=${part.have}`;
    }
    many = Math.max(MANY, here.tiles.size);
  }
  sayIfNone(here);
}

/** The next ones, when the last ones are nearly in sight. @param {number} mine @param {Wall} here */
async function add(mine, here) {
  const isNear = stage.scrollHeight - stage.scrollTop - stage.clientHeight < AHEAD_PX;
  if (!isNear || here.isAdding || here.tiles.size >= here.matches) return;
  here.isAdding = true;
  const at = here.tiles.size;
  const part = await fetchPart(mine, here, here.turn, `&at=${at}&many=${MANY}`);
  here.isAdding = false;
  if (part && here.tiles.size === at) draw(here, part, at);
}

/** @param {number} mine @param {Wall} here @param {number} turn @param {string} more @returns {Promise<Part | null>} */
async function fetchPart(mine, here, turn, more) {
  const typed = here.search.value.trim();
  const view = [`shelf=${here.shelf}`, here.query, typed && `find=${encodeURIComponent(typed)}`].filter(Boolean).join("&");
  const isWanted = () => mine === state.token && turn === here.turn;
  try {
    /** @type {Part} */
    const part = await getJson(`/api/spotify/library?${view}${more}`, { signal: state.requests?.signal });
    if (!isWanted()) return null;
    if (!part.signIn) return part;
    askToSignIn(here);
  } catch (e) {
    if (!isWanted()) return null;
    errEl.textContent = errorText(e);
    if (!here.tiles.size) here.end.replaceChildren(says("Your library could not be read.", ""));
  }
  return null;
}

/** These from place [at] on, with the sleeves that are there already. @param {Wall} here @param {Part} part @param {number} at */
function draw(here, part, at) {
  const before = here.tiles;
  if (!at) here.tiles = new Map();
  const isDated = here.query.includes("sort=released");
  for (const item of part.items) {
    const was = before.get(item.uri);
    const line = item.isPlaylist ? item.released || "" : isDated ? (item.released || "").slice(0, 4) : "";
    const one = was && was.item.released === item.released ? was.one : tile(item, line, () => showKept(item));
    here.tiles.set(item.uri, { one, item });
  }
  const wanted = [...here.tiles.values()].map(({ one }) => one);
  // Those in their place are left alone: a finger may be on one.
  const changed = wanted.findIndex((one, n) => one !== here.grid.children[n]);
  const same = changed < 0 ? wanted.length : changed;
  while (here.grid.children.length > same) here.grid.lastElementChild?.remove();
  here.grid.append(...wanted.slice(same));
  here.matches = part.matches;
  here.note.textContent = part.note;
  if (wanted.length) here.end.replaceChildren();
}

/** @param {string} shelf @param {string} query @param {string} typed @returns {Wall} */
function newWall(shelf, query, typed) {
  const node = element('<div class="newwall"><div></div><p class="newwall-note" role="status"></p>' +
    '<div class="newgrid"></div><div class="newwall-end"></div></div>');
  const [, note, grid, end] = /** @type {HTMLCollectionOf<HTMLElement>} */ (node.children);
  end.innerHTML = spinnerHtml("Reading your library…");
  const search = document.createElement("input");
  search.className = "library-search";
  search.type = "search";
  search.placeholder = "Search";
  search.setAttribute("aria-label", "Search your library");
  search.autocomplete = "off";
  search.value = typed;
  // The keyboard is in the way of what it found.
  search.onkeydown = (e) => { if (e.key === "Enter") search.blur(); };
  return { shelf, query, node, note, grid, end, search, tiles: new Map(), matches: 0, turn: 0,
    isAdding: false, top: 0 };
}

/** @param {Wall} here */
function sayIfNone(here) {
  const why = here.search.value.trim() ? "Nothing in your library is called that."
    : count(currentView(here.shelf).focus) ? "None of your albums are in this focus." : "Nothing is saved here yet.";
  here.end.replaceChildren(...(here.tiles.size ? [] : [says(why, "")]));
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
