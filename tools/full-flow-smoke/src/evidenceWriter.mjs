import { mkdir, writeFile } from "node:fs/promises";
import { join } from "node:path";

export async function writeEvidence(report, reportDir) {
  await mkdir(reportDir, { recursive: true });
  const jsonPath = join(reportDir, `${report.runId}.evidence.json`);
  const markdownPath = join(reportDir, `${report.runId}.evidence.md`);
  await writeFile(jsonPath, `${JSON.stringify(report, null, 2)}\n`, "utf8");
  await writeFile(markdownPath, renderMarkdown(report), "utf8");
  return { jsonPath, markdownPath };
}

function renderMarkdown(report) {
  const lines = [];
  lines.push("# Full-Flow Smoke Evidence Report", "");
  lines.push("## Run", "");
  lines.push(`- Schema version: ${report.schemaVersion}`);
  lines.push(`- Run ID: ${report.runId}`);
  lines.push(`- Started at: ${report.startedAt}`);
  lines.push(`- Ended at: ${report.endedAt}`);
  lines.push(`- Duration: ${report.durationMs} ms`);
  lines.push(`- Operator: ${report.operator}`, "");
  lines.push("## Source", "");
  lines.push(`- Branch: ${report.git.branch}`);
  lines.push(`- Commit: ${report.git.commit}`);
  lines.push(`- Worktree: ${report.git.worktree}`);
  lines.push(`- Dirty: ${report.git.dirty}`, "");
  lines.push("## Runtime", "");
  lines.push(`- Gateway URL: ${report.runtime.gateway.url}`);
  lines.push(`- Gateway port: ${report.runtime.gateway.port}`);
  lines.push(`- Frontend URL: ${report.runtime.frontend.url}`);
  lines.push(`- Frontend port: ${report.runtime.frontend.port}`);
  lines.push(`- Compose project: ${report.runtime.composeProject || "unknown"}`);
  lines.push(`- Auth principal: ${report.runtime.authPrincipal || "none"}`, "");
  lines.push("## Summary", "");
  lines.push(`- Overall status: ${report.summary.overallStatus}`);
  lines.push(`- Passed steps: ${report.summary.passedSteps}`);
  lines.push(`- Failed steps: ${report.summary.failedSteps}`);
  lines.push(`- Skipped steps: ${report.summary.skippedSteps}`);
  lines.push(`- Needs-decision steps: ${report.summary.needsDecisionSteps}`);
  lines.push(`- Primary failure attribution: ${report.summary.primaryFailureAttribution || "none"}`, "");
  lines.push("## Steps", "");
  for (const step of report.steps) {
    lines.push(`### ${step.order}. ${step.stepId} - ${step.name}`, "");
    lines.push(`- Domain: ${step.domain}`);
    lines.push(`- Status: ${step.status}`);
    lines.push(`- Started at: ${step.startedAt || ""}`);
    lines.push(`- Ended at: ${step.endedAt || ""}`);
    lines.push("- Request summary:");
    lines.push(`  - Method/path: \`${step.evidence.requestSummary.method} ${step.evidence.requestSummary.path}\``);
    lines.push(`  - Principal: \`${step.evidence.requestSummary.principal}\``);
    lines.push(`  - Key input: \`${step.evidence.requestSummary.keyInput || ""}\``);
    lines.push("- Response key fields:");
    lines.push(`  - HTTP status: \`${step.evidence.responseKeyFields.httpStatus}\``);
    lines.push(`  - Business code: \`${step.evidence.responseKeyFields.businessCode ?? ""}\``);
    lines.push(`  - Key fields: \`${formatFields(step.evidence.responseKeyFields.fields)}\``);
    lines.push("- DB/business IDs:");
    for (const item of step.evidence.businessIds) {
      lines.push(`  - ${item.name}: ${item.value}${item.source ? ` (${item.source})` : ""}`);
    }
    if (step.evidence.businessIds.length === 0) {
      lines.push("  - none");
    }
    lines.push("- Downstream observable state:");
    for (const state of step.evidence.downstreamObservableState) {
      lines.push(`  - ${state}`);
    }
    if (step.evidence.downstreamObservableState.length === 0) {
      lines.push("  - none");
    }
    lines.push("- Logs hint:");
    lines.push(`  - Service: ${step.evidence.logsHint.service}`);
    lines.push(`  - Trace/request ID: ${step.evidence.logsHint.traceId || "none"}`);
    lines.push(`  - Hint: ${step.evidence.logsHint.hint}`);
    if (step.failure) {
      lines.push("- Failure:");
      lines.push(`  - Attribution: ${step.failure.attribution}`);
      lines.push(`  - Secondary attributions: ${(step.failure.secondaryAttributions || []).join(", ") || "none"}`);
      lines.push(`  - Symptom: ${step.failure.symptom}`);
      lines.push(`  - Expected: ${step.failure.expected}`);
      lines.push(`  - Actual: ${step.failure.actual}`);
      lines.push(`  - Retryable: ${step.failure.retryable}`);
      lines.push(`  - Suggested next action: ${step.failure.suggestedNextAction || ""}`);
    }
    if (step.skipReason) {
      lines.push(`- Skip reason: ${step.skipReason}`);
    }
    if (step.decisionRequest) {
      lines.push(`- Decision request: ${step.decisionRequest}`);
    }
    lines.push("");
  }
  lines.push("## Cleanup", "");
  lines.push(`- Overall cleanup status: ${report.cleanup.status}`);
  lines.push(`- Strategy: ${report.cleanup.strategy}`);
  lines.push("- Records created:");
  for (const record of report.cleanup.recordsCreated) {
    lines.push(`  - ${record.name}: ${record.value}${record.source ? ` (${record.source})` : ""}`);
  }
  if (report.cleanup.recordsCreated.length === 0) {
    lines.push("  - none");
  }
  lines.push("- Cleanup actions:");
  for (const action of report.cleanup.actions) {
    lines.push(`  - ${action.name}: ${action.status}${action.detail ? ` - ${action.detail}` : ""}`);
  }
  if (report.cleanup.actions.length === 0) {
    lines.push("  - none");
  }
  lines.push(`- Residual data risk: ${report.cleanup.residualDataRisk}`);
  lines.push(`- Notes: ${report.cleanup.notes || ""}`, "");
  lines.push("## Decisions Required", "");
  if ((report.decisionsRequired || []).length === 0) {
    lines.push("- none");
  } else {
    for (const decision of report.decisionsRequired) {
      lines.push(`- ${decision}`);
    }
  }
  lines.push("");
  return lines.join("\n");
}

function formatFields(fields = {}) {
  const entries = Object.entries(fields);
  if (entries.length === 0) {
    return "";
  }
  return entries.map(([key, value]) => `${key}=${value}`).join(", ");
}
