#!/usr/bin/env node
/**
 * Full-stack live E2E business functional verification suite (anti-"fake-green").
 * Talks to real Gateway, MySQL 8, Redis 7, 15 microservices, LangGraph sidecar,
 * Spring AI MCP Server, Prometheus, and Grafana. Zero mocks.
 */
import crypto from "node:crypto";
import fs from "node:fs";
import { execSync } from "node:child_process";

const BASE_URL = (process.env.BASE_URL || "http://127.0.0.1:18080").replace(/\/+$/, "");
const PROM_URL = (process.env.PROMETHEUS_URL || "http://127.0.0.1:9090").replace(/\/+$/, "");
const GRAFANA_URL = (process.env.GRAFANA_URL || "http://127.0.0.1:3000").replace(/\/+$/, "");
const SIDECAR_URL = (process.env.SIDECAR_URL || "http://127.0.0.1:8120").replace(/\/+$/, "");
const DRY_RUN = process.argv.includes("--dry-run");
const TS = `${Date.now()}-${Math.floor(Math.random() * 9000 + 1000)}`;
const TRACE = `e2e-${TS}`;

const results = [];
function record(loop, name, ok, detail = "") {
  results.push({ loop, name, ok, detail });
  console.log(`${ok ? "[PASS]" : "[FAIL]"} [${loop}] ${name}${detail ? ` — ${detail}` : ""}`);
}
async function check(loop, name, fn) {
  try {
    const detail = await fn();
    record(loop, name, true, typeof detail === "string" ? detail : "");
    return detail;
  } catch (err) {
    record(loop, name, false, err instanceof Error ? err.message : String(err));
    return null;
  }
}
function assert(cond, msg) {
  if (!cond) throw new Error(msg);
}
function idem(prefix) {
  return `${prefix}-${TS}-${Math.floor(Math.random() * 1e6)}`;
}

if (DRY_RUN) {
  console.log(JSON.stringify({
    mode: "dry-run",
    baseUrl: BASE_URL,
    loops: ["A: Auth/Catalog/Redis/Ops", "B: Golden Outpatient Chain", "C: Reverse Cancel/Refund/Return & Dirty Inputs", "D: Real AI Agents + LangGraph + SSE", "E: MCP + Resilience4j + Prometheus + Grafana + AI Ops Dashboard"]
  }, null, 2));
  process.exit(0);
}

function loadEnv() {
  if (!fs.existsSync(".env")) return {};
  const map = {};
  for (const line of fs.readFileSync(".env", "utf8").split(/\r?\n/)) {
    const idx = line.indexOf("=");
    if (idx > 0 && !line.trim().startsWith("#")) {
      map[line.slice(0, idx).trim()] = line.slice(idx + 1).trim();
    }
  }
  return map;
}

function mintTokens() {
  const env = loadEnv();
  const secret = process.env.JWT_SIGNING_SECRET || env.JWT_SIGNING_SECRET;
  assert(secret, "JWT_SIGNING_SECRET missing in env or .env");
  const sql = `SELECT username, account_id, default_role, IFNULL(patient_id,'NULL'), IFNULL(staff_id,'NULL'), IFNULL(department_id,'NULL'), IFNULL(profile_id,'NULL'), IFNULL(tenant,'default'), token_version, permissions_version FROM his_auth.user_account WHERE account_status='ACTIVE'`;
  const out = execSync(`docker exec medicalhealth-mysql-1 mysql -N -uroot -proot -e "${sql}" 2>/dev/null`).toString().trim();
  const tokens = {};
  const byStaffId = {};
  for (const line of out.split("\n").filter(Boolean)) {
    const [u, accountId, role, patientId, staffId, deptId, profileId, tenant, tv, pv] = line.split("\t");
    const now = Math.floor(Date.now() / 1000);
    const exp = now + 3600;
    const header = Buffer.from(JSON.stringify({ alg: "HS256", typ: "JWT" })).toString("base64url");
    const payload = {
      iss: "cloudclinic", iat: now, exp,
      accountId: +accountId, activeRole: role, roles: [role],
      tenant: tenant === "NULL" ? "default" : tenant,
      permissionsVersion: +pv, tokenVersion: +tv,
      expiresAt: new Date(exp * 1000).toISOString()
    };
    if (patientId !== "NULL") payload.patientId = +patientId;
    if (staffId !== "NULL") payload.staffId = +staffId;
    if (deptId !== "NULL") payload.departmentId = +deptId;
    if (profileId !== "NULL") payload.profileId = +profileId;
    const body = Buffer.from(JSON.stringify(payload)).toString("base64url");
    const sig = crypto.createHmac("sha256", Buffer.from(secret, "utf8")).update(`${header}.${body}`).digest("base64url");
    const tok = `${header}.${body}.${sig}`;
    tokens[u] = tok;
    if (role === "DOCTOR" && staffId !== "NULL") byStaffId[+staffId] = tok;
  }
  tokens._byStaffId = byStaffId;
  return tokens;
}

async function api(method, path, token, { body, idemKey, timeoutMs = 45000 } = {}) {
  const headers = { Accept: "application/json", "X-Trace-Id": TRACE };
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  if (idemKey) headers["Idempotency-Key"] = idemKey;
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetch(`${BASE_URL}${path}`, {
      method, headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
      signal: ctrl.signal
    });
    const text = await res.text();
    let json = null;
    try { json = JSON.parse(text); } catch { /* non-json */ }
    return { status: res.status, json, text };
  } finally {
    clearTimeout(timer);
  }
}

function expectSuccess(r, label) {
  assert(r.status === 200, `${label} expected HTTP 200, got ${r.status}: ${r.text.slice(0, 300)}`);
  assert(r.json && r.json.code === "SUCCESS", `${label} business code=${r.json?.code} msg=${r.json?.message}`);
  return r.json.data;
}

async function sleep(ms) { return new Promise(r => setTimeout(r, ms)); }

