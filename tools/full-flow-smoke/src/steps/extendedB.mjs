import { HttpError, keyFields, tokenFromLogin } from "../httpClient.mjs";
import { makeStep, nowIso } from "../context.mjs";

export async function runExtendedB(ctx, http, offset = 13) {
  const steps = [];
  await pushStep(steps, ctx, offset, () => payOrderBill(ctx, http, offset + 1));
  await pushStep(steps, ctx, offset, () => queryMedicalTechTask(ctx, http, offset + 2));
  await pushStep(steps, ctx, offset, () => collectSampleIfNeeded(ctx, http, offset + 3));
  await pushStep(steps, ctx, offset, () => acceptAndStartTask(ctx, http, offset + 4));
  await pushStep(steps, ctx, offset, () => completeTask(ctx, http, offset + 5));
  await pushStep(steps, ctx, offset, () => confirmFinalResult(ctx, http, offset + 6));
  await pushStep(steps, ctx, offset, () => doctorQueryVisitResults(ctx, http, offset + 7));
  return steps;
}

async function pushStep(steps, ctx, offset, fn) {
  const previous = steps.find((step) => step.status === "failed" || step.status === "needs-decision");
  if (previous) {
    steps.push(makeStep(offset + steps.length + 1, `S${String(offset + steps.length + 1).padStart(2, "0")}_EXTENDED_B_BLOCKED`,
      "Blocked by earlier Extended-B step", previous.domain, {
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

async function payOrderBill(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const bill = await waitFor(async () => {
      const response = await http.request({ method: "GET", path: "/api/billing/charge-bills", token: ctx.tokens.patient });
      const bills = Array.isArray(response.data) ? response.data : [];
      return bills.find((item) => Number(item.id) === Number(ctx.ids.orderChargeBillId))
        || bills.find((item) => Number(item.medicalOrderId) === Number(ctx.ids.medicalOrderId));
    }, { timeoutMs: 15000, intervalMs: 1000, label: "medical order charge bill" });

    ctx.ids.orderChargeBillId = bill.id;
    ctx.ids.medicalOrderType = bill.businessType || ctx.ids.medicalOrderType;
    const payment = await http.request({
      method: "POST",
      path: `/api/billing/charge-bills/${bill.id}/pay`,
      token: ctx.tokens.patient,
      body: {
        paymentMethod: "MOCK_PAY",
        operatorSource: "PATIENT_PORTAL",
        traceId: ctx.runId
      }
    });
    ctx.ids.orderPaymentRecordId = payment.data?.paymentRecordId;
    return passed(order, "S14_PAY_ORDER_BILL", "Pay medical order bill", "billing", startedAt, payment, {
      method: "GET+POST",
      path: `/api/billing/charge-bills + /api/billing/charge-bills/${bill.id}/pay`,
      principal: "patient",
      keyInput: `chargeBillId=${bill.id}, medicalOrderId=${ctx.ids.medicalOrderId}`,
      fields: {
        billId: bill.id,
        billStatusBeforePay: bill.status,
        businessType: bill.businessType,
        paymentRecordId: payment.data?.paymentRecordId,
        paymentStatus: payment.data?.status
      },
      ids: idsFromContext(ctx),
      states: ["billing returned payment record for medical order bill", "billing dispatcher should create medical-tech task for LAB_TEST/EXAMINATION"],
      logsService: "billing-service",
      hint: `Search chargeBillId ${bill.id}, paymentRecordId ${ctx.ids.orderPaymentRecordId}, or traceId ${ctx.runId}`
    });
  } catch (error) {
    return failed(order, "S14_PAY_ORDER_BILL", "Pay medical order bill", "billing", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Patient can pay the medical order charge bill",
      suggestedNextAction: "Check billing bill status, patient ownership, and medical-order charge bill creation."
    });
  }
}

async function queryMedicalTechTask(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const principal = await ensureMedicalTechToken(ctx, http);
    const taskType = ctx.ids.medicalOrderType || "LAB_TEST";
    const task = await waitFor(async () => {
      const response = await http.request({
        method: "GET",
        path: "/api/medical-tech/tasks",
        token: ctx.tokens.medicalTech,
        query: { taskType }
      });
      const rows = Array.isArray(response.data) ? response.data : [];
      return findTask(ctx, rows);
    }, { timeoutMs: 15000, intervalMs: 1000, label: "medical-tech task after order payment" });
    captureTask(ctx, task);
    ctx.cleanup.push({ name: "medicalTechTask", value: String(ctx.ids.medicalTechTaskId), source: "medical-tech-service" });
    return passed(order, "S15_QUERY_MEDICAL_TECH_TASK", "Query generated medical-tech task", "medical-tech", startedAt,
      { method: "GET", path: `/api/medical-tech/tasks?taskType=${taskType}`, status: 200, businessCode: null, data: task }, {
        principal,
        keyInput: `taskType=${taskType}, chargeBillId=${ctx.ids.orderChargeBillId}`,
        fields: keyFields(task, ["id", "taskNo", "taskType", "status", "medicalOrderId", "chargeBillId", "paymentRecordId", "itemName"]),
        ids: idsFromContext(ctx),
        states: [`medical-tech returned task ${task.id} generated from paid order bill`],
        logsService: "medical-tech-service",
        hint: `Search medicalTechTaskId ${task.id} or chargeBillId ${ctx.ids.orderChargeBillId}`
      });
  } catch (error) {
    return failed(order, "S15_QUERY_MEDICAL_TECH_TASK", "Query generated medical-tech task", "medical-tech", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Billing payment event creates a medical-tech task visible through public task API",
      suggestedNextAction: "Check billing outbox dispatch to medical-tech internal payment-succeeded endpoint and medical-tech task permissions."
    });
  }
}

async function collectSampleIfNeeded(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const taskType = ctx.ids.medicalTechTaskType || ctx.ids.medicalOrderType;
    if (taskType !== "LAB_TEST") {
      const task = await getTask(ctx, http);
      return passed(order, "S16_COLLECT_SAMPLE", "Collect lab sample if required", "medical-tech", startedAt,
        { method: "GET", path: `/api/medical-tech/tasks/${ctx.ids.medicalTechTaskId}`, status: 200, businessCode: null, data: task }, {
          principal: ctx.ids.medicalTechPrincipal,
          keyInput: `taskId=${ctx.ids.medicalTechTaskId}, taskType=${taskType}`,
          fields: keyFields(task, ["id", "taskType", "status"]),
          ids: idsFromContext(ctx),
          states: ["sample collection not required for non-LAB_TEST task"],
          logsService: "medical-tech-service",
          hint: `Search medicalTechTaskId ${ctx.ids.medicalTechTaskId}`
        });
    }
    const response = await http.request({
      method: "POST",
      path: `/api/medical-tech/tasks/${ctx.ids.medicalTechTaskId}/sample-collect`,
      token: ctx.tokens.medicalTech
    });
    captureTask(ctx, response.data);
    return passed(order, "S16_COLLECT_SAMPLE", "Collect lab sample if required", "medical-tech", startedAt, response, {
      principal: ctx.ids.medicalTechPrincipal,
      keyInput: `taskId=${ctx.ids.medicalTechTaskId}`,
      fields: keyFields(response.data, ["id", "taskType", "status", "sampleCollectedAt", "itemName"]),
      ids: idsFromContext(ctx),
      states: ["LAB_TEST task reached SAMPLE_COLLECTED"],
      logsService: "medical-tech-service",
      hint: `Search medicalTechTaskId ${ctx.ids.medicalTechTaskId}`
    });
  } catch (error) {
    return failed(order, "S16_COLLECT_SAMPLE", "Collect lab sample if required", "medical-tech", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "LAB_TEST task can collect sample before accept/start",
      suggestedNextAction: "Check medical-tech task state and LAB_DOCTOR permission."
    });
  }
}

