import { HttpError, keyFields, tokenFromLogin } from "../httpClient.mjs";
import { makeStep, nowIso } from "../context.mjs";

export async function runExtendedD(ctx, http, offset = 28) {
  const steps = [];
  await pushStep(steps, ctx, offset, () => confirmTreatmentOrder(ctx, http, offset + 1));
  await pushStep(steps, ctx, offset, () => payTreatmentBill(ctx, http, offset + 2));
  await pushStep(steps, ctx, offset, () => queryTreatmentTask(ctx, http, offset + 3));
  await pushStep(steps, ctx, offset, () => acceptAndStartTreatmentTask(ctx, http, offset + 4));
  await pushStep(steps, ctx, offset, () => completeTreatmentTask(ctx, http, offset + 5));
  await pushStep(steps, ctx, offset, () => queryCompletedTreatmentFacts(ctx, http, offset + 6));
  return steps;
}

async function pushStep(steps, ctx, offset, fn) {
  const previous = steps.find((step) => step.status === "failed" || step.status === "needs-decision");
  if (previous) {
    steps.push(makeStep(offset + steps.length + 1, `S${String(offset + steps.length + 1).padStart(2, "0")}_EXTENDED_D_BLOCKED`,
      "Blocked by earlier Extended-D step", previous.domain, {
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

async function confirmTreatmentOrder(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const item = await selectTreatmentItem(ctx, http);
    ctx.ids.treatmentItemId = item.id;
    ctx.ids.treatmentItemName = item.name;
    const response = await http.request({
      method: "POST",
      path: `/api/outpatient/visit-cases/${ctx.ids.visitCaseId}/medical-orders/confirm`,
      token: ctx.tokens.doctor,
      body: {
        orderType: "TREATMENT",
        itemId: item.id,
        itemName: item.name,
        quantity: 1,
        instructions: `E2E ${ctx.runId} treatment order`
      }
    });
    ctx.ids.treatmentMedicalOrderId = response.data?.id;
    ctx.ids.treatmentChargeBillId = response.data?.chargeBillId;
    if (ctx.ids.treatmentChargeBillId && !ctx.ids.chargeBillIds.includes(ctx.ids.treatmentChargeBillId)) {
      ctx.ids.chargeBillIds.push(ctx.ids.treatmentChargeBillId);
    }
    ctx.cleanup.push({ name: "treatmentMedicalOrder", value: String(ctx.ids.treatmentMedicalOrderId), source: "outpatient-service" });
    return passed(order, "S29_CONFIRM_TREATMENT_ORDER", "Confirm treatment order", "outpatient", startedAt, response, {
      method: "GET+POST",
      path: `/api/catalog/medical-items + /api/outpatient/visit-cases/${ctx.ids.visitCaseId}/medical-orders/confirm`,
      principal: `doctor:${ctx.args.doctorUser}`,
      keyInput: `itemId=${item.id}, itemName=${item.name}`,
      fields: keyFields(response.data, ["id", "visitCaseId", "orderType", "itemId", "itemName", "chargeBillId"]),
      ids: idsFromContext(ctx),
      states: ["outpatient returned treatment medicalOrderId and treatment chargeBillId"],
      logsService: "outpatient-service",
      hint: `Search treatmentMedicalOrderId ${ctx.ids.treatmentMedicalOrderId} or chargeBillId ${ctx.ids.treatmentChargeBillId}`
    });
  } catch (error) {
    return failed(order, "S29_CONFIRM_TREATMENT_ORDER", "Confirm treatment order", "outpatient", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Doctor can confirm an enabled TREATMENT medical item and receive a charge bill",
      suggestedNextAction: "Check catalog treatment item seed, outpatient treatment order validation, and billing charge-bill creation."
    });
  }
}

async function selectTreatmentItem(ctx, http) {
  const response = await http.request({
    method: "GET",
    path: "/api/catalog/medical-items",
    token: ctx.tokens.doctor,
    query: { itemType: "TREATMENT", status: "ENABLED", size: 50 }
  });
  const items = itemsFromCatalog(response);
  const preferred = ["门诊护理观察", "雾化吸入", "肌肉注射", "换药"]
    .map((name) => items.find((item) => String(item.name || "").includes(name)))
    .find(Boolean);
  const selected = preferred || items[0];
  if (!selected) {
    throw new Error("No enabled TREATMENT medical item returned by catalog");
  }
  return { ...selected, itemType: selected.itemType || "TREATMENT" };
}

function itemsFromCatalog(response) {
  return response.data?.items || response.data?.content || response.data?.records || [];
}

async function payTreatmentBill(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const bill = await waitFor(async () => {
      const response = await http.request({ method: "GET", path: "/api/billing/charge-bills", token: ctx.tokens.patient });
      const bills = Array.isArray(response.data) ? response.data : [];
      return bills.find((item) => Number(item.id) === Number(ctx.ids.treatmentChargeBillId))
        || bills.find((item) => Number(item.medicalOrderId) === Number(ctx.ids.treatmentMedicalOrderId));
    }, { timeoutMs: 15000, intervalMs: 1000, label: "treatment charge bill" });

    ctx.ids.treatmentChargeBillId = bill.id;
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
    ctx.ids.treatmentPaymentRecordId = payment.data?.paymentRecordId;
    return passed(order, "S30_PAY_TREATMENT_BILL", "Pay treatment bill", "billing", startedAt, payment, {
      method: "GET+POST",
      path: `/api/billing/charge-bills + /api/billing/charge-bills/${bill.id}/pay`,
      principal: "patient",
      keyInput: `chargeBillId=${bill.id}, treatmentMedicalOrderId=${ctx.ids.treatmentMedicalOrderId}`,
      fields: {
        billId: bill.id,
        billStatusBeforePay: bill.status,
        businessType: bill.businessType,
        paymentRecordId: payment.data?.paymentRecordId,
        paymentStatus: payment.data?.status
      },
      ids: idsFromContext(ctx),
      states: ["billing returned payment record for treatment bill", "billing dispatcher should create treatment task"],
      logsService: "billing-service",
      hint: `Search chargeBillId ${bill.id}, paymentRecordId ${ctx.ids.treatmentPaymentRecordId}, or traceId ${ctx.runId}`
    });
  } catch (error) {
    return failed(order, "S30_PAY_TREATMENT_BILL", "Pay treatment bill", "billing", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Patient can pay the treatment charge bill",
      suggestedNextAction: "Check treatment bill status, patient ownership, and billing payment event dispatch."
    });
  }
}

async function queryTreatmentTask(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const principal = await ensureTreatmentToken(ctx, http);
    const task = await waitFor(async () => {
      const response = await http.request({
        method: "GET",
        path: "/api/treatment/tasks",
        token: ctx.tokens.treatment,
        query: { taskType: "TREATMENT" }
      });
      const rows = Array.isArray(response.data) ? response.data : [];
      return findTreatmentTask(ctx, rows);
    }, { timeoutMs: 15000, intervalMs: 1000, label: "treatment task after treatment bill payment" });
    captureTreatmentTask(ctx, task);
    ctx.cleanup.push({ name: "treatmentTask", value: String(ctx.ids.treatmentTaskId), source: "treatment-service" });
    return passed(order, "S31_QUERY_TREATMENT_TASK", "Query generated treatment task", "treatment", startedAt,
      { method: "GET", path: "/api/treatment/tasks?taskType=TREATMENT", status: 200, businessCode: null, data: task }, {
        principal,
        keyInput: `chargeBillId=${ctx.ids.treatmentChargeBillId}, treatmentMedicalOrderId=${ctx.ids.treatmentMedicalOrderId}`,
        fields: keyFields(task, ["id", "taskNo", "taskType", "status", "medicalOrderId", "chargeBillId", "paymentRecordId", "itemName"]),
        ids: idsFromContext(ctx),
        states: [`treatment returned task ${task.id} generated from paid treatment bill`],
        logsService: "treatment-service",
        hint: `Search treatmentTaskId ${task.id} or chargeBillId ${ctx.ids.treatmentChargeBillId}`
      });
  } catch (error) {
    return failed(order, "S31_QUERY_TREATMENT_TASK", "Query generated treatment task", "treatment", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Billing payment event creates a treatment task visible through treatment task API",
      suggestedNextAction: "Check billing outbox dispatch to treatment internal payment-succeeded endpoint and treatment role permissions."
    });
  }
}

