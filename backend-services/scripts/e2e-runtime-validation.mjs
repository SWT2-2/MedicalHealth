import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { spawnSync } from "node:child_process";

const BASE_URL = process.env.BASE_URL || "http://localhost:8080";
const OUTPUT_DIR = resolve(process.env.RUNTIME_VALIDATION_OUTPUT_DIR || "output/runtime-validation");
const MYSQL_USER = process.env.MYSQL_USERNAME || "root";
const MYSQL_PASSWORD = process.env.MYSQL_PASSWORD || process.env.MYSQL_ROOT_PASSWORD || "root";
const TEST_PASSWORD = process.env.TEST_PASSWORD || "password";
const args = process.argv.slice(2);

const cleanupReportIndex = args.indexOf("--cleanup-report");
const cleanupReportPath = cleanupReportIndex >= 0 ? args[cleanupReportIndex + 1] : "";
const cleanupAfterValidation = args.includes("--cleanup");

function nowRunId() {
  return new Date().toISOString().replace(/[-:.TZ]/g, "").slice(0, 14);
}

function log(message) {
  console.log(`[runtime] ${message}`);
}

function assert(condition, message) {
  if (!condition) throw new Error(message);
}

function suggestionItemNames(value) {
  let parsed = value;
  if (typeof value === "string") {
    try {
      parsed = JSON.parse(value);
    } catch {
      parsed = value;
    }
  }
  const list = Array.isArray(parsed) ? parsed : [parsed].filter(Boolean);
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

function truthyDb(value) {
  return value === true || value === 1 || value === "1" || value === "true";
}

function sqlString(value) {
  if (value === undefined || value === null || value === "") return "NULL";
  return `'${String(value).replace(/\\/g, "\\\\").replace(/'/g, "''")}'`;
}

function mysql(sql, { json = false } = {}) {
  const result = spawnSync("docker", [
    "compose",
    "exec",
    "-T",
    "mysql",
    "mysql",
    `-u${MYSQL_USER}`,
    `-p${MYSQL_PASSWORD}`,
    "--default-character-set=utf8mb4",
    "--batch",
    "--raw",
    "--skip-column-names",
    "-e",
    sql
  ], { encoding: "utf8" });
  if (result.status !== 0) {
    throw new Error(`mysql failed: ${result.stderr || result.stdout}`);
  }
  const lines = result.stdout.split("\n").map((line) => line.trim()).filter(Boolean);
  if (!json) return lines;
  return lines.map((line) => JSON.parse(line));
}

function queryOne(sql) {
  return mysql(sql, { json: true })[0] || {};
}

function runNodeScript(script, env = {}) {
  log(`running ${script}`);
  const result = spawnSync(process.execPath, [script], {
    encoding: "utf8",
    env: { ...process.env, ...env }
  });
  const output = [result.stdout, result.stderr].filter(Boolean).join("\n");
  process.stdout.write(result.stdout || "");
  process.stderr.write(result.stderr || "");
  if (result.status !== 0) {
    throw new Error(`${script} failed with status ${result.status}`);
  }
  return output;
}

async function fetchJson(method, path, { token, body } = {}) {
  const response = await fetch(new URL(path, BASE_URL), {
    method,
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {})
    },
    body: body === undefined ? undefined : JSON.stringify(body)
  });
  const text = await response.text();
  let payload;
  try {
    payload = text ? JSON.parse(text) : null;
  } catch {
    payload = { raw: text };
  }
  if (!response.ok || !payload || payload.code !== "SUCCESS") {
    throw new Error(`${method} ${path} failed (${response.status}): ${payload?.message || payload?.raw || response.statusText}`);
  }
  return payload.data;
}

async function captchaChallenge() {
  const data = await fetchJson("GET", "/api/auth/captcha");
  const encoded = (data.imageDataUri || "").split(",")[1] || "";
  const svg = Buffer.from(encoded, "base64").toString("utf8");
  const captcha = svg.match(/>([A-Z0-9]{4,6})<\/text>/i)?.[1];
  assert(data.captchaId && captcha, "captcha parsing failed");
  return { captchaId: data.captchaId, captcha };
}

async function patientLogin(phone) {
  const challenge = await captchaChallenge();
  return fetchJson("POST", "/api/patient/login", {
    body: { username: phone, password: TEST_PASSWORD, captchaId: challenge.captchaId, captcha: challenge.captcha }
  });
}

async function staffLogin(username, activeRole) {
  const challenge = await captchaChallenge();
  return fetchJson("POST", "/api/auth/login", {
    body: { username, password: TEST_PASSWORD, activeRole, captchaId: challenge.captchaId, captcha: challenge.captcha }
  });
}

function parseSummary(output, marker) {
  const line = output.split("\n").find((item) => item.startsWith(marker));
  assert(line, `${marker} not found in script output`);
  return JSON.parse(line.slice(marker.length).trim());
}

function parseLogId(output, pattern) {
  const match = output.match(pattern);
  return match ? Number(match[1]) : undefined;
}

function parseRoleBoundaryPatient(output) {
  const match = output.match(/患者登录成功: [^/]+\/(13\d{9})/);
  if (!match) return undefined;
  const phone = match[1];
  const row = queryOne(`
    SELECT JSON_OBJECT('id', id, 'phone', phone, 'realName', real_name)
    FROM his_patient.patient_profile
    WHERE phone = ${sqlString(phone)}
    ORDER BY id DESC
    LIMIT 1
  `);
  return row.id ? row : { phone };
}

