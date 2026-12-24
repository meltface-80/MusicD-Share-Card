// @ts-check
/* Three records like this one, opened in the preferred app, queued in the room or played there now. */
import { link, simEl } from "./dom.js";
import { state } from "./state.js";
import { getJson } from "./net.js";
import { preferredService } from "./prefer.js";
import { qobuzAlbum } from "./links.js";
import { queueOnTap } from "./queue.js";
import { iconButton } from "./icons.js";
import { playNow } from "./now/play-now.js";
import { arrived } from "./now/press.js";
import { showNow } from "./playing.js";

/**
 * @typedef {object} Act
 * @property {string} name
 * @property {string} url
 * @property {string} [album]
 * @property {string} [year]
 * @property {string} [queue] where a tap adds it when the room has no queue of its own
 */

/** @param {number} mine @param {string} album @param {string} artist */
export async function buildSimilar(mine, album, artist) {
  if (!artist) return;
  const params = new URLSearchParams({ artist, album, service: preferredService() });
  // What is remembered first; only a record nobody has asked about waits.
  const acts = await lookUp("/api/similar?fast=1&" + params) || await lookUp("/api/similar?" + params);
  if (mine !== state.token || !acts) return;
  const chips = draw(acts);
  if (preferredService() !== "qobuz") return;
  for (const [act, chip] of chips) {
    if (!act.album) continue;
    const url = await qobuzAlbum(act.album, act.name);
    if (mine !== state.token) return;
    if (url) chip.href = url;
  }
}

/** @param {string} url @returns {Promise<Act[] | null>} */
async function lookUp(url) {
  try {
    const acts = (await getJson(url)).acts || [];
    const usable = acts.filter((/** @type {Act} */ a) => a && a.name && a.url);
    return usable.length ? usable : null;
  } catch {
    return null;
  }
}

/** @param {Act[]} acts @returns {[Act, HTMLAnchorElement][]} */
function draw(acts) {
  const label = document.createElement("p");
  label.className = "links-label";
  label.textContent = "Similar to this record";
  simEl.replaceChildren(label);
  const chips = acts.map((act) => /** @type {[Act, HTMLAnchorElement]} */ (
    [act, link(act.url, actLabel(act), "")]));
  for (const [act, chip] of chips) {
    const row = document.createElement("div");
    row.className = "sim-row";
    row.append(chip);
    // Where the room has no queue of its own, a record that is queued on Spotify can be played there.
    const into = state.queue.zone ? state.queue : { zone: act.queue || "", canPlay: !!act.queue };
    if (into.zone && act.album) {
      const record = { album: act.album, artist: act.name };
      chip.classList.add("sim-queue");
      queueOnTap(chip, { ...into, ...record }, () => chip.classList.add("sim-queued"));
      if (into.canPlay) row.append(playButton(record));
    }
    simEl.appendChild(row);
  }
  simEl.classList.remove("hidden");
  return chips;
}

/** @param {{ album: string, artist: string }} record */
function playButton(record) {
  const b = iconButton("play", `Play ${record.album} now`);
  b.onclick = () => playNow(record, (is) => {
    b.disabled = is === "starting";
    b.classList.toggle("starting", b.disabled);
  }, (answer) => {
    arrived(answer);
    showNow(null);
  });
  return b;
}

/** @param {Act} act */
function actLabel(act) {
  if (!act.album) return act.name;
  return `${act.name} · ${act.album}${act.year ? ` (${act.year})` : ""}`;
}
