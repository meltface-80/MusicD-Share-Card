// @ts-check
/*
 * The genres under the artist, each on its own chip: the main one first and up
 * to three more, on two rows at most, stopping short of the logo's column.
 */
import { shorten } from "./text.js";
import { font } from "./sizes.js";
import { roundRectPath } from "./shapes.js";

const MAX = 4;
const SIZE = 30;
const WEIGHT = 600;
const GAP = 24;
const ROWS = 2;
const CHIP_H = 50;
const PAD = 18;
const CHIP_GAP = 14;
const RADIUS = 10;
const LOGO_GAP = 24;
const FILL = "rgba(255,255,255,.14)";
const INK = "#eef1f4";

/**
 * @typedef {{ text: string, x: number, y: number, w: number }} Chip
 * @typedef {{ chips: Chip[], h: number }} Chips `h` is what they add under the artist
 */

/**
 * @param {CanvasRenderingContext2D} ctx
 * @param {string[]} genres
 * @param {number} left
 * @param {number} logoLeft
 * @returns {Chips}
 */
export function measureGenres(ctx, genres, left, logoLeft) {
  const names = [...new Set(genres.map((g) => String(g || "").trim()).filter(Boolean))]
    .slice(0, MAX);
  const room = logoLeft - LOGO_GAP - left;
  ctx.font = font(WEIGHT, SIZE);
  /** @param {string} t */
  const width = (t) => Math.ceil(ctx.measureText(t).width) + PAD * 2;

  /** @type {Chip[]} */
  const chips = [];
  let x = left;
  let row = 0;
  for (const name of names) {
    let text = name;
    if (width(text) > room) {
      // Only the main genre is worth cutting; a later one is simply left out.
      if (chips.length) break;
      text = shorten(ctx, text, room - PAD * 2);
    }
    const w = width(text);
    if (x > left && x + w > left + room) {
      row++;
      x = left;
    }
    if (row >= ROWS) break;
    chips.push({ text, x, y: row * (CHIP_H + CHIP_GAP), w });
    x += w + CHIP_GAP;
  }
  return { chips, h: chips.length ? GAP + chips[chips.length - 1].y + CHIP_H : 0 };
}

/**
 * @param {CanvasRenderingContext2D} ctx
 * @param {Chips} genres
 * @param {number} top where the artist's last line ends
 */
export function drawGenres(ctx, genres, top) {
  if (!genres.chips.length) return;
  ctx.save();
  ctx.font = font(WEIGHT, SIZE);
  ctx.textBaseline = "top";
  ctx.textAlign = "center";
  for (const chip of genres.chips) {
    const y = top + GAP + chip.y;
    roundRectPath(ctx, chip.x, y, chip.w, CHIP_H, RADIUS);
    ctx.fillStyle = FILL;
    ctx.fill();
    ctx.fillStyle = INK;
    ctx.fillText(chip.text, chip.x + chip.w / 2, y + (CHIP_H - SIZE) / 2);
  }
  ctx.restore();
}
