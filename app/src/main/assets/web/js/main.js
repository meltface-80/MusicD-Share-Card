// @ts-check
import { backBtn, refresh, settingsBtn, stage, tabCard, tabLibrary, tabNew, zoneSel } from "./dom.js";
import { state } from "./state.js";
import { checkGrant } from "./grant.js";
import { again, load, showNow } from "./playing.js";
import { noteFaults } from "./log.js";
import { showNewMusic } from "./discover.js";
import { showLibrary } from "./library/screen.js";
import { offerLibrary } from "./library/tab.js";
import { startBar } from "./now/bar.js";
import { showRecord } from "./record.js";
import { showSettings } from "./settings/menu.js";
import { checkForUpdate } from "./update-bar.js";

noteFaults();

// Every listener names what it passes on: handed over bare, a function that
// takes an argument would be given the event.
refresh.addEventListener("click", () => again(true));
backBtn.addEventListener("click", () => showNow(null));
settingsBtn.addEventListener("click", () => showSettings());
tabCard.addEventListener("click", () => load(false));
tabNew.addEventListener("click", () => showNewMusic(false));
tabLibrary.addEventListener("click", () => showLibrary(false));
zoneSel.addEventListener("change", () => {
  state.pickerUsed = true;
  again(false);
});
startBar(() => showNow(wayBack()));

/** From Now playing to the screen the bar was tapped on. */
function wayBack() {
  const { record } = state;
  if (record) return () => showRecord(record.pick);
  if (tabNew.classList.contains("on")) return () => showNewMusic(false);
  if (tabLibrary.classList.contains("on")) return () => showLibrary(false);
  return () => showSettings();
}

// iOS ignores the viewport's user-scalable. These fire for a pinch alone; a
// touchstart that did this would take the long press with it, and that is how
// an iPhone copies the card.
for (const type of ["gesturestart", "gesturechange", "gestureend"]) {
  document.addEventListener(type, (e) => e.preventDefault(), { passive: false });
}

// Called by the Android app when somebody comes back from a Settings screen
// this page sent them to, and at no other time.
/** @type {any} */ (window).shareCardReturned = () => {
  if (stage.querySelector(".grant")) checkGrant(false);
};

offerLibrary();
load(false).then(checkForUpdate);
