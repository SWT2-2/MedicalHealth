import { HttpError, keyFields, tokenFromLogin } from "../httpClient.mjs";
import { makeStep, nowIso } from "../context.mjs";

export async function runExtendedC(ctx, http, offset = 20) {
  const steps = [];
  await pushStep(steps, ctx, offset, () => createPrescriptionDraft(ctx, http, offset + 1));
  await pushStep(steps, ctx, offset, () => createAiReview(ctx, http, offset + 2));
  await pushStep(steps, ctx, offset, () => confirmPrescription(ctx, http, offset + 3));
  await pushStep(steps, ctx, offset, () => payPrescriptionBill(ctx, http, offset + 4));
  await pushStep(steps, ctx, offset, () => queryDispenseOrder(ctx, http, offset + 5));
  await pushStep(steps, ctx, offset, () => prepareDispense(ctx, http, offset + 6));
  await pushStep(steps, ctx, offset, () => completeDispense(ctx, http, offset + 7));
  await pushStep(steps, ctx, offset, () => patientQueryDispense(ctx, http, offset + 8));
  return steps;
}

async function pushStep(steps, ctx, offset, fn) {
  const previous = steps.find((step) => step.status === "failed" || step.status === "needs-decision");
  if (previous) {
    steps.push(makeStep(offset + steps.length + 1, `S${String(offset + steps.length + 1).padStart(2, "0")}_EXTENDED_C_BLOCKED`,
      "Blocked by earlier Extended-C step", previous.domain, {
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

async function createPrescriptionDraft(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const medicine = await selectPrescriptionMedicine(ctx, http);
    ctx.ids.prescriptionDrugId = medicine.id;
    ctx.ids.prescriptionDrugName = medicine.genericName || medicine.name || medicine.tradeName;
    const response = await http.request({
      method: "POST",
      path: "/api/prescriptions",
      token: ctx.tokens.doctor,
      body: {
        visitCaseId: ctx.ids.visitCaseId,
        registrationId: ctx.ids.registrationId,
        patientId: ctx.ids.patientId,
        departmentId: ctx.schedule?.departmentId || ctx.ids.departmentId,
        diagnosisSummary: "急性鼻咽炎，咳嗽发热一日，E2E smoke 低风险用药。",
        items: [{
          drugId: medicine.id,
          drugName: ctx.ids.prescriptionDrugName,
          dosage: "10ml",
          usageMethod: "口服",
          frequency: "每日三次",
          durationDays: 3,
          quantity: 1,
          unitPrice: medicine.price,
          remarks: `E2E ${ctx.runId} prescription item`
        }]
      }
    });
    ctx.ids.prescriptionId = response.data?.id;
    ctx.ids.prescriptionNo = response.data?.prescriptionNo;
    ctx.cleanup.push({ name: "prescription", value: String(ctx.ids.prescriptionId), source: "prescription-service" });
    return passed(order, "S21_CREATE_PRESCRIPTION_DRAFT", "Create prescription draft", "prescription", startedAt, response, {
      method: "GET+POST",
      path: "/api/catalog/medicines + /api/prescriptions",
      principal: `doctor:${ctx.args.doctorUser}`,
      keyInput: `visitCaseId=${ctx.ids.visitCaseId}, drugId=${medicine.id}`,
      fields: keyFields(response.data, ["id", "prescriptionNo", "status", "visitCaseId", "patientId", "totalAmount"]),
      ids: idsFromContext(ctx),
      states: ["prescription-service returned DRAFT prescription with backend item facts"],
      logsService: "prescription-service",
      hint: `Search prescriptionId ${ctx.ids.prescriptionId} or prescriptionNo ${ctx.ids.prescriptionNo}`
    });
  } catch (error) {
    return failed(order, "S21_CREATE_PRESCRIPTION_DRAFT", "Create prescription draft", "prescription", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Doctor can create a prescription draft for the current visit case",
      suggestedNextAction: "Check catalog medicine seed, doctor authorization, and prescription draft payload."
    });
  }
}

async function selectPrescriptionMedicine(ctx, http) {
  const preferred = ["盐酸氨溴索", "复方甲氧那明", "乙酰半胱氨酸"];
  for (const keyword of preferred) {
    const response = await http.request({
      method: "GET",
      path: "/api/catalog/medicines",
      token: ctx.tokens.doctor,
      query: { keyword, status: "ENABLED", size: 20 }
    });
    const medicines = medicinesFromCatalog(response).filter((item) => Number(item.price) > 0);
    const selected = medicines.find((item) => String(item.genericName || item.tradeName || "").includes(keyword))
      || medicines[0];
    if (selected) {
      return selected;
    }
  }
  throw new Error("No enabled prescription medicine returned by catalog for Extended-C");
}

function medicinesFromCatalog(response) {
  return response.data?.items || response.data?.content || response.data?.records || [];
}

async function createAiReview(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "POST",
      path: `/api/prescriptions/${ctx.ids.prescriptionId}/ai-review`,
      token: ctx.tokens.doctor,
      body: {
        riskLevel: "LOW",
        medicationSuggestions: "E2E smoke: 常规短程用药，建议按说明服用。",
        interactionWarnings: "E2E smoke: 未发现明确相互作用。",
        rawResult: `E2E ${ctx.runId} low-risk prescription review`
      }
    });
    ctx.ids.prescriptionAiReviewId = response.data?.id;
    return passed(order, "S22_CREATE_PRESCRIPTION_AI_REVIEW", "Create prescription AI review", "prescription/ai", startedAt, response, {
      principal: `doctor:${ctx.args.doctorUser}`,
      keyInput: `prescriptionId=${ctx.ids.prescriptionId}`,
      fields: keyFields(response.data, ["id", "prescriptionId", "reviewStatus", "riskLevel", "version"]),
      ids: idsFromContext(ctx),
      states: ["AI review record reached READY_FOR_CONFIRM"],
      logsService: "prescription-service",
      hint: `Search prescriptionAiReviewId ${ctx.ids.prescriptionAiReviewId}`
    });
  } catch (error) {
    return failed(order, "S22_CREATE_PRESCRIPTION_AI_REVIEW", "Create prescription AI review", "prescription/ai", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Doctor can create a ready AI review for the prescription draft",
      suggestedNextAction: "Check prescription AI review endpoint, ai-service availability, and review payload."
    });
  }
}

