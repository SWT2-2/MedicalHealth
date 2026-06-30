const BASE_URL = process.env.BASE_URL || "http://localhost:8080";
const RUN_ID = new Date().toISOString().replace(/[-:.TZ]/g, "").slice(0, 14);
const password = process.env.TEST_PASSWORD || "password";

const state = {
  tokens: {},
  checks: []
};

function log(step, detail = "") {
  const line = detail ? `${step}: ${detail}` : step;
  console.log(line);
  state.checks.push(line);
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function idem(prefix) {
  return `${prefix}-${RUN_ID}-${Math.random().toString(16).slice(2)}`;
}

function authHeaders(role) {
  const token = state.tokens[role];
  return token ? { Authorization: `Bearer ${token}` } : {};
}

async function raw(method, path, { role, body, headers = {}, query } = {}) {
  const url = new URL(path, BASE_URL);
  if (query) {
    Object.entries(query).forEach(([key, value]) => {
      if (value !== undefined && value !== null) url.searchParams.set(key, String(value));
    });
  }
  let response;
  let text;
  for (let attempt = 1; attempt <= 8; attempt += 1) {
    response = await fetch(url, {
      method,
      headers: {
        "Content-Type": "application/json",
        ...authHeaders(role),
        ...headers
      },
      body: body === undefined ? undefined : JSON.stringify(body)
    });
    text = await response.text();
    if (![500, 502, 503, 504].includes(response.status) || attempt === 8) break;
    await sleep(1000 * attempt);
  }
  let json;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = { raw: text };
  }
  if (!response.ok || !json || json.code !== "SUCCESS") {
    const message = json?.message || json?.raw || response.statusText;
    throw new Error(`${method} ${path} failed (${response.status}): ${message}`);
  }
  return json.data;
}

const get = (path, options) => raw("GET", path, options);
const post = (path, options) => raw("POST", path, options);
const put = (path, options) => raw("PUT", path, options);

function assert(condition, message) {
  if (!condition) throw new Error(message);
}

function idCardFor(tag) {
  const entropy = `${RUN_ID}${Date.now()}${process.pid}${Math.random().toString().slice(2)}${tag}`;
  const seed = entropy.split("").reduce((acc, char) => (acc * 31 + char.charCodeAt(0)) % 1_000_000_000, 7);
  const year = String(1970 + (seed % 35)).padStart(4, "0");
  const month = String((Math.floor(seed / 35) % 12) + 1).padStart(2, "0");
  const day = String((Math.floor(seed / 420) % 28) + 1).padStart(2, "0");
  const sequence = String((Math.floor(seed / 11760) % 999) + 1).padStart(3, "0");
  const base = `110101${year}${month}${day}${sequence}`;
  const weights = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2];
  const checks = ["1", "0", "X", "9", "8", "7", "6", "5", "4", "3", "2"];
  const sum = base.split("").reduce((acc, digit, index) => acc + Number(digit) * weights[index], 0);
  return `${base}${checks[sum % 11]}`;
}

async function waitFor(label, fn, { tries = 35, interval = 1000 } = {}) {
  let lastError;
  for (let i = 0; i < tries; i += 1) {
    try {
      const value = await fn();
      if (value) {
        log("跨角色状态就绪", label);
        return value;
      }
    } catch (error) {
      lastError = error;
    }
    await sleep(interval);
  }
  throw lastError || new Error(`Timed out waiting for ${label}`);
}

async function captchaChallenge() {
  const data = await get("/api/auth/captcha");
  const encoded = (data.imageDataUri || "").split(",")[1] || "";
  const svg = Buffer.from(encoded, "base64").toString("utf8");
  const code = svg.match(/>([A-Z0-9]{4,6})<\/text>/i)?.[1];
  assert(data.captchaId && code, "验证码解析失败");
  return { captchaId: data.captchaId, code };
}

async function login(role, username, activeRole) {
  const captcha = await captchaChallenge();
  const data = await post("/api/auth/login", {
    body: { username, password, activeRole, captchaId: captcha.captchaId, captcha: captcha.code }
  });
  state.tokens[role] = data.accessToken;
  log("登录成功", `${username}/${activeRole}`);
}

