import { matchDepartmentToNodeId, NAV_NODE_MAP } from "./pumchModel";
import type {
  ChargeBill,
  DispenseOrder,
  MedicalTask,
  PrescriptionRecord,
  RegistrationRecord,
  TreatmentTask,
  VisitCase,
  VisitOverview
} from "../../types";

export type JourneyStageKey = "REGISTER" | "CONSULT" | "EXAMS" | "PHARMACY" | "EXIT";

export interface JourneyStageProgress {
  key: JourneyStageKey;
  label: string;
  status: "done" | "active" | "upcoming" | "skipped";
}

export interface JourneyTaskSeed {
  nodeId: string;
  /** Optional real navigation node when `nodeId` is a logical/unmapped placeholder. */
  navTargetNodeId?: string;
  stage: JourneyStageKey;
  customLabel?: string;
  done: boolean;
  portalTab?: "triage" | "register" | "queue" | "billing" | "medicine" | "record";
  portalActionLabel?: string;
}

export interface JourneySnapshot {
  isLiveWorkflow: boolean;
  currentStage: JourneyStageKey;
  stageBadge: string;
  stageHeadline: string;
  unpaidCount: number;
  stages: JourneyStageProgress[];
  /** Node IDs that are still pending and should be navigated/scheduled */
  pendingTasks: JourneyTaskSeed[];
  /** Completed steps for clean timeline display */
  completedTasks: JourneyTaskSeed[];
  /** Fixed clinical phase before multi-exam AI optimization (e.g. register or consult first) */
  allOrderedSeeds: JourneyTaskSeed[];
}

export interface WorkflowNavInput {
  triageDepartment?: string;
  registration?: RegistrationRecord;
  registrations: RegistrationRecord[];
  bills: ChargeBill[];
  examTasks: MedicalTask[];
  labTasks: MedicalTask[];
  treatmentTasks: TreatmentTask[];
  prescriptions: PrescriptionRecord[];
  dispenseOrders: DispenseOrder[];
  /** Deprecated: retained for caller compatibility only; never affects journey completion. */
  hasArchivedRecord?: boolean;
  visitCaseId?: number;
  visitOverviews?: VisitOverview[];
}

export function resolveActiveVisitCaseId(
  registration: RegistrationRecord | undefined,
  registrations: RegistrationRecord[],
  visitCase?: VisitCase,
  visitOverviews?: VisitOverview[]
): number | undefined {
  const latestReg = [registration, ...registrations]
    .filter((r): r is RegistrationRecord => Boolean(r))
    .sort((a, b) => (b.id ?? 0) - (a.id ?? 0))[0];
  if (!latestReg || String(latestReg.status || "").toUpperCase() === "CANCELLED") {
    return undefined;
  }
  if (visitCase && visitCase.registrationId === latestReg.id) {
    return visitCase.id;
  }
  const matchedOverview = visitOverviews?.find((item) => item.registrationId === latestReg.id);
  return matchedOverview?.visitCaseId;
}

/**
 * Stable identifier for the current journey plan, used to decide whether a
 * cached AI live snapshot still belongs to the current journey.
 */
export function journeySignature(journey: JourneySnapshot): string {
  return [
    journey.currentStage,
    journey.stageBadge,
    ...journey.pendingTasks.map((task) => task.navTargetNodeId || task.nodeId)
  ].join("|");
}

const TERMINAL_TASK_KEYWORDS = ["COMPLETED", "FINISHED", "REPORTED", "FINAL_RESULT", "DONE"];

const REG_COMPLETED_STATUSES = new Set([
  "WAITING",
  "CALLED",
  "SKIPPED",
  "IN_CONSULTATION",
  "COMPLETED",
  "DONE",
  "ORDER_CONFIRMED"
]);

const REG_PAYMENT_PENDING_STATUSES = new Set(["WAIT_PAY_BILL_PENDING", "WAITING_PAYMENT"]);

function isTaskDone(status?: string): boolean {
  const s = String(status || "").toUpperCase();
  return TERMINAL_TASK_KEYWORDS.some((k) => s.includes(k));
}

function isDispenseDone(status?: string): boolean {
  const s = String(status || "").toUpperCase();
  return s === "DISPENSED" || s === "COMPLETED";
}

/**
 * Backward-compatible alias. Department mapping now lives solely in pumchModel
 * and returns null for unknown / excluded departments (never a fake default).
 */
export function mapDepartmentToNodeId(deptName?: string | null): string | null {
  return matchDepartmentToNodeId(deptName);
}