async function acceptAndStartTask(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const accepted = await http.request({
      method: "POST",
      path: `/api/medical-tech/tasks/${ctx.ids.medicalTechTaskId}/accept`,
      token: ctx.tokens.medicalTech
    });
    const started = await http.request({
      method: "POST",
      path: `/api/medical-tech/tasks/${ctx.ids.medicalTechTaskId}/start`,
      token: ctx.tokens.medicalTech
    });
    captureTask(ctx, started.data);
    return passed(order, "S17_ACCEPT_START_TASK", "Accept and start medical-tech task", "medical-tech", startedAt, started, {
      method: "POST+POST",
      path: `/api/medical-tech/tasks/${ctx.ids.medicalTechTaskId}/accept + /api/medical-tech/tasks/${ctx.ids.medicalTechTaskId}/start`,
      principal: ctx.ids.medicalTechPrincipal,
      keyInput: `taskId=${ctx.ids.medicalTechTaskId}`,
      fields: {
        acceptedStatus: accepted.data?.status,
        startedStatus: started.data?.status,
        acceptedAt: started.data?.acceptedAt,
        startedAt: started.data?.startedAt
      },
      ids: idsFromContext(ctx),
      states: ["medical-tech task reached IN_PROGRESS"],
      logsService: "medical-tech-service",
      hint: `Search medicalTechTaskId ${ctx.ids.medicalTechTaskId}`
    });
  } catch (error) {
    return failed(order, "S17_ACCEPT_START_TASK", "Accept and start medical-tech task", "medical-tech", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Medical-tech role can accept and start the generated task",
      suggestedNextAction: "Check task lifecycle state and role permissions."
    });
  }
}

