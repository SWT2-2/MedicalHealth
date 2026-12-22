<script setup lang="ts">
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, reactive, ref, watch } from "vue";
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from "vue-router";
import { Connection, DocumentChecked, Lock, MagicStick, Refresh, Search } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import dayjs from "dayjs";
import { medicalRecordApi, type MedicalRecordClinicalGraph } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import PatientSummary from "../common/PatientSummary.vue";
import MedicalRecordAgentPanel from "../ai/MedicalRecordAgentPanel.vue";
import type {
  FormalMedicalRecord,
  MedicalRecordAgentContent,
  MedicalRecordIntegrity,
  MedicalRecordReadback
} from "../../types";
import { fields, parseContent, verifiedState } from "../ai/medicalRecordResponse";

const ClinicalKnowledgeGraphDrawer = defineAsyncComponent(
  () => import("../ai/ClinicalKnowledgeGraphDrawer.vue")
);

const props = defineProps<{ mode: string }>();
const workflow = useWorkflowStore();
const route = useRoute();
const router = useRouter();
const loading = ref(false);
const loadError = ref("");
const recordAction = ref("");
const integrityLoading = ref(false);
const integrityResult = ref<MedicalRecordIntegrity | null>(null);
const integrityError = ref("");
const graphVisible = ref(false);
const graphLoading = ref(false);
const graphResult = ref<MedicalRecordClinicalGraph | null>(null);
const graphError = ref("");
let graphSequence = 0;
const assistantBusy = ref(false);
const assistantDirty = ref(false);
const verifyBeforeWriting = ref(false);
const snapshot = ref<MedicalRecordReadback>({ homeUpdated: false });
const baseline = ref<RecordFormSnapshot>();
let loadSequence = 0;
const recordDetailVisible = ref(false);
const recordQuery = ref("");
const selectedRecord = ref<any>(null);

const form = reactive({
  chiefComplaint: "",
  presentIllness: "",
  pastHistory: "",
  physicalExam: "",
  auxiliaryExamSummary: "",
  diagnosisCode: "",
  diagnosisName: "",
  diagnosis: "",
  treatmentSummary: "",
  treatmentAdvice: ""
});

const isDiagnosis = computed(() => props.mode.includes("diagnosis"));
const home = computed(() => workflow.recordHome?.visitCase.id === workflow.visitCase?.id ? workflow.recordHome : undefined);
const currentRecordPatient = computed(() => {
  const visit = workflow.visitCase || home.value?.visitCase;
  if (!visit?.patientId) return null;
  return {
    patientId: visit.patientId,
    realName: visit.patientName || (workflow.patient.patientId === visit.patientId ? workflow.patient.realName : "待核实"),
    recordNo: `P${visit.patientId}`,
    phone: workflow.patient.patientId === visit.patientId ? workflow.patient.phone : "",
    gender: workflow.patient.patientId === visit.patientId ? workflow.patient.gender : undefined,
    birthDate: workflow.patient.patientId === visit.patientId ? workflow.patient.birthDate : "",
    age: workflow.patient.patientId === visit.patientId ? workflow.patient.age : undefined
  };
});
const primaryDiagnosis = computed(() => {
  const diagnoses = displayDiagnoses.value;
  return [...diagnoses].reverse().find((item) => item.primaryDiagnosis) || diagnoses[diagnoses.length - 1];
});
const displayDiagnoses = computed(() => (home.value?.diagnoses || []).filter((item) => hasMeaningfulClinicalText(item.diagnosisName)));
const visibleAiSuggestions = computed(() => (home.value?.aiSuggestions || []).filter(isSuccessfulAiSuggestion));
const hasDownstreamEvidence = computed(() => Boolean(
  currentMedicalTechResults.value.length
  || currentTreatmentResults.value.length
  || form.auxiliaryExamSummary.trim()
  || form.treatmentSummary.trim()
));
const pendingMedicalTechResults = computed(() => currentMedicalTechResults.value.filter((task) => !isTerminalClinicalTaskStatus(task.status)));
const pendingTreatmentResults = computed(() => currentTreatmentResults.value.filter((task) => !isTerminalClinicalTaskStatus(task.status)));
const hasPendingDownstreamResults = computed(() => Boolean(pendingMedicalTechResults.value.length || pendingTreatmentResults.value.length));
const currentAiSuggestionType = computed<"DIAGNOSIS" | "MEDICAL_ORDER">(() =>
  isDiagnosis.value || hasDownstreamEvidence.value ? "DIAGNOSIS" : "MEDICAL_ORDER"
);
const latestDiagnosisSuggestion = computed(() => visibleAiSuggestions.value.find((item) => item.suggestionType === "DIAGNOSIS"));
const latestAiSuggestion = computed(() =>
  currentAiSuggestionType.value === "DIAGNOSIS"
    ? latestDiagnosisSuggestion.value || visibleAiSuggestions.value[0]
    : visibleAiSuggestions.value[0]
);
const latestAiContent = computed(() => parseSuggestionContent(latestAiSuggestion.value?.contentJson));
const latestAiResult = computed(() => suggestionResult(latestAiSuggestion.value));
const diagnosisSuggestionSummary = computed(() => diagnosisSuggestionFrom(latestAiSuggestion.value));
const aiSuggestionSummary = computed(() => {
  const result = latestAiResult.value as Record<string, any>;
  const orderSuggestion = result.ORDER_SUGGESTION || result.orderSuggestion || result;
  const diagnosisReferences = [
    ...compactTextList(result.diagnosticReferences),
    ...compactTextList(orderSuggestion.diagnosticReferences),
    ...compactTextList(result.diagnoses),
    ...compactTextList(orderSuggestion.diagnoses)
  ];
  return {
    diagnosisReferences: Array.from(new Set(diagnosisReferences)),
    diagnosticBasis: textValue(result.diagnosticBasis || orderSuggestion.diagnosticBasis),
    examSuggestions: suggestionTextRows(orderSuggestion.examSuggestions || result.examSuggestions || orderSuggestion["检查建议"]),
    labSuggestions: suggestionTextRows(orderSuggestion.labSuggestions || result.labSuggestions || orderSuggestion["检验建议"]),
    treatmentSuggestions: suggestionTextRows(orderSuggestion.treatmentSuggestions || result.treatmentSuggestions || orderSuggestion["处置建议"]),
    safetyWarnings: compactTextList(orderSuggestion.safetyWarnings || result.safetyWarnings || orderSuggestion["安全提醒"]),
    billingNote: textValue(orderSuggestion.billingNote || orderSuggestion["收费前提"]),
    overMedicalNote: textValue(orderSuggestion.overMedicalNote || orderSuggestion["避免过度医疗说明"])
  };
});
const hasReadableAiSuggestion = computed(() => {
  const summary = aiSuggestionSummary.value;
  return Boolean(
    summary.diagnosisReferences.length
    || summary.diagnosticBasis
    || summary.examSuggestions.length
    || summary.labSuggestions.length
    || summary.treatmentSuggestions.length
    || summary.safetyWarnings.length
    || summary.billingNote
    || summary.overMedicalNote
  );
});
const latestMedicalOrderSuggestion = computed(() => visibleAiSuggestions.value.find((item) => item.suggestionType === "MEDICAL_ORDER"));
const readState = computed(() => verifiedState(snapshot.value, workflow.visitCase?.id || 0));
const archived = computed(() => !verifyBeforeWriting.value && (snapshot.value.status
  ? readState.value === "archived"
  : workflow.archive?.visitCaseId === workflow.visitCase?.id && workflow.archive?.status === "ARCHIVED" && Boolean(workflow.archive?.archiveNo)));
