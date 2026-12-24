// @ts-check

/**
 * A rounded rectangle's path. Drawn by hand because `roundRect` is missing in
 * browsers this page still runs in.
 * @param {CanvasRenderingContext2D} ctx
 * @param {number} x @param {number} y @param {number} w @param {number} h @param {number} r
 */
export function roundRectPath(ctx, x, y, w, h, r) {
  const rr = Math.min(r, w / 2, h / 2);
  ctx.beginPath();
  ctx.moveTo(x + rr, y);
  ctx.arcTo(x + w, y, x + w, y + h, rr);
  ctx.arcTo(x + w, y + h, x, y + h, rr);
  ctx.arcTo(x, y + h, x, y, rr);
  ctx.arcTo(x, y, x + w, y, rr);
  ctx.closePath();
}

/**
 * A picture filling a box, cropped from its middle rather than letterboxed.
 * @param {CanvasRenderingContext2D} ctx
 * @param {HTMLImageElement} img
 * @param {number} dx @param {number} dy @param {number} dw @param {number} dh
 */
export function drawCover(ctx, img, dx, dy, dw, dh) {
  const wide = img.width / img.height > dw / dh;
  const sw = wide ? img.height * (dw / dh) : img.width;
  const sh = wide ? img.height : img.width / (dw / dh);
  ctx.drawImage(img, (img.width - sw) / 2, (img.height - sh) / 2, sw, sh, dx, dy, dw, dh);
}

/**
 * The cover blown up and softened: drawn 24 pixels wide and scaled back up.
 * `ctx.filter` would blur it, but not in every browser this page runs in.
 * @param {CanvasRenderingContext2D} ctx
 * @param {HTMLImageElement} img
 * @param {number} w @param {number} h
 */
export function drawSoftened(ctx, img, w, h) {
  const small = document.createElement("canvas");
  small.width = 24;
  small.height = Math.max(1, Math.round(24 * (h / w)));
  const smallCtx = small.getContext("2d");
  if (!smallCtx) return;
  drawCover(smallCtx, img, 0, 0, small.width, small.height);
  const before = ctx.imageSmoothingEnabled;
  ctx.imageSmoothingEnabled = true;
  // Past every edge: an enlarged picture's outermost pixels are its least soft.
  const over = Math.round(w * 0.06);
  ctx.drawImage(small, -over, -over, w + over * 2, h + over * 2);
  ctx.imageSmoothingEnabled = before;
}

/**
 * @param {string | null | undefined} src
 * @returns {Promise<HTMLImageElement | null>} null when there is none or it fails
 */
export function loadImage(src) {
  if (!src) return Promise.resolve(null);
  return new Promise((resolve) => {
    const img = new Image();
    img.crossOrigin = "anonymous";
    img.onload = () => resolve(img);
    img.onerror = () => resolve(null);
    img.src = src;
  });
}