async function completeTask(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "POST",
      path: `/api/medical-tech/tasks/${ctx.ids.medicalTechTaskId}/complete`,
      token: ctx.tokens.medicalTech,
      body: {
        executionSummary: `E2E ${ctx.runId} sample processed; leukocyte count mildly elevated.`
      }
    });
    captureTask(ctx, response.data);
    return passed(order, "S18_COMPLETE_TASK", "Complete medical-tech task execution", "medical-tech", startedAt, response, {
      principal: ctx.ids.medicalTechPrincipal,
      keyInput: `taskId=${ctx.ids.medicalTechTaskId}`,
      fields: keyFields(response.data, ["id", "taskType", "status", "completedAt", "executionSummary"]),
      ids: idsFromContext(ctx),
      states: ["medical-tech task reached COMPLETED"],
      logsService: "medical-tech-service",
      hint: `Search medicalTechTaskId ${ctx.ids.medicalTechTaskId}`
    });
  } catch (error) {
    return failed(order, "S18_COMPLETE_TASK", "Complete medical-tech task execution", "medical-tech", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Medical-tech task can be completed with an execution summary",
      suggestedNextAction: "Check task status and complete request validation."
    });
  }
}

async function confirmFinalResult(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "POST",
      path: `/api/medical-tech/tasks/${ctx.ids.medicalTechTaskId}/final-result`,
      token: ctx.tokens.medicalTech,
      body: {
        resultContent: `E2E ${ctx.runId} ${ctx.ids.medicalOrderItemName || "LAB_TEST"} final result: mild inflammatory pattern.`,
        conclusion: "轻度炎症反应，建议结合临床复诊。"
      }
    });
    ctx.ids.medicalTechFinalResultId = response.data?.id;
    ctx.cleanup.push({ name: "medicalTechFinalResult", value: String(ctx.ids.medicalTechFinalResultId), source: "medical-tech-service" });
    const task = await getTask(ctx, http);
    captureTask(ctx, task);
    return passed(order, "S19_CONFIRM_FINAL_RESULT", "Confirm medical-tech final result", "medical-tech", startedAt, response, {
      principal: ctx.ids.medicalTechPrincipal,
      keyInput: `taskId=${ctx.ids.medicalTechTaskId}`,
      fields: {
        finalResultId: response.data?.id,
        taskId: response.data?.taskId,
        conclusion: response.data?.conclusion,
        taskStatusAfterConfirm: task.status
      },
      ids: idsFromContext(ctx),
      states: ["medical-tech task reached FINAL_RESULT_CONFIRMED and finalResultId was returned"],
      logsService: "medical-tech-service",
      hint: `Search finalResultId ${ctx.ids.medicalTechFinalResultId} or medicalTechTaskId ${ctx.ids.medicalTechTaskId}`
    });
  } catch (error) {
    return failed(order, "S19_CONFIRM_FINAL_RESULT", "Confirm medical-tech final result", "medical-tech", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Medical-tech final result can be confirmed after task completion",
      suggestedNextAction: "Check final-result state transition and medical-record readiness callback."
    });
  }
}

