// @ts-check
/* A slider for what also moves without it, as the song does, and the volume with the keys of the phone. */
import { nowOn } from "./on.js";

/**
 * @param {string} label
 * @param {(to: string) => void} moved while a finger is on it
 * @param {(to: string) => void} letGo of somewhere else than it was
 */
export function slider(label, moved, letGo) {
  const one = document.createElement("input");
  one.type = "range";
  one.setAttribute("aria-label", label);
  one.oninput = () => {
    one.dataset.held = "1";
    moved(one.value);
  };
  one.onchange = () => {
    delete one.dataset.held;
    letGo(one.value);
  };
  // A finger that only touched it, or went on to scroll, is no change, and nothing else says that it has gone.
  for (const gone of ["pointerup", "pointercancel"]) {
    one.addEventListener(gone, () => setTimeout(() => {
      if (!isHeld(one)) return;
      delete one.dataset.held;
      nowOn({});
    }));
  }
  return one;
}

/** Under a finger it stays there, whatever is told meanwhile. @param {HTMLInputElement} one */
export const isHeld = (one) => !!one.dataset.held;
