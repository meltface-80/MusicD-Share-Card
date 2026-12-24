// @ts-check
/* Adding a record to the end of what is playing, from any link to one. */
import { errEl, relabel } from "./dom.js";
import { errorText, send } from "./net.js";

/**
 * A tap adds the record. One that cannot be added opens the link instead, with the reason said.
 * @param {HTMLAnchorElement} chip
 * @param {{ zone: string, where?: string, album: string, artist: string, uri?: string }} what
 * @param {() => void} [added]
 */
export function queueOnTap(chip, { zone, where, album, artist, uri }, added) {
  const label = chip.textContent || "";
  chip.addEventListener("click", async (event) => {
    event.preventDefault();
    errEl.textContent = "";
    relabel(chip, "Queueing…");
    let why;
    try {
      const answer = await send("/api/queue", { album, artist, zone, uri });
      if (answer.queued) {
        relabel(chip, answer.said || (where ? "Queued in " + where : "Queued"));
        errEl.textContent = answer.partly || "";
        added?.();
        return;
      }
      why = answer.detail || "";
    } catch (e) {
      why = errorText(e);
    }
    relabel(chip, label);
    errEl.textContent = why;
    window.open(chip.href, "_blank", "noopener");
  });
}