async function patientRegisterAndLogin() {
  const tag = Number(RUN_ID.slice(-4));
  const phone = `139${Date.now().toString().slice(-6)}88`;
  const registerCaptcha = await captchaChallenge();
  const registerResponse = await post("/api/patient/register", {
    body: {
      realName: `联动患者${RUN_ID}`,
      phone,
      gender: "MALE",
      password,
      birthDate: "1990-01-01",
      idDocumentType: "ID_CARD",
      idDocumentNo: idCardFor(tag),
      address: "跨角色联动测试地址",
      emergencyContactName: "自动化联系人",
      emergencyContactPhone: "13924000002",
      captchaId: registerCaptcha.captchaId,
      captcha: registerCaptcha.code
    }
  });
  const captcha = await captchaChallenge();
  const data = await post("/api/patient/login", {
    body: { username: phone, password, captchaId: captcha.captchaId, captcha: captcha.code }
  });
  state.tokens.patient = data.accessToken;
  log("患者注册登录", `patientId=${registerResponse.patientId}, phone=${phone}`);
  return { patientId: registerResponse.patientId, phone, realName: `联动患者${RUN_ID}` };
}

async function availableSchedule() {
  const now = new Date();
  const start = now.toISOString().slice(0, 10);
  const end = new Date(now.getTime() + 31 * 86400_000).toISOString().slice(0, 10);
  let schedules = await get("/api/catalog/schedules/available", {
    role: "admin",
    query: { doctorProfileId: 101, startDate: start, endDate: end }
  });
  let schedule = schedules.find((item) => item.remainingQuota > 0 && item.status === "OPEN");
  if (schedule) return schedule;

  const future = new Date(now.getTime() + 14 * 86400_000).toISOString().slice(0, 10);
  schedule = await post("/api/catalog/schedules", {
    role: "admin",
    body: {
      doctorProfileId: 101,
      departmentId: 101,
      scheduleDate: future,
      timeSlot: "EVENING",
      totalQuota: 60,
      remainingQuota: 60,
      registrationFee: 30,
      status: "OPEN"
    }
  });
  log("创建测试排班", `scheduleId=${schedule.scheduleId}`);
  return schedule;
}

async function payBill(role, billId, prefix) {
  return post(`/api/billing/charge-bills/${billId}/pay`, {
    role,
    headers: { "Idempotency-Key": idem(`pay-${prefix}`) },
    body: { paymentMethod: "MOCK_PAY", operatorSource: "PATIENT_PORTAL", traceId: idem(`trace-${prefix}`) }
  });
}

async function createPaidRegistration(patient, schedule) {
  const triage = await post("/api/triage/consult", {
    role: "patient",
    body: {
      chiefComplaint: "咳嗽、咽痛两天，低热",
      symptomDescription: "受凉后咽痛、鼻塞、干咳，体温37.8摄氏度，无胸闷气促。",
      medicalHistory: "既往体健，无药物过敏史。",
      visitPurpose: "跨角色联动验证挂号。"
    }
  });
  const registration = await post("/api/registrations", {
    role: "patient",
    headers: { "Idempotency-Key": idem("registration") },
    body: { preConsultationSessionId: triage.sessionId, scheduleId: schedule.scheduleId }
  });
  await payBill("patient", registration.chargeBillId, "registration");
  const paidRegistration = await waitFor("患者缴费后医生端队列可见", async () => {
    const queue = await get("/api/registrations/queue", {
      role: "doctor",
      query: { doctorProfileId: schedule.doctorProfileId, appointmentDate: schedule.scheduleDate }
    });
    return queue.find((ticket) => ticket.registrationId === registration.id && ticket.status === "WAITING");
  });
  const patientRegistrations = await get("/api/registrations", { role: "patient" });
  assert(patientRegistrations.some((item) => item.id === registration.id && item.paymentStatus === "PAID" && item.queueTicketId),
    "患者端挂号列表未同步已支付候诊票");
  log("患者缴费跨角色联动通过", `registrationId=${registration.id}, queueTicketId=${paidRegistration.id}`);
  return { registration: { ...registration, queueTicketId: paidRegistration.id }, queueTicket: paidRegistration };
}

