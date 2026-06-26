import { listFiles, readProjectFile, splitLines } from "../core/projectFiles.mjs";
import { makeFinding } from "../core/report.mjs";

const highRiskSuccessWords = [
  "导入成功",
  "发布成功",
  "生成成功",
  "应用成功",
  "重放成功",
  "跳过成功",
  "支付成功",
  "退款成功",
  "退费成功",
  "发药完成",
  "退药",
  "归档成功",
  "禁用成功",
  "停用",
  "权限",
  "绑定"
];

const highRiskActionWords = [
  "导入",
  "发布",
  "生成",
  "应用",
  "重放",
  "跳过",
  "支付",
  "退款",
  "退费",
  "发药",
  "退药",
  "归档",
  "禁用",
  "停用",
  "删除",
  "权限",
  "授权",
  "RAG",
  "向量",
  "Prompt",
  "知识库"
];

const mockWords = ["mock", "Mock", "TODO", "not implemented", "暂不开放", "未接入", "模拟成功", "示例数据", "本地生成", "demo"];

export const antiFakeSuccessModule = {
  name: "antiFakeSuccess",
  label: "Cross-module anti fake success scanner",
  skipBuild: true,
  scanDirs: ["frontend/src/components/workspaces", "frontend/src/views", "frontend/src/stores"],
  scanFiles: ["frontend/src/api/services.ts"]
};

export function scanAntiFakeSuccess({ scope = "frontend", moduleConfig } = {}) {
  const files = targetFiles(scope, moduleConfig);
  const findings = [];
  for (const file of files) {
    const source = readProjectFile(file);
    if (!source.exists) continue;
    findings.push(...scanSuccessHandlers(file, source.text));
    findings.push(...scanDangerousActions(file, source.text));
    findings.push(...scanMockOrPlaceholder(file, source.text));
  }
  return scope === "module" && moduleConfig ? filterModuleFindings(findings, moduleConfig) : findings;
}

function targetFiles(scope, moduleConfig) {
  if (scope === "module" && moduleConfig) {
    const configured = [
      ...asArray(moduleConfig.files?.page),
      ...asArray(moduleConfig.files?.store),
      ...asArray(moduleConfig.files?.api)
    ].filter(Boolean);
    return [...new Set(configured)];
  }
  return [...new Set([
    ...antiFakeSuccessModule.scanDirs.flatMap((dir) => listFiles(dir, [".vue", ".ts"])),
    ...antiFakeSuccessModule.scanFiles
  ])];
}

