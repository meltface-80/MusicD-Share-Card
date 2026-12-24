// @ts-check
/* Bookmarks: a focus and an order of the albums under one name, to come back to with one tap. */
import { bind, errEl, escapeHtml, stage } from "../dom.js";
import { state } from "../state.js";
import { errorText } from "../net.js";
import { claimStage, panel, selectScreen } from "../stage.js";
import { toChooseFrom } from "../focus/kept.js";
import { asItIs, currentView, marks, sameView, setView, viewInWords } from "./view.js";

/** @typedef {import("../focus/choices.js").Genre} Genre */

const NONE = "Choose a focus and an order for your albums, and then keep them here under a name.";

/** @param {() => void} show the albums as they now are @param {() => void} [back] where it was opened from, when not there */
export async function showBookmarks(show, back = show) {
  const mine = claimStage();
  selectScreen("library");
  try {
    const { genres } = await toChooseFrom();
    if (mine === state.token) draw(genres, show, back);
  } catch (e) {
    if (mine === state.token) errEl.textContent = errorText(e);
  }
}

/** @param {Genre[]} genres @param {() => void} show @param {() => void} back */
function draw(genres, show, back) {
  const view = currentView("albums");
  const kept = marks.all();
  const now = viewInWords(view, genres);
  const canKeep = !sameView(view, asItIs()) && !kept.some((mark) => sameView(mark.view, view));
  panel(
    '<h2 class="set-title">Bookmarks</h2>',
    ...(canKeep ? [`<p class="set-note">Bookmark this view: ${escapeHtml(now)}</p>`, FORM] : []),
    ...(kept.length ? [`<ul class="set-list">${kept.map((mark) => rowHtml(mark, genres)).join("")}</ul>`] : []),
    ...(kept.length || canKeep ? [] : [`<p class="set-note">${NONE}</p>`]),
    '<div class="set-buttons"><button id="set-back">Back</button></div>'
  );
  bind("set-back", back);
  for (const one of /** @type {NodeListOf<HTMLElement>} */ (stage.querySelectorAll("[data-mark]"))) {
    one.onclick = () => {
      const mark = kept.find((m) => m.name === one.dataset.mark);
      if (mark) setView("albums", mark.view);
      show();
    };
  }
  for (const one of /** @type {NodeListOf<HTMLElement>} */ (stage.querySelectorAll("[data-forget]"))) {
    one.onclick = () => {
      marks.remove(one.dataset.forget || "");
      draw(genres, show, back);
    };
  }
  const form = /** @type {HTMLFormElement | null} */ (stage.querySelector("#mark-save"));
  if (!form) return;
  const name = /** @type {HTMLInputElement} */ (form.querySelector("input"));
  name.value = now.slice(0, name.maxLength);
  form.onsubmit = (e) => {
    e.preventDefault();
    if (!name.value.trim()) return;
    marks.add({ name: name.value.trim(), view });
    draw(genres, show, back);
  };
}

const FORM = '<form class="set-fields" id="mark-save"><input class="set-input" aria-label="Name this bookmark" ' +
  'maxlength="40" autocomplete="off"><button class="set-keep">Save</button></form>';

/** @param {import("./view.js").Bookmark} mark @param {Genre[]} genres */
function rowHtml({ name, view }, genres) {
  const words = viewInWords(view, genres);
  return `<li><button class="mark" data-mark="${escapeHtml(name)}"><span class="set-list-name">${escapeHtml(name)}</span>` +
    `<span class="set-list-note">${words === name ? "" : escapeHtml(words)}</span></button>` +
    `<button class="set-list-del" data-forget="${escapeHtml(name)}" aria-label="Remove ${escapeHtml(name)}">×</button></li>`;
}