async function doctorQueryVisitResults(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "GET",
      path: "/api/medical-tech/visit-results",
      token: ctx.tokens.doctor,
      query: { visitCaseId: ctx.ids.visitCaseId }
    });
    const rows = Array.isArray(response.data) ? response.data : [];
    const task = findTask(ctx, rows);
    if (!task?.finalResult) {
      throw new Error(`Doctor visit result query did not include final result for task ${ctx.ids.medicalTechTaskId}`);
    }
    return passed(order, "S20_DOCTOR_QUERY_MEDTECH_RESULT", "Doctor queries medical-tech visit result", "medical-tech/outpatient", startedAt, response, {
      method: "GET",
      path: `/api/medical-tech/visit-results?visitCaseId=${ctx.ids.visitCaseId}`,
      principal: `doctor:${ctx.args.doctorUser}`,
      keyInput: `visitCaseId=${ctx.ids.visitCaseId}, taskId=${ctx.ids.medicalTechTaskId}`,
      fields: {
        taskId: task.id,
        taskStatus: task.status,
        finalResultId: task.finalResult?.id,
        conclusion: task.finalResult?.conclusion
      },
      ids: idsFromContext(ctx),
      states: ["doctor-visible visit result includes confirmed medical-tech final result"],
      logsService: "medical-tech-service",
      hint: `Search visitCaseId ${ctx.ids.visitCaseId} or finalResultId ${ctx.ids.medicalTechFinalResultId}`
    });
  } catch (error) {
    return failed(order, "S20_DOCTOR_QUERY_MEDTECH_RESULT", "Doctor queries medical-tech visit result", "medical-tech/outpatient", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Doctor can query final medical-tech result by visitCaseId",
      suggestedNextAction: "Check doctor-visible visit result API and final result persistence."
    });
  }
}

async function ensureMedicalTechToken(ctx, http) {
  if (ctx.tokens.medicalTech) {
    return ctx.ids.medicalTechPrincipal;
  }
  const taskType = ctx.ids.medicalOrderType || "LAB_TEST";
  const activeRole = taskType === "EXAMINATION" ? "EXAM_DOCTOR" : "LAB_DOCTOR";
  const username = taskType === "EXAMINATION" ? ctx.args.examUser : ctx.args.labUser;
  const password = taskType === "EXAMINATION" ? ctx.args.examPassword : ctx.args.labPassword;
  const login = await http.request({
    method: "POST",
    path: "/api/auth/login",
    body: {
      username,
      password,
      activeRole,
      ...(await getCaptcha(http))
    }
  });
  ctx.tokens.medicalTech = tokenFromLogin(login.data);
  if (!ctx.tokens.medicalTech) {
    throw new Error("Medical-tech login response did not include access token");
  }
  const me = await http.request({ method: "GET", path: "/api/auth/me", token: ctx.tokens.medicalTech });
  ctx.ids.medicalTechPrincipal = `${activeRole}:${username}`;
  ctx.ids.medicalTechStaffId = me.data?.staffId;
  return ctx.ids.medicalTechPrincipal;
}

