const BASE_URL = process.env.BASE_URL || "http://localhost:8080";
const RUN_ID = new Date().toISOString().replace(/[-:.TZ]/g, "").slice(0, 14);
const password = process.env.TEST_PASSWORD || "password";

const state = {
  tokens: {},
  sessions: {},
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

function jwtPayload(token) {
  if (!token) return {};
  const [, payload] = token.split(".");
  if (!payload) return {};
  const normalized = payload.replace(/-/g, "+").replace(/_/g, "/");
  const padded = normalized.padEnd(Math.ceil(normalized.length / 4) * 4, "=");
  return JSON.parse(Buffer.from(padded, "base64").toString("utf8"));
}

async function raw(method, path, { role, body, headers = {}, query, expectSuccess = true } = {}) {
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
  const ok = response.ok && json && json.code === "SUCCESS";
  if (expectSuccess && !ok) {
    const message = json?.message || json?.raw || response.statusText;
    throw new Error(`${method} ${path} failed (${response.status}): ${message}`);
  }
  if (!expectSuccess && ok) {
    throw new Error(`${method} ${path} unexpectedly succeeded`);
  }
  return expectSuccess ? json.data : { status: response.status, body: json };
}

const get = (path, options) => raw("GET", path, options);
const post = (path, options) => raw("POST", path, options);
const put = (path, options) => raw("PUT", path, options);

function assert(condition, message) {
  if (!condition) throw new Error(message);
}

function idCardFor(tag) {
  const seed = Number(`${RUN_ID.slice(-8)}${String(tag).padStart(2, "0").slice(-2)}`) % 100000;
  const day = String((seed % 28) + 1).padStart(2, "0");
  const month = String((Math.floor(seed / 28) % 12) + 1).padStart(2, "0");
  const sequence = String((Math.floor(seed / 336) % 1000) || 1).padStart(3, "0");
  const base = `1101011990${month}${day}${sequence}`;
  const weights = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2];
  const checks = ["1", "0", "X", "9", "8", "7", "6", "5", "4", "3", "2"];
  const sum = base.split("").reduce((acc, digit, index) => acc + Number(digit) * weights[index], 0);
  return `${base}${checks[sum % 11]}`;
}

async function waitFor(label, fn, { tries = 30, interval = 1000 } = {}) {
  let lastError;
  for (let i = 0; i < tries; i += 1) {
    try {
      const value = await fn();
      if (value) {
        log("异步结果就绪", label);
        return value;
      }
    } catch (error) {
      lastError = error;
    }
    await sleep(interval);
  }
  throw lastError || new Error(`Timed out waiting for ${label}`);
}

async function login(role, username, activeRole) {
  const captcha = await captchaChallenge();
  const data = await post("/api/auth/login", {
    body: { username, password, activeRole, captchaId: captcha.captchaId, captcha: captcha.code }
  });
  state.tokens[role] = data.accessToken;
  state.sessions[role] = { ...jwtPayload(data.accessToken), ...data };
  log("登录成功", `${username}/${activeRole}`);
  return data;
}

async function captchaChallenge() {
  const data = await get("/api/auth/captcha");
  const imageData = data.imageDataUri || "";
  const encoded = imageData.includes(",") ? imageData.split(",")[1] : "";
  const svg = Buffer.from(encoded, "base64").toString("utf8");
  const code = svg.match(/>([A-Z0-9]{4,6})<\/text>/i)?.[1];
  assert(data.captchaId && code, "验证码解析失败");
  return { captchaId: data.captchaId, code };
}

