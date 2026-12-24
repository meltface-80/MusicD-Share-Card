// @ts-check
/* The one panel every screen is drawn in, and taking it over from the last one. */
import {
  actions, errEl, hintEl, linksEl, nowEl, playerEl, refresh, simEl, stage, tabCard, tabLibrary, tabNew, whereEl, wrap
} from "./dom.js";
import { state } from "./state.js";

/** @param {string} html */
export function show(html) {
  stage.innerHTML = html;
  restage();
}

/** @param {Node} node */
export function showNode(node) {
  stage.replaceChildren(node);
  restage();
}

/**
 * The stage's classes, all decided from what is in it, so no screen can leave
 * its own behind for the next.
 */
function restage() {
  const holds = (/** @type {string} */ selector) => !!stage.querySelector(selector);
  const wall = holds(".newwall");
  stage.classList.toggle("scrolls", holds(".diag"));
  stage.classList.toggle("choosing", holds(".rooms"));
  stage.classList.toggle("listing", holds(".wh"));
  stage.classList.toggle("browsing", wall || holds(".newone"));
  stage.classList.toggle("grid-full", wall);
  wrap.classList.toggle("edge", wall);
}

/** @param {boolean} on */
export function busy(on) {
  refresh.classList.toggle("spinning", on);
  refresh.disabled = on;
}

/** @param {string} text */
export function spinner(text) {
  show(spinnerHtml(text));
}

/** @param {string} text plain words of the page's own */
export function spinnerHtml(text) {
  return `<div class="placeholder waiting"><div class="spinner"></div><div>${text}</div></div>`;
}

/** @param {string} text */
export function message(text) {
  show('<div class="placeholder"><div></div></div>');
  /** @type {HTMLElement} */ (stage.querySelector(".placeholder > div")).textContent = text;
}

/**
 * Taken first by every screen, before it waits for anything: a card still
 * loading is told it has been left, and its requests are dropped so this
 * screen's own do not queue behind them.
 * @returns {number} the number this screen is current under
 */
export function claimStage() {
  state.token++;
  if (state.requests) state.requests.abort();
  state.requests = null;
  busy(false);
  errEl.textContent = "";
  wrap.scrollTop = 0;
  return state.token;
}

/** Everything under the stage describes a card, so a screen without one takes it down. */
export function clearCardRows() {
  state.card = null;
  state.record = null;
  state.grantNeeded = false;
  for (const row of [actions, playerEl, whereEl]) row.replaceChildren();
  hintEl.textContent = "";
  nowEl.textContent = "";
  for (const row of [linksEl, simEl]) {
    row.replaceChildren();
    row.classList.add("hidden");
  }
}

/** A settings screen, in the frame they all share. @param {string[]} parts */
export function panel(...parts) {
  claimStage();
  clearCardRows();
  show('<div class="wh set">' + parts.join("") + "</div>");
}

/** @param {"card" | "new" | "library"} which */
export function selectTab(which) {
  for (const [tab, on] of /** @type {[HTMLElement, boolean][]} */ (
    [[tabNew, which === "new"], [tabCard, which === "card"], [tabLibrary, which === "library"]])) {
    tab.setAttribute("aria-selected", String(on));
    tab.classList.toggle("on", on);
  }
}
