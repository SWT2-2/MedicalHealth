#!/usr/bin/env node
import { createContext, endpointFromUrl, nowIso, parseArgs, summarizeSteps } from "./context.mjs";
import { createHttpClient } from "./httpClient.mjs";
import { writeEvidence } from "./evidenceWriter.mjs";
import { runExtendedA } from "./steps/extendedA.mjs";
import { runExtendedB } from "./steps/extendedB.mjs";
import { runExtendedC } from "./steps/extendedC.mjs";
import { runExtendedD } from "./steps/extendedD.mjs";
import { runExtendedE } from "./steps/extendedE.mjs";
import { extendedPlanSteps } from "./steps/extendedPlan.mjs";
import { runMvp } from "./steps/mvp.mjs";

async function main() {
  const args = parseArgs(process.argv.slice(2));
  const worktree = process.cwd();
  const ctx = createContext(args, worktree);
  const http = createHttpClient(ctx.gatewayBaseUrl);

  const steps = await runMvp(ctx, http);
  if (args.mode === "extended" && args.dryRun) {
    steps.push(...extendedPlanSteps(steps.length));
  } else if (args.mode === "extended") {
    steps.push(...await runExtendedA(ctx, http, steps.length));
    steps.push(...await runExtendedB(ctx, http, steps.length));
    steps.push(...await runExtendedC(ctx, http, steps.length));
    steps.push(...await runExtendedD(ctx, http, steps.length));
    steps.push(...await runExtendedE(ctx, http, steps.length));
  }
  const endedAt = nowIso();
  const decisionsRequired = steps
    .filter((step) => step.status === "needs-decision")
    .map((step) => step.decisionRequest);
  if (args.dryRun) {
    decisionsRequired.push("Dry run only produced a pending execution plan; run without --dry-run against confirmed runtime ports for evidence.");
  }
  const skipped = steps.filter((step) => step.status === "skipped");
  if (args.failOnSkip && skipped.length > 0) {
    decisionsRequired.push(`--fail-on-skip set and ${skipped.length} step(s) were skipped`);
  }

  const report = {
    schemaVersion: "wave2.evidence.v1",
    runId: ctx.runId,
    startedAt: ctx.startedAt,
    endedAt,
    durationMs: Date.parse(endedAt) - Date.parse(ctx.startedAt),
    operator: args.operator,
    git: ctx.git,
    runtime: {
      gateway: endpointFromUrl(ctx.gatewayBaseUrl),
      frontend: endpointFromUrl(ctx.frontendBaseUrl),
      composeProject: args.composeProject || "unknown",
      authPrincipal: ctx.tokens.doctor ? `doctor:${args.doctorUser}` : ctx.tokens.patient ? `patient:${ctx.patient.phone}` : "none"
    },
    summary: summarizeSteps(steps),
    steps,
    cleanup: {
      status: ctx.cleanup.length > 0 ? "skipped" : "passed",
      strategy: "runId-tagged records are retained for audit; no destructive cleanup is executed by MVP smoke",
      recordsCreated: ctx.cleanup,
      actions: [
        {
          name: "destructive database cleanup",
          status: "skipped",
          detail: "MVP smoke never deletes Docker volumes or hard-deletes business facts"
        }
      ],
      residualDataRisk: ctx.cleanup.length > 0 ? "medium" : "none",
      notes: "Use business cancellation APIs or future controlled cleanup fixtures only for records tagged with this runId."
    },
    decisionsRequired
  };

  const paths = await writeEvidence(report, args.reportDir);
  console.log(JSON.stringify({
    runId: report.runId,
    status: report.summary.overallStatus,
    report: paths,
    counts: report.summary
  }, null, 2));

  if (!args.dryRun && (report.summary.failedSteps > 0 || report.summary.needsDecisionSteps > 0 || (args.failOnSkip && skipped.length > 0))) {
    process.exitCode = 1;
  }
}

main().catch((error) => {
  console.error(error.stack || error.message);
  process.exitCode = 1;
});
