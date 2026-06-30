const BASE_URL = process.env.BASE_URL || "http://localhost:8080";
const RUN_ID = new Date().toISOString().replace(/[-:.TZ]/g, "").slice(0, 14);
const patientPhone = process.env.TEST_PATIENT_PHONE || `13924${RUN_ID.slice(-6)}`;
const password = process.env.TEST_PASSWORD || "password";

const state = {
  tokens: {},
  ids: {},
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
  let lastFetchError;
  for (let attempt = 1; attempt <= 8; attempt += 1) {
    try {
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
      if (![500, 502, 503, 504].includes(response.status) || attempt === 8) {
        break;
      }
    } catch (error) {
      lastFetchError = error;
      if (attempt === 8) {
        throw error;
      }
    }
    await sleep(1000 * attempt);
  }
  if (!response) {
    throw lastFetchError || new Error(`${method} ${path} failed without response`);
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
const patch = (path, options) => raw("PATCH", path, options);

function assert(condition, message) {
  if (!condition) throw new Error(message);
}

function suggestionItemNames(value) {
  const list = Array.isArray(value) ? value : [value].filter(Boolean);
  return list.map((item) => {
    if (typeof item === "string") return item;
    if (item && typeof item === "object") {
      return String(item.itemName || item.name || item.projectName || item.title || "");
    }
    return String(item || "");
  });
}

function hasCtItem(value) {
  return suggestionItemNames(value).some((name) => /(^|[^a-z])ct([^a-z]|$)|计算机断层/i.test(name));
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

function runScopedSettlementDate() {
  const offset = Number(RUN_ID.slice(-6)) % 2000;
  const date = new Date(Date.UTC(2030, 0, 1 + offset));
  return date.toISOString().slice(0, 10);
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

async function login(role, username, activeRole) {
  const captcha = await captchaChallenge();
  const data = await post("/api/auth/login", {
    body: { username, password, activeRole, captchaId: captcha.captchaId, captcha: captcha.code }
  });
  state.tokens[role] = data.accessToken;
  log("登录成功", `${username}/${activeRole}`);
  return data;
}

async function patientLogin() {
  const captcha = await captchaChallenge();
  const data = await post("/api/patient/login", {
    body: { username: patientPhone, password, captchaId: captcha.captchaId, captcha: captcha.code }
  });
  state.tokens.patient = data.accessToken;
  state.ids.patientId = data.patientId;
  log("患者登录成功", `patientId=${data.patientId}`);
  return data;
}

async function waitFor(label, fn, { tries = 20, interval = 1000 } = {}) {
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

async function main() {
  await login("doctor", "doctor_resp_demo", "DOCTOR");
  await login("exam", "exam_doctor_demo", "EXAM_DOCTOR");
  await login("lab", "lab_doctor_demo", "LAB_DOCTOR");
  await login("treatment", "treatment_demo", "TREATMENT");
  await login("pharmacy", "pharmacy_demo", "PHARMACY");
  await login("cashier", "cashier_demo", "CASHIER");
  await login("admin", "admin_demo", "ADMIN");

  const registerCaptcha = await captchaChallenge();
  const registerResponse = await post("/api/patient/register", {
    body: {
      realName: `自动化患者${RUN_ID}`,
      phone: patientPhone,
      gender: "MALE",
      password,
      birthDate: "1990-01-01",
      idDocumentType: "ID_CARD",
      idDocumentNo: idCardFor(Number(RUN_ID.slice(-4))),
      address: "自动化测试地址",
      emergencyContactName: "自动化联系人",
      emergencyContactPhone: "13924000002",
      captchaId: registerCaptcha.captchaId,
      captcha: registerCaptcha.code
    }
  });
  state.ids.patientId = registerResponse.patientId;
  log("患者注册成功", `phone=${patientPhone}, patientId=${registerResponse.patientId}`);
  await patientLogin();

  const triageStreamSession = await post("/api/triage/consult/stream", {
    role: "patient",
    headers: { "Idempotency-Key": idem("triage-stream") },
    body: {
      scenario: "TRIAGE",
      businessType: "PRE_CONSULTATION",
      businessId: `triage-stream-${RUN_ID}`,
      patientId: state.ids.patientId,
      input: {
        chiefComplaint: "咳嗽、咽痛两天，低热",
        symptomDescription: "受凉后出现咽痛、鼻塞、干咳，体温37.8℃。",
        medicalHistory: "既往体健，无药物过敏史。",
        visitPurpose: "希望先获得 AI 分诊建议再挂号。"
      },
      streamMode: "MANUAL",
      ragEnabled: true,
      clientRequestId: idem("triage-stream-client")
    }
  });
  const triageStreamSessionNo = triageStreamSession.streamSessionNo;
  if (!triageStreamSessionNo) throw new Error("Triage stream session response missing streamSessionNo");
  await post(`/api/ai/stream-sessions/${triageStreamSessionNo}/chunks`, {
    role: "patient",
    headers: { "Idempotency-Key": idem("triage-stream-chunk-1") },
    body: { content: "正在根据主诉和知识库整理分诊依据。", finalChunk: false }
  });
  await post(`/api/ai/stream-sessions/${triageStreamSessionNo}/chunks`, {
    role: "patient",
    headers: { "Idempotency-Key": idem("triage-stream-chunk-2") },
    body: { content: "建议优先选择呼吸内科或同科室可挂号医生。", finalChunk: true }
  });
  const triageStreamFinal = await get(`/api/ai/stream-sessions/${triageStreamSessionNo}/final-result`, {
    role: "patient"
  });
  if (!triageStreamFinal.finalText) throw new Error("Triage stream final result is empty");
  Object.assign(state.ids, {
    triageStreamSessionNo,
    triageStreamAiRecordId: triageStreamSession.aiRecordId
  });
  log("患者分诊流式接口完成", `sessionNo=${triageStreamSessionNo}, finalLength=${triageStreamFinal.finalText.length}`);

  const triage = await post("/api/triage/consult", {
    role: "patient",
    body: {
      chiefComplaint: "咳嗽、咽痛两天，低热",
      symptomDescription: "受凉后出现咽痛、鼻塞、干咳，体温37.8℃，无胸闷气促。",
      medicalHistory: "既往体健，无药物过敏史。",
      visitPurpose: "希望获得门诊诊疗建议并挂号。"
    }
  });
  state.ids.triageSessionId = triage.sessionId;
  state.ids.triageAiRecordId = Number(triage.aiRecordId || 0);
  log("AI 分诊完成", `sessionId=${triage.sessionId}, aiRecordId=${triage.aiRecordId || "n/a"}`);

  const schedules = await get("/api/catalog/schedules/available", {
    role: "patient",
    query: {
      doctorProfileId: 101,
      startDate: "2026-06-24",
      endDate: "2026-06-30"
    }
  });
  const schedule = schedules.find((item) => item.remainingQuota > 0 && item.status === "OPEN")
    || schedules.find((item) => item.remainingQuota > 0)
    || schedules[0];
  if (!schedule) throw new Error("No available schedule found");
  state.ids.scheduleId = schedule.scheduleId;

  const registration = await post("/api/registrations", {
    role: "patient",
    headers: { "Idempotency-Key": idem("registration") },
    body: {
      preConsultationSessionId: triage.sessionId,
      scheduleId: schedule.scheduleId
    }
  });
  Object.assign(state.ids, {
    registrationId: registration.id,
    registrationBillId: registration.chargeBillId
  });
  log("挂号创建成功", `registrationId=${registration.id}, billId=${registration.chargeBillId}`);

  await post(`/api/billing/charge-bills/${registration.chargeBillId}/pay`, {
    role: "patient",
    headers: { "Idempotency-Key": idem("pay-registration") },
    body: { paymentMethod: "MOCK_PAY", operatorSource: "PATIENT_PORTAL", traceId: idem("trace-reg-pay") }
  });
  log("挂号缴费成功", `billId=${registration.chargeBillId}`);

  const paidRegistration = await waitFor("挂号队列票生成", async () => {
    const list = await get("/api/registrations", { role: "patient" });
    return list.find((item) => item.id === registration.id && item.queueTicketId);
  });
  state.ids.queueTicketId = paidRegistration.queueTicketId;
  log("候诊队列生成", `queueTicketId=${paidRegistration.queueTicketId}`);

  await post("/api/registrations/queue/call-next", {
    role: "doctor",
    headers: { "Idempotency-Key": idem("call-next") },
    query: { doctorProfileId: schedule.doctorProfileId, appointmentDate: schedule.scheduleDate }
  });
  await post(`/api/registrations/queue/${paidRegistration.queueTicketId}/accept`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("accept-queue") }
  });
  log("医生叫号接诊成功", `queueTicketId=${paidRegistration.queueTicketId}`);

  const visitCase = await waitFor("门诊就诊单生成", async () => {
    return get("/api/outpatient/visit-cases/by-registration", {
      role: "doctor",
      query: { registrationId: registration.id }
    });
  });
  Object.assign(state.ids, {
    visitCaseId: visitCase.id,
    visitNo: visitCase.visitNo
  });
  log("就诊单生成", `visitCaseId=${visitCase.id}, visitNo=${visitCase.visitNo}`);

  await put(`/api/outpatient/visit-cases/${visitCase.id}/initial-consultation`, {
    role: "doctor",
    body: {
      chiefComplaint: "咳嗽、咽痛两天，低热",
      presentIllness: "受凉后出现咽痛、鼻塞、干咳，低热，无胸闷气促。",
      physicalExam: "体温37.8℃，咽部充血，双肺呼吸音清，未闻及明显啰音。"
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
  const aiSuggestion = await post(`/api/outpatient/visit-cases/${visitCase.id}/ai-suggestions`, {
    role: "doctor",
    body: {
      suggestionType: "DIAGNOSIS",
      contentJson: JSON.stringify({ input: "咳嗽咽痛低热", requirement: "给出辅助诊断、检查、检验、处置和用药建议" }),
      source: "SPRING_AI"
    }
  });
  const orderAiSuggestion = await post(`/api/outpatient/visit-cases/${visitCase.id}/ai-suggestions`, {
    role: "doctor",
    body: {
      suggestionType: "MEDICAL_ORDER",
      contentJson: JSON.stringify({
        input: "咳嗽咽痛低热，体格检查未见肺部湿啰音",
        requirement: "给出需要医生审核的检查、检验和门诊处置建议，避免普通感冒直接开 CT"
      }),
      source: "SPRING_AI"
    }
  });
  const orderSuggestionContent = JSON.parse(orderAiSuggestion.contentJson || "{}");
  const orderSuggestionResult = orderSuggestionContent.result || {};
  assert(orderAiSuggestion.suggestionType === "MEDICAL_ORDER", "AI medical order suggestion type mismatch");
  assert(orderSuggestionResult.doctorReviewRequired === true, "AI medical order suggestion does not require doctor review");
  assert(Array.isArray(orderSuggestionResult.labSuggestions) && orderSuggestionResult.labSuggestions.length > 0,
    "AI medical order suggestion lacks lab suggestions");
  assert(Array.isArray(orderSuggestionResult.treatmentSuggestions) && orderSuggestionResult.treatmentSuggestions.length > 0,
    "AI medical order suggestion lacks treatment suggestions");
  assert(!hasCtItem(orderSuggestionResult.examSuggestions),
    "AI order suggestion recommended CT for ordinary cold-like context");
  Object.assign(state.ids, {
    diagnosisAiSuggestionId: aiSuggestion.id,
    orderAiSuggestionId: orderAiSuggestion.id,
    orderAiRecordId: Number(orderSuggestionContent.aiRecordId || 0)
  });
  log("医生初诊/诊断/AI 建议完成", `aiSuggestionId=${aiSuggestion.id}, orderAiSuggestionId=${orderAiSuggestion.id}`);

  const medicalItems = await get("/api/catalog/medical-items", {
    role: "doctor",
    query: { status: "ENABLED", size: 100 }
  });
  const items = medicalItems.items || [];
  const examItem = items.find((item) => item.itemType === "EXAMINATION" && item.id === 2003)
    || items.find((item) => item.itemType === "EXAMINATION");
  const labItem = items.find((item) => item.itemType === "LAB_TEST" && item.id === 2101)
    || items.find((item) => item.itemType === "LAB_TEST");
  const treatmentItem = items.find((item) => item.itemType === "TREATMENT" && item.id === 2201)
    || items.find((item) => item.itemType === "TREATMENT");
  if (!examItem || !labItem || !treatmentItem) throw new Error("Missing medical item master data");

  const orders = [];
  for (const [orderType, item, instructions] of [
    ["EXAMINATION", examItem, "低热伴咽痛，先做心电图/基础检查排除明显异常。"],
    ["LAB_TEST", labItem, "采血检查炎症指标。"],
    ["TREATMENT", treatmentItem, "咽痛咳嗽对症雾化。"]
  ]) {
    const order = await post(`/api/outpatient/visit-cases/${visitCase.id}/medical-orders/confirm`, {
      role: "doctor",
      headers: { "Idempotency-Key": idem(`order-${orderType}`) },
      body: {
        orderType,
        itemId: item.id,
        itemName: item.name,
        quantity: 1,
        instructions,
        aiSuggestionDraftId: orderAiSuggestion.id,
        doctorReviewConclusion: `已人工复核 AI 建议，确认 ${item.name} 与当前初诊资料匹配。`
      }
    });
    orders.push(order);
    assert(String(order.instructions || "").includes(`AI建议草稿#${orderAiSuggestion.id}`),
      "confirmed medical order lacks AI suggestion review evidence");
  }
  log("检查/检验/处置医嘱确认", `orderIds=${orders.map((item) => item.id).join(",")}`);

  const homeAfterOrders = await get(`/api/outpatient/visit-cases/${visitCase.id}/medical-record-home`, {
    role: "doctor"
  });
  const acceptedAiSuggestion = homeAfterOrders.aiSuggestions.find((item) => item.id === orderAiSuggestion.id);
  assert(acceptedAiSuggestion?.status === "ACCEPTED", "AI medical order suggestion was not marked accepted after doctor confirmation");
  assert(homeAfterOrders.patientSummary?.preConsultationSessionId === triage.sessionId,
    "doctor medical-record home does not echo pre-consultation summary");

  let bills = await get("/api/billing/charge-bills", { role: "patient" });
  const unpaidOrderBills = bills.filter((bill) => bill.status === "UNPAID"
    && ["EXAMINATION", "LAB_TEST", "TREATMENT"].includes(bill.businessType));
  if (unpaidOrderBills.length < 3) throw new Error(`Expected 3 unpaid order bills, got ${unpaidOrderBills.length}`);
  for (const bill of unpaidOrderBills) {
    await post(`/api/billing/charge-bills/${bill.id}/pay`, {
      role: "patient",
      headers: { "Idempotency-Key": idem(`pay-${bill.businessType}`) },
      body: { paymentMethod: "MOCK_PAY", operatorSource: "PATIENT_PORTAL", traceId: idem(`trace-${bill.businessType}`) }
    });
  }
  log("检查/检验/处置缴费完成", `billIds=${unpaidOrderBills.map((bill) => bill.id).join(",")}`);

  const examTask = await waitFor("检查任务创建", async () => {
    const list = await get("/api/medical-tech/tasks", { role: "exam", query: { taskType: "EXAMINATION" } });
    return list.find((task) => task.visitCaseId === visitCase.id);
  });
  const labTask = await waitFor("检验任务创建", async () => {
    const list = await get("/api/medical-tech/tasks", { role: "lab", query: { taskType: "LAB_TEST" } });
    return list.find((task) => task.visitCaseId === visitCase.id);
  });
  const treatmentTask = await waitFor("处置任务创建", async () => {
    const list = await get("/api/treatment/tasks", { role: "treatment", query: { taskType: "TREATMENT" } });
    return list.find((task) => task.visitCaseId === visitCase.id);
  });
  Object.assign(state.ids, {
    examTaskId: examTask.id,
    labTaskId: labTask.id,
    treatmentTaskId: treatmentTask.id
  });

  await post(`/api/medical-tech/tasks/${examTask.id}/accept`, { role: "exam" });
  await post(`/api/medical-tech/tasks/${examTask.id}/start`, { role: "exam" });
  await post(`/api/medical-tech/tasks/${examTask.id}/complete`, {
    role: "exam",
    body: { executionSummary: "已完成十二导联心电图检查，图像质量可用于判读。" }
  });
  const examAi = await post(`/api/medical-tech/tasks/${examTask.id}/ai-preliminary-reports/generate`, {
    role: "exam",
    body: { extraInput: { symptom: "咳嗽咽痛低热", itemName: examTask.itemName } }
  });
  const imageAi = await post(`/api/medical-tech/tasks/${examTask.id}/image-analysis`, {
    role: "exam",
    body: { extraInput: { imageId: "demo-image-001", itemName: examTask.itemName } }
  });
  await post(`/api/medical-tech/ai-preliminary-reports/${examAi.id}/review`, {
    role: "exam",
    body: { action: "ADOPT", reviewComment: "AI 初步报告已复核采纳。" }
  });
  await post(`/api/medical-tech/image-analysis/${imageAi.id}/review`, {
    role: "exam",
    body: { action: "ADOPT", reviewComment: "影像分析演示结果已复核。" }
  });
  await post(`/api/medical-tech/tasks/${examTask.id}/final-result`, {
    role: "exam",
    body: { resultContent: "心电图未见明显急性异常。", conclusion: "未见明显异常" }
  });
  log("检查任务闭环完成", `taskId=${examTask.id}, aiReport=${examAi.id}, imageAnalysis=${imageAi.id}`);

  await post(`/api/medical-tech/tasks/${labTask.id}/sample-collect`, { role: "lab" });
  await post(`/api/medical-tech/tasks/${labTask.id}/accept`, { role: "lab" });
  await post(`/api/medical-tech/tasks/${labTask.id}/start`, { role: "lab" });
  await post(`/api/medical-tech/tasks/${labTask.id}/complete`, {
    role: "lab",
    body: { executionSummary: "已完成血常规检测。" }
  });
  const labAi = await post(`/api/medical-tech/tasks/${labTask.id}/ai-preliminary-reports/generate`, {
    role: "lab",
    body: { extraInput: { symptom: "低热咽痛", itemName: labTask.itemName } }
  });
  await post(`/api/medical-tech/ai-preliminary-reports/${labAi.id}/review`, {
    role: "lab",
    body: { action: "ADOPT", reviewComment: "AI 初步检验报告已复核采纳。" }
  });
  await post(`/api/medical-tech/tasks/${labTask.id}/final-result`, {
    role: "lab",
    body: { resultContent: "白细胞计数轻度升高，C反应蛋白未见明显升高。", conclusion: "考虑上呼吸道感染，结合临床。" }
  });
  log("检验任务闭环完成", `taskId=${labTask.id}, aiReport=${labAi.id}`);

  await post(`/api/treatment/tasks/${treatmentTask.id}/accept`, { role: "treatment" });
  await post(`/api/treatment/tasks/${treatmentTask.id}/start`, { role: "treatment" });
  await post(`/api/treatment/tasks/${treatmentTask.id}/execution-records`, {
    role: "treatment",
    body: { executionContent: "完成雾化吸入一次，患者耐受良好。", materialsUsed: "雾化面罩、雾化药液" }
  });
  await post(`/api/treatment/tasks/${treatmentTask.id}/complete`, {
    role: "treatment",
    body: { executionSummary: "雾化吸入处置完成，症状较前缓解。", materialsUsed: "雾化面罩、雾化药液" }
  });
  log("处置任务闭环完成", `taskId=${treatmentTask.id}`);

  await post(`/api/outpatient/visit-cases/${visitCase.id}/diagnoses`, {
    role: "doctor",
    body: {
      diagnosisCode: "J06.901",
      diagnosisName: "急性上呼吸道感染（确诊）",
      primaryDiagnosis: false
    }
  });
  const medicines = await get("/api/catalog/medicines", {
    role: "doctor",
    query: { status: "ENABLED", keyword: "氨溴索", size: 20 }
  });
  const medicine = (medicines.items || [])[0] || { id: 1001, genericName: "盐酸氨溴索口服液", price: 28.5 };
  const prescription = await post("/api/prescriptions", {
    role: "doctor",
    body: {
      visitCaseId: visitCase.id,
      registrationId: registration.id,
      patientId: state.ids.patientId,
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
      medicationSuggestions: "用药方案与症状相符，注意观察体温变化。",
      interactionWarnings: "未发现明确相互作用。"
    }
  });
  const confirmedPrescription = await post(`/api/prescriptions/${prescription.id}/confirm`, {
    role: "doctor",
    body: {
      aiReviewRecordId: aiReview.id,
      approvalReference: "AUTO-E2E"
    }
  });
  log("处方 AI 审核并确认", `prescriptionId=${prescription.id}, aiReviewId=${aiReview.id}, billId=${confirmedPrescription.chargeBillId}`);

  bills = await get("/api/billing/charge-bills", { role: "patient" });
  const prescriptionBill = bills.find((bill) => bill.businessType === "PRESCRIPTION"
    && bill.businessId === prescription.id && bill.status === "UNPAID");
  if (!prescriptionBill) throw new Error("Prescription bill not found");
  await post(`/api/billing/charge-bills/${prescriptionBill.id}/pay`, {
    role: "patient",
    headers: { "Idempotency-Key": idem("pay-prescription") },
    body: { paymentMethod: "MOCK_PAY", operatorSource: "PATIENT_PORTAL", traceId: idem("trace-prescription") }
  });
  log("处方缴费完成", `billId=${prescriptionBill.id}`);

  const dispenseOrder = await waitFor("药房发药单创建", async () => {
    const list = await get("/api/pharmacy/dispense-orders", { role: "pharmacy" });
    return list.find((order) => order.prescriptionId === prescription.id);
  });
  await post(`/api/pharmacy/dispense-orders/${dispenseOrder.id}/prepare`, {
    role: "pharmacy",
    headers: { "Idempotency-Key": idem("pharmacy-prepare") },
    body: { remarks: "自动化测试备药完成。" }
  });
  await post(`/api/pharmacy/dispense-orders/${dispenseOrder.id}/dispense`, {
    role: "pharmacy",
    headers: { "Idempotency-Key": idem("pharmacy-dispense") },
    body: { remarks: "自动化测试发药完成。" }
  });
  log("药房备药发药完成", `dispenseOrderId=${dispenseOrder.id}`);

  const medTechResults = await get("/api/medical-tech/visit-results", {
    role: "doctor",
    query: { visitCaseId: visitCase.id }
  });
  if (medTechResults.length < 2) throw new Error("Visit medical tech results are incomplete");
  const returnedExam = medTechResults.find((item) => item.id === examTask.id && item.finalResult?.conclusion);
  const returnedLab = medTechResults.find((item) => item.id === labTask.id && item.finalResult?.conclusion);
  assert(returnedExam, "doctor cannot read returned examination final result");
  assert(returnedLab, "doctor cannot read returned lab final result");
  log("门诊医生查看结果", `resultTasks=${medTechResults.length}`);

  const draft = await post("/api/medical-record/generate", {
    role: "doctor",
    body: {
      visitCaseId: visitCase.id,
      patientId: state.ids.patientId,
      patientName: `自动化患者${RUN_ID}`,
      doctorStaffId: visitCase.doctorStaffId,
      departmentId: visitCase.departmentId,
      aiRecordId: String(aiSuggestion.id),
      sourceSnapshot: "自动化测试汇总：预问诊、初诊、诊断、检查检验、处置、处方和发药均已完成。",
      ragHit: true,
      aiDegraded: false,
      content: {
        chiefComplaint: "咳嗽、咽痛两天，低热",
        presentIllness: "受凉后咽痛、鼻塞、干咳，低热。",
        pastHistory: "既往体健。",
        physicalExam: "咽部充血，双肺呼吸音清。",
        auxiliaryExamSummary: "心电图未见明显急性异常；血常规轻度异常。",
        treatmentSummary: "完成雾化吸入一次，处方已发药。",
        diagnosis: "急性上呼吸道感染",
        treatmentAdvice: "休息、多饮水，按处方用药，症状加重随诊。"
      }
    }
  });
  const record = await post("/api/medical-record/save", {
    role: "doctor",
    headers: { "Idempotency-Key": idem("save-record") },
    body: {
      draftId: draft.id,
      visitCaseId: visitCase.id,
      patientId: state.ids.patientId,
      patientName: `自动化患者${RUN_ID}`,
      doctorStaffId: visitCase.doctorStaffId,
      departmentId: visitCase.departmentId,
      content: {
        chiefComplaint: draft.chiefComplaint || "咳嗽、咽痛两天，低热",
        presentIllness: draft.presentIllness || "受凉后咽痛、鼻塞、干咳，低热。",
        pastHistory: draft.pastHistory || "既往体健。",
        physicalExam: draft.physicalExam || "咽部充血，双肺呼吸音清。",
        auxiliaryExamSummary: draft.auxiliaryExamSummary || "心电图及血常规结果已回流。",
        treatmentSummary: draft.treatmentSummary || "雾化处置完成，处方已发药。",
        diagnosis: draft.diagnosis || "急性上呼吸道感染",
        treatmentAdvice: draft.treatmentAdvice || "按处方用药，必要时复诊。"
      }
    }
  });
  const archiveCheck = await post("/api/case-archives/check", {
    role: "doctor",
    query: { visitCaseId: visitCase.id },
    body: {
      paymentCompleted: true,
      refundInProgress: false,
      medicalTechResultCompleted: true,
      treatmentCompleted: true,
      dispenseCompleted: true,
      notificationFailed: false,
      aiDegraded: false,
      ragMissed: false
    }
  });
  const archive = await post("/api/case-archives/archive", {
    role: "doctor",
    headers: { "Idempotency-Key": idem("archive") },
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
  });
  log("AI 病历生成保存并归档", `draftId=${draft.id}, recordId=${record.id}, archiveId=${archive.id}, archiveStatus=${archive.status}`);
  if (archiveCheck.blocking?.length) {
    log("归档检查提示", `blocking=${archiveCheck.blocking.length}`);
  }

  const promptTemplates = await get("/api/ai/prompt-templates", { role: "admin" });
  const aiRecords = await get("/api/ai/records", { role: "admin", query: { size: 20 } });
  const knowledgeDocs = await get("/api/ai/knowledge/documents", { role: "admin" });
  const rag = await post("/api/ai/knowledge/rag/query", {
    role: "doctor",
    body: { scenario: "TRIAGE", keyword: "咳嗽 咽痛 低热", topK: 3 }
  });
  log("Prompt/AI记录/RAG 查询完成", `templates=${promptTemplates.length}, aiRecords=${aiRecords.length}, knowledgeDocs=${knowledgeDocs.length}, ragHits=${rag.hits?.length || 0}`);

  const streamSession = await post("/api/ai/stream-sessions", {
    role: "doctor",
    headers: { "Idempotency-Key": idem("stream") },
    body: {
      scenario: "MEDICAL_RECORD_DRAFT",
      businessType: "VISIT",
      businessId: String(visitCase.id),
      patientId: state.ids.patientId,
      operatorStaffId: visitCase.doctorStaffId,
      input: { chiefComplaint: "咳嗽咽痛低热" },
      streamMode: "SIMULATED",
      ragEnabled: true,
      clientRequestId: idem("stream-client")
    }
  });
  const streamSessionNo = streamSession.streamSessionNo;
  if (!streamSessionNo) throw new Error("AI stream session response missing streamSessionNo");
  await post(`/api/ai/stream-sessions/${streamSessionNo}/chunks`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("stream-chunk-1") },
    body: { content: "患者主诉咳嗽、咽痛两天，", finalChunk: false }
  });
  await post(`/api/ai/stream-sessions/${streamSessionNo}/chunks`, {
    role: "doctor",
    headers: { "Idempotency-Key": idem("stream-chunk-2") },
    body: { content: "考虑急性上呼吸道感染。", finalChunk: true }
  });
  const streamFinal = await get(`/api/ai/stream-sessions/${streamSessionNo}/final-result`, { role: "doctor" });
  if (!streamFinal.finalText) throw new Error("AI stream final result is empty");
  log("AI 流式会话验证完成", `sessionNo=${streamSessionNo}, finalLength=${streamFinal.finalText.length}`);

  const notifications = await get("/api/notifications", { role: "doctor", query: { size: 20 } });
  log("通知查询完成", `doctorNotifications=${notifications.length}`);

  bills = await get("/api/billing/charge-bills", { role: "cashier" });
  const paidBills = bills.filter((bill) => bill.status === "PAID");
  const invoice = await post(`/api/billing/charge-bills/${paidBills[0].id}/invoices`, {
    role: "cashier",
    headers: { "Idempotency-Key": idem("invoice") },
    body: { operatorId: "cashier_demo" }
  });
  await post(`/api/billing/invoices/${invoice.id}/reprint`, {
    role: "cashier",
    headers: { "Idempotency-Key": idem("invoice-reprint") }
  });
  const settlement = await post("/api/billing/settlements", {
    role: "cashier",
    headers: { "Idempotency-Key": idem("settlement") },
    body: { settlementDate: runScopedSettlementDate() }
  });
  if (settlement.status !== "CONFIRMED" && settlement.status !== "LOCKED") {
    await post(`/api/billing/settlements/${settlement.id}/confirm`, {
      role: "cashier",
      headers: { "Idempotency-Key": idem("settlement-confirm") },
      body: { operatorId: "cashier_demo" }
    });
  }
  log("发票和收费日结完成", `invoiceId=${invoice.id}, settlementId=${settlement.id}`);

  const scheduleSuggestion = await post("/api/catalog/schedule-suggestions", {
    role: "admin",
    headers: { "Idempotency-Key": idem("schedule-draft") },
    body: {
      departmentId: visitCase.departmentId,
      startDate: "2026-06-25",
      endDate: "2026-06-26",
      doctorProfileIds: [visitCase.doctorProfileId],
      constraints: { targetDailyQuota: 30, preferMorning: true },
      stream: false
    }
  });
  await post(`/api/catalog/schedule-suggestions/${scheduleSuggestion.id}/conflicts/check`, {
    role: "admin",
    headers: { "Idempotency-Key": idem("schedule-conflict") }
  });
  log("AI 排班建议完成", `draftId=${scheduleSuggestion.id}`);

  const finalSummary = {
    patientPhone,
    patientId: state.ids.patientId,
    triageSessionId: state.ids.triageSessionId,
    triageAiRecordId: state.ids.triageAiRecordId,
    triageStreamSessionNo: state.ids.triageStreamSessionNo,
    triageStreamAiRecordId: state.ids.triageStreamAiRecordId,
    diagnosisAiSuggestionId: state.ids.diagnosisAiSuggestionId,
    orderAiSuggestionId: state.ids.orderAiSuggestionId,
    orderAiRecordId: state.ids.orderAiRecordId,
    registrationId: registration.id,
    visitCaseId: visitCase.id,
    examTaskId: examTask.id,
    labTaskId: labTask.id,
    treatmentTaskId: treatmentTask.id,
    prescriptionId: prescription.id,
    dispenseOrderId: dispenseOrder.id,
    medicalRecordId: record.id,
    archiveId: archive.id,
    paidBillCount: paidBills.length,
    aiRecords: aiRecords.length
  };
  console.log(`E2E_SUMMARY ${JSON.stringify(finalSummary)}`);
}

main().catch((error) => {
  console.error(`E2E_FAILED ${error.stack || error.message}`);
  process.exit(1);
});
