// @ts-check
/*
 * Which app this device's links open in. Kept in the browser and not on the
 * server: it is about one phone or tablet, not about the house.
 */
import { linksEl } from "./dom.js";
import { state } from "./state.js";
import { canOpenRoon } from "./shell.js";

const SERVICE_KEY = "sharecard.preferredService";
const ROON_KEY = "sharecard.discoverInRoon";

/** Where a suggestion goes until somebody chooses. */
const DEFAULT_SERVICE = "qobuz";

/** How long a chip is held to choose its service. */
const HOLD_MS = 500;

/**
 * For a private window, where storage throws: the choice then lasts as long as
 * the page does.
 * @type {Record<string, string>}
 */
const held = {};

/** @param {string} key */
function recall(key) {
  if (key in held) return held[key];
  try {
    return localStorage.getItem(key) || "";
  } catch {
    return "";
  }
}

/** @param {string} key @param {string} value */
function remember(key, value) {
  held[key] = value;
  try {
    if (value) localStorage.setItem(key, value);
    else localStorage.removeItem(key);
  } catch {
    // Kept in `held` for this visit.
  }
}

/** The service a suggestion links to. */
export function preferredService() {
  return recall(SERVICE_KEY) || DEFAULT_SERVICE;
}

/** The app Discover opens a record in, or "" while nobody has chosen one. */
export function discoverApp() {
  return canOpenRoon() && recall(ROON_KEY) ? "roon" : recall(SERVICE_KEY);
}

export function preferRoon() {
  remember(ROON_KEY, "1");
}

/** @param {string} service @returns {boolean} whether that changed where suggestions go */
export function preferService(service) {
  const was = preferredService();
  remember(ROON_KEY, "");
  remember(SERVICE_KEY, service);
  markPreferred();
  return service !== was;
}

/** Tick the chosen service's chip, or the default's when the chosen one is not under this record. */
export function markPreferred() {
  const chosen = state.record ? discoverApp() : preferredService();
  /** @type {HTMLElement[]} */
  const chips = [...linksEl.querySelectorAll("a")].filter((a) => a.dataset.service);
  const shown = chips.some((c) => c.dataset.service === chosen);
  const ticked = shown || state.record ? chosen : DEFAULT_SERVICE;
  for (const chip of chips) {
    const on = chip.dataset.service === ticked;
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
