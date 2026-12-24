#!/usr/bin/env node
// @ts-check
/* Whether the card's words can be read over any sleeve. */
import { fileURLToPath } from "node:url";
import * as sizes from "../app/src/main/assets/web/js/card/sizes.js";

/** What is behind the words when the sleeve is pure white: the darkest the card ever makes it. */
export const WORST_GROUND = [83, 85, 88];

/** What WCAG asks of text this size. */
export const FLOOR = 4.5;

/** @param {number[]} rgb */
function luminance(rgb) {
  const [r, g, b] = rgb.map((v) => {
    const c = v / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/** @param {string} hex @param {number[]} ground */
export function contrast(hex, ground) {
  if (!/^#[0-9a-f]{6}$/i.test(hex)) throw new Error("not a six digit colour: " + hex);
  const ink = luminance([1, 3, 5].map((at) => parseInt(hex.slice(at, at + 2), 16)));
  const behind = luminance(ground);
  return (Math.max(ink, behind) + 0.05) / (Math.min(ink, behind) + 0.05);
}

function main() {
  const inks = Object.entries(sizes).filter(([name]) => name.startsWith("INK_"));
  if (inks.length === 0) throw new Error("sizes.js names no INK_ colours");
  let failed = false;
  for (const [name, value] of inks) {
    const ratio = contrast(String(value), WORST_GROUND);
    if (ratio < FLOOR) failed = true;
    console.log(`${ratio < FLOOR ? "TOO FAINT" : "ok"}  ${name} ${value} ${ratio.toFixed(2)}:1`);
  }
  process.exitCode = failed ? 1 : 0;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) main();
