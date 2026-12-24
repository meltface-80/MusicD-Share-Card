// @ts-check
/*
 * Which app this device's links open in. Kept in the browser and not on the
 * server: it is about one phone or tablet, not about the house.
 */
import { linksEl } from "./dom.js";
import { state } from "./state.js";
import { canOpenRoon } from "./shell.js";
import { recall, remember } from "./storage.js";

/** The names of the chosen apps, the first choice first. */
const APPS_KEY = "sharecard.preferredService";

/** Each gets a button on a record, and there is room for two. */
const MOST_APPS = 2;

/** Where a suggestion goes until somebody chooses: the one service that is always there. */
const DEFAULT_SERVICE = "spotify";

/** How long a chip is held to choose its service. */
const HOLD_MS = 500;

/** The apps Discover opens a record in. None while nobody has chosen. @returns {string[]} */
export function musicApps() {
  return recall(APPS_KEY).split(",").filter((app) => app && (app !== "roon" || canOpenRoon()));
}

/** The service a suggestion links to. Roon has no link to give one. */
export function preferredService() {
  return musicApps().find((app) => app !== "roon") || DEFAULT_SERVICE;
}

/** Forget a choice that is no longer among the apps offered. @param {string[]} offered */
export function keepOffered(offered) {
  const apps = musicApps();
  const kept = apps.filter((app) => offered.includes(app));
  if (kept.length < apps.length) remember(APPS_KEY, kept.join(","));
}

/** Choose an app, or leave it off again. @param {string} app @returns {boolean} false when two are chosen already */
export function toggleApp(app) {
  const apps = musicApps();
  const chosen = apps.includes(app);
  if (!chosen && apps.length >= MOST_APPS) return false;
  remember(APPS_KEY, (chosen ? apps.filter((a) => a !== app) : [...apps, app]).join(","));
  return true;
}

/**
 * Put a service first. One chosen already changes places with the other; a new one
 * takes the place of the service suggestions went to.
 * @param {string} service @returns {boolean} whether that changed where suggestions go
 */
export function preferService(service) {
  const was = preferredService();
  const apps = musicApps();
  const leaves = apps.includes(service) ? service : was;
  remember(APPS_KEY, [service, ...apps.filter((a) => a !== leaves)].join(","));
  markPreferred();
  return service !== was;
}

/**
 * Tick the chosen services on a record from Discover. Under the card, tick the one
 * suggestions go to, or the default when that one is not under this record.
 */
export function markPreferred() {
  const chosen = preferredService();
  /** @type {HTMLElement[]} */
  const chips = [...linksEl.querySelectorAll("a")].filter((a) => a.dataset.service);
  const shown = chips.some((c) => c.dataset.service === chosen);
  const ticked = state.record ? musicApps() : [shown ? chosen : DEFAULT_SERVICE];
  for (const chip of chips) {
    const on = ticked.includes(chip.dataset.service || "");
    chip.classList.toggle("preferred", on);
    chip.setAttribute("aria-pressed", String(on));
  }
}

/**
 * Hold a service's chip to make it this device's own. A tap still opens it, and
 * the tap at the end of a hold does not.
 * @param {HTMLElement} chip @param {() => void} choose
 */
export function holdToPrefer(chip, choose) {
  /** @type {ReturnType<typeof setTimeout> | undefined} */
  let timer;
  let chosen = false;
  const cancel = () => clearTimeout(timer);
  const start = () => {
    chosen = false;
    cancel();
    timer = setTimeout(() => {
      chosen = true;
      choose();
    }, HOLD_MS);
  };
  chip.addEventListener("touchstart", start, { passive: true });
  for (const end of ["touchmove", "touchend", "touchcancel"]) {
    chip.addEventListener(end, cancel, { passive: true });
  }
  chip.addEventListener("click", (e) => {
    if (chosen) e.preventDefault();
    chosen = false;
  });
  // A mouse has no hold; its other button does the same.
  chip.addEventListener("contextmenu", (e) => {
    e.preventDefault();
    choose();
  });
}