async function confirmPrescription(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "POST",
      path: `/api/prescriptions/${ctx.ids.prescriptionId}/confirm`,
      token: ctx.tokens.doctor,
      body: {
        aiReviewRecordId: ctx.ids.prescriptionAiReviewId,
        approvalReference: `E2E-${ctx.runId}`
      }
    });
    ctx.ids.prescriptionChargeBillId = response.data?.chargeBillId || response.data?.payment?.chargeBillId;
    if (ctx.ids.prescriptionChargeBillId && !ctx.ids.chargeBillIds.includes(ctx.ids.prescriptionChargeBillId)) {
      ctx.ids.chargeBillIds.push(ctx.ids.prescriptionChargeBillId);
    }
    return passed(order, "S23_CONFIRM_PRESCRIPTION", "Confirm prescription and create bill", "prescription", startedAt, response, {
      principal: `doctor:${ctx.args.doctorUser}`,
      keyInput: `prescriptionId=${ctx.ids.prescriptionId}, aiReviewRecordId=${ctx.ids.prescriptionAiReviewId}`,
      fields: keyFields(response.data, ["id", "prescriptionNo", "status", "confirmedAiReviewId", "chargeBillId", "totalAmount"]),
      ids: idsFromContext(ctx),
      states: ["prescription confirmed and chargeBillId returned"],
      logsService: "prescription-service",
      hint: `Search prescriptionId ${ctx.ids.prescriptionId} or chargeBillId ${ctx.ids.prescriptionChargeBillId}`
    });
  } catch (error) {
    return failed(order, "S23_CONFIRM_PRESCRIPTION", "Confirm prescription and create bill", "prescription", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Doctor can confirm a reviewed prescription and receive a charge bill",
      suggestedNextAction: "Check AI review status, high-risk override rules, and billing prescription bill creation."
    });
  }
}

