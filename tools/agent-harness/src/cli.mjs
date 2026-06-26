#!/usr/bin/env node
import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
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
  },
  "anti-fake-success": {
    label: "Anti fake success frontend guard",
    skipBuild: true,
    audit: auditAntiFakeSuccess
  }
};

const antiFakeConfig = {
  scanDirs: [
    "frontend/src/components/workspaces",
    "frontend/src/views",
    "frontend/src/stores"
  ],
  scanFiles: [
    "frontend/src/api/services.ts",
    "frontend/src/types.ts"
  ],
  focusFiles: [
    "frontend/src/components/workspaces/CatalogWorkspace.vue",
    "frontend/src/components/workspaces/AiWorkspace.vue",
    "frontend/src/components/workspaces/OpsWorkspace.vue",
    "frontend/src/components/workspaces/PharmacyWorkspace.vue",
    "frontend/src/components/workspaces/BillingWorkspace.vue",
    "frontend/src/components/workspaces/CashierRegistration.vue",
    "frontend/src/components/workspaces/DoctorQueue.vue",
    "frontend/src/components/workspaces/DoctorRecord.vue",
    "frontend/src/components/workspaces/DoctorOrder.vue",
    "frontend/src/components/workspaces/DoctorPrescription.vue",
    "frontend/src/components/workspaces/DoctorResults.vue",
    "frontend/src/components/workspaces/TechWorkspace.vue",
    "frontend/src/components/workspaces/TreatmentWorkspace.vue",
    "frontend/src/components/workspaces/PatientPortal.vue",
    "frontend/src/views/LoginView.vue",
    "frontend/src/views/ShellLayout.vue"
  ],
  successOperationWords: [
    "导入成功",
    "发布成功",
    "生成成功",
    "应用成功",
    "重放成功",
    "跳过成功",
    "发药完成",
    "退药",
    "退款",
    "发票",
    "日结",
    "归档",
    "停用",
    "禁用",
    "绑定",
    "权限"
  ],
  highRiskWords: [
    "知识库",
    "向量",
    "Embedding",
    "embedding",
    "RAG",
    "检索",
    "Prompt",
    "prompt",
    "发布",
    "回滚",
    "AI 排班",
    "排班",
    "replay",
    "Replay",
    "重放",
    "skip",
    "Skip",
    "跳过",
    "支付",
    "退款",
    "发票",
    "日结",
    "发药",
    "退药",
    "归档",
    "权限",
    "账号绑定",
    "停用",
    "禁用"
  ],
  mockWords: [
    "mock",
    "Mock",
    "demo only",
    "fake",
    "Fake",
    "sample",
    "Sample",
    "示例数据",
    "模拟成功",
    "本地生成",
    "TODO",
    "暂不开放"
  ],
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

function listFiles(dir, extensions) {
  const absolute = resolve(ROOT, dir);
  if (!existsSync(absolute)) return [];
  const entries = readdirSync(absolute)
    .map((name) => resolve(absolute, name))
    .filter((path) => statSync(path).isFile())
    .filter((path) => extensions.some((extension) => path.endsWith(extension)));
  return entries.map((path) => relative(ROOT, path).replaceAll("\\", "/"));
}

function unique(values) {
  return [...new Set(values)];
}

function antiFakeTargetFiles() {
  const dirFiles = antiFakeConfig.scanDirs.flatMap((dir) => listFiles(dir, [".vue", ".ts"]));
  const files = unique([...dirFiles, ...antiFakeConfig.scanFiles, ...antiFakeConfig.focusFiles]);
  return files.filter((file) => existsSync(resolve(ROOT, file)));
}

function splitLines(text) {
  return text.split(/\r?\n/);
}

function contextFor(lines, lineNumber, radius = 30) {
  const start = Math.max(0, lineNumber - radius - 1);
  const end = Math.min(lines.length, lineNumber + radius);
  return {
    startLine: start + 1,
    text: lines.slice(start, end).join("\n"),
    snippet: lines[lineNumber - 1]?.trim() || ""
  };
}

function hasAny(text, words) {
  return words.some((word) => text.includes(word));
}

function hasDangerousAction(text) {
  return /删除|停用|禁用|跳过|重放|发布|回滚|应用排班|退款|退费|退药|归档/.test(text)
    || /\b(?:delete|disable|skip|replay|publish|rollback|refund|archive)\b/i.test(text);
}

function hasOperationApiCall(line) {
  return /(?:save|create|update|delete|disable|archive|publish|rollback|refund|return|dispense|prepare|confirm|invoice|settlement|pay|call|accept|generate|apply|replay|skip|check)/i.test(line)
    || hasAny(line, antiFakeConfig.successOperationWords)
    || hasAny(line, antiFakeConfig.highRiskWords);
}

function isSuccessCall(line) {
  return line.includes("ElMessage.success")
    || line.includes("message.success")
    || /(^|[^\w.])success\s*\(/.test(line);
}

function hasApiEvidence(text) {
  return /\bawait\b[\s\S]{0,220}\b(?:[A-Za-z0-9_$]+Api|workflow|request|store)\b/.test(text)
    || /\brequest\s*(?:<[^>]+>)?\s*\(/.test(text)
    || /\bawait\s+this\.run\s*\(/.test(text)
    || /\bawait\s+this\.[A-Za-z0-9_$]+\s*\(/.test(text)
    || /\bawait\s+[A-Za-z0-9_$.]+(?:refresh|load|fetch|save|create|update|delete|disable|archive|publish|rollback|refund|return|dispense|prepare|check|submit|apply|replay|skip)[A-Za-z0-9_$]*\s*\(/i.test(text);
}

function hasRefreshEvidence(text) {
  return /\bawait\s+(?:refresh|load|fetch)[A-Za-z0-9_$]*\s*\(/i.test(text)
    || /\bawait\s+workflow\.(?:refresh|load|fetch)[A-Za-z0-9_$]*\s*\(/i.test(text)
    || /\bawait\s+this\.(?:refresh|load|fetch)[A-Za-z0-9_$]*\s*\(/i.test(text);
}

function hasErrorEvidence(text) {
  return /\btry\s*\{/.test(text)
    || /\bcatch\s*(?:\(|\{)/.test(text)
    || /\.catch\s*\(/.test(text)
    || /ElMessage\.error|message\.error/.test(text)
    || /\bthrow new Error\b/.test(text)
    || /\basync\s+run\s*<[^>]*>\s*\([^)]*success/.test(text)
    || /\b(?:workflow|this)\.run\s*\(/.test(text)
    || /\brequest\s*(?:<[^>]+>)?\s*\(/.test(text);
}

function hasBackendValidationEvidence(text) {
  return /\bif\s*\([^)]*(?:\.id|\.status|success|code|ok|result|data)\b/.test(text)
    || /\bthrow new Error\b/.test(text)
    || /\bcheck[A-Za-z0-9_$]*\s*\(/.test(text);
}

function hasNotReadyEvidence(text) {
  return /ElMessage\.(?:warning|error)|message\.(?:warning|error)|disabled|暂不开放|未开放|未接入|未就绪|开发中|return\s*;/.test(text);
}

function hasConfirmationEvidence(text) {
  return /ElMessageBox\.confirm|confirm\s*\(|确认弹窗|二次确认|reason|Reason|remark|remarks|备注|原因/.test(text);
}

function hasFakeAsyncEvidence(text) {
  return /setTimeout\s*\([\s\S]{0,260}(?:ElMessage\.success|message\.success|success\s*\()/.test(text)
    || /Promise\.resolve\s*\([\s\S]{0,260}(?:ElMessage\.success|message\.success|success\s*\()/.test(text)
    || /(?:Math\.random|Date\.now)\s*\([\s\S]{0,360}(?:ElMessage\.success|message\.success|success\s*\()/.test(text)
    || /(?:\.push\s*\(|\+\+|--|\bcount\s*[+\-]?=|\btotal\s*[+\-]?=)[\s\S]{0,360}(?:ElMessage\.success|message\.success|success\s*\()/.test(text);
}

function lineFinding({ status = "warn", severity = "P1", area, name, filePath, line, evidence, suggestion }) {
  return {
    status,
    severity,
    area,
    name,
    filePath,
    line,
    evidence,
    suggestion
  };
}

function scanSuccessHandlers(file, text) {
  const lines = splitLines(text);
  const findings = [];
  for (let index = 0; index < lines.length; index += 1) {
    const line = lines[index];
    if (!isSuccessCall(line)) continue;
    const lineNumber = index + 1;
    const context = contextFor(lines, lineNumber, 35);
    const apiEvidence = hasApiEvidence(context.text);
    const refreshEvidence = hasRefreshEvidence(context.text);
    const errorEvidence = hasErrorEvidence(context.text);
    const validationEvidence = hasBackendValidationEvidence(context.text);
    const notReadyEvidence = hasNotReadyEvidence(context.text);
    const highRisk = hasAny(context.text, antiFakeConfig.highRiskWords) || hasAny(line, antiFakeConfig.successOperationWords);
    const fakeAsync = hasFakeAsyncEvidence(context.text);

    if (fakeAsync && !apiEvidence) {
      findings.push(lineFinding({
        status: "fail",
        severity: "P0",
        area: "fake-async",
        name: "Success appears after fake async or local-only mutation",
        filePath: file,
        line: lineNumber,
        evidence: context.snippet,
        suggestion: "Replace local simulation with a real API command, or mark the capability disabled/not ready without success feedback."
      }));
      continue;
    }

    if (!apiEvidence && !notReadyEvidence) {
      findings.push(lineFinding({
        status: highRisk ? "fail" : "warn",
        severity: highRisk ? "P0" : "P1",
        area: "success-handler",
        name: highRisk ? "High-risk success lacks real API evidence" : "Success message has weak backend evidence",
        filePath: file,
        line: lineNumber,
        evidence: context.snippet,
        suggestion: "Keep success feedback behind an awaited API/workflow command and refresh or validate the returned backend state."
      }));
      continue;
    }

    if (apiEvidence && !errorEvidence) {
      findings.push(lineFinding({
        status: "warn",
        severity: "P1",
        area: "error-handling",
        name: "API-backed success has weak error handling evidence",
        filePath: file,
        line: lineNumber,
        evidence: context.snippet,
        suggestion: "Wrap the handler in try/catch, use the store run/request error path, or show ElMessage.error on failure."
      }));
      continue;
    }

    if (highRisk && apiEvidence && !refreshEvidence && !validationEvidence) {
      findings.push(lineFinding({
        status: "warn",
        severity: "P1",
        area: "state-validation",
        name: "High-risk success should refresh or validate backend state",
        filePath: file,
        line: lineNumber,
        evidence: context.snippet,
        suggestion: "After the API command, refresh the affected list/detail or check the returned backend status before success feedback."
      }));
    }
  }
  return findings;
}

function scanMockBusinessResults(file, text) {
  const lines = splitLines(text);
  const findings = [];
  for (let index = 0; index < lines.length; index += 1) {
    const line = lines[index];
    if (!hasAny(line, antiFakeConfig.mockWords)) continue;
    if (/disabled|:disabled/.test(line) && /暂不开放|未开放/.test(line)) continue;
    const lineNumber = index + 1;
    const context = contextFor(lines, lineNumber, 25);
    const operationalPath = isSuccessCall(context.text)
      || (/mock|Mock|demo only|fake|Fake|示例数据|模拟成功|本地生成|TODO/.test(line)
        && /@click|async function|const\s+[A-Za-z0-9_$]+\s*=\s*async|await\b/.test(context.text));
    if (!operationalPath) continue;
    const highRisk = hasAny(context.text, antiFakeConfig.highRiskWords);
    findings.push(lineFinding({
      status: highRisk ? "fail" : "warn",
      severity: highRisk ? "P0" : "P1",
      area: "mock-business-result",
      name: highRisk ? "Mock or TODO appears in high-risk operation path" : "Mock/demo wording appears in operation path",
      filePath: file,
      line: lineNumber,
      evidence: context.snippet,
      suggestion: "Do not present mock/demo/local data as a real business result; disable the action or route it to the real API."
    }));
  }
  return findings;
}

function scanDangerousActions(file, text) {
  const lines = splitLines(text);
  const findings = [];
  for (let index = 0; index < lines.length; index += 1) {
    const line = lines[index];
    if (!hasDangerousAction(line)) continue;
    if (/^\s*(?:[A-Z_]+:|[A-Za-z0-9_$]+:|return\b|<el-option|<el-tag|\{ prop:|title=|empty-text=)/.test(line)) continue;
    if (/disabled|:disabled/.test(line) && !/@click/.test(line)) continue;
    const lineNumber = index + 1;
    const context = contextFor(lines, lineNumber, 22);
    const looksActionable = /@click|async function|function\s+|const\s+[A-Za-z0-9_$]+\s*=\s*async|ElMessage\.success|message\.success/.test(line);
    if (!looksActionable) continue;
    if (hasConfirmationEvidence(context.text)) continue;
    findings.push(lineFinding({
      status: "warn",
      severity: "P1",
      area: "dangerous-confirmation",
      name: "Dangerous operation has weak confirmation evidence",
      filePath: file,
      line: lineNumber,
      evidence: context.snippet,
      suggestion: "Add ElMessageBox.confirm, a reason/remark input, or another explicit second confirmation before the command."
    }));
  }
  return findings;
}

function scanApiErrorHandling(file, text) {
  if (!file.includes("/stores/") && !file.includes("/workspaces/") && !file.includes("/views/")) return [];
  const lines = splitLines(text);
  const findings = [];
  for (let index = 0; index < lines.length; index += 1) {
    const line = lines[index];
    if (!/\bawait\b/.test(line) || !/(Api|api|workflow|request|store)\b/.test(line)) continue;
    const lineNumber = index + 1;
    const context = contextFor(lines, lineNumber, 20);
    if (!hasOperationApiCall(line)) continue;
    const commandLike = isSuccessCall(context.text)
      || hasAny(context.text, antiFakeConfig.successOperationWords)
      || hasDangerousAction(context.text);
    if (!commandLike) continue;
    if (hasErrorEvidence(context.text)) continue;
    findings.push(lineFinding({
      status: "warn",
      severity: "P1",
      area: "error-handling",
      name: "API call has weak local error handling evidence",
      filePath: file,
      line: lineNumber,
      evidence: context.snippet,
      suggestion: "Use try/catch, `.catch`, the shared store run helper, or a request/store error path that surfaces failure to the user."
    }));
  }
  return findings;
}

function scanAdminInformationArchitecture(file, text) {
  const findings = [];
  const lines = splitLines(text);
  const addIfFound = (pattern, area, name, suggestion, severity = "P1") => {
    const index = lines.findIndex((line) => pattern.test(line));
    if (index === -1) return;
    findings.push(lineFinding({
      status: severity === "P0" ? "fail" : "warn",
      severity,
      area,
      name,
      filePath: file,
      line: index + 1,
      evidence: lines[index].trim(),
      suggestion
    }));
  };

  if (file.endsWith("ShellLayout.vue") || file.endsWith("LoginView.vue")) {
    addIfFound(/执行岗位/, "admin-information-architecture", "Admin entry contains meaningless execution-role wording", "Rename or remove the empty execution-role entry so administrators land on real management capabilities.");
    addIfFound(/全流程总览/, "admin-information-architecture", "Admin default page appears to be full-process overview", "Route administrators to concrete catalog, AI, ops, account, or permission management instead of a generic full-flow overview.");
  }

  if (file.endsWith("OpsWorkspace.vue")) {
    addIfFound(/JSON\.stringify|<pre|payload|raw/i, "admin-information-architecture", "Ops workspace may expose raw payload instead of reviewed fields", "Render important event fields as columns/descriptions, reserving raw payload for an expandable debug detail.");
  }

  return findings;
}

function auditAntiFakeSuccess() {
  const files = antiFakeTargetFiles();
  const checks = [
    lineFinding({
      status: files.length > 0 ? "pass" : "fail",
      severity: "P0",
      area: "scope",
      name: "Frontend anti-fake-success scan scope is available",
      filePath: "frontend/src",
      evidence: `${files.length} files selected`,
      suggestion: "Keep workspaces, views, stores, API services, and shared types in the scan scope."
    })
  ];

  for (const file of files) {
    const source = readProjectFile(file);
    if (!source.exists) continue;
    checks.push(...scanSuccessHandlers(file, source.text));
    checks.push(...scanMockBusinessResults(file, source.text));
    checks.push(...scanDangerousActions(file, source.text));
    checks.push(...scanApiErrorHandling(file, source.text));
    checks.push(...scanAdminInformationArchitecture(file, source.text));
  }

  if (checks.length === 1) {
    checks.push(lineFinding({
      status: "pass",
      severity: "P1",
      area: "findings",
      name: "No obvious fake success findings detected",
      filePath: "frontend/src",
      evidence: "all selected files scanned",
      suggestion: "Continue running this harness after role workflow changes."
    }));
  }

  const summary = {
    module: "anti-fake-success",
    label: modules["anti-fake-success"].label,
    root: ROOT,
    total: checks.length,
    pass: checks.filter((check) => check.status === "pass").length,
    warn: checks.filter((check) => check.status === "warn").length,
    fail: checks.filter((check) => check.status === "fail").length
  };
  return { summary, checks };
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
  if (mod.audit) return mod.audit();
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
  lines.push("| Status | Severity | Area | Check | Evidence | File | Suggestion |");
  lines.push("|---|---:|---|---|---|---|---|");
  for (const check of result.checks) {
    const fileDisplay = check.filePath
      ? `${relative(ROOT, resolve(ROOT, check.filePath)).replaceAll("\\", "/")}${check.line ? `:${check.line}` : ""}`
      : "";
    lines.push(
      `| ${check.status} | ${check.severity} | ${check.area} | ${escapeCell(check.name)} | ${escapeCell(check.evidence)} | \`${escapeCell(fileDisplay)}\` | ${escapeCell(check.suggestion || "")} |`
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

    const mod = modules[args.module];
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
      if (!args.skipBuild && !mod?.skipBuild) process.exit(runFrontendBuild());
    }
    if (args.strict && hasFailure) process.exit(1);
  } catch (error) {
    console.error(error.message);
    process.exit(1);
  }
}

main();
