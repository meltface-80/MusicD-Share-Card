// @ts-check
/* The one panel every screen is drawn in, and taking it over from the last one. */
import {
  actions, errEl, headerEl, hintEl, linksEl, miniEl, nowEl, refresh, settingsBtn, simEl, stage, tabCard, tabHome,
  tabLibrary, tabNew, tabSearch, tracksEl, wrap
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
  const bare = holds(".newwall") || holds(".np") || holds(".home");
  stage.classList.toggle("scrolls", holds(".diag"));
  stage.classList.toggle("choosing", holds(".rooms"));
  stage.classList.toggle("listing", holds(".wh"));
  stage.classList.toggle("browsing", bare || holds(".newone"));
  stage.classList.toggle("bare", bare);
  wrap.classList.toggle("edge", bare);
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
  actions.replaceChildren();
  hintEl.textContent = "";
  nowEl.textContent = "";
  wrap.classList.remove("long");
  tracksEl.inert = false;
  for (const row of [tracksEl, linksEl, simEl]) {
    row.replaceChildren();
    row.classList.add("hidden");
  }
}

/** A screen of things to choose from, in the frame they all share. @param {string[]} parts */
export function panel(...parts) {
  claimStage();
  clearCardRows();
  show('<div class="wh set">' + parts.join("") + "</div>");
}

/**
 * What is lit in the foot row, and what is around the screen: the card has the room and Refresh
 * over it, and the bar is for the screens that do not say themselves what is on.
 * @param {"now" | "card" | "home" | "new" | "library" | "search" | "settings"} which
 */
export function selectScreen(which) {
  const isPlaying = which === "now" || which === "card";
  headerEl.classList.toggle("hidden", which !== "card");
  miniEl.classList.toggle("hidden", isPlaying);
  for (const [tab, on] of /** @type {[HTMLElement, boolean][]} */ ([
    [tabCard, isPlaying], [tabHome, which === "home"], [tabNew, which === "new"], [tabLibrary, which === "library"],
    [tabSearch, which === "search"], [settingsBtn, which === "settings"]
  ])) {
    tab.setAttribute("aria-selected", String(on));
    tab.classList.toggle("on", on);
  }
}
