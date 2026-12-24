// @ts-check
/* What comes after this song. Spotify tells about twenty of them. */
import { errEl, escapeHtml } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson } from "../net.js";
import { spinnerHtml } from "../stage.js";
import { element, says } from "../tiles.js";
import { clock } from "./meter.js";
import { inWords, on } from "./on.js";

/**
 * @typedef {{ title: string, artist: string, album: string, art?: string | null, lengthMs: number }} Upcoming
 * @typedef {{ next: Upcoming[], waiting: { album: string, artist: string }[] }} Queue
 */

/** @param {number} mine */
export function queueList(mine) {
  const node = element(`<div class="queue"><div></div><div>${spinnerHtml("Asking Spotify…")}</div></div>`);
  const [current, rest] = node.children;
  /** The song the list was asked for after. */
  let after = "";
  const draw = () => {
    if (!on.controls) return;
    const { title, artist } = inWords();
    const now = row({ title, artist, album: "", art: on.playing.art, lengthMs: on.controls.lengthMs });
    now.classList.add("on");
    current.replaceChildren(heading("Now playing"), now);
    const song = on.playing.album + "\n" + title;
    if (song === after || on.isAsking) return;
    after = song;
    ask();
  };
  const ask = async () => {
    const song = after;
    try {
      /** @type {Queue} */
      const queue = await getJson("/api/spotify/queue");
      if (mine === state.token && song === after) rest.replaceChildren(...parts(queue));
    } catch (e) {
      if (mine !== state.token) return;
      errEl.textContent = errorText(e);
      rest.replaceChildren();
    }
  };
  return { node, draw };
}

/** @param {Queue} queue */
function parts({ next, waiting }) {
  const later = waiting.map(({ album, artist }) => row({ title: album, artist, album: "", lengthMs: 0 }));
  if (!next.length && !later.length) return [says("Spotify does not say what comes next.", "")];
  return [
    ...(next.length ? [heading("Next"), ...next.map(row)] : []),
    ...(later.length ? [heading("After the last song"), ...later] : [])
  ];
}

/** @param {string} text */
const heading = (text) => element(`<h3 class="queue-part">${text}</h3>`);

/** @param {Upcoming} song */
function row({ title, artist, art, lengthMs }) {
  return element('<div class="queue-row">' +
    (art ? `<img src="${escapeHtml(art)}" alt="" loading="lazy">` : '<div class="blank">♪</div>') +
    `<div class="queue-words"><b>${escapeHtml(title)}</b><span>${escapeHtml(artist)}</span></div>` +
    `<span class="queue-length">${lengthMs ? clock(lengthMs) : ""}</span></div>`);
}
