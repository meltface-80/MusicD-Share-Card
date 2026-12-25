// @ts-check
/* Taking songs out of the queue and putting them in another order. Spotify hears of it once, at the end. */
import { button, errEl } from "../dom.js";
import { errorText } from "../net.js";
import { iconButton } from "../icons.js";
import { element, says } from "../tiles.js";
import { movable } from "./movable.js";
import { row } from "./song-row.js";

/**
 * @param {import("./queue.js").Queue} queue
 * @param {(order: number[]) => Promise<void>} apply is given the places in `queue.next` as they shall come
 * @param {() => void} leave
 */
export function arrange({ next, note }, apply, leave) {
  const node = element('<div><h3 class="queue-part">Change what comes next</h3><p class="queue-note"></p>' +
    '<div class="queue-list"></div><div class="queue-bar"></div></div>');
  const [, line, list, bar] = /** @type {HTMLCollectionOf<HTMLElement>} */ (node.children);
  line.textContent = note || "The sound stops for a moment when you press Done.";
  list.append(...next.flatMap((song, at) => song.can ? [changeable(song, at)] : []));
  movable(list);

  const order = () => [...list.querySelectorAll("[data-at]")].map((one) => Number(/** @type {HTMLElement} */ (one).dataset.at));
  const before = String(order());
  const cancel = button("queue-cancel", "Cancel");
  cancel.onclick = () => leave();
  const done = button("primary", "Done");
  done.onclick = async () => {
    if (String(order()) === before) return leave();
    errEl.textContent = "";
    node.inert = true;
    done.textContent = "Changing…";
    try {
      await apply(order());
    } catch (e) {
      node.inert = false;
      done.textContent = "Done";
      errEl.textContent = errorText(e);
    }
  };
  bar.append(cancel, done);
  return node;
}

/** @param {import("./queue.js").Upcoming} song @param {number} at */
function changeable(song, at) {
  const one = row(song);
  one.dataset.at = String(at);
  const out = iconButton("cross", "Take out " + song.title);
  out.onclick = () => takeOut(one);
  one.prepend(out);
  one.append(iconButton("grip", "Move " + song.title));
  return one;
}

/** @param {HTMLElement} one */
function takeOut(one) {
  const near = one.nextElementSibling || one.previousElementSibling;
  if (!near) one.after(says("Nothing comes after this song.", ""));
  one.remove();
  // Whoever goes by the keys would start at the top of the page.
  near?.querySelector("button")?.focus();
}
