// @ts-check
/* Where to read about the record and where to hear it. */
import { link, linksEl } from "./dom.js";
import { state } from "./state.js";
import { getJson } from "./net.js";
import { holdToPrefer, markPreferred, preferService } from "./prefer.js";
import { buildSimilar } from "./similar.js";
import { drawRecordActions } from "./discover-record.js";

/** @param {import("./extras.js").Extras} extras */
export function buildLinks(extras) {
  /** @type {[string, string][]} */
  const reading = [];
  if (extras.reviewUrl) reading.push([extras.reviewUrl, extras.reviewName || "Pitchfork review"]);
  if (extras.bioUrl) reading.push([extras.bioUrl, extras.bioSource || "Wikipedia"]);
  for (const r of extras.reading) reading.push([r.url, r.name]);

  linksEl.replaceChildren();
  linksEl.classList.toggle("hidden", !reading.length && !extras.links.length);
  if (!reading.length && !extras.links.length) return;

  const label = document.createElement("p");
  label.className = "links-label";
  label.textContent = reading.length ? "Read about it, or find it on" : "Find it on";
  linksEl.appendChild(label);
  // Two rows of their own, so what is read and what is played never share one.
  addRow(reading.map(([href, name]) => link(href, name, "links-review")));
  addRow(extras.links.map(serviceChip));
  markPreferred();
}

/** @param {HTMLElement[]} chips */
function addRow(chips) {
  if (!chips.length) return;
  const row = document.createElement("div");
  row.className = "links-row";
  row.append(...chips);
  linksEl.appendChild(row);
}

/** @param {import("./extras.js").Link} l */
function serviceChip(l) {
  const chip = link(l.url, l.name, "");
  const service = l.service;
  if (service) {
    chip.dataset.service = service;
    chip.setAttribute("aria-pressed", "false");
    holdToPrefer(chip, () => choose(service));
  }
  return chip;
}

/** The chosen service leads this screen at once, whichever screen it is. @param {string} service */
function choose(service) {
  const changed = preferService(service);
  if (state.record) drawRecordActions();
  else if (changed && state.card) buildSimilar(state.token, state.card.album, state.card.artist);
}

/**
 * Point Qobuz's links at the album itself. A search link opens its shop, and
 * the album's own address has to be looked up, so the links are drawn first and
 * corrected when the answer comes.
 * @param {number} mine @param {string} album @param {string} artist
 * @param {boolean} [picked] the user chose Qobuz here, so it is looked up even when switched off
 */
export async function upgradeQobuz(mine, album, artist, picked) {
  const chips = () => /** @type {NodeListOf<HTMLAnchorElement>} */ (
    document.querySelectorAll('a[data-service="qobuz"]'));
  if (!chips().length) return;
  const url = await qobuzAlbum(album, artist, picked);
  if (mine !== state.token || !url) return;
  for (const chip of chips()) chip.href = url;
}

/** @param {string} album @param {string} artist @param {boolean} [picked] @returns {Promise<string>} */
export async function qobuzAlbum(album, artist, picked) {
  const params = new URLSearchParams({ album, artist });
  if (picked) params.set("picked", "1");
  try {
    return (await getJson("/api/qobuz?" + params)).url || "";
  } catch {
    return "";
  }
}