async function acceptAndStartTreatmentTask(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const accepted = await http.request({
      method: "POST",
      path: `/api/treatment/tasks/${ctx.ids.treatmentTaskId}/accept`,
      token: ctx.tokens.treatment
    });
    const started = await http.request({
      method: "POST",
      path: `/api/treatment/tasks/${ctx.ids.treatmentTaskId}/start`,
      token: ctx.tokens.treatment
    });
    captureTreatmentTask(ctx, started.data);
    return passed(order, "S32_ACCEPT_START_TREATMENT_TASK", "Accept and start treatment task", "treatment", startedAt, started, {
      method: "POST+POST",
      path: `/api/treatment/tasks/${ctx.ids.treatmentTaskId}/accept + /api/treatment/tasks/${ctx.ids.treatmentTaskId}/start`,
      principal: ctx.ids.treatmentPrincipal,
      keyInput: `taskId=${ctx.ids.treatmentTaskId}`,
      fields: {
        acceptedStatus: accepted.data?.status,
        startedStatus: started.data?.status,
        acceptedAt: started.data?.acceptedAt,
        startedAt: started.data?.startedAt
      },
      ids: idsFromContext(ctx),
      states: ["treatment task reached IN_PROGRESS"],
      logsService: "treatment-service",
      hint: `Search treatmentTaskId ${ctx.ids.treatmentTaskId}`
    });
  } catch (error) {
    return failed(order, "S32_ACCEPT_START_TREATMENT_TASK", "Accept and start treatment task", "treatment", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Treatment role can accept and start the generated treatment task",
      suggestedNextAction: "Check task lifecycle state and TREATMENT role permissions."
    });
  }
}

