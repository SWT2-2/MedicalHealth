import { HttpError, keyFields, tokenFromLogin } from "../httpClient.mjs";
import { makeStep, nowIso } from "../context.mjs";

export async function runExtendedA(ctx, http, offset = 8) {
  const steps = [];
  await pushStep(steps, ctx, offset, () => doctorLogin(ctx, http, offset + 1));
  await pushStep(steps, ctx, offset, () => saveInitial(ctx, http, offset + 2));
  await pushStep(steps, ctx, offset, () => saveDiagnosis(ctx, http, offset + 3));
  await pushStep(steps, ctx, offset, () => confirmMedicalOrder(ctx, http, offset + 4));
  await pushStep(steps, ctx, offset, () => queryOrderBill(ctx, http, offset + 5));
  return steps;
}

async function pushStep(steps, ctx, offset, fn) {
  const previous = steps.find((step) => step.status === "failed" || step.status === "needs-decision");
  if (previous) {
    steps.push(makeStep(offset + steps.length + 1, `S${String(offset + steps.length + 1).padStart(2, "0")}_EXTENDED_A_BLOCKED`,
      "Blocked by earlier Extended-A step", previous.domain, {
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

async function doctorLogin(ctx, http, order) {
  const startedAt = nowIso();
  try {
    if (!ctx.tokens.doctor) {
      const captcha = await getCaptcha(http);
      const login = await http.request({
        method: "POST",
        path: "/api/auth/login",
        body: {
          username: ctx.args.doctorUser,
          password: ctx.args.doctorPassword,
          activeRole: "DOCTOR",
          captchaId: captcha.captchaId,
          captcha: captcha.captcha
        }
      });
      ctx.tokens.doctor = tokenFromLogin(login.data);
    }
    if (!ctx.tokens.doctor) {
      throw new Error("Doctor login response did not include access token");
    }
    const me = await http.request({ method: "GET", path: "/api/auth/me", token: ctx.tokens.doctor });
    return passed(order, "S09_DOCTOR_LOGIN", "Login doctor for Extended-A", "gateway/auth", startedAt, me, {
      method: "POST+GET",
      path: "/api/auth/login + /api/auth/me",
      principal: `doctor:${ctx.args.doctorUser}`,
      keyInput: "activeRole=DOCTOR",
      fields: keyFields(me.data, ["accountId", "username", "activeRole", "staffId", "profileId"]),
      ids: idsFromContext(ctx),
      states: ["doctor token is available for outpatient commands"],
      logsService: "auth-service",
      hint: `Search doctor username ${ctx.args.doctorUser}`
    });
  } catch (error) {
    return failed(order, "S09_DOCTOR_LOGIN", "Login doctor for Extended-A", "gateway/auth", startedAt, error, {
      expected: "Doctor login succeeds and /api/auth/me confirms active DOCTOR role",
      suggestedNextAction: "Check doctor seed account, captcha handling, and auth token claims."
    });
  }
}

async function saveInitial(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "PUT",
      path: `/api/outpatient/visit-cases/${ctx.ids.visitCaseId}/initial-consultation`,
      token: ctx.tokens.doctor,
      body: {
        chiefComplaint: `E2E ${ctx.runId} cough and fever`,
        presentIllness: "Runtime smoke patient reports cough and fever for one day.",
        physicalExam: "No severe abnormality recorded by smoke test."
      }
    });
    ctx.ids.initialConsultationId = response.data?.id;
    return passed(order, "S10_SAVE_INITIAL", "Save initial consultation", "outpatient", startedAt, response, {
      principal: `doctor:${ctx.args.doctorUser}`,
      keyInput: `visitCaseId=${ctx.ids.visitCaseId}`,
      fields: keyFields(response.data, ["id", "visitCaseId", "chiefComplaint", "version"]),
      ids: idsFromContext(ctx),
      states: ["outpatient returned initial consultation id"],
      logsService: "outpatient-service",
      hint: `Search visitCaseId ${ctx.ids.visitCaseId}`
    });
  } catch (error) {
    return failed(order, "S10_SAVE_INITIAL", "Save initial consultation", "outpatient", startedAt, error, {
      expected: "Doctor can save initial consultation for accepted visitCaseId",
      suggestedNextAction: "Check outpatient visit access and initial consultation payload."
    });
  }
}

async function saveDiagnosis(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "POST",
      path: `/api/outpatient/visit-cases/${ctx.ids.visitCaseId}/diagnoses`,
      token: ctx.tokens.doctor,
      body: {
        diagnosisCode: "J00",
        diagnosisName: "急性鼻咽炎",
        primaryDiagnosis: true
      }
    });
    ctx.ids.diagnosisId = response.data?.id;
    return passed(order, "S11_SAVE_DIAGNOSIS", "Save diagnosis", "outpatient", startedAt, response, {
      principal: `doctor:${ctx.args.doctorUser}`,
      keyInput: `visitCaseId=${ctx.ids.visitCaseId}, diagnosisName=急性鼻咽炎`,
      fields: keyFields(response.data, ["id", "visitCaseId", "diagnosisCode", "diagnosisName", "primaryDiagnosis"]),
      ids: idsFromContext(ctx),
      states: ["outpatient returned diagnosis id"],
      logsService: "outpatient-service",
      hint: `Search diagnosisId ${ctx.ids.diagnosisId}`
    });
  } catch (error) {
    return failed(order, "S11_SAVE_DIAGNOSIS", "Save diagnosis", "outpatient", startedAt, error, {
      expected: "Doctor can save a primary diagnosis for accepted visitCaseId",
      suggestedNextAction: "Check outpatient diagnosis command and doctor authorization."
    });
  }
}

