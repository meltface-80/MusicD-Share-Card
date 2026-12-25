// @ts-check
/* A panel that comes up from the foot of the screen to ask for one thing, and goes with a tap beside it. */
import { el } from "./dom.js";

const sheet = el("sheet");
let whileOpen = new AbortController();

/** @param {string} title @param {Element[]} parts @returns {AbortSignal} aborted when it goes, or something else comes up in it */
export function openSheet(title, ...parts) {
  closeSheet();
  whileOpen = new AbortController();
  el("sheet-title").textContent = title;
  el("sheet-body").replaceChildren(...parts);
  sheet.classList.remove("hidden");
  return whileOpen.signal;
}

export function closeSheet() {
  whileOpen.abort();
  sheet.classList.add("hidden");
  el("sheet-body").replaceChildren();
}

el("sheet-close").onclick = () => closeSheet();
sheet.addEventListener("click", (e) => {
  if (e.target === sheet) closeSheet();
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") closeSheet();
});