const terminalLocked = computed(() => archived.value || Boolean(home.value?.workflowStatus.archived) || verifyBeforeWriting.value);
const recordConfirmed = computed(() => Boolean(currentRecord.value?.id || snapshot.value.status?.recordConfirmed));
const recordEditLocked = computed(() => terminalLocked.value || recordConfirmed.value || assistantBusy.value);
const operationDisabled = computed(() => Boolean(recordAction.value) || workflow.busy || terminalLocked.value || assistantBusy.value || loading.value);
const preConsultation = computed(() => home.value?.patientSummary);
const hasPreConsultationEvidence = computed(() => Boolean(
  preConsultation.value?.preConsultationChiefComplaint
  || preConsultation.value?.preConsultationSymptomDescription
  || preConsultation.value?.preConsultationSummary
  || preConsultation.value?.preConsultationTriageSummary
));
const workflowHint = computed(() => {
  if (archived.value) return "病案已归档，可查看正式病历。";
  if (recordConfirmed.value) return "正式病历已保存，请核对报告和归档条件，再继续归档。";
  if (pendingMedicalTechResults.value.length) {
    return `还有 ${pendingMedicalTechResults.value.length} 个检查/检验项目未完成或未确认结果，请先完成结果回流后再保存完整病历。`;
  }
  if (pendingTreatmentResults.value.length) {
    const names = pendingTreatmentResults.value.map((item) => item.itemName || "未命名处置").join("、");
    return `还有处置项目未完成：${names}。请先到处置人员页面完成处置并刷新，再保存完整病历。`;
  }
  if (!form.chiefComplaint.trim() && hasPreConsultationEvidence.value) {
    return "建议先点击“AI 生成病历草稿”，系统会把预问诊主诉和症状摘要整理到病历首页；随后医生补充查体、诊断和处理意见。";
  }
  if (!form.diagnosisName.trim()) {
    return hasDownstreamEvidence.value
      ? "检查/检验或处置结果已回流，点击“生成 AI 建议”会整理确诊建议和处理意见草稿，仍需医生复核后保存。"
      : "如需辅助判断或开检查、检验、处置申请，请点击“生成 AI 建议”；AI 建议不会直接写入正式病历。";
  }
  return "病历内容完整后点击“保存完整病历”。保存前仍可继续生成 AI 建议或手动修改草稿。";
});
const orderSuggestions = computed(() => {
  const rows = visibleAiSuggestions.value
    .filter((suggestion) => suggestion.suggestionType === "MEDICAL_ORDER")
    .flatMap((suggestion) => extractOrderSuggestions(suggestion));
  const seen = new Set<string>();
  return rows.filter((row) => {
    const key = `${row.orderType}|${normalizeSuggestionText(row.itemName)}`;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
});
const draft = computed(() => workflow.medicalRecordDraft?.visitCaseId === workflow.visitCase?.id ? workflow.medicalRecordDraft : undefined);
const archiveCheck = computed(() => [workflow.archiveCheck, workflow.archive].find(item => item?.visitCaseId === workflow.visitCase?.id));
const archiveBlocking = computed(() => archiveCheck.value?.blocking || []);
const archiveWarnings = computed(() => archiveCheck.value?.warnings || []);
const currentRecord = computed(() => {
  const visitCaseId = workflow.visitCase?.id || home.value?.visitCase?.id;
  if (!visitCaseId) return null;
  if (snapshot.value.record?.visitCaseId === visitCaseId) return snapshot.value.record;
  if (workflow.record?.visitCaseId === visitCaseId) return workflow.record;
  return workflow.medicalRecords.find((record) => record.visitCaseId === visitCaseId) || null;
});
const currentTreatmentResults = computed(() => {
  const visitCaseId = workflow.visitCase?.id || home.value?.visitCase?.id;
  return workflow.treatmentTasks.filter((task) => task.visitCaseId === visitCaseId);
});
const currentMedicalTechResults = computed(() => {
  const visitCaseId = workflow.visitCase?.id || home.value?.visitCase?.id;
  return [...workflow.examTasks, ...workflow.labTasks].filter((task) => task.visitCaseId === visitCaseId);
});
const archiveReady = computed(() => {
  return Boolean(currentRecord.value?.id && archiveCheck.value && archiveBlocking.value.length === 0);
});
const archiveDisabledReason = computed(() => {
  if (!currentRecord.value?.id) return "请先由医生确认保存正式病历";
  if (!archiveCheck.value) return "请先完成归档材料检查";
  if (archiveBlocking.value.length > 0) return "存在归档阻断项，请处理后重新检查";
  return "";
});
const saveConfirmedDisabledReason = computed(() => {
  if (recordEditLocked.value) return recordConfirmed.value ? "正式病历已保存，不能重复保存" : "病案已归档，不能继续编辑";
  if (pendingMedicalTechResults.value.length) return "仍有检查/检验项目未完成或未确认结果";
  if (pendingTreatmentResults.value.length) return "仍有处置项目未完成";
  return "";
});
const integrityDisabledReason = computed(() => {
  if (!currentRecord.value?.id) return "请先保存完整病历后再进行 MD5 完整性校验";
  if (loading.value) return "病例首页加载中";
  if (recordAction.value || workflow.busy) return "当前有病例操作正在处理中，请稍后再校验";
  if (integrityLoading.value) return "正在校验病历完整性";
  return "";
});
const clinicalGraphDisabledReason = computed(() => {
  if (loading.value) return "病例首页加载中";
  if (recordAction.value || workflow.busy) return "当前有病例操作正在处理中，请稍后再查看";
  if (graphLoading.value) return "正在构建临床推理图谱";
  return "";
});
const recordFields = [
  { key: "chiefComplaint", label: "主诉", rows: 2 },
  { key: "presentIllness", label: "现病史", rows: 3 },
  { key: "pastHistory", label: "既往史", rows: 2 },
  { key: "physicalExam", label: "体格检查", rows: 2 },
  { key: "auxiliaryExamSummary", label: "检查/检验摘要", rows: 3 },
  { key: "treatmentSummary", label: "处置摘要", rows: 2 },
  { key: "diagnosis", label: "诊断结论", rows: 2 },
  { key: "treatmentAdvice", label: "治疗意见", rows: 3 }
] as const;

type RecordFormValues = typeof form;
type RecordFormSnapshot = Partial<Record<RecordFormKey, string>>;
type RecordFormKey = keyof RecordFormValues;

const statusTextMap: Record<string, string> = {
  WAITING: "候诊中",
  CALLED: "已叫号",
  SKIPPED: "已跳过",
  IN_CONSULTATION: "接诊中",
  CREATED: "已创建",
  READY: "已生成",
  DRAFT: "待复核",
  CONFIRMED: "已确认",
  CHECKED: "检查通过",
  PENDING: "待处理",
  SAMPLE_COLLECTED: "已采样",
  ACCEPTED: "已接收",
  IN_PROGRESS: "执行中",
  ORDER_CONFIRMED: "医嘱已确认",
  FINAL_RESULT: "结果已回流",
  FINAL_RESULT_CONFIRMED: "结果已确认",
  ARCHIVED: "已归档",
  COMPLETED: "已完成",
  FINISHED: "已完成",
  DISPENSED: "已发药",
  CANCELLED: "已取消"
};
const urgencyTextMap: Record<string, string> = {
  HIGH: "较高",
  URGENT: "紧急",
  EMERGENCY: "紧急",
  MEDIUM: "普通",
  NORMAL: "普通",
  LOW: "较低"
};

type SuggestedOrderType = "EXAMINATION" | "LAB_TEST" | "TREATMENT";

interface SuggestedOrder {
  aiSuggestionDraftId: number;
  orderType: SuggestedOrderType;
  itemName: string;
  reason: string;
  instructions: string;
}

function snapshotForm(): RecordFormSnapshot {
  return Object.fromEntries(
    Object.entries(form).map(([key, value]) => [key, value])
  ) as RecordFormSnapshot;
}

function snapshotValue(snapshot: RecordFormSnapshot | undefined, key: RecordFormKey, fallback: string) {
  return snapshot && key in snapshot ? clinicalText(snapshot[key]) : clinicalText(fallback);
}

function medicalTechTypeText(taskType?: string) {
  return ({
    EXAMINATION: "检查",
    LAB_TEST: "检验"
  } as Record<string, string>)[String(taskType || "").toUpperCase()] || "医技";
}

function resultText(task: any) {
  const result = task?.finalResult;
  return clinicalText(result?.conclusion, result?.resultContent, task?.executionSummary);
}

function isTerminalClinicalTaskStatus(status?: string) {
  const normalized = String(status || "").toUpperCase();
  return ["COMPLETED", "FINISHED", "REPORTED", "FINAL_RESULT", "FINAL_RESULT_CONFIRMED", "DONE"].some((item) => normalized.includes(item));
}

function medicalTechSummaryText() {
  return currentMedicalTechResults.value
    .map((task) => {
      const result = resultText(task);
      if (!result && !task.itemName) return "";
      return [
        `${medicalTechTypeText(task.taskType)}：${task.itemName || "未命名项目"}`,
        statusText(task.status),
        result
      ].filter(Boolean).join("，");
    })
    .filter(Boolean)
    .join("；");
}

function treatmentSummaryText() {
  return currentTreatmentResults.value
    .map((task) => {
      const result = clinicalText(task.executionSummary);
      if (!result && !task.itemName) return "";
      return [
        `处置：${task.itemName || "未命名项目"}`,
        statusText(task.status),
        result
      ].filter(Boolean).join("，");
    })
    .filter(Boolean)
    .join("；");
}

function hasActiveQueue(tickets: any[]) {
  return tickets.some((item: any) => {
    const status = String(item.status || "").toUpperCase();
    return ["IN_CONSULTATION", "CALLED", "WAITING", "SKIPPED"].includes(status);
  });
}

async function restoreNearbyActiveDoctorVisit(requestedDate: string) {
  const base = dayjs(requestedDate || dayjs().format("YYYY-MM-DD"));
  const offsets = [
    ...Array.from({ length: 14 }, (_, index) => -(index + 1)),
    ...Array.from({ length: 14 }, (_, index) => index + 1)
  ];
  for (const offset of offsets) {
    const candidateDate = base.add(offset, "day").format("YYYY-MM-DD");
    await workflow.refreshQueue({ appointmentDate: candidateDate });
    if (hasActiveQueue(workflow.queue)) {
      await workflow.restoreActiveDoctorVisit({ appointmentDate: candidateDate });
      return candidateDate;
    }
  }
  return "";
}

function fillFormFromHome(preserveManual?: RecordFormSnapshot) {
  const initial = home.value?.initialConsultation;
  const savedRecord = currentRecord.value?.visitCaseId === workflow.visitCase?.id ? currentRecord.value : null;
  if (savedRecord) {
    fillFormalRecord(savedRecord);
    return;
  }
  const savedDraft = draft.value?.visitCaseId === workflow.visitCase?.id ? draft.value : null;
  const summary = preConsultation.value;
  form.chiefComplaint = clinicalText(initial?.chiefComplaint, savedDraft?.chiefComplaint, summary?.preConsultationChiefComplaint);
  form.presentIllness = clinicalText(
    initial?.presentIllness,
    savedDraft?.presentIllness,
    summary?.preConsultationSymptomDescription,
    summary?.preConsultationSummary,
    summary?.preConsultationTriageSummary
  );
  form.pastHistory = snapshotValue(
    preserveManual,
    "pastHistory",
    clinicalText(savedDraft?.pastHistory, summary?.preConsultationMedicalHistory, workflow.patientPreConsultation?.patientId === workflow.visitCase?.patientId ? workflow.patientPreConsultation?.medicalHistory : "")
  );
  form.physicalExam = clinicalText(initial?.physicalExam, savedDraft?.physicalExam);
  form.auxiliaryExamSummary = snapshotValue(
    preserveManual,
    "auxiliaryExamSummary",
    clinicalText(savedDraft?.auxiliaryExamSummary, medicalTechSummaryText())
  );
  const recoveredDiagnosisName = clinicalText(
    primaryDiagnosis.value?.diagnosisName,
    diagnosisNameFromText(savedDraft?.diagnosis)
  );
  form.diagnosisCode = clinicalText(primaryDiagnosis.value?.diagnosisCode, inferDiagnosisCode(recoveredDiagnosisName));
  form.diagnosisName = recoveredDiagnosisName;
  form.diagnosis = snapshotValue(
    preserveManual,
    "diagnosis",
    clinicalText(savedDraft?.diagnosis, primaryDiagnosis.value?.diagnosisName)
  );
  form.treatmentSummary = snapshotValue(
    preserveManual,
    "treatmentSummary",
    clinicalText(savedDraft?.treatmentSummary, treatmentSummaryText())
  );
  form.treatmentAdvice = snapshotValue(
    preserveManual,
    "treatmentAdvice",
    clinicalText(savedDraft?.treatmentAdvice)
  );
  applyDiagnosisSuggestionToForm(latestDiagnosisSuggestion.value);
}

function fillFormalRecord(record: FormalMedicalRecord) {
  if (record.visitCaseId !== workflow.visitCase?.id) return;
  // 正式正文中的空值须原样回显，不能以初诊、旧草稿或表单内容补回。
  const content = parseContent(record);
  if (!content) return;
  Object.assign(form, content);
  form.diagnosisCode = primaryDiagnosis.value?.diagnosisCode || "";
  form.diagnosisName = primaryDiagnosis.value?.diagnosisName || content.diagnosis;
  baseline.value = snapshotForm();
}

function fillFormFromDraft(record: any) {
  if (!record) return;
  const diagnosis = clinicalText(record.diagnosis);
  form.chiefComplaint = clinicalText(record.chiefComplaint, form.chiefComplaint);
  form.presentIllness = clinicalText(record.presentIllness, form.presentIllness);
  form.pastHistory = clinicalText(record.pastHistory, form.pastHistory);
  form.physicalExam = clinicalText(record.physicalExam, form.physicalExam);
  form.auxiliaryExamSummary = clinicalText(record.auxiliaryExamSummary, form.auxiliaryExamSummary);
  form.diagnosis = diagnosis || clinicalText(form.diagnosis, form.diagnosisName);
  form.diagnosisName = diagnosis || clinicalText(form.diagnosisName);
  form.treatmentSummary = clinicalText(record.treatmentSummary, form.treatmentSummary);
  form.treatmentAdvice = clinicalText(record.treatmentAdvice, form.treatmentAdvice);
}

function recordContentFromForm() {
  return {
    chiefComplaint: clinicalText(form.chiefComplaint),
    presentIllness: clinicalText(form.presentIllness),
    pastHistory: clinicalText(form.pastHistory),
    physicalExam: clinicalText(form.physicalExam),
    auxiliaryExamSummary: clinicalText(form.auxiliaryExamSummary),
    treatmentSummary: clinicalText(form.treatmentSummary),
    diagnosis: clinicalText(form.diagnosis, form.diagnosisName),
    treatmentAdvice: clinicalText(form.treatmentAdvice)
  };
}

function resetClinicalGraph() {
  graphSequence++;
  graphVisible.value = false;
  graphResult.value = null;
  graphError.value = "";
  graphLoading.value = false;
}

function hasAnyClinicalContent(content: ReturnType<typeof recordContentFromForm>) {
  return Object.values(content).some((value) => typeof value === "string" && value.trim().length > 0);
}

async function refreshRecord(visitCaseId: number, refreshHome = true) {
  const sequence = loadSequence;
  const result = await workflow.readMedicalRecord(visitCaseId, refreshHome);
  if (!result || sequence !== loadSequence || workflow.visitCase?.id !== visitCaseId) return;
  snapshot.value = result;
  if (result.record) fillFormalRecord(result.record);
  if (result.status && readState.value === "archived") {
    workflow.archiveCheck = undefined;
    workflow.archive = { ...result.status, status: "ARCHIVED", blocking: result.status.externalBlocking };
  }
  return result;
}

async function load() {
  const sequence = ++loadSequence;
  loading.value = true;
  loadError.value = "";
  assistantBusy.value = assistantDirty.value = false;
  recordDetailVisible.value = false;
  selectedRecord.value = null;
  recordQuery.value = "";
  integrityResult.value = null;
  integrityError.value = "";
  resetClinicalGraph();
  snapshot.value = { homeUpdated: false };
  baseline.value = undefined;
  workflow.medicalRecords = [];
  for (const key of Object.keys(form) as RecordFormKey[]) form[key] = "";
  try {
    const routeVisitCaseId = Number(route.query.visitCaseId || 0);
    let expectedVisitCaseId = routeVisitCaseId;
    if (routeVisitCaseId) {
      try {
        await workflow.loadVisitCaseById(routeVisitCaseId);
      } catch (err: any) {
        if (err?.response?.status === 403 || String(err?.message || "").includes("权限不足")) {
          const requestedDate = dayjs().format("YYYY-MM-DD");
          await workflow.restoreActiveDoctorVisit({ appointmentDate: requestedDate }).catch(() => undefined);
          if (!workflow.visitCase?.id) {
            throw new Error(props.mode === "doctor-diagnosis" ? "请先从患者队列接诊本人名下患者，再完成门诊确诊" : "请先从患者队列接诊本人名下患者，再填写病历首页");
          }
          expectedVisitCaseId = workflow.visitCase.id;
        } else {
          throw err;
        }
      }
    } else if (workflow.visitCase?.id) {
      await workflow.loadMedicalRecordHome(workflow.visitCase.id);
    } else {
      const requestedDate = dayjs().format("YYYY-MM-DD");
      await workflow.restoreActiveDoctorVisit({ appointmentDate: requestedDate });
      if (!workflow.visitCase?.id) {
        await restoreNearbyActiveDoctorVisit(requestedDate);
      }
      if (!workflow.visitCase?.id) {
        throw new Error(props.mode === "doctor-diagnosis" ? "请先从患者队列接诊患者，再完成门诊确诊" : "请先从患者队列接诊患者，再填写病历首页");
      }
    }
    if (sequence !== loadSequence || (expectedVisitCaseId && workflow.visitCase?.id !== expectedVisitCaseId)) return;
    const id = workflow.visitCase?.id;
    if (id) {
      await Promise.allSettled([
        refreshRecord(id, false),
        workflow.refreshCurrentVisitMedicalTechResults(id),
        workflow.refreshCurrentVisitTreatmentResults(id),
        workflow.loadCatalogItems()
      ]);
    }
    if (sequence !== loadSequence || workflow.visitCase?.id !== id) return;
    verifyBeforeWriting.value = Boolean(snapshot.value.status && readState.value === "unknown");
    fillFormFromHome();
    baseline.value = snapshotForm();
  } catch (error: any) {
    if (sequence === loadSequence) loadError.value = error?.message || "病例首页加载失败";
  } finally {
    if (sequence === loadSequence) loading.value = false;
  }
}

async function withRecordAction<T>(key: string, action: () => Promise<T>): Promise<T | undefined> {
  if (terminalLocked.value) {
    ElMessage.warning("病案已归档，诊疗记录进入终态，不能继续编辑或重复归档");
    return undefined;
  }
  if (recordAction.value || workflow.busy || assistantBusy.value || loading.value) {
    ElMessage.warning("病历操作正在处理中，请勿重复提交");
    return undefined;
  }
  recordAction.value = key;
  try {
    return await action();
  } catch (error) {
    if (error === "cancel") return undefined;
    const message = error instanceof Error && error.message ? error.message : "病历操作失败";
    ElMessage.error(message);
    return undefined;
  } finally {
    recordAction.value = "";
  }
}

async function save() {
  const id = workflow.visitCase?.id;
  const content = recordContentFromForm();
  const diagnosisCode = clinicalText(form.diagnosisCode);
  const diagnosisName = clinicalText(form.diagnosisName);
  if (!isDiagnosis.value && !content.chiefComplaint) {
    ElMessage.warning("请填写主诉");
    return;
  }
  if (isDiagnosis.value && !diagnosisName) {
    ElMessage.warning("请填写诊断结果");
    return;
  }
  await withRecordAction("save", async () => {
    const manualSnapshot = snapshotForm();
    await ElMessageBox.confirm(
      isDiagnosis.value
        ? `确认提交诊断？\n诊断：${diagnosisName}`
        : `确认保存初诊与诊断信息？\n主诉：${content.chiefComplaint}\n\n页面中已填写的完整病历内容会继续保留，确认无误后可点击“保存完整病历”。`,
      isDiagnosis.value ? "确认诊断提交" : "确认保存初诊",
      { type: "warning", confirmButtonText: "确认提交", cancelButtonText: "取消" }
    );
    if (workflow.visitCase?.id !== id) return;
    if (!isDiagnosis.value) {
      await workflow.saveInitialRecord({
        chiefComplaint: content.chiefComplaint,
        presentIllness: content.presentIllness,
        physicalExam: content.physicalExam
      });
    }
    if (workflow.visitCase?.id !== id) return;
    if (diagnosisName) {
      await workflow.saveDiagnosisRecord({
        diagnosisCode,
        diagnosisName,
        primaryDiagnosis: true
      });
    }
    if (workflow.visitCase?.id !== id) return;
    await workflow.saveMedicalRecordDraft(content);
    if (workflow.visitCase?.id !== id) return;
    fillFormFromHome(manualSnapshot);
    baseline.value = snapshotForm();
    if (!isDiagnosis.value) {
      ElMessage.info("初诊与诊断信息已保存，完整病历内容已暂存。刷新页面后仍会保留，确认无误后请点击“保存完整病历”。");
    }
  });
}

async function generateAiSuggestion() {
  const id = workflow.visitCase?.id;
  const content = recordContentFromForm();
  const diagnosisName = clinicalText(form.diagnosisName, content.diagnosis);
  if (!content.chiefComplaint && !diagnosisName) {
    ElMessage.warning("请先填写主诉或诊断上下文");
    return;
  }
  await withRecordAction("ai-suggestion", async () => {
    await ElMessageBox.confirm(
      "确认生成 AI 建议？AI 内容仅作为辅助，医生需复核后再用于诊疗记录。",
      "生成 AI 建议",
      { type: "warning", confirmButtonText: "确认生成", cancelButtonText: "取消" }
    );
    if (workflow.visitCase?.id !== id) return;
    const suggestionType = currentAiSuggestionType.value;
    await workflow.createAiSuggestionDraft({
      chiefComplaint: content.chiefComplaint,
      presentIllness: content.presentIllness,
      pastHistory: content.pastHistory,
      physicalExam: content.physicalExam,
      auxiliaryExamSummary: content.auxiliaryExamSummary,
      treatmentSummary: content.treatmentSummary,
      diagnosisCode: clinicalText(form.diagnosisCode),
      diagnosisName,
      diagnosis: content.diagnosis,
      medicalTechResults: medicalTechSummaryText(),
      treatmentResults: treatmentSummaryText(),
      treatmentAdvice: content.treatmentAdvice
    }, suggestionType);
    if (workflow.visitCase?.id !== id) return;
    if (suggestionType === "DIAGNOSIS") {
      applyDiagnosisSuggestionToForm(latestDiagnosisSuggestion.value);
      await workflow.saveMedicalRecordDraft(recordContentFromForm());
      ElMessage.success("AI 确诊建议已回填为空白字段，请医生复核后保存完整病历");
    }
  });
}

function parseSuggestionContent(contentJson?: string) {
  if (!contentJson) return {};
  try {
    return JSON.parse(contentJson);
  } catch {
    return { rawText: contentJson };
  }
}

function suggestionResult(suggestion: any) {
  const parsed = parseSuggestionContent(suggestion?.contentJson);
  return parsed.result && typeof parsed.result === "object" ? parsed.result : parsed;
}

function isSuccessfulAiSuggestion(suggestion: any) {
  if (!suggestion) return false;
  const parsed = parseSuggestionContent(suggestion.contentJson);
  const source = String(suggestion.source || "").toUpperCase();
  const status = String(parsed.status || "").toUpperCase();
  const mode = String(parsed.mode || "").toUpperCase();
  const promptVersion = String(parsed.promptVersion || "");
  const raw = String(suggestion.contentJson || "");
  if (source === "FALLBACK" || mode === "FALLBACK" || mode === "DEGRADED" || status === "FALLBACK" || status === "DEGRADED") return false;
  if (/fallback|degraded|AIR-FALLBACK/i.test(`${promptVersion} ${raw}`)) return false;
  return ["SUCCEEDED", "SUCCESS", "COMPLETED"].includes(status) || Boolean(parsed.result && Object.keys(parsed.result).length);
}

function textValue(value: unknown): string {
  if (value == null) return "";
  if (Array.isArray(value)) return value.map(textValue).filter(Boolean).join("；");
  if (typeof value === "object") {
    const row = value as Record<string, unknown>;
    return textValue(row.itemName || row.name || row.title || row.reason || row.summary || row.text || JSON.stringify(value));
  }
  return String(value).trim();
}

function isMeaninglessClinicalText(value: unknown): boolean {
  if (value == null) return false;
  const text = String(value).trim();
  if (!text) return false;
  const normalized = text.replace(/\s+/g, "").toLowerCase();
  const parts = normalized.split(/[；;,，、]+/).filter(Boolean);
  if (!parts.length) return false;
  return parts.every((part) => part === "test" || /^persist-test-\d+$/.test(part));
}

function hasMeaningfulClinicalText(value: unknown): boolean {
  return Boolean(value && String(value).trim() && !isMeaninglessClinicalText(value));
}

function clinicalText(...values: unknown[]): string {
  for (const value of values) {
    if (hasMeaningfulClinicalText(value)) return String(value).trim();
  }
  return "";
}

function compactTextList(value: unknown): string[] {
  if (!value) return [];
  const source = Array.isArray(value) ? value : String(value).split(/[，,；;、\n]/);
  return source.map(textValue).filter(Boolean);
}

function suggestionTextRows(value: unknown) {
  if (!value) return [] as Array<{ title: string; reason: string }>;
  const rows = Array.isArray(value) ? value : [value];
  return rows.map((item) => {
    if (typeof item === "string") return { title: item.trim(), reason: "" };
    if (item && typeof item === "object") {
      const row = item as Record<string, unknown>;
      return {
        title: textValue(row.itemName || row.name || row.projectName || row.title || row["建议项目"] || row["检查建议"] || row["检验建议"] || row["处置建议"]),
        reason: textValue(row.reason || row.rationale || row.indication || row.description || row.note || row["推荐依据"] || row["说明"])
      };
    }
    return { title: textValue(item), reason: "" };
  }).filter((item) => item.title || item.reason);
}

function firstTextFrom(value: unknown, keys: string[] = []): string {
  if (!value) return "";
  if (Array.isArray(value)) {
    for (const item of value) {
      const text = firstTextFrom(item, keys);
      if (text) return text;
    }
    return "";
  }
  if (typeof value === "object") {
    const row = value as Record<string, unknown>;
    for (const key of keys) {
      const text = textValue(row[key]);
      if (text) return text;
    }
    return textValue(row);
  }
  return textValue(value);
}

function diagnosisSuggestionFrom(suggestion: any) {
  if (!suggestion || suggestion.suggestionType !== "DIAGNOSIS") {
    return {
      diagnosisCode: "",
      diagnosisName: "",
      diagnosis: "",
      treatmentAdvice: "",
      basis: "",
      risks: [] as string[]
    };
  }
  const result = suggestionResult(suggestion) as Record<string, any>;
  const diagnosisName = clinicalText(
    result.diagnosisName,
    result.finalDiagnosis,
    result.primaryDiagnosis,
    result.diagnosis,
    firstTextFrom(result.candidateDiagnoses, ["diagnosisName", "name", "diagnosis", "title"]),
    firstTextFrom(result.diagnosticReferences)
  );
  const diagnosisCode = clinicalText(
    result.diagnosisCode,
    result.icdCode,
    result.icd10,
    inferDiagnosisCode(diagnosisName)
  );
  const basis = clinicalText(
    result.diagnosticBasis,
    result.basis,
    firstTextFrom(result.evidence, ["summary", "text", "reason", "description"])
  );
  const diagnosis = clinicalText(
    result.medicalRecordDiagnosis,
    result.diagnosisSummary,
    diagnosisName && basis ? `${diagnosisName}。${basis}` : diagnosisName
  );
  const treatmentAdvice = clinicalText(
    result.treatmentAdvice,
    result.treatmentPlan,
    result.recommendation,
    result.followUpAdvice,
    firstTextFrom(result.recommendations, ["advice", "text", "summary"]),
    defaultTreatmentAdvice(diagnosisName)
  );
  return {
    diagnosisCode,
    diagnosisName,
    diagnosis,
    treatmentAdvice,
    basis,
    risks: compactTextList(result.riskWarnings || result.risks || result.doctorReviewReminders)
  };
}

function inferDiagnosisCode(diagnosisName: string) {
  if (/上呼吸道感染|急性咽炎|普通感冒/.test(diagnosisName)) return "J06.9";
  return "";
}

function diagnosisNameFromText(value: unknown) {
  const text = clinicalText(value);
  if (/上呼吸道感染/.test(text)) return "急性上呼吸道感染";
  if (/急性咽炎/.test(text)) return "急性咽炎";
  if (/普通感冒/.test(text)) return "普通感冒";
  return text.split(/[。；;\n]/).map((item) => item.trim()).filter(Boolean)[0] || "";
}

function defaultTreatmentAdvice(diagnosisName: string) {
  if (/上呼吸道感染|急性咽炎|普通感冒/.test(diagnosisName)) {
    return "建议休息、多饮水，继续观察体温和咳嗽咽痛变化；可给予对症治疗，暂不常规使用抗生素。如出现持续高热、胸闷气促、症状加重或数日不缓解，需及时复诊。";
  }
  return "";
}

function applyDiagnosisSuggestionToForm(suggestion: any) {
  if (recordEditLocked.value) return;
  const summary = diagnosisSuggestionFrom(suggestion);
  if (!summary.diagnosisName && !summary.diagnosis && !summary.treatmentAdvice) return;
  if (!form.diagnosisCode.trim()) form.diagnosisCode = summary.diagnosisCode;
  if (!form.diagnosisName.trim()) form.diagnosisName = summary.diagnosisName;
  if (!form.diagnosis.trim()) form.diagnosis = summary.diagnosis;
  if (!form.treatmentAdvice.trim()) form.treatmentAdvice = summary.treatmentAdvice;
}

function suggestionTypeText(type?: string) {
  return ({
    MEDICAL_ORDER: "检查/检验/处置建议",
    DIAGNOSIS: "辅助诊断建议"
  } as Record<string, string>)[String(type || "")] || type || "-";
}

function aiStatusText(status?: string) {
  return ({
    DRAFT: "待医生复核",
    ACCEPTED: "已采纳",
    REJECTED: "已拒绝"
  } as Record<string, string>)[String(status || "")] || status || "-";
}

function ragStatusText(ragHit?: boolean) {
  if (ragHit === true) return "已参考知识库";
  if (ragHit === false) return "按病例信息生成";
  return "按当前病例生成";
}

function ragTagType(ragHit?: boolean) {
  if (ragHit === true) return "success";
  if (ragHit === false) return "info";
  return "info";
}

function preConsultationRagText(value?: string) {
  const normalized = String(value || "").trim().toUpperCase();
  if (!normalized) return "未提供";
  if (normalized === "RAG_HIT") return "已参考知识库";
  if (normalized === "RAG_MISS" || normalized === "RAG_MISSED") return "未命中知识库，已按问诊信息整理";
  if (normalized === "RAG_UNAVAILABLE") return "知识库暂不可用，已按问诊信息整理";
  return value || "未提供";
}

function visitCaseStateText(visitNo?: string) {
  return visitNo ? "已建立" : "-";
}

function draftStatusText(status?: string) {
  return ({
    READY: "草稿已生成",
    DRAFT: "生成中",
    CONFIRMED: "已确认",
    FAILED: "生成失败"
  } as Record<string, string>)[String(status || "").toUpperCase()] || statusText(status);
}

function archiveStatusText(status?: string) {
  return ({
    READY: "可归档",
    CHECKED: "检查通过",
    ARCHIVED: "已归档",
    BLOCKED: "存在阻断项",
    WARNING: "有提示项",
    DRAFT: "待检查"
  } as Record<string, string>)[String(status || "").toUpperCase()] || statusText(status);
}

function asSuggestionRows(value: unknown): Array<Record<string, any>> {
  if (!value) return [];
  const source = Array.isArray(value) ? value : [value];
  return source
    .map((item) => {
      if (typeof item === "string") return { itemName: item.trim() };
      if (item && typeof item === "object") return item as Record<string, any>;
      return { itemName: String(item || "").trim() };
    })
    .filter((item) => String(item.itemName || item.name || item.projectName || item.title || item.item || item.suggestedItemName || "").trim());
}

function rowText(row: Record<string, any>, fallback = "") {
  return String(row.itemName || row.name || row.projectName || row.title || row.item || row.suggestedItemName || row.text || fallback || "").trim();
}

function rowReason(row: Record<string, any>, fallback = "") {
  return String(row.reason || row.rationale || row.indication || row.description || row.detail || row.instructions || row.note || fallback || "").trim();
}

function statusText(status?: string) {
  return statusTextMap[String(status || "").toUpperCase()] || status || "-";
}

function urgencyText(urgency?: string) {
  return urgencyTextMap[String(urgency || "").toUpperCase()] || urgency || "-";
}

function extractByKeys(result: Record<string, any>, keys: string[]) {
  for (const key of keys) {
    if (result[key]) return asSuggestionRows(result[key]);
  }
  return [];
}

function normalizeSuggestionText(value: unknown) {
  return String(value || "")
    .replace(/\s+/g, "")
    .replace(/[，,。.;；:：、/\\（）()【】[\]《》<>]/g, "")
    .toLowerCase();
}

function catalogMatch(orderType: SuggestedOrderType, itemName: string) {
  const normalizedName = normalizeSuggestionText(itemName);
  if (!normalizedName) return undefined;
  const catalogItems = workflow.medicalItems.filter((item) => item.itemType === orderType && item.status !== "DISABLED");
  return catalogItems.find((item) => normalizeSuggestionText(item.name) === normalizedName)
    || catalogItems.find((item) => {
      const catalogName = normalizeSuggestionText(item.name);
      return Boolean(catalogName && (normalizedName.includes(catalogName) || catalogName.includes(normalizedName)));
    });
}

function mappedCatalogSuggestion(orderType: SuggestedOrderType, itemName: string) {
  const directMatch = catalogMatch(orderType, itemName);
  if (directMatch) return directMatch;
  if (orderType === "TREATMENT" && /雾化/.test(itemName)) {
    return workflow.medicalItems.find((item) => item.itemType === "TREATMENT" && item.status !== "DISABLED" && item.name.includes("雾化"));
  }
  if (orderType === "EXAMINATION" && /心电|ecg/i.test(itemName)) {
    return workflow.medicalItems.find((item) => item.itemType === "EXAMINATION" && item.status !== "DISABLED" && /心电|ECG/i.test(`${item.name} ${item.code || item.itemCode || ""}`));
  }
  return undefined;
}

function extractOrderSuggestions(suggestion: any): SuggestedOrder[] {
  const result = suggestionResult(suggestion);
  const groups: Array<{ orderType: SuggestedOrderType; keys: string[]; fallback: string }> = [
    { orderType: "EXAMINATION", keys: ["examinations", "examSuggestions", "examinationSuggestions", "inspectionSuggestions", "checkSuggestions"], fallback: "AI 建议检查项目" },
    { orderType: "LAB_TEST", keys: ["labTests", "labSuggestions", "laboratorySuggestions", "testSuggestions", "labTestSuggestions"], fallback: "AI 建议检验项目" },
    { orderType: "TREATMENT", keys: ["treatments", "treatmentSuggestions", "procedureSuggestions", "disposalSuggestions", "careSuggestions"], fallback: "AI 建议门诊处置项目" }
  ];
  return groups.flatMap((group) => extractByKeys(result, group.keys).flatMap((row) => {
    const rawItemName = rowText(row, group.fallback);
    const reason = rowReason(row, group.fallback);
    const catalogItem = mappedCatalogSuggestion(group.orderType, rawItemName);
    if (!catalogItem) return [];
    const itemName = catalogItem.name;
    return {
      aiSuggestionDraftId: Number(suggestion.id),
      orderType: group.orderType,
      itemName,
      reason,
      instructions: [
        reason,
        row.bodyPart ? `部位/标本：${row.bodyPart}` : "",
        row.sampleRequirement ? `标本要求：${row.sampleRequirement}` : "",
        row.note || row.remark || ""
      ].filter(Boolean).join("；") || `根据初诊记录人工复核后申请：${itemName}`
    };
  }));
}

function orderPath(orderType: SuggestedOrderType) {
  if (orderType === "LAB_TEST") return "/app/doctor-lab-order";
  if (orderType === "TREATMENT") return "/app/doctor-treatment-order";
  return "/app/doctor-exam-order";
}

function orderTypeText(orderType?: string) {
  return {
    EXAMINATION: "检查",
    LAB_TEST: "检验",
    TREATMENT: "处置",
    PRESCRIPTION: "处方"
  }[String(orderType || "")] || orderType || "-";
}

async function applySuggestionToOrder(row: SuggestedOrder) {
  if (!workflow.visitCase?.id) {
    ElMessage.warning("请先选择就诊病例");
    return;
  }
  await router.push({
    path: orderPath(row.orderType),
    query: {
      visitCaseId: workflow.visitCase.id,
      aiSuggestionDraftId: row.aiSuggestionDraftId,
      suggestedItemName: row.itemName,
      suggestedInstructions: row.instructions,
      doctorReviewConclusion: `已结合初诊记录人工复核，${row.reason || "同意该 AI 建议"}。`
    }
  });
}

async function archive() {
  const id = workflow.visitCase?.id;
  await withRecordAction("archive", async () => {
    await ElMessageBox.confirm("确认基于当前已保存的正式病历和后端材料检查结果归档？归档后患者端可查看电子病历。", "确认归档", {
      type: "warning",
      confirmButtonText: "确认归档",
      cancelButtonText: "取消"
    });
    if (!id || workflow.visitCase?.id !== id) return;
    await workflow.archiveConfirmedCase();
    if (workflow.visitCase?.id !== id) return;
    await refreshRecord(id);
    if (archived.value) ElMessage.success("病案已归档");
    else verifyBeforeWriting.value = true;
  });
}

async function generateMedicalRecordDraft() {
  const id = workflow.visitCase?.id;
  await withRecordAction("record-draft", async () => {
    await ElMessageBox.confirm(
      "确认调用 AI 生成结构化病历草稿？系统只会根据已有预问诊、初诊、检查/检验、处置、诊断和处方资料回填有依据的字段；没有可靠资料的字段会保持空白，需医生补充。",
      "AI 生成病历草稿",
      { type: "warning", confirmButtonText: "确认生成", cancelButtonText: "取消" }
    );
    if (workflow.visitCase?.id !== id) return;
    const generated = await workflow.generateMedicalRecordDraft();
    if (workflow.visitCase?.id !== id || generated?.visitCaseId !== id) return;
    fillFormFromDraft(generated);
    await workflow.saveMedicalRecordDraft(recordContentFromForm());
    if (workflow.visitCase?.id === id) baseline.value = snapshotForm();
  });
}

async function saveConfirmedRecord() {
  const id = workflow.visitCase?.id;
  const content = recordContentFromForm();
  const diagnosisCode = clinicalText(form.diagnosisCode);
  const diagnosisName = clinicalText(form.diagnosisName, diagnosisNameFromText(content.diagnosis));
  if (!content.chiefComplaint) {
    ElMessage.warning("请填写病历主诉");
    return;
  }
  if (!content.diagnosis) {
    ElMessage.warning("请填写诊断结论");
    return;
  }
  await withRecordAction("record-save", async () => {
    await ElMessageBox.confirm(
      `确认保存正式病历？\n主诉：${content.chiefComplaint}\n诊断：${content.diagnosis}`,
      "医生确认病历",
      { type: "warning", confirmButtonText: "确认保存", cancelButtonText: "取消" }
    );
    if (!id || workflow.visitCase?.id !== id) return;
    if (diagnosisName && primaryDiagnosis.value?.diagnosisName !== diagnosisName) {
      await workflow.saveDiagnosisRecord({
        diagnosisCode,
        diagnosisName,
        primaryDiagnosis: true
      });
    }
    if (workflow.visitCase?.id !== id) return;
    const saved = await workflow.saveConfirmedMedicalRecord(content, draft.value?.id);
    if (workflow.visitCase?.id !== id || !saved) return;
    snapshot.value = { record: saved, homeUpdated: true };
    fillFormalRecord(saved);
    await refreshRecord(id, false);
  });
}

async function checkArchive() {
  await withRecordAction("archive-check", async () => {
    await workflow.checkCaseArchive();
  });
}

async function verifyIntegrity() {
  const recordId = currentRecord.value?.id;
  if (!recordId) {
    ElMessage.warning("请先保存完整病历后再进行 MD5 完整性校验");
    return;
  }
  if (integrityLoading.value) return;
  integrityLoading.value = true;
  integrityError.value = "";
  try {
    const result = await medicalRecordApi.getIntegrity(recordId);
    if (currentRecord.value?.id !== recordId) return;
    integrityResult.value = result;
    if (result.verified) ElMessage.success("MD5 完整性校验通过，病历完整未篡改");
    else ElMessage.warning("MD5 完整性校验未通过，请核对病历内容");
  } catch (error) {
    if (currentRecord.value?.id !== recordId) return;
    integrityResult.value = null;
    integrityError.value = error instanceof Error && error.message ? error.message : "病历完整性校验失败";
    ElMessage.error(integrityError.value);
  } finally {
    integrityLoading.value = false;
  }
}

async function openClinicalGraph() {
  if (graphLoading.value) return;
  const recordId = currentRecord.value?.id;
  const content = recordContentFromForm();
  if (!recordId && !hasAnyClinicalContent(content)) {
    ElMessage.warning("请先填写至少一项病历内容后再预览临床推理图谱");
    return;
  }
  const sequence = ++graphSequence;
  const visitCaseId = workflow.visitCase?.id ?? null;
  graphVisible.value = true;
  graphLoading.value = true;
  graphError.value = "";
  graphResult.value = null;
  try {
    const result = recordId
      ? await medicalRecordApi.getMedicalRecordClinicalGraph(recordId)
      : await medicalRecordApi.previewMedicalRecordClinicalGraph(content);
    if (sequence !== graphSequence
      || (workflow.visitCase?.id ?? null) !== visitCaseId
      || (recordId && currentRecord.value?.id !== recordId)) {
      return;
    }
    graphResult.value = result;
  } catch (error) {
    if (sequence !== graphSequence || (workflow.visitCase?.id ?? null) !== visitCaseId) return;
    graphResult.value = null;
    graphError.value = error instanceof Error && error.message
      ? error.message
      : "临床推理图谱加载失败";
  } finally {
    if (sequence === graphSequence) {
      graphLoading.value = false;
    }
  }
}

async function searchRecords() {
  const keyword = recordQuery.value.trim();
  const params = keyword
    ? (/^\d+$/.test(keyword) ? { patientId: Number(keyword) } : { patientKeyword: keyword })
    : workflow.visitCase?.id
      ? { visitCaseId: workflow.visitCase.id }
      : workflow.patient.patientId
        ? { patientId: workflow.patient.patientId }
        : {};
  await withRecordAction("record-search", async () => {
    await workflow.refreshMedicalRecords(params);
  });
}

async function openRecord(row: any) {
  const sequence = loadSequence;
  const detail = await workflow.loadMedicalRecordDetail(row.id);
  if (sequence !== loadSequence) return;
  selectedRecord.value = detail;
  recordDetailVisible.value = true;
}

function applyAgentMedicalRecordDraft(content: MedicalRecordAgentContent) {
  if (recordEditLocked.value || operationDisabled.value) return;
  Object.assign(form, content);
  ElMessage.success("已回填主表单，尚未保存。门诊诊断未变更。");
}

function clear() {
  if (terminalLocked.value) {
    ElMessage.warning("病案已归档，不能清空已归档资料");
    return;
  }
  form.chiefComplaint = "";
  form.presentIllness = "";
  form.pastHistory = "";
  form.physicalExam = "";
  form.auxiliaryExamSummary = "";
  form.diagnosisCode = "";
  form.diagnosisName = "";
  form.diagnosis = "";
  form.treatmentSummary = "";
  form.treatmentAdvice = "";
}

async function allowLeave() {
  if (recordAction.value) return false;
  if (!assistantDirty.value && !assistantBusy.value && (!baseline.value || JSON.stringify(baseline.value) === JSON.stringify(form))) return true;
  return ElMessageBox.confirm(assistantBusy.value ? "助手请求仍在进行，离开后请回查结果。确定离开？" : "本次就诊有未保存的修改，离开后将丢失。确定离开？",
    "离开病历页面", { type: "warning", confirmButtonText: "离开", cancelButtonText: "留在本页" }).then(() => true, () => false);
}
async function reload() {
  if (await allowLeave()) await load();
}
onBeforeRouteLeave(allowLeave);
onBeforeRouteUpdate((to, from) => {
  if (to.path !== from.path || to.query.visitCaseId !== from.query.visitCaseId) return allowLeave();
});
watch(() => route.query.visitCaseId, () => { void load(); });
watch(() => workflow.visitCase?.id, () => {
  if (!loading.value) void load();
});
watch(() => currentRecord.value?.id, () => {
  integrityResult.value = null;
  integrityError.value = "";
});
watch(
  [() => workflow.visitCase?.id, () => currentRecord.value?.id] as const,
  () => {
    resetClinicalGraph();
  }
);
onBeforeUnmount(() => { loadSequence++; });
onMounted(load);
</script>

<template>
  <div class="page doctor-glass-page">
    <section class="surface section">
      <div class="section-head">
        <h2 class="section-title">患者信息</h2>
        <el-button :icon="Refresh" :loading="loading" :disabled="assistantBusy || Boolean(recordAction)" @click="reload">刷新</el-button>
      </div>
      <PatientSummary
        :patient="currentRecordPatient"
        :fallback-to-workflow="false"
        empty-title="未选择患者"
        :empty-meta="mode === 'doctor-diagnosis' ? '请先从患者队列接诊患者，再完成门诊确诊' : '请先从患者队列接诊患者，再填写病历首页'"
      />
    </section>

    <section v-if="loadError" class="surface section">
      <el-empty :description="loadError" />
    </section>

    <MedicalRecordAgentPanel
      v-else-if="!loading && home"
      :key="home.visitCase.id"
      :visit="home.visitCase"
      :form="{ ...recordContentFromForm(), diagnosis: form.diagnosis.trim() }"
      :modified-fields="fields.filter(key => baseline?.[key] !== form[key])"
      :snapshot="snapshot"
      :refresh="refreshRecord"
      :archived="archived"
      :needs-verification="terminalLocked && !archived"
      :disabled="Boolean(recordAction) || workflow.busy"
      @busy="assistantBusy = $event"
      @dirty="assistantDirty = $event"
      @apply-draft="applyAgentMedicalRecordDraft"
      @archived="verifyBeforeWriting = false"
      @saved="verifyBeforeWriting = false"
      @empty="verifyBeforeWriting = false"
      @uncertain="verifyBeforeWriting = true"
    />

    <section v-if="!loadError" v-loading="loading" class="surface section">
      <div class="section-head">
        <h2 class="section-title">{{ isDiagnosis ? "确诊信息录入" : "病例首页" }}</h2>
        <el-tag v-if="archived" type="success">已归档</el-tag>
        <el-tag v-else type="warning">{{ terminalLocked ? '结果待核实' : '未归档' }}</el-tag>
        <el-tag v-if="integrityResult" :type="integrityResult.verified ? 'success' : 'danger'" effect="plain">
          {{ integrityResult.verified ? "完整未篡改" : "完整性异常" }}
        </el-tag>
      </div>

      <el-alert
        v-if="terminalLocked"
        class="terminal-alert"
        :type="archived ? 'success' : 'warning'"
        :closable="false"
        :title="archived ? '该就诊已完成归档，诊断、AI 建议和归档操作已锁定。' : '结果待核实，请先使用上方只读回查。'"
      />

        <el-descriptions v-if="home" :column="4" border class="summary-grid">
        <el-descriptions-item label="就诊单"><span :title="home.visitCase.visitNo">{{ visitCaseStateText(home.visitCase.visitNo) }}</span></el-descriptions-item>
        <el-descriptions-item label="科室">{{ home.visitCase.departmentName }}</el-descriptions-item>
        <el-descriptions-item label="医生">{{ home.visitCase.doctorName }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ statusText(home.visitCase.status) }}</el-descriptions-item>
        <el-descriptions-item label="挂号收费">{{ home.workflowStatus.registrationFeeLinked ? "已关联" : "未关联" }}</el-descriptions-item>
        <el-descriptions-item label="医嘱收费">{{ home.workflowStatus.orderChargeLinked ? "已关联" : "待关联" }}</el-descriptions-item>
        <el-descriptions-item label="诊断数">{{ displayDiagnoses.length }}</el-descriptions-item>
        <el-descriptions-item label="医嘱数">{{ home.medicalOrders.length }}</el-descriptions-item>
        </el-descriptions>

        <section v-if="preConsultation?.preConsultationSessionId" class="preconsult-card">
          <div class="preconsult-head">
            <div class="preconsult-mark">AI</div>
            <div>
              <span>预问诊摘要</span>
              <strong>到诊前信息已整理</strong>
            </div>
            <el-tag effect="plain" type="success">已完成</el-tag>
          </div>
          <div class="preconsult-grid">
            <div class="preconsult-item">
              <span>紧急程度</span>
              <strong>{{ urgencyText(preConsultation.preConsultationUrgency) }}</strong>
            </div>
            <div class="preconsult-item">
              <span>知识库参考</span>
              <strong>{{ preConsultationRagText(preConsultation.preConsultationRagHitSummary) }}</strong>
            </div>
            <div class="preconsult-item is-wide">
              <span>患者主诉</span>
              <p>{{ preConsultation.preConsultationChiefComplaint || '-' }}</p>
            </div>
            <div class="preconsult-item is-wide">
              <span>分诊摘要</span>
              <p>{{ preConsultation.preConsultationTriageSummary || preConsultation.preConsultationSummary || '-' }}</p>
            </div>
          </div>
        </section>

        <section v-if="currentMedicalTechResults.length" class="evidence-panel">
          <div class="panel-title">
            <h3>检查/检验结果回流</h3>
            <el-tag effect="plain">{{ currentMedicalTechResults.length }} 条</el-tag>
          </div>
          <el-table :data="currentMedicalTechResults" border stripe size="small">
            <el-table-column label="类型" width="90">
              <template #default="{ row }">{{ medicalTechTypeText(row.taskType) }}</template>
            </el-table-column>
            <el-table-column prop="itemName" label="项目" min-width="150" />
            <el-table-column label="状态" width="130">
              <template #default="{ row }">{{ statusText(row.status) }}</template>
            </el-table-column>
            <el-table-column label="结论" min-width="220" show-overflow-tooltip>
              <template #default="{ row }">{{ resultText(row) || '-' }}</template>
            </el-table-column>
          </el-table>
        </section>

        <section v-if="currentTreatmentResults.length" class="evidence-panel">
          <div class="panel-title">
            <h3>处置结果回流</h3>
            <el-tag effect="plain">{{ currentTreatmentResults.length }} 条</el-tag>
          </div>
          <el-table :data="currentTreatmentResults" border stripe size="small">
            <el-table-column prop="itemName" label="处置项目" min-width="160" />
            <el-table-column label="状态" width="130">
              <template #default="{ row }">{{ statusText(row.status) }}</template>
            </el-table-column>
            <el-table-column prop="executionSummary" label="执行摘要" min-width="220" show-overflow-tooltip />
            <el-table-column prop="completedAt" label="完成时间" min-width="170" />
          </el-table>
        </section>

      <el-empty v-if="!home" description="请先从医生队列接诊或选择一个就诊病例" />

      <template v-else>
        <section class="record-source-guide">
          <div class="source-guide-item is-primary">
            <strong>当前建议</strong>
            <span>{{ workflowHint }}</span>
          </div>
          <div class="source-guide-item">
            <strong>自动带入</strong>
            <span>患者、预问诊、主诉、现病史</span>
          </div>
          <div class="source-guide-item">
            <strong>医生补充</strong>
            <span>查体、诊断、处理意见</span>
          </div>
          <div class="source-guide-item">
            <strong>流程回流</strong>
            <span>检查、处置、费用与发药</span>
          </div>
        </section>

        <el-form label-width="110px" class="record-form">
          <template v-if="!isDiagnosis">
            <el-form-item label="主诉">
              <el-input v-model="form.chiefComplaint" type="textarea" :rows="2" :disabled="recordEditLocked" placeholder="可从患者预问诊主诉自动带入，医生可修改" />
            </el-form-item>
            <el-form-item label="现病史">
              <el-input v-model="form.presentIllness" type="textarea" :rows="3" :disabled="recordEditLocked" placeholder="可从预问诊症状描述/摘要整理生成，医生需核对" />
            </el-form-item>
            <el-form-item label="体格检查">
              <el-input v-model="form.physicalExam" type="textarea" :rows="2" :disabled="recordEditLocked" placeholder="需医生查体后填写，AI 不会凭空生成" />
            </el-form-item>
          </template>
          <el-form-item label="既往史">
            <el-input v-model="form.pastHistory" type="textarea" :rows="2" :disabled="recordEditLocked" placeholder="可从患者预问诊病史带入；无资料时留空" />
          </el-form-item>
          <el-form-item label="检查/检验摘要">
            <el-input v-model="form.auxiliaryExamSummary" type="textarea" :rows="3" :disabled="recordEditLocked" placeholder="检查/检验完成并回流后自动整理；未完成时留空" />
          </el-form-item>
          <el-form-item label="处置摘要">
            <el-input v-model="form.treatmentSummary" type="textarea" :rows="2" :disabled="recordEditLocked" placeholder="处置执行完成后自动整理；未执行时留空" />
          </el-form-item>
          <el-form-item label="诊断编码">
            <el-input v-model="form.diagnosisCode" :disabled="recordEditLocked" />
          </el-form-item>
          <el-form-item label="诊断结果">
            <el-input v-model="form.diagnosisName" :disabled="recordEditLocked" />
          </el-form-item>
          <el-form-item label="病历诊断">
            <el-input v-model="form.diagnosis" type="textarea" :rows="2" :disabled="recordEditLocked" placeholder="生成 AI 建议后仍需医生确认诊断" />
          </el-form-item>
          <el-form-item label="处理意见">
            <el-input v-model="form.treatmentAdvice" type="textarea" :rows="3" :disabled="recordEditLocked" placeholder="由医生结合诊断、医嘱、处方和患者情况填写" />
          </el-form-item>
        </el-form>

        <div class="toolbar record-action-bar">
          <el-button class="record-ai-button" :icon="MagicStick" :loading="recordAction === 'record-draft' || workflow.busy" :disabled="operationDisabled || recordEditLocked" @click="generateMedicalRecordDraft">
            AI 生成病历草稿（回填主表单）
          </el-button>
          <el-button class="record-primary-button" :icon="DocumentChecked" :loading="recordAction === 'save' || workflow.busy" :disabled="operationDisabled || recordEditLocked" @click="save">
            {{ isDiagnosis ? "确诊提交" : "保存初诊" }}
          </el-button>
          <el-button class="record-ai-button" :icon="MagicStick" :loading="recordAction === 'ai-suggestion' || workflow.busy" :disabled="operationDisabled || recordEditLocked" @click="generateAiSuggestion">
            {{ currentAiSuggestionType === "DIAGNOSIS" ? "生成确诊 AI 建议" : "生成 AI 建议" }}
          </el-button>
          <el-tooltip :disabled="!saveConfirmedDisabledReason" :content="saveConfirmedDisabledReason" placement="top">
            <span class="inline-action">
              <el-button
                class="record-soft-button"
                :icon="DocumentChecked"
                :loading="recordAction === 'record-save' || workflow.busy"
                :disabled="operationDisabled || Boolean(saveConfirmedDisabledReason)"
                @click="saveConfirmedRecord"
              >
                保存完整病历
              </el-button>
            </span>
          </el-tooltip>
          <el-tooltip :disabled="!integrityDisabledReason" :content="integrityDisabledReason" placement="top">
            <span class="inline-action">
              <el-button
                class="record-soft-button"
                :icon="Lock"
                :loading="integrityLoading"
                :disabled="Boolean(integrityDisabledReason)"
                @click="verifyIntegrity"
              >
                MD5 完整性校验
              </el-button>
            </span>
          </el-tooltip>
          <el-tooltip :disabled="!clinicalGraphDisabledReason" :content="clinicalGraphDisabledReason" placement="top">
            <span class="inline-action">
              <el-button
                class="record-soft-button"
                :icon="Connection"
                :loading="graphLoading"
                :disabled="Boolean(clinicalGraphDisabledReason)"
                @click="openClinicalGraph"
              >
                临床推理图谱 & ICD-10
              </el-button>
            </span>
          </el-tooltip>
          <el-button class="record-soft-button" :icon="Search" :loading="recordAction === 'archive-check' || workflow.busy" :disabled="operationDisabled" @click="checkArchive">
            归档材料检查
          </el-button>
          <el-tooltip :disabled="!archiveDisabledReason" :content="archiveDisabledReason" placement="top">
            <span class="inline-action">
              <el-button
                class="record-danger-button"
                :icon="DocumentChecked"
                :loading="recordAction === 'archive' || workflow.busy"
                :disabled="operationDisabled || !archiveReady"
                @click="archive"
              >
                确认归档
              </el-button>
            </span>
          </el-tooltip>
          <el-button class="record-soft-button" :icon="Refresh" :disabled="operationDisabled || recordEditLocked" @click="clear">清空</el-button>
        </div>

        <el-alert
          v-if="integrityResult"
          class="terminal-alert"
          :type="integrityResult.verified ? 'success' : 'error'"
          :closable="false"
          :title="integrityResult.verified ? 'MD5 完整性校验通过 · 完整未篡改' : 'MD5 完整性校验未通过'"
          :description="`算法：${integrityResult.digestAlgorithm || '-'} · 摘要：${integrityResult.contentDigest || '-'} · 校验时间：${integrityResult.checkedAt || '-'}`"
        />
        <el-alert
          v-if="integrityError"
          class="terminal-alert"
          type="error"
          :closable="false"
          :title="integrityError"
        />

        <el-divider />

        <section v-if="draft && !recordConfirmed" class="ai-panel">
          <div class="section-head">
            <h3>AI 病历草稿</h3>
            <div class="tag-row">
              <el-tag :type="draft.status === 'READY' ? 'success' : 'warning'">{{ draftStatusText(draft.status) }}</el-tag>
              <el-tag :type="draft.ragHit ? 'success' : 'info'">{{ ragStatusText(draft.ragHit) }}</el-tag>
              <el-tag v-if="draft.aiDegraded" type="danger">AI 已降级</el-tag>
            </div>
          </div>
          <el-alert
            class="terminal-alert"
            type="warning"
            :closable="false"
            title="AI 草稿已回填到上方表单。空白字段表示当前流程尚无可靠数据，需要医生补充或先完成检查、处置、确诊等业务步骤。"
          />
          <el-collapse class="ai-evidence-collapse">
            <el-collapse-item title="技术证据" name="draft-evidence">
              <el-descriptions :column="4" border class="summary-grid">
                <el-descriptions-item label="草稿ID">{{ draft.id }}</el-descriptions-item>
                <el-descriptions-item label="草稿号">{{ draft.draftNo }}</el-descriptions-item>
                <el-descriptions-item label="AI记录">{{ draft.aiRecordId || '-' }}</el-descriptions-item>
                <el-descriptions-item label="流式会话">{{ draft.aiStreamSessionId || '-' }}</el-descriptions-item>
                <el-descriptions-item label="生成时间">{{ draft.finalWrittenAt || '-' }}</el-descriptions-item>
                <el-descriptions-item label="版本">{{ draft.version }}</el-descriptions-item>
              </el-descriptions>
            </el-collapse-item>
          </el-collapse>
        </section>

        <section v-if="currentRecord" class="ai-panel">
          <div class="section-head">
            <h3>正式病历</h3>
            <el-button size="small" plain @click="openRecord(currentRecord)">查看详情</el-button>
          </div>
          <el-descriptions :column="4" border class="summary-grid">
            <el-descriptions-item label="病历号">{{ currentRecord.recordNo }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ statusText(currentRecord.status) }}</el-descriptions-item>
            <el-descriptions-item label="确认时间">{{ currentRecord.confirmedAt || '-' }}</el-descriptions-item>
            <el-descriptions-item label="诊断" :span="2">{{ currentRecord.diagnosis || '-' }}</el-descriptions-item>
          </el-descriptions>
        </section>

        <section v-if="archiveCheck" class="ai-panel">
          <div class="section-head">
            <h3>归档材料检查</h3>
            <el-tag :type="archiveCheck.status === 'ARCHIVED' ? 'success' : archiveBlocking.length ? 'danger' : 'warning'">{{ archiveStatusText(archiveCheck.status) }}</el-tag>
          </div>
          <el-descriptions :column="4" border class="summary-grid">
            <el-descriptions-item label="归档号">{{ archiveCheck.archiveNo }}</el-descriptions-item>
            <el-descriptions-item label="阻断项">{{ archiveBlocking.length }}</el-descriptions-item>
            <el-descriptions-item label="警告项">{{ archiveWarnings.length }}</el-descriptions-item>
            <el-descriptions-item label="归档时间">{{ archiveCheck.archivedAt || '-' }}</el-descriptions-item>
          </el-descriptions>
          <div v-if="archiveBlocking.length || archiveWarnings.length" class="issue-list">
            <el-alert
              v-for="item in [...archiveBlocking, ...archiveWarnings]"
              :key="`${item.severity}-${item.code}`"
              :type="item.severity === 'BLOCKING' ? 'error' : 'warning'"
              :closable="false"
              :title="`${item.code}：${item.message}`"
            />
          </div>
        </section>

        <el-table :data="displayDiagnoses" empty-text="暂无有效诊断记录">
          <el-table-column prop="diagnosisCode" label="编码" width="140" />
          <el-table-column prop="diagnosisName" label="诊断" />
          <el-table-column prop="primaryDiagnosis" label="主诊断" width="100">
            <template #default="{ row }">{{ row.primaryDiagnosis ? "是" : "否" }}</template>
          </el-table-column>
        </el-table>

        <el-table :data="home.medicalOrders" empty-text="暂无医嘱记录" class="data-table">
          <el-table-column label="类型" width="140">
            <template #default="{ row }">{{ orderTypeText(row.orderType) }}</template>
          </el-table-column>
          <el-table-column prop="itemName" label="项目" />
          <el-table-column prop="quantity" label="数量" width="90" />
          <el-table-column label="收费状态" width="140">
            <template #default="{ row }">{{ row.chargeBillId ? "已生成收费" : "待生成收费" }}</template>
          </el-table-column>
        </el-table>

        <section v-if="latestAiSuggestion" class="ai-panel">
          <div class="section-head">
            <h3>最新 AI 建议</h3>
            <div class="tag-row">
              <el-tag :type="latestAiSuggestion.status === 'ACCEPTED' ? 'success' : 'warning'">{{ aiStatusText(latestAiSuggestion.status) }}</el-tag>
              <el-tag effect="plain">{{ suggestionTypeText(latestAiSuggestion.suggestionType) }}</el-tag>
              <el-tag :type="ragTagType(latestAiContent.ragHit)">{{ ragStatusText(latestAiContent.ragHit) }}</el-tag>
            </div>
          </div>

          <el-collapse
            v-if="Array.isArray(latestAiResult?.ragEvidences) && latestAiResult.ragEvidences.length"
            class="ai-evidence-collapse"
            style="margin-bottom: 12px"
          >
            <el-collapse-item :title="`参考临床依据（${latestAiResult.ragEvidences.length} 条）`" name="clinical-rag-evidences">
              <div
                v-for="(ev, idx) in latestAiResult.ragEvidences"
                :key="ev.chunkId ?? idx"
                style="padding: 8px 10px; margin-bottom: 8px; border-radius: 8px; background: #f8fafc; border: 1px solid #dbe4ee"
              >
                <div style="font-weight: 600; color: #0f172a; margin-bottom: 4px">
                  {{ ev.documentTitle || `知识片段 #${ev.chunkId ?? Number(idx) + 1}` }}
                </div>
                <div style="font-size: 13px; line-height: 1.55; color: #334155; white-space: pre-wrap">
                  {{ ev.content || "-" }}
                </div>
              </div>
            </el-collapse-item>
          </el-collapse>

          <div v-if="latestAiSuggestion.suggestionType === 'DIAGNOSIS' && (diagnosisSuggestionSummary.diagnosisName || diagnosisSuggestionSummary.treatmentAdvice || diagnosisSuggestionSummary.basis)" class="ai-readable-grid">
            <div v-if="diagnosisSuggestionSummary.diagnosisName" class="ai-readable-card">
              <span>建议诊断</span>
              <strong>{{ diagnosisSuggestionSummary.diagnosisName }}</strong>
              <p v-if="diagnosisSuggestionSummary.diagnosisCode">诊断编码：{{ diagnosisSuggestionSummary.diagnosisCode }}</p>
            </div>

            <div v-if="diagnosisSuggestionSummary.basis || diagnosisSuggestionSummary.diagnosis" class="ai-readable-card">
              <span>诊断依据</span>
              <strong>{{ diagnosisSuggestionSummary.basis || diagnosisSuggestionSummary.diagnosis }}</strong>
            </div>

            <div v-if="diagnosisSuggestionSummary.treatmentAdvice" class="ai-readable-card is-wide">
              <span>处理意见草稿</span>
              <p>{{ diagnosisSuggestionSummary.treatmentAdvice }}</p>
            </div>

            <div v-if="diagnosisSuggestionSummary.risks.length" class="ai-readable-card is-wide">
              <span>复核提醒</span>
              <p v-for="item in diagnosisSuggestionSummary.risks" :key="item">{{ item }}</p>
            </div>
          </div>

          <div v-else-if="hasReadableAiSuggestion" class="ai-readable-grid">
            <div v-if="aiSuggestionSummary.diagnosisReferences.length || aiSuggestionSummary.diagnosticBasis" class="ai-readable-card">
              <span>辅助判断</span>
              <strong>{{ aiSuggestionSummary.diagnosisReferences.join("、") || "需结合问诊继续判断" }}</strong>
              <p v-if="aiSuggestionSummary.diagnosticBasis">{{ aiSuggestionSummary.diagnosticBasis }}</p>
            </div>

            <div v-if="aiSuggestionSummary.examSuggestions.length" class="ai-readable-card">
              <span>检查建议</span>
              <ul>
                <li v-for="item in aiSuggestionSummary.examSuggestions" :key="`exam-${item.title}-${item.reason}`">
                  <strong>{{ item.title }}</strong>
                  <p v-if="item.reason">{{ item.reason }}</p>
                </li>
              </ul>
            </div>

            <div v-if="aiSuggestionSummary.labSuggestions.length" class="ai-readable-card">
              <span>检验建议</span>
              <ul>
                <li v-for="item in aiSuggestionSummary.labSuggestions" :key="`lab-${item.title}-${item.reason}`">
                  <strong>{{ item.title }}</strong>
                  <p v-if="item.reason">{{ item.reason }}</p>
                </li>
              </ul>
            </div>

            <div v-if="aiSuggestionSummary.treatmentSuggestions.length" class="ai-readable-card">
              <span>处置建议</span>
              <ul>
                <li v-for="item in aiSuggestionSummary.treatmentSuggestions" :key="`treatment-${item.title}-${item.reason}`">
                  <strong>{{ item.title }}</strong>
                  <p v-if="item.reason">{{ item.reason }}</p>
                </li>
              </ul>
            </div>

            <div v-if="aiSuggestionSummary.billingNote || aiSuggestionSummary.overMedicalNote || aiSuggestionSummary.safetyWarnings.length" class="ai-readable-card is-wide">
              <span>医生复核提醒</span>
              <p v-if="aiSuggestionSummary.billingNote">{{ aiSuggestionSummary.billingNote }}</p>
              <p v-if="aiSuggestionSummary.overMedicalNote">{{ aiSuggestionSummary.overMedicalNote }}</p>
              <p v-for="item in aiSuggestionSummary.safetyWarnings" :key="item">{{ item }}</p>
            </div>
          </div>

          <el-empty v-else description="AI 已返回结果，但未解析出可展示的结构化建议，请查看技术证据。" />

          <el-collapse class="ai-evidence-collapse">
            <el-collapse-item title="生成记录" name="evidence">
              <el-descriptions :column="4" border class="summary-grid">
                <el-descriptions-item label="草稿ID">{{ latestAiSuggestion.id }}</el-descriptions-item>
                <el-descriptions-item label="生成方式">AI 正常生成</el-descriptions-item>
                <el-descriptions-item label="AI记录">{{ latestAiContent.aiRecordNo || latestAiContent.aiRecordId || '-' }}</el-descriptions-item>
                <el-descriptions-item label="调用结果">成功</el-descriptions-item>
              </el-descriptions>
            </el-collapse-item>
          </el-collapse>
        </section>

        <section v-if="latestMedicalOrderSuggestion && currentAiSuggestionType === 'MEDICAL_ORDER'" class="ai-panel">
          <div class="section-head">
            <h3>AI 医嘱建议（检查/检验/处置）</h3>
            <el-tag type="warning">需医生复核确认</el-tag>
          </div>
          <el-table :data="orderSuggestions" empty-text="AI 暂未返回可带入的检查、检验或处置项目">
            <el-table-column label="类别" width="130">
              <template #default="{ row }">{{ orderTypeText(row.orderType) }}</template>
            </el-table-column>
            <el-table-column prop="itemName" label="建议项目" min-width="180" />
            <el-table-column prop="reason" label="推荐依据" min-width="220" />
            <el-table-column label="操作" width="150">
              <template #default="{ row }">
                <el-button class="record-table-action" size="small" @click="applySuggestionToOrder(row)">带入{{ orderTypeText(row.orderType) }}申请</el-button>
              </template>
            </el-table-column>
          </el-table>
        </section>
      </template>
    </section>

    <section v-if="!loading && !loadError" class="surface section">
      <div class="section-head">
        <h2 class="section-title">病历列表与详情</h2>
        <div class="search-bar">
          <el-input v-model="recordQuery" clearable placeholder="患者ID或姓名" />
          <el-button class="record-soft-button" :icon="Search" :loading="recordAction === 'record-search' || workflow.busy" @click="searchRecords">查询</el-button>
        </div>
      </div>
      <el-table :data="workflow.medicalRecords" empty-text="暂无正式病历">
        <el-table-column prop="recordNo" label="病历号" min-width="170" />
        <el-table-column prop="patientName" label="患者" width="140" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">{{ statusText(row.status) }}</template>
        </el-table-column>
        <el-table-column prop="chiefComplaint" label="主诉" min-width="180" />
        <el-table-column prop="diagnosis" label="诊断" min-width="180" />
        <el-table-column label="操作" width="110">
          <template #default="{ row }">
            <el-button size="small" plain @click="openRecord(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section v-if="!loading && !loadError && archived && workflow.archive?.visitCaseId === workflow.visitCase?.id" class="surface section">
      <h2 class="section-title">归档结果</h2>
      <el-descriptions :column="4" border>
        <el-descriptions-item label="病历号">{{ currentRecord?.recordNo || '-' }}</el-descriptions-item>
        <el-descriptions-item label="归档号">{{ workflow.archive.archiveNo || '-' }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ archiveStatusText(workflow.archive.status) }}</el-descriptions-item>
        <el-descriptions-item label="就诊号">{{ workflow.visitCase?.visitNo }}</el-descriptions-item>
      </el-descriptions>
    </section>

    <el-drawer v-model="recordDetailVisible" size="64%" title="电子病历详情">
      <div v-if="selectedRecord" class="record-detail">
        <el-descriptions :column="3" border>
          <el-descriptions-item label="病历号">{{ selectedRecord.recordNo }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ statusText(selectedRecord.status) }}</el-descriptions-item>
          <el-descriptions-item label="患者">{{ selectedRecord.patientName }}</el-descriptions-item>
          <el-descriptions-item label="确认时间">{{ selectedRecord.confirmedAt || '-' }}</el-descriptions-item>
        </el-descriptions>
        <el-descriptions :column="1" border class="summary-grid">
          <el-descriptions-item v-for="field in recordFields" :key="field.key" :label="field.label">
            {{ selectedRecord[field.key] || '-' }}
          </el-descriptions-item>
        </el-descriptions>
      </div>
    </el-drawer>

    <ClinicalKnowledgeGraphDrawer
      v-model="graphVisible"
      :graph="graphResult"
      :loading="graphLoading"
      :error="graphError"
    />
  </div>