function dbAssertions(summary) {
  const patientId = Number(summary.patientId);
  const triageSessionId = Number(summary.triageSessionId);
  const registrationId = Number(summary.registrationId);
  const visitCaseId = Number(summary.visitCaseId);
  const prescriptionId = Number(summary.prescriptionId);
  const dispenseOrderId = Number(summary.dispenseOrderId);
  const medicalRecordId = Number(summary.medicalRecordId);
  const archiveId = Number(summary.archiveId);
  const orderAiSuggestionId = Number(summary.orderAiSuggestionId || 0);

  const rows = {
    patient: queryOne(`SELECT JSON_OBJECT('id', id, 'phone', phone, 'realName', real_name, 'status', status) FROM his_patient.patient_profile WHERE id = ${patientId}`),
    authAccount: queryOne(`SELECT JSON_OBJECT('id', id, 'accountId', account_id, 'username', username, 'patientId', patient_id, 'status', account_status) FROM his_auth.user_account WHERE patient_id = ${patientId}`),
    preConsultation: queryOne(`
      SELECT JSON_OBJECT(
        'id', id,
        'patientId', patient_id,
        'status', status,
        'chiefComplaint', chief_complaint,
        'recommendedDepartmentName', recommended_department_name,
        'recommendedDoctorProfileId', recommended_doctor_profile_id,
        'registrationId', registration_id,
        'visitCaseId', visit_case_id,
        'promptVersion', prompt_version,
        'aiCallStatus', ai_call_status,
        'aiRecordId', ai_record_id,
        'ragHitSummary', rag_hit_summary
      )
      FROM his_patient.pre_consultation_session
      WHERE id = ${triageSessionId}
    `),
    preConsultationMessages: mysql(`
      SELECT JSON_OBJECT('role', role, 'turnNo', turn_no, 'hasContent', content IS NOT NULL AND content <> '', 'promptVersion', prompt_version, 'aiRecordId', ai_record_id)
      FROM his_patient.pre_consultation_message
      WHERE session_id = ${triageSessionId}
      ORDER BY turn_no
    `, { json: true }),
    triageResult: queryOne(`
      SELECT JSON_OBJECT(
        'sessionId', session_id,
        'patientId', patient_id,
        'departmentName', department_name,
        'doctorSnapshotsJson', doctor_snapshots_json,
        'urgency', urgency,
        'aiRecordId', ai_record_id,
        'aiCallStatus', ai_call_status,
        'promptVersion', prompt_version,
        'ragHitSummary', rag_hit_summary
      )
      FROM his_patient.triage_result
      WHERE session_id = ${triageSessionId}
      ORDER BY id DESC
      LIMIT 1
    `),
    registration: queryOne(`SELECT JSON_OBJECT('id', id, 'status', status, 'paymentStatus', payment_status, 'queueTicketId', queue_ticket_id, 'chargeBillId', charge_bill_id) FROM his_registration.registration WHERE id = ${registrationId}`),
    queueTicket: queryOne(`SELECT JSON_OBJECT('id', id, 'registrationId', registration_id, 'status', status) FROM his_registration.queue_ticket WHERE registration_id = ${registrationId} ORDER BY id DESC LIMIT 1`),
    visitCase: queryOne(`SELECT JSON_OBJECT('id', id, 'registrationId', registration_id, 'patientId', patient_id, 'status', status, 'visitNo', visit_no) FROM his_outpatient.visit_case WHERE id = ${visitCaseId}`),
    initial: queryOne(`SELECT JSON_OBJECT('visitCaseId', visit_case_id, 'chiefComplaint', chief_complaint, 'hasPresentIllness', present_illness IS NOT NULL AND present_illness <> '', 'hasPhysicalExam', physical_exam IS NOT NULL AND physical_exam <> '') FROM his_outpatient.initial_consultation_record WHERE visit_case_id = ${visitCaseId}`),
    diagnoses: mysql(`SELECT JSON_OBJECT('diagnosisName', diagnosis_name, 'primaryDiagnosis', primary_diagnosis) FROM his_outpatient.diagnosis_record WHERE visit_case_id = ${visitCaseId} ORDER BY id`, { json: true }),
    aiSuggestions: mysql(`
      SELECT JSON_OBJECT(
        'id', id,
        'suggestionType', suggestion_type,
        'status', status,
        'source', source,
        'aiRecordId', JSON_UNQUOTE(JSON_EXTRACT(content_json, '$.aiRecordId')),
        'promptVersion', JSON_UNQUOTE(JSON_EXTRACT(content_json, '$.promptVersion')),
        'doctorReviewRequired', JSON_EXTRACT(content_json, '$.result.doctorReviewRequired') = true,
        'hasLabSuggestions', JSON_LENGTH(JSON_EXTRACT(content_json, '$.result.labSuggestions')) > 0,
        'hasTreatmentSuggestions', JSON_LENGTH(JSON_EXTRACT(content_json, '$.result.treatmentSuggestions')) > 0,
        'examSuggestionsText', JSON_EXTRACT(content_json, '$.result.examSuggestions')
      )
      FROM his_outpatient.ai_suggestion_draft
      WHERE visit_case_id = ${visitCaseId}
      ORDER BY id
    `, { json: true }),
    medicalOrders: mysql(`
      SELECT JSON_OBJECT(
        'id', id,
        'orderType', order_type,
        'itemName', item_name,
        'chargeBillId', charge_bill_id,
        'hasAiReviewEvidence', instructions LIKE ${sqlString(`%AI建议草稿#${orderAiSuggestionId}%`)}
      )
      FROM his_outpatient.medical_order
      WHERE visit_case_id = ${visitCaseId}
      ORDER BY id
    `, { json: true }),
    bills: mysql(`SELECT JSON_OBJECT('businessType', business_type, 'status', status, 'count', COUNT(*)) FROM his_billing.charge_bill WHERE patient_id = ${patientId} GROUP BY business_type, status ORDER BY business_type, status`, { json: true }),
    medicalTech: mysql(`SELECT JSON_OBJECT('taskType', task_type, 'status', status, 'count', COUNT(*)) FROM his_medical_tech.medical_tech_task WHERE visit_case_id = ${visitCaseId} GROUP BY task_type, status ORDER BY task_type`, { json: true }),
    medicalTechDetails: mysql(`
      SELECT JSON_OBJECT(
        'id', t.id,
        'taskType', t.task_type,
        'status', t.status,
        'itemName', t.item_name,
        'executionSummary', t.execution_summary,
        'finalConclusion', fr.conclusion,
        'finalContent', fr.result_content,
        'aiReportStatus', ar.status,
        'imageReviewStatus', img.review_status
      )
      FROM his_medical_tech.medical_tech_task t
      LEFT JOIN his_medical_tech.final_result fr ON fr.task_id = t.id
      LEFT JOIN his_medical_tech.ai_preliminary_report ar ON ar.task_id = t.id
      LEFT JOIN his_medical_tech.image_ai_analysis_record img ON img.task_id = t.id
      WHERE t.visit_case_id = ${visitCaseId}
      ORDER BY t.id
    `, { json: true }),
    treatment: queryOne(`SELECT JSON_OBJECT('count', COUNT(*), 'completed', SUM(status = 'COMPLETED')) FROM his_treatment.treatment_execution_task WHERE visit_case_id = ${visitCaseId}`),
    treatmentDetails: mysql(`
      SELECT JSON_OBJECT(
        'taskId', t.id,
        'status', t.status,
        'itemName', t.item_name,
        'executionSummary', t.execution_summary,
        'recordCount', COUNT(r.id),
        'hasConfirmedRecord', SUM(r.record_status = 'CONFIRMED') > 0
      )
      FROM his_treatment.treatment_execution_task t
      LEFT JOIN his_treatment.treatment_execution_record r ON r.task_id = t.id
      WHERE t.visit_case_id = ${visitCaseId}
      GROUP BY t.id
      ORDER BY t.id
    `, { json: true }),
    prescription: queryOne(`SELECT JSON_OBJECT('id', id, 'status', status, 'chargeBillId', charge_bill_id, 'aiReviewId', confirmed_ai_review_id) FROM his_prescription.prescription WHERE id = ${prescriptionId}`),
    dispense: queryOne(`SELECT JSON_OBJECT('id', id, 'status', status, 'returnStatus', return_status, 'chargeBillId', charge_bill_id) FROM his_pharmacy.dispense_order WHERE id = ${dispenseOrderId}`),
    medicalRecord: queryOne(`SELECT JSON_OBJECT('id', id, 'status', status, 'patientId', patient_id, 'visitCaseId', visit_case_id, 'diagnosis', diagnosis) FROM his_medical_record.medical_record WHERE id = ${medicalRecordId}`),
    archive: queryOne(`SELECT JSON_OBJECT('id', id, 'status', status, 'visitCaseId', visit_case_id, 'medicalRecordId', medical_record_id) FROM his_medical_record.case_archive WHERE id = ${archiveId}`),
    readiness: queryOne(`SELECT JSON_OBJECT('paymentCompleted', payment_completed, 'refundInProgress', refund_in_progress, 'medicalTechResultCompleted', medical_tech_result_completed, 'treatmentCompleted', treatment_completed, 'dispenseCompleted', dispense_completed) FROM his_medical_record.case_archive_readiness WHERE visit_case_id = ${visitCaseId}`),
    ai: mysql(`SELECT JSON_OBJECT('scenario', scenario, 'status', status, 'count', COUNT(*)) FROM his_ai.ai_interaction_record WHERE patient_id = ${patientId} GROUP BY scenario, status ORDER BY scenario, status`, { json: true }),
    triageAi: queryOne(`
      SELECT JSON_OBJECT(
        'id', id,
        'scenario', scenario,
        'businessType', business_type,
        'businessId', business_id,
        'patientId', patient_id,
        'promptVersion', prompt_version,
        'status', status,
        'ragHit', rag_hit,
        'ragSummary', rag_summary,
        'hasRagMetadata', JSON_EXTRACT(metadata_json, '$.ragHits') IS NOT NULL,
        'hasInput', JSON_EXTRACT(input_snapshot, '$.chiefComplaint') IS NOT NULL
      )
      FROM his_ai.ai_interaction_record
      WHERE id = ${Number(summary.triageAiRecordId || 0)}
    `),
    triageStream: queryOne(`
      SELECT JSON_OBJECT(
        'sessionNo', s.session_no,
        'status', s.status,
        'scenario', s.scenario,
        'patientId', s.patient_id,
        'aiRecordId', s.ai_record_id,
        'finalResultLength', CHAR_LENGTH(COALESCE(s.final_result, '')),
        'fragmentCount', COUNT(f.id),
        'finalChunkCount', SUM(f.final_chunk = TRUE),
        'recordScenario', r.scenario,
        'recordStatus', r.status,
        'recordRagSummary', r.rag_summary
      )
      FROM his_ai.ai_stream_session s
      LEFT JOIN his_ai.ai_stream_fragment f ON f.stream_session_id = s.id
      LEFT JOIN his_ai.ai_interaction_record r ON r.id = s.ai_record_id
      WHERE s.session_no = ${sqlString(summary.triageStreamSessionNo)}
      GROUP BY s.id, r.id
    `)
  };

  assert(rows.patient.id === patientId, "patient profile was not persisted");
  assert(rows.authAccount.patientId === patientId && rows.authAccount.status === "ACTIVE", "patient auth account is not active");
  assert(rows.preConsultation.id === triageSessionId && rows.preConsultation.patientId === patientId,
    "pre-consultation session was not persisted for the patient");
  assert(rows.preConsultation.status === "BOUND_VISIT" || rows.preConsultation.status === "BOUND_REGISTRATION"
    || rows.preConsultation.status === "TRIAGE_COMPLETED" || rows.preConsultation.status === "DEGRADED_COMPLETED",
    `pre-consultation session status is not valid: ${rows.preConsultation.status}`);
  assert(rows.preConsultation.registrationId === registrationId, "pre-consultation session was not bound to registration");
  assert(rows.preConsultation.promptVersion && rows.preConsultation.aiCallStatus && rows.preConsultation.ragHitSummary,
    "pre-consultation session lacks prompt/status/RAG evidence");
  assert(rows.preConsultationMessages.some((item) => item.role === "PATIENT" && truthyDb(item.hasContent)),
    "pre-consultation patient input message was not persisted");
  assert(rows.preConsultationMessages.some((item) => item.role === "AI" && truthyDb(item.hasContent) && item.aiRecordId),
    "pre-consultation AI summary message was not persisted");
  assert(rows.triageResult.sessionId === triageSessionId && rows.triageResult.patientId === patientId,
    "triage result was not persisted");
  assert(rows.triageResult.departmentName && rows.triageResult.doctorSnapshotsJson,
    "triage result lacks recommended department or doctor snapshots");
  assert(rows.triageResult.promptVersion && rows.triageResult.aiCallStatus && rows.triageResult.ragHitSummary,
    "triage result lacks prompt/status/RAG evidence");
  assert(rows.triageAi.scenario === "TRIAGE" && rows.triageAi.patientId === patientId,
    "TRIAGE AI interaction record was not persisted for the patient");
  assert(rows.triageAi.promptVersion && truthyDb(rows.triageAi.hasRagMetadata) && truthyDb(rows.triageAi.hasInput),
    "TRIAGE AI interaction record lacks prompt/input/RAG metadata");
  assert(rows.triageStream.sessionNo === summary.triageStreamSessionNo
    && rows.triageStream.status === "COMPLETED"
    && rows.triageStream.scenario === "TRIAGE"
    && rows.triageStream.patientId === patientId,
    "triage stream session did not persist as completed TRIAGE session");
  assert(Number(rows.triageStream.fragmentCount || 0) >= 2
    && Number(rows.triageStream.finalChunkCount || 0) >= 1
    && Number(rows.triageStream.finalResultLength || 0) > 0,
    "triage stream fragments/final result were not persisted");
  assert(rows.registration.paymentStatus === "PAID" && rows.registration.queueTicketId, "registration payment or queue ticket is missing");
  assert(rows.registration.status === "COMPLETED", `registration did not reach COMPLETED after archive: ${rows.registration.status}`);
  assert(rows.queueTicket.status === "DONE", `queue ticket did not reach DONE after archive: ${rows.queueTicket.status}`);
  assert(rows.visitCase.status === "COMPLETED", `visit case did not reach COMPLETED: ${rows.visitCase.status}`);
  assert(rows.initial.visitCaseId === visitCaseId && truthyDb(rows.initial.hasPresentIllness) && truthyDb(rows.initial.hasPhysicalExam),
    "initial consultation record was not fully persisted");
  assert(rows.diagnoses.some((item) => item.diagnosisName && truthyDb(item.primaryDiagnosis)),
    "doctor diagnosis record was not persisted");
  assert(rows.aiSuggestions.some((item) => item.suggestionType === "DIAGNOSIS" && item.aiRecordId && item.promptVersion),
    "diagnostic AI suggestion lacks persisted AI evidence");
  const orderSuggestion = rows.aiSuggestions.find((item) => item.id === orderAiSuggestionId);
  assert(orderSuggestion && orderSuggestion.suggestionType === "MEDICAL_ORDER" && orderSuggestion.status === "ACCEPTED",
    "medical-order AI suggestion was not accepted by doctor review");
  assert(truthyDb(orderSuggestion.doctorReviewRequired) && truthyDb(orderSuggestion.hasLabSuggestions)
    && truthyDb(orderSuggestion.hasTreatmentSuggestions), "medical-order AI suggestion lacks structured reviewable recommendations");
  assert(!hasCtItem(orderSuggestion.examSuggestionsText),
    "medical-order AI suggestion contains CT for ordinary cold-like context");
  ["EXAMINATION", "LAB_TEST", "TREATMENT"].forEach((type) => {
    assert(rows.medicalOrders.some((order) => order.orderType === type && order.chargeBillId && truthyDb(order.hasAiReviewEvidence)),
      `${type} medical order lacks charge bill or AI doctor-review evidence`);
  });
  ["REGISTRATION", "EXAMINATION", "LAB_TEST", "TREATMENT", "PRESCRIPTION"].forEach((type) => {
    assert(rows.bills.some((bill) => bill.businessType === type && bill.status === "PAID"), `${type} bill was not PAID`);
  });
  assert(rows.medicalTech.some((task) => task.taskType === "EXAMINATION" && task.status === "FINAL_RESULT_CONFIRMED"), "examination result did not reach FINAL_RESULT_CONFIRMED");
  assert(rows.medicalTech.some((task) => task.taskType === "LAB_TEST" && task.status === "FINAL_RESULT_CONFIRMED"), "lab result did not reach FINAL_RESULT_CONFIRMED");
  assert(rows.medicalTechDetails.some((task) => task.taskType === "EXAMINATION" && task.finalConclusion
    && task.aiReportStatus === "ADOPTED" && task.imageReviewStatus === "ADOPTED"),
    "examination task lacks final result plus reviewed AI report/image analysis");
  assert(rows.medicalTechDetails.some((task) => task.taskType === "LAB_TEST" && task.finalConclusion
    && task.aiReportStatus === "ADOPTED"),
    "lab task lacks final result plus reviewed AI report");
  assert(Number(rows.treatment.completed || 0) >= 1, "treatment task did not reach COMPLETED");
  assert(rows.treatmentDetails.some((task) => task.status === "COMPLETED" && Number(task.recordCount || 0) >= 1
    && truthyDb(task.hasConfirmedRecord)), "treatment task lacks confirmed execution record");
  assert(rows.prescription.status === "PAID" && rows.prescription.aiReviewId, "prescription is not paid or lacks AI review binding");
  assert(rows.dispense.status === "DISPENSED", `dispense order did not reach DISPENSED: ${rows.dispense.status}`);
  assert(rows.medicalRecord.status === "ARCHIVED", `medical record did not reach ARCHIVED: ${rows.medicalRecord.status}`);
  assert(rows.archive.status === "ARCHIVED", `case archive did not reach ARCHIVED: ${rows.archive.status}`);
  assert(rows.readiness.paymentCompleted === 1
    && rows.readiness.medicalTechResultCompleted === 1
    && rows.readiness.treatmentCompleted === 1
    && rows.readiness.dispenseCompleted === 1
    && rows.readiness.refundInProgress === 0, "case archive readiness flags are not all satisfied");
  assert(rows.ai.length >= 5, "AI records were not persisted for the full flow");
  return rows;
}

async function patientReadModelAssertions(summary) {
  const login = await patientLogin(summary.patientPhone);
  const token = login.accessToken;
  const [info, preConsultation, registrations, bills, prescriptions, dispenseOrders, records, visits, techTasks, treatmentTasks, notifications] = await Promise.all([
    fetchJson("GET", "/api/patient/info", { token }),
    fetchJson("GET", `/api/patient/pre-consultations/${summary.triageSessionId}`, { token }),
    fetchJson("GET", "/api/registrations", { token }),
    fetchJson("GET", "/api/billing/charge-bills", { token }),
    fetchJson("GET", "/api/prescriptions/mine", { token }),
    fetchJson("GET", "/api/pharmacy/dispense-orders/mine", { token }),
    fetchJson("GET", `/api/medical-record/list?patientId=${summary.patientId}`, { token }),
    fetchJson("GET", "/api/outpatient/visit-overviews/mine", { token }),
    fetchJson("GET", "/api/medical-tech/tasks/mine", { token }),
    fetchJson("GET", "/api/treatment/tasks/mine", { token }),
    fetchJson("GET", "/api/notifications?size=50", { token })
  ]);
  assert(info.patientId === summary.patientId, "patient info endpoint returned a different patient");
  assert(info.recentPreConsultation?.sessionId === summary.triageSessionId,
    "patient info endpoint is missing the recent pre-consultation hint");
  assert(preConsultation.sessionId === summary.triageSessionId
    && preConsultation.triageResult?.departmentName
    && preConsultation.messages?.some((item) => item.role === "PATIENT")
    && preConsultation.messages?.some((item) => item.role === "AI"),
    "patient portal pre-consultation detail is missing triage result or conversation evidence");
  assert(registrations.some((item) => item.id === summary.registrationId
    && item.paymentStatus === "PAID"
    && item.status === "COMPLETED"), "patient portal registration read model is missing completed paid registration");
  assert(bills.some((item) => item.businessType === "PRESCRIPTION" && item.status === "PAID"), "patient portal billing read model is missing paid prescription bill");
  assert(prescriptions.some((item) => item.id === summary.prescriptionId), "patient portal prescription read model is missing prescription");
  assert(dispenseOrders.some((item) => item.id === summary.dispenseOrderId && item.status === "DISPENSED"), "patient portal dispense read model is missing dispensed order");
  assert(records.some((item) => item.id === summary.medicalRecordId && item.status === "ARCHIVED"), "patient portal medical record read model is missing archived record");
  assert(visits.some((item) => item.visitCaseId === summary.visitCaseId && item.status === "COMPLETED"), "patient portal visit overview is missing completed visit");
  assert(techTasks.some((item) => item.visitCaseId === summary.visitCaseId && item.status === "FINAL_RESULT_CONFIRMED"), "patient portal medical-tech result is missing");
  assert(treatmentTasks.some((item) => item.visitCaseId === summary.visitCaseId && item.status === "COMPLETED"), "patient portal treatment result is missing");
  assert(notifications.length >= 3, "patient portal notifications are missing payment/dispense/archive updates");
  notifications.forEach((item) => {
    const topics = Array.isArray(item.topics) ? item.topics : [];
    const visibleByPatient = topics.includes(`patient:${summary.patientId}`);
    const visibleByAccount = login.accountId && topics.includes(`user:${login.accountId}`);
    assert(visibleByPatient || visibleByAccount,
      `patient notification ${item.notificationId} is not scoped to the current patient/account`);
    assert(!topics.includes("role:PATIENT"),
      `patient notification ${item.notificationId} is still visible through role:PATIENT broadcast`);
  });
  return {
    info: { patientId: info.patientId, realName: info.realName, phone: info.phone },
    preConsultation: {
      sessionId: preConsultation.sessionId,
      status: preConsultation.status,
      messageCount: preConsultation.messages?.length || 0,
      departmentName: preConsultation.triageResult?.departmentName
    },
    registrations: registrations.filter((item) => item.id === summary.registrationId),
    bills: bills.filter((item) => item.patientId === summary.patientId || item.visitCaseId === summary.visitCaseId),
    prescriptions: prescriptions.filter((item) => item.id === summary.prescriptionId),
    dispenseOrders: dispenseOrders.filter((item) => item.id === summary.dispenseOrderId),
    records: records.filter((item) => item.id === summary.medicalRecordId),
    visits: visits.filter((item) => item.visitCaseId === summary.visitCaseId),
    techTasks: techTasks.filter((item) => item.visitCaseId === summary.visitCaseId),
    treatmentTasks: treatmentTasks.filter((item) => item.visitCaseId === summary.visitCaseId),
    notifications: notifications.map((item) => ({
      notificationId: item.notificationId,
      title: item.title,
      businessType: item.businessType,
      businessId: item.businessId,
      topics: item.topics
    }))
  };
}

async function medicalTechAiEvidenceAssertions(summary) {
  const login = await staffLogin("doctor_resp_demo", "DOCTOR");
  const token = login.accessToken;
  const results = await fetchJson("GET", `/api/medical-tech/visit-results?visitCaseId=${summary.visitCaseId}`, { token });
  const examTask = results.find((item) => item.taskType === "EXAMINATION" && item.id === summary.examTaskId);
  const labTask = results.find((item) => item.taskType === "LAB_TEST" && item.id === summary.labTaskId);
  assert(examTask?.finalResult?.conclusion, "doctor result read model is missing examination final result");
  assert(labTask?.finalResult?.conclusion, "doctor result read model is missing lab final result");
  const [examReports, examImages, labReports] = await Promise.all([
    fetchJson("GET", `/api/medical-tech/tasks/${summary.examTaskId}/ai-preliminary-reports`, { token }),
    fetchJson("GET", `/api/medical-tech/tasks/${summary.examTaskId}/image-analysis`, { token }),
    fetchJson("GET", `/api/medical-tech/tasks/${summary.labTaskId}/ai-preliminary-reports`, { token })
  ]);
  assert(examReports.some((item) => item.status === "ADOPTED" && item.aiRecordId),
    "examination AI preliminary report evidence is not readable through gateway");
  assert(examImages.some((item) => item.reviewStatus === "ADOPTED" && item.aiRecordId),
    "examination image AI analysis evidence is not readable through gateway");
  assert(labReports.some((item) => item.status === "ADOPTED" && item.aiRecordId),
    "lab AI preliminary report evidence is not readable through gateway");
  return {
    results: results.filter((item) => item.visitCaseId === summary.visitCaseId),
    examReports,
    examImages,
    labReports
  };
}

async function gatewayAssertions() {
  const health = await fetch(new URL("/actuator/health", BASE_URL));
  assert(health.ok, `gateway health failed: ${health.status}`);
  const doc = await fetch(new URL("/doc.html", BASE_URL));
  assert(doc.status < 500, `gateway doc route failed: ${doc.status}`);
  return {
    healthStatus: health.status,
    docStatus: doc.status
  };
}

function cleanupSql(report) {
  const full = report.fullFlowSummary || {};
  const rolePatientId = report.roleBoundaryPatient?.id;
  const ids = {
    patientId: Number(full.patientId || 0),
    registrationId: Number(full.registrationId || 0),
    visitCaseId: Number(full.visitCaseId || 0),
    prescriptionId: Number(full.prescriptionId || 0),
    dispenseOrderId: Number(full.dispenseOrderId || 0),
    medicalRecordId: Number(full.medicalRecordId || 0),
    archiveId: Number(full.archiveId || 0),
    settlementId: Number(report.extraIds?.settlementId || 0),
    scheduleSuggestionId: Number(report.extraIds?.scheduleSuggestionId || 0),
    rolePatientId: Number(rolePatientId || 0)
  };
  const patientFilter = [ids.patientId, ids.rolePatientId].filter(Boolean).join(",") || "0";
  return `
-- Runtime validation cleanup for ${report.runId}
SET @patient_id := ${ids.patientId || 0};
SET @role_patient_id := ${ids.rolePatientId || 0};
SET @registration_id := ${ids.registrationId || 0};
SET @visit_case_id := ${ids.visitCaseId || 0};
SET @prescription_id := ${ids.prescriptionId || 0};
SET @dispense_order_id := ${ids.dispenseOrderId || 0};
SET @medical_record_id := ${ids.medicalRecordId || 0};
SET @archive_id := ${ids.archiveId || 0};
SET @settlement_id := ${ids.settlementId || 0};
SET @schedule_suggestion_id := ${ids.scheduleSuggestionId || 0};

UPDATE his_pharmacy.pharmacy_inventory_item inv
JOIN (
  SELECT drug_id, SUM(quantity) quantity
  FROM his_pharmacy.dispense_item
  WHERE dispense_order_id = @dispense_order_id
  GROUP BY drug_id
) returned ON returned.drug_id = inv.drug_id
SET inv.stock_quantity = inv.stock_quantity + returned.quantity,
    inv.updated_at = NOW(),
    inv.updated_by = 'runtime-cleanup'
WHERE @dispense_order_id <> 0;

DELETE FROM his_catalog.schedule_suggestion_item WHERE draft_id = @schedule_suggestion_id AND @schedule_suggestion_id <> 0;
DELETE FROM his_catalog.schedule_suggestion_draft WHERE id = @schedule_suggestion_id AND @schedule_suggestion_id <> 0;

DELETE FROM his_ai.ai_stream_fragment WHERE stream_session_id IN (SELECT id FROM his_ai.ai_stream_session WHERE patient_id IN (${patientFilter}));
DELETE FROM his_ai.ai_stream_session WHERE patient_id IN (${patientFilter});
DELETE FROM his_ai.ai_interaction_record WHERE patient_id IN (${patientFilter});

DELETE FROM his_medical_record.case_archive WHERE visit_case_id = @visit_case_id OR id = @archive_id;
DELETE FROM his_medical_record.case_archive_readiness WHERE visit_case_id = @visit_case_id;
DELETE FROM his_medical_record.medical_record WHERE visit_case_id = @visit_case_id OR id = @medical_record_id;
DELETE FROM his_medical_record.medical_record_draft WHERE visit_case_id = @visit_case_id;

DELETE FROM his_pharmacy.pharmacy_return_record WHERE patient_id IN (${patientFilter}) OR dispense_order_id = @dispense_order_id;
DELETE FROM his_pharmacy.dispense_item WHERE dispense_order_id = @dispense_order_id;
DELETE FROM his_pharmacy.dispense_order WHERE patient_id IN (${patientFilter}) OR id = @dispense_order_id;

DELETE FROM his_prescription.prescription_payment_read_model WHERE prescription_id = @prescription_id;
DELETE FROM his_prescription.prescription_ai_review_record WHERE prescription_id = @prescription_id;
DELETE FROM his_prescription.prescription_item WHERE prescription_id = @prescription_id;
DELETE FROM his_prescription.prescription WHERE patient_id IN (${patientFilter}) OR id = @prescription_id;

DELETE FROM his_treatment.treatment_execution_record WHERE task_id IN (SELECT id FROM his_treatment.treatment_execution_task WHERE patient_id IN (${patientFilter}) OR visit_case_id = @visit_case_id);
DELETE FROM his_treatment.treatment_manual_review_record WHERE task_id IN (SELECT id FROM his_treatment.treatment_execution_task WHERE patient_id IN (${patientFilter}) OR visit_case_id = @visit_case_id);
DELETE FROM his_treatment.treatment_execution_task WHERE patient_id IN (${patientFilter}) OR visit_case_id = @visit_case_id;

DELETE FROM his_medical_tech.ai_preliminary_report WHERE task_id IN (SELECT id FROM his_medical_tech.medical_tech_task WHERE patient_id IN (${patientFilter}) OR visit_case_id = @visit_case_id);
DELETE FROM his_medical_tech.image_ai_analysis_record WHERE task_id IN (SELECT id FROM his_medical_tech.medical_tech_task WHERE patient_id IN (${patientFilter}) OR visit_case_id = @visit_case_id);
DELETE FROM his_medical_tech.final_result WHERE task_id IN (SELECT id FROM his_medical_tech.medical_tech_task WHERE patient_id IN (${patientFilter}) OR visit_case_id = @visit_case_id);
DELETE FROM his_medical_tech.medical_tech_task WHERE patient_id IN (${patientFilter}) OR visit_case_id = @visit_case_id;

DELETE FROM his_billing.invoice_record WHERE charge_bill_id IN (SELECT id FROM his_billing.charge_bill WHERE patient_id IN (${patientFilter}) OR visit_case_id = @visit_case_id OR registration_id = @registration_id);
DELETE FROM his_billing.payment_record WHERE charge_bill_id IN (SELECT id FROM his_billing.charge_bill WHERE patient_id IN (${patientFilter}) OR visit_case_id = @visit_case_id OR registration_id = @registration_id);
DELETE FROM his_billing.refund_record WHERE patient_id IN (${patientFilter}) OR charge_bill_id IN (SELECT id FROM his_billing.charge_bill WHERE patient_id IN (${patientFilter}) OR visit_case_id = @visit_case_id OR registration_id = @registration_id);
DELETE FROM his_billing.charge_item WHERE charge_bill_id IN (SELECT id FROM his_billing.charge_bill WHERE patient_id IN (${patientFilter}) OR visit_case_id = @visit_case_id OR registration_id = @registration_id);
DELETE FROM his_billing.charge_bill WHERE patient_id IN (${patientFilter}) OR visit_case_id = @visit_case_id OR registration_id = @registration_id;
DELETE FROM his_billing.settlement_record WHERE id = @settlement_id AND @settlement_id <> 0;

DELETE FROM his_outpatient.ai_suggestion_draft WHERE visit_case_id = @visit_case_id;
DELETE FROM his_outpatient.diagnosis_record WHERE visit_case_id = @visit_case_id;
DELETE FROM his_outpatient.initial_consultation_record WHERE visit_case_id = @visit_case_id;
DELETE FROM his_outpatient.medical_order WHERE visit_case_id = @visit_case_id;
DELETE FROM his_outpatient.visit_case WHERE patient_id IN (${patientFilter}) OR id = @visit_case_id;

DELETE FROM his_registration.queue_ticket WHERE patient_id IN (${patientFilter}) OR registration_id = @registration_id;
DELETE FROM his_registration.registration WHERE patient_id IN (${patientFilter}) OR id = @registration_id;

DELETE FROM his_patient.pre_consultation_message WHERE session_id IN (SELECT id FROM his_patient.pre_consultation_session WHERE patient_id IN (${patientFilter}));
DELETE FROM his_patient.pre_consultation_binding WHERE patient_id IN (${patientFilter});
DELETE FROM his_patient.triage_result WHERE patient_id IN (${patientFilter});
DELETE FROM his_patient.pre_consultation_session WHERE patient_id IN (${patientFilter});

DELETE FROM his_auth.refresh_token WHERE account_id IN (SELECT account_id FROM his_auth.user_account WHERE patient_id IN (${patientFilter}));
DELETE FROM his_auth.user_account_role WHERE user_account_id IN (SELECT id FROM his_auth.user_account WHERE patient_id IN (${patientFilter}));
DELETE FROM his_auth.user_account WHERE patient_id IN (${patientFilter});
DELETE FROM his_patient.patient_profile WHERE id IN (${patientFilter});
`.trim();
}

function coreResidualCounts(report) {
  const ids = [Number(report.fullFlowSummary?.patientId || 0), Number(report.roleBoundaryPatient?.id || 0)].filter(Boolean).join(",") || "0";
  const visitCaseId = Number(report.fullFlowSummary?.visitCaseId || 0);
  const registrationId = Number(report.fullFlowSummary?.registrationId || 0);
  return queryOne(`
    SELECT JSON_OBJECT(
      'patients', (SELECT COUNT(*) FROM his_patient.patient_profile WHERE id IN (${ids})),
      'authAccounts', (SELECT COUNT(*) FROM his_auth.user_account WHERE patient_id IN (${ids})),
      'registrations', (SELECT COUNT(*) FROM his_registration.registration WHERE patient_id IN (${ids}) OR id = ${registrationId}),
      'visitCases', (SELECT COUNT(*) FROM his_outpatient.visit_case WHERE patient_id IN (${ids}) OR id = ${visitCaseId}),
      'bills', (SELECT COUNT(*) FROM his_billing.charge_bill WHERE patient_id IN (${ids}) OR visit_case_id = ${visitCaseId} OR registration_id = ${registrationId}),
      'medicalTechTasks', (SELECT COUNT(*) FROM his_medical_tech.medical_tech_task WHERE patient_id IN (${ids}) OR visit_case_id = ${visitCaseId}),
      'treatmentTasks', (SELECT COUNT(*) FROM his_treatment.treatment_execution_task WHERE patient_id IN (${ids}) OR visit_case_id = ${visitCaseId}),
      'prescriptions', (SELECT COUNT(*) FROM his_prescription.prescription WHERE patient_id IN (${ids}) OR visit_case_id = ${visitCaseId}),
      'dispenseOrders', (SELECT COUNT(*) FROM his_pharmacy.dispense_order WHERE patient_id IN (${ids}) OR visit_case_id = ${visitCaseId}),
      'medicalRecords', (SELECT COUNT(*) FROM his_medical_record.medical_record WHERE patient_id IN (${ids}) OR visit_case_id = ${visitCaseId}),
      'caseArchives', (SELECT COUNT(*) FROM his_medical_record.case_archive WHERE patient_id IN (${ids}) OR visit_case_id = ${visitCaseId})
    )
  `);
}

function cleanup(report) {
  const sql = cleanupSql(report);
  mysql(sql);
  return coreResidualCounts(report);
}

function writeArtifacts(report) {
  mkdirSync(OUTPUT_DIR, { recursive: true });
  const base = resolve(OUTPUT_DIR, `runtime-validation-${report.runId}`);
  const jsonPath = `${base}.json`;
  const mdPath = `${base}.md`;
  const cleanupPath = `${base}.cleanup.sql`;
  report.cleanupSqlPath = cleanupPath;
  writeFileSync(jsonPath, JSON.stringify(report, null, 2));
  writeFileSync(cleanupPath, cleanupSql(report));
  writeFileSync(mdPath, [
    `# Runtime Validation ${report.runId}`,
    "",
    `- Base URL: ${report.baseUrl}`,
    `- Patient: ${report.fullFlowSummary.patientPhone} / patientId=${report.fullFlowSummary.patientId}`,
    `- Registration: ${report.fullFlowSummary.registrationId}`,
    `- Visit case: ${report.fullFlowSummary.visitCaseId}`,
    `- Prescription: ${report.fullFlowSummary.prescriptionId}`,
    `- Dispense order: ${report.fullFlowSummary.dispenseOrderId}`,
    `- Medical record/archive: ${report.fullFlowSummary.medicalRecordId} / ${report.fullFlowSummary.archiveId}`,
    `- Role-boundary checks: ${report.roleBoundary.checkCount}`,
    `- Gateway health/doc: ${report.gateway.healthStatus}/${report.gateway.docStatus}`,
    "",
    "## Database Assertions",
    "",
    "All core database assertions passed for AI triage/pre-consultation persistence, prompt/RAG metadata, triage stream fragments, paid bills, downstream task terminal states, prescription AI review binding, pharmacy dispensing, archive readiness, and archived medical record.",
    "",
    "## Patient Read Model Assertions",
    "",
    "Patient-facing API read models returned pre-consultation conversation evidence, paid registration, paid bills, prescription, dispensed order, confirmed medical-tech/treatment results, completed visit overview, and archived medical record.",
    "",
    "## Medical-Tech AI Evidence Assertions",
    "",
    "Doctor-facing result APIs returned final examination/lab results plus reviewed AI preliminary report evidence and reviewed image AI analysis evidence through the gateway.",
    "",
    "## Cleanup",
    "",
    `Dry-run cleanup SQL: \`${cleanupPath}\``,
    "",
    "Execute cleanup for this run only:",
    "",
    "```bash",
    `node backend-services/scripts/e2e-runtime-validation.mjs --cleanup-report ${jsonPath}`,
    "```",
    ""
  ].join("\n"));
  return { jsonPath, mdPath, cleanupPath };
}

