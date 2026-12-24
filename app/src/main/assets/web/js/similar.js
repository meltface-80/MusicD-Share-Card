// @ts-check
/* Records by acts like this one, opened in the preferred app or queued in the room. */
import { errEl, link, relabel, simEl } from "./dom.js";
import { state } from "./state.js";
import { errorText, getJson, send } from "./net.js";
import { preferredService } from "./prefer.js";
import { qobuzAlbum } from "./links.js";

/**
 * @typedef {object} Act
 * @property {string} name
 * @property {string} url
 * @property {string} [album]
 * @property {string} [year]
 * @property {string} [review]
 * @property {string} [reviewName]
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
  label.textContent = "If you like this, try these";
  simEl.replaceChildren(label);
  const chips = acts.map((act) => /** @type {[Act, HTMLAnchorElement]} */ (
    [act, link(act.url, actLabel(act), "sim-main")]));
  for (const [act, chip] of chips) {
    if (state.queue.zone && act.album) queueOnTap(chip, act);
    const row = document.createElement("div");
    row.className = "sim-row";
    row.appendChild(chip);
    if (act.review && act.reviewName) row.appendChild(link(act.review, act.reviewName, "sim-review"));
    simEl.appendChild(row);
  }
  simEl.classList.remove("hidden");
  return chips;
}

/** @param {Act} act */
function actLabel(act) {
  if (!act.album) return act.name;
  return `${act.name} · ${act.album}${act.year ? ` (${act.year})` : ""}`;
}

/**
 * In a room that has a queue, a tap adds the record to the end of it. A record
 * the library does not hold opens in the preferred app, with the reason said.
 * @param {HTMLAnchorElement} chip @param {Act} act
 */
function queueOnTap(chip, act) {
  const { zone, where } = state.queue;
  chip.classList.add("sim-queue");
  chip.addEventListener("click", async (event) => {
    event.preventDefault();
    errEl.textContent = "";
    relabel(chip, "Queueing…");
    let why;
    try {
      const answer = await send("/api/queue", "POST",
        { album: act.album, artist: act.name, zone });
      if (answer.queued) {
        relabel(chip, where ? "Queued in " + where : "Queued");
        chip.classList.add("sim-queued");
        return;
      }
      why = answer.detail || "";
    } catch (e) {
      why = errorText(e);
    }
    relabel(chip, actLabel(act));
    errEl.textContent = why;
    window.open(chip.href, "_blank", "noopener");
  });
}
