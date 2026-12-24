// @ts-check
import { state } from "./state.js";

/**
 * @param {string} url
 * @param {RequestInit} [options]
 * @returns {Promise<any>}
 */
export async function getJson(url, options) {
  return answerOf(await fetch(url, { cache: "no-store", ...options }));
}

/**
 * Anything that changes something, carrying the PIN when one was typed.
 * @param {string} url
 * @param {"POST" | "DELETE"} method
 * @param {object | string | Blob} [body] a picture, plain text, or JSON
 */
export async function send(url, method, body) {
  const raw = typeof body === "string" || body instanceof Blob;
  const type = body instanceof Blob ? body.type : raw ? "text/plain" : "application/json";
  return answerOf(await fetch(url + pinParam(), {
    method,
    cache: "no-store",
    headers: body === undefined ? {} : { "Content-Type": type },
    body: raw ? body : JSON.stringify(body)
  }));
}

/** @param {Response} response */
async function answerOf(response) {
  const body = await response.json().catch(() => null);
  if (response.ok && body !== null) return body;
  throw new Error((body && body.error) || `The card server answered ${response.status}.`);
}

/** The PIN off the screen, or the one typed on an earlier one. */
export function pinParam() {
  const field = /** @type {HTMLInputElement | null} */ (document.getElementById("wh-pin"));
  if (field && field.value) state.pin = field.value.trim();
  return state.pin ? "?pin=" + encodeURIComponent(state.pin) : "";
}

/** @param {unknown} e */
export function errorText(e) {
  return e instanceof Error && e.message ? e.message : String(e);
}

/** Whether a request was dropped by the page itself. @param {unknown} e */
export function isAborted(e) {
  return e instanceof Error && e.name === "AbortError";
}
