import { HttpError, keyFields } from "../httpClient.mjs";
import { makeStep, nowIso } from "../context.mjs";

export async function runExtendedE(ctx, http, offset = 34) {
  const steps = [];
  await pushStep(steps, ctx, offset, () => saveMedicalRecord(ctx, http, offset + 1));
  await pushStep(steps, ctx, offset, () => checkCaseArchive(ctx, http, offset + 2));
  await pushStep(steps, ctx, offset, () => archiveCase(ctx, http, offset + 3));
  await pushStep(steps, ctx, offset, () => queryArchivedMedicalRecord(ctx, http, offset + 4));
  return steps;
}

async function pushStep(steps, ctx, offset, fn) {
  const previous = steps.find((step) => step.status === "failed" || step.status === "needs-decision");
  if (previous) {
    steps.push(makeStep(offset + steps.length + 1, `S${String(offset + steps.length + 1).padStart(2, "0")}_EXTENDED_E_BLOCKED`,
      "Blocked by earlier Extended-E step", previous.domain, {
        status: "skipped",
        startedAt: nowIso(),
        endedAt: nowIso(),
        skipReason: `Blocked by ${previous.stepId}`,
        evidence: {
          requestSummary: { method: "N/A", path: "N/A", principal: "smoke", keyInput: previous.stepId },
          responseKeyFields: { httpStatus: 0, businessCode: null, fields: {} },
          businessIds: idsFromContext(ctx),
          downstreamObservableState: [`Previous step ${previous.stepId} did not pass`],
          logsHint: { service: previous.domain, traceId: null, hint: "Inspect previous failure evidence" }
        }
      }));
    return;
  }
  steps.push(await fn());
}

async function saveMedicalRecord(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "POST",
      path: "/api/medical-records",
      token: ctx.tokens.doctor,
      body: {
        visitCaseId: ctx.ids.visitCaseId,
        patientId: ctx.ids.patientId,
        patientName: ctx.patient.realName,
        departmentId: ctx.schedule?.departmentId || ctx.ids.departmentId,
        content: {
          chiefComplaint: `E2E ${ctx.runId} cough and fever`,
          presentIllness: "Runtime smoke patient reports cough and fever for one day; symptoms stable after outpatient handling.",
          pastHistory: "E2E smoke: no relevant past history recorded.",
          physicalExam: "E2E smoke: no severe abnormality recorded.",
          auxiliaryExamSummary: `Medical-tech final result ${ctx.ids.medicalTechFinalResultId || "completed"} supports mild inflammatory pattern.`,
          treatmentSummary: `Prescription ${ctx.ids.prescriptionId || "completed"}, dispense ${ctx.ids.dispenseOrderId || "completed"}, and treatment task ${ctx.ids.treatmentTaskId || "completed"} completed.`,
          diagnosis: "急性鼻咽炎",
          treatmentAdvice: "按医嘱服药，症状加重及时复诊。"
        }
      }
    });
    ctx.ids.medicalRecordId = response.data?.id;
    ctx.ids.medicalRecordNo = response.data?.recordNo;
    ctx.ids.medicalRecordStatus = response.data?.status;
    ctx.cleanup.push({ name: "medicalRecord", value: String(ctx.ids.medicalRecordId), source: "medical-record-service" });
    return passed(order, "S35_SAVE_MEDICAL_RECORD", "Save confirmed medical record", "medical-record", startedAt, response, {
      principal: `doctor:${ctx.args.doctorUser}`,
      keyInput: `visitCaseId=${ctx.ids.visitCaseId}, patientId=${ctx.ids.patientId}`,
      fields: keyFields(response.data, ["id", "recordNo", "visitCaseId", "patientId", "doctorStaffId", "status", "confirmedAt"]),
      ids: idsFromContext(ctx),
      states: ["medical-record-service returned CONFIRMED medical record"],
      logsService: "medical-record-service",
      hint: `Search medicalRecordId ${ctx.ids.medicalRecordId} or visitCaseId ${ctx.ids.visitCaseId}`
    });
  } catch (error) {
    return failed(order, "S35_SAVE_MEDICAL_RECORD", "Save confirmed medical record", "medical-record", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Doctor can save one confirmed medical record for the completed visit case",
      suggestedNextAction: "Check medical-record save payload, doctor ownership, and duplicate confirmed record constraints."
    });
  }
}

