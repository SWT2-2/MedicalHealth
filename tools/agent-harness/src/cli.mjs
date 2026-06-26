#!/usr/bin/env node
import { existsSync, readFileSync } from "node:fs";
import { basename, resolve, relative } from "node:path";
import { spawnSync } from "node:child_process";

const ROOT = resolve(new URL("../../..", import.meta.url).pathname);

const modules = {
  pharmacy: {
    label: "Pharmacy role workflow",
    files: {
      menu: "frontend/src/config/menu.ts",
      page: "frontend/src/components/workspaces/PharmacyWorkspace.vue",
      api: "frontend/src/api/services.ts",
      store: "frontend/src/stores/workflow.ts",
      types: "frontend/src/types.ts",
      backendController:
        "backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/controller/PharmacyController.java",
      backendService:
        "backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/application/PharmacyApplicationService.java",
      requirements: "docs/1_requirements.md"
    },
    checks: [
      {
        area: "requirements",
        name: "Requirement mentions pharmacy dispensing responsibility",
        severity: "P0",
        file: "requirements",
        any: ["药房人员需要查看待发药处方", "确认发药", "处理退药", "维护基础药库"]
      },
      {
        area: "menu",
        name: "PHARMACY role has dispense, return, inventory, and transaction entries",
        severity: "P0",
        file: "menu",
        all: ["role: \"PHARMACY\"", "pharmacy-dispense", "pharmacy-return", "pharmacy-inventory", "pharmacy-transactions"]
      },
      {
        area: "menu",
        name: "Pharmacy entries route to the pharmacy workspace kind",
        severity: "P0",
        file: "menu",
        all: ["kind: \"pharmacy-workspace\"", "/app/pharmacy-dispense"]
      },
      {
        area: "backend",
        name: "Backend exposes pharmacy queue and order detail routes",
        severity: "P0",
        file: "backendController",
        all: ["@GetMapping({\"/dispense-orders\", \"/queue\"})", "@GetMapping(\"/dispense-orders/{orderId}\")"]
      },
      {
        area: "backend",
        name: "Backend exposes prepare and dispense commands",
        severity: "P0",
        file: "backendController",
        all: ["@PostMapping(\"/dispense-orders/{orderId}/prepare\")", "@PostMapping(\"/dispense-orders/{orderId}/dispense\")"]
      },
      {
        area: "backend",
        name: "Backend exposes return and inventory management routes",
        severity: "P1",
        file: "backendController",
        all: [
          "@PostMapping(\"/dispense-orders/{orderId}/returns\")",
          "@GetMapping(\"/dispense-orders/{orderId}/returns\")",
          "@GetMapping(\"/inventory\")",
          "@PostMapping(\"/inventory\")",
          "@PutMapping(\"/inventory/{inventoryId}\")",
          "@PostMapping(\"/inventory/{inventoryId}/disable\")"
        ]
      },
      {
        area: "api",
        name: "Frontend pharmacy API covers P0 routes",
        severity: "P0",
        file: "api",
        all: ["export const pharmacyApi", "orders()", "prepare(id", "dispense(id", "returnOrder(id", "inventory()"]
      },
      {
        area: "api",
        name: "Frontend pharmacy API covers detail, return list, and inventory mutation routes",
        severity: "P1",
        file: "api",
        all: ["dispense-orders/${id}", "listReturns", "createInventory", "updateInventory", "disableInventory"]
      },
      {
        area: "types",
        name: "Frontend has typed dispense order model",
        severity: "P0",
        file: "types",
        all: ["export interface DispenseOrder", "prescriptionId", "patientName", "status"]
      },
      {
        area: "types",
        name: "Frontend has typed pharmacy inventory and return models",
        severity: "P1",
        file: "types",
        all: ["PharmacyInventory", "PharmacyReturn"]
      },
      {
        area: "store",
        name: "Store loads pharmacy queue and performs dispense command",
        severity: "P0",
        file: "store",
        all: ["async refreshPharmacy()", "pharmacyApi.orders()", "async dispenseSelected()", "pharmacyApi.prepare", "pharmacyApi.dispense"]
      },
      {
        area: "store",
        name: "Store refreshes pharmacy data after command execution",
        severity: "P0",
        file: "store",
        all: ["await this.refreshPharmacy();", "药房发药完成"]
      },
      {
        area: "page",
        name: "Workspace imports real pharmacy API and workflow store",
        severity: "P0",
        file: "page",
        all: ["import { pharmacyApi }", "useWorkflowStore", "onMounted(refresh)"]
      },
      {
        area: "page",
        name: "Workspace exposes visible controls for refresh, dispense, return, and inventory",
        severity: "P0",
        file: "page",
        all: ["@click=\"refresh\"", "@click=\"workflow.dispenseSelected()\"", "@click=\"returnFirst\"", "pageKey.includes('inventory')"]
      },
      {
        area: "page",
        name: "Workspace provides explicit loading and error UI",
        severity: "P1",
        file: "page",
        all: ["v-loading", "error", "ElMessage.error"]
      },
      {
        area: "page",
        name: "Workspace supports selecting a specific order before dispensing or returning",
        severity: "P1",
        file: "page",
        all: ["@row-click", "selectedDispenseOrder", "current-row-key"]
      }
    ]
  }
};