export function mapMedicalItemToNodeId(itemName?: string, kind?: "EXAM" | "LAB" | "TREATMENT"): string {
  const name = String(itemName || "").toUpperCase();
  const hasLatinImagingAbbrev = /(?<![A-Z])(CT|MRI|DR)(?![A-Z])/.test(name);
  if (
    hasLatinImagingAbbrev ||
    name.includes("核磁") ||
    name.includes("X线") ||
    name.includes("胸片") ||
    name.includes("放射")
  ) {
    return "b1_radiology";
  }
  if (name.includes("胃镜") || name.includes("肠镜") || name.includes("支气管镜") || name.includes("内镜")) {
    return "f5_endoscopy";
  }
  if (name.includes("超声") || name.includes("B超") || name.includes("彩超")) {
    return name.includes("心") ? "f2_internal_exam" : "f3_ultrasound";
  }
  if (name.includes("心电") || name.includes("肺功能") || name.includes("平板") || name.includes("血气")) {
    return "f2_internal_exam";
  }
  if (name.includes("血压")) {
    return "f2_internal_exam";
  }
  if (name.includes("血") || name.includes("生化") || name.includes("尿") || name.includes("检验") || name.includes("化验")) {
    return "f2_blood";
  }
  if (name.includes("PICC") || name.includes("输液") || name.includes("换药") || name.includes("雾化") || name.includes("注射")) {
    return "f2_picc";
  }
  if (kind === "LAB") return "f2_blood";
  if (kind === "TREATMENT") return "f2_picc";
  return "f2_internal_exam";
}

/**
 * Builds the patient's real end-to-end hospital navigation journey from live workflow state.
 * Falls back cleanly to a realistic full-process demo journey when running standalone (/nav-demo)
 * or before the patient has started a clinical order in the portal.
 */