async function patientRegisterAndLogin(tag) {
  const phone = `139${Date.now().toString().slice(-6)}${String(tag).padStart(2, "0").slice(-2)}`;
  const registerCaptcha = await captchaChallenge();
  const registerResponse = await post("/api/patient/register", {
    body: {
      realName: `分支患者${RUN_ID}${tag}`,
      phone,
      gender: "MALE",
      password,
      birthDate: "1990-01-01",
      idDocumentType: "ID_CARD",
      idDocumentNo: idCardFor(tag),
      address: "异常分支自动化测试地址",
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
  const role = `patient${tag}`;
  state.tokens[role] = data.accessToken;
  log("患者注册登录", `tag=${tag}, patientId=${registerResponse.patientId}`);
  return { role, phone, patientId: registerResponse.patientId };
}

async function availableSchedule() {
  const now = new Date();
  const start = now.toISOString().slice(0, 10);
  const end = new Date(now.getTime() + 31 * 86400_000).toISOString().slice(0, 10);
  const doctorProfileId = Number(state.sessions.doctor?.profileId || 0);
  const doctorDepartmentId = Number(state.sessions.doctor?.departmentId || 0);
  assert(doctorProfileId, "医生登录响应缺少 profileId，无法验证候诊队列权限");
  let schedules = await get("/api/catalog/schedules/available", {
    role: "admin",
    query: { doctorProfileId, startDate: start, endDate: end }
  });
  let schedule = schedules.find((item) => item.remainingQuota > 0 && item.status === "OPEN");
  if (schedule) return schedule;

  const future = new Date(now.getTime() + 14 * 86400_000).toISOString().slice(0, 10);
  try {
    schedule = await post("/api/catalog/schedules", {
      role: "admin",
      body: {
        doctorProfileId,
        departmentId: doctorDepartmentId || 101,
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
  } catch (error) {
    schedules = await get("/api/catalog/schedules/available", {
      role: "admin",
      query: { doctorProfileId, startDate: start, endDate: end }
    });
    schedule = schedules.find((item) => item.remainingQuota > 0 && item.status === "OPEN");
    if (schedule) return schedule;
    throw error;
  }
}

async function triage(patientRole) {
  return post("/api/triage/consult", {
    role: patientRole,
    body: {
      chiefComplaint: "咳嗽、咽痛两天，低热",
      symptomDescription: "受凉后咽痛、鼻塞、干咳，体温37.8摄氏度，无胸闷气促。",
      medicalHistory: "既往体健，无药物过敏史。",
      visitPurpose: "希望获得门诊诊疗建议并挂号。"
    }
  });
}

async function createRegistration(patientRole, schedule, preConsultationSessionId) {
  return post("/api/registrations", {
    role: patientRole,
    headers: { "Idempotency-Key": idem("registration") },
    body: { preConsultationSessionId, scheduleId: schedule.scheduleId }
  });
}

async function payBill(role, billId, prefix) {
  return post(`/api/billing/charge-bills/${billId}/pay`, {
    role,
    headers: { "Idempotency-Key": idem(`pay-${prefix}`) },
    body: { paymentMethod: "MOCK_PAY", operatorSource: "PATIENT_PORTAL", traceId: idem(`trace-${prefix}`) }
  });
}

async function prepareVisit(tag, { acceptQueue = true } = {}) {
  const patient = await patientRegisterAndLogin(tag);
  const triageResult = await triage(patient.role);
  const schedule = await availableSchedule();
  const registration = await createRegistration(patient.role, schedule, triageResult.sessionId);
  await payBill(patient.role, registration.chargeBillId, `registration-${tag}`);
  const paidRegistration = await waitFor(`队列票生成 tag=${tag}`, async () => {
    const list = await get("/api/registrations", { role: patient.role });
    return list.find((item) => item.id === registration.id && item.queueTicketId);
  });
  if (!acceptQueue) {
    return { ...patient, schedule, registration: paidRegistration };
  }
  await post(`/api/registrations/queue/${paidRegistration.queueTicketId}/call`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("queue-call") }
  });
  await post(`/api/registrations/queue/${paidRegistration.queueTicketId}/accept`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("queue-accept") }
  });
  const visitCase = await initializeVisit(tag, registration.id);
  return { ...patient, schedule, registration: paidRegistration, visitCase };
}

async function initializeVisit(tag, registrationId) {
  const visitCase = await waitFor(`就诊单生成 tag=${tag}`, async () => get("/api/outpatient/visit-cases/by-registration", {
    role: "doctor",
    query: { registrationId }
  }));
  await put(`/api/outpatient/visit-cases/${visitCase.id}/initial-consultation`, {
    role: "doctor",
    body: {
      chiefComplaint: "咳嗽、咽痛两天，低热",
      presentIllness: "受凉后咽痛鼻塞干咳，无胸闷气促。",
      physicalExam: "体温37.8摄氏度，咽部充血，双肺呼吸音清。"
    }
  });
  await post(`/api/outpatient/visit-cases/${visitCase.id}/diagnoses`, {
    role: "doctor",
    body: {
      diagnosisCode: "J06.900",
      diagnosisName: "急性上呼吸道感染",
      primaryDiagnosis: true
    }
  });
  return visitCase;
}

async function medicalItems() {
  const page = await get("/api/catalog/medical-items", {
    role: "doctor",
    query: { status: "ENABLED", size: 100 }
  });
  const items = page.items || [];
  const exam = items.find((item) => item.itemType === "EXAMINATION" && !/CT|计算机断层/i.test(`${item.name} ${item.code || ""}`))
    || items.find((item) => item.itemType === "EXAMINATION");
  const lab = items.find((item) => item.itemType === "LAB_TEST");
  const treatment = items.find((item) => item.itemType === "TREATMENT");
  assert(exam && lab && treatment, "缺少检查/检验/处置项目目录");
  return { exam, lab, treatment };
}

async function confirmOrder(visitCaseId, orderType, item, instructions) {
  return post(`/api/outpatient/visit-cases/${visitCaseId}/medical-orders/confirm`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem(`order-${orderType}`) },
    body: {
      orderType,
      itemId: item.id,
      itemName: item.name,
      quantity: 1,
      instructions
    }
  });
}