function usage(exitCode = 0) {
  const moduleNames = Object.keys(modules).join(", ");
  console.log(`MedicalHealth agent harness

Usage:
  node tools/agent-harness/src/cli.mjs list
  node tools/agent-harness/src/cli.mjs guard --task <task-name> [--mode single|parallel]
  node tools/agent-harness/src/cli.mjs audit --module <name> [--format markdown|json] [--strict]
  node tools/agent-harness/src/cli.mjs verify --module <name> [--skip-build] [--fail-on-warn]

Modules: ${moduleNames}
`);
  process.exit(exitCode);
}

function parseArgs(argv) {
  const args = { command: argv[2], format: "markdown", strict: false, skipBuild: false, failOnWarn: false, mode: "single" };
  for (let index = 3; index < argv.length; index += 1) {
    const arg = argv[index];
    if (arg === "--module") args.module = argv[++index];
    else if (arg === "--task") args.task = argv[++index];
    else if (arg === "--mode") args.mode = argv[++index];
    else if (arg === "--format") args.format = argv[++index];
    else if (arg === "--strict") args.strict = true;
    else if (arg === "--skip-build") args.skipBuild = true;
    else if (arg === "--fail-on-warn") args.failOnWarn = true;
    else if (arg === "--help" || arg === "-h") usage(0);
    else throw new Error(`Unknown argument: ${arg}`);
  }
  return args;
}

function runGit(args) {
  const result = spawnSync("git", args, {
    cwd: ROOT,
    encoding: "utf8"
  });
  if (result.status !== 0) {
    throw new Error(`git ${args.join(" ")} failed: ${result.stderr.trim() || result.stdout.trim()}`);
  }
  return result.stdout.trim();
}

