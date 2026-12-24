// @ts-check
/* Home: an album by chance, and the ways into the library, what was played last and Discover. */
import { button, errEl, relabel } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson } from "../net.js";
import { claimStage, clearCardRows, selectScreen, showNode } from "../stage.js";
import { element } from "../tiles.js";
import { showNewMusic, sleevesSeen } from "../discover.js";
import { count } from "../focus/choices.js";
import { currentFocus } from "../focus/kept.js";
import { showBookmarks } from "../library/bookmarks.js";
import { showKept } from "../library/record.js";
import { openShelf } from "../library/screen.js";
import { askToSignIn } from "../library/sign-in.js";
import { asItIs, marks, viewQuery } from "../library/view.js";
import { arrived } from "../now/press.js";
import { playNow } from "../now/play-now.js";
import { played, showPlayed } from "./played.js";
import { drawTile, tiles } from "./tiles.js";

/** @typedef {import("../library/screen.js").Kept} Kept */

/**
 * @typedef {object} Answer
 * @property {number} albums how many are saved @property {number} playlists
 * @property {Kept | null} random
 * @property {{ added: string[], playlists: string[], random: string[], marked?: string[] }} sleeves
 * @property {string} note @property {boolean} more @property {number} have
 * @property {boolean} [signIn]
 */

/** As it was the last time, so that it does not come up empty. @type {Answer | null} */
let last = null;

/** Which album it is by chance, and the one that was drawn for that. */
let pick = 0;
/** @type {Kept | null} */
let chosen = null;

/** The way back to it as it was. @type {import("../record.js").From} */
const HOME = { screen: "home", back: "Back to Home", show: () => showHome(false) };

/** @param {boolean} isAnew choose another album, rather than coming back to the one that was there */
export async function showHome(isAnew) {
  const mine = claimStage();
  clearCardRows();
  selectScreen("home");
  if (isAnew || !pick) {
    pick = 1 + Math.floor(Math.random() * 1e6);
    chosen = null;
  }
  const now = new Date();
  const node = element('<div class="home"><p class="home-day"></p><h1 class="home-hello"></h1><div class="home-pick"></div>' +
    '<div class="home-tiles"></div><p class="newwall-note" role="status"></p></div>');
  const [day, hello, choice, grid, note] = /** @type {HTMLCollectionOf<HTMLElement>} */ (node.children);
  day.textContent = now.toLocaleDateString("en-GB", { weekday: "long", day: "numeric", month: "long" });
  hello.textContent = greeting(now.getHours());
  const ways = tiles({
    played: () => showPlayed(HOME),
    added: () => openShelf("albums", asItIs()),
    marks: () => showBookmarks(() => openShelf("albums"), HOME.show),
    playlists: () => openShelf("playlists"),
    discover: () => showNewMusic(false),
    random: () => openShelf("albums", { ...asItIs(), sort: "random", seed: pick })
  });
  grid.append(...Object.values(ways));
  drawTile(ways.discover, sleevesSeen(), count(currentFocus()) ? "New in your genres" : "Records like yours");
  const draw = (/** @type {Answer} */ home) => {
    note.textContent = home.note;
    drawTile(ways.added, home.sleeves.added, counted(home.albums, "album"));
    drawTile(ways.playlists, home.sleeves.playlists, counted(home.playlists, "playlist"));
    drawTile(ways.random, home.sleeves.random, "Out of your library");
    drawTile(ways.marks, home.sleeves.marked || [], marks.all().map((mark) => mark.name).join(", ") || "None yet");
    if (!chosen) chosen = home.random;
    // Its place is kept until it is known that there is none, or all below it would jump.
    if (chosen && !choice.firstChild) choice.append(chance(chosen));
    choice.classList.toggle("hidden", !chosen && !home.more);
  };
  if (last) draw({ ...last, random: null, more: true });
  showNode(node);
  played(mine, ways.played);
  await follow(mine, (home) => {
    if (home.signIn) {
      node.replaceChildren(day, hello, askToSignIn());
      return;
    }
    last = home;
    draw(home);
  });
}

/** What there is now, and then what changes in it while the library is still being read. @param {number} mine @param {(home: Answer) => void} draw */
async function follow(mine, draw) {
  // Let go when another screen opens, and with that the questions end.
  state.requests = new AbortController();
  const [mark] = marks.all();
  const asked = [`pick=${pick}`, mark && "mark=1", mark && viewQuery(mark.view)].filter(Boolean).join("&");
  let have = "";
  try {
    for (let isMore = true; isMore;) {
      /** @type {Answer} */
      const home = await getJson(`/api/spotify/home?${asked}${have}`, { signal: state.requests?.signal });
      draw(home);
      isMore = home.more;
      have = "&have=" + home.have;
    }
  } catch (e) {
    if (mine === state.token) errEl.textContent = errorText(e);
  }
}

/** @param {number} hour */
const greeting = (hour) => hour >= 5 && hour < 12 ? "Good morning" : hour >= 12 && hour < 18 ? "Good afternoon" : "Good evening";

/** "17,631 albums". @param {number} many @param {string} what */
const counted = (many, what) => many ? `${many.toLocaleString("en-GB")} ${what}${many === 1 ? "" : "s"}` : "";

/** The album by chance: a tap opens it, and its button plays it. @param {Kept} album */
function chance(album) {
  const one = element('<div class="home-chance"><button class="home-sleeve"></button><div class="home-about"><p class="home-part">Random album</p>' +
    "<b></b><p></p></div></div>");
  const [open, about] = /** @type {HTMLCollectionOf<HTMLElement>} */ (one.children);
  open.setAttribute("aria-label", `${album.album}, ${album.artist}. Open it`);
  open.onclick = () => showKept(album, HOME);
  if (album.art) {
    const img = document.createElement("img");
    img.src = album.art;
    img.alt = "";
    open.append(img);
  } else {
    open.textContent = "♪";
  }
  about.children[1].textContent = album.album;
  about.children[2].textContent = [album.artist, (album.released || "").slice(0, 4)].filter(Boolean).join(" · ");
  const play = button("home-play", "Play now");
  play.onclick = () => playNow({ album: album.album, artist: album.artist, uri: album.uri }, (is, said) => {
    /** @type {HTMLButtonElement} */ (play).disabled = is === "starting";
    relabel(play, is === "playing" ? "Playing" : said);
  }, arrived);
  about.append(play);
  return one;
}