async function waitBillForOrder(patientRole, order) {
  if (order.chargeBillId) {
    return get(`/api/billing/charge-bills/${order.chargeBillId}`, { role: patientRole });
  }
  return waitFor(`医嘱账单生成 order=${order.id}`, async () => {
    const bills = await get("/api/billing/charge-bills", { role: patientRole });
    return bills.find((bill) => bill.medicalOrderId === order.id || bill.businessId === order.id);
  });
}

async function testUnpaidRegistrationCancel() {
  const patient = await patientRegisterAndLogin(10);
  const triageResult = await triage(patient.role);
  const schedule = await availableSchedule();
  const registration = await createRegistration(patient.role, schedule, triageResult.sessionId);
  const cancelled = await post(`/api/registrations/${registration.id}/cancel`, {
    role: patient.role,
    headers: { "Idempotency-Key": idem("cancel-unpaid-registration") },
    body: { reason: "患者临时取消未支付挂号" }
  });
  assert(cancelled.status === "CANCELLED", `未支付挂号取消状态异常: ${cancelled.status}`);
  assert(cancelled.paymentStatus === "CANCELLED", `未支付挂号费用状态异常: ${cancelled.paymentStatus}`);
  const bill = await get(`/api/billing/charge-bills/${registration.chargeBillId}`, { role: patient.role });
  assert(bill.status === "CANCELLED", `未支付挂号账单未取消: ${bill.status}`);
  log("未支付挂号取消分支通过", `registrationId=${registration.id}, billId=${bill.id}`);
}

async function testQueueBranches() {
  const ctx = await prepareVisit(11, { acceptQueue: false });
  const ticketId = ctx.registration.queueTicketId;
  const initial = await get("/api/registrations/queue", {
    role: "doctor",
    query: { doctorProfileId: ctx.schedule.doctorProfileId, appointmentDate: ctx.schedule.scheduleDate }
  });
  assert(initial.some((ticket) => ticket.id === ticketId && ticket.status === "WAITING"),
    "候诊票初始状态不是 WAITING");
  await raw("POST", `/api/registrations/queue/${ticketId}/skip`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("queue-skip-invalid") },
    expectSuccess: false
  });
  const called = await post(`/api/registrations/queue/${ticketId}/call`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("queue-call-branch") }
  });
  assert(called.status === "CALLED", `叫号状态异常: ${called.status}`);
  const skipped = await post(`/api/registrations/queue/${ticketId}/skip`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("queue-skip") }
  });
  assert(skipped.status === "SKIPPED", `跳过状态异常: ${skipped.status}`);
  const recalled = await post(`/api/registrations/queue/${ticketId}/recall`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("queue-recall") }
  });
  assert(recalled.status === "CALLED", `重叫状态异常: ${recalled.status}`);
  const accepted = await post(`/api/registrations/queue/${ticketId}/accept`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("queue-accept-branch") }
  });
  assert(accepted.status === "IN_CONSULTATION", `接诊状态异常: ${accepted.status}`);
  const done = await post(`/api/registrations/queue/${ticketId}/complete`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("queue-complete") }
  });
  assert(done.status === "DONE", `完成终态异常: ${done.status}`);
  const patientRegistrations = await get("/api/registrations", { role: ctx.role });
  assert(patientRegistrations.some((item) => item.id === ctx.registration.id && item.status === "COMPLETED"),
    "患者端挂号记录未同步候诊完成终态");
  log("候诊异常与终态分支通过", `ticketId=${ticketId}`);
}

