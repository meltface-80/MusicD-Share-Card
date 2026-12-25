// @ts-check
/* Focus: the genres and their styles to have or leave out, the years, and the bookmarks. */
import { bind, errEl, escapeHtml, stage } from "../dom.js";
import { state } from "../state.js";
import { errorText } from "../net.js";
import { claimStage, panel, selectScreen } from "../stage.js";
import { count, everything, inWords, same } from "./choices.js";
import { bindForm, formHtml } from "./form.js";
import { addBookmark, bookmarks, currentFocus, removeBookmark, setFocus, toChooseFrom } from "./kept.js";

/** @typedef {import("./choices.js").Genre} Genre */

const TITLE = '<h2 class="set-title">Focus</h2>';
/** @param {() => void} show go back to Discover with the focus as it now is */
export async function showFocus(show) {
  const mine = claimStage();
  selectScreen("new");
  /** @type {Genre[]} */
  let all;
  /** @type {number[]} */
  let decades;
  try {
    ({ genres: all, decades } = await toChooseFrom());
  } catch (e) {
    if (mine === state.token) errEl.textContent = errorText(e);
    return;
  }
  if (mine === state.token) draw(all, decades, show);
}

/** @param {Genre[]} all @param {number[]} decades @param {() => void} show */
function draw(all, decades, show) {
  panel(
    TITLE,
    formHtml(all, decades),
    '<div id="focus-marks"></div>',
    '<div class="focus-foot"><form class="set-fields hidden" id="focus-save">' +
      '<input class="set-input" id="focus-name" aria-label="Name this bookmark" maxlength="40">' +
      '<button class="set-keep" id="focus-keep">Save</button></form>' +
      '<div class="set-buttons"><button class="primary" id="focus-show">Show</button>' +
      '<button id="focus-mark">Bookmark</button><button id="focus-clear">Clear</button></div></div>'
  );
  bind("focus-show", show);
  bind("focus-clear", () => {
    setFocus(everything());
    form.paint();
  });
  bind("focus-mark", () => askName(all));
  find("focus-save").onsubmit = (e) => {
    e.preventDefault();
    const name = /** @type {HTMLInputElement} */ (find("focus-name")).value.trim();
    if (!name) return;
    addBookmark(name, currentFocus());
    paintBookmarks(all);
  };
  const form = bindForm(stage, all, { current: currentFocus, set: setFocus, painted: () => paintBookmarks(all) });
}

/** The bookmarks there are, and whether this focus can be another. @param {Genre[]} all */
function paintBookmarks(all) {
  const focus = currentFocus();
  const kept = bookmarks();
  const rows = kept.map((b) => ({ name: b.name, words: inWords(b.focus, all) })).map((b) =>
    `<li><span class="set-list-name">${escapeHtml(b.name)}</span>` +
    `<span class="set-list-note">${b.words === b.name ? "" : escapeHtml(b.words)}</span>` +
    `<button class="set-list-del" data-mark="${escapeHtml(b.name)}" aria-label="Remove ${escapeHtml(b.name)}">×</button></li>`);
  find("focus-marks").innerHTML =
    rows.length ? `<h3 class="set-group">Bookmarks</h3><ul class="set-list">${rows.join("")}</ul>` : "";
  for (const b of /** @type {NodeListOf<HTMLElement>} */ (stage.querySelectorAll("[data-mark]"))) {
    b.onclick = () => {
      removeBookmark(b.dataset.mark || "");
      paintBookmarks(all);
    };
  }
  const already = count(focus) > 0 && kept.some((b) => same(b.focus, focus));
  const mark = /** @type {HTMLButtonElement} */ (find("focus-mark"));
  mark.disabled = already || !count(focus);
  mark.textContent = already ? "Bookmarked" : "Bookmark";
  find("focus-save").classList.add("hidden");
}

/** Ask what to call the bookmark, with a name already there. @param {Genre[]} all */
function askName(all) {
  const name = /** @type {HTMLInputElement} */ (find("focus-name"));
  find("focus-save").classList.remove("hidden");
  name.value = inWords(currentFocus(), all).slice(0, name.maxLength);
  name.focus();
  name.select();
}

/** @param {string} id @returns {HTMLElement} a part of this screen, which is always there */
const find = (id) => /** @type {HTMLElement} */ (stage.querySelector("#" + id));