async function confirmMedicalOrder(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const item = await selectSafeMedicalItem(ctx, http);
    ctx.ids.medicalItemId = item.id;
    const response = await http.request({
      method: "POST",
      path: `/api/outpatient/visit-cases/${ctx.ids.visitCaseId}/medical-orders/confirm`,
      token: ctx.tokens.doctor,
      body: {
        orderType: item.itemType,
        itemId: item.id,
        itemName: item.name,
        quantity: 1,
        instructions: `E2E ${ctx.runId} low-risk ${item.itemType} order`
      }
    });
    ctx.ids.medicalOrderId = response.data?.id;
    ctx.ids.medicalOrderType = response.data?.orderType;
    ctx.ids.medicalOrderItemName = response.data?.itemName;
    ctx.ids.orderChargeBillId = response.data?.chargeBillId;
    if (ctx.ids.orderChargeBillId && !ctx.ids.chargeBillIds.includes(ctx.ids.orderChargeBillId)) {
      ctx.ids.chargeBillIds.push(ctx.ids.orderChargeBillId);
    }
    ctx.cleanup.push({ name: "medicalOrder", value: String(ctx.ids.medicalOrderId), source: "outpatient-service" });
    return passed(order, "S12_CONFIRM_MEDICAL_ORDER", "Confirm one medical order", "outpatient", startedAt, response, {
      method: "GET+POST",
      path: `/api/catalog/medical-items + /api/outpatient/visit-cases/${ctx.ids.visitCaseId}/medical-orders/confirm`,
      principal: `doctor:${ctx.args.doctorUser}`,
      keyInput: `itemId=${item.id}, itemType=${item.itemType}, itemName=${item.name}`,
      fields: keyFields(response.data, ["id", "visitCaseId", "orderType", "itemId", "itemName", "chargeBillId"]),
      ids: idsFromContext(ctx),
      states: ["outpatient returned medicalOrderId and chargeBillId"],
      logsService: "outpatient-service",
      hint: `Search medicalOrderId ${ctx.ids.medicalOrderId} or chargeBillId ${ctx.ids.orderChargeBillId}`
    });
  } catch (error) {
    return failed(order, "S12_CONFIRM_MEDICAL_ORDER", "Confirm one medical order", "outpatient", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Doctor can confirm an enabled medical item as an order and receive chargeBillId",
      suggestedNextAction: "Check catalog medical item seed, outpatient order confirmation, and billing charge-bill creation."
    });
  }
}