export function buildPatientJourney(
  wf: WorkflowNavInput,
  localCompletedNodeIds: Set<string>,
  demoFallback: boolean
): JourneySnapshot {
  const unpaidCount = wf.bills.filter((b) => b.status === "UNPAID").length;

  // Always resolve the newest registration by ID. Historical COMPLETED records
  // must never shadow a newer CANCELLED / payment-pending registration.
  const latestReg = [wf.registration, ...wf.registrations]
    .filter((r): r is RegistrationRecord => Boolean(r))
    .sort((a, b) => (b.id ?? 0) - (a.id ?? 0))[0];
  const latestStatus = String(latestReg?.status || "").toUpperCase();
  const latestPaymentStatus = String(latestReg?.paymentStatus || "").toUpperCase();

  let activeReg: RegistrationRecord | undefined = latestReg;
  let regDone = false;
  let regPaymentPending = false;

  if (!latestReg) {
    activeReg = undefined;
    regDone = false;
  } else if (latestStatus === "CANCELLED") {
    activeReg = undefined;
    regDone = false;
  } else if (REG_COMPLETED_STATUSES.has(latestStatus)) {
    regDone = true;
  } else if (REG_PAYMENT_PENDING_STATUSES.has(latestStatus) || latestPaymentStatus === "UNPAID") {
    // Keep the registration for context, but surface a pending-payment prompt.
    regDone = false;
    regPaymentPending = true;
  } else {
    regDone = false;
  }

  const hasRealClinicalData = Boolean(
    activeReg ||
    wf.examTasks.length ||
    wf.labTasks.length ||
    wf.treatmentTasks.length ||
    wf.prescriptions.length ||
    wf.dispenseOrders.length
  );

  // Full-process demo journey (used on /nav-demo or when explicitly previewing full journey)
  if (!hasRealClinicalData && demoFallback) {
    const demoDeptName = String(wf.triageDepartment || "呼吸内科").trim() || "呼吸内科";
    const clinicNodeId =
      matchDepartmentToNodeId(demoDeptName) ??
      matchDepartmentToNodeId("呼吸内科") ??
      "f3_resp";
    const seeds: JourneyTaskSeed[] = [
      {
        nodeId: "f1_register",
        stage: "REGISTER",
        customLabel: "1F 挂号与自助报到",
        done: localCompletedNodeIds.has("f1_register"),
        portalTab: "register",
        portalActionLabel: "去线上挂号"
      },
      {
        nodeId: clinicNodeId,
        stage: "CONSULT",
        customLabel: `${NAV_NODE_MAP[clinicNodeId]?.shortName || "呼吸内科"} · 看医生`,
        done: localCompletedNodeIds.has(clinicNodeId),
        portalTab: "queue",
        portalActionLabel: "查看候诊叫号"
      },
      {
        nodeId: "f2_blood",
        stage: "EXAMS",
        customLabel: "抽血检验（空腹优先）",
        done: localCompletedNodeIds.has("f2_blood"),
        portalTab: "medicine"
      },
      {
        nodeId: "f2_internal_exam",
        stage: "EXAMS",
        customLabel: "心电图 / 肺功能检查",
        done: localCompletedNodeIds.has("f2_internal_exam"),
        portalTab: "medicine"
      },
      {
        nodeId: "f3_ultrasound",
        stage: "EXAMS",
        customLabel: "超声检查",
        done: localCompletedNodeIds.has("f3_ultrasound"),
        portalTab: "medicine"
      },
      {
        nodeId: "b1_radiology",
        stage: "EXAMS",
        customLabel: "胸部 CT 影像检查",
        done: localCompletedNodeIds.has("b1_radiology"),
        portalTab: "medicine"
      },
      {
        nodeId: "f1_pharmacy",
        stage: "PHARMACY",
        customLabel: "1F 门诊药房取药",
        done: localCompletedNodeIds.has("f1_pharmacy"),
        portalTab: "medicine",
        portalActionLabel: "查看取药码"
      }
    ];
    return finalizeSnapshot(seeds, false, unpaidCount);
  }

  // Live HIS workflow mode
  const seeds: JourneyTaskSeed[] = [];
  const hasActiveReg = Boolean(activeReg);
  const rawDept = String(activeReg?.departmentName || wf.triageDepartment || "").trim();
  const clinicNodeId = rawDept ? matchDepartmentToNodeId(rawDept) : null;
  const hasConsult = Boolean(activeReg) || Boolean(rawDept);

  // Orders are only meaningful for the currently active visit.
  const matchedOverview = activeReg
    ? wf.visitOverviews?.find((item) => item.registrationId === activeReg.id)
    : undefined;
  const effectiveVisitCaseId = wf.visitCaseId ?? matchedOverview?.visitCaseId;
  // A returning patient who just created a new registration has historical visitOverviews
  // but no VisitCase for the new registration yet; do not let older visit tasks bleed in.
  const awaitingNewVisitCase = Boolean(
    hasActiveReg &&
      effectiveVisitCaseId == null &&
      wf.visitOverviews &&
      wf.visitOverviews.length > 0
  );
  const canAttachOrders = hasActiveReg && !awaitingNewVisitCase;
  const matchesVisit = (id?: number | null) =>
    effectiveVisitCaseId == null || id == null || id === effectiveVisitCaseId;

  const visitExamTasks = canAttachOrders
    ? wf.examTasks.filter((task) => matchesVisit(task.visitCaseId))
    : [];
  const visitLabTasks = canAttachOrders
    ? wf.labTasks.filter((task) => matchesVisit(task.visitCaseId))
    : [];
  const visitTreatmentTasks = canAttachOrders
    ? wf.treatmentTasks.filter((task) => matchesVisit(task.visitCaseId))
    : [];
  const visitPrescriptions = canAttachOrders
    ? wf.prescriptions.filter((prescription) => matchesVisit(prescription.visitCaseId))
    : [];
  const selectedPrescriptionIds = new Set(visitPrescriptions.map((prescription) => prescription.id));
  const visitDispenseOrders = canAttachOrders
    ? wf.dispenseOrders.filter(
        (order) =>
          effectiveVisitCaseId == null ||
          order.visitCaseId == null ||
          order.visitCaseId === effectiveVisitCaseId ||
          selectedPrescriptionIds.has(order.prescriptionId)
      )
    : [];

  // Stage 1: Registration / registration-fee payment
  let regLabel = "1F 门诊大厅挂号 / 自助机";
  let regTab: JourneyTaskSeed["portalTab"] = "register";
  let regAction = "线上挂号";
  if (activeReg && regDone) {
    regLabel = `已挂号 · ${activeReg.departmentName || "门诊"}`;
  } else if (activeReg && !regDone) {
    if (regPaymentPending) {
      regLabel = `已选号 · ${activeReg.departmentName || "门诊"}（待完成挂号缴费）`;
      regTab = "billing";
      regAction = "去缴费";
    } else {
      regLabel = `1F 门诊大厅挂号 · ${activeReg.departmentName || "门诊"}（待完成挂号）`;
    }
  }
  seeds.push({
    nodeId: "f1_register",
    stage: "REGISTER",
    customLabel: regLabel,
    done: regDone || localCompletedNodeIds.has("f1_register"),
    portalTab: regTab,
    portalActionLabel: regAction
  });

  // Stage 2: See Doctor
  const regStatus = String(activeReg?.status || "").toUpperCase();
  const hasOrdersAfterConsult = Boolean(
    visitExamTasks.length ||
    visitLabTasks.length ||
    visitTreatmentTasks.length ||
    visitPrescriptions.length ||
    visitDispenseOrders.length
  );
  const consultSeedId = clinicNodeId ?? "dept_unmapped";
  // Archived historical records must never mark the current consultation complete,
  // and IN_CONSULTATION alone is not a completed consultation.
  const consultDone =
    hasOrdersAfterConsult ||
    regStatus === "COMPLETED" ||
    regStatus === "DONE" ||
    localCompletedNodeIds.has(consultSeedId);

  if (hasConsult) {
    const consultDeptLabel = rawDept || "门诊";
    if (clinicNodeId) {
      seeds.push({
        nodeId: clinicNodeId,
        stage: "CONSULT",
        customLabel: activeReg
          ? `${activeReg.departmentName || consultDeptLabel} · ${activeReg.doctorName || "门诊看诊"}`
          : `${NAV_NODE_MAP[clinicNodeId]?.shortName || consultDeptLabel} · 看医生`,
        done: consultDone,
        portalTab: "queue",
        portalActionLabel: "候诊叫号"
      });
    } else {
      seeds.push({
        nodeId: "dept_unmapped",
        navTargetNodeId: "f1_register",
        stage: "CONSULT",
        customLabel: `1F 综合服务台 · ${consultDeptLabel}导诊`,
        done: consultDone,
        portalTab: "queue",
        portalActionLabel: "候诊叫号"
      });
    }
  }

  // Stage 3: Exams / Labs / Treatments (deduplicated by nodeId, preserving real item names)
  const examMap = new Map<string, { names: string[]; allDone: boolean }>();
  const registerMedicalTask = (itemName: string, status: string | undefined, kind: "EXAM" | "LAB" | "TREATMENT") => {
    const nodeId = mapMedicalItemToNodeId(itemName, kind);
    const done = isTaskDone(status) || localCompletedNodeIds.has(nodeId);
    const prev = examMap.get(nodeId);
    if (!prev) {
      examMap.set(nodeId, { names: [itemName || "检查项目"], allDone: done });
    } else {
      if (itemName && !prev.names.includes(itemName)) prev.names.push(itemName);
      prev.allDone = prev.allDone && done;
    }
  };

  for (const t of visitExamTasks) registerMedicalTask(t.itemName || "影像/功能检查", t.status, "EXAM");
  for (const t of visitLabTasks) registerMedicalTask(t.itemName || "化验检验", t.status, "LAB");
  for (const t of visitTreatmentTasks) registerMedicalTask(t.itemName || "门诊处置", t.status, "TREATMENT");

  for (const [nodeId, info] of examMap.entries()) {
    seeds.push({
      nodeId,
      stage: "EXAMS",
      customLabel: info.names.slice(0, 2).join(" / "),
      done: info.allDone,
      portalTab: "medicine",
      portalActionLabel: "查看检查单"
    });
  }

  // Standard demo stops are injected ONLY in demo mode — never for a real patient.
  if (examMap.size === 0 && demoFallback) {
    const standardExams: Array<{ nodeId: string; label: string }> = [
      { nodeId: "f2_blood", label: "抽血检验（空腹优先）" },
      { nodeId: "f2_internal_exam", label: "心电图 / 肺功能检查" },
      { nodeId: "f3_ultrasound", label: "超声检查" },
      { nodeId: "b1_radiology", label: "胸部 CT 影像检查" }
    ];
    for (const ex of standardExams) {
      seeds.push({
        nodeId: ex.nodeId,
        stage: "EXAMS",
        customLabel: ex.label,
        done: localCompletedNodeIds.has(ex.nodeId),
        portalTab: "medicine",
        portalActionLabel: "查看检查单"
      });
    }
  }

  // Stage 4: Pharmacy (only when there are active prescriptions / dispense orders)
  const eligibleDispenseOrders = visitDispenseOrders.filter((order) => {
    const status = String(order.status || "").toUpperCase();
    const returnStatus = String(order.returnStatus || "").toUpperCase();
    return status !== "CANCELLED" && returnStatus !== "RETURNED";
  });
  const hasEligibleDispense = eligibleDispenseOrders.length > 0;
  const hasPrescriptions = visitPrescriptions.length > 0;

  if (hasEligibleDispense || hasPrescriptions) {
    if (hasEligibleDispense) {
      const allDispensed = eligibleDispenseOrders.every((order) => isDispenseDone(order.status));
      seeds.push({
        nodeId: "f1_pharmacy",
        stage: "PHARMACY",
        customLabel: "1F 门诊药房取药",
        done: allDispensed || localCompletedNodeIds.has("f1_pharmacy"),
        portalTab: "medicine",
        portalActionLabel: "取药详情"
      });
    } else {
      // Prescriptions without dispense orders: decide billing vs medicine from
      // prescription-specific bills / payment state, not the global unpaid count.
      const hasUnpaidPrescription = visitPrescriptions.some((prescription) => {
        const unpaidBill =
          prescription.chargeBillId != null &&
          wf.bills.some(
            (bill) =>
              bill.id === prescription.chargeBillId && String(bill.status || "").toUpperCase() === "UNPAID"
          );
        const paymentUnpaid =
          String(prescription.payment?.paymentStatus || "").toUpperCase() === "UNPAID";
        return unpaidBill || paymentUnpaid;
      });
      seeds.push({
        nodeId: "f1_pharmacy",
        stage: "PHARMACY",
        customLabel: "1F 门诊药房取药（待缴费/待药房接单）",
        done: localCompletedNodeIds.has("f1_pharmacy"),
        portalTab: hasUnpaidPrescription ? "billing" : "medicine",
        portalActionLabel: hasUnpaidPrescription ? "去缴费" : "查看处方"
      });
    }
  }

  return finalizeSnapshot(seeds, true, unpaidCount);
}

