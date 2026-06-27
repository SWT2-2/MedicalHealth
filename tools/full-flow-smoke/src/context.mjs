import { randomBytes } from "node:crypto";
import { execFileSync } from "node:child_process";

export const STEP_STATUSES = new Set(["pending", "passed", "failed", "skipped", "needs-decision"]);

export function nowIso() {
  return new Date().toISOString();
}

export function createRunId() {
  const date = new Date();
  const pad = (value) => String(value).padStart(2, "0");
  const stamp = [
    date.getFullYear(),
    pad(date.getMonth() + 1),
    pad(date.getDate())
  ].join("") + "-" + [pad(date.getHours()), pad(date.getMinutes()), pad(date.getSeconds())].join("");
  return `wave2-full-flow-${stamp}-${randomBytes(3).toString("hex")}`;
}

export function parseArgs(argv) {
  const args = {
    mode: "mvp",
    reportDir: "reports/full-flow-smoke",
    dryRun: false,
    skipMissingFixture: true,
    failOnSkip: false,
    triage: "optional",
    operator: "agent:codex",
    doctorUser: process.env.SMOKE_DOCTOR_USER || "doctor_demo",
    doctorPassword: process.env.SMOKE_DOCTOR_PASSWORD || process.env.SMOKE_DEFAULT_PASSWORD || "password",
    labUser: process.env.SMOKE_LAB_USER || "lab_doctor_demo",
    labPassword: process.env.SMOKE_LAB_PASSWORD || process.env.SMOKE_DEFAULT_PASSWORD || "password",
    examUser: process.env.SMOKE_EXAM_USER || "exam_doctor_demo",
    examPassword: process.env.SMOKE_EXAM_PASSWORD || process.env.SMOKE_DEFAULT_PASSWORD || "password",
    pharmacyUser: process.env.SMOKE_PHARMACY_USER || "pharmacy_demo",
    pharmacyPassword: process.env.SMOKE_PHARMACY_PASSWORD || process.env.SMOKE_DEFAULT_PASSWORD || "password",
    treatmentUser: process.env.SMOKE_TREATMENT_USER || "treatment_demo",
    treatmentPassword: process.env.SMOKE_TREATMENT_PASSWORD || process.env.SMOKE_DEFAULT_PASSWORD || "password",
    patientPassword: process.env.SMOKE_PATIENT_PASSWORD || process.env.SMOKE_DEFAULT_PASSWORD || "password"
  };

  for (let index = 0; index < argv.length; index += 1) {
    const token = argv[index];
    if (token === "--dry-run") {
      args.dryRun = true;
    } else if (token === "--skip-missing-fixture") {
      args.skipMissingFixture = true;
    } else if (token === "--no-skip-missing-fixture") {
      args.skipMissingFixture = false;
    } else if (token === "--fail-on-skip") {
      args.failOnSkip = true;
    } else if (token.startsWith("--")) {
      const key = token.slice(2).replace(/-([a-z])/g, (_, char) => char.toUpperCase());
      const value = argv[index + 1];
      if (!value || value.startsWith("--")) {
        throw new Error(`Missing value for ${token}`);
      }
      args[key] = value;
      index += 1;
    } else {
      throw new Error(`Unknown argument: ${token}`);
    }
  }

  args.runId = args.runId || createRunId();
  if (!["mvp", "extended"].includes(args.mode)) {
    throw new Error(`Unsupported --mode ${args.mode}; expected mvp or extended`);
  }
  if (!["optional", "skip", "required"].includes(args.triage)) {
    throw new Error("--triage must be optional, skip, or required");
  }
  if (!args.gateway && !process.env.GATEWAY_BASE_URL) {
    throw new Error("Missing --gateway or GATEWAY_BASE_URL. Confirm real Compose port before a runtime run.");
  }
  args.gateway = normalizeBaseUrl(args.gateway || process.env.GATEWAY_BASE_URL);
  args.frontend = normalizeBaseUrl(args.frontend || process.env.FRONTEND_BASE_URL || "http://localhost:5173");
  return args;
}

export function normalizeBaseUrl(value) {
  return String(value || "").replace(/\/+$/, "");
}

export function endpointFromUrl(url) {
  const parsed = new URL(url);
  return {
    url,
    port: Number(parsed.port || (parsed.protocol === "https:" ? 443 : 80))
  };
}

export function getGitInfo(worktree) {
  const runGit = (...args) => execFileSync("git", args, { cwd: worktree, encoding: "utf8" }).trim();
  const branch = runGit("branch", "--show-current");
  const commit = runGit("rev-parse", "--short", "HEAD");
  const dirty = runGit("status", "--short").length > 0;
  return { branch, commit, worktree, dirty };
}

export function createContext(args, worktree) {
  const suffix = args.runId.replace(/[^0-9a-zA-Z]/g, "").slice(-10);
  return {
    args,
    runId: args.runId,
    startedAt: nowIso(),
    gatewayBaseUrl: args.gateway,
    frontendBaseUrl: args.frontend,
    git: getGitInfo(worktree),
    tokens: {},
    ids: {
      chargeBillIds: []
    },
    cleanup: [],
    patient: {
      phone: `139${suffix.slice(-8).padStart(8, "0")}`,
      password: args.patientPassword,
      realName: `E2E_${suffix}_patient`,
      idDocumentNo: createChineseCitizenId(suffix)
    }
  };
}

function createChineseCitizenId(seed) {
  const digits = String(seed).replace(/\D/g, "").padStart(10, "0").slice(-10);
  const sequence = digits.slice(-3).padStart(3, "1");
  const body = `11010119900101${sequence}`;
  const weights = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2];
  const checks = ["1", "0", "X", "9", "8", "7", "6", "5", "4", "3", "2"];
  const sum = body.split("").reduce((total, char, index) => total + Number(char) * weights[index], 0);
  return `${body}${checks[sum % 11]}`;
}

export function makeStep(order, stepId, name, domain, overrides = {}) {
  const status = overrides.status || "pending";
  if (!STEP_STATUSES.has(status)) {
    throw new Error(`Invalid step status ${status}`);
  }
  return {
    order,
    stepId,
    name,
    domain,
    status,
    evidence: {
      requestSummary: { method: "N/A", path: "N/A", principal: "smoke" },
      responseKeyFields: { httpStatus: 0, businessCode: null, fields: {} },
      businessIds: [],
      downstreamObservableState: [],
      logsHint: { service: domain, traceId: null, hint: "No runtime request executed yet" }
    },
    ...overrides
  };
}

export function summarizeSteps(steps) {
  const passedSteps = steps.filter((step) => step.status === "passed").length;
  const failedSteps = steps.filter((step) => step.status === "failed").length;
  const skippedSteps = steps.filter((step) => step.status === "skipped").length;
  const needsDecisionSteps = steps.filter((step) => step.status === "needs-decision").length;
  const pendingSteps = steps.filter((step) => step.status === "pending").length;
  const firstFailure = steps.find((step) => step.status === "failed");
  const firstDecision = steps.find((step) => step.status === "needs-decision");
  return {
    overallStatus: failedSteps > 0 ? "failed" : needsDecisionSteps > 0 || pendingSteps > 0 ? "needs-decision" : "passed",
    passedSteps,
    failedSteps,
    skippedSteps,
    needsDecisionSteps,
    primaryFailureAttribution: firstFailure?.failure?.attribution || firstDecision?.domain || null
  };
}