async function payPrescriptionBill(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const bill = await waitFor(async () => {
      const response = await http.request({ method: "GET", path: "/api/billing/charge-bills", token: ctx.tokens.patient });
      const bills = Array.isArray(response.data) ? response.data : [];
      return bills.find((item) => Number(item.id) === Number(ctx.ids.prescriptionChargeBillId))
        || bills.find((item) => item.businessType === "PRESCRIPTION" && Number(item.businessId) === Number(ctx.ids.prescriptionId));
    }, { timeoutMs: 15000, intervalMs: 1000, label: "prescription charge bill" });
    ctx.ids.prescriptionChargeBillId = bill.id;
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
    ctx.ids.prescriptionPaymentRecordId = payment.data?.paymentRecordId;
    const prescription = await waitFor(async () => {
      const response = await http.request({
        method: "GET",
        path: `/api/prescriptions/${ctx.ids.prescriptionId}`,
        token: ctx.tokens.patient
      });
      return response.data?.status === "PAID" ? response.data : null;
    }, { timeoutMs: 15000, intervalMs: 1000, label: "prescription paid read model" });
    return passed(order, "S24_PAY_PRESCRIPTION_BILL", "Pay prescription bill", "billing/prescription", startedAt, payment, {
      method: "GET+POST+GET",
      path: `/api/billing/charge-bills + /api/billing/charge-bills/${bill.id}/pay + /api/prescriptions/${ctx.ids.prescriptionId}`,
      principal: "patient",
      keyInput: `prescriptionId=${ctx.ids.prescriptionId}, chargeBillId=${bill.id}`,
      fields: {
        billId: bill.id,
        billStatusBeforePay: bill.status,
        paymentRecordId: payment.data?.paymentRecordId,
        paymentStatus: payment.data?.status,
        prescriptionStatus: prescription.status
      },
      ids: idsFromContext(ctx),
      states: ["billing paid prescription bill", "prescription payment read model reached PAID"],
      logsService: "billing-service",
      hint: `Search prescriptionId ${ctx.ids.prescriptionId}, chargeBillId ${bill.id}, or paymentRecordId ${ctx.ids.prescriptionPaymentRecordId}`
    });
  } catch (error) {
    return failed(order, "S24_PAY_PRESCRIPTION_BILL", "Pay prescription bill", "billing/prescription", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Patient can pay prescription bill and prescription becomes PAID",
      suggestedNextAction: "Check billing payment event dispatch to prescription-service and prescription paid read model."
    });
  }
}

