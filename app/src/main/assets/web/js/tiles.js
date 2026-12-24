// @ts-check
/* A wall of sleeves, as Discover and the Library draw it. */
import { escapeHtml } from "./dom.js";

/** @typedef {import("./state.js").Pick} Pick */

/** @param {string} html */
export function element(html) {
  const holder = document.createElement("div");
  holder.innerHTML = html;
  return /** @type {HTMLElement} */ (holder.firstElementChild);
}

/** @param {string} what @param {string} why neither from anybody but this app */
export const says = (what, why) =>
  element(`<div class="placeholder"><div>${what}</div>${why && `<div class="set-row-note">${why}</div>`}</div>`);

/** @param {Pick} pick @param {string} line the last one, in small type @param {() => void} opens */
export function tile(pick, line, opens) {
  const one = document.createElement("button");
  one.className = "newtile";
  one.innerHTML = (pick.art
    ? `<img class="newtile-art" src="${escapeHtml(pick.art)}" alt="" loading="lazy">`
    : '<div class="newtile-art blank">♪</div>') +
    `<span class="newtile-name">${escapeHtml(pick.album)}</span>` +
    `<span class="newtile-act">${escapeHtml(pick.artist)}</span>` +
    `<span class="newtile-why${pick.heard ? " heard" : ""}">${escapeHtml(line)}</span>`;
  one.onclick = () => opens();
  return one;
}

/** One record by itself, large. @param {Pick} pick */
export function sleeve(pick) {
  const one = document.createElement("div");
  one.className = "newone";
  one.innerHTML = (pick.art
    ? `<img class="newone-art" src="${escapeHtml(pick.art)}" alt="">`
    : '<div class="newone-art blank">♪</div>') +
    `<p class="newone-name">${escapeHtml(pick.album)}</p>` +
    `<p class="newone-act">${[pick.artist, pick.released].filter(Boolean).map(escapeHtml).join(" · ")}</p>`;
  return one;
}
