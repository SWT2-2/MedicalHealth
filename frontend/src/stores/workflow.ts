import { defineStore } from "pinia";
import dayjs from "dayjs";
import { ElMessage, ElMessageBox } from "element-plus";
import {
  aiApi,
  billingApi,
  catalogApi,
  medicalRecordApi,
  medicalTechApi,
  outpatientApi,
  patientApi,
  pharmacyApi,
  prescriptionApi,
  registrationApi,
  treatmentApi
} from "../api/services";
import type {
  ChargeBill,
  DispenseOrder,
  InvoiceRecord,
  MedicalItem,
  MedicalOrderDraft,
  MedicalRecordHome,
  MedicalRecordReadback,
  FormalMedicalRecord,
  MedicalTask,
  MedicineItem,
  PatientDraft,
  PrescriptionAiReviewResponse,
  PrescriptionItemDraft,
  PrescriptionRecord,
  QueueTicket,
  RegistrationRecord,
  ScheduleItem,
  TreatmentTask,
  VisitOverview,
  VisitCase
} from "../types";
import { demoResidentIdCard, isValidResidentIdCard, normalizeResidentIdCard } from "../utils/idCard";
import { useHospitalNavigation } from "../components/navigation/useHospitalNavigation";
import { clearLiveCompanionSnapshot } from "../components/navigation/companionSnapshot";

function defaultPatient(): PatientDraft {
  const suffix = String((Date.now() + Math.floor(Math.random() * 1000000)) % 1000000).padStart(6, "0");
  const phone = `13924${suffix}`;
  return {
    realName: `现场患者${suffix}`,
    phone,
    gender: "MALE",
    birthDate: "1990-01-01",
    age: 36,
    idDocumentType: "ID_CARD",
    idDocumentNo: demoResidentIdCard(phone),
    address: "沈阳市和平区智慧云医院门诊",
    recordNo: `MR${dayjs().format("HHmmss")}`
  };
}

interface WorkflowState {
  patient: PatientDraft;
  patientToken: string;
  triage: any;
  patientStreamText: string;
  patientStreamStatus: string;
  triageFallbackNotice: string;
  triageStreamSessionNo: string;
  patientPreConsultation?: any;
  schedules: ScheduleItem[];
  selectedSchedule?: ScheduleItem;
  registrations: RegistrationRecord[];
  registration?: RegistrationRecord;
  queue: QueueTicket[];
  queueTicket?: QueueTicket;
  visitCase?: VisitCase;
  visitRevision: number;
  recordHome?: MedicalRecordHome;
  medicalItems: MedicalItem[];
  medicines: MedicineItem[];
  bills: ChargeBill[];
  invoices: InvoiceRecord[];
  orders: any[];
  examTasks: MedicalTask[];
  labTasks: MedicalTask[];
  treatmentTasks: TreatmentTask[];
  prescription?: PrescriptionRecord;
  prescriptionAiReview?: PrescriptionAiReviewResponse;
  prescriptions: PrescriptionRecord[];
  dispenseOrders: DispenseOrder[];
  medicalRecords: any[];
  medicalRecordDraft?: any;
  archiveCheck?: any;
  visitOverviews: VisitOverview[];
  patientProfile?: any;
  record?: any;
  archive?: any;
  aiRecords: any[];
  promptTemplates: any[];
  knowledgeDocs: any[];
  busy: boolean;
}

function compactStrings(value: unknown): string[] {
  if (!value) return [];
  if (Array.isArray(value)) {
    return value
      .map((item) => {
        if (typeof item === "string") return item;
        if (item && typeof item === "object") {
          const row = item as Record<string, unknown>;
          return String(row.doctorName || row.name || row.summary || row.reason || row.title || "").trim();
        }
        return String(item || "").trim();
      })
      .filter(Boolean);
  }
  return String(value)
    .split(/[，,；;、\n]/)
    .map((item) => item.trim())
    .filter(Boolean);
}

function recommendedDoctorNames(triage: any): string[] {
  return compactStrings(triage?.recommendedDoctors || triage?.recommendedDoctor || triage?.doctorName || triage?.doctors);
}

function recommendedDoctorProfileIds(triage: any): number[] {
  const doctors = Array.isArray(triage?.recommendedDoctors) ? triage.recommendedDoctors : [];
  return doctors
    .map((doctor: any) => Number(doctor?.doctorProfileId || doctor?.id || 0))
    .filter((id: number) => Number.isFinite(id) && id > 0);
}

function rankSchedule(item: ScheduleItem, triage: any) {
  const departmentId = Number(triage?.departmentId || triage?.recommendedDepartmentId || 0);
  const departmentName = String(triage?.departmentName || triage?.department || triage?.recommendedDepartment || "");
  const doctorNames = recommendedDoctorNames(triage);
  const doctorProfileIds = recommendedDoctorProfileIds(triage);
  const departmentMatched = Boolean(
    (departmentId && item.departmentId === departmentId)
    || (departmentName && item.departmentName.includes(departmentName))
  );
  const doctorMatched = doctorNames.some((name) => item.doctorName.includes(name) || name.includes(item.doctorName));
  const doctorProfileMatched = doctorProfileIds.includes(Number(item.doctorProfileId));
  if (doctorProfileMatched) return 0;
  if (departmentMatched && doctorMatched) return 0;
  if (departmentMatched) return 2;
  if (doctorMatched) return 3;
  return 4;
}

function compareSchedules(left: ScheduleItem, right: ScheduleItem, triage: any) {
  const rankDelta = rankSchedule(left, triage) - rankSchedule(right, triage);
  if (rankDelta !== 0) return rankDelta;
  const dateDelta = `${left.scheduleDate}-${left.timeSlot}`.localeCompare(`${right.scheduleDate}-${right.timeSlot}`);
  if (dateDelta !== 0) return dateDelta;
  return String(left.doctorName || "").localeCompare(String(right.doctorName || ""), "zh-Hans-CN");
}

function withRecommendationReason(item: ScheduleItem, triage: any): ScheduleItem {
  const departmentId = Number(triage?.departmentId || triage?.recommendedDepartmentId || 0);
  const departmentName = String(triage?.departmentName || triage?.department || triage?.recommendedDepartment || "");
  const doctorNames = recommendedDoctorNames(triage);
  const reasons: string[] = [];
  if ((departmentId && item.departmentId === departmentId) || (departmentName && item.departmentName.includes(departmentName))) {
    reasons.push("匹配分诊推荐科室");
  }
  if (doctorNames.some((name) => item.doctorName.includes(name) || name.includes(item.doctorName))) {
    reasons.push("匹配推荐医生");
  }
  return {
    ...item,
    recommendationReason: reasons.join("，") || "同科室或近期可挂号排班"
  };
}

function isPaidBill(bill: ChargeBill) {
  return bill.status === "PAID" || bill.status === "SETTLED" || bill.status === "REFUNDED";
}

function isTerminalTaskStatus(status?: string) {
  const normalized = String(status || "").toUpperCase();
  return ["COMPLETED", "FINISHED", "REPORTED", "FINAL_RESULT", "DONE"].some((item) => normalized.includes(item));
}

