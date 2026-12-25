// @ts-check
/** @param {number} ms @returns {Promise<null>} */
export const wait = (ms) => new Promise((resolve) => { setTimeout(() => resolve(null), ms); });