async function acceptVisit(registration) {
  const called = await post(`/api/registrations/queue/${registration.queueTicketId}/call`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("queue-call") }
  });
  assert(called.status === "CALLED", `候诊叫号状态异常: ${called.status}`);
  const accepted = await post(`/api/registrations/queue/${registration.queueTicketId}/accept`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("queue-accept") }
  });
  assert(accepted.status === "IN_CONSULTATION", `候诊接诊状态异常: ${accepted.status}`);
  return waitFor("医生接诊后患者端就诊概览可见", async () => {
    const overview = await get("/api/outpatient/visit-overviews/mine", { role: "patient" });
    return overview.find((item) => item.registrationId === registration.id);
  });
}

async function initializeVisit(visitCase) {
  await put(`/api/outpatient/visit-cases/${visitCase.visitCaseId}/initial-consultation`, {
    role: "doctor",
    body: {
      chiefComplaint: "咳嗽、咽痛两天，低热",
      presentIllness: "受凉后咽痛鼻塞干咳，无胸闷气促。",
      physicalExam: "体温37.8摄氏度，咽部充血，双肺呼吸音清。"
    }
  });
  await post(`/api/outpatient/visit-cases/${visitCase.visitCaseId}/diagnoses`, {
    role: "doctor",
    body: {
      diagnosisCode: "J06.900",
      diagnosisName: "急性上呼吸道感染",
      primaryDiagnosis: true
    }
  });
}

async function createAndPayOrders(visitCase) {
  const catalog = await get("/api/catalog/medical-items", {
    role: "doctor",
    query: { status: "ENABLED", size: 100 }
  });
  const items = catalog.items || [];
  const examItem = items.find((item) => item.itemType === "EXAMINATION" && !/CT|计算机断层/i.test(item.name))
    || items.find((item) => item.itemType === "EXAMINATION");
  const labItem = items.find((item) => item.itemType === "LAB_TEST" && item.id === 2101)
    || items.find((item) => item.itemType === "LAB_TEST");
  const treatmentItem = items.find((item) => item.itemType === "TREATMENT" && item.id === 2201)
    || items.find((item) => item.itemType === "TREATMENT");
  assert(examItem && labItem && treatmentItem, "缺少检查/检验/处置目录");

  const orders = [];
  for (const [orderType, item, instructions] of [
    ["EXAMINATION", examItem, "低热伴咽痛，完成基础检查。"],
    ["LAB_TEST", labItem, "采血检查炎症指标。"],
    ["TREATMENT", treatmentItem, "咽痛咳嗽对症雾化。"]
  ]) {
    const order = await post(`/api/outpatient/visit-cases/${visitCase.visitCaseId}/medical-orders/confirm`, {
      role: "doctor",
      headers: { "Idempotency-Key": idem(`order-${orderType}`) },
      body: { orderType, itemId: item.id, itemName: item.name, quantity: 1, instructions }
    });
    orders.push(order);
  }
  let bills = await get("/api/billing/charge-bills", { role: "patient" });
  const billIds = [];
  for (const order of orders) {
    const bill = bills.find((item) => item.id === order.chargeBillId && item.status === "UNPAID");
    assert(bill, `患者端未看到医嘱待缴费单 order=${order.id}`);
    await payBill("patient", bill.id, `order-${order.orderType}`);
    billIds.push(bill.id);
  }
  const [examTask, labTask, treatmentTask] = await Promise.all([
    waitFor("患者缴费后检查端任务可见", async () => {
      const list = await get("/api/medical-tech/tasks", { role: "exam", query: { taskType: "EXAMINATION" } });
      return list.find((task) => task.visitCaseId === visitCase.visitCaseId);
    }),
    waitFor("患者缴费后检验端任务可见", async () => {
      const list = await get("/api/medical-tech/tasks", { role: "lab", query: { taskType: "LAB_TEST" } });
      return list.find((task) => task.visitCaseId === visitCase.visitCaseId);
    }),
    waitFor("患者缴费后处置端任务可见", async () => {
      const list = await get("/api/treatment/tasks", { role: "treatment", query: { taskType: "TREATMENT" } });
      return list.find((task) => task.visitCaseId === visitCase.visitCaseId);
    })
  ]);
  log("患者缴费后执行科室联动通过", `billIds=${billIds.join(",")}`);
  return { examTask, labTask, treatmentTask };
}