function isDispensedStatus(status?: string) {
  const normalized = String(status || "").toUpperCase();
  return normalized === "DISPENSED" || normalized === "COMPLETED";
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

function taskStatusText(status?: string) {
  const map: Record<string, string> = {
    CREATED: "已创建",
    SAMPLE_COLLECTED: "已采样",
    ACCEPTED: "已接收",
    IN_PROGRESS: "执行中",
    COMPLETED: "执行完成",
    FINAL_RESULT: "结果已回流",
    FINAL_RESULT_CONFIRMED: "结果已确认",
    REPORTED: "报告已出",
    FINISHED: "已完成"
  };
  return map[String(status || "").toUpperCase()] || status || "";
}

function dispenseStatusText(status?: string) {
  const map: Record<string, string> = {
    WAITING: "待备药",
    PREPARING: "备药中",
    PREPARED: "已备药",
    DISPENSED: "已发药",
    RETURN_REQUESTED: "退药申请中",
    RETURNED: "已退药",
    CANCELLED: "已取消"
  };
  return map[String(status || "").toUpperCase()] || status || "";
}

function medicalTechTypeText(taskType?: string) {
  const map: Record<string, string> = {
    EXAMINATION: "检查",
    LAB_TEST: "检验"
  };
  return map[String(taskType || "").toUpperCase()] || "医技";
}

function medicalTechResultSummary(tasks: MedicalTask[]) {
  return tasks
    .map((task) => {
      const result = task.finalResult;
      const content = clinicalText(result?.conclusion, result?.resultContent, task.executionSummary);
      if (!content && !task.itemName) return "";
      return [
        `${medicalTechTypeText(task.taskType)}：${task.itemName || "未命名项目"}`,
        taskStatusText(task.status),
        content
      ].filter(Boolean).join("，");
    })
    .filter(Boolean)
    .join("；");
}

function treatmentResultSummary(tasks: TreatmentTask[]) {
  return tasks
    .filter((task) => String(task.status || "").toUpperCase() === "COMPLETED")
    .map((task) => {
      const content = clinicalText(task.executionSummary);
      if (!content) return "";
      return [
        `处置：${task.itemName || "未命名项目"}`,
        content
      ].filter(Boolean).join("，");
    })
    .filter(Boolean)
    .join("；");
}

function isTimeoutError(error: unknown) {
  const message = error instanceof Error ? error.message : String(error || "");
  return /timeout|ECONNABORTED|exceeded/i.test(message);
}

function isSuccessfulAiSuggestionDraft(draft: any, suggestionType?: "DIAGNOSIS" | "MEDICAL_ORDER") {
  if (!draft || (suggestionType && draft.suggestionType !== suggestionType)) return false;
  const parsed = tryParseJsonObject(draft.contentJson) || {};
  const source = String(draft.source || "").toUpperCase();
  const status = String(parsed.status || "").toUpperCase();
  const mode = String(parsed.mode || "").toUpperCase();
  const promptVersion = String(parsed.promptVersion || "");
  const raw = String(draft.contentJson || "");
  if (source === "FALLBACK" || mode === "FALLBACK" || mode === "DEGRADED" || status === "FALLBACK" || status === "DEGRADED") {
    return false;
  }
  if (/fallback|degraded|AIR-FALLBACK/i.test(`${promptVersion} ${raw}`)) {
    return false;
  }
  return ["SUCCEEDED", "SUCCESS", "COMPLETED"].includes(status) || Boolean(parsed.result && Object.keys(parsed.result).length);
}

function registrationFromTicket(ticket: QueueTicket, fallback?: Partial<RegistrationRecord>): RegistrationRecord | undefined {
  const registrationId = Number(ticket.registrationId || fallback?.id || 0);
  if (!registrationId) return undefined;
  const patientId = Number(ticket.patientId || fallback?.patientId || 0);
  const departmentId = Number(ticket.departmentId || fallback?.departmentId || 0);
  const doctorProfileId = Number(ticket.doctorProfileId || fallback?.doctorProfileId || 0);
  return {
    id: registrationId,
    registrationNo: ticket.registrationNo || fallback?.registrationNo || `REG-${registrationId}`,
    patientId,
    preConsultationSessionId: fallback?.preConsultationSessionId,
    scheduleId: fallback?.scheduleId || 0,
    departmentId,
    departmentName: ticket.departmentName || ticket.department || fallback?.departmentName || "-",
    doctorProfileId,
    doctorStaffId: Number(ticket.doctorStaffId || fallback?.doctorStaffId || 0),
    doctorName: ticket.doctorName || fallback?.doctorName || "-",
    doctorTitle: ticket.doctorTitle || fallback?.doctorTitle || "",
    appointmentDate: ticket.appointmentDate || fallback?.appointmentDate || dayjs().format("YYYY-MM-DD"),
    timeSlot: ticket.timeSlot || fallback?.timeSlot || "",
    registrationFee: Number(ticket.registrationFee ?? fallback?.registrationFee ?? 0),
    status: ticket.status === "IN_CONSULTATION" ? "IN_CONSULTATION" : fallback?.status || ticket.status,
    paymentStatus: ticket.paymentStatus || fallback?.paymentStatus || "PAID",
    chargeBillId: fallback?.chargeBillId,
    queueTicketId: Number(ticket.id)
  };
}

function registrationFromVisitCase(visitCase: VisitCase, fallback?: Partial<RegistrationRecord>): RegistrationRecord {
  return {
    id: visitCase.registrationId,
    registrationNo: fallback?.registrationNo || `REG-${visitCase.registrationId}`,
    patientId: visitCase.patientId,
    preConsultationSessionId: fallback?.preConsultationSessionId,
    scheduleId: fallback?.scheduleId || 0,
    departmentId: visitCase.departmentId,
    departmentName: visitCase.departmentName,
    doctorProfileId: visitCase.doctorProfileId,
    doctorStaffId: visitCase.doctorStaffId,
    doctorName: visitCase.doctorName,
    doctorTitle: fallback?.doctorTitle || "",
    appointmentDate: visitCase.appointmentDate,
    timeSlot: fallback?.timeSlot || "",
    registrationFee: fallback?.registrationFee || 0,
    status: visitCase.status,
    paymentStatus: fallback?.paymentStatus || "PAID",
    chargeBillId: visitCase.chargeBillId,
    queueTicketId: fallback?.queueTicketId
  };
}

function patientFromClinicalContext(
  current: PatientDraft,
  source: {
    patientId?: number | string | null;
    patientName?: string | null;
    realName?: string | null;
    recordNo?: string | null;
    phone?: string | null;
    gender?: PatientDraft["gender"] | null;
    birthDate?: string | null;
    age?: number | null;
  }
): PatientDraft {
  const patientId = Number(source.patientId || 0) || undefined;
  const samePatient = Boolean(patientId && current.patientId === patientId);
  return {
    ...current,
    patientId,
    realName: source.patientName || source.realName || (samePatient ? current.realName : ""),
    recordNo: source.recordNo || (patientId ? `P${patientId}` : samePatient ? current.recordNo : ""),
    phone: source.phone || (samePatient ? current.phone : ""),
    gender: source.gender || (samePatient ? current.gender : undefined as unknown as PatientDraft["gender"]),
    birthDate: source.birthDate || (samePatient ? current.birthDate : ""),
    age: Number(source.age || 0) || (samePatient ? current.age : 0)
  };
}

function delay(ms: number) {
  return new Promise((resolve) => window.setTimeout(resolve, ms));
}

function absoluteStreamUrl(sseUrl?: string) {
  if (!sseUrl) return "";
  return new URL(sseUrl, window.location.origin).toString();
}

function tryParseJsonObject(value: unknown): Record<string, any> | undefined {
  if (!value) return undefined;
  if (typeof value === "object" && !Array.isArray(value)) return value as Record<string, any>;
  if (typeof value !== "string") return undefined;
  const text = value.trim();
  if (!text.startsWith("{") || !text.endsWith("}")) return undefined;
  try {
    const parsed = JSON.parse(text);
    return parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed : undefined;
  } catch {
    return undefined;
  }
}

function normalizeReasonText(value: unknown) {
  if (Array.isArray(value)) return value.map((item) => String(item || "").trim()).filter(Boolean).join("；");
  return String(value || "").trim();
}

function doctorDisplayNames(value: unknown) {
  const names = compactStrings(value);
  return names.length ? names.join("、") : "呼吸内科可挂号医生";
}

function friendlyUrgency(value: unknown) {
  const normalized = String(value || "").toUpperCase();
  if (["HIGH", "URGENT", "EMERGENCY"].includes(normalized)) return "较高";
  if (["MEDIUM", "NORMAL"].includes(normalized)) return "普通";
  if (["LOW"].includes(normalized)) return "较低";
  return String(value || "普通");
}

function triageNarrative(source: any, fallbackInput?: Record<string, any>) {
  const data = tryParseJsonObject(source) || source || {};
  const department = data.departmentName || data.recommendedDepartmentName || data.recommendedDepartment || data.department || "呼吸内科";
  const urgency = friendlyUrgency(data.urgencyLevel || data.urgency);
  const doctors = doctorDisplayNames(data.recommendedDoctors || data.doctors || data.doctorName);
  const reason = normalizeReasonText(data.reason || data.reasons || data.summary)
    || "结合你的主诉、症状持续时间和既往史，系统已完成智能分诊建议。";
  const chiefComplaint = fallbackInput?.chiefComplaint ? `你描述的主要不适是${fallbackInput.chiefComplaint}。` : "";
  return [
    "我已完成预问诊信息整理。",
    chiefComplaint,
    `建议优先选择${department}就诊，紧急程度为${urgency}。`,
    `推荐医生：${doctors}。`,
    `推荐理由：${reason}`,
    "后续你可以直接选择推荐医生挂号；如果症状加重、出现胸闷气促或持续高热，请及时线下就医。"
  ].filter(Boolean).join("\n");
}

function triageDisplayText(source: any, fallbackInput?: Record<string, any>) {
  const parsed = tryParseJsonObject(source);
  if (parsed) return triageNarrative(parsed, fallbackInput);
  const text = String(source || "").trim();
  if (text.startsWith("{") || text.startsWith("[")) return triageNarrative(undefined, fallbackInput);
  return text || triageNarrative(undefined, fallbackInput);
}

export const useWorkflowStore = defineStore("workflow", {
  state: (): WorkflowState => ({
    patient: defaultPatient(),
    patientToken: "",
    triage: undefined,
    patientStreamText: "",
    patientStreamStatus: "",
    triageFallbackNotice: "",
    triageStreamSessionNo: "",
    patientPreConsultation: undefined,
    schedules: [],
    selectedSchedule: undefined,
    registrations: [],
    registration: undefined,
    queue: [],
    queueTicket: undefined,
    visitCase: undefined,
    visitRevision: 0,
    recordHome: undefined,
    medicalItems: [],
    medicines: [],
    bills: [],
    invoices: [],
    orders: [],
    examTasks: [],
    labTasks: [],
    treatmentTasks: [],
    prescription: undefined,
    prescriptionAiReview: undefined,
    prescriptions: [],
    dispenseOrders: [],
    medicalRecords: [],
    medicalRecordDraft: undefined,
    archiveCheck: undefined,
    visitOverviews: [],
    patientProfile: undefined,
    record: undefined,
    archive: undefined,
    aiRecords: [],
    promptTemplates: [],
    knowledgeDocs: [],
    busy: false
  }),
  getters: {
    currentPatientName: (state) => state.patient.realName,
    unpaidBills: (state) => state.bills.filter((bill) => bill.status === "UNPAID"),
    paidBills: (state) => state.bills.filter((bill) => bill.status === "PAID"),
    selectedExamTask: (state) => state.examTasks.find((task) => task.visitCaseId === state.visitCase?.id) || state.examTasks[0],
    selectedLabTask: (state) => state.labTasks.find((task) => task.visitCaseId === state.visitCase?.id) || state.labTasks[0],
    selectedTreatmentTask: (state) => state.treatmentTasks.find((task) => task.visitCaseId === state.visitCase?.id) || state.treatmentTasks[0],
    selectedDispenseOrder: (state) => state.dispenseOrders.find((order) => order.prescriptionId === state.prescription?.id) || state.dispenseOrders[0]
  },
  actions: {
    resetPatient() {
      this.visitRevision++;
      this.patient = defaultPatient();
      this.patientToken = "";
      this.triage = undefined;
      this.patientStreamText = "";
      this.patientStreamStatus = "";
      this.triageFallbackNotice = "";
      this.triageStreamSessionNo = "";
      this.patientPreConsultation = undefined;
      this.schedules = [];
      this.selectedSchedule = undefined;
      this.registrations = [];
      this.registration = undefined;
      this.queue = [];
      this.queueTicket = undefined;
      this.visitCase = undefined;
      this.recordHome = undefined;
      this.medicalItems = [];
      this.medicines = [];
      this.bills = [];
      this.invoices = [];
      this.orders = [];
      this.examTasks = [];
      this.labTasks = [];
      this.treatmentTasks = [];
      this.prescription = undefined;
      this.prescriptionAiReview = undefined;
      this.prescriptions = [];
      this.dispenseOrders = [];
      this.medicalRecords = [];
      this.medicalRecordDraft = undefined;
      this.archiveCheck = undefined;
      this.visitOverviews = [];
      this.patientProfile = undefined;
      this.record = undefined;
      this.archive = undefined;
      this.aiRecords = [];
      this.promptTemplates = [];
      this.knowledgeDocs = [];
      useHospitalNavigation().resetNavProgress();
      clearLiveCompanionSnapshot();
    },
    async run<T>(fn: () => Promise<T>, success?: string) {
      this.busy = true;
      try {
        const value = await fn();
        if (success) ElMessage.success(success);
        return value;
      } finally {
        this.busy = false;
      }
    },
    applyPatientProfile(profile: any) {
      if (!profile) return;
      this.patientProfile = profile;
      const idDocumentNo = normalizeResidentIdCard(profile.idDocumentNo || "");
      const phone = profile.phone || this.patient.phone;
      this.patient = {
        ...this.patient,
        patientId: profile.patientId ?? this.patient.patientId,
        recordNo: profile.patientNo || this.patient.recordNo,
        realName: profile.realName || this.patient.realName,
        phone,
        gender: profile.gender === "FEMALE" ? "FEMALE" : "MALE",
        birthDate: profile.birthDate || this.patient.birthDate,
        idDocumentType: profile.idDocumentType || this.patient.idDocumentType,
        idDocumentNo: isValidResidentIdCard(idDocumentNo) ? idDocumentNo : demoResidentIdCard(phone),
        address: profile.address || this.patient.address
      };
    },
    syncPatientSession(token?: string, profile?: any) {
      if (token) this.patientToken = token;
      if (profile) this.applyPatientProfile(profile);
    },
    async loadPatientProfile(token?: string) {
      const activeToken = token || this.patientToken;
      const profile = await this.run(() => patientApi.profile(activeToken));
      this.applyPatientProfile(profile);
      return profile;
    },
    async updatePatientProfile(data: Partial<PatientDraft>) {
      const profile = await this.run(() => patientApi.updateProfile(this.patientToken, {
        realName: data.realName || this.patient.realName,
        gender: data.gender || this.patient.gender,
        birthDate: data.birthDate || this.patient.birthDate,
        phone: data.phone || this.patient.phone,
        idDocumentType: data.idDocumentType || this.patient.idDocumentType,
        idDocumentNo: data.idDocumentNo || this.patient.idDocumentNo,
        address: data.address || this.patient.address,
        emergencyContactName: "家属",
        emergencyContactPhone: "13924000002"
      }), "患者资料已更新");
      this.applyPatientProfile(profile);
    },
    async ensurePatient() {
      if (this.patientToken) {
        const profile = await patientApi.profile(this.patientToken);
        this.applyPatientProfile(profile);
      }
      if (this.patient.patientId && this.patientToken) return;
      throw new Error("请先完成患者注册/登录后再继续操作");
    },
    async triageConsult(input?: {
      chiefComplaint: string;
      symptomDescription: string;
      medicalHistory: string;
      visitPurpose: string;
    }) {
      await this.ensurePatient();
      const triageInput = input || {
        chiefComplaint: "咳嗽、咽痛两天，低热",
        symptomDescription: "受凉后出现咽痛、鼻塞、干咳，体温37.8℃，无胸闷气促。",
        medicalHistory: "既往体健，无药物过敏史。",
        visitPurpose: "希望获得门诊诊疗建议并挂号。"
      };
      this.patientStreamText = "";
      this.patientStreamStatus = "STREAMING";
      this.triageFallbackNotice = "";
      await this.run(async () => {
        try {
          await this.startTriageStream(triageInput);
        } catch (error: any) {
          const message = error?.response?.data?.message || error?.message || "流式响应暂不可用";
          this.patientStreamStatus = "FALLBACK";
          this.triageFallbackNotice = `${this.patientFriendlyAiMessage(message)}，你仍可继续手动选择科室或医生挂号。`;
          this.patientStreamText = this.patientStreamText || "AI 流式说明暂不可用，系统将继续生成标准分诊结果。";
        }
        this.triage = await patientApi.triage(this.patientToken, triageInput);
      }, "AI 分诊完成");
      this.patientStreamStatus = this.triage?.aiCallStatus === "DEGRADED" ? "DEGRADED" : "STREAMING";
      if (this.triage?.aiCallStatus === "DEGRADED") {
        this.triageFallbackNotice = "AI 分诊已降级为保守推荐，你可以继续手动选择科室或医生挂号。";
      }
      await this.animatePatientStream(triageNarrative(this.triage, triageInput), this.triage?.aiCallStatus === "DEGRADED" ? "DEGRADED" : "COMPLETED");
    },
    async animatePatientStream(text: string, finalStatus = "COMPLETED") {
      this.patientStreamText = "";
      this.patientStreamStatus = "STREAMING";
      for (const char of Array.from(text || "")) {
        this.patientStreamText += char;
        await delay(char === "\n" ? 90 : 18);
      }
      this.patientStreamStatus = finalStatus;
    },
    async startTriageStream(input: Record<string, any>) {
      const session = await aiApi.createTriageStream({
        businessType: "PRE_CONSULTATION",
        businessId: String(this.patient.patientId || "patient"),
        patientId: this.patient.patientId || undefined,
        input,
        streamMode: "SPRING_AI",
        ragEnabled: true
      }, this.patientToken);
      this.triageStreamSessionNo = session.streamSessionNo;
      this.patientStreamText = "正在连接 AI 分诊服务，分析你的症状和知识库依据...";
      const sseUrl = absoluteStreamUrl(session.sseUrl);
      if (sseUrl && typeof EventSource !== "undefined") {
        try {
          return await this.consumeTriageStreamBySse(session, sseUrl);
        } catch (error) {
          const cursor = Number((error as any)?.lastSequence || 0);
          if (cursor === 0) {
            this.patientStreamText = "";
          }
          return this.consumeTriageStreamByPolling(session, cursor);
        }
      }
      return this.consumeTriageStreamByPolling(session, 0);
    },
    async consumeTriageStreamByPolling(session: any, startSequence = 0) {
      let cursor = startSequence;
      for (let attempt = 0; attempt < 20; attempt += 1) {
        const chunks = await aiApi.streamChunks(session.streamSessionNo, cursor, this.patientToken);
        if (Array.isArray(chunks) && chunks.length) {
          chunks.forEach((chunk: any) => {
            cursor = Math.max(cursor, Number(chunk.sequenceNo || cursor));
          });
          if (!this.patientStreamText || this.patientStreamText.startsWith("{")) {
            this.patientStreamText = "正在接收 AI 分诊结果，稍后为你整理成就诊建议...";
          }
        }
        const status = await aiApi.streamStatus(session.streamSessionNo, this.patientToken);
        this.patientStreamStatus = status?.status || this.patientStreamStatus;
        if (status?.finalResult) {
          return status;
        }
        if (["COMPLETED", "FAILED", "CANCELLED"].includes(String(status?.status || "").toUpperCase())) {
          if (String(status?.status || "").toUpperCase() !== "COMPLETED") {
            throw new Error(status?.failureReason || `流式响应状态为 ${status?.status}`);
          }
          return status;
        }
        await delay(400);
      }
      throw new Error("流式响应超时");
    },
    async consumeTriageStreamBySse(session: any, sseUrl: string) {
      this.patientStreamStatus = "SSE_CONNECTING";
      let lastSequence = 0;
      return new Promise((resolve, reject) => {
        let settled = false;
        const source = new EventSource(sseUrl);
        let timeout = 0;
        const cleanup = () => {
          window.clearTimeout(timeout);
          source.close();
        };
        const fail = (message: string) => {
          if (settled) return;
          settled = true;
          cleanup();
          const error = new Error(message) as Error & { lastSequence?: number };
          error.lastSequence = lastSequence;
          reject(error);
        };
        timeout = window.setTimeout(() => {
          fail("SSE 流式响应超时");
        }, 120000);
        const acceptChunk = (event: MessageEvent) => {
          lastSequence = Math.max(lastSequence, Number(event.lastEventId || lastSequence));
          if (event.data && !this.patientStreamText) {
            this.patientStreamText = "正在接收 AI 分诊结果...";
          }
          this.patientStreamStatus = "STREAMING";
        };
        source.onopen = () => {
          this.patientStreamStatus = "STREAMING";
        };
        source.addEventListener("chunk", acceptChunk as EventListener);
        source.addEventListener("final", acceptChunk as EventListener);
        source.addEventListener("complete", async (event) => {
          if (settled) return;
          settled = true;
          cleanup();
          this.patientStreamStatus = "COMPLETED";
          try {
            resolve(await aiApi.streamStatus(session.streamSessionNo, this.patientToken));
          } catch {
            resolve({ status: "COMPLETED", finalResult: this.patientStreamText });
          }
        });
        source.addEventListener("error", (event) => {
          const message = (event as MessageEvent).data || "SSE 流式连接中断";
          fail(String(message));
        });
        source.onerror = () => fail("SSE 流式连接中断");
      });
    },
    patientFriendlyAiMessage(message: string) {
      if (!message) return "AI 流式说明暂不可用";
      if (message.includes("mapper") || message.includes("Lambda") || message.includes("null value")
        || message.includes("Exception") || message.includes("java.")) {
        return "AI 流式说明暂不可用";
      }
      return message;
    },
    async loadSchedules(useRecommendation = true, doctorProfileId?: number) {
      const startDate = dayjs().format("YYYY-MM-DD");
      const endDate = dayjs().add(6, "day").format("YYYY-MM-DD");
      const recommendedDepartmentId = Number(this.triage?.departmentId || this.triage?.recommendedDepartmentId || 0);
      const recommendedDoctor = useRecommendation
        ? this.triage?.recommendedDoctors?.find((item: any) => item.canRegister !== false)
          || this.triage?.recommendedDoctors?.[0]
        : undefined;
      const params: Record<string, any> = { startDate, endDate };
      if (doctorProfileId) {
        params.doctorProfileId = doctorProfileId;
      } else if (useRecommendation && recommendedDepartmentId) {
        params.departmentId = recommendedDepartmentId;
      } else if (recommendedDoctor?.doctorProfileId) {
        params.doctorProfileId = recommendedDoctor.doctorProfileId;
      }
      const schedules = await this.run(() => catalogApi.schedules(params));
      this.schedules = schedules
        .map((item) => withRecommendationReason(item, this.triage))
        .sort((left, right) => compareSchedules(left, right, this.triage));
      const shouldFallback = (doctorProfileId || recommendedDepartmentId || recommendedDoctor?.doctorProfileId)
        && !this.schedules.some((item) => item.remainingQuota > 0 && item.status === "OPEN");
      if (shouldFallback) {
        const fallbackParams: Record<string, any> = { startDate, endDate };
        const departmentId = recommendedDepartmentId;
        if (departmentId) fallbackParams.departmentId = departmentId;
        const fallbackSchedules = await this.run(() => catalogApi.schedules(fallbackParams));
        this.schedules = fallbackSchedules
          .map((item) => withRecommendationReason(item, this.triage))
          .sort((left, right) => compareSchedules(left, right, this.triage));
        if (!this.schedules.some((item) => item.remainingQuota > 0 && item.status === "OPEN")) {
          const allSchedules = await this.run(() => catalogApi.schedules({ startDate, endDate }));
          this.schedules = allSchedules
            .map((item) => withRecommendationReason(item, this.triage))
            .sort((left, right) => compareSchedules(left, right, this.triage));
          this.triageFallbackNotice = "推荐医生和科室当前没有可挂号号源，已展示全院近七日可用排班。";
        } else {
          this.triageFallbackNotice = "该推荐医生当前没有可挂号号源，已展示推荐科室的其他可用排班。";
        }
      } else {
        this.triageFallbackNotice = "";
      }
      if (this.selectedSchedule && !this.schedules.some((item) => item.scheduleId === this.selectedSchedule?.scheduleId)) {
        this.selectedSchedule = undefined;
      }
      this.selectedSchedule = this.selectedSchedule
        || this.schedules.find((item) => item.remainingQuota > 0 && item.status === "OPEN")
        || this.schedules.find((item) => item.remainingQuota > 0)
        || this.schedules[0];
    },
    async refreshAfterPrimaryAction(action: () => Promise<unknown>, warning: string) {
      try {
        await action();
        return true;
      } catch (error) {
        const message = error instanceof Error && error.message ? `：${error.message}` : "";
        ElMessage.warning(`${warning}${message}`);
        return false;
      }
    },
    async createRegistration(asCashier = false) {
      if (asCashier) {
        if (!this.patient.patientId) {
          throw new Error("窗口挂号需要先选择已建档患者");
        }
      } else {
        await this.ensurePatient();
        if (!this.triage) await this.triageConsult();
      }
      if (!this.selectedSchedule) await this.loadSchedules();
      if (!this.selectedSchedule) throw new Error("没有可用排班");
      const request = {
        patientId: asCashier ? this.patient.patientId : undefined,
        preConsultationSessionId: this.triage?.sessionId,
        scheduleId: this.selectedSchedule!.scheduleId
      };
      this.registration = await this.run(() => asCashier
        ? registrationApi.create(request)
        : registrationApi.createAsPatient(this.patientToken, request), "挂号完成");
      await this.refreshAfterPrimaryAction(async () => {
        if (!asCashier && this.patientToken) {
          await this.refreshPatientRegistrations();
        }
        await this.refreshBills(!asCashier, asCashier ? { patientId: this.patient.patientId } : {});
      }, asCashier ? "挂号已完成，但收费单刷新失败，请在收费查询页按患者检索" : "挂号已完成，但后续挂号/费用刷新失败，请手动刷新");
    },
    async refreshPatientRegistrations() {
      if (!this.patientToken) {
        this.registrations = [];
        return;
      }
      this.registrations = await registrationApi.list(this.patientToken);
      if (this.registration) {
        this.registration = this.registrations.find((item) => item.id === this.registration?.id) || this.registration;
      }
    },
    async cancelPatientRegistration(registration: RegistrationRecord, reason = "患者端取消未支付挂号") {
      const cancelled = await this.run(
        () => registrationApi.cancel(registration.id, reason, this.patientToken),
        "挂号已取消"
      );
      this.registration = cancelled;
      await this.refreshAfterPrimaryAction(async () => {
        await this.refreshPatientRegistrations();
        await this.refreshBills(true);
      }, "挂号取消已提交，但挂号/费用刷新失败，请手动刷新确认");
      return cancelled;
    },
    async refreshPatientArtifacts() {
      if (!this.patientToken) return;
      const token = this.patientToken || undefined;
      const [prescriptions, dispenseOrders, medicalRecords, visitOverviews, medicalTasks, treatmentTasks] = await Promise.allSettled([
        prescriptionApi.mine(token),
        pharmacyApi.mine(token),
        medicalRecordApi.list({ patientId: this.patient.patientId }, token),
        outpatientApi.mine(token),
        medicalTechApi.mine(token),
        treatmentApi.mine(token)
      ]);
      if (prescriptions.status === "fulfilled") {
        this.prescriptions = prescriptions.value;
        this.prescription = prescriptions.value[0] || this.prescription;
      }
      if (dispenseOrders.status === "fulfilled") this.dispenseOrders = dispenseOrders.value;
      if (medicalRecords.status === "fulfilled") {
        this.medicalRecords = medicalRecords.value;
        this.record = medicalRecords.value[0] || this.record;
      }
      if (visitOverviews.status === "fulfilled") this.visitOverviews = visitOverviews.value;
      if (medicalTasks.status === "fulfilled") {
        this.examTasks = medicalTasks.value.filter((task) => task.taskType === "EXAMINATION");
        this.labTasks = medicalTasks.value.filter((task) => task.taskType === "LAB_TEST");
      }
      if (treatmentTasks.status === "fulfilled") this.treatmentTasks = treatmentTasks.value;
    },
    applyPreConsultationSession(session: any) {
      if (!session) return;
      this.patientPreConsultation = session;
      const triageResult = session.triageResult || {};
      const fallbackTriage = {
        sessionId: session.sessionId,
        departmentId: session.recommendedDepartmentId,
        departmentName: session.recommendedDepartmentName,
        reason: session.conversationSummary,
        summary: session.conversationSummary,
        urgency: session.urgency,
        aiStatus: session.aiCallStatus,
        status: session.status,
        promptVersion: session.promptVersion,
        ragHitSummary: session.ragHitSummary,
        recommendedDoctors: session.recommendedDoctorName ? [{
          doctorProfileId: session.recommendedDoctorProfileId,
          staffId: session.recommendedDoctorStaffId,
          doctorName: session.recommendedDoctorName,
          title: session.recommendedDoctorTitle,
          canRegister: true
        }] : []
      };
      this.triage = {
        ...fallbackTriage,
        ...triageResult,
        sessionId: triageResult.sessionId || session.sessionId,
        status: session.status,
        aiStatus: triageResult.aiCallStatus || session.aiCallStatus,
        ragHitSummary: triageResult.ragHitSummary || session.ragHitSummary,
        recommendedDoctors: triageResult.recommendedDoctors?.length
          ? triageResult.recommendedDoctors
          : fallbackTriage.recommendedDoctors
      };
      const messages = Array.isArray(session.messages) ? session.messages : [];
      const latestAiMessage = [...messages].reverse().find((message) => message?.role === "AI" && message?.content);
      this.patientStreamText = triageDisplayText(
        latestAiMessage?.content
          || session.conversationSummary
          || triageResult.summary
          || triageResult.reason
          || this.patientStreamText,
        {
          chiefComplaint: session.chiefComplaint || triageResult.chiefComplaint,
          symptomDescription: session.symptomDescription,
          medicalHistory: session.medicalHistory,
          visitPurpose: session.visitPurpose
        }
      );
      this.patientStreamStatus = this.triage.aiStatus || this.patientStreamStatus;
    },
    async refreshPatientPreConsultation() {
      if (!this.patientToken) return;
      const info = await patientApi.info(this.patientToken);
      const sessionId = info?.recentPreConsultation?.sessionId;
      if (!sessionId) {
        this.patientPreConsultation = undefined;
        return;
      }
      const session = await patientApi.preConsultation(sessionId, this.patientToken);
      this.applyPreConsultationSession(session);
    },
    async refreshPatientDashboard() {
      const primaryResults = await Promise.allSettled([
        this.patientToken ? this.loadPatientProfile(this.patientToken) : Promise.resolve(),
        this.patientToken ? this.refreshPatientPreConsultation() : Promise.resolve(),
        this.refreshPatientRegistrations(),
        this.patientToken ? this.refreshBills(true) : Promise.resolve(),
        this.refreshPatientArtifacts()
      ]);
      if (this.patientToken) {
        await this.refreshPatientInvoices();
      }
      return primaryResults;
    },
    async refreshBills(usePatient = false, params: Record<string, any> = {}) {
      if (usePatient && !this.patientToken) {
        this.bills = [];
        return;
      }
      this.bills = await billingApi.bills(usePatient ? this.patientToken : undefined, params);
    },
    async refreshPatientInvoices() {
      if (!this.patientToken || !this.bills.length) {
        this.invoices = [];
        return;
      }
      const invoiceResults = await Promise.allSettled(
        this.bills
          .filter((bill) => ["PAID", "REFUNDED", "SETTLED"].includes(String(bill.status)))
          .map((bill) => billingApi.invoices(bill.id, this.patientToken))
      );
      this.invoices = invoiceResults
        .flatMap((result) => result.status === "fulfilled" ? result.value : [])
        .sort((left, right) => String(right.issuedAt || "").localeCompare(String(left.issuedAt || "")));
    },
    async refreshCurrentVisitBills(options: { usePatientToken?: boolean; allowStaffQuery?: boolean; status?: string } = {}) {
      const params: Record<string, any> = {};
      if (options.status) params.status = options.status;
      if (options.usePatientToken && this.patientToken) {
        this.bills = await billingApi.bills(this.patientToken, params);
        return true;
      }
      if (options.allowStaffQuery && this.patient.patientId) {
        this.bills = await billingApi.bills(undefined, { ...params, patientId: this.patient.patientId });
        return true;
      }
      return false;
    },
    async payBill(bill?: ChargeBill, usePatient = true) {
      try {
        const target = bill || this.unpaidBills[0];
        if (!target) {
          ElMessage.info("没有待缴费项目");
          return;
        }
        const payment = await this.run(() => billingApi.pay(target.id, usePatient ? this.patientToken : undefined));
        await this.refreshAfterPrimaryAction(async () => {
          await this.refreshBills(usePatient, usePatient ? {} : { patientId: target.patientId });
          if (usePatient && this.patientToken) {
            await this.refreshPatientInvoices();
          }
          if (usePatient && this.patientToken) {
            await this.refreshPatientRegistrations();
          }
        }, usePatient ? "缴费已完成，但后续费用/候诊刷新失败，请手动刷新" : "收费已完成，但列表刷新失败，请手动查询");
        ElMessage.success(`收费结算完成，流水号 ${payment.paymentNo}`);
        return payment;
      } catch (error) {
        if (error instanceof Error && error.message) ElMessage.error(error.message);
        throw error;
      }
    },
    async callAndAccept(registration?: RegistrationRecord) {
      if (registration) {
        this.registration = registration;
      }
      if (this.patientToken && !this.registration) await this.refreshPatientRegistrations();
      if (this.patientToken && !this.registration?.queueTicketId) await this.refreshPatientRegistrations();
      if (this.patientToken && !this.registration?.queueTicketId && !this.selectedSchedule?.doctorProfileId && !this.registration?.doctorProfileId) {
        throw new Error("未找到可接诊的挂号单或队列票");
      }
      const schedule = this.selectedSchedule;
      const queueTicketId = this.registration?.queueTicketId ? Number(this.registration.queueTicketId) : undefined;
      const called = queueTicketId
        ? await this.run(() => registrationApi.call(queueTicketId), "叫号完成")
        : await this.run(() => registrationApi.callNext({
          doctorProfileId: schedule?.doctorProfileId || this.registration?.doctorProfileId,
          appointmentDate: schedule?.scheduleDate || this.registration?.appointmentDate
        }), "叫号完成");
      this.queueTicket = await this.run(
        () => registrationApi.accept(Number(called.id || queueTicketId)),
        "接诊完成"
      );
      await this.loadVisitCase();
    },
    async callQueueTicket(ticket: QueueTicket) {
      this.queueTicket = await this.run(() => registrationApi.call(Number(ticket.id)), "叫号完成");
      const source = this.queueTicket || ticket;
      const registration = registrationFromTicket(source, this.registration);
      if (registration) this.registration = registration;
      if (source.patientId) {
        this.patient = patientFromClinicalContext(this.patient, {
          patientId: source.patientId,
          patientName: source.patientName || source.patient,
          recordNo: `P${source.patientId}`
        });
      }
      await this.refreshQueue();
      return this.queueTicket;
    },
    async skipQueueTicket(ticket: QueueTicket) {
      this.queueTicket = await this.run(() => registrationApi.skip(Number(ticket.id)), "已跳过候诊号");
      const registration = registrationFromTicket(this.queueTicket || ticket, this.registration);
      if (registration) this.registration = registration;
      await this.refreshQueue();
      return this.queueTicket;
    },
    async recallQueueTicket(ticket: QueueTicket) {
      this.queueTicket = await this.run(() => registrationApi.recall(Number(ticket.id)), "已重叫候诊号");
      const registration = registrationFromTicket(this.queueTicket || ticket, this.registration);
      if (registration) this.registration = registration;
      await this.refreshQueue();
      return this.queueTicket;
    },
    async acceptQueueTicket(ticket: QueueTicket) {
      const optimisticRegistration = registrationFromTicket(ticket, this.registration);
      if (optimisticRegistration) this.registration = optimisticRegistration;
      if (ticket.patientId) {
        this.patient = patientFromClinicalContext(this.patient, {
          patientId: ticket.patientId,
          patientName: ticket.patientName || ticket.patient,
          recordNo: `P${ticket.patientId}`
        });
      }
      this.queueTicket = await this.run(() => registrationApi.accept(Number(ticket.id)), "接诊完成");
      const registration = registrationFromTicket(this.queueTicket || ticket, optimisticRegistration);
      if (registration) this.registration = registration;
      await this.loadVisitCase(registration?.id || Number(ticket.registrationId || 0));
      await this.refreshQueue();
      return this.queueTicket;
    },
    async completeQueueTicket(ticket: QueueTicket) {
      this.queueTicket = await this.run(() => registrationApi.complete(Number(ticket.id)), "就诊已完成");
      await Promise.allSettled([
        this.refreshQueue(),
        this.loadDoctorVisitOverviews()
      ]);
      return this.queueTicket;
    },
    async refreshQueue(params: Record<string, any> = {}) {
      this.queue = await registrationApi.queue(params);
    },
    async restoreActiveDoctorVisit(params: Record<string, any> = {}) {
      await this.refreshQueue(params);
      const activeTicket = this.queue.find((item: QueueTicket) => {
        const status = String(item.status || "").toUpperCase();
        return status === "IN_CONSULTATION";
      });
      if (!activeTicket?.registrationId) return undefined;
      this.queueTicket = activeTicket;
      const registration = registrationFromTicket(activeTicket, this.registration);
      if (registration) this.registration = registration;
      if (activeTicket.patientId) {
        this.patient = patientFromClinicalContext(this.patient, {
          patientId: activeTicket.patientId,
          patientName: activeTicket.patientName || activeTicket.patient,
          recordNo: `P${activeTicket.patientId}`
        });
      }
      await this.loadVisitCase(Number(activeTicket.registrationId));
      return this.visitCase;
    },
    async loadDoctorVisitOverviews() {
      this.visitOverviews = await this.run(() => outpatientApi.visitOverviews());
      return this.visitOverviews;
    },
    async selectDoctorVisit(overview: VisitOverview) {
      return this.loadVisitCaseById(overview.visitCaseId, overview.patientName);
    },
    async refreshMedicalRecords(params: Record<string, any> = {}) {
      const effectiveParams = Object.keys(params).length
        ? params
        : this.visitCase?.id
          ? { visitCaseId: this.visitCase.id }
          : this.patient.patientId
            ? { patientId: this.patient.patientId }
            : {};
      const revision = this.visitRevision;
      const records = await medicalRecordApi.list(effectiveParams);
      if (this.visitRevision !== revision) return [];
      this.medicalRecords = records;
      if (this.record?.id) {
        this.record = this.medicalRecords.find((item) => item.id === this.record?.id) || this.record;
      } else {
        this.record = this.medicalRecords[0] || this.record;
      }
      return this.medicalRecords;
    },
    async loadMedicalRecordDetail(recordId: number) {
      return medicalRecordApi.detail(recordId);
    },
    async loadVisitCaseById(visitCaseId: number, patientName?: string) {
      if (!visitCaseId) throw new Error("visitCaseId is required");
      const revision = ++this.visitRevision;
      const visit = await this.run(() => outpatientApi.visitCase(visitCaseId));
      if (revision !== this.visitRevision || visit.id !== visitCaseId) return;
      this.visitCase = visit;
      await this.loadMedicalRecordHome(visitCaseId);
      if (revision !== this.visitRevision || this.visitCase?.id !== visitCaseId) return;
      this.registration = registrationFromVisitCase(this.visitCase, this.registration);
      this.patient = patientFromClinicalContext(this.patient, {
        patientId: this.visitCase.patientId,
        patientName: patientName || this.visitCase.patientName || this.recordHome?.patientSummary.patientName,
        recordNo: `P${this.visitCase.patientId}`
      });
      const records = await medicalRecordApi.list({ visitCaseId });
      if (revision !== this.visitRevision || this.visitCase?.id !== visitCaseId) return;
      this.medicalRecords = records;
      this.record = records.find(record => record.visitCaseId === visitCaseId);
      return this.visitCase;
    },
    async loadVisitCase(registrationId?: number) {
      const id = registrationId || this.registration?.id || this.queueTicket?.registrationId;
      if (!id) throw new Error("请先完成挂号");
      const revision = ++this.visitRevision;
      const visit = await this.run(() => outpatientApi.byRegistration(id));
      if (revision !== this.visitRevision) return;
      this.visitCase = visit;
      this.registration = this.registration?.id === this.visitCase.registrationId
        ? {
          ...this.registration,
          patientId: this.visitCase.patientId,
          departmentId: this.visitCase.departmentId,
          departmentName: this.visitCase.departmentName,
          doctorProfileId: this.visitCase.doctorProfileId,
          doctorStaffId: this.visitCase.doctorStaffId,
          doctorName: this.visitCase.doctorName,
          appointmentDate: this.visitCase.appointmentDate,
          chargeBillId: this.visitCase.chargeBillId,
          status: this.visitCase.status,
          paymentStatus: this.registration.paymentStatus || "PAID"
        }
        : {
          id: this.visitCase.registrationId,
          registrationNo: `REG-${this.visitCase.registrationId}`,
          patientId: this.visitCase.patientId,
          scheduleId: 0,
          departmentId: this.visitCase.departmentId,
          departmentName: this.visitCase.departmentName,
          doctorProfileId: this.visitCase.doctorProfileId,
          doctorStaffId: this.visitCase.doctorStaffId,
          doctorName: this.visitCase.doctorName,
          doctorTitle: "",
          appointmentDate: this.visitCase.appointmentDate,
          timeSlot: "",
          registrationFee: 0,
          status: this.visitCase.status,
          paymentStatus: "PAID",
          chargeBillId: this.visitCase.chargeBillId,
          queueTicketId: this.queueTicket?.id ? Number(this.queueTicket.id) : undefined
        };
      await this.loadMedicalRecordHome(this.visitCase.id);
    },
    async loadMedicalRecordHome(visitCaseId?: number) {
      const id = visitCaseId || this.visitCase?.id;
      if (!id || id !== this.visitCase?.id) return undefined;
      const revision = this.visitRevision;
      const home = await this.run(() => outpatientApi.medicalRecordHome(id));
      if (revision !== this.visitRevision || this.visitCase?.id !== id || home.visitCase.id !== id) return;
      this.recordHome = home;
      this.visitCase = this.recordHome.visitCase;
      this.orders = this.recordHome.medicalOrders;
      this.patient = patientFromClinicalContext(this.patient, {
        patientId: this.recordHome.patientSummary.patientId || this.recordHome.visitCase.patientId,
        patientName: this.recordHome.patientSummary.patientName || this.recordHome.visitCase.patientName,
        recordNo: `P${this.recordHome.visitCase.patientId}`
      });
      const draft = await medicalRecordApi.currentDraft(id).catch(() => this.medicalRecordDraft);
      if (revision !== this.visitRevision || this.visitCase?.id !== id) return;
      this.medicalRecordDraft = draft?.visitCaseId === id ? draft : undefined;
      return this.recordHome;
    },
    // 回查仅用 GET。归档材料检查会写入 CHECKED，不能作为状态查询。
    async readMedicalRecord(visitCaseId: number, refreshHome = true): Promise<MedicalRecordReadback | undefined> {
      const revision = this.visitRevision;
      const current = () => revision === this.visitRevision && this.visitCase?.id === visitCaseId;
      if (!current()) return;
      const [status, records, home] = await Promise.all([
        medicalRecordApi.archiveStatus(visitCaseId).catch(() => undefined),
        medicalRecordApi.list({ visitCaseId }).catch(() => undefined),
        refreshHome ? outpatientApi.medicalRecordHome(visitCaseId).catch(() => undefined) : this.recordHome
      ]);
      if (!current()) return;
      if (status && status.visitCaseId !== visitCaseId) throw new Error("归档状态与当前就诊不匹配");
      const record: FormalMedicalRecord | undefined = records?.find(row => row.visitCaseId === visitCaseId);
      if (records) {
        this.medicalRecords = records.filter(row => row.visitCaseId === visitCaseId);
        this.record = record;
      }
      const homeUpdated = home?.visitCase.id === visitCaseId;
      if (homeUpdated) {
        this.recordHome = home;
        this.orders = home.medicalOrders;
      }
      return { status, record, homeUpdated };
    },
    async saveInitialRecord(data?: { chiefComplaint: string; presentIllness?: string; physicalExam?: string }) {
      if (!this.visitCase) await this.loadVisitCase();
      const id = this.visitCase!.id;
      await this.run(async () => {
        await outpatientApi.initial(id, {
          chiefComplaint: data?.chiefComplaint || this.recordHome?.initialConsultation?.chiefComplaint || "",
          presentIllness: data?.presentIllness || this.recordHome?.initialConsultation?.presentIllness || "",
          physicalExam: data?.physicalExam || this.recordHome?.initialConsultation?.physicalExam || ""
        });
      }, "病历首页已保存");
      await this.loadMedicalRecordHome(id);
    },
    async saveDiagnosisRecord(data: { diagnosisCode?: string; diagnosisName: string; primaryDiagnosis?: boolean }) {
      if (!this.visitCase) await this.loadVisitCase();
      const id = this.visitCase!.id;
      await this.run(() => outpatientApi.diagnosis(id, {
        diagnosisCode: data.diagnosisCode || "",
        diagnosisName: data.diagnosisName,
        primaryDiagnosis: data.primaryDiagnosis ?? true
      }), "诊断已保存");
      await this.loadMedicalRecordHome(id);
    },
    async createAiSuggestionDraft(content: Record<string, any>, suggestionType: "DIAGNOSIS" | "MEDICAL_ORDER" = "DIAGNOSIS") {
      if (!this.visitCase) await this.loadVisitCase();
      const id = this.visitCase!.id;
      const previousDraftId = this.recordHome?.aiSuggestions
        ?.find((item) => isSuccessfulAiSuggestionDraft(item, suggestionType))?.id;
      try {
        await this.run(() => outpatientApi.aiSuggestion(id, {
          suggestionType,
          contentJson: JSON.stringify(content),
          source: "WEB"
        }), "AI 建议已生成");
      } catch (error) {
        if (!isTimeoutError(error)) throw error;
        for (const waitMs of [1000, 2000, 3000, 5000]) {
          await delay(waitMs);
          const home = await this.loadMedicalRecordHome(id);
          const latestDraft = home?.aiSuggestions?.find((item) => isSuccessfulAiSuggestionDraft(item, suggestionType));
          if (latestDraft?.id && latestDraft.id !== previousDraftId) {
            ElMessage.success("AI 建议已生成，页面已自动恢复最新草稿");
            return;
          }
        }
        throw new Error("AI 建议生成耗时较长，请稍后点击刷新；如果已生成，页面会显示最新 AI 建议。");
      }
      await this.loadMedicalRecordHome(id);
    },
    async loadCatalogItems() {
      const [medicalItems, medicines] = await Promise.all([
        catalogApi.medicalItems(),
        catalogApi.medicines()
      ]);
      this.medicalItems = medicalItems.items || [];
      this.medicines = medicines.items || [];
    },
    async createOrder(orderType: "EXAMINATION" | "LAB_TEST" | "TREATMENT", draft: MedicalOrderDraft & { aiSuggestionDraftId?: number; doctorReviewConclusion?: string }) {
      if (!this.visitCase) await this.loadVisitCase();
      let itemId = draft.itemId;
      let itemName = draft.itemName?.trim();
      if (!itemName) {
        if (!this.medicalItems.length) await this.loadCatalogItems();
        const sameTypeItems = this.medicalItems.filter((entry) => entry.itemType === orderType);
        const item = orderType === "EXAMINATION"
          ? sameTypeItems.find((entry) => /心电|ECG|X[- ]?RAY|胸片/i.test(`${entry.name} ${entry.code || ""}`) && !/CT/i.test(`${entry.name} ${entry.code || ""}`))
            || sameTypeItems.find((entry) => !/CT|计算机断层/i.test(`${entry.name} ${entry.code || ""}`))
            || sameTypeItems[0]
          : sameTypeItems.find((entry) => entry.id === (orderType === "LAB_TEST" ? 2101 : 2201))
            || sameTypeItems[0];
        if (!item) throw new Error("未找到项目目录");
        itemId = item.id;
        itemName = item.name;
      }
      const order = await this.run(() => outpatientApi.order(this.visitCase!.id, {
        orderType,
        itemId,
        itemName,
        quantity: draft.quantity,
        instructions: draft.instructions?.trim(),
        aiSuggestionDraftId: draft.aiSuggestionDraftId,
        doctorReviewConclusion: draft.doctorReviewConclusion
      }), "申请提交成功");
      this.orders = [order, ...this.orders.filter((entry) => entry.id !== order.id)];
      await this.loadMedicalRecordHome(this.visitCase!.id);
      await this.refreshCurrentVisitBills({ usePatientToken: Boolean(this.patientToken), status: "UNPAID" });
      return order;
    },
    async refreshTasks() {
      const [exam, lab, treatment] = await Promise.all([
        medicalTechApi.tasks("EXAMINATION"),
        medicalTechApi.tasks("LAB_TEST"),
        treatmentApi.tasks()
      ]);
      this.examTasks = exam;
      this.labTasks = lab;
      this.treatmentTasks = treatment;
    },
    async refreshMedicalTechTasks(mode: "EXAMINATION" | "LAB_TEST") {
      const tasks = await medicalTechApi.tasks(mode);
      if (mode === "EXAMINATION") {
        this.examTasks = tasks;
      } else {
        this.labTasks = tasks;
      }
    },
    async refreshCurrentVisitMedicalTechResults(visitCaseId?: number) {
      const id = visitCaseId || this.visitCase?.id;
      if (!id) return [];
      const results = await medicalTechApi.visitResults(id);
      const examResults = results.filter((task) => task.taskType === "EXAMINATION");
      const labResults = results.filter((task) => task.taskType === "LAB_TEST");
      this.examTasks = [
        ...this.examTasks.filter((task) => task.visitCaseId !== id),
        ...examResults
      ];
      this.labTasks = [
        ...this.labTasks.filter((task) => task.visitCaseId !== id),
        ...labResults
      ];
      return results;
    },
    async refreshTreatmentTasks() {
      this.treatmentTasks = await treatmentApi.tasks();
    },
    async refreshCurrentVisitTreatmentResults(visitCaseId?: number) {
      const id = visitCaseId || this.visitCase?.id;
      if (!id) return [];
      const results = await treatmentApi.visitResults(id);
      this.treatmentTasks = [
        ...this.treatmentTasks.filter((task) => task.visitCaseId !== id),
        ...results
      ];
      return results;
    },
    async refreshDoctorPrescriptionHistory(params: Record<string, any> = {}) {
      const effectiveParams = Object.keys(params).length
        ? params
        : this.visitCase?.id
          ? { visitCaseId: this.visitCase.id }
          : {};
      const history = await prescriptionApi.doctorHistory(effectiveParams);
      this.prescriptions = history;
      if (this.prescription?.id) {
        this.prescription = history.find((item) => item.id === this.prescription?.id) || this.prescription;
      } else {
        this.prescription = history[0] || this.prescription;
      }
      this.prescriptionAiReview = this.prescription?.aiReview || this.prescriptionAiReview;
      return history;
    },
    prescriptionReviewContext() {
      const home = this.recordHome;
      const diagnoses = home?.diagnoses || [];
      const examResults = this.examTasks
        .filter((task) => task.visitCaseId === this.visitCase?.id)
        .map((task) => ({
          taskId: task.id,
          itemName: task.itemName,
          status: task.status,
          executionSummary: task.executionSummary || "",
          resultContent: task.finalResult?.resultContent || "",
          conclusion: task.finalResult?.conclusion || ""
        }));
      const labResults = this.labTasks
        .filter((task) => task.visitCaseId === this.visitCase?.id)
        .map((task) => ({
          taskId: task.id,
          itemName: task.itemName,
          status: task.status,
          executionSummary: task.executionSummary || "",
          resultContent: task.finalResult?.resultContent || "",
          conclusion: task.finalResult?.conclusion || ""
        }));
      return {
        visitCaseId: this.visitCase?.id,
        patient: {
          patientId: this.patient.patientId,
          patientName: this.patient.realName,
          gender: this.patient.gender,
          age: this.patient.age,
          birthDate: this.patient.birthDate,
          allergy: this.patientProfile?.allergy || ""
        },
        initialConsultation: home?.initialConsultation || null,
        diagnoses,
        diagnosisSummary: diagnoses.map((item) => item.diagnosisName).join("；"),
        examResults,
        labResults,
        medicalOrders: home?.medicalOrders || [],
        aiSuggestions: home?.aiSuggestions || [],
        preConsultation: home?.patientSummary ? {
          chiefComplaint: home.patientSummary.preConsultationChiefComplaint,
          summary: home.patientSummary.preConsultationSummary,
          triageSummary: home.patientSummary.preConsultationTriageSummary,
          urgency: home.patientSummary.preConsultationUrgency
        } : undefined
      };
    },
    async createPrescription(items: PrescriptionItemDraft[], options: { templateId?: number } = {}) {
      if (!this.visitCase) await this.loadVisitCase();
      const validItems = items
        .map((item) => ({
          ...item,
          drugName: item.drugName?.trim(),
          dosage: item.dosage?.trim(),
          usageMethod: item.usageMethod?.trim(),
          frequency: item.frequency?.trim(),
          remarks: item.remarks?.trim()
        }))
        .filter((item) => item.drugName);
      if (!validItems.length) throw new Error("请至少新增一条处方药品明细");
      const registrationId = this.registration?.id || this.visitCase?.registrationId;
      if (!registrationId) throw new Error("当前就诊缺少挂号单，无法开立处方");
      const primaryDiagnosis = this.recordHome?.diagnoses.find((item) => item.primaryDiagnosis)
        || this.recordHome?.diagnoses[0];
      if (!primaryDiagnosis?.diagnosisName) {
        throw new Error("请先由医生确认诊断，再开立处方");
      }
      this.prescription = await this.run(() => prescriptionApi.create({
        visitCaseId: this.visitCase!.id,
        registrationId,
        patientId: this.patient.patientId,
        departmentId: this.visitCase!.departmentId,
        diagnosisSummary: primaryDiagnosis.diagnosisName,
        templateId: options.templateId,
        items: validItems
      }), "处方草稿已开立");
      this.prescriptions = [this.prescription, ...this.prescriptions.filter((item) => item.id !== this.prescription?.id)];
      this.prescriptionAiReview = undefined;
      return this.prescription;
    },
    async generatePrescriptionAiReview() {
      if (!this.prescription) throw new Error("请先填写并开立处方草稿");
      const review = await this.run(() => prescriptionApi.aiReview(this.prescription!.id, {
        prescriptionId: this.prescription!.id,
        rawResult: JSON.stringify({
          ...this.prescriptionReviewContext(),
          prescription: {
            prescriptionId: this.prescription?.id,
            prescriptionNo: this.prescription?.prescriptionNo,
            templateId: this.prescription?.templateId,
            diagnosisSummary: this.prescription?.diagnosisSummary,
            items: this.prescription?.items || []
          }
        })
      }), "AI 处方审核意见已生成，待医生确认");
      this.prescriptionAiReview = review;
      this.prescription = await prescriptionApi.detail(this.prescription!.id);
      this.prescriptions = [this.prescription, ...this.prescriptions.filter((item) => item.id !== this.prescription?.id)];
      return review;
    },
    async confirmReviewedPrescription(manualOverrideReason?: string) {
      if (!this.prescription) throw new Error("请先开立处方");
      const review = this.prescriptionAiReview || this.prescription.aiReview;
      if (!review?.id || review.reviewStatus !== "READY_FOR_CONFIRM") {
        throw new Error("请先生成 AI 审核意见，医生确认后才能提交处方");
      }
      const riskLevel = String(review.riskLevel || "").trim().toUpperCase();
      const highRisk = !["LOW", "MEDIUM", "低风险", "中风险"].includes(riskLevel);
      const overrideReason = manualOverrideReason?.trim();
      if (highRisk && (!overrideReason || overrideReason.length < 4)) {
        throw new Error("高风险处方必须填写至少 4 个字的医生人工覆盖原因");
      }
      this.prescription = await this.run(() => prescriptionApi.confirm(this.prescription!.id, {
        aiReviewRecordId: review.id,
        manualOverrideReason: highRisk ? overrideReason : undefined
      }), "医生已确认处方，收费单已生成");
      this.prescriptionAiReview = this.prescription.aiReview;
      this.prescriptions = [this.prescription, ...this.prescriptions.filter((item) => item.id !== this.prescription?.id)];
      await this.refreshCurrentVisitBills({ usePatientToken: Boolean(this.patientToken), status: "UNPAID" });
      return this.prescription;
    },
    async withdrawPrescription(reason = "医生撤回未支付处方，需纠错后重开。") {
      if (!this.prescription?.id) throw new Error("暂无可撤回处方");
      this.prescription = await this.run(
        () => prescriptionApi.withdraw(this.prescription!.id, reason),
        "处方撤回已提交"
      );
      this.prescriptionAiReview = this.prescription.aiReview;
      this.prescriptions = [this.prescription, ...this.prescriptions.filter((item) => item.id !== this.prescription?.id)];
      await this.refreshCurrentVisitBills({ usePatientToken: Boolean(this.patientToken), allowStaffQuery: true });
      return this.prescription;
    },
    async reviewAndConfirmPrescription() {
      await this.generatePrescriptionAiReview();
    },
    async refreshPharmacy() {
      this.dispenseOrders = await pharmacyApi.orders();
    },
    async dispenseSelected() {
      await this.refreshPharmacy();
      const order = this.selectedDispenseOrder;
      if (!order) throw new Error("暂无发药单");
      await this.run(async () => {
        await pharmacyApi.prepare(order.id);
        return pharmacyApi.dispense(order.id);
      }, "药房发药完成");
      await this.refreshPharmacy();
    },
    async prepareMedicalRecordArchiveContext(options: { requireArchiveReady?: boolean } = {}) {
      if (!this.visitCase) await this.loadVisitCase();
      const revision = this.visitRevision;
      await this.loadMedicalRecordHome(this.visitCase!.id);
      if (revision !== this.visitRevision) throw new Error("就诊已切换");
      if (this.visitCase?.id) {
        await Promise.allSettled([
          this.refreshDoctorPrescriptionHistory({ visitCaseId: this.visitCase.id }),
          this.refreshCurrentVisitMedicalTechResults(this.visitCase.id),
          this.refreshCurrentVisitTreatmentResults(this.visitCase.id)
        ]);
      }
      if (revision !== this.visitRevision) throw new Error("就诊已切换");
      const home = this.recordHome;
      const visitBills = this.bills.filter((bill) => {
        return bill.patientId === this.patient.patientId
          || bill.visitCaseId === this.visitCase?.id
          || bill.businessId === this.visitCase?.id
          || bill.businessId === this.prescription?.id;
      });
      const currentExamTasks = this.examTasks.filter((task) => task.visitCaseId === this.visitCase?.id);
      const currentLabTasks = this.labTasks.filter((task) => task.visitCaseId === this.visitCase?.id);
      const currentTreatmentTasks = this.treatmentTasks.filter((task) => task.visitCaseId === this.visitCase?.id);
      const prescriptionPaid = !this.prescription || this.prescription.status === "PAID"
        || this.prescription.payment?.paymentStatus === "PAID"
        || (this.prescription.chargeBillId != null && visitBills.some((bill) => bill.id === this.prescription?.chargeBillId && isPaidBill(bill)));
      const dispenseCompleted = !this.prescription || this.dispenseOrders.some((order) => {
        return order.prescriptionId === this.prescription?.id && isDispensedStatus(order.status);
      });
      const hasBillingFacts = visitBills.length > 0 || Boolean(this.prescription?.payment?.paymentStatus);
      const hasMedicalTechFacts = currentExamTasks.length > 0 || currentLabTasks.length > 0;
      const hasTreatmentFacts = currentTreatmentTasks.length > 0;
      const hasDownstreamMedicalOrders = hasMedicalTechFacts || hasTreatmentFacts;
      const hasDispenseFacts = !this.prescription || this.dispenseOrders.some((order) => order.prescriptionId === this.prescription?.id);
      const currentPrescriptions = this.prescriptions.filter((item) => item.visitCaseId === this.visitCase?.id);
      const currentDispenseOrders = this.dispenseOrders.filter((item) => {
        return item.visitCaseId === this.visitCase?.id
          || currentPrescriptions.some((prescription) => prescription.id === item.prescriptionId);
      });
      const checklist = {
        paymentCompleted: hasBillingFacts ? (visitBills.length ? visitBills.every(isPaidBill) : prescriptionPaid) : true,
        refundInProgress: hasBillingFacts ? visitBills.some((bill) => String(bill.status).includes("REFUND")) : false,
        medicalTechResultCompleted: hasMedicalTechFacts ? [...currentExamTasks, ...currentLabTasks].every((task) => isTerminalTaskStatus(task.status)) : true,
        treatmentCompleted: hasTreatmentFacts ? currentTreatmentTasks.every((task) => isTerminalTaskStatus(task.status)) : true,
        dispenseCompleted: hasDispenseFacts ? dispenseCompleted : true,
        notificationFailed: false,
        aiDegraded: Boolean(home?.aiSuggestions.some((item) => {
          return item.contentJson.includes('"mode":"FALLBACK"') || item.contentJson.includes('"status":"DEGRADED"');
        })),
        ragMissed: Boolean(home?.aiSuggestions.some((item) => item.contentJson.includes('"ragHit":false')))
      };
      const blockers: string[] = [];
      if (!home?.workflowStatus.hasInitialConsultation) blockers.push("病历首页未保存");
      if (!home?.workflowStatus.hasDiagnosis) blockers.push("诊断未确认");
      if (hasDownstreamMedicalOrders && !home?.workflowStatus.hasMedicalOrder) blockers.push("医嘱未确认");
      if (hasDownstreamMedicalOrders && !home?.workflowStatus.orderChargeLinked) blockers.push("医嘱收费单未生成");
      if (hasBillingFacts && !checklist.paymentCompleted) blockers.push("仍有费用未完成缴费");
      if (hasMedicalTechFacts && !checklist.medicalTechResultCompleted) blockers.push("检查/检验结果未全部回流");
      if (hasTreatmentFacts && !checklist.treatmentCompleted) blockers.push("处置结果未全部完成");
      if (hasDispenseFacts && this.prescription && !dispenseCompleted) blockers.push("处方未完成发药");
      if (options.requireArchiveReady && blockers.length > 0) {
        throw new Error(`病案归档未就绪：${blockers.join("；")}`);
      }
      const sourceSnapshot = {
        visitCase: this.visitCase,
        patient: {
          patientId: this.patient.patientId,
          patientName: this.patient.realName,
          gender: this.patient.gender,
          age: this.patient.age,
          birthDate: this.patient.birthDate
        },
        preConsultation: home?.patientSummary ? {
          sessionId: home.patientSummary.preConsultationSessionId,
          chiefComplaint: home.patientSummary.preConsultationChiefComplaint,
          summary: home.patientSummary.preConsultationSummary,
          triageSummary: home.patientSummary.preConsultationTriageSummary,
          ragHitSummary: home.patientSummary.preConsultationRagHitSummary,
          urgency: home.patientSummary.preConsultationUrgency
        } : null,
        initialConsultation: home?.initialConsultation || null,
        diagnoses: home?.diagnoses || [],
        medicalOrders: home?.medicalOrders || [],
        prescriptions: currentPrescriptions,
        medicalTechTasks: [...currentExamTasks, ...currentLabTasks],
        treatmentTasks: currentTreatmentTasks,
        dispenseOrders: currentDispenseOrders,
        bills: visitBills.map((bill) => ({
          id: bill.id,
          billNo: bill.billNo,
          businessType: bill.businessType,
          businessId: bill.businessId,
          status: bill.status,
          amount: bill.totalAmount ?? bill.amount,
          paidAmount: bill.paidAmount
        }))
      };
      const hasExamOrLabResults = [...currentExamTasks, ...currentLabTasks].some((task) => {
        const result = task.finalResult;
        return result?.conclusion || result?.resultContent || task.executionSummary;
      });
      const hasTreatmentResults = currentTreatmentTasks.some((task) => task.executionSummary);
      const auxiliaryExamSummary = medicalTechResultSummary([...currentExamTasks, ...currentLabTasks]);
      const treatmentSummary = treatmentResultSummary(currentTreatmentTasks);
      const meaningfulDiagnoses = (home?.diagnoses || [])
        .map((item) => clinicalText(item.diagnosisName))
        .filter(Boolean);
      const content = {
        chiefComplaint: clinicalText(home?.initialConsultation?.chiefComplaint, home?.patientSummary.preConsultationChiefComplaint),
        presentIllness: clinicalText(
          home?.initialConsultation?.presentIllness,
          home?.patientSummary.preConsultationSymptomDescription,
          home?.patientSummary.preConsultationSummary,
          home?.patientSummary.preConsultationTriageSummary
        ),
        pastHistory: clinicalText(home?.patientSummary.preConsultationMedicalHistory, this.patientPreConsultation?.patientId === this.visitCase?.patientId ? this.patientPreConsultation?.medicalHistory : ""),
        physicalExam: clinicalText(home?.initialConsultation?.physicalExam),
        auxiliaryExamSummary: hasExamOrLabResults ? auxiliaryExamSummary : "",
        treatmentSummary: hasTreatmentResults ? treatmentSummary : "",
        diagnosis: meaningfulDiagnoses.join("；"),
        treatmentAdvice: [
          currentPrescriptions.length
            ? `处方 ${currentPrescriptions.map((item) => item.prescriptionNo || item.id).join("、")} 已经医生确认${dispenseCompleted ? "并完成发药" : ""}。`
            : "",
          currentDispenseOrders.length
            ? `发药单 ${currentDispenseOrders.map((item) => item.dispenseNo || item.id).join("、")} 状态：${currentDispenseOrders.map((item) => dispenseStatusText(item.status)).join("、")}。`
            : ""
        ].filter(Boolean).join(" ")
      };
      return {
        home,
        visitBills,
        currentExamTasks,
        currentLabTasks,
        currentTreatmentTasks,
        currentPrescriptions,
        currentDispenseOrders,
        checklist,
        blockers,
        sourceSnapshot,
        content
      };
    },
    async generateMedicalRecordDraft() {
      const context = await this.prepareMedicalRecordArchiveContext();
      const draft = await this.run(() => medicalRecordApi.generate({
        visitCaseId: this.visitCase!.id,
        patientId: this.patient.patientId,
        patientName: this.patient.realName,
        doctorStaffId: this.visitCase!.doctorStaffId,
        departmentId: this.visitCase!.departmentId,
        sourceSnapshot: JSON.stringify(context.sourceSnapshot),
        ragHit: !context.checklist.ragMissed,
        aiDegraded: context.checklist.aiDegraded,
        content: context.content
      }), "AI 病历草稿已生成");
      if (draft.visitCaseId === this.visitCase?.id) this.medicalRecordDraft = draft;
      return draft;
    },
    async saveMedicalRecordDraft(content: Record<string, any>) {
      if (!this.visitCase) await this.loadVisitCase();
      const draft = await medicalRecordApi.saveDraft({
        visitCaseId: this.visitCase!.id,
        patientId: this.patient.patientId,
        patientName: this.patient.realName,
        doctorStaffId: this.visitCase!.doctorStaffId,
        departmentId: this.visitCase!.departmentId,
        content
      });
      if (draft.visitCaseId === this.visitCase?.id) this.medicalRecordDraft = draft;
      return draft;
    },
    async saveConfirmedMedicalRecord(content: Record<string, any>, draftId?: number) {
      if (!this.visitCase) await this.loadVisitCase();
      const revision = this.visitRevision;
      const saved = await this.run(() => medicalRecordApi.save({
        draftId,
        visitCaseId: this.visitCase!.id,
        patientId: this.patient.patientId,
        patientName: this.patient.realName,
        doctorStaffId: this.visitCase!.doctorStaffId,
        departmentId: this.visitCase!.departmentId,
        content
      }), "正式病历已保存");
      if (revision !== this.visitRevision || saved.visitCaseId !== this.visitCase?.id) return;
      this.record = saved;
      const records = await medicalRecordApi.list({ visitCaseId: this.visitCase!.id });
      if (revision !== this.visitRevision) return;
      this.medicalRecords = records;
      this.record = records.find((item) => item.id === this.record?.id) || this.record;
      await this.loadMedicalRecordHome(this.visitCase!.id);
      return this.record;
    },
    async checkCaseArchive() {
      const context = await this.prepareMedicalRecordArchiveContext();
      const check = await this.run(
        () => medicalRecordApi.check(this.visitCase!.id, context.checklist),
        "归档材料检查完成"
      );
      if (check.visitCaseId !== this.visitCase?.id) return;
      this.archiveCheck = check;
      this.archive = check;
      return this.archiveCheck;
    },
    async archiveConfirmedCase() {
      const context = await this.prepareMedicalRecordArchiveContext({ requireArchiveReady: true });
      const id = this.visitCase!.id;
      const check = await medicalRecordApi.check(id, context.checklist);
      if (this.visitCase?.id !== id) return;
      this.archiveCheck = check;
      if (this.archiveCheck?.blocking?.length) {
        throw new Error(`病案归档未就绪：${this.archiveCheck.blocking.map((item: any) => item.message || item.code).join("；")}`);
      }
      const archive = await this.run(() => medicalRecordApi.archive(id, context.checklist));
      if (this.visitCase?.id !== id) return;
      if (archive?.visitCaseId !== id || archive.status !== "ARCHIVED" || !archive.archiveNo) throw new Error("归档结果待核实");
      this.archive = archive;
      this.archiveCheck = archive;
      await Promise.allSettled([
        this.loadMedicalRecordHome(this.visitCase!.id),
        this.refreshPatientArtifacts()
      ]);
      return this.archive;
    },
    async generateRecordAndArchive() {
      const context = await this.prepareMedicalRecordArchiveContext({ requireArchiveReady: true });
      await ElMessageBox.confirm(
        "归档将使用当前已缴费、已回流结果和已发药状态生成正式病案，确认后不可用静态数据替代缺失环节。",
        "确认归档",
        { type: "warning", confirmButtonText: "确认归档", cancelButtonText: "取消" }
      );
      const draft = await this.run(() => medicalRecordApi.generate({
        visitCaseId: this.visitCase!.id,
        patientId: this.patient.patientId,
        patientName: this.patient.realName,
        doctorStaffId: this.visitCase!.doctorStaffId,
        departmentId: this.visitCase!.departmentId,
        sourceSnapshot: JSON.stringify(context.sourceSnapshot),
        ragHit: !context.checklist.ragMissed,
        aiDegraded: context.checklist.aiDegraded,
        content: context.content
      }), "AI 病历已生成");
      this.medicalRecordDraft = draft;
      this.record = await medicalRecordApi.save({
        draftId: draft.id,
        visitCaseId: this.visitCase!.id,
        patientId: this.patient.patientId,
        patientName: this.patient.realName,
        doctorStaffId: this.visitCase!.doctorStaffId,
        departmentId: this.visitCase!.departmentId,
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
      });
      this.archiveCheck = await medicalRecordApi.check(this.visitCase!.id, context.checklist);
      this.archive = await medicalRecordApi.archive(this.visitCase!.id, context.checklist);
      if (this.archive?.status !== "ARCHIVED") throw new Error("归档未完成");
      await Promise.allSettled([
        this.loadMedicalRecordHome(this.visitCase!.id),
        this.refreshPatientArtifacts()
      ]);
      return this.archive;
    },
    async loadAiResources() {
      const [templates, records, docs] = await Promise.all([
        aiApi.promptTemplates(),
        aiApi.records(),
        aiApi.knowledgeDocs()
      ]);
      this.promptTemplates = templates;
      this.aiRecords = records;
      this.knowledgeDocs = docs;
    },
    async runStreamDemo() {
      if (!this.visitCase) await this.loadVisitCase();
      const session = await aiApi.createStream({
        scenario: "MEDICAL_RECORD_DRAFT",
        businessType: "VISIT",
        businessId: String(this.visitCase!.id),
        patientId: this.patient.patientId,
        operatorStaffId: this.visitCase!.doctorStaffId,
        input: { chiefComplaint: "咳嗽咽痛低热" },
        streamMode: "SIMULATED",
        ragEnabled: true
      });
      await aiApi.appendStream(session.streamSessionNo, "患者主诉咳嗽、咽痛两天，", false);
      await aiApi.appendStream(session.streamSessionNo, "考虑急性上呼吸道感染。", true);
      return aiApi.finalStream(session.streamSessionNo);
    },
    async runPatientStreamDemo() {
      await this.ensurePatient();
      const session = await aiApi.createStream({
        scenario: "PRE_CONSULTATION_CHAT",
        businessType: "PRE_CONSULTATION",
        businessId: String(this.patient.patientId || "patient"),
        patientId: this.patient.patientId,
        input: {
          chiefComplaint: this.triage?.summary || "咳嗽、咽痛、低热",
          visitPurpose: "患者端预问诊流式展示"
        },
        streamMode: "MANUAL",
        ragEnabled: true
      });
      await aiApi.appendStream(session.streamSessionNo, "已根据症状整理预问诊摘要：", false);
      await aiApi.appendStream(session.streamSessionNo, "建议优先选择呼吸内科或全科门诊，并关注发热变化。", true);
      const result = await aiApi.finalStream(session.streamSessionNo);
      this.patientStreamText = result?.finalText
        || result?.finalResult?.streamFinal
        || result?.finalContent
        || result?.content
        || JSON.stringify(result, null, 2);
      return result;
    },
    async cancelPatientStreamDemo(reason = "患者端手动取消流式说明") {
      await this.ensurePatient();
      const session = await aiApi.createStream({
        scenario: "PRE_CONSULTATION_CHAT",
        businessType: "PRE_CONSULTATION",
        businessId: String(this.patient.patientId || "patient"),
        patientId: this.patient.patientId,
        input: {
          chiefComplaint: this.triage?.summary || "咳嗽、咽痛、低热",
          visitPurpose: "患者端流式取消演示"
        },
        streamMode: "MANUAL",
        ragEnabled: true
      });
      await aiApi.appendStream(session.streamSessionNo, "正在整理预问诊说明，", false);
      const cancelled = await aiApi.cancelStream(session.streamSessionNo, reason, 1);
      const status = await aiApi.streamStatus(session.streamSessionNo);
      this.patientStreamText = `流式生成已取消：${status?.status || cancelled?.status || "CANCELLED"}；原因：${status?.failureReason || reason}`;
      return status || cancelled;
    },
  }
});