async function testMedicalTechAndTreatmentBranches() {
  const ctx = await prepareVisit(12);
  const items = await medicalItems();
  const examOrder = await confirmOrder(ctx.visitCase.id, "EXAMINATION", items.exam, "低热咽痛，先做基础检查，避免普通感冒直接开 CT。");
  const labOrder = await confirmOrder(ctx.visitCase.id, "LAB_TEST", items.lab, "采血检查炎症指标。");
  const treatmentOrder = await confirmOrder(ctx.visitCase.id, "TREATMENT", items.treatment, "对症雾化处置。");
  for (const order of [examOrder, labOrder, treatmentOrder]) {
    const bill = await waitBillForOrder(ctx.role, order);
    await payBill(ctx.role, bill.id, `${order.orderType}-${order.id}`);
  }

  const examTask = await waitFor("检查任务创建", async () => {
    const list = await get("/api/medical-tech/tasks", { role: "exam", query: { taskType: "EXAMINATION" } });
    return list.find((task) => task.visitCaseId === ctx.visitCase.id);
  });
  assert(examTask.status === "CREATED", `检查任务初始状态异常: ${examTask.status}`);
  const acceptedExam = await post(`/api/medical-tech/tasks/${examTask.id}/accept`, { role: "exam" });
  assert(acceptedExam.status === "ACCEPTED", `检查接收状态异常: ${acceptedExam.status}`);
  const startedExam = await post(`/api/medical-tech/tasks/${examTask.id}/start`, { role: "exam" });
  assert(startedExam.status === "IN_PROGRESS", `检查执行中状态异常: ${startedExam.status}`);
  const completedExam = await post(`/api/medical-tech/tasks/${examTask.id}/complete`, {
    role: "exam",
    body: { executionSummary: "检查执行完成，图像质量可用于判读。" }
  });
  assert(completedExam.status === "COMPLETED", `检查完成状态异常: ${completedExam.status}`);
  const examAi = await post(`/api/medical-tech/tasks/${examTask.id}/ai-preliminary-reports/generate`, {
    role: "exam",
    body: { extraInput: { itemName: examTask.itemName, symptom: "咳嗽咽痛低热" } }
  });
  const modifiedReport = await post(`/api/medical-tech/ai-preliminary-reports/${examAi.id}/review`, {
    role: "exam",
    body: {
      action: "MODIFY",
      modifiedReportContent: "人工修订后初步报告：未见明显急性异常，建议结合临床。",
      reviewComment: "AI 报告已人工修改后采纳。"
    }
  });
  assert(modifiedReport.status === "MODIFIED_ADOPTED", `AI 报告修改采纳状态异常: ${modifiedReport.status}`);
  const imageAi = await post(`/api/medical-tech/tasks/${examTask.id}/image-analysis`, {
    role: "exam",
    body: { extraInput: { imageId: "branch-image-001", itemName: examTask.itemName } }
  });
  const rejectedImage = await post(`/api/medical-tech/image-analysis/${imageAi.id}/review`, {
    role: "exam",
    body: { action: "REJECT", reviewComment: "演示复核：影像 AI 结果不适用于本次检查，拒绝采纳。" }
  });
  assert(rejectedImage.reviewStatus === "REJECTED" || rejectedImage.status === "REJECTED",
    `影像 AI 拒绝状态异常: ${rejectedImage.reviewStatus || rejectedImage.status}`);
  const finalExam = await post(`/api/medical-tech/tasks/${examTask.id}/final-result`, {
    role: "exam",
    body: { resultContent: "检查最终结果：未见明显异常。", conclusion: "未见明显异常" }
  });
  assert(finalExam.resultContent && finalExam.conclusion, "检查最终结果内容缺失");
  const doctorExamResults = await get("/api/medical-tech/visit-results", {
    role: "doctor",
    query: { visitCaseId: ctx.visitCase.id }
  });
  assert(doctorExamResults.some((task) => task.id === examTask.id
    && task.status === "FINAL_RESULT_CONFIRMED"
    && task.finalResult?.resultContent?.includes("检查最终结果")),
    "医生端未看到检查最终结果");
  log("医技 AI 修改/拒绝/最终结果分支通过", `taskId=${examTask.id}`);

  const labTask = await waitFor("检验任务创建", async () => {
    const list = await get("/api/medical-tech/tasks", { role: "lab", query: { taskType: "LAB_TEST" } });
    return list.find((task) => task.visitCaseId === ctx.visitCase.id);
  });
  assert(labTask.status === "CREATED", `检验任务初始状态异常: ${labTask.status}`);
  const sampledLab = await post(`/api/medical-tech/tasks/${labTask.id}/sample-collect`, { role: "lab" });
  assert(sampledLab.status === "SAMPLE_COLLECTED", `检验采样状态异常: ${sampledLab.status}`);
  const acceptedLab = await post(`/api/medical-tech/tasks/${labTask.id}/accept`, { role: "lab" });
  assert(acceptedLab.status === "ACCEPTED", `检验接收状态异常: ${acceptedLab.status}`);
  const startedLab = await post(`/api/medical-tech/tasks/${labTask.id}/start`, { role: "lab" });
  assert(startedLab.status === "IN_PROGRESS", `检验执行中状态异常: ${startedLab.status}`);
  const completedLab = await post(`/api/medical-tech/tasks/${labTask.id}/complete`, {
    role: "lab",
    body: { executionSummary: "检验执行完成。" }
  });
  assert(completedLab.status === "COMPLETED", `检验完成状态异常: ${completedLab.status}`);
  const labAi = await post(`/api/medical-tech/tasks/${labTask.id}/ai-preliminary-reports/generate`, {
    role: "lab",
    body: { extraInput: { itemName: labTask.itemName, symptom: "低热咽痛" } }
  });
  const rejectedLab = await post(`/api/medical-tech/ai-preliminary-reports/${labAi.id}/review`, {
    role: "lab",
    body: { action: "REJECT", reviewComment: "检验医生复核认为 AI 初报需要重新判读，拒绝采纳。" }
  });
  assert(rejectedLab.status === "REJECTED", `检验 AI 拒绝状态异常: ${rejectedLab.status}`);
  const finalLab = await post(`/api/medical-tech/tasks/${labTask.id}/final-result`, {
    role: "lab",
    body: { resultContent: "白细胞轻度升高。", conclusion: "结合临床考虑上呼吸道感染。" }
  });
  assert(finalLab.resultContent && finalLab.conclusion, "检验最终结果内容缺失");
  const doctorLabResults = await get("/api/medical-tech/visit-results", {
    role: "doctor",
    query: { visitCaseId: ctx.visitCase.id }
  });
  assert(doctorLabResults.some((task) => task.id === labTask.id
    && task.status === "FINAL_RESULT_CONFIRMED"
    && task.finalResult?.conclusion?.includes("上呼吸道感染")),
    "医生端未看到检验最终结果");
  log("检验 AI 拒绝后人工最终结果分支通过", `taskId=${labTask.id}`);

  const treatmentTask = await waitFor("处置任务创建", async () => {
    const list = await get("/api/treatment/tasks", { role: "treatment", query: { taskType: "TREATMENT" } });
    return list.find((task) => task.visitCaseId === ctx.visitCase.id);
  });
  await post(`/api/treatment/tasks/${treatmentTask.id}/accept`, { role: "treatment" });
  await post(`/api/treatment/tasks/${treatmentTask.id}/start`, { role: "treatment" });
  const record = await post(`/api/treatment/tasks/${treatmentTask.id}/execution-records`, {
    role: "treatment",
    body: { executionContent: "完成雾化吸入一次。", materialsUsed: "雾化面罩" }
  });
  await post(`/api/treatment/tasks/${treatmentTask.id}/complete`, {
    role: "treatment",
    body: { executionSummary: "雾化吸入完成。", materialsUsed: "雾化面罩、雾化药液" }
  });
  const corrected = await post(`/api/treatment/execution-records/${record.id}/correct`, {
    role: "treatment",
    body: {
      executionContent: "纠错后记录：完成雾化吸入一次，患者耐受良好。",
      materialsUsed: "雾化面罩、雾化药液",
      reason: "补充漏记材料并修正文案。"
    }
  });
  assert(corrected.recordStatus === "CONFIRMED", `处置纠错新记录状态异常: ${corrected.recordStatus}`);
  const review = await post(`/api/treatment/tasks/${treatmentTask.id}/manual-reviews/resolve`, {
    role: "treatment",
    body: {
      resolution: "人工复核关闭：材料差异已解释，允许归档。",
      reason: "异常分支测试人工复核。",
      financialReference: `BR-${RUN_ID}`,
      allowArchive: true
    }
  });
  assert(review.allowArchive === true, "处置人工复核未允许归档");
  const reviews = await get(`/api/treatment/tasks/${treatmentTask.id}/manual-reviews`, { role: "treatment" });
  assert(reviews.some((item) => item.id === review.id), "处置人工复核记录未查询到");
  log("处置纠错与人工复核关闭分支通过", `taskId=${treatmentTask.id}, reviewId=${review.id}`);

  return ctx;
}