function guard(task, mode) {
  if (!task) throw new Error("--task is required for guard");
  if (!["single", "parallel"].includes(mode)) throw new Error("--mode must be single or parallel");

  const branch = runGit(["branch", "--show-current"]);
  const root = runGit(["rev-parse", "--show-toplevel"]);
  const status = runGit(["status", "--short"]);
  const expectedBranch = task.startsWith("meilingluo/") ? task : `meilingluo/${task}`;
  const failures = [];
  const warnings = [];

  if (!branch) failures.push("detached HEAD is not allowed for workflow repair tasks");
  if (branch === "main" || branch === "meilingluo-fix") {
    failures.push(`current branch '${branch}' is protected; create a feature branch first`);
  }
  if (branch && !branch.startsWith("meilingluo/")) {
    failures.push(`current branch '${branch}' does not match meilingluo/<task>`);
  }
  if (branch && branch !== expectedBranch) {
    warnings.push(`expected branch '${expectedBranch}', current branch is '${branch}'`);
  }
  if (mode === "parallel" && basename(root).toLowerCase() === "swt2-2-medicalhealth") {
    failures.push("parallel mode requires a separate git worktree; do not develop in the main SWT2-2-MedicalHealth directory");
  }
  if (status) {
    warnings.push("working tree is not clean; make sure existing changes belong to this task before editing");
  }

  console.log(`# Workflow guard`);
  console.log("");
  console.log(`Mode: ${mode}`);
  console.log(`Task: ${task}`);
  console.log(`Root: \`${root}\``);
  console.log(`Branch: \`${branch || "(detached)"}\``);
  console.log(`Expected branch: \`${expectedBranch}\``);
  console.log(`Status: ${status ? "dirty" : "clean"}`);
  if (warnings.length) {
    console.log("");
    console.log("Warnings:");
    for (const warning of warnings) console.log(`- ${warning}`);
  }
  if (failures.length) {
    console.error("");
    console.error("Failures:");
    for (const failure of failures) console.error(`- ${failure}`);
    return 1;
  }
  console.log("");
  console.log("Guard passed.");
  return 0;
}

function readProjectFile(path) {
  const absolute = resolve(ROOT, path);
  if (!existsSync(absolute)) return { path, absolute, text: "", exists: false };
  return { path, absolute, text: readFileSync(absolute, "utf8"), exists: true };
}

function includesAll(text, needles) {
  return needles.every((needle) => text.includes(needle));
}

function includesAny(text, needles) {
  return needles.some((needle) => text.includes(needle));
}

function evaluateCheck(mod, check, fileMap) {
  const target = fileMap[check.file];
  if (!target || !target.exists) {
    return {
      ...check,
      status: check.severity === "P0" ? "fail" : "warn",
      evidence: "file missing",
      filePath: target?.path || mod.files[check.file] || check.file
    };
  }

  const allOk = check.all ? includesAll(target.text, check.all) : true;
  const anyOk = check.any ? includesAny(target.text, check.any) : true;
  const ok = allOk && anyOk;
  return {
    ...check,
    status: ok ? "pass" : check.severity === "P0" ? "fail" : "warn",
    evidence: ok ? "expected evidence found" : missingEvidence(target.text, check),
    filePath: target.path
  };
}

function missingEvidence(text, check) {
  const missing = [];
  if (check.all) missing.push(...check.all.filter((needle) => !text.includes(needle)));
  if (check.any && !includesAny(text, check.any)) missing.push(`one of: ${check.any.join(" | ")}`);
  return missing.length ? `missing ${missing.join("; ")}` : "weak evidence";
}

function audit(moduleName) {
  const mod = modules[moduleName];
  if (!mod) throw new Error(`Unknown module '${moduleName}'. Use list to inspect modules.`);
  const fileMap = Object.fromEntries(
    Object.entries(mod.files).map(([key, path]) => [key, readProjectFile(path)])
  );
  const checks = mod.checks.map((check) => evaluateCheck(mod, check, fileMap));
  const summary = {
    module: moduleName,
    label: mod.label,
    root: ROOT,
    total: checks.length,
    pass: checks.filter((check) => check.status === "pass").length,
    warn: checks.filter((check) => check.status === "warn").length,
    fail: checks.filter((check) => check.status === "fail").length
  };
  return { summary, checks };
}

function markdownReport(result) {
  const lines = [];
  lines.push(`# ${result.summary.label} audit`);
  lines.push("");
  lines.push(`Root: \`${result.summary.root}\``);
  lines.push(`Summary: ${result.summary.pass} pass, ${result.summary.warn} warn, ${result.summary.fail} fail, ${result.summary.total} total.`);
  lines.push("");
  lines.push("| Status | Severity | Area | Check | Evidence | File |");
  lines.push("|---|---:|---|---|---|---|");
  for (const check of result.checks) {
    lines.push(
      `| ${check.status} | ${check.severity} | ${check.area} | ${escapeCell(check.name)} | ${escapeCell(check.evidence)} | \`${escapeCell(relative(ROOT, resolve(ROOT, check.filePath || ""))) || check.filePath}\` |`
    );
  }
  lines.push("");
  if (result.summary.fail > 0) {
    lines.push("P0 failures should be fixed before asking for manual testing.");
  } else if (result.summary.warn > 0) {
    lines.push("No P0 failures found. Review warnings for P1 coverage and weak interaction evidence.");
  } else {
    lines.push("All checks passed.");
  }
  return lines.join("\n");
}

