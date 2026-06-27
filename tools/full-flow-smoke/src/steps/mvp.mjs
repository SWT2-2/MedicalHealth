import { makeStep, nowIso } from "../context.mjs";
import { HttpError, keyFields, tokenFromLogin } from "../httpClient.mjs";

export async function runMvp(ctx, http) {
  if (ctx.args.dryRun) {
    return dryRunSteps();
  }

  const steps = [];
  await pushStep(steps, ctx, () => gatewayHealth(ctx, http));
  await pushStep(steps, ctx, () => patientRegisterLogin(ctx, http));
  await pushStep(steps, ctx, () => triage(ctx, http));
  await pushStep(steps, ctx, () => schedule(ctx, http));
  await pushStep(steps, ctx, () => createRegistration(ctx, http));
  await pushStep(steps, ctx, () => payRegistrationBill(ctx, http));
  await pushStep(steps, ctx, () => callAndAccept(ctx, http));
  await pushStep(steps, ctx, () => visitCaseByRegistration(ctx, http));
  return steps;
}

function dryRunSteps() {
  return [
    makeStep(1, "S01_GATEWAY_HEALTH", "Record ports and check gateway health", "gateway/auth", { status: "pending" }),
    makeStep(2, "S02_PATIENT_REGISTER_LOGIN", "Register or reuse test patient and login", "patient", { status: "pending" }),
    makeStep(3, "S03_TRIAGE_OPTIONAL", "Run pre-consultation triage if available", "patient", { status: "pending" }),
    makeStep(4, "S04_QUERY_SCHEDULES", "Query available schedules", "registration", { status: "pending" }),
    makeStep(5, "S05_CREATE_REGISTRATION", "Create registration", "registration", { status: "pending" }),
    makeStep(6, "S06_PAY_REGISTRATION_BILL", "Query and pay registration bill", "billing", { status: "pending" }),
    makeStep(7, "S07_CALL_ACCEPT_QUEUE", "Call and accept queue ticket", "registration", { status: "pending" }),
    makeStep(8, "S08_QUERY_VISIT_CASE", "Query visitCaseId by registrationId", "outpatient", { status: "pending" })
  ];
}

