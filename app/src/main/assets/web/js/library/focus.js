// @ts-check
/* The library's Focus: Discover's genres and years, how many albums are of each, and when they were saved. */
import { bind, errEl, stage } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson } from "../net.js";
import { claimStage, panel, selectScreen, spinner } from "../stage.js";
import { SAVED, everything } from "../focus/choices.js";
import { bindForm, formHtml } from "../focus/form.js";
import { toChooseFrom } from "../focus/kept.js";
import { currentView, setView } from "./view.js";

/** @typedef {{ counts: Record<string, number>, note: string, more: boolean, have: number, signIn?: boolean }} Counted */

const COUNTS = "/api/spotify/library/genres";

const current = () => currentView("albums").focus;
const set = (/** @type {import("./view.js").Focus} */ focus) => setView("albums", { ...currentView("albums"), focus });

/** @param {() => void} show go back to the albums with the focus as it now is */
export async function showLibraryFocus(show) {
  const mine = claimStage();
  selectScreen("library");
  spinner("Reading your library…");
  let all;
  /** @type {Counted} */
  let counted;
  try {
    [all, counted] = await Promise.all([toChooseFrom(), getJson(COUNTS)]);
  } catch (e) {
    if (mine !== state.token) return;
    show();
    errEl.textContent = errorText(e);
    return;
  }
  if (mine !== state.token) return;
  if (counted.signIn) return show();
  const form = draw(all, show);
  await count(state.token, form, counted);
}

/** @param {{ genres: import("../focus/choices.js").Genre[], decades: number[] }} all @param {() => void} show */
function draw({ genres, decades }, show) {
  panel(
    '<h2 class="set-title">Focus</h2>',
    '<p class="set-note" id="focus-left" role="status"></p>',
    '<div class="saved-in"><span>Saved in the last</span>' +
      SAVED.map(([days, said]) => `<button class="focus-chip" data-saved="${days}">${said}</button>`).join("") + "</div>",
    formHtml(genres, decades),
    '<div class="focus-foot"><div class="set-buttons"><button class="primary" id="focus-show">Show albums</button>' +
      '<button id="focus-clear">Clear</button></div></div>'
  );
  const chips = /** @type {NodeListOf<HTMLElement>} */ (stage.querySelectorAll("[data-saved]"));
  const painted = () => {
    for (const chip of chips) {
      const isOn = Number(chip.dataset.saved) === current().saved;
      chip.classList.toggle("on", isOn);
      chip.setAttribute("aria-pressed", String(isOn));
    }
  };
  const form = bindForm(genres, { current, set, painted });
  for (const chip of chips) {
    chip.onclick = () => {
      const days = Number(chip.dataset.saved);
      set({ ...current(), saved: current().saved === days ? 0 : days });
      form.paint();
    };
  }
  bind("focus-show", show);
  bind("focus-clear", () => {
    set(everything());
    form.paint();
  });
  return form;
}

/** Says how many there are of each, and goes on while the server is still finding out. @param {number} mine @param {ReturnType<typeof bindForm>} form @param {Counted} counted */
async function count(mine, form, counted) {
  const note = /** @type {HTMLElement} */ (stage.querySelector("#focus-left"));
  state.requests = new AbortController();
  const { signal } = state.requests;
  for (let now = counted; ;) {
    form.count(now.counts);
    note.textContent = [now.note, now.more && now.note ? "You can choose already." : ""].filter(Boolean).join(" ");
    if (!now.more) return;
    try {
      now = await getJson(`${COUNTS}?have=${now.have}`, { signal });
    } catch {
      if (mine === state.token) note.textContent = "";
      return;
    }
    if (mine !== state.token) return;
  }
}