async function selectSafeMedicalItem(ctx, http) {
  const queries = [
    { itemType: "LAB_TEST", preferredNames: ["血常规", "电解质", "C反应", "血糖"] },
    { itemType: "EXAMINATION", preferredNames: ["超声", "心电图"] },
    { itemType: "TREATMENT", preferredNames: ["观察", "护理"] }
  ];
  for (const query of queries) {
    const response = await http.request({
      method: "GET",
      path: "/api/catalog/medical-items",
      token: ctx.tokens.doctor,
      query: { itemType: query.itemType, status: "ENABLED", size: 50 }
    });
    const items = itemsFromCatalog(response).filter(isSafeMedicalItem);
    const preferred = query.preferredNames
      .map((name) => items.find((item) => String(item.name || "").includes(name)))
      .find(Boolean);
    const selected = preferred || items[0];
    if (selected) {
      return { ...selected, itemType: selected.itemType || query.itemType };
    }
  }
  throw new Error("No safe enabled medical item returned by catalog for the ordinary-cold Extended-A scenario");
}

function itemsFromCatalog(response) {
  return response.data?.items || response.data?.content || response.data?.records || [];
}

function isSafeMedicalItem(item) {
  const label = `${item?.name || ""} ${item?.itemCode || item?.item_code || ""}`;
  return !/(CT|MRI|磁共振|增强|造影|胸部CT|低剂量CT)/i.test(label);
}

async function queryOrderBill(ctx, http, order) {
  const startedAt = nowIso();
  try {
    const response = await http.request({
      method: "GET",
      path: "/api/billing/charge-bills",
      token: ctx.tokens.patient
    });
    const bills = Array.isArray(response.data) ? response.data : [];
    const bill = bills.find((item) => Number(item.id) === Number(ctx.ids.orderChargeBillId))
      || bills.find((item) => Number(item.medicalOrderId) === Number(ctx.ids.medicalOrderId));
    if (!bill) {
      throw new Error(`Medical order bill ${ctx.ids.orderChargeBillId || ctx.ids.medicalOrderId} not visible to patient billing query`);
    }
    return passed(order, "S13_QUERY_ORDER_BILL", "Query medical order bill", "billing", startedAt, response, {
      method: "GET",
      path: "/api/billing/charge-bills",
      principal: "patient",
      keyInput: `medicalOrderId=${ctx.ids.medicalOrderId}, chargeBillId=${ctx.ids.orderChargeBillId}`,
      fields: keyFields(bill, ["id", "businessType", "medicalOrderId", "visitCaseId", "registrationId", "status", "itemName", "totalAmount"]),
      ids: idsFromContext(ctx),
      states: [`patient billing query returned medical order bill ${bill.id}`],
      logsService: "billing-service",
      hint: `Search chargeBillId ${bill.id}`
    });
  } catch (error) {
    return failed(order, "S13_QUERY_ORDER_BILL", "Query medical order bill", "billing", startedAt, error, {
      ids: idsFromContext(ctx),
      expected: "Patient-visible billing list includes the confirmed medical order charge bill",
      suggestedNextAction: "Check billing visibility for medical order bills and outpatient-to-billing charge creation."
    });
  }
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

function idsFromContext(ctx) {
  return normalizeIds([
    { name: "patientId", value: ctx.ids.patientId, source: "patient-service" },
    { name: "preConsultationSessionId", value: ctx.ids.preConsultationSessionId, source: "patient-service" },
    { name: "registrationId", value: ctx.ids.registrationId, source: "registration-service" },
    { name: "visitCaseId", value: ctx.ids.visitCaseId, source: "outpatient-service" },
    { name: "initialConsultationId", value: ctx.ids.initialConsultationId, source: "outpatient-service" },
    { name: "diagnosisId", value: ctx.ids.diagnosisId, source: "outpatient-service" },
    { name: "medicalItemId", value: ctx.ids.medicalItemId, source: "catalog-service" },
    { name: "medicalOrderType", value: ctx.ids.medicalOrderType, source: "outpatient-service" },
    { name: "medicalOrderId", value: ctx.ids.medicalOrderId, source: "outpatient-service" },
    { name: "orderChargeBillId", value: ctx.ids.orderChargeBillId, source: "billing-service" }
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