async function finishExecutionTasks(tasks) {
  const acceptedExam = await post(`/api/medical-tech/tasks/${tasks.examTask.id}/accept`, { role: "exam" });
  assert(acceptedExam.status === "ACCEPTED", `检查接收状态异常: ${acceptedExam.status}`);
  const startedExam = await post(`/api/medical-tech/tasks/${tasks.examTask.id}/start`, { role: "exam" });
  assert(startedExam.status === "IN_PROGRESS", `检查执行中状态异常: ${startedExam.status}`);
  const completedExam = await post(`/api/medical-tech/tasks/${tasks.examTask.id}/complete`, {
    role: "exam",
    body: { executionSummary: "检查执行完成。" }
  });
  assert(completedExam.status === "COMPLETED", `检查完成状态异常: ${completedExam.status}`);
  const finalExam = await post(`/api/medical-tech/tasks/${tasks.examTask.id}/final-result`, {
    role: "exam",
    body: { resultContent: "基础检查未见明显急性异常。", conclusion: "未见明显异常" }
  });
  assert(finalExam.resultContent, "检查最终结果内容缺失");

  const sampledLab = await post(`/api/medical-tech/tasks/${tasks.labTask.id}/sample-collect`, { role: "lab" });
  assert(sampledLab.status === "SAMPLE_COLLECTED", `检验采样状态异常: ${sampledLab.status}`);
  const acceptedLab = await post(`/api/medical-tech/tasks/${tasks.labTask.id}/accept`, { role: "lab" });
  assert(acceptedLab.status === "ACCEPTED", `检验接收状态异常: ${acceptedLab.status}`);
  const startedLab = await post(`/api/medical-tech/tasks/${tasks.labTask.id}/start`, { role: "lab" });
  assert(startedLab.status === "IN_PROGRESS", `检验执行中状态异常: ${startedLab.status}`);
  const completedLab = await post(`/api/medical-tech/tasks/${tasks.labTask.id}/complete`, {
    role: "lab",
    body: { executionSummary: "检验执行完成。" }
  });
  assert(completedLab.status === "COMPLETED", `检验完成状态异常: ${completedLab.status}`);
  const finalLab = await post(`/api/medical-tech/tasks/${tasks.labTask.id}/final-result`, {
    role: "lab",
    body: { resultContent: "白细胞计数轻度升高。", conclusion: "结合临床随诊。" }
  });
  assert(finalLab.resultContent, "检验最终结果内容缺失");
  const doctorResults = await get("/api/medical-tech/visit-results", {
    role: "doctor",
    query: { visitCaseId: tasks.examTask.visitCaseId }
  });
  assert(doctorResults.some((task) => task.id === tasks.examTask.id
    && task.status === "FINAL_RESULT_CONFIRMED"
    && task.finalResult?.resultContent?.includes("基础检查")),
    "医生端未看到检查最终结果回流");
  assert(doctorResults.some((task) => task.id === tasks.labTask.id
    && task.status === "FINAL_RESULT_CONFIRMED"
    && task.finalResult?.resultContent?.includes("白细胞")),
    "医生端未看到检验最终结果回流");
  log("检查检验执行到结果回流并供医生查看", `examTask=${tasks.examTask.id}, labTask=${tasks.labTask.id}`);

  await post(`/api/treatment/tasks/${tasks.treatmentTask.id}/accept`, { role: "treatment" });
  await post(`/api/treatment/tasks/${tasks.treatmentTask.id}/start`, { role: "treatment" });
  await post(`/api/treatment/tasks/${tasks.treatmentTask.id}/execution-records`, {
    role: "treatment",
    body: { executionContent: "完成雾化吸入一次。", materialsUsed: "雾化面罩、药液" }
  });
  await post(`/api/treatment/tasks/${tasks.treatmentTask.id}/complete`, {
    role: "treatment",
    body: { executionSummary: "雾化处置完成。", materialsUsed: "雾化面罩、药液" }
  });
}

