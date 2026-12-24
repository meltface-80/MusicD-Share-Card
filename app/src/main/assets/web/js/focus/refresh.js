// @ts-check
/* The pill at the end of a bar that has the server look again. */
import { button } from "../dom.js";
import { icon } from "../icons.js";

/** @param {string} label @param {() => void} does */
export function refreshPill(label, does) {
  const pill = button("focus-pill again", "");
  pill.setAttribute("aria-label", label);
  pill.append(icon("again"));
  pill.onclick = () => does();
  return pill;
}
