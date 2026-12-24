// @ts-check
/* Sort by: the ways to order a shelf. */
import { bind, stage } from "../dom.js";
import { claimStage, panel, selectScreen } from "../stage.js";
import { ORDERS, arrow, currentView, setView, sorted } from "./view.js";

/** @param {string} shelf @param {() => void} show go back to the shelf as it now is */
export function showSort(shelf, show) {
  claimStage();
  selectScreen("library");
  const view = currentView(shelf);
  const rows = ORDERS[shelf].map((order) => {
    const isOn = order.id === view.sort;
    const now = order.ways ? order.ways[view.down ? 1 : 0] + ". Tap again to turn it round." : "Tap again to shuffle.";
    return `<button class="set-row" data-order="${order.id}" aria-pressed="${isOn}">` +
      `<span class="set-row-text"><b>${order.name}</b>${isOn ? `<span class="set-row-note">${now}</span>` : ""}</span>` +
      `<span class="set-tick" aria-hidden="true">${isOn ? arrow(view) || "✓" : ""}</span></button>`;
  });
  panel('<h2 class="set-title">Sort by</h2>', ...rows, '<div class="set-buttons"><button id="set-back">Back</button></div>');
  bind("set-back", show);
  for (const row of /** @type {NodeListOf<HTMLElement>} */ (stage.querySelectorAll("[data-order]"))) {
    row.onclick = () => {
      const order = ORDERS[shelf].find((o) => o.id === row.dataset.order);
      if (order) setView(shelf, sorted(view, order));
      show();
    };
  }
}
