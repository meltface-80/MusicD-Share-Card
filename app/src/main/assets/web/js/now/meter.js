// @ts-check
/* How far the song is: Mandarin's row of brass segments, and the clock that lights them. */
import { on, place, whenChanged } from "./on.js";
import { turnTo } from "./press.js";
import { isHeld, slider } from "./slider.js";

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
  const bar = slider("Place in the song", (to) => light(one, Number(to), Number(bar.max)),
    (to) => turnTo("seek", to, { atMs: Number(to) }));
  bar.step = "1000";
  const times = document.createElement("div");
  times.className = "seek-times";
  times.innerHTML = "<span></span><span></span>";
  one.append(meter(), bar, times);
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
    const handle = bar.querySelector("input");
    if (handle) {
      if (isHeld(handle)) continue;
      handle.max = String(length);
      handle.value = String(at);
      handle.disabled = !length || !on.controls?.sets.includes("seek");
      handle.setAttribute("aria-valuetext", length ? `${clock(at)} of ${clock(length)}` : "");
    }
    light(bar, at, length);
  }
}

whenChanged(draw);
setInterval(() => {
  if (on.controls?.playing) draw();
}, TICK_MS);
