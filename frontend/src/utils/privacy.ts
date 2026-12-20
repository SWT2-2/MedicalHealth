export type SensitiveMaskKind = "phone" | "idDocument";

function maskMiddle(text: string, head: number, tail: number) {
  if (text.length <= head + tail) return "*".repeat(text.length);
  return `${text.slice(0, head)}${"*".repeat(text.length - head - tail)}${text.slice(-tail)}`;
}

/**
 * Masks display-only sensitive values. Empty input stays empty so callers can render their own placeholder.
 */
export function maskSensitiveValue(
  value: string | null | undefined,
  kind: SensitiveMaskKind = "phone"
): string {
  const text = String(value ?? "").trim();
  if (!text) return "";
  if (kind === "idDocument") {
    if (text.length <= 6) return "*".repeat(text.length);
    if (text.length < 15) return maskMiddle(text, 2, 2);
    return maskMiddle(text, 6, 4);
  }
  if (text.length <= 4) return "*".repeat(text.length);
  if (text.length < 8) return maskMiddle(text, 2, 2);
  return maskMiddle(text, 3, 4);
}