async function checkCaseArchive(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "POST",
      path: "/api/case-archives/check",
      token: ctx.tokens.doctor,
      query: { visitCaseId: ctx.ids.visitCaseId },
      body: archiveChecklist()
    });
    captureArchive(ctx, response.data);
    const blocking = Array.isArray(response.data?.blocking) ? response.data.blocking : [];
    if (blocking.length > 0) {
      throw new Error(`Archive check has blocking issues: ${blocking.map((item) => item.code).join(", ")}`);
    }
    return passed(order, "S36_CHECK_CASE_ARCHIVE", "Check case archive readiness", "medical-record", startedAt, response, {
      principal: `doctor:${ctx.args.doctorUser}`,
      keyInput: `visitCaseId=${ctx.ids.visitCaseId}`,
      fields: {
        archiveId: response.data?.id,
        archiveNo: response.data?.archiveNo,
        archiveStatus: response.data?.status,
        blockingCount: blocking.length,
        warningCount: Array.isArray(response.data?.warnings) ? response.data.warnings.length : 0
      },
      ids: idsFromContext(ctx),
      states: ["archive readiness check found no blocking issues from persisted readiness facts"],
      logsService: "medical-record-service",
      hint: `Search caseArchiveId ${ctx.ids.caseArchiveId} or visitCaseId ${ctx.ids.visitCaseId}`
    });
  } catch (error) {
    return failed(order, "S36_CHECK_CASE_ARCHIVE", "Check case archive readiness", "medical-record", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Persisted archive readiness facts have no blocking issues after payment, medtech, pharmacy, treatment, and medical record completion",
      suggestedNextAction: "Check medical-record case_archive_readiness updates from billing, medical-tech, pharmacy, and treatment callbacks."
    });
  }
}

async function archiveCase(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "POST",
      path: "/api/case-archives/archive",
      token: ctx.tokens.doctor,
      body: {
        visitCaseId: ctx.ids.visitCaseId,
        checklist: archiveChecklist()
      }
    });
    captureArchive(ctx, response.data);
    if (response.data?.status !== "ARCHIVED") {
      throw new Error(`Archive status is ${response.data?.status}, expected ARCHIVED`);
    }
    return passed(order, "S37_ARCHIVE_CASE", "Archive case", "medical-record", startedAt, response, {
      principal: `doctor:${ctx.args.doctorUser}`,
      keyInput: `visitCaseId=${ctx.ids.visitCaseId}, medicalRecordId=${ctx.ids.medicalRecordId}`,
      fields: keyFields(response.data, ["id", "archiveNo", "visitCaseId", "medicalRecordId", "patientId", "doctorStaffId", "status", "archivedByStaffId", "archivedAt"]),
      ids: idsFromContext(ctx),
      states: ["case archive reached ARCHIVED and medical record should transition to ARCHIVED"],
      logsService: "medical-record-service",
      hint: `Search caseArchiveId ${ctx.ids.caseArchiveId} or medicalRecordId ${ctx.ids.medicalRecordId}`
    });
  } catch (error) {
    return failed(order, "S37_ARCHIVE_CASE", "Archive case", "medical-record", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Doctor can archive the completed visit after archive check has no blocking issues",
      suggestedNextAction: "Check archive idempotency, doctor write access, and blocking issue persistence."
    });
  }
}

async function queryArchivedMedicalRecord(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const detail = await http.request({
      method: "GET",
      path: `/api/medical-records/${ctx.ids.medicalRecordId}`,
      token: ctx.tokens.doctor
    });
    const list = await http.request({
      method: "GET",
      path: "/api/medical-records",
      token: ctx.tokens.patient,
      query: { visitCaseId: ctx.ids.visitCaseId }
    });
    const rows = Array.isArray(list.data) ? list.data : [];
    const patientRecord = rows.find((item) => Number(item.id) === Number(ctx.ids.medicalRecordId));
    if (detail.data?.status !== "ARCHIVED") {
      throw new Error(`Medical record ${ctx.ids.medicalRecordId} status is ${detail.data?.status}, expected ARCHIVED`);
    }
    if (!patientRecord || patientRecord.status !== "ARCHIVED") {
      throw new Error(`Patient medical-record query did not include ARCHIVED record ${ctx.ids.medicalRecordId}`);
    }
    ctx.ids.medicalRecordStatus = detail.data?.status;
    return passed(order, "S38_QUERY_ARCHIVED_MEDICAL_RECORD", "Query archived medical record", "medical-record", startedAt, detail, {
      method: "GET+GET",
      path: `/api/medical-records/${ctx.ids.medicalRecordId} + /api/medical-records?visitCaseId=${ctx.ids.visitCaseId}`,
      principal: `doctor:${ctx.args.doctorUser} + patient`,
      keyInput: `medicalRecordId=${ctx.ids.medicalRecordId}, visitCaseId=${ctx.ids.visitCaseId}`,
      fields: {
        recordId: detail.data?.id,
        recordNo: detail.data?.recordNo,
        doctorVisibleStatus: detail.data?.status,
        patientVisibleStatus: patientRecord.status
      },
      ids: idsFromContext(ctx),
      states: ["doctor detail query shows ARCHIVED", "patient visitCase query shows ARCHIVED medical record"],
      logsService: "medical-record-service",
      hint: `Search medicalRecordId ${ctx.ids.medicalRecordId} or visitCaseId ${ctx.ids.visitCaseId}`
    });
  } catch (error) {
    return failed(order, "S38_QUERY_ARCHIVED_MEDICAL_RECORD", "Query archived medical record", "medical-record", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Archived medical record is queryable by doctor and by owning patient",
      suggestedNextAction: "Check archive status transition and medical-record patient read access."
    });
  }
}