async function validate() {
  const runId = nowRunId();
  const patientPhone = `139${Date.now().toString().slice(-8)}`;
  const report = {
    runId,
    baseUrl: BASE_URL,
    createdAt: new Date().toISOString(),
    fullFlowSummary: undefined,
    roleBoundary: undefined,
    roleBoundaryPatient: undefined,
    gateway: undefined,
    database: undefined,
    patientReadModel: undefined,
    medicalTechAiEvidence: undefined,
    extraIds: {}
  };

  report.gateway = await gatewayAssertions();
  const fullOutput = runNodeScript("backend-services/scripts/e2e-gateway-test.mjs", { TEST_PATIENT_PHONE: patientPhone });
  report.fullFlowSummary = parseSummary(fullOutput, "E2E_SUMMARY ");
  report.extraIds.settlementId = parseLogId(fullOutput, /settlementId=(\d+)/);
  report.extraIds.scheduleSuggestionId = parseLogId(fullOutput, /AI 排班建议完成: draftId=(\d+)/);

  const roleOutput = runNodeScript("backend-services/scripts/e2e-role-boundary-regression.mjs");
  const roleChecks = Number(roleOutput.match(/角色权限边界回归通过: (\d+) checks/)?.[1] || 0);
  assert(roleChecks > 0, "role boundary regression did not report passed checks");
  report.roleBoundary = { checkCount: roleChecks };
  report.roleBoundaryPatient = parseRoleBoundaryPatient(roleOutput);

  report.database = dbAssertions(report.fullFlowSummary);
  report.patientReadModel = await patientReadModelAssertions(report.fullFlowSummary);
  report.medicalTechAiEvidence = await medicalTechAiEvidenceAssertions(report.fullFlowSummary);
  report.cleanupResidualCountsBefore = coreResidualCounts(report);

  const artifacts = writeArtifacts(report);
  log(`runtime validation report: ${artifacts.jsonPath}`);
  log(`runtime validation markdown: ${artifacts.mdPath}`);
  log(`cleanup SQL dry-run: ${artifacts.cleanupPath}`);

  if (cleanupAfterValidation) {
    report.cleanupResidualCountsAfter = cleanup(report);
    writeFileSync(artifacts.jsonPath, JSON.stringify(report, null, 2));
    log(`cleanup executed: ${JSON.stringify(report.cleanupResidualCountsAfter)}`);
  }

  console.log(`RUNTIME_VALIDATION_SUMMARY ${JSON.stringify({
    runId,
    report: artifacts.jsonPath,
    patientId: report.fullFlowSummary.patientId,
    registrationId: report.fullFlowSummary.registrationId,
    visitCaseId: report.fullFlowSummary.visitCaseId,
    medicalRecordId: report.fullFlowSummary.medicalRecordId,
    archiveId: report.fullFlowSummary.archiveId,
    roleBoundaryChecks: roleChecks,
    cleanupSql: artifacts.cleanupPath
  })}`);
}

async function cleanupOnly(path) {
  assert(path, "--cleanup-report requires a report path");
  const resolved = resolve(path);
  const report = JSON.parse(readFileSync(resolved, "utf8"));
  const before = coreResidualCounts(report);
  const after = cleanup(report);
  report.cleanupExecutedAt = new Date().toISOString();
  report.cleanupResidualCountsBefore = before;
  report.cleanupResidualCountsAfter = after;
  writeFileSync(resolved, JSON.stringify(report, null, 2));
  const cleanupPath = report.cleanupSqlPath || `${resolved}.cleanup.sql`;
  mkdirSync(dirname(cleanupPath), { recursive: true });
  writeFileSync(cleanupPath, cleanupSql(report));
  console.log(`RUNTIME_CLEANUP_SUMMARY ${JSON.stringify({ report: resolved, before, after })}`);
}

if (cleanupReportPath) {
  cleanupOnly(cleanupReportPath).catch((error) => {
    console.error(`RUNTIME_CLEANUP_FAILED ${error.stack || error.message}`);
    process.exit(1);
  });
} else {
  validate().catch((error) => {
    console.error(`RUNTIME_VALIDATION_FAILED ${error.stack || error.message}`);
    process.exit(1);
  });
}
