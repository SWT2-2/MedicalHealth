import { lineNumberForIndex, listFiles, readProjectFile, splitLines } from "./projectFiles.mjs";

export function extractStoreActions(storeDirs = ["frontend/src/stores"]) {
  const files = storeDirs.flatMap((dir) => listFiles(dir, [".ts", ".vue"]));
  const actions = [];
  for (const file of files) {
    const source = readProjectFile(file);
    if (!source.exists) continue;
    const calls = [...source.text.matchAll(/\b([A-Za-z0-9_$]+Api)\.([A-Za-z0-9_$]+)\s*\(/g)];
    for (const call of calls) {
      const line = lineNumberForIndex(source.text, call.index);
      const actionName = findEnclosingAction(source.text, call.index);
      actions.push({
        filePath: file,
        line,
        actionName,
        apiClient: call[1],
        apiMethod: call[2],
        call: `${call[1]}.${call[2]}`
      });
    }
  }
  return actions;
}

export function extractVueControls(pageDirs = ["frontend/src/components/workspaces", "frontend/src/views"]) {
  const files = pageDirs.flatMap((dir) => listFiles(dir, [".vue"]));
  const controls = [];
  for (const file of files) {
    const source = readProjectFile(file);
    if (!source.exists) continue;
    controls.push(...extractControlsFromVue(file, source.text));
  }
  return controls;
}

export function extractControlsFromVue(filePath, text) {
  const lines = splitLines(text);
  const controls = [];
  lines.forEach((line, index) => {
    const evidence = line.trim();
    if (!evidence) return;
    const add = (kind, detail = evidence) => controls.push({
      filePath,
      line: index + 1,
      kind,
      detail,
      apiCalls: callsNear(lines, index, /\b([A-Za-z0-9_$]+Api)\.([A-Za-z0-9_$]+)\s*\(/g),
      actionCalls: callsNear(lines, index, /\b(?:workflow|store|auth|catalog)\.([A-Za-z0-9_$]+)\s*\(/g)
    });
    for (const attr of ["@click", "@submit", "@change", "@row-click", "@selection-change"]) {
      if (line.includes(attr)) add("interaction", evidence);
    }
    if (/<el-form\b|<form\b/.test(line)) add("form");
    if (/<el-table\b/.test(line)) add("table");
    if (/<el-dialog\b|<el-drawer\b/.test(line)) add("dialog");
    if (/v-loading|:loading=/.test(line)) add("loading");
    if (/ElMessage\.(success|error|warning)|<el-alert/.test(line)) add("feedback");
    if (/empty-text=|暂无|空/.test(line)) add("empty-state");
  });
  return controls;
}

function callsNear(lines, index, pattern) {
  const start = Math.max(0, index - 35);
  const end = Math.min(lines.length, index + 36);
  const context = lines.slice(start, end).join("\n");
  return [...context.matchAll(pattern)].map((match) => match[2] ? `${match[1]}.${match[2]}` : match[1]);
}

function findEnclosingAction(text, index) {
  const before = text.slice(Math.max(0, index - 2500), index);
  const candidates = [
    ...before.matchAll(/(?:async\s+)?([A-Za-z0-9_$]+)\s*\([^)]*\)\s*\{/g),
    ...before.matchAll(/const\s+([A-Za-z0-9_$]+)\s*=\s*async\s*\([^)]*\)\s*=>\s*\{/g),
    ...before.matchAll(/function\s+([A-Za-z0-9_$]+)\s*\([^)]*\)\s*\{/g)
  ];
  return candidates.length ? candidates[candidates.length - 1][1] : "(unknown)";
}
