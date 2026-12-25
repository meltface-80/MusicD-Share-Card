// @ts-check
/* What was played last at Spotify, on whichever player: its tile on Home, and all of it on a wall. */
import { errEl } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson } from "../net.js";
import { claimStage, clearCardRows, selectScreen, showNode, spinnerHtml } from "../stage.js";
import { iconButton } from "../icons.js";
import { element, says, tile } from "../tiles.js";
import { showKept } from "../library/record.js";
import { lastLine } from "../library/screen.js";
import { signInAgain } from "../settings/spotify.js";
import { drawTile } from "./tiles.js";

/** @typedef {import("../library/screen.js").Kept} Kept */

/** As it was the last time. @type {Kept[]} */
let items = [];

/** Whether Spotify has to ask for this first. It did not when somebody signed in before there was a Home. */
let isMissing = false;

/** @returns {Promise<boolean>} whether there is an answer */
async function read() {
  const answer = await getJson("/api/spotify/played");
  isMissing = !!answer.signIn;
  items = answer.items || [];
  return !isMissing;
}

const arts = () => items.map((item) => item.art || "").filter(Boolean);

/** Draws the tile, now and when Spotify has answered. @param {number} mine @param {HTMLElement} on */
export async function played(mine, on) {
  const draw = () => drawTile(on, arts(), isMissing ? "Tap to sign in once more" : "On Spotify, any player");
  draw();
  try {
    await read();
  } catch {
    // It is one tile of six, and says why when it is opened.
  }
  if (mine === state.token) draw();
}

/** @param {import("../record.js").From} home */
export async function showPlayed(home) {
  if (isMissing) {
    signInAgain();
    return;
  }
  const mine = claimStage();
  clearCardRows();
  selectScreen("home");
  const node = element('<div class="newwall"><div class="wall-bar"></div><h2 class="wall-head">Recently played</h2>' +
    '<div class="newgrid cards"></div><div class="newwall-end"></div></div>');
  const [bar, , grid, end] = node.children;
  const back = iconButton("back", "Back to Home");
  back.className = "icon-btn";
  back.onclick = () => home.show();
  bar.append(back);
  const from = { ...home, back: "Back", show: () => showPlayed(home) };
  const draw = () => {
    grid.replaceChildren(...items.map((item) => tile(item, lastLine(item), () => showKept(item, from))));
  };
  draw();
  if (!items.length) end.innerHTML = spinnerHtml("Asking Spotify…");
  showNode(node);
  // Home has just asked, unless that went wrong.
  if (items.length) return;
  try {
    await read();
    if (mine !== state.token) return;
    draw();
    end.replaceChildren(...(items.length ? [] : [says("Nothing was played lately.", "Spotify tells of the last fifty songs.")]));
  } catch (e) {
    if (mine !== state.token) return;
    errEl.textContent = errorText(e);
    end.replaceChildren(says("Spotify could not be asked.", ""));
  }
}
