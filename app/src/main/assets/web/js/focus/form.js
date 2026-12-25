// @ts-check
/* The genres, their styles and the years to choose from, for Discover and for the library. */
import { escapeHtml } from "../dom.js";
import { choiceOf, dated, stylesChosen, tapped } from "./choices.js";

/**
 * @typedef {import("./choices.js").Genre} Genre
 * @typedef {import("./choices.js").Focus} Focus
 * @typedef {{ current: () => Focus, set: (focus: Focus) => void, painted?: () => void }} Kept where the focus is kept
 */

const SAID = { on: "wanted", not: "left out", off: "not chosen" };

/** The genres whose styles are showing. @type {Set<string>} */
const open = new Set();

/** @param {Genre[]} all @param {number[]} decades */
export const formHtml = (all, decades) =>
  `<div class="years">${endHtml("from", "From", decades)}${endHtml("to", "To", decades)}</div>` +
  '<p class="set-note">Tap once to have a genre, again to leave it out, once more to clear it. ' +
  "The arrow opens its styles.</p>" +
  `<div class="genres">${all.map(genreHtml).join("")}</div>`;

/** @param {Genre} g */
function genreHtml(g) {
  const styles = g.styles.map((s) =>
    `<button class="focus-chip" data-genre="${g.key}" data-style="${escapeHtml(s)}">${escapeHtml(s)}</button>`);
  return `<div class="genre"><div class="genre-head">` +
    `<button class="focus-chip" data-genre="${g.key}">${escapeHtml(g.title)}</button>` +
    `<button class="genre-open" data-open="${g.key}" aria-label="${escapeHtml(g.title)} styles">` +
    '<span class="genre-count"></span><span class="genre-arrow" aria-hidden="true">›</span></button></div>' +
    `<div class="genre-styles" data-styles="${g.key}">${styles.join("")}</div></div>`;
}

/** One end of the years. @param {string} end @param {string} label @param {number[]} decades */
const endHtml = (end, label, decades) =>
  `<label class="years-end"><span>${label}</span><select data-end="${end}"><option value="0">Any year</option>` +
  decades.map((d) => `<option value="${d}">${d}s</option>`).join("") + "</select></label>";

/** @param {HTMLSelectElement} end */
const endOf = (end) => end.dataset.end === "to" ? "to" : "from";

/** Has the form that is `within` change what is kept. @param {Element} within @param {Genre[]} all @param {Kept} kept */
export function bindForm(within, all, kept) {
  const ends = /** @type {NodeListOf<HTMLSelectElement>} */ (within.querySelectorAll("[data-end]"));
  const chips = /** @type {NodeListOf<HTMLElement>} */ (within.querySelectorAll(".focus-chip[data-genre]"));
  const arrows = /** @type {NodeListOf<HTMLElement>} */ (within.querySelectorAll(".genre-open"));
  /** How many there are of each, where that is known. @type {Record<string, number> | null} */
  let counts = null;
  open.clear();
  for (const g of all) if (stylesChosen(kept.current(), g.key)) open.add(g.key);

  /** Show the focus as it is, without redrawing: the list would jump back to its top. */
  const paint = () => {
    const focus = kept.current();
    for (const end of ends) {
      end.value = String(focus[endOf(end)]);
      end.classList.toggle("on", end.value !== "0");
    }
    for (const chip of chips) paintChip(chip, focus, counts);
    for (const arrow of arrows) {
      const key = arrow.dataset.open || "";
      const shown = open.has(key);
      arrow.setAttribute("aria-expanded", String(shown));
      within.querySelector(`[data-styles="${key}"]`)?.classList.toggle("hidden", !shown);
      /** @type {HTMLElement} */ (arrow.querySelector(".genre-count")).textContent =
        String(stylesChosen(focus, key) || "");
    }
    kept.painted?.();
  };
  const change = (/** @type {Focus} */ focus) => {
    kept.set(focus);
    paint();
  };
  for (const end of ends) end.onchange = () => change(dated(kept.current(), endOf(end), Number(end.value)));
  for (const chip of chips) {
    chip.onclick = () => change(tapped(kept.current(), chip.dataset.genre || "", chip.dataset.style));
  }
  for (const arrow of arrows) {
    arrow.onclick = () => {
      const key = arrow.dataset.open || "";
      if (!open.delete(key)) open.add(key);
      paint();
    };
  }
  paint();

  return {
    paint,
    /** Says how many there are of each. @param {Record<string, number>} found */
    count(found) {
      counts = found;
      for (const year of /** @type {NodeListOf<HTMLOptionElement>} */ (within.querySelectorAll("[data-end] option"))) {
        if (year.value !== "0") year.textContent = `${year.value}s (${found[year.value] || 0})`;
      }
      paint();
    }
  };
}

/** @param {HTMLElement} chip @param {Focus} focus @param {Record<string, number> | null} counts */
function paintChip(chip, focus, counts) {
  const { genre = "", style } = chip.dataset;
  const choice = choiceOf(focus, genre, style);
  chip.classList.toggle("on", choice === "on");
  chip.classList.toggle("not", choice === "not");
  const many = counts ? counts[style ? `${genre}:${style}` : genre] || 0 : null;
  if (many !== null) chip.dataset.count = String(many);
  const isPlain = choice === (style ? choiceOf(focus, genre) : "off");
  // There are too many styles to show those nobody has an album of.
  chip.classList.toggle(style ? "hidden" : "none", many === 0 && isPlain);
  const said = many === null ? "" : `, ${many} saved`;
  chip.setAttribute("aria-label", `${chip.textContent}, ${SAID[choice]}${said}`);
}
