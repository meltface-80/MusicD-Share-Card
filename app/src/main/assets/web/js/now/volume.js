// @ts-check
/* The volume, on whatever Spotify plays on. The keys of this phone turn it as well. */
import { openSheet } from "../sheet.js";
import { followKeys } from "./keys.js";
import { on, whenChanged } from "./on.js";
import { turnTo } from "./press.js";
import { isHeld, slider } from "./slider.js";

/** The slider goes with the keys for as long as it is open. */
export function openVolume() {
  followKeys(openSheet(`Volume on ${on.controls?.device}`, volumeSlider()));
}

/** Out of a hundred. */
function volumeSlider() {
  const row = document.createElement("div");
  row.className = "loud";
  const one = slider("Volume", () => say(row), (to) => turnTo("volume", to, { volume: Number(to) }));
  one.max = "100";
  row.append(one, document.createElement("span"));
  draw(row);
  return row;
}

/** @param {Element} row */
function say(row) {
  /** @type {Element} */ (row.lastElementChild).textContent = /** @type {HTMLInputElement} */ (row.firstElementChild).value;
}

/** @param {Element} row */
function draw(row) {
  const one = /** @type {HTMLInputElement} */ (row.firstElementChild);
  if (isHeld(one) || typeof on.controls?.volume !== "number") return;
  one.value = String(on.controls.volume);
  say(row);
}

whenChanged(() => document.querySelectorAll(".loud").forEach(draw));