async function createConfirmedPrescription(patient, registration, visitCase) {
  const medicines = await get("/api/catalog/medicines", {
    role: "doctor",
    query: { status: "ENABLED", keyword: "氨溴索", size: 20 }
  });
  const medicine = (medicines.items || [])[0] || { id: 1001, genericName: "盐酸氨溴索口服液", price: 28.5 };
  const prescription = await post("/api/prescriptions", {
    role: "doctor",
    body: {
      visitCaseId: visitCase.visitCaseId,
      registrationId: registration.id,
      patientId: patient.patientId,
      departmentId: visitCase.departmentId,
      diagnosisSummary: "急性上呼吸道感染，咳嗽咽痛低热。",
      items: [{
        drugId: medicine.id,
        drugName: medicine.genericName,
        dosage: "10ml",
        usageMethod: "口服",
        frequency: "每日三次",
        durationDays: 5,
        quantity: 1,
        unitPrice: medicine.price,
        remarks: "按说明服用"
      }]
    }
  });
  const aiReview = await post(`/api/prescriptions/${prescription.id}/ai-review`, {
    role: "doctor",
    body: {
      prescriptionId: prescription.id,
      riskLevel: "LOW",
      medicationSuggestions: "用药方案与症状相符。",
      interactionWarnings: "未发现明确相互作用。"
    }
  });
  const confirmed = await post(`/api/prescriptions/${prescription.id}/confirm`, {
    role: "doctor",
    body: { aiReviewRecordId: aiReview.id, approvalReference: "CROSS-ROLE-E2E" }
  });
  const patientPrescription = await waitFor("医生确认处方后患者端处方待缴费可见", async () => {
    const list = await get("/api/prescriptions/mine", { role: "patient" });
    return list.find((item) => item.id === prescription.id
      && item.chargeBillId
      && item.payment?.paymentStatus === "UNPAID");
  });
  const patientBills = await get("/api/billing/charge-bills", { role: "patient" });
  assert(patientBills.some((bill) => bill.id === confirmed.chargeBillId && bill.status === "UNPAID"),
    "医生确认处方后患者端未看到处方待缴费账单");
  log("医生确认处方跨角色联动通过", `prescriptionId=${prescription.id}, billId=${confirmed.chargeBillId}`);
  return patientPrescription;
}

async function payPrescriptionAndDispense(prescription) {
  await payBill("patient", prescription.chargeBillId, "prescription");
  const dispenseOrder = await waitFor("患者处方缴费后药房发药单可见", async () => {
    const list = await get("/api/pharmacy/dispense-orders", { role: "pharmacy" });
    return list.find((order) => order.prescriptionId === prescription.id);
  });
  const patientOrder = await waitFor("患者处方缴费后患者端取药记录可见", async () => {
    const list = await get("/api/pharmacy/dispense-orders/mine", { role: "patient" });
    return list.find((order) => order.id === dispenseOrder.id);
  });
  assert(patientOrder.status === dispenseOrder.status, "患者端取药记录状态与药房端不一致");
  await post(`/api/pharmacy/dispense-orders/${dispenseOrder.id}/prepare`, {
    role: "pharmacy",
    headers: { "Idempotency-Key": idem("pharmacy-prepare") },
    body: { remarks: "跨角色测试备药完成。" }
  });
  await post(`/api/pharmacy/dispense-orders/${dispenseOrder.id}/dispense`, {
    role: "pharmacy",
    headers: { "Idempotency-Key": idem("pharmacy-dispense") },
    body: { remarks: "跨角色测试发药完成。" }
  });
  await waitFor("药房发药后患者端显示已发药", async () => {
    const list = await get("/api/pharmacy/dispense-orders/mine", { role: "patient" });
    return list.find((order) => order.id === dispenseOrder.id && order.status === "DISPENSED");
  });
  log("处方缴费后药房/患者联动通过", `dispenseOrderId=${dispenseOrder.id}`);
  return dispenseOrder;
}

