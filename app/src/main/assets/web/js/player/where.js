// @ts-check
/* The players that Spotify is open on, to choose one of. */
import { button, whereEl } from "../dom.js";

/** @typedef {{ id: string, name: string, active: boolean }} Device */

/** @param {string} question @param {Device[]} devices @param {(id: string) => void} chosen */
export function askWhere(question, devices, chosen) {
  const others = devices.filter((d) => !d.active);
  whereEl.replaceChildren(
    line(others.length ? question : "Spotify is not open anywhere else. Open it on the other player, and look again."),
    ...others.map((device) => {
      const b = button("half", device.name);
      b.onclick = () => {
        closeWhere();
        chosen(device.id);
      };
      return b;
    })
  );
}

export const closeWhere = () => whereEl.replaceChildren();

/** @param {string} text */
function line(text) {
  const p = document.createElement("p");
  p.className = "links-label";
  p.textContent = text;
  return p;
}
