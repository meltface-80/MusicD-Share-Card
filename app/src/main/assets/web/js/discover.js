// @ts-check
/* The Discover tab: records as sleeves, new and old, like what is played here and of the genres chosen. */
import { errEl, escapeHtml } from "./dom.js";
import { state } from "./state.js";
import { errorText, getJson } from "./net.js";
import { claimStage, clearCardRows, selectTab, showNode, spinnerHtml } from "./stage.js";
import { focusBar } from "./focus/bar.js";
import { asQuery, count } from "./focus/choices.js";
import { currentFocus } from "./focus/kept.js";
import { showNewRecord } from "./discover-record.js";

/** @param {boolean} force look again rather than showing the last hour's answer */
export async function showNewMusic(force) {
  const mine = claimStage();
  clearCardRows();
  selectTab("new");
  draw(element(spinnerHtml("Looking for music…")));
  const focus = currentFocus();
  const query = [asQuery(focus), force ? "refresh=1" : ""].filter(Boolean).join("&");
  /** @type {{ picks: import("./state.js").Pick[], notice?: string }} */
  let answer;
  try {
    answer = await getJson("/api/new" + (query && "?" + query));
  } catch (e) {
    if (mine !== state.token) return;
    draw(says("Could not look for music.", ""));
    errEl.textContent = errorText(e);
    return;
  }
  if (mine !== state.token) return;
  if (answer.picks.length) {
    const grid = document.createElement("div");
    grid.className = "newgrid";
    grid.append(...answer.picks.map(newTile));
    draw(grid, answer.notice);
  } else if (answer.notice) {
    draw(says("Could not look for music.", answer.notice));
  } else if (count(focus)) {
    draw(says("Nothing found for this focus.", "Widen it with another genre, style or decade, or press refresh."));
  } else {
    draw(says("Nothing here yet.", "This fills up as you play things — it is based on what this app " +
      "has made a card for. It also needs a route to the internet."));
  }
}

/**
 * The bar stays while the rest changes, so a choice can be changed before it is answered.
 * @param {Element} below @param {string} [notice]
 */
function draw(below, notice) {
  const wall = document.createElement("div");
  wall.className = "newwall";
  wall.append(focusBar(() => showNewMusic(false)));
  if (notice) wall.append(element(`<p class="newwall-note">${escapeHtml(notice)}</p>`));
  wall.append(below);
  showNode(wall);
  wall.querySelector(".bookmark.on")?.scrollIntoView({ block: "nearest", inline: "center" });
}

/** @param {string} html */
function element(html) {
  const holder = document.createElement("div");
  holder.innerHTML = html;
  return /** @type {Element} */ (holder.firstElementChild);
}

/** @param {string} what @param {string} why neither from anybody but this app */
const says = (what, why) =>
  element(`<div class="placeholder"><div>${what}</div>${why && `<div class="set-row-note">${why}</div>`}</div>`);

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