</template>

<style scoped>
.section-head {
  align-items: center;
  display: flex;
  justify-content: space-between;
  gap: 12px;
}

.summary-grid,
.record-form,
.data-table,
.terminal-alert {
  margin-top: 16px;
}

.summary-grid {
  overflow: hidden;
  border-radius: 18px;
}

.summary-grid :deep(.el-descriptions__body) {
  border-radius: 18px;
  background: #fbfcfd;
}

.summary-grid :deep(.el-descriptions__cell) {
  border-color: rgba(226, 232, 240, 0.68) !important;
}

.summary-grid :deep(.el-descriptions__label) {
  background: #f6f8fa !important;
  color: #6e7f8d;
  font-size: 13px;
  font-weight: 800;
}

.summary-grid :deep(.el-descriptions__content) {
  background: rgba(255, 255, 255, 0.92) !important;
  color: #1d1d1f;
  font-weight: 700;
}

.preconsult-card {
  margin-top: 18px;
  padding: 18px;
  border: 1px solid rgba(226, 232, 240, 0.78);
  border-radius: 22px;
  background:
    radial-gradient(circle at 92% 8%, rgba(47, 155, 124, 0.09), transparent 28%),
    linear-gradient(135deg, rgba(255, 255, 255, 0.98), rgba(248, 252, 255, 0.96));
  box-shadow: 0 16px 36px rgba(15, 23, 42, 0.045);
}