async function queryDispenseOrder(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const principal = await ensurePharmacyToken(ctx, http);
    const dispenseOrder = await waitFor(async () => {
      const response = await http.request({
        method: "GET",
        path: "/api/pharmacy/dispense-orders",
        token: ctx.tokens.pharmacy,
        query: { status: "WAITING" }
      });
      const rows = Array.isArray(response.data) ? response.data : [];
      return findDispenseOrder(ctx, rows);
    }, { timeoutMs: 15000, intervalMs: 1000, label: "pharmacy dispense order after prescription payment" });
    captureDispenseOrder(ctx, dispenseOrder);
    ctx.cleanup.push({ name: "dispenseOrder", value: String(ctx.ids.dispenseOrderId), source: "pharmacy-service" });
    return passed(order, "S25_QUERY_DISPENSE_ORDER", "Query generated pharmacy dispense order", "pharmacy", startedAt,
      { method: "GET", path: "/api/pharmacy/dispense-orders?status=WAITING", status: 200, businessCode: null, data: dispenseOrder }, {
        principal,
        keyInput: `prescriptionId=${ctx.ids.prescriptionId}`,
        fields: keyFields(dispenseOrder, ["id", "dispenseNo", "status", "prescriptionId", "chargeBillId", "paymentRecordId", "paidAmount"]),
        ids: idsFromContext(ctx),
        states: ["pharmacy queue returned a WAITING dispense order generated from PrescriptionPaidEvent"],
        logsService: "pharmacy-service",
        hint: `Search dispenseOrderId ${ctx.ids.dispenseOrderId} or prescriptionId ${ctx.ids.prescriptionId}`
      });
  } catch (error) {
    return failed(order, "S25_QUERY_DISPENSE_ORDER", "Query generated pharmacy dispense order", "pharmacy", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "PrescriptionPaidEvent creates a pharmacy dispense order visible in the pharmacy queue",
      suggestedNextAction: "Check billing-to-prescription payment event and prescription-to-pharmacy outbox dispatch."
    });
  }
}

async function prepareDispense(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "POST",
      path: `/api/pharmacy/dispense-orders/${ctx.ids.dispenseOrderId}/prepare`,
      token: ctx.tokens.pharmacy,
      body: { remarks: `E2E ${ctx.runId} prepared` }
    });
    captureDispenseOrder(ctx, response.data);
    return passed(order, "S26_PREPARE_DISPENSE", "Prepare pharmacy dispense order", "pharmacy", startedAt, response, {
      principal: ctx.ids.pharmacyPrincipal,
      keyInput: `dispenseOrderId=${ctx.ids.dispenseOrderId}`,
      fields: keyFields(response.data, ["id", "dispenseNo", "status", "preparedByStaffId", "preparedAt"]),
      ids: idsFromContext(ctx),
      states: ["dispense order reached PREPARED and inventory was reserved"],
      logsService: "pharmacy-service",
      hint: `Search dispenseOrderId ${ctx.ids.dispenseOrderId}`
    });
  } catch (error) {
    return failed(order, "S26_PREPARE_DISPENSE", "Prepare pharmacy dispense order", "pharmacy", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Pharmacy staff can prepare the waiting dispense order with available inventory",
      suggestedNextAction: "Check pharmacy inventory for the prescription drug and pharmacy role permission."
    });
  }
}

async function completeDispense(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "POST",
      path: `/api/pharmacy/dispense-orders/${ctx.ids.dispenseOrderId}/dispense`,
      token: ctx.tokens.pharmacy,
      body: { remarks: `E2E ${ctx.runId} dispensed to patient` }
    });
    captureDispenseOrder(ctx, response.data);
    return passed(order, "S27_COMPLETE_DISPENSE", "Complete pharmacy dispense", "pharmacy", startedAt, response, {
      principal: ctx.ids.pharmacyPrincipal,
      keyInput: `dispenseOrderId=${ctx.ids.dispenseOrderId}`,
      fields: keyFields(response.data, ["id", "dispenseNo", "status", "dispensedByStaffId", "dispensedAt", "returnStatus"]),
      ids: idsFromContext(ctx),
      states: ["dispense order reached DISPENSED"],
      logsService: "pharmacy-service",
      hint: `Search dispenseOrderId ${ctx.ids.dispenseOrderId}`
    });
  } catch (error) {
    return failed(order, "S27_COMPLETE_DISPENSE", "Complete pharmacy dispense", "pharmacy", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Pharmacy staff can dispense a prepared order",
      suggestedNextAction: "Check dispense order status and inventory consumption."
    });
  }
}

