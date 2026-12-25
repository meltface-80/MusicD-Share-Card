// @ts-check
/* Search: what the library has under the words, and below that whatever else Spotify has. */
import { button, stage, tabSearch } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson } from "../net.js";
import { claimStage, clearCardRows, selectScreen, showNode } from "../stage.js";
import { icon } from "../icons.js";
import { element, says } from "../tiles.js";
import { showKept } from "../library/record.js";
import { lastLine } from "../library/screen.js";
import { askToSignIn } from "../library/sign-in.js";
import { part } from "./part.js";

/** @typedef {ReturnType<typeof part>} Part */
/** @typedef {import("./part.js").Found} Found */

/** How long nothing is typed before the library is looked through, and before Spotify is asked. */
const TYPING_MS = 150;
const ASKING_MS = 450;

/** How many of the library's are shown before somebody asks for all of them. */
const SOME = 12;

/** How near the end the next ten of Spotify's are asked for, and how often in a row without a finger moving. */
const AHEAD_PX = 500;
const AT_ONCE = 3;

/**
 * @typedef {object} Search
 * @property {HTMLElement} node @property {HTMLInputElement} field @property {HTMLElement} hint
 * @property {{ albums: Part, playlists: Part, elsewhere: Part }} parts
 * @property {string} words what the parts are about @property {number} turn which words are the last
 * @property {number | null} next where Spotify's go on @property {number} reached the last place that was asked for
 * @property {{ albums: number, playlists: number }} many how many of the library's are asked for
 * @property {boolean} isAdding
 * @property {number} left how many more tens may come before somebody scrolls
 * @property {number} asking how many have not answered yet @property {number} top
 * @property {() => void} back to where it was opened from
 */

/** The one that is on, or was: a record that was opened from it leads back there. @type {Search | null} */
let last = null;

/**
 * With an empty field, and the keyboard up. From something that was found it goes back to that.
 * @param {() => void} back where the cross goes once there is nothing left to clear
 */
export function openSearch(back) {
  if (last?.node.isConnected) {
    stage.scrollTop = 0;
    last.field.focus();
    last.field.select();
    return;
  }
  if (last && tabSearch.classList.contains("on")) {
    showSearch();
    return;
  }
  last = newSearch(back);
  showSearch();
  // In the same breath as the tap, or a phone keeps its keyboard down.
  last.field.focus();
}

/** As it was left, with what has been saved since. */
export function showSearch() {
  const here = last || newSearch(() => {});
  last = here;
  const mine = claimStage();
  clearCardRows();
  selectScreen("search");
  showNode(here.node);
  stage.scrollTop = here.top;
  stage.onscroll = () => {
    if (mine !== state.token) return;
    here.top = stage.scrollTop;
    here.left = AT_ONCE;
    addMore(mine, here);
  };
  let typing = 0;
  let asking = 0;
  const look = (/** @type {number} */ typed, /** @type {number} */ settled) => {
    clearTimeout(typing);
    clearTimeout(asking);
    begin(here);
    if (!here.words) return;
    const turn = here.turn;
    const isWanted = () => mine === state.token && turn === here.turn;
    typing = window.setTimeout(() => {
      if (!isWanted()) return;
      inLibrary(here, "albums", isWanted);
      inLibrary(here, "playlists", isWanted);
    }, typed);
    asking = window.setTimeout(() => {
      if (isWanted()) onSpotify(mine, here, isWanted, 0, here.reached);
    }, settled);
  };
  here.field.oninput = () => {
    if (here.field.value.trim() === here.words) return;
    stage.scrollTop = 0;
    look(TYPING_MS, ASKING_MS);
  };
  /** @type {HTMLFormElement} */ (here.field.form).onsubmit = (e) => {
    e.preventDefault();
    // The keyboard is in the way of what it found.
    here.field.blur();
  };
  look(0, 0);
}

/** Lets go of what is being asked, and starts from the top where the words are others. @param {Search} here */
function begin(here) {
  const words = here.field.value.trim();
  if (words !== here.words) Object.assign(here, { words, reached: 0, many: { albums: SOME, playlists: SOME } });
  here.turn++;
  here.isAdding = false;
  here.left = AT_ONCE;
  here.asking = 3;
  state.requests?.abort();
  state.requests = new AbortController();
  here.hint.classList.toggle("hidden", !!here.words);
  for (const one of Object.values(here.parts)) {
    if (here.words) one.wait();
    else one.draw([]);
  }
  sayIfNone(here);
}

/**
 * One shelf of the library, and once more whenever more of it has been read.
 * @param {Search} here @param {"albums" | "playlists"} shelf @param {() => boolean} isWanted
 */
