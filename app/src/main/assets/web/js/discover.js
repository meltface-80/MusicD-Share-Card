// @ts-check
/* The Discover tab: new records as sleeves, the ones by acts this house plays first. */
import { errEl, escapeHtml, hintEl } from "./dom.js";
import { state } from "./state.js";
import { errorText, getJson } from "./net.js";
import { claimStage, clearCardRows, message, selectTab, showNode, spinner } from "./stage.js";
import { showNewRecord } from "./discover-record.js";

/** @param {boolean} force look again rather than showing the last hour's answer */
export async function showNewMusic(force) {
  const mine = claimStage();
  clearCardRows();
  selectTab("new");
  spinner("Looking for new music…");
  /** @type {import("./state.js").Pick[]} */
  let picks;
  try {
    picks = (await getJson("/api/new" + (force ? "?refresh=1" : ""))).picks || [];
  } catch (e) {
    if (mine !== state.token) return;
    message("Could not look for new music.");
    errEl.textContent = errorText(e);
    return;
  }
  if (mine !== state.token) return;
  if (!picks.length) {
    message("Nothing new yet.");
    hintEl.textContent = "This fills up as you play things — it is based on what this app " +
      "has made a card for. It also needs a route to the internet.";
    return;
  }
  const grid = document.createElement("div");
  grid.className = "newgrid";
  grid.append(...picks.map(newTile));
  showNode(grid);
  hintEl.textContent = "Tap a sleeve to read about it or find it.";
}

/** @param {import("./state.js").Pick} pick */
function newTile(pick) {
  const tile = document.createElement("button");
  tile.className = "newtile";
  tile.innerHTML = (pick.art
    ? `<img class="newtile-art" src="${escapeHtml(pick.art)}" alt="" loading="lazy">`
    : '<div class="newtile-art blank">♪</div>') +
    `<span class="newtile-name">${escapeHtml(pick.album)}</span>` +
    `<span class="newtile-act">${escapeHtml(pick.artist)}</span>` +
    `<span class="newtile-why${pick.heard ? " heard" : ""}">${escapeHtml(pick.why || "")}</span>`;
  tile.onclick = () => showNewRecord(pick);
  return tile;
}
