// @ts-check
/* The volume, on whatever Spotify plays on. The keys of this phone turn it as well. */
import { getJson } from "../net.js";
import { openSheet } from "../sheet.js";
import { askControls } from "./ask.js";
import { going, nowOn, on, whenChanged } from "./on.js";
import { turnTo } from "./press.js";

/** The slider goes with the keys for as long as it is open. */
export function openVolume() {
  followKeys(openSheet(`Volume on ${on.controls?.device}`, volumeSlider()));
}

/** Out of a hundred. */
function volumeSlider() {
  const row = document.createElement("div");
  row.className = "loud";
  const slider = document.createElement("input");
  slider.type = "range";
  slider.max = "100";
  slider.setAttribute("aria-label", "Volume");
  slider.oninput = () => {
    slider.dataset.held = "1";
    say(row);
  };
  slider.onchange = () => {
    delete slider.dataset.held;
    turnTo("volume", slider.value, { volume: Number(slider.value) });
  };
  row.append(slider, document.createElement("span"));
  draw(row);
  return row;
}

/** @param {Element} row */
function say(row) {
  /** @type {Element} */ (row.lastElementChild).textContent = /** @type {HTMLInputElement} */ (row.firstElementChild).value;
}

/** @param {Element} row */
function draw(row) {
  const slider = /** @type {HTMLInputElement} */ (row.firstElementChild);
  // Somebody has hold of it, or nobody says how loud it is.
  if (slider.dataset.held || typeof on.controls?.volume !== "number") return;
  slider.value = String(on.controls.volume);
  say(row);
}

whenChanged(() => document.querySelectorAll(".loud").forEach(draw));

/**
 * Android tells of each step while one question waits for it. Where it does not, Spotify is asked
 * once how loud it is by now.
 * @param {AbortSignal} signal
 */
async function followKeys(signal) {
  /** @type {number | null} */
  let have = null;
  let isTold = false;
  try {
    for (let follows = true; follows;) {
      const answer = await getJson("/api/spotify/volume" + (have === null ? "" : "?have=" + have), { signal });
      const isNews = answer.have !== have;
      ({ have, follows } = answer);
      if (isNews && answer.volume !== null) {
        isTold = true;
        if (on.controls) nowOn({ controls: { ...going(on.controls), volume: answer.volume } });
      }
      if (!isTold) {
        isTold = true;
        askControls();
      }
    }
  } catch {
    // Closed, or the server is gone. The slider stays where it is.
  }
}