async function requestReturnAndRefund(dispenseOrder) {
  const drugId = dispenseOrder.items?.[0]?.drugId;
  const quantity = dispenseOrder.items?.[0]?.quantity || 0;
  assert(drugId && quantity > 0, "发药单缺少库存校验所需药品明细");
  const beforeReturnInventory = await get("/api/pharmacy/inventory", { role: "pharmacy" });
  const beforeReturnItem = beforeReturnInventory.find((item) => item.drugId === drugId);
  const beforeReturnStock = beforeReturnItem?.stockQuantity ?? 0;
  const beforeReturnLocked = beforeReturnItem?.lockedQuantity ?? 0;
  const returnRecord = await post(`/api/pharmacy/dispense-orders/${dispenseOrder.id}/returns`, {
    role: "pharmacy",
    headers: { "Idempotency-Key": idem("pharmacy-return") },
    body: { reason: "跨角色联动测试退药退款。" }
  });
  assert(returnRecord.refundRecordId, "药房退药未创建收费退款单");
  await waitFor("药房退药后收费端退款单可见", async () => {
    const refunds = await get(`/api/billing/charge-bills/${returnRecord.chargeBillId}/refunds`, { role: "cashier" });
    return refunds.find((refund) => refund.id === returnRecord.refundRecordId && refund.status === "APPLIED");
  });
  await waitFor("药房退药后患者端费用显示退款中", async () => {
    const bills = await get("/api/billing/charge-bills", { role: "patient" });
    return bills.find((bill) => bill.id === returnRecord.chargeBillId && bill.status === "REFUNDING");
  });
  const approved = await post(`/api/billing/refunds/${returnRecord.refundRecordId}/approve`, {
    role: "cashier",
    headers: { "Idempotency-Key": idem("approve-return-refund") },
    body: { operatorId: "cashier_demo" }
  });
  assert(approved.status === "SUCCEEDED", "收费端退药退款未成功");
  await waitFor("收费退款成功后药房退药终态同步", async () => {
    const returns = await get(`/api/pharmacy/dispense-orders/${dispenseOrder.id}/returns`, { role: "pharmacy" });
    return returns.find((item) => item.id === returnRecord.id && item.status === "RETURNED");
  });
  await waitFor("收费退款成功后患者端费用同步已退款", async () => {
    const bills = await get("/api/billing/charge-bills", { role: "patient" });
    return bills.find((bill) => bill.id === returnRecord.chargeBillId && bill.status === "REFUNDED");
  });
  await waitFor("收费退款成功后患者端发药单同步退药", async () => {
    const orders = await get("/api/pharmacy/dispense-orders/mine", { role: "patient" });
    return orders.find((order) => order.id === dispenseOrder.id && order.returnStatus === "RETURNED");
  });
  await waitFor("退药退款成功后药房库存恢复", async () => {
    const inventory = await get("/api/pharmacy/inventory", { role: "pharmacy" });
    return inventory.find((item) => item.drugId === drugId
      && item.stockQuantity === beforeReturnStock + quantity
      && item.lockedQuantity === beforeReturnLocked);
  });
  log("药房退药后收费/患者联动通过", `returnId=${returnRecord.id}, refundId=${returnRecord.refundRecordId}`);
}