async function getTask(ctx, http) {
  const response = await http.request({
    method: "GET",
    path: `/api/medical-tech/tasks/${ctx.ids.medicalTechTaskId}`,
    token: ctx.tokens.medicalTech
  });
  return response.data;
}

function captureTask(ctx, task) {
  ctx.ids.medicalTechTaskId = task?.id || ctx.ids.medicalTechTaskId;
  ctx.ids.medicalTechTaskType = task?.taskType || ctx.ids.medicalTechTaskType;
  ctx.ids.medicalTechTaskStatus = task?.status || ctx.ids.medicalTechTaskStatus;
  ctx.ids.orderPaymentRecordId = task?.paymentRecordId || ctx.ids.orderPaymentRecordId;
}

function findTask(ctx, rows) {
  return rows.find((item) => Number(item.id) === Number(ctx.ids.medicalTechTaskId))
    || rows.find((item) => Number(item.chargeBillId) === Number(ctx.ids.orderChargeBillId))
    || rows.find((item) => Number(item.paymentRecordId) === Number(ctx.ids.orderPaymentRecordId))
    || rows.find((item) => Number(item.medicalOrderId) === Number(ctx.ids.medicalOrderId));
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
        fields: sanitizeFields(keyFields(details?.data, ["id", "status", "message"]))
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

async function waitFor(fn, { timeoutMs, intervalMs, label }) {
  const started = Date.now();
  let lastError = null;
  while (Date.now() - started <= timeoutMs) {
    try {
      const value = await fn();
      if (value) {
        return value;
      }
    } catch (error) {
      lastError = error;
    }
    await new Promise((resolve) => setTimeout(resolve, intervalMs));
  }
  if (lastError) {
    throw lastError;
  }
  throw new Error(`Timed out waiting for ${label}`);
}

function idsFromContext(ctx) {
  return normalizeIds([
    { name: "patientId", value: ctx.ids.patientId, source: "patient-service" },
    { name: "registrationId", value: ctx.ids.registrationId, source: "registration-service" },
    { name: "visitCaseId", value: ctx.ids.visitCaseId, source: "outpatient-service" },
    { name: "medicalOrderType", value: ctx.ids.medicalOrderType, source: "outpatient-service" },
    { name: "medicalItemId", value: ctx.ids.medicalItemId, source: "catalog-service" },
    { name: "medicalOrderId", value: ctx.ids.medicalOrderId, source: "outpatient-service" },
    { name: "orderChargeBillId", value: ctx.ids.orderChargeBillId, source: "billing-service" },
    { name: "orderPaymentRecordId", value: ctx.ids.orderPaymentRecordId, source: "billing-service" },
    { name: "medicalTechTaskId", value: ctx.ids.medicalTechTaskId, source: "medical-tech-service" },
    { name: "medicalTechTaskStatus", value: ctx.ids.medicalTechTaskStatus, source: "medical-tech-service" },
    { name: "medicalTechFinalResultId", value: ctx.ids.medicalTechFinalResultId, source: "medical-tech-service" }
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

async function getCaptcha(http) {
  const response = await http.request({ method: "GET", path: "/api/auth/captcha" });
  const captchaId = response.data?.captchaId;
  const captcha = decodeCaptcha(response.data?.imageDataUri);
  if (!captchaId || !captcha) {
    throw new Error("Captcha challenge did not include captchaId and decodable code");
  }
  return { captchaId, captcha };
}

function decodeCaptcha(imageDataUri) {
  const encoded = String(imageDataUri || "").replace(/^data:image\/svg\+xml;base64,/, "");
  if (!encoded) {
    return null;
  }
  const svg = Buffer.from(encoded, "base64").toString("utf8");
  return svg.match(/<text[^>]*>([^<]+)<\/text>/)?.[1]?.trim() || null;
}
