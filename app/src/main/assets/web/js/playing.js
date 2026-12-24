// @ts-check
/* What is playing: Now playing where Spotify can be steered, the share card, a choice of rooms or a reason. */
import { backBtn, errEl, hintEl, stage, zoneSel } from "./dom.js";
import { state } from "./state.js";
import { errorText, isAborted } from "./net.js";
import { busy, claimStage, clearCardRows, message, selectScreen, spinner } from "./stage.js";
import { buildCard } from "./card-screen.js";
import { drawHint } from "./hint.js";
import { showChooser } from "./chooser.js";
import { showGrant } from "./grant.js";
import { showHome } from "./home/screen.js";
import { hasPlayer } from "./library/tab.js";
import { answers, askControls } from "./now/ask.js";
import { follow, look } from "./now/follow.js";
import { isRecord, on, whenChanged } from "./now/on.js";
import { drawNow } from "./now/screen.js";
import { offerDiagnostics } from "./settings/diagnostics.js";
import { note } from "./log.js";

/** How long the phone's own answer may take before its steps are shown meanwhile. */
const GRANT_WAIT_MS = 1200;

/** The share card is what is on screen or was asked for, and not Now playing. */
let isCard = false;

/** The screen that nothing more is on its way for, and whether it is about a record. */
let done = { mine: 0, hasRecord: false };

/** @param {"now" | "card"} which */
function enter(which) {
  const mine = claimStage();
  isCard = which === "card" || !hasPlayer();
  selectScreen(isCard ? "card" : "now");
  backBtn.classList.toggle("hidden", !hasPlayer());
  return mine;
}

/**
 * Asks what is playing and shows it. What is known already is there meanwhile.
 * @param {boolean} force look for players again rather than trusting the last look
 * @param {"now" | "card"} [which]
 */
export async function load(force, which = "now") {
  const mine = enter(which);
  if (!isCard && isRecord(on.playing)) {
    clearCardRows();
    drawNow(mine);
  } else if (!force || !state.card) {
    // Refresh asks about the card on screen, which stays there until there is something to put in its place.
    clearCardRows();
    spinner("Looking for what’s playing…");
  }
  state.notice = "";
  state.requests = new AbortController();
  busy(true);
  follow();

  /** @type {ReturnType<typeof setTimeout> | undefined} */
  let grantTimer;
  try {
    await answers(force, { signal: state.requests.signal }, (playing) => {
      if (mine !== state.token) return null;
      clearTimeout(grantTimer);
      if (playing.settled === false && playing.grant && !isRecord(playing) && !isRecord(on.playing)) {
        grantTimer = setTimeout(() => { if (mine === state.token) showGrant(false); }, GRANT_WAIT_MS);
      }
      return showAnswer(mine, playing);
    });
  } catch (e) {
    // Somebody went on to another screen, and the bar there still has to say what is on.
    if (!on.playing) look();
    if (mine === state.token && !isAborted(e)) failed(e);
  } finally {
    clearTimeout(grantTimer);
    if (mine === state.token) {
      busy(false);
      done = { mine, hasRecord: isRecord(on.playing) };
    }
  }
}

/** @param {unknown} e */
function failed(e) {
  clearCardRows();
  message("Could not build the card.");
  errEl.textContent = errorText(e);
  note("error", "the card could not be built: " + errorText(e));
}

/** The same question again, about the screen that is up. @param {boolean} force */
export const again = (force) => load(force, isCard ? "card" : "now");

/** Now playing as it is known, without asking anybody. @param {(() => void) | null} back to where it was opened from */
export function showNow(back) {
  if (!hasPlayer() || !isRecord(on.playing)) {
    load(false);
    return;
  }
  const mine = enter("now");
  clearCardRows();
  drawNow(mine, back);
  done = { mine, hasRecord: true };
  if (!on.controls && !on.isAsking) askControls();
}

/** From the card to Now playing, and from what is said when nothing is on to Home. */
export function goBack() {
  if (isCard && isRecord(on.playing)) showNow(null);
  else showHome(false);
}

/** The share card of what is on. */
export async function showCard() {
  const mine = enter("card");
  clearCardRows();
  try {
    await buildCard(mine, on.playing);
  } catch (e) {
    if (mine === state.token) failed(e);
  }
}

// The music stopped, or something was put on. A card stays: it is a picture of what was playing.
whenChanged(() => {
  const isNews = done.mine === state.token && done.hasRecord !== isRecord(on.playing);
  if (!isNews || isCard && done.hasRecord) return;
  done.hasRecord = !done.hasRecord;
  showAnswer(done.mine, on.playing);
});

/** @param {number} mine @param {any} playing */
async function showAnswer(mine, playing) {
  if (isRecord(playing)) {
    if (isCard) return buildCard(mine, playing);
    // Whatever was said while there was nothing goes.
    clearCardRows();
    drawNow(mine);
    return;
  }
  // Nothing yet is not nothing: the next answer may have more to say.
  if (playing.settled === false) return;

  clearCardRows();
  selectScreen("card");
  const notices = (playing.notices || []).join(" ");
  // The server decides when there is a choice to make; the page never counts rooms.
  if (playing.choose) {
    showChooser(playing.rooms || [], (uid) => {
      zoneSel.value = uid;
      again(false);
    });
    state.grantNeeded = !!playing.grant;
    drawHint(notices || "Tap a room to make its card.");
    return;
  }
  if (playing.grant) {
    if (!stage.querySelector(".grant")) showGrant(false);
    hintEl.textContent = notices;
    return;
  }
  message(playing.reason || "Nothing is playing.");
  const noPlayers = !playing.reason || playing.reason.startsWith("No players");
  hintEl.textContent = notices || (noPlayers
    ? "The app cannot see any players. Run the check below to find out why."
    : "Start something playing, then press refresh.");
  if (noPlayers && !notices) offerDiagnostics();
}
