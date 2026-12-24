// @ts-check
import { refresh, settingsBtn, stage, tabCard, tabLibrary, tabNew, zoneSel } from "./dom.js";
import { state } from "./state.js";
import { checkGrant } from "./grant.js";
import { load } from "./playing.js";
import { noteFaults } from "./log.js";
import { showNewMusic } from "./discover.js";
import { showLibrary } from "./library/screen.js";
import { offerLibrary } from "./library/tab.js";
import { showSettings } from "./settings/menu.js";
import { checkForUpdate } from "./update-bar.js";

noteFaults();

// Every listener names what it passes on: handed over bare, a function that
// takes an argument would be given the event.
refresh.addEventListener("click", () => {
  if (tabNew.getAttribute("aria-selected") === "true") showNewMusic(true);
  else if (tabLibrary.getAttribute("aria-selected") === "true") showLibrary(true);
  else load(true);
});
settingsBtn.addEventListener("click", () => showSettings());
tabCard.addEventListener("click", () => load(false));
tabNew.addEventListener("click", () => showNewMusic(false));
tabLibrary.addEventListener("click", () => showLibrary(false));
zoneSel.addEventListener("change", () => {
  state.pickerUsed = true;
  load(false);
});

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