async function archiveAndVerify(patient, visitCase, prescription, dispenseOrder) {
  const draft = await post("/api/medical-record/generate", {
    role: "doctor",
    body: {
      visitCaseId: visitCase.visitCaseId,
      patientId: patient.patientId,
      patientName: patient.realName,
      doctorStaffId: visitCase.doctorStaffId,
      departmentId: visitCase.departmentId,
      sourceSnapshot: "跨角色联动测试归档快照。",
      ragHit: true,
      aiDegraded: false,
      content: {
        chiefComplaint: "咳嗽、咽痛两天，低热",
        presentIllness: "受凉后咽痛、鼻塞、干咳，低热。",
        pastHistory: "既往体健。",
        physicalExam: "咽部充血，双肺呼吸音清。",
        auxiliaryExamSummary: "检查检验结果已回流。",
        treatmentSummary: "处置完成，处方曾发药并完成退药退款联动。",
        diagnosis: "急性上呼吸道感染",
        treatmentAdvice: "休息、多饮水，必要时复诊。"
      }
    }
  });
  const record = await post("/api/medical-record/save", {
    role: "doctor",
    headers: { "Idempotency-Key": idem("save-record") },
    body: {
      draftId: draft.id,
      visitCaseId: visitCase.visitCaseId,
      patientId: patient.patientId,
      patientName: patient.realName,
      doctorStaffId: visitCase.doctorStaffId,
      departmentId: visitCase.departmentId,
      content: {
        chiefComplaint: draft.chiefComplaint,
        presentIllness: draft.presentIllness,
        pastHistory: draft.pastHistory,
        physicalExam: draft.physicalExam,
        auxiliaryExamSummary: draft.auxiliaryExamSummary,
        treatmentSummary: draft.treatmentSummary,
        diagnosis: draft.diagnosis,
        treatmentAdvice: draft.treatmentAdvice
      }
    }
  });
  const checklist = {
    paymentCompleted: true,
    refundInProgress: false,
    medicalTechResultCompleted: true,
    treatmentCompleted: true,
    dispenseCompleted: true,
    notificationFailed: false,
    aiDegraded: false,
    ragMissed: false
  };
  await post("/api/case-archives/check", {
    role: "doctor",
    query: { visitCaseId: visitCase.visitCaseId },
    body: checklist
  });
  const archive = await post("/api/case-archives/archive", {
    role: "doctor",
    headers: { "Idempotency-Key": idem("archive") },
    body: { visitCaseId: visitCase.visitCaseId, checklist }
  });
  assert(archive.status === "ARCHIVED", "病案归档未进入 ARCHIVED");
  await waitFor("病历归档后医生端病例首页已归档", async () => {
    const home = await get(`/api/outpatient/visit-cases/${visitCase.visitCaseId}/medical-record-home`, { role: "doctor" });
    return home.workflowStatus?.archived === true && home.visitCase?.status === "COMPLETED";
  });
  await waitFor("病历归档后患者端病历可见", async () => {
    const records = await get("/api/medical-record/list", { role: "patient", query: { patientId: patient.patientId } });
    return records.find((item) => item.id === record.id && item.status === "ARCHIVED");
  });
  await waitFor("病历归档后患者端就诊概览完成", async () => {
    const overviews = await get("/api/outpatient/visit-overviews/mine", { role: "patient" });
    return overviews.find((item) => item.visitCaseId === visitCase.visitCaseId && item.status === "COMPLETED");
  });
  await waitFor("病历归档后患者端挂号和候诊进入终态", async () => {
    const registrations = await get("/api/registrations", { role: "patient" });
    const registration = registrations.find((item) => item.id === visitCase.registrationId);
    if (!registration) return false;
    const queue = await get("/api/registrations/queue", {
      role: "doctor",
      query: { doctorProfileId: registration.doctorProfileId, appointmentDate: registration.appointmentDate }
    });
    const ticket = queue.find((item) => item.registrationId === visitCase.registrationId);
    return registration?.status === "COMPLETED" && ticket?.status === "DONE";
  });
  log("病历归档跨角色联动通过", `recordId=${record.id}, archiveId=${archive.id}, prescriptionId=${prescription.id}, dispenseOrderId=${dispenseOrder.id}`);
}

async function main() {
  await login("doctor", "doctor_resp_demo", "DOCTOR");
  await login("exam", "exam_doctor_demo", "EXAM_DOCTOR");
  await login("lab", "lab_doctor_demo", "LAB_DOCTOR");
  await login("treatment", "treatment_demo", "TREATMENT");
  await login("pharmacy", "pharmacy_demo", "PHARMACY");
  await login("cashier", "cashier_demo", "CASHIER");
  await login("admin", "admin_demo", "ADMIN");

  const patient = await patientRegisterAndLogin();
  const schedule = await availableSchedule();
  const { registration } = await createPaidRegistration(patient, schedule);
  const visitCase = await acceptVisit(registration);
  await initializeVisit(visitCase);
  const tasks = await createAndPayOrders(visitCase);
  await finishExecutionTasks(tasks);
  const prescription = await createConfirmedPrescription(patient, registration, visitCase);
  const dispenseOrder = await payPrescriptionAndDispense(prescription);
  await requestReturnAndRefund(dispenseOrder);
  await archiveAndVerify(patient, visitCase, prescription, dispenseOrder);

  console.log(`CROSS_ROLE_SUMMARY ${JSON.stringify({
    runId: RUN_ID,
    patientId: patient.patientId,
    registrationId: registration.id,
    visitCaseId: visitCase.visitCaseId,
    prescriptionId: prescription.id,
    dispenseOrderId: dispenseOrder.id,
    checks: state.checks
  }, null, 2)}`);
}

main().catch((error) => {
  console.error(`CROSS_ROLE_FAILED ${error.stack || error.message}`);
  process.exit(1);
});