async function createWithdrawablePrescription(ctx, tag) {
  const medicines = await get("/api/catalog/medicines", {
    role: "doctor",
    query: { status: "ENABLED", keyword: "氨溴索", size: 20 }
  });
  const medicine = (medicines.items || [])[0] || { id: 1001, genericName: "盐酸氨溴索口服液", price: 28.5 };
  const prescription = await post("/api/prescriptions", {
    role: "doctor",
    body: {
      visitCaseId: ctx.visitCase.id,
      registrationId: ctx.registration.id,
      patientId: ctx.patientId,
      departmentId: ctx.visitCase.departmentId,
      diagnosisSummary: "急性上呼吸道感染，咳嗽咽痛低热。",
      items: [{
        drugId: medicine.id,
        drugName: medicine.genericName,
        dosage: "10ml",
        usageMethod: "口服",
        frequency: "每日三次",
        durationDays: 5,
        quantity: 1,
        unitPrice: medicine.price || 28.5,
        remarks: `分支测试 ${tag}`
      }]
    }
  });
  const aiReview = await post(`/api/prescriptions/${prescription.id}/ai-review`, {
    role: "doctor",
    body: {
      prescriptionId: prescription.id,
      riskLevel: "LOW",
      medicationSuggestions: "用药方案与症状相符，注意观察体温变化。",
      interactionWarnings: "未发现明确相互作用。"
    }
  });
  const confirmed = await post(`/api/prescriptions/${prescription.id}/confirm`, {
    role: "doctor",
    body: { aiReviewRecordId: aiReview.id, approvalReference: `BR-${tag}` }
  });
  return { prescription: confirmed, aiReview };
}

