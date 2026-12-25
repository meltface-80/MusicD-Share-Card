// @ts-check
/* The library's Focus: Discover's genres and years, how many albums are of each, and when they were saved. */
import { errEl } from "../dom.js";
import { errorText, getJson } from "../net.js";
import { spinnerHtml } from "../stage.js";
import { closeSheet, openSheet } from "../sheet.js";
import { element } from "../tiles.js";
import { SAVED, everything } from "../focus/choices.js";
import { bindForm, formHtml } from "../focus/form.js";
import { toChooseFrom } from "../focus/kept.js";
import { currentView, sameView, setView } from "./view.js";

/** @typedef {{ counts: Record<string, number>, note: string, more: boolean, have: number, signIn?: boolean }} Counted */

const COUNTS = "/api/spotify/library/genres";

const current = () => currentView("albums").focus;
const set = (/** @type {import("./view.js").Focus} */ focus) => setView("albums", { ...currentView("albums"), focus });

/** @param {() => void} show draw the albums with the focus as it now is */
export async function openFocus(show) {
  const before = currentView("albums");
  const body = element(`<div class="focus-body">${spinnerHtml("Reading your library…")}</div>`);
  const signal = openSheet("Focus", body);
  signal.addEventListener("abort", () => {
    if (!sameView(before, currentView("albums"))) show();
  });
  let all;
  /** @type {Counted} */
  let counted;
  try {
    [all, counted] = await Promise.all([toChooseFrom(), getJson(COUNTS, { signal })]);
  } catch (e) {
    if (signal.aborted) return;
    closeSheet();
    errEl.textContent = errorText(e);
    return;
  }
  if (signal.aborted) return;
  // The wall behind it says what to do about that.
  if (counted.signIn) closeSheet();
  else await count(signal, body, draw(body, all), counted);
}

/** @param {HTMLElement} body @param {{ genres: import("../focus/choices.js").Genre[], decades: number[] }} all */
function draw(body, { genres, decades }) {
  body.innerHTML = '<p class="set-note" id="focus-left" role="status"></p>' +
    '<div class="saved-in"><span>Saved in the last</span>' +
    SAVED.map(([days, said]) => `<button class="focus-chip" data-saved="${days}">${said}</button>`).join("") + "</div>" +
    formHtml(genres, decades) +
    '<div class="focus-foot"><div class="set-buttons"><button id="focus-clear">Clear all</button>' +
    '<button class="primary" id="focus-show">Show albums</button></div></div>';
  const chips = /** @type {NodeListOf<HTMLElement>} */ (body.querySelectorAll("[data-saved]"));
  const painted = () => {
    for (const chip of chips) {
      const isOn = Number(chip.dataset.saved) === current().saved;
      chip.classList.toggle("on", isOn);
      chip.setAttribute("aria-pressed", String(isOn));
    }
  };
  const form = bindForm(body, genres, { current, set, painted });
  for (const chip of chips) {
    chip.onclick = () => {
      const days = Number(chip.dataset.saved);
      set({ ...current(), saved: current().saved === days ? 0 : days });
      form.paint();
    };
  }
  const [clear, show] = /** @type {NodeListOf<HTMLElement>} */ (body.querySelectorAll(".focus-foot button"));
  clear.onclick = () => {
    set(everything());
    closeSheet();
  };
  show.onclick = () => closeSheet();
  return form;
}

/**
 * Says how many there are of each, and goes on while the server is still finding out.
 * @param {AbortSignal} signal @param {HTMLElement} body @param {ReturnType<typeof bindForm>} form @param {Counted} counted
 */
async function count(signal, body, form, counted) {
  const note = /** @type {HTMLElement} */ (body.querySelector("#focus-left"));
  for (let now = counted; ;) {
    form.count(now.counts);
    note.textContent = [now.note, now.more && now.note ? "You can choose already." : ""].filter(Boolean).join(" ");
    if (!now.more) return;
    try {
      now = await getJson(`${COUNTS}?have=${now.have}`, { signal });
    } catch {
      note.textContent = "";
      return;
    }
    if (signal.aborted) return;
  }
}
