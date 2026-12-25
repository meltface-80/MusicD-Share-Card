// @ts-check
/* One run of what was found, under its heading: from the library, or from the rest of Spotify. */
import { escapeHtml } from "../dom.js";
import { element, tile } from "../tiles.js";

/** @typedef {import("../library/screen.js").Kept & { kind?: string }} Found */

/**
 * @param {string} title
 * @param {(item: Found) => string} line the last line under a sleeve @param {(item: Found) => void} opens
 */
export function part(title, line, opens) {
  const node = element(`<section class="found hidden"><h3>${escapeHtml(title)}</h3><p class="newwall-note" role="status"></p>` +
    '<div class="newgrid cards"></div><div class="found-end"></div></section>');
  const [, note, grid, end] = /** @type {HTMLCollectionOf<HTMLElement>} */ (node.children);
  /** By address, with the words on it. @type {Map<string, { one: HTMLElement, said: string }>} */
  let tiles = new Map();

  return {
    node,
    size: () => tiles.size,
    /** What was found for other words stays, and is seen to be old. */
    wait() {
      node.classList.add("old");
    },
    /** @param {Found[]} items @param {{ isMore?: boolean, note?: string, end?: Node[] }} [at] `isMore` keeps those that are there */
    draw(items, at = {}) {
      const before = tiles;
      tiles = new Map(at.isMore ? before : []);
      for (const item of items) {
        const said = line(item);
        const was = before.get(item.uri);
        tiles.set(item.uri, was?.said === said ? was : { one: tile(item, said, () => opens(item)), said });
      }
      const wanted = [...tiles.values()].map(({ one }) => one);
      if (wanted.length !== grid.children.length || wanted.some((one, n) => one !== grid.children[n])) {
        grid.replaceChildren(...wanted);
      }
      note.textContent = at.note || "";
      end.replaceChildren(...at.end || []);
      node.classList.remove("old");
      node.classList.toggle("hidden", !tiles.size && !at.note && !at.end?.length);
    }
  };
}