function archiveChecklist() {
  return {
    paymentCompleted: true,
    refundInProgress: false,
    medicalTechResultCompleted: true,
    treatmentCompleted: true,
    dispenseCompleted: true,
    notificationFailed: false,
    aiDegraded: false,
    ragMissed: false
  };
}

function captureArchive(ctx, archive) {
  ctx.ids.caseArchiveId = archive?.id || ctx.ids.caseArchiveId;
  ctx.ids.caseArchiveNo = archive?.archiveNo || ctx.ids.caseArchiveNo;
  ctx.ids.caseArchiveStatus = archive?.status || ctx.ids.caseArchiveStatus;
}

function passed(order, stepId, name, domain, startedAt, response, options = {}) {
  return makeStep(order, stepId, name, domain, {
    status: "passed",
    startedAt,
    endedAt: nowIso(),
    evidence: {
      requestSummary: {
        method: options.method || response.method,
        path: options.path || response.path,
        principal: options.principal || "smoke",
        keyInput: options.keyInput || ""
      },
      responseKeyFields: {
        httpStatus: response.status,
        businessCode: response.businessCode ?? null,
        fields: sanitizeFields(options.fields || {})
      },
      businessIds: normalizeIds(options.ids || []),
      downstreamObservableState: options.states || [],
      logsHint: {
        service: options.logsService || domain,
        traceId: null,
        hint: options.hint || "Inspect service logs for the request path and IDs above"
      }
    }
  });
}

function failed(order, stepId, name, domain, startedAt, error, options = {}) {
  const details = error instanceof HttpError ? error.details : null;
  return makeStep(order, stepId, name, domain, {
    status: "failed",
    startedAt,
    endedAt: nowIso(),
    evidence: {
      requestSummary: {
        method: details?.method || "N/A",
        path: details?.path || "N/A",
        principal: "smoke",
        keyInput: ""
      },
      responseKeyFields: {
        httpStatus: details?.status || 0,
        businessCode: details?.businessCode ?? null,
        fields: sanitizeFields(keyFields(details?.data, ["id", "status", "message", "blocking", "warnings"]))
      },
      businessIds: normalizeIds(options.ids || []),
      downstreamObservableState: [details?.message || error.message],
      logsHint: {
        service: domain,
        traceId: null,
        hint: "Inspect service logs for this request and the report step timestamp"
      }
    },
    failure: {
      attribution: domain,
      secondaryAttributions: [],
      symptom: error.message,
      expected: options.expected || "Step succeeds",
      actual: details?.message || details?.json?.message || error.message,
      retryable: true,
      suggestedNextAction: options.suggestedNextAction || "Inspect the failing request and backend logs."
    }
  });
}

function idsFromContext(ctx) {
  return normalizeIds([
    { name: "patientId", value: ctx.ids.patientId, source: "patient-service" },
    { name: "registrationId", value: ctx.ids.registrationId, source: "registration-service" },
    { name: "visitCaseId", value: ctx.ids.visitCaseId, source: "outpatient-service" },
    { name: "medicalTechFinalResultId", value: ctx.ids.medicalTechFinalResultId, source: "medical-tech-service" },
    { name: "prescriptionId", value: ctx.ids.prescriptionId, source: "prescription-service" },
    { name: "dispenseOrderId", value: ctx.ids.dispenseOrderId, source: "pharmacy-service" },
    { name: "treatmentTaskId", value: ctx.ids.treatmentTaskId, source: "treatment-service" },
    { name: "medicalRecordId", value: ctx.ids.medicalRecordId, source: "medical-record-service" },
    { name: "medicalRecordStatus", value: ctx.ids.medicalRecordStatus, source: "medical-record-service" },
    { name: "caseArchiveId", value: ctx.ids.caseArchiveId, source: "medical-record-service" },
    { name: "caseArchiveStatus", value: ctx.ids.caseArchiveStatus, source: "medical-record-service" }
  ]);
}

function normalizeIds(ids) {
  return ids
    .filter((item) => item?.value !== undefined && item?.value !== null && item.value !== "")
    .map((item) => ({ name: item.name, value: String(item.value), source: item.source }));
}

function sanitizeFields(fields) {
  return Object.fromEntries(Object.entries(fields).filter(([, value]) => value !== undefined && value !== null)
    .map(([key, value]) => [key, typeof value === "object" ? JSON.stringify(value).slice(0, 200) : value]));
}