.preconsult-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}

.preconsult-head > div:nth-child(2) {
  min-width: 0;
  flex: 1;
}

.preconsult-head span,
.preconsult-item span,
.source-guide-item strong {
  display: block;
  color: #7a8792;
  font-size: 12px;
  font-weight: 800;
  letter-spacing: 0;
}

.preconsult-head strong {
  display: block;
  margin-top: 4px;
  color: #1d1d1f;
  font-size: 18px;
  font-weight: 850;
  line-height: 1.2;
}

.preconsult-mark {
  display: grid;
  place-items: center;
  width: 42px;
  height: 42px;
  flex: 0 0 auto;
  border-radius: 16px;
  background:
    linear-gradient(#ffffff, #ffffff) padding-box,
    linear-gradient(135deg, rgba(0, 122, 255, 0.42), rgba(48, 209, 88, 0.36), rgba(255, 159, 10, 0.28)) border-box;
  border: 1px solid transparent;
  color: #1f7aa8;
  font-size: 13px;
  font-weight: 900;
  box-shadow: 0 10px 22px rgba(31, 122, 168, 0.08);
}

.preconsult-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.preconsult-item {
  min-width: 0;
  padding: 14px;
  border-radius: 16px;
  background: rgba(245, 247, 250, 0.78);
}

.preconsult-item.is-wide {
  grid-column: 1 / -1;
  background: rgba(255, 255, 255, 0.82);
}

.preconsult-item strong {
  display: block;
  margin-top: 7px;
  overflow: hidden;
  color: #1f2937;
  font-size: 15px;
  font-weight: 800;
  line-height: 1.5;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.preconsult-item p {
  margin: 8px 0 0;
  color: #304050;
  font-size: 15px;
  font-weight: 650;
  line-height: 1.72;
}

.record-source-guide {
  display: grid;
  grid-template-columns: minmax(260px, 1.35fr) repeat(3, minmax(150px, 0.75fr));
  gap: 10px;
  margin-top: 18px;
}

.source-guide-item {
  min-width: 0;
  padding: 14px 16px;
  border: 1px solid rgba(226, 232, 240, 0.72);
  border-radius: 18px;
  background: #f7f9fb;
}

.source-guide-item.is-primary {
  background:
    linear-gradient(135deg, rgba(31, 122, 168, 0.09), rgba(47, 155, 124, 0.08)),
    #ffffff;
  box-shadow: 0 12px 26px rgba(31, 122, 168, 0.06);
}

.source-guide-item span {
  display: block;
  margin-top: 7px;
  color: #314354;
  font-size: 13px;
  font-weight: 650;
  line-height: 1.56;
}

.ai-panel {
  border-top: 1px solid var(--line);
  margin-top: 18px;
  padding-top: 16px;
}

.ai-panel h3 {
  font-size: 16px;
  letter-spacing: 0;
  margin: 0;
}

.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 16px;
}

.record-action-bar {
  align-items: center;
  display: grid;
  gap: 8px;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  padding-top: 2px;
}

.record-action-bar :deep(.el-button),
.record-action-bar .inline-action {
  width: 100%;
}

.record-action-bar :deep(.el-button) {
  justify-content: center;
  padding-inline: 10px;
}

.record-action-bar :deep(.el-button),
.search-bar :deep(.el-button.record-soft-button),
.record-table-action {
  margin-left: 0;
  border: none;
  border-radius: 999px;
  font-weight: 700;
  transition: transform 0.18s ease, box-shadow 0.18s ease, background 0.18s ease, color 0.18s ease;
}

.record-action-bar :deep(.el-button:active),
.search-bar :deep(.el-button.record-soft-button:active),
.record-table-action:active {
  transform: scale(0.98);
}

.record-primary-button {
  height: 46px;
  padding: 0 18px;
  background: #1d1d1f;
  color: #ffffff;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.18), 0 12px 26px rgba(29, 29, 31, 0.16);
}

.record-primary-button:hover,
.record-primary-button:focus {
  background: #007aff;
  color: #ffffff;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.2), 0 14px 28px rgba(0, 122, 255, 0.22);
}

.record-ai-button {
  height: 44px;
  padding: 0 16px;
  background:
    linear-gradient(#ffffff, #ffffff) padding-box,
    linear-gradient(110deg, rgba(0, 122, 255, 0.34), rgba(191, 90, 242, 0.26), rgba(255, 159, 10, 0.24), rgba(48, 209, 88, 0.24)) border-box;
  border: 1px solid transparent !important;
  color: #1d1d1f;
  box-shadow: 0 10px 24px rgba(0, 122, 255, 0.08);
}

.record-ai-button:hover,
.record-ai-button:focus {
  background:
    linear-gradient(#f8fbff, #f8fbff) padding-box,
    linear-gradient(110deg, rgba(0, 122, 255, 0.48), rgba(191, 90, 242, 0.36), rgba(255, 159, 10, 0.32), rgba(48, 209, 88, 0.3)) border-box;
  color: #007aff;
  box-shadow: 0 12px 28px rgba(0, 122, 255, 0.12);
}

.record-soft-button,
.search-bar :deep(.record-soft-button) {
  height: 44px;
  padding: 0 14px;
  background: #f5f5f7;
  color: #1d1d1f;
  box-shadow: none;
}

.record-soft-button:hover,
.record-soft-button:focus,
.search-bar :deep(.record-soft-button:hover),
.search-bar :deep(.record-soft-button:focus) {
  background: #ffffff;
  color: #007aff;
  box-shadow: 0 8px 20px rgba(0, 0, 0, 0.055);
}

.record-danger-button {
  height: 44px;
  padding: 0 14px;
  background: rgba(255, 59, 48, 0.08);
  color: #b42318;
  box-shadow: none;
}

.record-danger-button:hover,
.record-danger-button:focus {
  background: rgba(255, 59, 48, 0.14);
  color: #b42318;
  box-shadow: 0 8px 20px rgba(255, 59, 48, 0.1);
}

.record-table-action {
  background: rgba(0, 122, 255, 0.1);
  color: #007aff;
  box-shadow: none;
}

.record-table-action:hover,
.record-table-action:focus {
  background: #007aff;
  color: #ffffff;
  box-shadow: 0 9px 20px rgba(0, 122, 255, 0.18);
}

.tag-row,
.search-bar {
  align-items: center;
  display: flex;
  gap: 8px;
}

.ai-readable-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  margin-top: 14px;
}

.ai-readable-card {
  min-height: 118px;
  padding: 16px;
  border: 1px solid rgba(229, 234, 242, 0.92);
  border-radius: 14px;
  background: #ffffff;
}

.ai-readable-card.is-wide {
  grid-column: 1 / -1;
}

.ai-readable-card > span {
  display: block;
  margin-bottom: 10px;
  color: #6b7280;
  font-size: 13px;
  font-weight: 800;
}

.ai-readable-card > strong,
.ai-readable-card li strong {
  color: #1f2937;
  font-size: 15px;
  line-height: 1.6;
}

.ai-readable-card p {
  margin: 8px 0 0;
  color: #4b5563;
  font-size: 14px;
  line-height: 1.7;
}

.ai-readable-card ul {
  display: grid;
  gap: 10px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.ai-readable-card li {
  padding-left: 10px;
  border-left: 3px solid rgba(0, 122, 255, 0.28);
}

.ai-evidence-collapse {
  margin-top: 12px;
  border-top: 1px solid var(--line);
  border-bottom: none;
}

.ai-evidence-collapse :deep(.el-collapse-item__header) {
  color: #6b7280;
  font-weight: 800;
}

.inline-action {
  display: inline-flex;
}

.search-bar {
  min-width: 320px;
}

.issue-list {
  display: grid;
  gap: 8px;
  margin-top: 12px;
}

.record-detail {
  display: grid;
  gap: 16px;
}

@media (max-width: 900px) {
  .preconsult-grid,
  .record-source-guide,
  .record-action-bar {
    grid-template-columns: 1fr;
  }

  .ai-readable-grid {
    grid-template-columns: 1fr;
  }
}
</style>
