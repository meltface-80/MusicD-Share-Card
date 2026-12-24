// @ts-check
/*
 * What the page remembers while it is open. One object, so a module can change
 * a field another module reads.
 */

/**
 * @typedef {{ uid: string, name: string, source?: string, canQueue?: boolean, enabled?: boolean }} Zone
 * @typedef {{ onDevice: boolean, mayConfigure: boolean, pin: string | null, version: string }} Setup
 * @typedef {{ id: string, name: string, enabled: boolean }} Choice
 * @typedef {{ services: Choice[], reviews: Choice[], zones: Zone[] }} Settings
 * @typedef {{ artist: string, album: string, art?: string, released?: string, why?: string,
 *   heard?: boolean, readAt?: string, readAtName?: string, uri?: string, saved?: boolean }} Pick
 */

export const state = {
  /** Which screen is current. Anything that finishes under an older number is dropped. */
  token: 0,

  /** @type {AbortController | null} the card's own requests, let go when another screen opens */
  requests: null,

  /** @type {{ blob: Blob, album: string, artist: string } | null} the card on screen */
  card: null,

  /** @type {{ pick: Pick, from: import("./record.js").From, extras: import("./extras.js").Extras } | null} the record on screen */
  record: null,

  /** What a source has to say, which outranks any tip of the page's own. */
  notice: "",

  /** Android has not let the app see what this phone is playing. */
  grantNeeded: false,

  /**
   * The picker has been touched on this page. Until then an empty picker means
   * "not chosen yet"; afterwards it means "Whatever's playing".
   */
  pickerUsed: false,

  /** The room a tapped suggestion is queued in, or empty, and whether it can be played there at once. */
  queue: { zone: "", where: "", canPlay: false },

  /** The PIN typed on this page. Every settings screen is redrawn with it still in the field. */
  pin: "",

  /** @type {Setup} */
  setup: { onDevice: false, mayConfigure: false, pin: null, version: "" },

  /** @type {Settings} */
  settings: { services: [], reviews: [], zones: [] }
};