async function testPrescriptionWithdraw() {
  const ctx = await prepareVisit(13);
  const { prescription } = await createWithdrawablePrescription(ctx, "withdraw");
  const withdrawn = await post(`/api/prescriptions/${prescription.id}/withdraw`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("prescription-withdraw") },
    body: { reason: "医生发现录入剂量需纠错，撤回未支付处方。" }
  });
  assert(withdrawn.status === "WITHDRAWN", `处方撤回状态异常: ${withdrawn.status}`);
  const bill = await get(`/api/billing/charge-bills/${withdrawn.chargeBillId}`, { role: "cashier" });
  assert(bill.status === "CANCELLED", `处方撤回后账单未取消: ${bill.status}`);
  log("未支付处方撤回纠错分支通过", `prescriptionId=${prescription.id}, billId=${bill.id}`);
}

async function testBillingRefundBranches() {
  const ctx = await prepareVisit(14);
  const { prescription: first } = await createWithdrawablePrescription(ctx, "refund-reject");
  let bill = await get(`/api/billing/charge-bills/${first.chargeBillId}`, { role: ctx.role });
  await payBill(ctx.role, bill.id, "prescription-reject");
  const rejectRefund = await post(`/api/billing/charge-bills/${bill.id}/refunds`, {
    role: "cashier",
    headers: { "Idempotency-Key": idem("refund-reject-apply") },
    body: { amount: bill.totalAmount, reason: "收费员测试退费拒绝", operatorId: "cashier_demo" }
  });
  const rejected = await post(`/api/billing/refunds/${rejectRefund.id}/reject`, {
    role: "cashier",
    headers: { "Idempotency-Key": idem("refund-reject") },
    body: { operatorId: "cashier_demo", rejectReason: "资料不完整，退费复核拒绝。" }
  });
  assert(rejected.status === "REJECTED", `退费拒绝状态异常: ${rejected.status}`);

  const { prescription: second } = await createWithdrawablePrescription(ctx, "refund-fail");
  bill = await get(`/api/billing/charge-bills/${second.chargeBillId}`, { role: ctx.role });
  await payBill(ctx.role, bill.id, "prescription-fail");
  const failedRefund = await post(`/api/billing/charge-bills/${bill.id}/refunds`, {
    role: "cashier",
    headers: { "Idempotency-Key": idem("refund-fail-apply") },
    body: { amount: bill.totalAmount, reason: "收费员测试退费失败", operatorId: "cashier_demo" }
  });
  const failed = await post(`/api/billing/refunds/${failedRefund.id}/approve`, {
    role: "cashier",
    headers: { "Idempotency-Key": idem("refund-fail-approve") },
    body: { operatorId: "cashier_demo", simulateFailure: true, note: "模拟支付通道失败。" }
  });
  assert(failed.status === "FAILED", `退费失败状态异常: ${failed.status}`);
  const closed = await post(`/api/billing/refunds/${failedRefund.id}/manual-close`, {
    role: "cashier",
    headers: { "Idempotency-Key": idem("refund-manual-close") },
    body: { operatorId: "cashier_demo", reason: "线下已处理，人工关闭失败退费。", allowArchive: true }
  });
  assert(closed.status === "MANUAL_CLOSED", `退费人工关闭状态异常: ${closed.status}`);
  log("收费退费拒绝/失败人工关闭分支通过", `rejected=${rejected.id}, manualClosed=${closed.id}`);
}

