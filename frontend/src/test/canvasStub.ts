import { afterAll, beforeAll, vi } from "vitest";

/**
 * Complete happy-dom 2D canvas context stub.
 *
 * `happy-dom` exposes a real `<canvas>` element but returns `null` from
 * `getContext("2d")`, which breaks every `THREE.CanvasTexture` texture factory
 * (floor tiles, road marks, signage, queue screens, room label sprites…).
 * This module installs a deterministic stub on `HTMLCanvasElement.prototype`
 * for the lifetime of a test file and restores the original implementation in
 * `afterAll`.
 */

interface GradientStub {
  addColorStop: (offset: number, color: string) => void;
}

function createGradientStub(): GradientStub {
  const stops: Array<{ offset: number; color: string }> = [];
  return {
    addColorStop(offset: number, color: string) {
      stops.push({ offset, color });
    }
  };
}

function createContextStub(canvas: HTMLCanvasElement): Record<string, unknown> {
  const noop = () => undefined;
  const context: Record<string, unknown> = {
    canvas,
    // Mutable 2D state properties touched by the texture factories.
    fillStyle: "#000000",
    strokeStyle: "#000000",
    lineWidth: 1,
    lineCap: "butt",
    lineJoin: "miter",
    font: "10px sans-serif",
    textAlign: "start",
    textBaseline: "alphabetic",
    globalAlpha: 1,
    globalCompositeOperation: "source-over",
    imageSmoothingEnabled: true,
    shadowBlur: 0,
    shadowColor: "rgba(0,0,0,0)",
    shadowOffsetX: 0,
    shadowOffsetY: 0,
    fillRect: noop,
    strokeRect: noop,
    clearRect: noop,
    fillText: noop,
    strokeText: noop,
    measureText: (text: string) => ({
      width: String(text ?? "").length * 6,
      actualBoundingBoxAscent: 8,
      actualBoundingBoxDescent: 2,
      actualBoundingBoxLeft: 0,
      actualBoundingBoxRight: String(text ?? "").length * 6
    }),
    createLinearGradient: createGradientStub,
    createRadialGradient: createGradientStub,
    createPattern: () => null,
    beginPath: noop,
    closePath: noop,
    moveTo: noop,
    lineTo: noop,
    bezierCurveTo: noop,
    quadraticCurveTo: noop,
    arc: noop,
    arcTo: noop,
    ellipse: noop,
    rect: noop,
    roundRect: noop,
    fill: noop,
    stroke: noop,
    clip: noop,
    save: noop,
    restore: noop,
    translate: noop,
    scale: noop,
    rotate: noop,
    transform: noop,
    setTransform: noop,
    resetTransform: noop,
    setLineDash: noop,
    getLineDash: () => [],
    drawImage: noop,
    putImageData: noop,
    getImageData: (_x: number, _y: number, w = 1, h = 1) => ({
      data: new Uint8ClampedArray(Math.max(4, w * h * 4)),
      width: w,
      height: h
    }),
    createImageData: (w = 1, h = 1) => ({
      data: new Uint8ClampedArray(Math.max(4, w * h * 4)),
      width: w,
      height: h
    }),
    isPointInPath: () => false,
    getContextAttributes: () => ({ alpha: true })
  };
  return context;
}

const contextCache = new WeakMap<HTMLCanvasElement, Record<string, unknown>>();

export function getCanvas2DContext(canvas: HTMLCanvasElement): Record<string, unknown> {
  const cached = contextCache.get(canvas);
  if (cached) return cached;
  const created = createContextStub(canvas);
  contextCache.set(canvas, created);
  return created;
}

/** Installs the `getContext` spy for the current test file (beforeAll/afterAll). */
export function installCanvasStub(): void {
  beforeAll(() => {
    vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockImplementation(function (
      this: HTMLCanvasElement,
      contextId: string
    ) {
      if (contextId === "2d") return getCanvas2DContext(this) as unknown as CanvasRenderingContext2D;
      // WebGL is intentionally unsupported: components must degrade gracefully.
      return null;
    } as unknown as typeof HTMLCanvasElement.prototype.getContext);
  });

  afterAll(() => {
    vi.restoreAllMocks();
  });
}
