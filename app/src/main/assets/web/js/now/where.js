// @ts-check
/* The players that Spotify is open on, to choose one of. */
import { button } from "../dom.js";
import { icon } from "../icons.js";
import { closeSheet, openSheet } from "../sheet.js";

/** @typedef {{ id: string, name: string, active: boolean }} Device */

/** The one it plays on is listed too, so that it can be seen which that is. @param {string} question @param {Device[]} devices @param {(id: string) => void} chosen */
export function askWhere(question, devices, chosen) {
  const rows = devices.map((device) => {
    const b = button("sheet-row" + (device.active ? " on" : ""), device.name);
    b.prepend(icon("speaker"));
    b.disabled = device.active;
    b.onclick = () => {
      closeSheet();
      chosen(device.id);
    };
    return b;
  });
  const isOnlyOne = devices.every((d) => d.active);
  openSheet(question, ...rows, ...(isOnlyOne ? [note()] : []));
}

function note() {
  const p = document.createElement("p");
  p.className = "sheet-note";
  p.textContent = "Spotify is not open anywhere else. Open it on the other player, and look again.";
  return p;
}
