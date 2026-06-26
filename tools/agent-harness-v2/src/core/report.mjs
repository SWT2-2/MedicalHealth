const rank = { fail: 0, warn: 1, pass: 2, info: 3 };

export function statusForSeverity(severity) {
  if (severity === "P0") return "fail";
  if (severity === "P1") return "warn";
  return "info";
}

export function makeFinding({ severity = "Info", status, area, name, filePath = "", line = "", evidence = "", suggestion = "", notes = "" }) {
  return {
    severity,
    status: status || statusForSeverity(severity),
    area,
    name,
    filePath,
    line,
    evidence,
    suggestion,
    notes
  };
}

export function countFindings(findings) {
  return {
    fail: findings.filter((item) => item.status === "fail").length,
    warn: findings.filter((item) => item.status === "warn").length,
    info: findings.filter((item) => item.status === "info").length,
    pass: findings.filter((item) => item.status === "pass").length
  };
}

export function renderFindingsMarkdown(title, findings, meta = {}) {
  const sorted = [...findings].sort((a, b) => (rank[a.status] ?? 9) - (rank[b.status] ?? 9));
  const counts = countFindings(findings);
  const lines = [`# ${title}`, ""];
  for (const [key, value] of Object.entries(meta)) lines.push(`- ${key}: ${value}`);
  lines.push(`- Summary: ${counts.fail} fail, ${counts.warn} warn, ${counts.info} info, ${counts.pass} pass`, "");
  if (!sorted.length) {
    lines.push("No findings.");
    return lines.join("\n");
  }
  lines.push("| Status | Severity | Area | Finding | Evidence | Suggestion |");
  lines.push("| --- | --- | --- | --- | --- | --- |");
  for (const finding of sorted) {
    const location = finding.filePath ? `${finding.filePath}${finding.line ? `:${finding.line}` : ""}` : "";
    lines.push(`| ${finding.status} | ${finding.severity} | ${escapeCell(finding.area)} | ${escapeCell(finding.name)} | ${escapeCell([location, finding.evidence].filter(Boolean).join(" - "))} | ${escapeCell(finding.suggestion || finding.notes)} |`);
  }
  return lines.join("\n");
}

export function renderConnectionMatrixMarkdown(title, matrix, meta = {}) {
  const lines = [`# ${title}`, ""];
  for (const [key, value] of Object.entries(meta)) lines.push(`- ${key}: ${value}`);
  lines.push("");
  lines.push("| Capability | Requirement Evidence | Backend Endpoint | Frontend API | Store/Action | Page Control | Status | Notes |");
  lines.push("| --- | --- | --- | --- | --- | --- | --- | --- |");
  for (const row of matrix.rows) {
    lines.push([
      row.capability,
      row.requirementEvidence,
      row.backendEndpoint,
      row.frontendApi,
      row.storeAction,
      row.pageControl,
      row.status,
      row.notes
    ].map(escapeCell).join(" | ").replace(/^/, "| ").replace(/$/, " |"));
  }
  if (matrix.findings?.length) {
    lines.push("", "## Findings", "");
    lines.push(renderFindingsMarkdown("Connection Findings", matrix.findings).split("\n").slice(2).join("\n"));
  }
  return lines.join("\n");
}

export function renderJson(payload) {
  return JSON.stringify(payload, null, 2);
}

function escapeCell(value) {
  return String(value ?? "")
    .replace(/\r?\n/g, "<br>")
    .replace(/\|/g, "\\|")
    .trim();
}