async function completeTreatmentTask(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "POST",
      path: `/api/treatment/tasks/${ctx.ids.treatmentTaskId}/complete`,
      token: ctx.tokens.treatment,
      body: {
        executionSummary: `E2E ${ctx.runId} completed ${ctx.ids.treatmentItemName || "treatment"} without adverse reaction.`,
        materialsUsed: "E2E smoke standard consumables"
      }
    });
    captureTreatmentTask(ctx, response.data);
    return passed(order, "S33_COMPLETE_TREATMENT_TASK", "Complete treatment task execution", "treatment", startedAt, response, {
      principal: ctx.ids.treatmentPrincipal,
      keyInput: `taskId=${ctx.ids.treatmentTaskId}`,
      fields: keyFields(response.data, ["id", "taskType", "status", "completedAt", "executionSummary", "itemName"]),
      ids: idsFromContext(ctx),
      states: ["treatment task reached COMPLETED and created execution record"],
      logsService: "treatment-service",
      hint: `Search treatmentTaskId ${ctx.ids.treatmentTaskId}`
    });
  } catch (error) {
    return failed(order, "S33_COMPLETE_TREATMENT_TASK", "Complete treatment task execution", "treatment", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Treatment task can be completed with execution summary and materials",
      suggestedNextAction: "Check task status, complete request validation, and treatment archive readiness callback."
    });
  }
}