async function testPharmacyReturnBranches() {
  const ctx = await prepareVisit(15);
  const { prescription } = await createWithdrawablePrescription(ctx, "pharmacy-return");
  const bill = await get(`/api/billing/charge-bills/${prescription.chargeBillId}`, { role: ctx.role });
  await payBill(ctx.role, bill.id, "prescription-pharmacy");
  const dispenseOrder = await waitFor("药房发药单创建", async () => {
    const list = await get("/api/pharmacy/dispense-orders", { role: "pharmacy" });
    return list.find((order) => order.prescriptionId === prescription.id);
  });
  const drugId = dispenseOrder.items?.[0]?.drugId;
  const quantity = dispenseOrder.items?.[0]?.quantity || 0;
  assert(drugId && quantity > 0, "发药单缺少库存校验所需药品明细");
  const beforePrepareInventory = await get("/api/pharmacy/inventory", { role: "pharmacy" });
  const beforeItem = beforePrepareInventory.find((item) => item.drugId === drugId);
  const beforeStock = beforeItem?.stockQuantity ?? 0;
  const beforeLocked = beforeItem?.lockedQuantity ?? 0;
  await post(`/api/pharmacy/dispense-orders/${dispenseOrder.id}/prepare`, {
    role: "pharmacy",
    headers: { "Idempotency-Key": idem("pharmacy-prepare") },
    body: { remarks: "退药分支测试备药。" }
  });
  const afterPrepareInventory = await get("/api/pharmacy/inventory", { role: "pharmacy" });
  const afterPrepareItem = afterPrepareInventory.find((item) => item.drugId === drugId);
  assert(afterPrepareItem?.lockedQuantity === beforeLocked + quantity,
    `备药后库存锁定数量未增加: before=${beforeLocked}, after=${afterPrepareItem?.lockedQuantity}`);
  await post(`/api/pharmacy/dispense-orders/${dispenseOrder.id}/dispense`, {
    role: "pharmacy",
    headers: { "Idempotency-Key": idem("pharmacy-dispense") },
    body: { remarks: "退药分支测试发药。" }
  });
  const afterDispenseInventory = await get("/api/pharmacy/inventory", { role: "pharmacy" });
  const afterDispenseItem = afterDispenseInventory.find((item) => item.drugId === drugId);
  assert(afterDispenseItem?.lockedQuantity === beforeLocked,
    `发药后库存锁定数量未释放: ${afterDispenseItem?.lockedQuantity}`);
  assert(afterDispenseItem?.stockQuantity === beforeStock - quantity,
    `发药后库存未扣减: before=${beforeStock}, after=${afterDispenseItem?.stockQuantity}`);
  const returnRecord = await post(`/api/pharmacy/dispense-orders/${dispenseOrder.id}/returns`, {
    role: "pharmacy",
    headers: { "Idempotency-Key": idem("pharmacy-return") },
    body: { reason: "患者用药计划调整，申请退药退费。" }
  });
  assert(returnRecord.status === "RETURN_REQUESTED", `退药申请状态异常: ${returnRecord.status}`);
  await raw("POST", `/api/pharmacy/returns/${returnRecord.id}/complete`, {
    role: "pharmacy",
    headers: { "Idempotency-Key": idem("pharmacy-return-early-complete") },
    body: { remarks: "药房不得绕过收费退费直接完成退药。" },
    expectSuccess: false
  });
  const approved = await post(`/api/billing/refunds/${returnRecord.refundRecordId}/approve`, {
    role: "cashier",
    headers: { "Idempotency-Key": idem("refund-return-approve") },
    body: { operatorId: "cashier_demo", note: "收费复核通过退药退款。" }
  });
  assert(approved.status === "SUCCEEDED", `退药退费通过状态异常: ${approved.status}`);
  const terminalReturn = await waitFor("退药终态回写", async () => {
    const returns = await get(`/api/pharmacy/dispense-orders/${dispenseOrder.id}/returns`, { role: "pharmacy" });
    return returns.find((item) => item.id === returnRecord.id && item.status === "RETURNED");
  });
  const afterReturnInventory = await get("/api/pharmacy/inventory", { role: "pharmacy" });
  const afterReturnItem = afterReturnInventory.find((item) => item.drugId === drugId);
  assert(afterReturnItem?.stockQuantity === beforeStock,
    `退药退款成功后库存未恢复: before=${beforeStock}, after=${afterReturnItem?.stockQuantity}`);
  assert(afterReturnItem?.lockedQuantity === beforeLocked,
    `退药退款成功后锁定库存异常: before=${beforeLocked}, after=${afterReturnItem?.lockedQuantity}`);
  log("药房退药收费终态驱动分支通过", `returnId=${terminalReturn.id}, refundId=${returnRecord.refundRecordId}`);
}

