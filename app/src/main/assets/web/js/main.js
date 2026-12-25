// @ts-check
import { backBtn, refresh, settingsBtn, stage, tabCard, tabHome, tabLibrary, tabNew, tabSearch, zoneSel } from "./dom.js";
import { state } from "./state.js";
import { checkGrant } from "./grant.js";
import { again, goBack, load, showNow } from "./playing.js";
import { noteFaults } from "./log.js";
import { showNewMusic } from "./discover.js";
import { showHome } from "./home/screen.js";
import { openShelf, showLibrary } from "./library/screen.js";
import { hasPlayer, offerLibrary } from "./library/tab.js";
import { lookByItself } from "./now/again.js";
import { startBar } from "./now/bar.js";
import { follow, look } from "./now/follow.js";
import { keyPressed } from "./now/keys.js";
import { showRecord } from "./record.js";
import { openSearch, showSearch } from "./search/screen.js";
import { showSettings } from "./settings/menu.js";
import { makeRoomForKeys } from "./typing.js";
import { checkForUpdate } from "./update-bar.js";

noteFaults();

// Every listener names what it passes on: handed over bare, a function that
// takes an argument would be given the event.
refresh.addEventListener("click", () => again(true));
backBtn.addEventListener("click", () => goBack());
settingsBtn.addEventListener("click", () => showSettings());
tabHome.addEventListener("click", () => goHome());
tabCard.addEventListener("click", () => load(false));
tabNew.addEventListener("click", () => showNewMusic(false));
tabLibrary.addEventListener("click", () => openShelf("albums"));
tabSearch.addEventListener("click", () => openSearch(wayBack()));
zoneSel.addEventListener("change", () => {
  state.pickerUsed = true;
  again(false);
});
startBar(() => showNow(wayBack()));
lookByItself();
makeRoomForKeys();

/** Home afresh, with the bar under it asking what is on. */
function goHome() {
  showHome(true);
  follow();
  return look();
}

/** To the screen that is up now, from Now playing or from Search. */
function wayBack() {
  const { record } = state;
  if (record) return () => showRecord(record.pick, record.from);
  if (tabHome.classList.contains("on")) return () => showHome(false);
  if (tabNew.classList.contains("on")) return () => showNewMusic(false);
  if (tabLibrary.classList.contains("on")) return () => showLibrary(false);
  if (tabSearch.classList.contains("on")) return () => showSearch();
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
// And with each press of a volume key, which Android goes on to do its own with.
/** @type {any} */ (window).shareCardTurned = () => {
  keyPressed();
};

offerLibrary().then(() => {
  // Spotify was let go of since, and there is no Home without it.
  if (!hasPlayer() && tabHome.classList.contains("on")) load(false);
});
(hasPlayer() ? goHome() : load(false)).then(checkForUpdate);