async function queryCompletedTreatmentFacts(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const taskResponse = await http.request({
      method: "GET",
      path: `/api/treatment/tasks/${ctx.ids.treatmentTaskId}`,
      token: ctx.tokens.treatment
    });
    const recordsResponse = await http.request({
      method: "GET",
      path: `/api/treatment/tasks/${ctx.ids.treatmentTaskId}/execution-records`,
      token: ctx.tokens.treatment
    });
    const mineResponse = await http.request({
      method: "GET",
      path: "/api/treatment/tasks/mine",
      token: ctx.tokens.patient
    });
    const records = Array.isArray(recordsResponse.data) ? recordsResponse.data : [];
    const patientRows = Array.isArray(mineResponse.data) ? mineResponse.data : [];
    const patientTask = findTreatmentTask(ctx, patientRows);
    if (taskResponse.data?.status !== "COMPLETED") {
      throw new Error(`Treatment task ${ctx.ids.treatmentTaskId} status is ${taskResponse.data?.status}, expected COMPLETED`);
    }
    if (!records.length) {
      throw new Error(`Treatment task ${ctx.ids.treatmentTaskId} did not expose execution records`);
    }
    if (!patientTask || patientTask.status !== "COMPLETED") {
      throw new Error(`Patient treatment task query did not include COMPLETED task ${ctx.ids.treatmentTaskId}`);
    }
    ctx.ids.treatmentExecutionRecordId = records[0]?.id;
    return passed(order, "S34_QUERY_COMPLETED_TREATMENT_FACTS", "Query completed treatment facts", "treatment", startedAt, taskResponse, {
      method: "GET+GET+GET",
      path: `/api/treatment/tasks/${ctx.ids.treatmentTaskId} + /api/treatment/tasks/${ctx.ids.treatmentTaskId}/execution-records + /api/treatment/tasks/mine`,
      principal: `${ctx.ids.treatmentPrincipal} + patient`,
      keyInput: `taskId=${ctx.ids.treatmentTaskId}, patientId=${ctx.ids.patientId}`,
      fields: {
        taskStatus: taskResponse.data?.status,
        executionRecordId: ctx.ids.treatmentExecutionRecordId,
        executionRecordCount: records.length,
        patientVisibleStatus: patientTask.status
      },
      ids: idsFromContext(ctx),
      states: ["operator task query shows COMPLETED", "execution records are persisted", "patient-visible treatment list shows COMPLETED task"],
      logsService: "treatment-service",
      hint: `Search treatmentTaskId ${ctx.ids.treatmentTaskId} or executionRecordId ${ctx.ids.treatmentExecutionRecordId}`
    });
  } catch (error) {
    return failed(order, "S34_QUERY_COMPLETED_TREATMENT_FACTS", "Query completed treatment facts", "treatment", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Completed treatment task and execution record are queryable from backend APIs",
      suggestedNextAction: "Check treatment task persistence, execution record creation, and patient read visibility."
    });
  }
}

async function ensureTreatmentToken(ctx, http) {
  if (ctx.tokens.treatment) {
    return ctx.ids.treatmentPrincipal;
  }
  const login = await http.request({
    method: "POST",
    path: "/api/auth/login",
    body: {
      username: ctx.args.treatmentUser,
      password: ctx.args.treatmentPassword,
      activeRole: "TREATMENT",
      ...(await getCaptcha(http))
    }
  });
  ctx.tokens.treatment = tokenFromLogin(login.data);
  if (!ctx.tokens.treatment) {
    throw new Error("Treatment login response did not include access token");
  }
  const me = await http.request({ method: "GET", path: "/api/auth/me", token: ctx.tokens.treatment });
  ctx.ids.treatmentPrincipal = `TREATMENT:${ctx.args.treatmentUser}`;
  ctx.ids.treatmentStaffId = me.data?.staffId;
  return ctx.ids.treatmentPrincipal;
}

function captureTreatmentTask(ctx, task) {
  ctx.ids.treatmentTaskId = task?.id || ctx.ids.treatmentTaskId;
  ctx.ids.treatmentTaskNo = task?.taskNo || ctx.ids.treatmentTaskNo;
  ctx.ids.treatmentTaskStatus = task?.status || ctx.ids.treatmentTaskStatus;
  ctx.ids.treatmentPaymentRecordId = task?.paymentRecordId || ctx.ids.treatmentPaymentRecordId;
}

function findTreatmentTask(ctx, rows) {
  return rows.find((item) => Number(item.id) === Number(ctx.ids.treatmentTaskId))
    || rows.find((item) => Number(item.chargeBillId) === Number(ctx.ids.treatmentChargeBillId))
    || rows.find((item) => Number(item.paymentRecordId) === Number(ctx.ids.treatmentPaymentRecordId))
    || rows.find((item) => Number(item.medicalOrderId) === Number(ctx.ids.treatmentMedicalOrderId));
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
    { name: "treatmentItemId", value: ctx.ids.treatmentItemId, source: "catalog-service" },
    { name: "treatmentMedicalOrderId", value: ctx.ids.treatmentMedicalOrderId, source: "outpatient-service" },
    { name: "treatmentChargeBillId", value: ctx.ids.treatmentChargeBillId, source: "billing-service" },
    { name: "treatmentPaymentRecordId", value: ctx.ids.treatmentPaymentRecordId, source: "billing-service" },
    { name: "treatmentTaskId", value: ctx.ids.treatmentTaskId, source: "treatment-service" },
    { name: "treatmentTaskStatus", value: ctx.ids.treatmentTaskStatus, source: "treatment-service" },
    { name: "treatmentExecutionRecordId", value: ctx.ids.treatmentExecutionRecordId, source: "treatment-service" }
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
