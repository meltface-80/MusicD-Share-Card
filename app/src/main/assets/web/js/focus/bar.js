// @ts-check
/* The top of Discover: Focus, and a pill for each bookmark. */
import { button } from "../dom.js";
import { count, same } from "./choices.js";
import { bookmarks, currentFocus, toggleBookmark } from "./kept.js";
import { refreshPill } from "./refresh.js";
import { showFocus } from "./screen.js";

/** @param {() => void} changed look again with the focus just chosen @param {() => void} refresh have the server look again */
export function focusBar(changed, refresh) {
  const focus = currentFocus();
  const chosen = count(focus);
  const bar = document.createElement("div");
  bar.className = "focusbar";

  const open = button("focus-pill" + (chosen ? " on" : ""), chosen ? `Focus · ${chosen}` : "Focus");
  open.id = "focus-open";
  open.onclick = () => showFocus(changed);
  bar.append(open, refreshPill("Look for new music", refresh));

  for (const bookmark of bookmarks()) {
    const on = same(focus, bookmark.focus);
    const pill = button("focus-pill bookmark" + (on ? " on" : ""), bookmark.name);
    pill.setAttribute("aria-pressed", String(on));
    pill.onclick = () => {
      toggleBookmark(bookmark);
      changed();
    };
    bar.append(pill);
  }
  return bar;
}