function escapeCell(value) {
  return String(value ?? "").replaceAll("|", "\\|").replaceAll("\n", " ");
}

function isSupportedNodeVersion(versionText) {
  const version = versionText.split(".").map((part) => Number(part));
  return version[0] > 22
    || (version[0] === 22 && version[1] >= 12)
    || (version[0] === 20 && version[1] >= 19);
}

function shellQuote(value) {
  return `'${String(value).replaceAll("'", "'\\''")}'`;
}

function runFrontendBuild() {
  if (!isSupportedNodeVersion(process.versions.node)) {
    const nvmScript = resolve(process.env.HOME || "", ".nvm/nvm.sh");
    if (existsSync(nvmScript)) {
      console.error(`Active Node.js ${process.versions.node} is too old for Vite; retrying frontend build through nvm default Node.`);
      const frontendDir = resolve(ROOT, "frontend");
      const command = [
        `source ${shellQuote(nvmScript)}`,
        "nvm use --silent default",
        "node -e \"const v=process.versions.node.split('.').map(Number); if (!((v[0]>22)||(v[0]===22&&v[1]>=12)||(v[0]===20&&v[1]>=19))) process.exit(42); console.log('Using Node.js ' + process.versions.node);\"",
        `cd ${shellQuote(frontendDir)}`,
        "npm run build"
      ].join(" && ");
      const result = spawnSync("bash", ["-lc", command], { stdio: "inherit" });
      if (result.status === 42) {
        console.error("nvm default Node is still unsupported. Use Node.js 20.19+ or 22.12+.");
      }
      return result.status ?? 1;
    }
    console.error(
      `Frontend build preflight failed: Node.js ${process.versions.node} is active, but this frontend Vite version requires Node.js 20.19+ or 22.12+.`
    );
    console.error("Install or activate a compatible Node.js runtime, or rerun verify with --skip-build when only auditing static workflow coverage.");
    return 1;
  }
  const result = spawnSync("npm", ["run", "build"], {
    cwd: resolve(ROOT, "frontend"),
    stdio: "inherit",
    shell: process.platform === "win32"
  });
  return result.status ?? 1;
}

function main() {
  let args;
  try {
    args = parseArgs(process.argv);
    if (!args.command) usage(1);
    if (args.command === "list") {
      for (const [name, mod] of Object.entries(modules)) console.log(`${name}\t${mod.label}`);
      return;
    }
    if (args.command === "guard") {
      process.exit(guard(args.task, args.mode));
    }
    if (!["audit", "verify"].includes(args.command)) usage(1);
    if (!args.module) throw new Error("--module is required");

    const result = audit(args.module);
    if (args.format === "json") console.log(JSON.stringify(result, null, 2));
    else if (args.format === "markdown") console.log(markdownReport(result));
    else throw new Error(`Unsupported format: ${args.format}`);

    const hasFailure = result.summary.fail > 0;
    const hasWarning = result.summary.warn > 0;
    if (args.command === "verify") {
      if (hasFailure) process.exit(1);
      if (hasWarning && args.failOnWarn) {
        console.error("Verification failed because --fail-on-warn was set and warnings remain.");
        process.exit(1);
      }
      if (hasWarning) {
        console.error("Verification passed with warnings. Treat this as P0-safe, not full role closure.");
      }
      if (!args.skipBuild) process.exit(runFrontendBuild());
    }
    if (args.strict && hasFailure) process.exit(1);
  } catch (error) {
    console.error(error.message);
    process.exit(1);
  }
}

main();
