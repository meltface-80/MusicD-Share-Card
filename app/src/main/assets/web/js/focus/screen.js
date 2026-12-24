// @ts-check
/* Focus: the genres and their styles to have or leave out, the years, and the bookmarks. */
import { bind, errEl, escapeHtml, stage } from "../dom.js";
import { state } from "../state.js";
import { errorText } from "../net.js";
import { claimStage, panel, selectTab } from "../stage.js";
import { choiceOf, count, dated, everything, inWords, same, stylesChosen, tapped } from "./choices.js";
import { addBookmark, bookmarks, currentFocus, removeBookmark, setFocus, toChooseFrom } from "./kept.js";

/** @typedef {import("./choices.js").Genre} Genre */

const TITLE = '<h2 class="set-title">Focus</h2>';
const SAID = { on: "wanted", not: "left out", off: "not chosen" };

/** The genres whose styles are showing. @type {Set<string>} */
const open = new Set();

/** @param {() => void} show go back to Discover with the focus as it now is */
export async function showFocus(show) {
  const mine = claimStage();
  selectTab("new");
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
  if (mine !== state.token) return;
  open.clear();
  for (const g of all) if (stylesChosen(currentFocus(), g.key)) open.add(g.key);
  draw(all, decades, show);
}

/** @param {Genre[]} all @param {number[]} decades @param {() => void} show */
function draw(all, decades, show) {
  panel(
    TITLE,
    `<div class="years">${endHtml("from", "From", decades)}${endHtml("to", "To", decades)}</div>`,
    '<p class="set-note">Tap once to have a genre, again to leave it out, once more to clear it. ' +
      "The arrow opens its styles.</p>",
    `<div class="genres">${all.map(genreHtml).join("")}</div>`,
    '<div id="focus-marks"></div>',
    '<div class="focus-foot"><form class="set-fields hidden" id="focus-save">' +
      '<input class="set-input" id="focus-name" aria-label="Name this bookmark" maxlength="40">' +
      '<button id="focus-keep">Save</button></form>' +
      '<div class="set-buttons"><button class="primary" id="focus-show">Show</button>' +
      '<button id="focus-mark">Bookmark</button><button id="focus-clear">Clear</button></div></div>'
  );
  bind("focus-show", show);
  bind("focus-clear", () => {
    setFocus(everything());
    paint(all);
  });
  bind("focus-mark", () => askName(all));
  find("focus-save").onsubmit = (e) => {
    e.preventDefault();
    const name = /** @type {HTMLInputElement} */ (find("focus-name")).value.trim();
    if (!name) return;
    addBookmark(name, currentFocus());
    paintBookmarks(all);
  };
  for (const end of ends()) {
    end.onchange = () => {
      setFocus(dated(currentFocus(), endOf(end), Number(end.value)));
      paint(all);
    };
  }
  for (const chip of chips()) {
    chip.onclick = () => {
      setFocus(tapped(currentFocus(), chip.dataset.genre || "", chip.dataset.style));
      paint(all);
    };
  }
  for (const arrow of arrows()) {
    arrow.onclick = () => {
      const key = arrow.dataset.open || "";
      if (!open.delete(key)) open.add(key);
      paint(all);
    };
  }
  paint(all);
}

/** @param {Genre} g */
function genreHtml(g) {
  const styles = g.styles.map((s) =>
    `<button class="focus-chip" data-genre="${g.key}" data-style="${escapeHtml(s)}">${escapeHtml(s)}</button>`);
  return `<div class="genre"><div class="genre-head">` +
    `<button class="focus-chip" data-genre="${g.key}">${escapeHtml(g.title)}</button>` +
    `<button class="genre-open" data-open="${g.key}" aria-label="${escapeHtml(g.title)} styles">` +
    '<span class="genre-count"></span><span class="genre-arrow" aria-hidden="true">›</span></button></div>' +
    `<div class="genre-styles" data-styles="${g.key}">${styles.join("")}</div></div>`;
}

/** One end of the years. @param {string} end @param {string} label @param {number[]} decades */
const endHtml = (end, label, decades) =>
  `<label class="years-end"><span>${label}</span><select data-end="${end}"><option value="0">Any year</option>` +
  decades.map((d) => `<option value="${d}">${d}s</option>`).join("") + "</select></label>";

/** @param {HTMLSelectElement} end */
const endOf = (end) => end.dataset.end === "to" ? "to" : "from";

const ends = () => /** @type {NodeListOf<HTMLSelectElement>} */ (stage.querySelectorAll("[data-end]"));
const chips = () => /** @type {NodeListOf<HTMLElement>} */ (stage.querySelectorAll(".focus-chip"));
const arrows = () => /** @type {NodeListOf<HTMLElement>} */ (stage.querySelectorAll(".genre-open"));

/** Show the focus as it is, without redrawing: the list would jump back to its top. @param {Genre[]} all */
function paint(all) {
  const focus = currentFocus();
  for (const end of ends()) {
    end.value = String(focus[endOf(end)]);
    end.classList.toggle("on", end.value !== "0");
  }
  for (const chip of chips()) {
    const choice = choiceOf(focus, chip.dataset.genre || "", chip.dataset.style);
    chip.classList.toggle("on", choice === "on");
    chip.classList.toggle("not", choice === "not");
    chip.setAttribute("aria-label", `${chip.textContent}, ${SAID[choice]}`);
  }
  for (const arrow of arrows()) {
    const key = arrow.dataset.open || "";
    const shown = open.has(key);
    arrow.setAttribute("aria-expanded", String(shown));
    stage.querySelector(`[data-styles="${key}"]`)?.classList.toggle("hidden", !shown);
    /** @type {HTMLElement} */ (arrow.querySelector(".genre-count")).textContent =
      String(stylesChosen(focus, key) || "");
  }
  paintBookmarks(all);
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