async function testAiStreamCancel() {
  const doctorStaffId = Number(state.sessions.doctor?.staffId || state.sessions.doctor?.profileId || 0);
  assert(doctorStaffId, "医生登录响应缺少 staffId，无法验证 AI 流式权限");
  const session = await post("/api/ai/stream-sessions", {
    role: "doctor",
    headers: { "Idempotency-Key": idem("stream-cancel-create") },
    body: {
      scenario: "MEDICAL_RECORD_DRAFT",
      businessType: "VISIT",
      businessId: `branch-${RUN_ID}`,
      patientId: 1,
      operatorStaffId: doctorStaffId,
      input: { chiefComplaint: "咳嗽咽痛低热" },
      streamMode: "SIMULATED",
      ragEnabled: true,
      clientRequestId: idem("stream-client")
    }
  });
  const sessionNo = session.streamSessionNo;
  assert(sessionNo, "AI 流式会话缺少 sessionNo");
  await post(`/api/ai/stream-sessions/${sessionNo}/chunks`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("stream-cancel-chunk") },
    body: { content: "患者主诉咳嗽、咽痛两天，", finalChunk: false }
  });
  const cancelled = await post(`/api/ai/stream-sessions/${sessionNo}/cancel`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("stream-cancel") },
    body: { reason: "用户取消流式生成", lastReceivedSequence: 1 }
  });
  assert(cancelled.status === "CANCELLED", `AI 流式取消状态异常: ${cancelled.status}`);
  const chunks = await get(`/api/ai/stream-sessions/${sessionNo}/chunks`, { role: "doctor" });
  assert(chunks.length >= 1, "AI 流式取消前分片未保存");
  log("AI 流式取消分支通过", `sessionNo=${sessionNo}, chunks=${chunks.length}`);
}

async function main() {
  await login("doctor", "doctor_resp_demo", "DOCTOR");
  await login("exam", "exam_doctor_demo", "EXAM_DOCTOR");
  await login("lab", "lab_doctor_demo", "LAB_DOCTOR");
  await login("treatment", "treatment_demo", "TREATMENT");
  await login("pharmacy", "pharmacy_demo", "PHARMACY");
  await login("cashier", "cashier_demo", "CASHIER");
  await login("admin", "admin_demo", "ADMIN");

  await testUnpaidRegistrationCancel();
  await testQueueBranches();
  await testMedicalTechAndTreatmentBranches();
  await testPrescriptionWithdraw();
  await testBillingRefundBranches();
  await testPharmacyReturnBranches();
  await testAiStreamCancel();

  console.log("\n异常分支回归通过：");
  console.log(JSON.stringify({ runId: RUN_ID, checks: state.checks }, null, 2));
}

main().catch((error) => {
  console.error("\n异常分支回归失败：");
  console.error(error);
  process.exit(1);
});
