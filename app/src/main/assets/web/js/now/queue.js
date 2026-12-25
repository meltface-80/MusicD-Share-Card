// @ts-check
/* What comes after this song. Spotify tells about twenty of them. */
import { button, errEl } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson, send } from "../net.js";
import { spinnerHtml } from "../stage.js";
import { element, says } from "../tiles.js";
import { arrange } from "./arrange.js";
import { askControls } from "./ask.js";
import { inWords, on } from "./on.js";
import { goTo } from "./press.js";
import { isSeen } from "./seen.js";
import { heading, row } from "./song-row.js";

/**
 * @typedef {object} Upcoming
 * @property {string} uri
 * @property {string} title
 * @property {string} artist
 * @property {string} album
 * @property {string | null} [art]
 * @property {number} lengthMs
 * @property {boolean} can it be moved, or taken out
 *
 * @typedef {{ next: Upcoming[], waiting: { album: string, artist: string }[], note: string }} Queue
 */

/** @param {number} mine */
export function queueList(mine) {
  const node = element(`<div class="queue"><div></div><div>${spinnerHtml("Asking Spotify…")}</div></div>`);
  const [current, rest] = /** @type {HTMLCollectionOf<HTMLElement>} */ (node.children);
  /** The song the list was asked for after. */
  let after = "";
  /** Nothing moves under the finger of somebody who is moving it. */
  let isArranging = false;
  const song = () => on.playing.album + "\n" + inWords().title;

  const draw = () => {
    if (!on.controls) return;
    const { title, artist } = inWords();
    const now = row({ title, artist, art: on.playing.art, lengthMs: on.controls.lengthMs });
    now.classList.add("on");
    current.replaceChildren(heading("Now playing"), now);
    if (song() === after || on.isAsking || on.isPressing || isArranging || !isSeen()) return;
    after = song();
    ask();
  };

  const ask = async () => {
    const its = after;
    try {
      /** @type {Queue} */
      const queue = await getJson("/api/spotify/queue");
      if (mine === state.token && its === after && !isArranging) show(queue);
    } catch (e) {
      if (mine !== state.token) return;
      errEl.textContent = errorText(e);
      rest.replaceChildren();
    }
  };

  /** @param {Queue} queue */
  const show = (queue) => rest.replaceChildren(...parts(queue, (at) => go(queue, at), () => change(queue)));

  /** The list is asked for again whatever comes of it. @param {Queue} queue @param {number} at */
  const go = async (queue, at) => {
    after = "";
    rest.inert = true;
    await goTo(queue.next.map(({ uri }) => uri), at);
    rest.inert = false;
  };

  /** @param {Queue} queue */
  const change = (queue) => {
    errEl.textContent = "";
    isArranging = true;
    rest.replaceChildren(arrange(queue, (order) => apply(queue, order), () => {
      isArranging = false;
      show(queue);
      draw();
    }));
  };

  /** @param {Queue} queue @param {number[]} order */
  const apply = async (queue, order) => {
    /** @type {Queue} */
    const answer = await send("/api/spotify/queue", { was: queue.next.map(({ uri }) => uri), order });
    if (mine !== state.token) return;
    isArranging = false;
    after = song();
    show(answer);
    // Shuffle may have gone off with it.
    askControls();
  };

  return { node, draw };
}

/** @param {Queue} queue @param {(at: number) => void} goes @param {() => void} changes */
function parts({ next, waiting, note }, goes, changes) {
  const later = waiting.map(({ album, artist }) => row({ title: album, artist, lengthMs: 0 }));
  const rows = next.map((song, at) => {
    const one = row(song, "button");
    one.onclick = () => goes(at);
    return one;
  });
  // Between the first and the last that can be changed is the list itself.
  const can = next.map((song) => song.can);
  const from = Math.max(0, can.indexOf(true));
  const to = can.lastIndexOf(true) + 1 || next.length;
  const noted = note ? [element('<p class="queue-note"></p>')] : [];
  for (const line of noted) line.textContent = note;
  if (!next.length && !later.length) return noted.length ? noted : [says("Spotify does not say what comes next.", "")];
  return [
    ...part("Added in Spotify", rows.slice(0, from)),
    ...(can.includes(true) ? [changeable(changes)] : next.length ? [heading("Next")] : []),
    ...noted,
    ...rows.slice(from, to),
    ...part("Then Spotify goes on with", rows.slice(to)),
    ...part("After the last song", later)
  ];
}

/** @param {string} name @param {HTMLElement[]} rows */
const part = (name, rows) => rows.length ? [heading(name), ...rows] : [];

/** @param {() => void} changes */
function changeable(changes) {
  const head = element('<div class="queue-head"></div>');
  const b = button("queue-edit", "Change");
  b.onclick = () => changes();
  head.append(heading("Next"), b);
  return head;
}
