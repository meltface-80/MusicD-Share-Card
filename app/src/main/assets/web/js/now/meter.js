// @ts-check
/* How far the song is: Mandarin's row of brass segments, and the clock that lights them. */
import { on, place, whenChanged } from "./on.js";
import { turnTo } from "./press.js";

const TICK_MS = 1000;

/** @param {number} ms */
export function clock(ms) {
  const s = Math.floor(ms / 1000);
  const two = (/** @type {number} */ n) => String(n).padStart(2, "0");
  const [h, m] = [Math.floor(s / 3600), Math.floor(s / 60) % 60];
  return h ? `${h}:${two(m)}:${two(s % 60)}` : `${m}:${two(s % 60)}`;
}

export function meter() {
  const one = document.createElement("div");
  one.className = "meter";
  one.append(document.createElement("i"));
  return one;
}

/** The same with the times under it, and a finger can move it. */
export function seekBar() {
  const one = document.createElement("div");
  one.className = "seek";
  const slider = document.createElement("input");
  slider.type = "range";
  slider.step = "1000";
  slider.setAttribute("aria-label", "Place in the song");
  const times = document.createElement("div");
  times.className = "seek-times";
  times.innerHTML = "<span></span><span></span>";
  slider.oninput = () => {
    slider.dataset.held = "1";
    light(one, Number(slider.value), Number(slider.max));
  };
  slider.onchange = () => {
    delete slider.dataset.held;
    turnTo("seek", slider.value, { atMs: Number(slider.value) });
  };
  one.append(meter(), slider, times);
  return one;
}

/** @param {Element} bar @param {number} at @param {number} length */
function light(bar, at, length) {
  const lit = /** @type {HTMLElement | null} */ (bar.querySelector(".meter > i"));
  if (lit) lit.style.width = `${(length ? at / length : 0) * 100}%`;
  const [gone, all] = bar.querySelectorAll(".seek-times span");
  if (!gone) return;
  gone.textContent = length ? clock(at) : "";
  all.textContent = length ? clock(length) : "";
}

function draw() {
  const { at, length } = place() || { at: 0, length: 0 };
  for (const bar of document.querySelectorAll(".mini, .seek")) {
    const slider = bar.querySelector("input");
    // Somebody has hold of it.
    if (slider?.dataset.held) continue;
    if (slider) {
      slider.max = String(length);
      slider.value = String(at);
      slider.disabled = !length || !on.controls?.sets.includes("seek");
      slider.setAttribute("aria-valuetext", length ? `${clock(at)} of ${clock(length)}` : "");
    }
    light(bar, at, length);
  }
}

whenChanged(draw);
setInterval(() => {
  if (on.controls?.playing) draw();
}, TICK_MS);

/** Out of a hundred, on whatever Spotify plays on. */
export function volumeSlider() {
  const row = document.createElement("div");
  row.className = "loud";
  const slider = document.createElement("input");
  slider.type = "range";
  slider.max = "100";
  slider.value = String(on.controls?.volume ?? 0);
  slider.setAttribute("aria-label", "Volume");
  const said = document.createElement("span");
  const say = () => {
    said.textContent = slider.value;
  };
  say();
  slider.oninput = say;
  slider.onchange = () => turnTo("volume", slider.value, { volume: Number(slider.value) });
  row.append(slider, said);
  return row;
}
