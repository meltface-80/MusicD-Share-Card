// @ts-check
/* Sort by: the ways to order a shelf, and having Spotify asked what is new on it. */
import { button } from "../dom.js";
import { icon } from "../icons.js";
import { closeSheet, openSheet } from "../sheet.js";
import { element } from "../tiles.js";
import { ORDERS, arrow, currentView, setView, sorted } from "./view.js";

/**
 * The one that is on goes the other way when it is tapped again, and the sheet stays open for that.
 * @param {string} shelf @param {() => void} show draw the shelf as it is now @param {() => void} refresh
 */
export function openSort(shelf, show, refresh) {
  const rows = document.createElement("div");
  const draw = () => rows.replaceChildren(...ORDERS[shelf].map((order) => {
    const view = currentView(shelf);
    const isOn = order.id === view.sort;
    const row = rowOf(order.name, isOn, isOn ? arrow(view) : "", isOn && order.ways ? order.ways[view.down ? 1 : 0] : "");
    row.dataset.order = order.id;
    row.onclick = () => {
      setView(shelf, sorted(view, order));
      if (isOn && order.ways) draw();
      else closeSheet();
      show();
    };
    return row;
  }));
  draw();
  const again = button("sheet-row", "Look again at Spotify");
  again.prepend(icon("again"));
  again.onclick = () => {
    closeSheet();
    refresh();
  };
  openSheet("Sort by", rows, again);
}

/** @param {string} name @param {boolean} isOn @param {string} way @param {string} said */
function rowOf(name, isOn, way, said) {
  const row = element('<button class="sort-row"><i aria-hidden="true"></i><span><b></b><small></small></span></button>');
  row.setAttribute("aria-pressed", String(isOn));
  const [sign, words] = row.children;
  sign.textContent = way;
  words.children[0].textContent = name;
  words.children[1].textContent = said && said + ". Tap again to turn it round.";
  return row;
}
