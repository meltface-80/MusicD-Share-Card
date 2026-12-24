// @ts-check
/* The genre under the artist, on its own chip. It is one of a few short names, so it always fits. */
import { font } from "./sizes.js";
import { roundRectPath } from "./shapes.js";

const SIZE = 30;
const WEIGHT = 600;
const GAP = 24;
const CHIP_H = 50;
const PAD = 18;
const RADIUS = 10;
const FILL = "rgba(255,255,255,.14)";
const INK = "#eef1f4";

/** @typedef {{ text: string, w: number, h: number }} Chip `h` is what it adds under the artist */

/**
 * @param {CanvasRenderingContext2D} ctx
 * @param {string} genre
 * @returns {Chip}
 */
export function measureGenre(ctx, genre) {
  if (!genre) return { text: "", w: 0, h: 0 };
  ctx.font = font(WEIGHT, SIZE);
  return { text: genre, w: Math.ceil(ctx.measureText(genre).width) + PAD * 2, h: GAP + CHIP_H };
}

/**
 * @param {CanvasRenderingContext2D} ctx
 * @param {Chip} chip
 * @param {number} left
 * @param {number} top where the artist's last line ends
 */
export function drawGenre(ctx, chip, left, top) {
  if (!chip.text) return;
  const y = top + GAP;
  ctx.save();
  ctx.font = font(WEIGHT, SIZE);
  ctx.textBaseline = "top";
  ctx.textAlign = "center";
  roundRectPath(ctx, left, y, chip.w, CHIP_H, RADIUS);
  ctx.fillStyle = FILL;
  ctx.fill();
  ctx.fillStyle = INK;
  ctx.fillText(chip.text, left + chip.w / 2, y + (CHIP_H - SIZE) / 2);
  ctx.restore();
}
