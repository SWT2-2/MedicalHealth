import { spawnSync } from "node:child_process";
import { existsProjectFile, readProjectFile, readMany, ROOT } from "./projectFiles.mjs";
import { makeFinding } from "./report.mjs";

export function runTextChecks(moduleConfig) {
  const files = moduleConfig.files || {};
  const findings = [];
  for (const check of moduleConfig.checks || []) {
    const targets = readTargets(files[check.file] || check.file);
    const existingText = targets.map((target) => target.text).join("\n");
    const missingAll = (check.all || []).filter((needle) => !existingText.includes(needle));
    const hasAny = !check.any || check.any.some((needle) => existingText.includes(needle));
    const missingFile = targets.some((target) => !target.exists);
    const passed = !missingFile && !missingAll.length && hasAny;
    findings.push(makeFinding({
      severity: check.severity || "P1",
      status: passed ? "pass" : undefined,
      area: check.area || "module",
      name: check.name,
      filePath: targets.map((target) => target.path).join(", "),
      evidence: passed ? "expected evidence found" : missingFile ? "configured file missing" : missingAll.length ? `missing: ${missingAll.join(", ")}` : "none of the expected alternatives were found",
      suggestion: check.suggestion || "Reconnect this layer or update the module rule if the contract intentionally changed."
    }));
  }
  return findings;
}

function readTargets(target) {
  if (!target) return [];
  if (Array.isArray(target)) return readMany(target);
  return [readProjectFile(target)];
}

export function runFrontendBuild() {
  if (!existsProjectFile("frontend/package.json")) {
    return { status: 0, stdout: "", stderr: "frontend/package.json not found; build skipped" };
  }
  return spawnSync("npm", ["run", "build"], {
    cwd: `${ROOT}/frontend`,
    encoding: "utf8",
    shell: process.platform === "win32"
  });
}
