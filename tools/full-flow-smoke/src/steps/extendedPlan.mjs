import { makeStep } from "../context.mjs";

export function extendedPlanSteps(offset = 0) {
  const planned = [
    ["S09_SAVE_INITIAL_DIAGNOSIS", "Save initial consultation and diagnosis", "outpatient",
      "Requires doctor token, accepted visitCaseId, diagnosis payload, and refreshed medical-record-home evidence."],
    ["S10_CONFIRM_MEDICAL_ORDER", "Confirm examination/lab/treatment medical orders", "outpatient",
      "Requires enabled medical item seed and proof that order confirmation creates charge bills."],
    ["S11_PAY_MEDICAL_ORDER_BILLS", "Pay medical order bills", "billing",
      "Requires bill filtering by visitCaseId/orderId and downstream task creation probes."],
    ["S12_COMPLETE_MEDICAL_TECH_TASK", "Complete medical-tech task and final result", "medical-tech",
      "Requires medical-tech task lookup, accept/start/complete/final-result payloads, and doctor-visible result probe."],
    ["S13_COMPLETE_TREATMENT_TASK", "Complete treatment task and execution record", "treatment",
      "Requires treatment task lookup, accept/start/execution-record/complete payloads, and doctor-visible execution record probe."],
    ["S14_DOCTOR_RESULTS_PROBE", "Probe doctor-visible execution results", "outpatient",
      "Requires same visitCaseId to show medical-tech and treatment results from backend facts."]
  ];

  return planned.map(([stepId, name, domain, decision], index) => makeStep(offset + index + 1, stepId, name, domain, {
    status: "pending",
    evidence: {
      requestSummary: {
        method: "N/A",
        path: "N/A",
        principal: "smoke",
        keyInput: "extended dry-run plan"
      },
      responseKeyFields: {
        httpStatus: 0,
        businessCode: null,
        fields: {}
      },
      businessIds: [],
      downstreamObservableState: [
        "Planned extended runtime step; no backend request executed in dry-run"
      ],
      logsHint: {
        service: domain,
        traceId: null,
        hint: decision
      }
    }
  }));
}