async function pushStep(steps, ctx, fn) {
  const previous = steps.find((step) => step.status === "failed" || step.status === "needs-decision");
  if (previous) {
    steps.push(makeStep(steps.length + 1, `S${String(steps.length + 1).padStart(2, "0")}_BLOCKED`,
      "Blocked by earlier required step", previous.domain, {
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

async function gatewayHealth(ctx, http) {
  const startedAt = nowIso();
  try {
    const response = await http.request({ method: "GET", path: "/actuator/health" });
    return passed(1, "S01_GATEWAY_HEALTH", "Record ports and check gateway health", "gateway/auth", startedAt, response, {
      principal: "anonymous",
      fields: keyFields(response.data, ["status"]),
      states: [`gateway URL ${ctx.gatewayBaseUrl} responded to /actuator/health`],
      logsService: "api-gateway",
      hint: "Check api-gateway logs for actuator health request"
    });
  } catch (error) {
    return failed(1, "S01_GATEWAY_HEALTH", "Record ports and check gateway health", "gateway/auth", startedAt, error, {
      expected: "Gateway /actuator/health responds with HTTP 2xx",
      suggestedNextAction: "Confirm Docker Compose is running and pass the real published gateway port."
    });
  }
}

async function patientRegisterLogin(ctx, http) {
  const startedAt = nowIso();
  const registerBody = {
    realName: ctx.patient.realName,
    phone: ctx.patient.phone,
    gender: "UNKNOWN",
    password: ctx.patient.password,
    birthDate: "1990-01-01",
    idDocumentType: "ID_CARD",
    idDocumentNo: ctx.patient.idDocumentNo,
    address: `E2E ${ctx.runId}`,
    emergencyContactName: "E2E Contact",
    emergencyContactPhone: "13924000002"
  };
  try {
    const register = await http.request({ method: "POST", path: "/api/patient/register", body: registerBody });
    ctx.ids.patientId = register.data?.patientId;
    const captcha = await getCaptcha(http);
    const login = await http.request({
      method: "POST",
      path: "/api/patient/login",
      body: { username: ctx.patient.phone, password: ctx.patient.password, captchaId: captcha.captchaId, captcha: captcha.captcha }
    });
    const token = tokenFromLogin(login.data);
    if (!token) {
      throw new Error("Patient login response did not include access token");
    }
    ctx.tokens.patient = token;
    const info = await http.request({ method: "GET", path: "/api/patient/info", token });
    ctx.ids.patientId = info.data?.patientId || ctx.ids.patientId;
    ctx.cleanup.push({ name: "patient", value: String(ctx.ids.patientId || ctx.patient.phone), source: "patient-service" });
    return passed(2, "S02_PATIENT_REGISTER_LOGIN", "Register or reuse test patient and login", "patient", startedAt, info, {
      method: "POST",
      path: "/api/patient/register + /api/patient/login + /api/patient/info",
      principal: `patient:${ctx.patient.phone}`,
      keyInput: `runId=${ctx.runId}, phone=${ctx.patient.phone}`,
      fields: {
        patientId: ctx.ids.patientId,
        phone: info.data?.phone,
        tokenPresent: Boolean(ctx.tokens.patient)
      },
      ids: [{ name: "patientId", value: ctx.ids.patientId, source: "patient info response" }],
      states: ["patient login returned access token", "patient info returned the same run-scoped patient"],
      logsService: "patient-service",
      hint: `Search phone ${ctx.patient.phone}`
    });
  } catch (error) {
    return failed(2, "S02_PATIENT_REGISTER_LOGIN", "Register or reuse test patient and login", "patient", startedAt, error, {
      expected: "Patient registration/login succeeds and /api/patient/info returns patientId",
      suggestedNextAction: "Check patient-service registration validation, auth patient binding, and captcha settings."
    });
  }
}

async function triage(ctx, http) {
  const startedAt = nowIso();
  if (ctx.args.triage === "skip") {
    return skipped(3, "S03_TRIAGE_OPTIONAL", "Run pre-consultation triage if available", "patient", startedAt,
      "Triage explicitly skipped by --triage skip", ctx);
  }
  try {
    const response = await http.request({
      method: "POST",
      path: "/api/triage/consult",
      token: ctx.tokens.patient,
      body: {
        chiefComplaint: `E2E ${ctx.runId} cough and fever`,
        symptomDescription: "Runtime smoke triage probe. Do not use as clinical data.",
        medicalHistory: "No known chronic disease for smoke test.",
        visitPurpose: "普通门诊"
      }
    });
    ctx.ids.preConsultationSessionId = response.data?.sessionId || response.data?.id;
    ctx.ids.triageResultId = response.data?.triageResultId || response.data?.resultId || response.data?.sessionId;
    return passed(3, "S03_TRIAGE_OPTIONAL", "Run pre-consultation triage if available", "patient", startedAt, response, {
      principal: `patient:${ctx.patient.phone}`,
      keyInput: "chiefComplaint=E2E cough and fever",
      fields: keyFields(response.data, ["sessionId", "departmentId", "departmentName", "urgency", "suggestedVisitType", "aiCallStatus"]),
      ids: [
        ctx.ids.preConsultationSessionId ? { name: "preConsultationSessionId", value: ctx.ids.preConsultationSessionId, source: "triage response" } : null,
        ctx.ids.triageResultId ? { name: "triageResultId", value: ctx.ids.triageResultId, source: "triage response" } : null
      ].filter(Boolean),
      states: ["triage endpoint returned a persisted or computed triage response"],
      logsService: "patient-service",
      hint: `Search runId ${ctx.runId} or patientId ${ctx.ids.patientId}`
    });
  } catch (error) {
    if (ctx.args.triage === "required") {
      return failed(3, "S03_TRIAGE_OPTIONAL", "Run pre-consultation triage if available", "patient", startedAt, error, {
        expected: "Required triage endpoint succeeds",
        suggestedNextAction: "Stabilize patient pre-consultation/triage API or provide a controlled fixture."
      });
    }
    return skipped(3, "S03_TRIAGE_OPTIONAL", "Run pre-consultation triage if available", "patient", startedAt,
      `Optional triage did not pass: ${error.message}. No mock triage result was substituted.`, ctx, error);
  }
}

async function schedule(ctx, http) {
  const startedAt = nowIso();
  const today = new Date();
  const startDate = today.toISOString().slice(0, 10);
  const endDate = new Date(today.getTime() + 14 * 24 * 60 * 60 * 1000).toISOString().slice(0, 10);
  try {
    const response = await http.request({
      method: "GET",
      path: "/api/catalog/schedules/available",
      token: ctx.tokens.patient,
      query: { startDate, endDate }
    });
    const schedules = Array.isArray(response.data) ? response.data : [];
    const selected = schedules.find((item) => Number(item.remainingQuota || 0) > 0 && String(item.status) === "OPEN")
      || schedules.find((item) => Number(item.remainingQuota || 0) > 0)
      || schedules[0];
    if (!selected) {
      throw new Error(`No available schedule returned for ${startDate}..${endDate}`);
    }
    ctx.schedule = selected;
    ctx.ids.scheduleId = selected.scheduleId;
    ctx.ids.doctorProfileId = selected.doctorProfileId;
    return passed(4, "S04_QUERY_SCHEDULES", "Query available schedules", "registration", startedAt, response, {
      method: "GET",
      path: "/api/catalog/schedules/available",
      principal: "patient",
      keyInput: `startDate=${startDate}, endDate=${endDate}`,
      fields: keyFields(selected, ["scheduleId", "doctorProfileId", "staffId", "departmentId", "scheduleDate", "timeSlot", "remainingQuota", "registrationFee", "status"]),
      ids: [
        { name: "scheduleId", value: selected.scheduleId, source: "catalog schedule response" },
        { name: "doctorProfileId", value: selected.doctorProfileId, source: "catalog schedule response" }
      ],
      states: [`catalog returned ${schedules.length} schedule(s); selected schedule ${selected.scheduleId}`],
      logsService: "catalog-service",
      hint: `Search scheduleId ${selected.scheduleId}`
    });
  } catch (error) {
    return failed(4, "S04_QUERY_SCHEDULES", "Query available schedules", "fixture/data", startedAt, error, {
      expected: "At least one future OPEN schedule with remaining quota",
      suggestedNextAction: "Add or repair seed/readiness for future OPEN schedules before runtime smoke."
    });
  }
}

async function createRegistration(ctx, http) {
  const startedAt = nowIso();
  const schedule = ctx.schedule;
  const body = {
    preConsultationSessionId: ctx.ids.preConsultationSessionId || null,
    scheduleId: schedule.scheduleId,
    departmentId: schedule.departmentId,
    departmentName: schedule.departmentName,
    doctorProfileId: schedule.doctorProfileId,
    doctorStaffId: schedule.staffId,
    doctorName: schedule.doctorName,
    doctorTitle: schedule.doctorTitle,
    appointmentDate: schedule.scheduleDate,
    timeSlot: schedule.timeSlot,
    registrationFee: schedule.registrationFee
  };
  try {
    const response = await http.request({
      method: "POST",
      path: "/api/registrations",
      token: ctx.tokens.patient,
      body
    });
    ctx.ids.registrationId = response.data?.id;
    ctx.ids.registrationNo = response.data?.registrationNo;
    ctx.ids.chargeBillId = response.data?.chargeBillId;
    if (ctx.ids.chargeBillId) {
      ctx.ids.chargeBillIds.push(ctx.ids.chargeBillId);
    }
    ctx.cleanup.push({ name: "registration", value: String(ctx.ids.registrationId), source: "registration-service" });
    return passed(5, "S05_CREATE_REGISTRATION", "Create registration", "registration", startedAt, response, {
      principal: "patient",
      keyInput: `scheduleId=${schedule.scheduleId}, patientId resolved from patient token`,
      fields: keyFields(response.data, ["id", "registrationNo", "paymentStatus", "status", "chargeBillId", "queueTicketId"]),
      ids: idsFromContext(ctx),
      states: ["registration-service returned registrationId and chargeBillId"],
      logsService: "registration-service",
      hint: `Search registrationId ${ctx.ids.registrationId}`
    });
  } catch (error) {
    return failed(5, "S05_CREATE_REGISTRATION", "Create registration", "registration", startedAt, error, {
      expected: "Registration created through public API and linked to a charge bill",
      suggestedNextAction: "Check registration create payload, schedule quota, patient identity, and billing internal charge-bill creation."
    });
  }
}

async function payRegistrationBill(ctx, http) {
  const startedAt = nowIso();
  try {
    const bill = await waitFor(async () => {
      const list = await http.request({ method: "GET", path: "/api/billing/charge-bills", token: ctx.tokens.patient });
      const bills = Array.isArray(list.data) ? list.data : [];
      return bills.find((item) => Number(item.registrationId) === Number(ctx.ids.registrationId))
        || bills.find((item) => Number(item.id) === Number(ctx.ids.chargeBillId));
    }, { timeoutMs: 15000, intervalMs: 1000, label: "registration charge bill" });
    ctx.ids.chargeBillId = bill.id;
    if (!ctx.ids.chargeBillIds.includes(bill.id)) {
      ctx.ids.chargeBillIds.push(bill.id);
    }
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
    ctx.ids.paymentRecordId = payment.data?.paymentRecordId;
    return passed(6, "S06_PAY_REGISTRATION_BILL", "Query and pay registration bill", "billing", startedAt, payment, {
      method: "GET+POST",
      path: `/api/billing/charge-bills + /api/billing/charge-bills/${bill.id}/pay`,
      principal: "patient",
      keyInput: `registrationId=${ctx.ids.registrationId}, billId=${bill.id}`,
      fields: {
        billId: bill.id,
        billStatusBeforePay: bill.status,
        paymentRecordId: payment.data?.paymentRecordId,
        paymentStatus: payment.data?.status
      },
      ids: idsFromContext(ctx),
      states: ["billing returned payment record", "payment response status captured for downstream queue probe"],
      logsService: "billing-service",
      hint: `Search chargeBillId ${bill.id} or traceId ${ctx.runId}`
    });
  } catch (error) {
    return failed(6, "S06_PAY_REGISTRATION_BILL", "Query and pay registration bill", "billing", startedAt, error, {
      expected: "Registration charge bill is queryable and payment succeeds",
      suggestedNextAction: "Check billing charge bill creation, patient bill visibility, and payment API/event dispatch."
    });
  }
}

async function callAndAccept(ctx, http) {
  const startedAt = nowIso();
  try {
    const doctorLogin = await http.request({
      method: "POST",
      path: "/api/auth/login",
      body: {
        username: ctx.args.doctorUser,
        password: ctx.args.doctorPassword,
        activeRole: "DOCTOR",
        ...(await getCaptcha(http))
      }
    });
    ctx.tokens.doctor = tokenFromLogin(doctorLogin.data);
    if (!ctx.tokens.doctor) {
      throw new Error("Doctor login response did not include access token");
    }
    const ticket = await waitFor(async () => {
      const queue = await http.request({
        method: "GET",
        path: "/api/registrations/queue",
        token: ctx.tokens.doctor,
        query: {
          doctorProfileId: ctx.ids.doctorProfileId,
          appointmentDate: ctx.schedule?.scheduleDate
        }
      });
      const rows = Array.isArray(queue.data) ? queue.data : [];
      return rows.find((row) => Number(row.registrationId) === Number(ctx.ids.registrationId));
    }, { timeoutMs: 20000, intervalMs: 1000, label: "queue ticket after payment" });
    ctx.ids.queueTicketId = ticket.id;
    let currentTicket = ticket;
    if (!["CALLED", "ACCEPTED", "COMPLETED"].includes(String(currentTicket.status))) {
      const called = await http.request({
        method: "POST",
        path: `/api/registrations/queue/${ticket.id}/call`,
        token: ctx.tokens.doctor
      });
      currentTicket = called.data;
    }
    if (!["ACCEPTED", "COMPLETED"].includes(String(currentTicket.status))) {
      const accepted = await http.request({
        method: "POST",
        path: `/api/registrations/queue/${ticket.id}/accept`,
        token: ctx.tokens.doctor
      });
      currentTicket = accepted.data;
    }
    return passed(7, "S07_CALL_ACCEPT_QUEUE", "Call and accept queue ticket", "registration", startedAt,
      { method: "POST", path: `/api/registrations/queue/${ticket.id}/accept`, status: 200, businessCode: null, data: currentTicket }, {
        principal: `doctor:${ctx.args.doctorUser}`,
        keyInput: `queueTicketId=${ticket.id}, registrationId=${ctx.ids.registrationId}`,
        fields: keyFields(currentTicket, ["id", "registrationId", "status", "queueNo"]),
        ids: idsFromContext(ctx),
        states: [`queue ticket ${ticket.id} reached status ${currentTicket.status}`],
        logsService: "registration-service",
        hint: `Search queueTicketId ${ticket.id}`
      });
  } catch (error) {
    return failed(7, "S07_CALL_ACCEPT_QUEUE", "Call and accept queue ticket", "registration", startedAt, error, {
      expected: "Payment creates queue ticket and doctor can call/accept it",
      suggestedNextAction: "Check billing-to-registration event dispatch, doctor auth, and queue permission rules."
    });
  }
}

async function visitCaseByRegistration(ctx, http) {
  const startedAt = nowIso();
  try {
    const visitCase = await waitFor(async () => {
      const response = await http.request({
        method: "GET",
        path: "/api/outpatient/visit-cases/by-registration",
        token: ctx.tokens.doctor,
        query: { registrationId: ctx.ids.registrationId }
      });
      return response.data?.id ? response.data : null;
    }, { timeoutMs: 20000, intervalMs: 1000, label: "visit case by registration" });
    ctx.ids.visitCaseId = visitCase.id;
    ctx.cleanup.push({ name: "visitCase", value: String(ctx.ids.visitCaseId), source: "outpatient-service" });
    return passed(8, "S08_QUERY_VISIT_CASE", "Query visitCaseId by registrationId", "outpatient", startedAt,
      { method: "GET", path: "/api/outpatient/visit-cases/by-registration", status: 200, businessCode: null, data: visitCase }, {
        principal: `doctor:${ctx.args.doctorUser}`,
        keyInput: `registrationId=${ctx.ids.registrationId}`,
        fields: keyFields(visitCase, ["id", "visitNo", "registrationId", "patientId", "status"]),
        ids: idsFromContext(ctx),
        states: [`outpatient returned visitCaseId ${visitCase.id} for registrationId ${ctx.ids.registrationId}`],
        logsService: "outpatient-service",
        hint: `Search registrationId ${ctx.ids.registrationId} or visitCaseId ${visitCase.id}`
      });
  } catch (error) {
    return failed(8, "S08_QUERY_VISIT_CASE", "Query visitCaseId by registrationId", "outpatient", startedAt, error, {
      expected: "Outpatient visit case exists and is queryable by registrationId",
      suggestedNextAction: "Check billing/registration paid event chain and outpatient registration-paid event consumer."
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
      businessIds: [],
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

function skipped(order, stepId, name, domain, startedAt, reason, ctx, error = null) {
  const details = error instanceof HttpError ? error.details : null;
  return makeStep(order, stepId, name, domain, {
    status: "skipped",
    startedAt,
    endedAt: nowIso(),
    skipReason: reason,
    evidence: {
      requestSummary: {
        method: details?.method || "N/A",
        path: details?.path || "N/A",
        principal: "smoke",
        keyInput: ctx.runId
      },
      responseKeyFields: {
        httpStatus: details?.status || 0,
        businessCode: details?.businessCode ?? null,
        fields: {}
      },
      businessIds: idsFromContext(ctx),
      downstreamObservableState: ["No mock or local replacement was used for the skipped step"],
      logsHint: {
        service: domain,
        traceId: null,
        hint: "Skipped steps are intentionally non-passing evidence"
      }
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
    { name: "scheduleId", value: ctx.ids.scheduleId, source: "catalog-service" },
    { name: "registrationId", value: ctx.ids.registrationId, source: "registration-service" },
    { name: "chargeBillId", value: ctx.ids.chargeBillId, source: "billing-service" },
    { name: "paymentRecordId", value: ctx.ids.paymentRecordId, source: "billing-service" },
    { name: "queueTicketId", value: ctx.ids.queueTicketId, source: "registration-service" },
    { name: "visitCaseId", value: ctx.ids.visitCaseId, source: "outpatient-service" }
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
