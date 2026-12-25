// @ts-check
/* One song of the queue, and the words over several. */
import { escapeHtml } from "../dom.js";
import { element } from "../tiles.js";
import { clock } from "./meter.js";

/** @typedef {{ title: string, artist: string, art?: string | null, lengthMs: number }} Song */

/** @param {string} text */
export const heading = (text) => element(`<h3 class="queue-part">${text}</h3>`);

/** @param {Song} song @param {"div" | "button"} [tag] */
export function row({ title, artist, art, lengthMs }, tag = "div") {
  return element(`<${tag} class="queue-row">` +
    (art ? `<img src="${escapeHtml(art)}" alt="" loading="lazy">` : '<div class="blank">♪</div>') +
    `<div class="queue-words"><b>${escapeHtml(title)}</b><span>${escapeHtml(artist)}</span></div>` +
    `<span class="queue-length">${lengthMs ? clock(lengthMs) : ""}</span></${tag}>`);
}
