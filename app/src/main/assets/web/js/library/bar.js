// @ts-check
/* The two rows on top of the library: the shelves and a search, and how the shelf is shown. */
import { button } from "../dom.js";
import { count } from "../focus/choices.js";
import { refreshPill } from "../focus/refresh.js";
import { icon } from "../icons.js";
import { showBookmarks } from "./bookmarks.js";
import { showLibraryFocus } from "./focus.js";
import { showSort } from "./sort.js";
import { arrow, asItIs, currentView, marks, orderOf, sameView, setView } from "./view.js";

const SHELVES = [["albums", "Albums"], ["playlists", "Playlists"]];

/**
 * @param {string} shelf @param {HTMLInputElement} search
 * @param {(shelf: string) => void} show draw a shelf as it is kept now @param {() => void} refresh have Spotify asked
 */
export function libraryBar(shelf, search, show, refresh) {
  const bar = document.createElement("div");
  bar.className = "library-bars";
  const shelves = row(SHELVES.map(([id, name]) => pill(name, id === shelf, () => show(id))));
  shelves.append(search);
  bar.append(shelves, row(controls(shelf, () => show(shelf), refresh)));
  return bar;
}

/** @param {HTMLElement[]} pills */
function row(pills) {
  const one = document.createElement("div");
  one.className = "focusbar";
  one.append(...pills);
  return one;
}

/** @param {string} name @param {boolean} on @param {() => void} does */
function pill(name, on, does) {
  const one = button("focus-pill" + (on ? " on" : ""), name);
  one.setAttribute("aria-pressed", String(on));
  one.onclick = () => does();
  return one;
}

/** @param {string} shelf @param {() => void} show @param {() => void} refresh */
function controls(shelf, show, refresh) {
  const view = currentView(shelf);
  const order = orderOf(shelf, view);
  const sort = pill(`${order.name} ${arrow(view)}`.trim(), order.id !== "added" || !view.down, () => showSort(shelf, show));
  sort.id = "library-sort";
  sort.removeAttribute("aria-pressed");
  sort.setAttribute("aria-label", `Sort by. Now: ${order.name}${order.ways ? ", " + order.ways[view.down ? 1 : 0] : ""}`);
  sort.append(icon("more"));
  const again = refreshPill("Ask Spotify what is new", refresh);
  if (shelf !== "albums") return [sort, again];

  const chosen = count(view.focus);
  const focus = pill(chosen ? `Focus · ${chosen}` : "Focus", chosen > 0, () => showLibraryFocus(show));
  focus.id = "library-focus";
  const ribbon = button("focus-pill ribbon", "");
  ribbon.id = "library-marks";
  ribbon.setAttribute("aria-label", "Bookmarks");
  ribbon.append(icon("ribbon"));
  ribbon.onclick = () => showBookmarks(show);
  const kept = marks.all().map((mark) => {
    const on = sameView(view, mark.view);
    return pill(mark.name, on, () => {
      setView("albums", on ? asItIs() : mark.view);
      show();
    });
  });
  return [focus, sort, ribbon, again, ...kept];
}