function finalizeSnapshot(
  seeds: JourneyTaskSeed[],
  isLiveWorkflow: boolean,
  unpaidCount: number
): JourneySnapshot {
  const completedTasks = seeds.filter((s) => s.done);
  const pendingTasks = seeds.filter((s) => !s.done);

  let currentStage: JourneyStageKey = "EXIT";
  if (pendingTasks.length > 0) {
    currentStage = pendingTasks[0].stage;
  }

  const stageOrder: Array<{ key: JourneyStageKey; label: string }> = [
    { key: "REGISTER", label: "挂号" },
    { key: "CONSULT", label: "看医生" },
    { key: "EXAMS", label: "做检查" },
    { key: "PHARMACY", label: "取药" }
  ];

  const activeIdx =
    currentStage === "EXIT"
      ? stageOrder.length
      : stageOrder.findIndex((s) => s.key === currentStage);

  const stages: JourneyStageProgress[] = stageOrder.map((s, idx) => {
    const stageSeeds = seeds.filter((seed) => seed.stage === s.key);
    if (isLiveWorkflow && stageSeeds.length === 0) {
      return { key: s.key, label: s.label, status: "skipped" };
    }
    if (stageSeeds.length > 0 && stageSeeds.every((seed) => seed.done)) {
      return { key: s.key, label: s.label, status: "done" };
    }
    return {
      key: s.key,
      label: s.label,
      status: idx < activeIdx ? "done" : idx === activeIdx ? "active" : "upcoming"
    };
  });

  const badgeMap: Record<JourneyStageKey, string> = {
    REGISTER: "第 1 步 · 挂号报到",
    CONSULT: "第 2 步 · 门诊看医生",
    EXAMS: "第 3 步 · AI 调度检查",
    PHARMACY: "第 4 步 · 门诊取药",
    EXIT: "就诊已完成"
  };

  const headlineMap: Record<JourneyStageKey, string> = {
    REGISTER: "已进入门诊楼，先为您指引挂号",
    CONSULT: "挂号已完成，正指引前往诊室看医生",
    EXAMS: "AI 已按您的偏好与实时排队优化检查顺序",
    PHARMACY: "检查已完成，请前往 1F 门诊药房取药",
    EXIT: "本次就诊全部完成，祝您早日康复"
  };

  return {
    isLiveWorkflow,
    currentStage,
    stageBadge: badgeMap[currentStage],
    stageHeadline: headlineMap[currentStage],
    unpaidCount,
    stages,
    pendingTasks,
    completedTasks,
    allOrderedSeeds: seeds
  };
}
