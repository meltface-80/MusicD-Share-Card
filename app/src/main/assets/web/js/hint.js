// @ts-check
import { hintEl } from "./dom.js";
import { state } from "./state.js";
import { openGrant } from "./grant.js";

/** The line under the stage, and the way to the phone's own music while Android withholds it. @param {string} text */
export function drawHint(text) {
  hintEl.textContent = text;
  if (!state.grantNeeded) return;
  const b = document.createElement("button");
  b.className = "hint-go";
  b.textContent = "Show what this phone is playing";
  b.onclick = () => openGrant();
  hintEl.appendChild(b);
}