function scanSuccessHandlers(filePath, text) {
  const lines = splitLines(text);
  const findings = [];
  for (let index = 0; index < lines.length; index += 1) {
    const line = lines[index];
    if (!/ElMessage\.success|message\.success|\bsuccess\s*\(/.test(line)) continue;
    const context = contextFor(lines, index, 35);
    const apiEvidence = hasApiEvidence(context.text);
    const fakeAsync = /setTimeout\s*\(|Promise\.resolve\s*\(|Math\.random\s*\(|Date\.now\s*\(/.test(context.text);
    const refresh = /\bawait\s+(?:refresh|load|fetch)[A-Za-z0-9_$]*\s*\(|\bawait\s+(?:workflow|this)\.(?:refresh|load|fetch)[A-Za-z0-9_$]*\s*\(/i.test(context.text);
    const errorHandling = /\btry\s*\{|\bcatch\s*(?:\(|\{)|\.catch\s*\(|ElMessage\.error|request\s*\(/.test(context.text);
    const highRisk = containsAny(context.text, highRiskSuccessWords) || containsAny(context.text, highRiskActionWords);

    if (fakeAsync && !apiEvidence) {
      findings.push(makeFinding({
        severity: "P0",
        area: "P0 likely fake success",
        name: "Success appears after local fake async evidence",
        filePath,
        line: index + 1,
        evidence: line.trim(),
        suggestion: "Replace local simulation with an awaited API/store command, or mark the feature unavailable."
      }));
      continue;
    }

    if (!apiEvidence) {
      findings.push(makeFinding({
        severity: highRisk ? "P0" : "P1",
        area: highRisk ? "P0 likely fake success" : "P1 weak evidence",
        name: highRisk ? "High-risk success lacks awaited backend evidence" : "Success feedback has weak backend evidence",
        filePath,
        line: index + 1,
        evidence: line.trim(),
        suggestion: "Gate success feedback on an awaited API/store command and backend result."
      }));
      continue;
    }

    if (!errorHandling) {
      findings.push(makeFinding({
        severity: "P1",
        area: "P1 weak evidence",
        name: "API-backed success has weak catch/error evidence",
        filePath,
        line: index + 1,
        evidence: line.trim(),
        suggestion: "Add try/catch, request error propagation, or user-visible error handling."
      }));
    }

    if (highRisk && !refresh && !/return\s+[A-Za-z0-9_$]+Api\.|const\s+\w+\s*=\s*await/.test(context.text)) {
      findings.push(makeFinding({
        severity: "P1",
        area: "P1 weak evidence",
        name: "High-risk success should refresh or validate backend state",
        filePath,
        line: index + 1,
        evidence: line.trim(),
        suggestion: "Refresh the affected list/detail, or validate the returned backend state before success."
      }));
    }
  }
  return findings;
}

function scanDangerousActions(filePath, text) {
  const lines = splitLines(text);
  const findings = [];
  for (let index = 0; index < lines.length; index += 1) {
    const line = lines[index];
    if (!containsAny(line, highRiskActionWords)) continue;
    if (!/@click|async function|const\s+[A-Za-z0-9_$]+\s*=\s*async|function\s+[A-Za-z0-9_$]+|ElMessage\.success/.test(line)) continue;
    const context = contextFor(lines, index, 28);
    if (/ElMessageBox\.(confirm|prompt)|confirm\s*\(|reason|原因|备注|remark|二次确认/.test(context.text)) continue;
    findings.push(makeFinding({
      severity: "P1",
      area: "P1 weak evidence",
      name: "Dangerous operation has weak confirmation evidence",
      filePath,
      line: index + 1,
      evidence: line.trim(),
      suggestion: "Add explicit confirmation, reason input, or backend validation before the command."
    }));
  }
  return findings;
}

function scanMockOrPlaceholder(filePath, text) {
  const lines = splitLines(text);
  const findings = [];
  for (let index = 0; index < lines.length; index += 1) {
    const line = lines[index];
    if (!containsAny(line, mockWords)) continue;
    const context = contextFor(lines, index, 20);
    const operational = /@click|ElMessage\.success|request\s*\(|Api\.|workflow\.|async/.test(context.text);
    if (!operational) {
      findings.push(makeFinding({
        severity: "Info",
        area: "Info needs manual review",
        name: "Mock/TODO/placeholder wording found",
        filePath,
        line: index + 1,
        evidence: line.trim(),
        suggestion: "Confirm this text is not masking an unavailable backend capability."
      }));
      continue;
    }
    const severity = containsAny(line, ["mock", "Mock", "模拟成功", "本地生成"]) && containsAny(context.text, highRiskActionWords) ? "P0" : "P1";
    findings.push(makeFinding({
      severity,
      area: severity === "P0" ? "P0 likely fake success" : "P1 weak evidence",
      name: "Mock/TODO/placeholder appears in an operational path",
      filePath,
      line: index + 1,
      evidence: line.trim(),
      suggestion: "Do not present mock or placeholder behavior as a successful business operation."
    }));
  }
  return findings;
}

function hasApiEvidence(text) {
  return /\bawait\b[\s\S]{0,260}\b([A-Za-z0-9_$]+Api|workflow|store|request)\b/.test(text)
    || /\bawait\s+this\.run\s*\(/.test(text)
    || /\brequest\s*(?:<[^>]+>)?\s*\(/.test(text);
}

function filterModuleFindings(findings, moduleConfig) {
  const pageFiles = new Set(asArray(moduleConfig.files?.page));
  const terms = moduleTerms(moduleConfig);
  return findings.filter((finding) => {
    if (pageFiles.has(finding.filePath)) return true;
    const text = `${finding.name} ${finding.evidence} ${finding.filePath}`;
    return terms.some((term) => text.toLowerCase().includes(term.toLowerCase()));
  });
}

function moduleTerms(moduleConfig) {
  const terms = [moduleConfig.name];
  for (const capability of moduleConfig.capabilities || []) {
    terms.push(...asArray(capability.keywords));
    terms.push(...asArray(capability.frontendApi).map((item) => String(item).split(".")[0]));
    terms.push(...asArray(capability.frontendApi).map((item) => String(item).split(".")[1]).filter(Boolean));
  }
  return [...new Set(terms.filter(Boolean).map(String))];
}

function contextFor(lines, index, radius) {
  const start = Math.max(0, index - radius);
  const end = Math.min(lines.length, index + radius + 1);
  return { text: lines.slice(start, end).join("\n") };
}

function containsAny(text, words) {
  return words.some((word) => text.includes(word));
}

function asArray(value) {
  if (!value) return [];
  return Array.isArray(value) ? value : [value];
}