async function inLibrary(here, shelf, isWanted) {
  const mine = here.parts[shelf];
  const many = here.many[shelf];
  const isLast = () => isWanted() && many === here.many[shelf];
  let have = "";
  try {
    for (let isMore = true; isMore;) {
      const answer = await ask(`library?shelf=${shelf}&find=${encodeURIComponent(here.words)}&many=${many}${have}`);
      if (!isLast()) return;
      if (answer.signIn) {
        mine.draw([], { end: shelf === "albums" ? [askToSignIn()] : [] });
        break;
      }
      const more = button("found-more", `Show all ${answer.matches.toLocaleString("en-GB")}`);
      more.onclick = () => {
        more.remove();
        here.asking++;
        here.many[shelf] = answer.matches;
        inLibrary(here, shelf, isWanted);
      };
      mine.draw(answer.items, { note: answer.note, end: answer.matches > many ? [more] : [] });
      ({ more: isMore } = answer);
      have = `&have=${answer.have}`;
    }
  } catch (e) {
    if (!isLast()) return;
    mine.draw([], { note: errorText(e) });
  }
  answered(here);
}

/**
 * Spotify's from one place to another, ten at a time. The server remembers those that were shown before.
 * @param {number} mine @param {Search} here @param {() => boolean} isWanted @param {number} from @param {number} to
 */
async function onSpotify(mine, here, isWanted, from, to) {
  const { elsewhere } = here.parts;
  here.isAdding = true;
  here.next = null;
  if (!from && !elsewhere.size()) elsewhere.draw([], { note: "Asking Spotify…" });
  /** @type {Found[]} */
  const found = [];
  try {
    /** @type {number | null} */
    let at = from;
    while (at !== null && at <= to) {
      /** @type {{ items: Found[], next: number | null }} */
      const { items, next } = await ask(`search?find=${encodeURIComponent(here.words)}&at=${at}`);
      if (!isWanted()) return;
      found.push(...items);
      here.reached = at;
      at = next;
    }
    elsewhere.draw(found, { isMore: from > 0 });
    here.next = at;
  } catch (e) {
    if (!isWanted()) return;
    // Those before these are still what was found.
    elsewhere.draw(found, { isMore: from > 0, note: errorText(e) });
  }
  here.isAdding = false;
  if (!from) answered(here);
  addMore(mine, here);
}

/** The next ten, when the last ones are nearly in sight. @param {number} mine @param {Search} here */
function addMore(mine, here) {
  const isNear = stage.scrollHeight - stage.scrollTop - stage.clientHeight < AHEAD_PX;
  if (!isNear || here.isAdding || here.next === null || !here.left) return;
  here.left--;
  const { turn } = here;
  onSpotify(mine, here, () => mine === state.token && turn === here.turn, here.next, here.next);
}

/** @param {string} what */
const ask = (what) => getJson("/api/spotify/" + what, { signal: state.requests?.signal });

/** @param {Search} here */
function answered(here) {
  here.asking--;
  sayIfNone(here);
}

/** Once everybody has answered, and nobody has anything. @param {Search} here */
function sayIfNone(here) {
  const isNone = !!here.words && !here.asking && Object.values(here.parts).every((one) => one.node.classList.contains("hidden"));
  here.node.lastElementChild?.classList.toggle("hidden", !isNone);
}

/** @param {() => void} back @returns {Search} */
function newSearch(back) {
  const node = element('<div class="newwall"><form class="search-bar" role="search"><div class="search-field">' +
    '<input type="search" enterkeyhint="search" placeholder="Search…" aria-label="Search your library and Spotify"' +
    ' maxlength="100" autocomplete="off" autocorrect="off" spellcheck="false">' +
    '<button type="button" class="search-clear" aria-label="Clear, or close">✕</button></div></form>' +
    '<p class="search-hint">Your own albums and playlists come first, and then everything else on Spotify.</p></div>');
  const [form, hint] = /** @type {HTMLCollectionOf<HTMLElement>} */ (node.children);
  const field = /** @type {HTMLInputElement} */ (form.querySelector("input"));
  form.firstElementChild?.prepend(icon("search"));
  const opens = (/** @type {Found} */ item) =>
    showKept(item, { screen: "search", back: "Back to Search", show: () => showSearch() });
  const parts = {
    albums: part("In your library", lastLine, opens),
    playlists: part("Your playlists", lastLine, opens),
    elsewhere: part("On Spotify", (item) => [lastLine(item), item.kind, item.saved && "Saved"].filter(Boolean).join(" · "), opens)
  };
  const none = says("Nothing is called that.", "Not in your library, and not on Spotify.");
  none.classList.add("hidden");
  node.append(...Object.values(parts).map((one) => one.node), none);
  /** @type {Search} */
  const here = { node, field, hint, parts, words: "", turn: 0, next: null, reached: 0,
    many: { albums: SOME, playlists: SOME }, isAdding: false, left: AT_ONCE, asking: 0, top: 0, back };
  /** @type {HTMLElement} */ (form.querySelector(".search-clear")).onclick = () => {
    if (!field.value) {
      here.back();
      return;
    }
    field.value = "";
    field.dispatchEvent(new Event("input"));
    field.focus();
  };
  return here;
}