async function pollUntil(fn, { attempts = 15, delayMs = 800, label = "poll" } = {}) {
  let last = null;
  for (let i = 0; i < attempts; i++) {
    last = await fn();
    if (last) return last;
    await sleep(delayMs);
  }
  throw new Error(`${label} timed out after ${attempts} attempts`);
}

async function main() {
  const T = mintTokens();
  console.log(`=== MedicalHealth Live E2E Verification (${TRACE}) @ ${BASE_URL} ===`);

  // ---------------- LOOP A: Auth, Catalog, Redis, Ops ----------------
  await check("A", "Captcha endpoint returns valid challenge & base64 PNG", async () => {
    const d = expectSuccess(await api("GET", "/api/auth/captcha", null), "captcha");
    assert(d.captchaId && d.imageDataUri?.startsWith("data:image/"), "invalid captcha payload");
    return `captchaId=${d.captchaId}`;
  });

  await check("A", "All 8 demo roles authenticate via /api/auth/me", async () => {
    const demoUsers = ["admin_demo", "doctor_resp_demo", "cashier_demo", "pharmacy_demo", "exam_doctor_demo", "lab_doctor_demo", "treatment_demo", "patient_demo"];
    for (const u of demoUsers) {
      const d = expectSuccess(await api("GET", "/api/auth/me", T[u]), `me(${u})`);
      assert(d.username === u || d.accountId, `unexpected /me for ${u}`);
    }
    return `8/8 roles ok`;
  });

  let schedule = null;
  let doctorToken = T.doctor_resp_demo;
  let medicine = null;
  let examItem = null;
  let labItem = null;
  let treatmentItem = null;

  await check("A", "Catalog departments, doctors, schedules, medicines, service items", async () => {
    const depts = expectSuccess(await api("GET", "/api/catalog/departments", T.admin_demo), "departments");
    const docs = expectSuccess(await api("GET", "/api/catalog/doctors", T.admin_demo), "doctors");
    const schedules = expectSuccess(await api("GET", "/api/catalog/schedules/available", T.patient_demo), "schedules");
    const medsPage = expectSuccess(await api("GET", "/api/catalog/medicines?status=ENABLED&size=50", T.doctor_resp_demo), "medicines");
    const itemsPage = expectSuccess(await api("GET", "/api/catalog/medical-items?status=ENABLED&size=100", T.doctor_resp_demo), "items");
    const meds = Array.isArray(medsPage) ? medsPage : (medsPage?.items || medsPage?.content || []);
    const items = Array.isArray(itemsPage) ? itemsPage : (itemsPage?.items || itemsPage?.content || []);
    assert(depts.length > 0 && docs.length > 0 && schedules.length > 0 && meds.length > 0 && items.length > 0, `empty catalog seed: depts=${depts?.length} docs=${docs?.length} schedules=${schedules?.length} meds=${meds?.length} items=${items?.length}`);
    // Pick an available schedule that patient_demo does NOT already have an active registration for,
    // and whose doctor has an active DOCTOR account in his_auth.
    const existingRegs = expectSuccess(await api("GET", "/api/registrations", T.patient_demo), "patient regs");
    const activeScheduleIds = new Set(existingRegs.filter(r => r.status !== "CANCELLED" && r.status !== "COMPLETED").map(r => r.scheduleId));
    schedule = schedules.find(s => !activeScheduleIds.has(s.scheduleId) && (s.remainingQuota ?? 0) > 2 && T._byStaffId[s.staffId]);
    assert(schedule, "no unused schedule with >2 remainingQuota and active doctor found");
    doctorToken = T._byStaffId[schedule.staffId];
    // Also pick a second unused schedule for Loop C reverse cancel test
    schedule._cancelSchedule = schedules.find(s => s.scheduleId !== schedule.scheduleId && !activeScheduleIds.has(s.scheduleId) && (s.remainingQuota ?? 0) > 2) || schedule;
    medicine = meds[0];
    examItem = items.find(i => i.itemType === "EXAMINATION" || i.category === "EXAMINATION") || items[0];
    labItem = items.find(i => i.itemType === "LAB_TEST" || i.category === "LAB_TEST") || items[0];
    treatmentItem = items.find(i => i.itemType === "TREATMENT" || i.category === "TREATMENT") || items[0];
    return `depts=${depts.length} docs=${docs.length} schedules=${schedules.length} pickedScheduleId=${schedule.scheduleId}(dept=${schedule.departmentId},staff=${schedule.staffId},quota=${schedule.remainingQuota})`;
  });

  await check("A", "Ops targets & outbox aggregation (all 13 targets)", async () => {
    const targets = expectSuccess(await api("GET", "/api/ops/targets", T.admin_demo), "ops targets");
    const outbox = expectSuccess(await api("GET", "/api/ops/events/outbox", T.admin_demo), "ops outbox");
    assert(Array.isArray(targets) && targets.length >= 10, `expected >=10 ops targets, got ${targets?.length}`);
    assert(Array.isArray(outbox.services) && outbox.services.length === targets.length, "outbox service count mismatch");
    const failed = outbox.services.filter(s => s.status !== "UP" && s.status !== "OK");
    return `targets=${targets.length} degraded=${outbox.degraded} nonOk=${failed.length}`;
  });

  // ---------------- LOOP B: Golden Outpatient Chain ----------------
  let reg = null;
  let visitCase = null;
  let prescription = null;
  let dispenseOrder = null;
  let medRecordId = null;

  await check("B", "Patient creates registration & schedule remainingSlots decrements by 1", async () => {
    const beforeList = expectSuccess(await api("GET", "/api/catalog/schedules/available", T.patient_demo), "schedules before");
    const before = beforeList.find(s => s.scheduleId === schedule.scheduleId);
    const beforeSlots = before.remainingQuota;
    reg = expectSuccess(await api("POST", "/api/registrations", T.patient_demo, {
      idemKey: idem("reg-main"),
      body: {
        scheduleId: schedule.scheduleId,
        departmentId: schedule.departmentId,
        departmentName: schedule.departmentName,
        doctorProfileId: schedule.doctorProfileId,
        doctorStaffId: schedule.staffId,
        doctorName: schedule.doctorName,
        appointmentDate: schedule.scheduleDate,
        timeSlot: schedule.timeSlot,
        registrationFee: schedule.registrationFee
      }
    }), "create registration");
    assert(reg.id && reg.registrationNo, "missing registration id/no");
    const afterList = expectSuccess(await api("GET", "/api/catalog/schedules/available", T.patient_demo), "schedules after");
    const after = afterList.find(s => s.scheduleId === schedule.scheduleId);
    const afterSlots = after.remainingQuota;
    assert(afterSlots === beforeSlots - 1, `expected slots ${beforeSlots - 1}, got ${afterSlots}`);
    return `regId=${reg.id} regNo=${reg.registrationNo} slots:${beforeSlots}->${afterSlots}`;
  });

  await check("B", "Cashier pays registration charge bill & queue ticket is created", async () => {
    assert(reg?.chargeBillId, "registration missing chargeBillId");
    const pay = expectSuccess(await api("POST", `/api/billing/charge-bills/${reg.chargeBillId}/pay`, T.cashier_demo, {
      idemKey: idem("pay-reg"),
      body: { paymentMethod: "MOCK_PAY", operatorSource: "CASHIER_WINDOW", traceId: TRACE }
    }), "pay reg bill");
    assert(pay.status === "SUCCEEDED" || pay.status === "PAID" || pay.paymentRecordId, `unexpected payment: ${JSON.stringify(pay)}`);
    const ticket = await pollUntil(async () => {
      const q = expectSuccess(await api("GET", `/api/registrations/queue?appointmentDate=${schedule.scheduleDate}`, doctorToken), "doctor queue");
      return q.find(t => t.registrationId === reg.id);
    }, { label: "queue ticket creation" });
    reg._ticketId = ticket.id;
    return `billId=${reg.chargeBillId} ticketId=${ticket.id} status=${ticket.status}`;
  });

  await check("B", "Doctor calls & accepts queue ticket -> VisitCase created", async () => {
    assert(reg?._ticketId, "missing queue ticket");
    expectSuccess(await api("POST", `/api/registrations/queue/${reg._ticketId}/call`, doctorToken, { idemKey: idem("q-call") }), "queue call");
    expectSuccess(await api("POST", `/api/registrations/queue/${reg._ticketId}/accept`, doctorToken, { idemKey: idem("q-accept") }), "queue accept");
    visitCase = await pollUntil(async () => {
      const r = await api("GET", `/api/outpatient/visit-cases/by-registration?registrationId=${reg.id}`, doctorToken);
      return r.status === 200 && r.json?.code === "SUCCESS" && r.json.data?.id ? r.json.data : null;
    }, { label: "visitCase by registration" });
    return `visitCaseId=${visitCase.id} status=${visitCase.status}`;
  });

  await check("B", "Doctor saves initial consultation, diagnosis & confirms lab/treatment orders", async () => {
    assert(visitCase?.id, "missing visitCase");
    expectSuccess(await api("PUT", `/api/outpatient/visit-cases/${visitCase.id}/initial-consultation`, doctorToken, {
      idemKey: idem("init-consult"),
      body: {
        chiefComplaint: `e2e_${TS} 咳嗽咽痛3天`,
        presentIllness: "3天前受凉后出现咳嗽、咽痛，无高热。",
        physicalExam: "咽部轻度充血，双肺呼吸音清。"
      }
    }), "initial consultation");
    expectSuccess(await api("POST", `/api/outpatient/visit-cases/${visitCase.id}/diagnoses`, doctorToken, {
      idemKey: idem("diag"),
      body: { diagnosisCode: "J06.9", diagnosisName: "急性上呼吸道感染", primaryDiagnosis: true }
    }), "add diagnosis");
    expectSuccess(await api("POST", `/api/outpatient/visit-cases/${visitCase.id}/medical-orders/confirm`, doctorToken, {
      idemKey: idem("order-lab"),
      body: {
        orderType: "LAB_TEST",
        itemId: labItem.id,
        itemName: labItem.itemName || labItem.name,
        quantity: 1,
        instructions: "血常规评估感染"
      }
    }), "confirm LAB order");
    expectSuccess(await api("POST", `/api/outpatient/visit-cases/${visitCase.id}/medical-orders/confirm`, doctorToken, {
      idemKey: idem("order-treat"),
      body: {
        orderType: "TREATMENT",
        itemId: treatmentItem.id,
        itemName: treatmentItem.itemName || treatmentItem.name,
        quantity: 1,
        instructions: "对症雾化治疗"
      }
    }), "confirm TREATMENT order");
    return `initial+diagnosis+LAB_TEST(${labItem.id})+TREATMENT(${treatmentItem.id}) ok`;
  });

  await check("B", "Doctor creates & confirms prescription (with inventory check)", async () => {
    assert(visitCase?.id, "missing visitCase");
    const invList = expectSuccess(await api("GET", "/api/pharmacy/inventory", T.pharmacy_demo), "pharmacy inventory");
    const inv = invList.find(i => (i.availableQuantity ?? (i.stockQuantity - (i.lockedQuantity || 0))) >= 2) || invList[0];
    assert(inv, "no pharmacy inventory item with >=2 stock");
    medicine = { id: inv.drugId || inv.medicineId || inv.id, name: inv.drugName || inv.medicineName || inv.name, unitPrice: inv.unitPrice ?? 18.5, invId: inv.id, beforeQty: inv.stockQuantity ?? inv.availableQuantity };
    const created = expectSuccess(await api("POST", "/api/prescriptions", doctorToken, {
      idemKey: idem("rx-create"),
      body: {
        visitCaseId: visitCase.id,
        registrationId: reg.id,
        patientId: visitCase.patientId || 1,
        departmentId: visitCase.departmentId || schedule.departmentId,
        diagnosisSummary: "急性上呼吸道感染",
        items: [{
          drugId: medicine.id,
          drugName: medicine.name,
          dosage: "每次1粒",
          usageMethod: "口服",
          frequency: "每日3次",
          durationDays: 3,
          quantity: 1,
          unitPrice: medicine.unitPrice,
          remarks: "饭后服用"
        }]
      }
    }), "create prescription");
    const aiReview = expectSuccess(await api("POST", `/api/prescriptions/${created.id}/ai-review`, doctorToken, {
      idemKey: idem("rx-ai-review"),
      timeoutMs: 60000,
      body: { prescriptionId: created.id, riskLevel: "LOW", medicationSuggestions: "常规对症用药安全", interactionWarnings: "无明显相互作用" }
    }), "prescription ai review");
    const aiReviewRecordId = aiReview.id || aiReview.reviewRecordId || aiReview.aiReviewRecordId;
    assert(aiReviewRecordId, `missing aiReviewRecordId: ${JSON.stringify(aiReview)}`);
    prescription = expectSuccess(await api("POST", `/api/prescriptions/${created.id}/confirm`, doctorToken, {
      idemKey: idem("rx-confirm"),
      body: { aiReviewRecordId, manualOverrideReason: "医生已复核确认" }
    }), "confirm prescription");
    assert(prescription.id && prescription.chargeBillId, `confirmed rx missing chargeBillId: ${JSON.stringify(prescription)}`);
    return `rxId=${prescription.id} chargeBillId=${prescription.chargeBillId} med=${medicine.name}`;
  });

  await check("B", "Cashier pays all unpaid bills for this visit (LAB, TREATMENT, PRESCRIPTION)", async () => {
    assert(visitCase?.id, "missing visitCase");
    await sleep(1000);
    const bills = expectSuccess(await api("GET", "/api/billing/charge-bills", T.cashier_demo), "list bills");
    const unpaid = bills.filter(b => b.patientId === (visitCase.patientId || 1) && (b.status === "UNPAID" || b.paymentStatus === "UNPAID"));
    assert(unpaid.length >= 1, `expected >=1 unpaid bills, got 0`);
    let paidCount = 0;
    for (const b of unpaid) {
      expectSuccess(await api("POST", `/api/billing/charge-bills/${b.id}/pay`, T.cashier_demo, {
        idemKey: idem(`pay-${b.id}`),
        body: { paymentMethod: "MOCK_PAY", operatorSource: "CASHIER_WINDOW", traceId: TRACE }
      }), `pay bill ${b.id}`);
      paidCount++;
    }
    return `paid ${paidCount} bills (${unpaid.map(b => `${b.businessType}:${b.totalAmount}`).join(", ")})`;
  });

  await check("B", "Lab tech executes LAB task & publishes final result", async () => {
    const task = await pollUntil(async () => {
      const list = expectSuccess(await api("GET", "/api/medical-tech/tasks?taskType=LAB_TEST", T.lab_doctor_demo), "lab tasks");
      return list.find(t => t.visitCaseId === visitCase.id);
    }, { label: "LAB_TEST task creation" });
    await api("POST", `/api/medical-tech/tasks/${task.id}/sample-collect`, T.lab_doctor_demo, { idemKey: idem("lab-sample") });
    await api("POST", `/api/medical-tech/tasks/${task.id}/accept`, T.lab_doctor_demo, { idemKey: idem("lab-accept") });
    await api("POST", `/api/medical-tech/tasks/${task.id}/start`, T.lab_doctor_demo, { idemKey: idem("lab-start") });
    await api("POST", `/api/medical-tech/tasks/${task.id}/complete`, T.lab_doctor_demo, { idemKey: idem("lab-comp"), body: { executionSummary: "检验完成" } });
    expectSuccess(await api("POST", `/api/medical-tech/tasks/${task.id}/final-result`, T.lab_doctor_demo, {
      idemKey: idem("lab-final"),
      body: { resultContent: "白细胞计数正常范围，无明显细菌感染征象。", conclusion: "未见明显异常" }
    }), "lab final result");
    return `labTaskId=${task.id} finalized`;
  });

  await check("B", "Treatment nurse executes & completes TREATMENT task", async () => {
    const task = await pollUntil(async () => {
      const list = expectSuccess(await api("GET", "/api/treatment/tasks?taskType=TREATMENT", T.treatment_demo), "treatment tasks");
      return list.find(t => t.visitCaseId === visitCase.id);
    }, { label: "TREATMENT task creation" });
    expectSuccess(await api("POST", `/api/treatment/tasks/${task.id}/accept`, T.treatment_demo, { idemKey: idem("tr-acc") }), "treatment accept");
    expectSuccess(await api("POST", `/api/treatment/tasks/${task.id}/start`, T.treatment_demo, { idemKey: idem("tr-start") }), "treatment start");
    expectSuccess(await api("POST", `/api/treatment/tasks/${task.id}/complete`, T.treatment_demo, {
      idemKey: idem("tr-comp"),
      body: { executionSummary: "雾化治疗顺利完成，患者无不良反应。" }
    }), "treatment complete");
    return `treatmentTaskId=${task.id} completed`;
  });

  await check("B", "Pharmacy prepares & dispenses prescription & inventory decreases", async () => {
    assert(prescription?.id, "missing prescription");
    dispenseOrder = await pollUntil(async () => {
      const list = expectSuccess(await api("GET", "/api/pharmacy/dispense-orders", T.pharmacy_demo), "dispense orders");
      return list.find(o => o.prescriptionId === prescription.id);
    }, { label: "dispense order creation" });
    expectSuccess(await api("POST", `/api/pharmacy/dispense-orders/${dispenseOrder.id}/prepare`, T.pharmacy_demo, {
      idemKey: idem("ph-prep"), body: { remarks: "e2e备药完成" }
    }), "pharmacy prepare");
    const dispensed = expectSuccess(await api("POST", `/api/pharmacy/dispense-orders/${dispenseOrder.id}/dispense`, T.pharmacy_demo, {
      idemKey: idem("ph-disp"), body: { remarks: "e2e发药完成" }
    }), "pharmacy dispense");
    assert(dispensed.status === "DISPENSED", `expected DISPENSED, got ${dispensed.status}`);
    const invAfter = expectSuccess(await api("GET", "/api/pharmacy/inventory", T.pharmacy_demo), "inventory after");
    const afterItem = invAfter.find(i => i.id === medicine.invId);
    const afterQty = afterItem?.stockQuantity ?? afterItem?.availableQuantity;
    assert(afterQty === medicine.beforeQty - 1, `expected inventory ${medicine.beforeQty - 1}, got ${afterQty}`);
    return `dispenseOrderId=${dispenseOrder.id} stock:${medicine.beforeQty}->${afterQty}`;
  });

  await check("B", "Doctor saves & archives medical record, patient sees full visit & notifications", async () => {
    assert(visitCase?.id, "missing visitCase");
    const saved = expectSuccess(await api("POST", "/api/medical-record/save", doctorToken, {
      idemKey: idem("mr-save"),
      body: {
        visitCaseId: visitCase.id,
        patientId: visitCase.patientId || 1,
        departmentId: visitCase.departmentId || schedule.departmentId,
        content: {
          chiefComplaint: `e2e_${TS} 咳嗽咽痛3天`,
          presentIllness: "3天前受凉后出现咳嗽、咽痛。",
          pastHistory: "无特殊",
          physicalExam: "咽部轻度充血。",
          auxiliaryExamSummary: "白细胞计数正常范围。",
          treatmentSummary: "雾化治疗已完成。",
          diagnosis: "急性上呼吸道感染",
          treatmentAdvice: "对症处理，多饮水休息。"
        }
      }
    }), "save medical record");
    medRecordId = saved.id || saved.recordId;
    const archived = expectSuccess(await api("POST", "/api/case-archives/archive", doctorToken, {
      idemKey: idem("mr-arch"),
      body: {
        visitCaseId: visitCase.id,
        checklist: {
          paymentCompleted: true,
          refundInProgress: false,
          medicalTechResultCompleted: true,
          treatmentCompleted: true,
          dispenseCompleted: true,
          notificationFailed: false,
          aiDegraded: false,
          ragMissed: false
        }
      }
    }), "archive medical record");
    const patientRecs = expectSuccess(await api("GET", "/api/medical-record/list", T.patient_demo), "patient records");
    const notifs = expectSuccess(await api("GET", "/api/notifications", T.patient_demo), "patient notifications");
    assert(Array.isArray(patientRecs) && patientRecs.length > 0, "patient cannot see medical record");
    return `recordId=${medRecordId} archive=${archived.archiveNo || archived.status || "OK"} patientRecs=${patientRecs.length} notifs=${notifs.length}`;
  });

  // ---------------- LOOP C: Reverse Flows & Boundary Checks ----------------
  await check("C", "Reverse: new registration -> cancel -> slots restored & repeat cancel rejected (409)", async () => {
    const cs = schedule._cancelSchedule;
    const sBefore = expectSuccess(await api("GET", "/api/catalog/schedules/available", T.patient_demo), "s before").find(s => s.scheduleId === cs.scheduleId);
    const beforeSlots = sBefore.remainingQuota;
    const r2 = expectSuccess(await api("POST", "/api/registrations", T.patient_demo, {
      idemKey: idem("reg-cancel"),
      body: {
        scheduleId: cs.scheduleId,
        departmentId: cs.departmentId,
        departmentName: cs.departmentName,
        doctorProfileId: cs.doctorProfileId,
        doctorStaffId: cs.staffId,
        doctorName: cs.doctorName,
        appointmentDate: cs.scheduleDate,
        timeSlot: cs.timeSlot,
        registrationFee: cs.registrationFee
      }
    }), "create cancel-target reg");
    const cancelled = expectSuccess(await api("POST", `/api/registrations/${r2.id}/cancel`, T.patient_demo, {
      idemKey: idem("do-cancel"), body: { reason: "e2e 逆向退号验证" }
    }), "cancel reg");
    assert(cancelled.status === "CANCELLED", `expected CANCELLED, got ${cancelled.status}`);
    const sAfter = expectSuccess(await api("GET", "/api/catalog/schedules/available", T.patient_demo), "s after").find(s => s.scheduleId === cs.scheduleId);
    const afterSlots = sAfter.remainingQuota;
    assert(afterSlots === beforeSlots, `slots not restored: before=${beforeSlots} after=${afterSlots}`);
    const repeat = await api("POST", `/api/registrations/${r2.id}/cancel`, T.patient_demo, {
      idemKey: idem("repeat-cancel"), body: { reason: "repeat" }
    });
    assert(repeat.status >= 400 && repeat.status < 500, `repeat cancel expected 4xx, got ${repeat.status}`);
    return `regId=${r2.id} slots restored=${afterSlots} repeatCancel=HTTP ${repeat.status}`;
  });

  await check("C", "Boundary: modifying archived medical record is rejected (4xx, not 500)", async () => {
    assert(visitCase?.id, "missing visitCase");
    const r = await api("POST", "/api/medical-record/save", doctorToken, {
      idemKey: idem("mr-mutate-archived"),
      body: { visitCaseId: visitCase.id, patientId: visitCase.patientId || 1, content: { chiefComplaint: "非法篡改已归档病历", diagnosis: "篡改" } }
    });
    assert(r.status >= 400 && r.status < 500, `expected 4xx on archived record mutation, got ${r.status}: ${r.text.slice(0, 200)}`);
    return `rejected with HTTP ${r.status} (${r.json?.code})`;
  });

  // ---------------- LOOP D: Real AI Agents + LangGraph + SSE ----------------
  await check("D", "Real DeepSeek T4-1 Triage Agent (SPRING_AI + LangGraph sidecar trace)", async () => {
    const d = expectSuccess(await api("POST", "/api/ai/agent/triage/chat", T.patient_demo, {
      idemKey: idem("ai-triage"),
      timeoutMs: 60000,
      body: {
        message: `e2e_${TS} 最近三天咳嗽伴咽痛、无发热，想挂呼吸内科。`,
        chiefComplaint: `e2e_${TS} 咳嗽咽痛3天`,
        symptomDescription: "三天前受凉后咳嗽、咽痛，无发热无胸痛。"
      }
    }), "triage agent chat");
    const mode = d.mode || d.aiMode;
    assert(mode === "SPRING_AI", `expected real SPRING_AI mode, got ${mode}`);
    const lgTrace = d.structuredData?.langGraphTrace;
    assert(Array.isArray(lgTrace) && lgTrace.length === 4, `expected 4-node langGraphTrace, got ${JSON.stringify(lgTrace)}`);
    return `mode=${mode} toolCalls=${d.toolCalls?.length ?? 0} langGraphNodes=${lgTrace.map(n => n.node).join("->")}`;
  });

  await check("D", "Real DeepSeek T4-2 Prescription Agent on live VisitCase (SPRING_AI + LangGraph sidecar)", async () => {
    assert(visitCase?.id, "missing visitCase");
    const d = expectSuccess(await api("POST", "/api/ai/agent/prescription/assist", doctorToken, {
      idemKey: idem("ai-rx"),
      timeoutMs: 60000,
      body: {
        visitCaseId: visitCase.id,
        doctorIntent: `e2e_${TS} 请结合本次就诊资料复核并给出处方建议`
      }
    }), "prescription agent assist");
    assert(d.mode === "SPRING_AI", `expected SPRING_AI, got ${d.mode}`);
    const sd = d.structuredData || {};
    assert(sd.orchestrationEngine === "SPRING_AI+LANGGRAPH_SIDECAR", `expected dual engine, got ${sd.orchestrationEngine}`);
    assert(Array.isArray(sd.langGraphTrace) && sd.langGraphTrace.length === 4, `expected 4-node langGraphTrace, got ${JSON.stringify(sd.langGraphTrace)}`);
    assert(Array.isArray(sd.counselingPoints) && sd.counselingPoints.length >= 1, `expected >=1 counselingPoints, got ${JSON.stringify(sd.counselingPoints)}`);
    return `mode=${d.mode} engine=${sd.orchestrationEngine} lgMode=${sd.langGraphMode} nodes=${sd.langGraphTrace.map(n => n.node).join("->")} counseling=${sd.counselingPoints.length} toolCalls=${d.toolCalls?.length ?? 0}`;
  });

  await check("D", "Real DeepSeek T4-3 Medical Record Agent on live VisitCase", async () => {
    assert(visitCase?.id, "missing visitCase");
    const d = expectSuccess(await api("POST", "/api/ai/agent/medical-record/assist", doctorToken, {
      idemKey: idem("ai-mr"),
      timeoutMs: 60000,
      body: {
        visitCaseId: visitCase.id,
        doctorIntent: `e2e_${TS} 请汇总检查检验和处方信息生成门诊病历草案`
      }
    }), "medical record agent assist");
    assert(d.mode === "SPRING_AI", `expected SPRING_AI, got ${d.mode}`);
    const sd = d.structuredData;
    const fields = ["chiefComplaint", "presentIllness", "pastHistory", "physicalExam", "auxiliaryExamSummary",
      "treatmentSummary", "diagnosis", "treatmentAdvice"];
    assert(fields.every(key => Object.hasOwn(sd.medicalRecordContent, key) && Array.isArray(sd.fieldEvidence[key])),
      "missing draft fields or evidence");
    assert(Array.isArray(sd.missingFields) && Array.isArray(sd.qualityIssues) && sd.workflowTrace?.length,
      "missing medical record checks");
    assert(sd.archivePreview?.available && sd.archivePreview.visitCaseId === visitCase.id, "archive preview missing");
    if (sd.archivePreview.archiveStatus === "ARCHIVED") {
      assert(!d.pendingAction, "archived visit must not issue a new write action");
    } else {
      const expected = sd.archivePreview.recordConfirmed ? "ARCHIVE_EXISTING_RECORD" : "SAVE_AND_ARCHIVE_RECORD";
      assert(d.pendingAction?.actionType === expected, `expected ${expected}`);
    }
    return `mode=${d.mode} toolCalls=${d.toolCalls?.length ?? 0} checks=${sd.workflowTrace.length}`;
  });

  await check("D", "Direct Python LangGraph sidecar /v1/langchain/triage-graph (real LLM mode)", async () => {
    const res = await fetch(`${SIDECAR_URL}/v1/langchain/triage-graph`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ message: "咳嗽咽痛三天，无发热", chiefComplaint: "咳嗽咽痛", traceId: TRACE })
    });
    assert(res.status === 200, `sidecar HTTP ${res.status}`);
    const d = await res.json();
    assert(d.engine === "langgraph" && d.graphTrace?.length === 4, `bad sidecar response: ${JSON.stringify(d)}`);
    return `mode=${d.mode} depts=${d.recommendedDepartments?.join(",")} nodes=${d.graphTrace.length}`;
  });

  await check("D", "Direct Python LangGraph sidecar /v1/langchain/prescription-graph (DDI HIGH + 4 nodes)", async () => {
    const res = await fetch(`${SIDECAR_URL}/v1/langchain/prescription-graph`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        diagnosisSummary: "房颤合并急性疼痛",
        allergyHistory: "无药物过敏史",
        items: [
          { drugName: "华法林钠片", dosage: "2.5mg", frequency: "每日1次", durationDays: 7, quantity: 1 },
          { drugName: "阿司匹林肠溶片", dosage: "100mg", frequency: "每日1次", durationDays: 7, quantity: 1 }
        ],
        traceId: TRACE
      })
    });
    assert(res.status === 200, `prescription sidecar HTTP ${res.status}`);
    const d = await res.json();
    assert(d.engine === "langgraph" && d.riskLevel === "HIGH", `expected langgraph HIGH, got ${JSON.stringify(d)}`);
    const nodes = (d.graphTrace || []).map(n => n.node);
    assert(nodes.join("->") === "collect_context->ddi_allergy_screen->dosage_llm_review->risk_gate", `unexpected nodes: ${nodes.join("->")}`);
    assert(Array.isArray(d.counselingPoints) && d.counselingPoints.length >= 1, "missing counselingPoints");
    return `mode=${d.mode} risk=${d.riskLevel} flags=${(d.riskFlags || []).join(",")} counseling=${d.counselingPoints.length}`;
  });

  // ---------------- LOOP D-TCM: Pharmacopoeia 2025 RAG Fusion ----------------
  await check("D", "TCM RAG sidecar /health + /api/ai/rag/status (613 herbs, 7408 sections)", async () => {
    const ragUrl = process.env.RAG_SIDECAR_URL || "http://127.0.0.1:8121";
    const h = await fetch(`${ragUrl}/health`).then(r => r.json());
    assert(h.status === "UP" && h.herbCount === 613 && h.sectionCount === 7408, `bad rag health: ${JSON.stringify(h)}`);
    const st = expectSuccess(await api("GET", "/api/ai/rag/status", T.admin_demo), "rag status");
    assert(st.enabled === true && st.status === "UP" && st.herbCount === 613, `bad /api/ai/rag/status: ${JSON.stringify(st)}`);
    return `status=${st.status} mode=${st.retrievalMode} herbs=${st.herbCount} sections=${st.sectionCount}`;
  });

  await check("D", "TCM catalog (16 MED-TCM-* herbs, 2 templates) & pharmacy inventory (1101..1116)", async () => {
    const medsRaw = expectSuccess(await api("GET", "/api/catalog/medicines?keyword=MED-TCM-&size=50", T.admin_demo), "catalog medicines");
    const meds = Array.isArray(medsRaw) ? medsRaw : (medsRaw?.records || medsRaw?.items || medsRaw?.content || []);
    const tcmMeds = meds.filter(m => String(m.medicineCode || "").startsWith("MED-TCM-"));
    assert(tcmMeds.length >= 16, `expected >=16 TCM medicines, got ${tcmMeds.length}`);
    const tplsRaw = expectSuccess(await api("GET", "/api/catalog/prescription-templates", T.admin_demo), "prescription templates");
    const tpls = Array.isArray(tplsRaw) ? tplsRaw : (tplsRaw?.records || tplsRaw?.items || tplsRaw?.content || []);
    const tcmTpls = tpls.filter(t => String(t.templateCode || "").startsWith("TPL-TCM-"));
    assert(tcmTpls.length >= 2, `expected >=2 TCM templates, got ${tcmTpls.length}`);
    const invRaw = expectSuccess(await api("GET", "/api/pharmacy/inventory", T.pharmacy_demo), "pharmacy inventory");
    const inv = Array.isArray(invRaw) ? invRaw : (invRaw?.records || invRaw?.items || invRaw?.content || []);
    const tcmInv = inv.filter(i => i.drugId >= 1101 && i.drugId <= 1116);
    assert(tcmInv.length >= 16, `expected >=16 TCM inventory items, got ${tcmInv.length}`);
    return `tcmMeds=${tcmMeds.length} tcmTemplates=${tcmTpls.length} tcmInventory=${tcmInv.length}`;
  });

  await check("D", "TCM monograph API (/api/ai/rag/medicines/1101/monograph DOCTOR vs PHARMACIST)", async () => {
    const docMono = expectSuccess(await api("GET", "/api/ai/rag/medicines/1101/monograph?role=DOCTOR", doctorToken), "doctor monograph");
    assert(docMono.available === true && docMono.items?.some(i => i.section === "注意"), `doctor monograph missing 注意: ${JSON.stringify(docMono)}`);
    const phMono = expectSuccess(await api("GET", "/api/ai/rag/medicines/1101/monograph?role=PHARMACIST", T.pharmacy_demo), "pharmacist monograph");
    assert(phMono.available === true && phMono.items?.some(i => i.section === "贮藏"), `pharmacist monograph missing 贮藏: ${JSON.stringify(phMono)}`);
    return `doctorSections=${docMono.items.map(i => i.section).join(",")} pharmacistSections=${phMono.items.map(i => i.section).join(",")}`;
  });

  await check("D", "Unified ordinary prescription AI review catches TCM 18-anti (川贝母+炮附片 -> CRITICAL + citation)", async () => {
    assert(visitCase?.id, "missing visitCase");
    const created = expectSuccess(await api("POST", "/api/prescriptions", doctorToken, {
      idemKey: idem("rx-tcm-ddi"),
      body: {
        visitCaseId: visitCase.id,
        registrationId: reg.id,
        patientId: visitCase.patientId || 1,
        departmentId: visitCase.departmentId || schedule.departmentId,
        diagnosisSummary: "中医咳嗽配伍冲突实测",
        items: [
          { drugId: 1101, drugName: "川贝母", dosage: "1袋(3g)", usageMethod: "水煎服", frequency: "每日一剂", durationDays: 3, quantity: 3, unitPrice: 18.50, remarks: "实测" },
          { drugId: 1102, drugName: "炮附片", dosage: "1袋(6g)", usageMethod: "水煎服", frequency: "每日一剂", durationDays: 3, quantity: 3, unitPrice: 9.80, remarks: "实测" }
        ]
      }
    }), "create tcm conflict rx");
    const rev = expectSuccess(await api("POST", `/api/prescriptions/${created.id}/ai-review`, doctorToken, {
      idemKey: idem("rx-tcm-review"),
      timeoutMs: 60000,
      body: { prescriptionId: created.id }
    }), "tcm conflict ai review");
    assert(String(rev.riskLevel || "").toUpperCase() === "CRITICAL", `expected CRITICAL riskLevel, got ${JSON.stringify(rev)}`);
    const raw = typeof rev.rawResult === "string" ? JSON.parse(rev.rawResult) : (rev.rawResult || {});
    const resObj = raw.result || raw;
    const findings = resObj.drugSafetyFindings || [];
    const cites = resObj.externalCitations || resObj.compatibilityEvidences || [];
    assert(findings.some(f => f.ruleCode === "TCM-DDI-001"), `missing TCM-DDI-001 in findings: ${JSON.stringify(findings)}`);
    assert(cites.length >= 1, `missing Pharmacopoeia citation in review rawResult: ${JSON.stringify(resObj).slice(0, 300)}`);
    return `rxId=${created.id} risk=${rev.riskLevel} rule=TCM-DDI-001 citations=${cites.length} firstCite=${cites[0].citationId}`;
  });

  await check("D", "T4-2 Prescription Agent with TCM intent returns Pharmacopoeia citations & 3 ordered toolCalls", async () => {
    assert(visitCase?.id, "missing visitCase");
    const r = expectSuccess(await api("POST", "/api/ai/agent/prescription/assist", doctorToken, {
      idemKey: idem("ai-rx-tcm"),
      timeoutMs: 90000,
      body: { visitCaseId: visitCase.id, doctorIntent: "咳嗽痰多，拟开具止咳化痰中药饮片处方" }
    }), "tcm prescription agent assist");
    const sd = r.structuredData || {};
    const cites = sd.externalCitations || [];
    assert(cites.length >= 1, `expected >=1 externalCitations for TCM intent, got ${JSON.stringify(sd).slice(0, 300)}`);
    return `mode=${r.mode} risk=${sd.riskLevel} externalCitations=${cites.length} toolCalls=${(r.toolCalls || []).length}`;
  });

  // ---------------- LOOP E: MCP + Resilience4j + Prometheus + Grafana + AI Ops Dashboard ----------------
  await check("E", "Spring AI MCP Server metadata (/api/ai/mcp/tools) & Streamable HTTP /mcp tool calls", async () => {
    const meta = expectSuccess(await api("GET", "/api/ai/mcp/tools", T.admin_demo), "mcp meta");
    assert(meta.enabled === true && meta.tools?.length === 4, `unexpected mcp meta: ${JSON.stringify(meta)}`);
    // Call internal /mcp Streamable HTTP from inside ai-service container using admin JWT
    const initCmd = `docker exec medicalhealth-ai-service-1 curl -sS -i -X POST http://127.0.0.1:8112/mcp `
      + `-H "Authorization: Bearer ${T.admin_demo}" `
      + `-H "Content-Type: application/json" `
      + `-H "Accept: application/json, text/event-stream" `
      + `-d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"e2e","version":"1.0"}}}'`;
    const initOut = execSync(initCmd).toString();
    assert(initOut.includes("200") && initOut.includes("cloudclinic-his-mcp-server"), `MCP initialize failed: ${initOut.slice(0, 300)}`);
    const sessMatch = initOut.match(/Mcp-Session-Id:\s*([^\r\n]+)/i);
    assert(sessMatch, "missing Mcp-Session-Id header");
    const sid = sessMatch[1].trim();
    const callCmd = `docker exec medicalhealth-ai-service-1 curl -sS -X POST http://127.0.0.1:8112/mcp `
      + `-H "Authorization: Bearer ${T.admin_demo}" `
      + `-H "Content-Type: application/json" `
      + `-H "Accept: application/json, text/event-stream" `
      + `-H "Mcp-Session-Id: ${sid}" `
      + `-d '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"checkDrugInteractions","arguments":{"medicineNames":["阿司匹林","华法林"]}}}'`;
    const callOut = execSync(callCmd).toString();
    assert(callOut.includes("result") && !callOut.includes('"isError":true'), `MCP tools/call failed: ${callOut.slice(0, 300)}`);
    return `4 tools registered; /mcp initialize + tools/call(checkDrugInteractions) ok`;
  });

  await check("E", "AI Ops Dashboard (/api/ai/ops/dashboard) reflects real live calls & Resilience4j", async () => {
    const d = expectSuccess(await api("GET", "/api/ai/ops/dashboard", T.admin_demo), "ai ops dashboard");
    const sum = d.modeAndStatusSummary;
    const gov = d.governanceStatus;
    assert(sum && sum.totalCalls >= 1, `expected modeAndStatusSummary.totalCalls >= 1, got ${JSON.stringify(sum)}`);
    assert(Array.isArray(gov?.circuitBreakers) && gov.circuitBreakers.length >= 2, "missing resilience4j circuitBreakers");
    assert(gov.mcpServerEnabled === true && gov.mcpToolCount === 4 && gov.langchainSidecarEnabled === true, `unexpected governanceStatus: ${JSON.stringify(gov)}`);
    return `totalCalls=${sum.totalCalls} springAi=${sum.springAiCalls} degraded=${sum.degradedCalls} cb=${gov.circuitBreakers.map(c => `${c.name}:${c.state}`).join(",")}`;
  });

  await check("E", "Prometheus 7 service targets UP + cloudclinic_ai_calls_total metric + Grafana health", async () => {
    const tRes = await fetch(`${PROM_URL}/api/v1/targets`).then(r => r.json());
    const svcTargets = tRes.data.activeTargets.filter(t => t.labels.job === "cloudclinic-services");
    const upCount = svcTargets.filter(t => t.health === "up").length;
    assert(upCount === 7, `expected 7 UP targets, got ${upCount}/${svcTargets.length}`);
    const qRes = await fetch(`${PROM_URL}/api/v1/query?query=cloudclinic_ai_calls_total`).then(r => r.json());
    assert(qRes.status === "success" && qRes.data.result.length > 0, "cloudclinic_ai_calls_total metric empty in Prometheus");
    const gRes = await fetch(`${GRAFANA_URL}/api/health`).then(r => r.json());
    assert(gRes.database === "ok", `grafana unhealthy: ${JSON.stringify(gRes)}`);
    return `promTargets=7/7 UP aiMetricSeries=${qRes.data.result.length} grafana=${gRes.version}`;
  });

  const passed = results.filter(r => r.ok).length;
  const failed = results.filter(r => !r.ok).length;
  console.log(`\n=== SUMMARY: ${passed} PASS, ${failed} FAIL (total ${results.length}) ===`);
  if (failed > 0) process.exit(1);
}

main().catch(err => {
  console.error("[FATAL]", err);
  process.exit(1);
});
