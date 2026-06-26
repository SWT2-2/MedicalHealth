import { lineNumberForIndex, readProjectFile } from "./projectFiles.mjs";

export function extractFrontendApis(filePath = "frontend/src/api/services.ts") {
  const source = readProjectFile(filePath);
  if (!source.exists) return [];
  const apis = [];
  const exportPattern = /export\s+const\s+([A-Za-z0-9_$]+)\s*=\s*\{/g;
  let exportMatch;
  while ((exportMatch = exportPattern.exec(source.text))) {
    const client = exportMatch[1];
    const objectStart = source.text.indexOf("{", exportMatch.index);
    const objectEnd = findMatchingBrace(source.text, objectStart);
    if (objectEnd < 0) continue;
    const body = source.text.slice(objectStart + 1, objectEnd);
    const methodPattern = /(^|\n)\s*([A-Za-z0-9_$]+)\s*\([^)]*\)\s*\{/g;
    let methodMatch;
    while ((methodMatch = methodPattern.exec(body))) {
      const methodName = methodMatch[2];
      const methodStart = objectStart + 1 + methodMatch.index + methodMatch[0].lastIndexOf("{");
      const methodEnd = findMatchingBrace(source.text, methodStart);
      if (methodEnd < 0 || methodEnd > objectEnd) continue;
      const methodBody = source.text.slice(methodStart, methodEnd + 1);
      const httpMethod = methodBody.match(/method\s*:\s*["']([A-Z]+)["']/)?.[1] || "GET";
      const path = methodBody.match(/url\s*:\s*(`[^`]+`|"[^"]+"|'[^']+')/)?.[1] || "";
      apis.push({
        client,
        methodName,
        httpMethod,
        path: stripQuotes(path),
        filePath,
        line: lineNumberForIndex(source.text, methodStart),
        raw: methodBody
      });
    }
    exportPattern.lastIndex = objectEnd + 1;
  }
  return apis;
}

function findMatchingBrace(text, openIndex) {
  let depth = 0;
  let quote = "";
  let escaped = false;
  for (let index = openIndex; index < text.length; index += 1) {
    const char = text[index];
    if (quote) {
      if (escaped) escaped = false;
      else if (char === "\\") escaped = true;
      else if (char === quote) quote = "";
      continue;
    }
    if (char === "\"" || char === "'" || char === "`") {
      quote = char;
      continue;
    }
    if (char === "{") depth += 1;
    if (char === "}") {
      depth -= 1;
      if (depth === 0) return index;
    }
  }
  return -1;
}

function stripQuotes(value) {
  if (!value) return "";
  if ((value.startsWith("\"") && value.endsWith("\"")) || (value.startsWith("'") && value.endsWith("'")) || (value.startsWith("`") && value.endsWith("`"))) {
    return value.slice(1, -1);
  }
  return value;
}
