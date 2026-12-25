// @ts-check
/* What is over the wall of the library, as Mandarin has it: the way back, Focus, Sort and the bookmarks. */
import { button, tabHome } from "../dom.js";
import { count } from "../focus/choices.js";
import { icon, iconButton } from "../icons.js";
import { showBookmarks } from "./bookmarks.js";
import { openFocus } from "./focus.js";
import { openSort } from "./sort.js";
import { currentView, orderOf } from "./view.js";

/**
 * @param {"albums" | "playlists"} shelf @param {() => void} show draw it as it is wanted now
 * @param {() => void} refresh have Spotify asked what is new
 */
export function libraryBar(shelf, show, refresh) {
  const bar = document.createElement("div");
  bar.className = "wall-bar";
  const back = iconButton("back", "Back to Home");
  back.className = "icon-btn";
  back.onclick = () => tabHome.click();
  const pills = document.createElement("div");
  pills.className = "wall-pills";
  // A playlist has nothing to focus on.
  if (shelf === "albums") pills.append(focusPill(show), sortPill(shelf, show, refresh), ribbon(show));
  else pills.append(sortPill(shelf, show, refresh));
  bar.append(back, pills);
  return bar;
}

/** @param {() => void} show */
function focusPill(show) {
  const chosen = count(currentView("albums").focus);
  const pill = button("wall-pill", "Focus");
  pill.id = "library-focus";
  pill.onclick = () => openFocus(show);
  if (!chosen) return pill;
  pill.setAttribute("aria-label", `Focus, ${chosen} chosen`);
  const badge = document.createElement("b");
  badge.textContent = String(chosen);
  pill.append(badge);
  return pill;
}

/** @param {string} shelf @param {() => void} show @param {() => void} refresh */
function sortPill(shelf, show, refresh) {
  const view = currentView(shelf);
  const order = orderOf(shelf, view);
  const pill = button("wall-pill", "Sort");
  pill.id = "library-sort";
  pill.setAttribute("aria-label", `Sort by. Now: ${order.name}${order.ways ? ", " + order.ways[view.down ? 1 : 0] : ""}`);
  pill.append(icon("more"));
  pill.onclick = () => openSort(shelf, show, refresh);
  return pill;
}

/** @param {() => void} show */
function ribbon(show) {
  const pill = iconButton("ribbon", "Bookmarks");
  pill.className = "wall-pill";
  pill.id = "library-marks";
  pill.onclick = () => showBookmarks(show);
  return pill;
}
