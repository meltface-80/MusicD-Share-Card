// @ts-check
import { font } from "./sizes.js";

/**
 * @typedef {object} Fitted
 * @property {string[]} lines
 * @property {number} size the font size that fitted
 * @property {number} lh each line's height
 */

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun",
  "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

/**
 * A date as the card writes it: "20 Nov 2006", "Nov 2006", "2006", or as it came.
 * @param {string | null | undefined} raw
 */
export function formatReleaseDate(raw) {
  const s = raw ? String(raw).trim() : "";
  if (!s) return null;
  const m = /^(\d{4})-(\d{1,2})(?:-(\d{1,2}))?$/.exec(s);
  if (!m) return s;
  const month = MONTHS[Number(m[2]) - 1];
  if (!month) return s;
  if (m[3] === undefined) return `${month} ${m[1]}`;
  const day = Number(m[3]);
  return day >= 1 && day <= 31 ? `${day} ${month} ${m[1]}` : s;
}

/**
 * Words wrapped to a width. `overflow` says they did not all fit, or that one
 * word is wider than the column.
 * @param {CanvasRenderingContext2D} ctx
 * @param {string} text
 * @param {number} maxWidth
 * @param {number} maxLines
 */
export function wrapText(ctx, text, maxWidth, maxLines) {
  /** @type {string[]} */
  const lines = [];
  if (!text) return { lines, overflow: false };
  let line = "";
  let overflow = false;
  for (const word of String(text).split(/\s+/)) {
    const longer = line ? line + " " + word : word;
    if (ctx.measureText(longer).width <= maxWidth) {
      line = longer;
      continue;
    }
    if (line) lines.push(line);
    if (lines.length >= maxLines) {
      line = "";
      overflow = true;
      break;
    }
    line = word;
    if (ctx.measureText(word).width > maxWidth) overflow = true;
  }
  if (line && lines.length < maxLines) lines.push(line);
  else if (line) overflow = true;
  return { lines, overflow };
}

/**
 * Text fitted into a number of lines by stepping its size down. Only at the
 * smallest size is the last line cut short with "…".
 * @param {CanvasRenderingContext2D} ctx
 * @param {string} text
 * @param {number} maxWidth
 * @param {number} maxLines
 * @param {number} weight
 * @param {number[]} sizes
 * @param {number} lhRatio line height as a multiple of the size
 * @returns {Fitted}
 */
export function fitText(ctx, text, maxWidth, maxLines, weight, sizes, lhRatio) {
  let size = sizes[0];
  let fitted = { lines: /** @type {string[]} */ ([]), overflow: false };
  for (const s of sizes) {
    size = s;
    ctx.font = font(weight, s);
    fitted = wrapText(ctx, text, maxWidth, maxLines);
    if (!fitted.overflow) break;
  }
  const lines = fitted.lines;
  if (fitted.overflow && lines.length) {
    lines[lines.length - 1] = shorten(ctx, lines[lines.length - 1], maxWidth);
  }
  return { lines, size, lh: Math.round(size * lhRatio) };
}

/**
 * Cut until it fits with "…" on the end.
 * @param {CanvasRenderingContext2D} ctx
 * @param {string} text
 * @param {number} maxWidth
 */
export function shorten(ctx, text, maxWidth) {
  let t = text;
  while (t.length && ctx.measureText(t + "…").width > maxWidth) t = t.slice(0, -1);
  return t.replace(/\s+$/, "") + "…";
}