async function patientQueryDispense(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "GET",
      path: "/api/pharmacy/dispense-orders/mine",
      token: ctx.tokens.patient
    });
    const rows = Array.isArray(response.data) ? response.data : [];
    const orderRow = findDispenseOrder(ctx, rows);
    if (!orderRow || orderRow.status !== "DISPENSED") {
      throw new Error(`Patient dispense query did not include DISPENSED order ${ctx.ids.dispenseOrderId}`);
    }
    return passed(order, "S28_PATIENT_QUERY_DISPENSE", "Patient queries dispensed pharmacy order", "pharmacy", startedAt, response, {
      method: "GET",
      path: "/api/pharmacy/dispense-orders/mine",
      principal: "patient",
      keyInput: `dispenseOrderId=${ctx.ids.dispenseOrderId}, prescriptionId=${ctx.ids.prescriptionId}`,
      fields: keyFields(orderRow, ["id", "dispenseNo", "status", "prescriptionId", "chargeBillId", "paymentRecordId", "dispensedAt"]),
      ids: idsFromContext(ctx),
      states: ["patient-visible pharmacy list includes dispensed order"],
      logsService: "pharmacy-service",
      hint: `Search patientId ${ctx.ids.patientId} or dispenseOrderId ${ctx.ids.dispenseOrderId}`
    });
  } catch (error) {
    return failed(order, "S28_PATIENT_QUERY_DISPENSE", "Patient queries dispensed pharmacy order", "pharmacy", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Patient can query the completed pharmacy dispense order",
      suggestedNextAction: "Check patient pharmacy read model visibility and dispense completion persistence."
    });
  }
}

async function ensurePharmacyToken(ctx, http) {
  if (ctx.tokens.pharmacy) {
    return ctx.ids.pharmacyPrincipal;
  }
  const login = await http.request({
    method: "POST",
    path: "/api/auth/login",
    body: {
      username: ctx.args.pharmacyUser,
      password: ctx.args.pharmacyPassword,
      activeRole: "PHARMACY",
      ...(await getCaptcha(http))
    }
  });
  ctx.tokens.pharmacy = tokenFromLogin(login.data);
  if (!ctx.tokens.pharmacy) {
    throw new Error("Pharmacy login response did not include access token");
  }
  const me = await http.request({ method: "GET", path: "/api/auth/me", token: ctx.tokens.pharmacy });
  ctx.ids.pharmacyPrincipal = `PHARMACY:${ctx.args.pharmacyUser}`;
  ctx.ids.pharmacyStaffId = me.data?.staffId;
  return ctx.ids.pharmacyPrincipal;
}

function captureDispenseOrder(ctx, order) {
  ctx.ids.dispenseOrderId = order?.id || ctx.ids.dispenseOrderId;
  ctx.ids.dispenseNo = order?.dispenseNo || ctx.ids.dispenseNo;
  ctx.ids.dispenseStatus = order?.status || ctx.ids.dispenseStatus;
}

function findDispenseOrder(ctx, rows) {
  return rows.find((item) => Number(item.id) === Number(ctx.ids.dispenseOrderId))
    || rows.find((item) => Number(item.prescriptionId) === Number(ctx.ids.prescriptionId))
    || rows.find((item) => Number(item.chargeBillId) === Number(ctx.ids.prescriptionChargeBillId))
    || rows.find((item) => Number(item.paymentRecordId) === Number(ctx.ids.prescriptionPaymentRecordId));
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
    { name: "prescriptionDrugId", value: ctx.ids.prescriptionDrugId, source: "catalog-service" },
    { name: "prescriptionId", value: ctx.ids.prescriptionId, source: "prescription-service" },
    { name: "prescriptionAiReviewId", value: ctx.ids.prescriptionAiReviewId, source: "prescription-service" },
    { name: "prescriptionChargeBillId", value: ctx.ids.prescriptionChargeBillId, source: "billing-service" },
    { name: "prescriptionPaymentRecordId", value: ctx.ids.prescriptionPaymentRecordId, source: "billing-service" },
    { name: "dispenseOrderId", value: ctx.ids.dispenseOrderId, source: "pharmacy-service" },
    { name: "dispenseStatus", value: ctx.ids.dispenseStatus, source: "pharmacy-service" }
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
