// @ts-check
/* The bar over the foot row: what is on, wherever somebody is, and the way to Now playing. */
import { escapeHtml, miniEl } from "../dom.js";
import { inWords, isRecord, on, whenChanged } from "./on.js";
import { playerButton, pressButton, volumeButton } from "./buttons.js";
import { meter } from "./meter.js";

/** @param {() => void} open what a tap on the record does */
export function startBar(open) {
  const record = document.createElement("button");
  record.className = "mini-open";
  record.onclick = () => open();
  const row = document.createElement("div");
  row.className = "mini-row";
  miniEl.replaceChildren(meter(), row);
  const draw = () => {
    miniEl.classList.toggle("quiet", !on.controls);
    drawRecord(record);
    const parts = [pressButton("play", "pause"), record, on.controls && playerButton(), volumeButton()];
    row.replaceChildren(...parts.filter((part) => part !== null));
  };
  whenChanged(draw);
  draw();
}

/** @param {HTMLElement} record */
function drawRecord(record) {
  const { playing } = on;
  const { title, sub, room, art } = isRecord(playing) ? ofRecord() : ofNothing(playing);
  const html = (art ? `<img src="${escapeHtml(art)}" alt="">` : "") +
    `<span class="mini-text">${room && `<span class="mini-room">${escapeHtml(room)}</span>`}` +
    `<b>${escapeHtml(title)}</b><span>${escapeHtml(sub)}</span></span>`;
  // Left as it is while it says the same, or the cover would be loaded again with every press.
  if (record.dataset.html === html) return;
  record.dataset.html = html;
  record.innerHTML = html;
  record.setAttribute("aria-label", isRecord(playing) ? `${title}, ${sub}. Open Now playing` : title);
}

function ofRecord() {
  const { title, artist, album, room } = inWords();
  return { title, sub: [artist, album].filter((s) => s && s !== title).join(" · "), room, art: on.playing.art || "" };
}

/** @param {any} playing */
function ofNothing(playing) {
  const [title, sub] = !playing ? ["Looking for what’s playing…", ""]
    : playing.grant ? ["What this phone plays is not seen yet", "Tap for what to do"]
    : playing.choose ? ["Several rooms are playing", "Tap to choose one"]
      : ["Nothing is playing", "Tap to look again"];
  return { title, sub, room: "", art: "" };
}
