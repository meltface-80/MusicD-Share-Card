// @ts-check
/* The buttons that the bar and Now playing have in common. */
import { iconButton } from "../icons.js";
import { openSheet } from "../sheet.js";
import { choosePlayer, press } from "./press.js";
import { on } from "./on.js";
import { volumeSlider } from "./meter.js";

const NAMES = { previous: "Previous song", play: "Play", pause: "Pause", next: "Next song" };

/** One of those the server names, or null when it names none of these. @param {import("./on.js").Press[]} which */
export function pressButton(...which) {
  const found = on.controls?.buttons.find((b) => which.includes(b.do));
  if (!found) return null;
  const b = iconButton(found.do, NAMES[found.do]);
  b.disabled = !found.can;
  b.onclick = () => press(found.do);
  return b;
}

export function playerButton() {
  const { device } = on.controls || {};
  const b = iconButton("speaker", device ? `Playing on ${device}. Play on something else` : "Choose where to play");
  b.onclick = () => choosePlayer();
  return b;
}

/** Null where only the player itself can be turned up. */
export function volumeButton() {
  const { controls } = on;
  if (!controls?.sets.includes("volume")) return null;
  const b = iconButton("volume", `Volume: ${controls.volume}`);
  b.onclick = () => openSheet(`Volume on ${controls.device}`, volumeSlider());
  return b;
}
