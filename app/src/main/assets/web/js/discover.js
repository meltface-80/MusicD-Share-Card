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

/** @typedef {{ picks: import("./state.js").Pick[], more: boolean, notice?: string }} Answer */

/**
 * Asks again only for the rest of what was asked for: the server answers when it has more
 * records than are here, and says when that was the last of them.
 * @param {boolean} force look again rather than showing the last hour's answer
 */
export async function showNewMusic(force) {
  const mine = claimStage();
  clearCardRows();
  selectTab("new");
  const wall = drawWall();
  const focus = asQuery(currentFocus());
  /** @type {Answer} */
  let answer = { picks: [], more: true };
  for (let refresh = force; answer.more; refresh = false) {
    const have = answer.picks.length;
    const query = [focus, refresh ? "refresh=1" : "", "have=" + have].filter(Boolean).join("&");
    let next;
    try {
      next = await getJson("/api/new?" + query);
    } catch (e) {
      if (mine !== state.token) return;
      errEl.textContent = errorText(e);
      wall.end.replaceChildren(...(have ? [] : [says("Could not look for music.", "")]));
      return;
    }
    if (mine !== state.token) return;
    drawTiles(wall.grid, answer.picks, next.picks);
    answer = next;
  }
  wall.end.replaceChildren(...lastWords(answer));
}

/**
 * The bar, the sleeves and what is under them. The bar is there from the first, so a choice can
 * be changed before it is answered.
 */
function drawWall() {
  const wall = element('<div class="newwall"><div class="newgrid"></div><div class="newwall-end"></div></div>');
  const [grid, end] = wall.children;
  wall.prepend(focusBar(() => showNewMusic(false)));
  end.innerHTML = spinnerHtml("Looking for music…");
  showNode(wall);
  wall.querySelector(".bookmark.on")?.scrollIntoView({ block: "nearest", inline: "center" });
  return { grid, end };
}

/**
 * Leaves the sleeves that are there where they are.
 * @param {Element} grid
 * @param {import("./state.js").Pick[]} before
 * @param {import("./state.js").Pick[]} now
 */
function drawTiles(grid, before, now) {
  const kept = now.findIndex((pick, at) => JSON.stringify(pick) !== JSON.stringify(before[at]));
  if (kept < 0 && before.length === now.length) return;
  const from = kept < 0 ? now.length : kept;
  while (grid.children.length > from) grid.lastElementChild?.remove();
  grid.append(...now.slice(from).map(newTile));
}

/** What is said under the sleeves when there are no more to come. @param {Answer} answer */
function lastWords(answer) {
  if (answer.picks.length) {
    return answer.notice ? [element(`<p class="newwall-note">${escapeHtml(answer.notice)}</p>`)] : [];
  }
  if (answer.notice) return [says("Could not look for music.", answer.notice)];
  if (count(currentFocus())) {
    return [says("Nothing found for this focus.", "Widen it with another genre, style or decade, or press refresh.")];
  }
  return [says("Nothing here yet.", "This fills up as you play things — it is based on what this app " +
    "has made a card for. It also needs a route to the internet.")];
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
