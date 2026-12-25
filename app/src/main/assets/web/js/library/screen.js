// @ts-check
/* The Library: the albums saved at Spotify, and the playlists that Home opens, to choose one and play it. */
import { errEl, stage } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson } from "../net.js";
import { claimStage, clearCardRows, selectScreen, showNode } from "../stage.js";
import { element, says, tile } from "../tiles.js";
import { count } from "../focus/choices.js";
import { libraryBar } from "./bar.js";
import { showKept } from "./record.js";
import { askToSignIn } from "./sign-in.js";
import { currentView, setView, viewQuery } from "./view.js";

/**
 * @typedef {import("../state.js").Pick & { uri: string, isPlaylist: boolean }} Kept
 *
 * @typedef {object} Part what the server answers with
 * @property {Kept[]} items
 * @property {number} matches how many there are in this view, of which these are some
 * @property {number} total how many there are on the shelf
 * @property {string} note what there is to say about them
 * @property {boolean} more whether this view will change, and `have` is what to wait with for that
 * @property {number} have
 * @property {boolean} [signIn]
 */

/** How many sleeves are asked for at a time, and how far from the last one the next are. */
const MANY = 60;
const AHEAD_PX = 1500;

/** @typedef {"albums" | "playlists"} Shelf */

/** The one that is shown. @type {Shelf} */
let shelf = "albums";

/**
 * @typedef {object} Wall one shelf as it is on the screen, kept so that Back finds it as it was
 * @property {Shelf} shelf
 * @property {string} query how it is shown, in the words the server is asked with
 * @property {HTMLElement} node
 * @property {HTMLElement} head
 * @property {HTMLElement} note
 * @property {Element} grid
 * @property {Element} end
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

/** A shelf in this view, or as it was left. @param {Shelf} which @param {import("./view.js").View} [view] */
export function openShelf(which, view) {
  shelf = which;
  if (view) {
    forgetLibrary();
    setView(shelf, view);
  }
  showLibrary(false);
}

/** @param {boolean} force have Spotify asked what is new, rather than showing it as it was */
export async function showLibrary(force) {
  const mine = claimStage();
  clearCardRows();
  selectScreen("library");
  const query = viewQuery(currentView(shelf));
  const isKept = !force && wall?.shelf === shelf && wall.query === query;
  if (!isKept) wall = newWall(query);
  const here = /** @type {Wall} */ (wall);
  here.node.firstElementChild?.replaceWith(libraryBar(shelf, () => showLibrary(false), () => showLibrary(true)));
  showNode(here.node);
  stage.scrollTop = here.top;
  stage.onscroll = () => {
    if (mine !== state.token) return;
    here.top = stage.scrollTop;
    add(mine, here);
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
  const view = [`shelf=${here.shelf}`, here.query].filter(Boolean).join("&");
  const isWanted = () => mine === state.token && turn === here.turn;
  try {
    /** @type {Part} */
    const part = await getJson(`/api/spotify/library?${view}${more}`, { signal: state.requests?.signal });
    if (!isWanted()) return null;
    if (!part.signIn) return part;
    here.grid.replaceChildren();
    here.end.replaceChildren(askToSignIn());
    forgetLibrary();
  } catch (e) {
    if (!isWanted()) return null;
    errEl.textContent = errorText(e);
    if (here.tiles.size) return null;
    here.grid.replaceChildren();
    here.end.replaceChildren(says("Your library could not be read.", ""));
  }
  return null;
}

/** These from place [at] on, with the sleeves that are there already. @param {Wall} here @param {Part} part @param {number} at */
function draw(here, part, at) {
  const before = here.tiles;
  if (!at) here.tiles = new Map();
  for (const item of part.items) {
    const was = before.get(item.uri);
    const one = was && was.item.released === item.released ? was.one : tile(item, lastLine(item), () => showKept(item));
    here.tiles.set(item.uri, { one, item });
  }
  const wanted = [...here.tiles.values()].map(({ one }) => one);
  // Those in their place are left alone: a finger may be on one.
  const changed = wanted.findIndex((one, n) => one !== here.grid.children[n]);
  const same = changed < 0 ? wanted.length : changed;
  while (here.grid.children.length > same) here.grid.lastElementChild?.remove();
  here.grid.append(...wanted.slice(same));
  here.matches = part.matches;
  here.head.textContent = heading(here, part);
  here.note.textContent = part.note;
  if (wanted.length) here.end.replaceChildren();
}

/** The year of a record, or how many songs a playlist has. @param {Kept} item */
export const lastLine = (item) => item.isPlaylist ? item.released || "" : (item.released || "").slice(0, 4);

/** "Library · 1,203 albums", or how many of them are in the focus. @param {Wall} here @param {Part} part */
function heading(here, part) {
  if (here.shelf === "playlists") return `Playlists · ${inFigures(part.total)}`;
  const isFocused = count(currentView("albums").focus) > 0;
  const many = isFocused ? part.matches : part.total;
  return `Library · ${inFigures(many)}${isFocused ? " matching" : ""} album${many === 1 ? "" : "s"}`;
}

/** @param {number} many */
const inFigures = (many) => many.toLocaleString("en-GB");

/** @param {string} query @returns {Wall} */
function newWall(query) {
  const node = element('<div class="newwall"><div></div><h2 class="wall-head"></h2><p class="newwall-note" role="status"></p>' +
    `<div class="newgrid cards">${GHOST.repeat(GHOSTS)}</div><div class="newwall-end"></div></div>`);
  const [, head, note, grid, end] = /** @type {HTMLCollectionOf<HTMLElement>} */ (node.children);
  head.textContent = shelf === "albums" ? "Library" : "Playlists";
  return { shelf, query, node, head, note, grid, end, tiles: new Map(), matches: 0, turn: 0, isAdding: false, top: 0 };
}

/** Where the first ones will be. */
const GHOST = '<div class="ghost" aria-hidden="true"><i></i><i></i><i></i></div>';
const GHOSTS = 12;

/** @param {Wall} here */
function sayIfNone(here) {
  if (here.tiles.size) return;
  here.end.replaceChildren(says(
    count(currentView(here.shelf).focus) ? "None of your albums are in this focus." : "Nothing is saved here yet.", ""));
}
