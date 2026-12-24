// @ts-check
/* A panel that comes up from the foot of the screen to ask for one thing, and goes with a tap beside it. */
import { el } from "./dom.js";

const sheet = el("sheet");

/** @param {string} title @param {Element[]} parts */
export function openSheet(title, ...parts) {
  el("sheet-title").textContent = title;
  el("sheet-body").replaceChildren(...parts);
  sheet.classList.remove("hidden");
}

export function closeSheet() {
  sheet.classList.add("hidden");
  el("sheet-body").replaceChildren();
}

sheet.addEventListener("click", (e) => {
  if (e.target === sheet) closeSheet();
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") closeSheet();
});
