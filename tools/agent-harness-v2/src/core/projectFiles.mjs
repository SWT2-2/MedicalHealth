import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { dirname, relative, resolve } from "node:path";
import { fileURLToPath } from "node:url";

export const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../../../..");

export function toPosix(path) {
  return path.replaceAll("\\", "/");
}

export function fromRoot(path) {
  return resolve(ROOT, path);
}

export function relativeToRoot(path) {
  return toPosix(relative(ROOT, path));
}

export function existsProjectFile(path) {
  return existsSync(fromRoot(path));
}

export function readProjectFile(path) {
  const absolute = fromRoot(path);
  if (!existsSync(absolute)) return { path, absolute, exists: false, text: "" };
  return { path, absolute, exists: true, text: readFileSync(absolute, "utf8") };
}

export function readMany(paths) {
  return paths.flatMap((path) => {
    if (Array.isArray(path)) return readMany(path);
    return [readProjectFile(path)];
  });
}

export function listFiles(dir, extensions = []) {
  const absolute = fromRoot(dir);
  if (!existsSync(absolute)) return [];
  const result = [];
  function walk(current) {
    for (const entry of readdirSync(current)) {
      const absoluteEntry = resolve(current, entry);
      const stat = statSync(absoluteEntry);
      if (stat.isDirectory()) walk(absoluteEntry);
      if (stat.isFile() && (!extensions.length || extensions.some((extension) => absoluteEntry.endsWith(extension)))) {
        result.push(relativeToRoot(absoluteEntry));
      }
    }
  }
  walk(absolute);
  return result.sort();
}

export function lineNumberForIndex(text, index) {
  return text.slice(0, index).split(/\r?\n/).length;
}

export function splitLines(text) {
  return text.split(/\r?\n/);
}

export function compactWhitespace(value) {
  return String(value || "").replace(/\s+/g, " ").trim();
}

export function uniqueBy(items, keyFn) {
  const seen = new Set();
  const result = [];
  for (const item of items) {
    const key = keyFn(item);
    if (seen.has(key)) continue;
    seen.add(key);
    result.push(item);
  }
  return result;
}
