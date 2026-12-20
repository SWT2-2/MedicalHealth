import { NAV_NODE_MAP } from "./pumchModel";
import type { ChargeBill, DispenseOrder, MedicalTask, PrescriptionRecord, RegistrationRecord, TreatmentTask } from "../../types";

export type JourneyStageKey = "REGISTER" | "CONSULT" | "EXAMS" | "PHARMACY" | "EXIT";

export interface JourneyStageProgress {
  key: JourneyStageKey;
  label: string;
  status: "done" | "active" | "upcoming";
}

export interface JourneyTaskSeed {
  nodeId: string;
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
  hasArchivedRecord: boolean;
}

const TERMINAL_TASK_KEYWORDS = ["COMPLETED", "FINISHED", "REPORTED", "FINAL_RESULT", "DONE"];

function isTaskDone(status?: string): boolean {
  const s = String(status || "").toUpperCase();
  return TERMINAL_TASK_KEYWORDS.some((k) => s.includes(k));
}

function isDispenseDone(status?: string): boolean {
  const s = String(status || "").toUpperCase();
  return s === "DISPENSED" || s === "COMPLETED";
}

export function mapDepartmentToNodeId(deptName?: string): string {
  const name = String(deptName || "").trim();
  if (!name) return "f3_resp";
  if (name.includes("急诊")) return "f1_emergency";
  if (name.includes("心") || name.includes("循环")) return "f2_cardio";
  if (name.includes("呼吸") || name.includes("肺")) return "f3_resp";
  if (name.includes("消化") || name.includes("胃") || name.includes("内分泌")) return "f3_gastro";
  if (name.includes("儿")) return "f4_pediatrics";
  if (name.includes("卫干")) return "f4_weigan";
  if (name.includes("皮肤") || name.includes("激光")) return "f5_derm";
  if (name.includes("神经") || name.includes("风湿") || name.includes("免疫")) return "f6_neuro";
  if (name.includes("中医") || name.includes("针灸")) return "f7_tcm";
  if (name.includes("特需")) return "f8_vip";
  if (name.includes("外科") || name.includes("骨科") || name.includes("普外")) return "f1_surgery";
  return "f3_resp";
}

export function mapMedicalItemToNodeId(itemName?: string, kind?: "EXAM" | "LAB" | "TREATMENT"): string {
  const name = String(itemName || "").toUpperCase();
  if (name.includes("CT") || name.includes("MRI") || name.includes("核磁") || name.includes("X线") || name.includes("DR") || name.includes("胸片") || name.includes("放射")) {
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
  const activeReg = wf.registration || wf.registrations.find((r) => String(r.status).toUpperCase() !== "CANCELLED");
  const unpaidCount = wf.bills.filter((b) => b.status === "UNPAID").length;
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
    const clinicNodeId = mapDepartmentToNodeId(wf.triageDepartment || "呼吸内科");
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
  const clinicNodeId = mapDepartmentToNodeId(activeReg?.departmentName || wf.triageDepartment);
  const regDone = Boolean(activeReg);

  // Stage 1: Registration
  seeds.push({
    nodeId: "f1_register",
    stage: "REGISTER",
    customLabel: regDone ? `已挂号 · ${activeReg?.departmentName || "门诊"}` : "1F 门诊大厅挂号 / 自助机",
    done: regDone || localCompletedNodeIds.has("f1_register"),
    portalTab: "register",
    portalActionLabel: "线上挂号"
  });

  // Stage 2: See Doctor
  const regStatus = String(activeReg?.status || "").toUpperCase();
  const hasOrdersAfterConsult = Boolean(
    wf.examTasks.length ||
    wf.labTasks.length ||
    wf.treatmentTasks.length ||
    wf.prescriptions.length ||
    wf.dispenseOrders.length ||
    wf.hasArchivedRecord
  );
  const consultDone =
    hasOrdersAfterConsult ||
    regStatus === "COMPLETED" ||
    regStatus === "DONE" ||
    localCompletedNodeIds.has(clinicNodeId);

  seeds.push({
    nodeId: clinicNodeId,
    stage: "CONSULT",
    customLabel: activeReg
      ? `${activeReg.departmentName} · ${activeReg.doctorName || "门诊看诊"}`
      : `${NAV_NODE_MAP[clinicNodeId]?.shortName || "推荐科室"} · 看医生`,
    done: consultDone,
    portalTab: "queue",
    portalActionLabel: "候诊叫号"
  });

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

  for (const t of wf.examTasks) registerMedicalTask(t.itemName || "影像/功能检查", t.status, "EXAM");
  for (const t of wf.labTasks) registerMedicalTask(t.itemName || "化验检验", t.status, "LAB");
  for (const t of wf.treatmentTasks) registerMedicalTask(t.itemName || "门诊处置", t.status, "TREATMENT");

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

  // When HIS has no doctor-issued exams yet, provide standard clinical exam stops so
  // patients & demos can preview and walk through the full 4-stage journey step by step.
  if (examMap.size === 0) {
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

  // Stage 4: Pharmacy (always present as final clinical stage)
  const hasPharmacy = wf.dispenseOrders.length > 0 || wf.prescriptions.length > 0;
  const allDispensed =
    hasPharmacy && wf.dispenseOrders.length > 0
      ? wf.dispenseOrders.every((d) => isDispenseDone(d.status))
      : false;
  seeds.push({
    nodeId: "f1_pharmacy",
    stage: "PHARMACY",
    customLabel: "1F 门诊药房取药",
    done: allDispensed || localCompletedNodeIds.has("f1_pharmacy"),
    portalTab: "medicine",
    portalActionLabel: "取药详情"
  });

  return finalizeSnapshot(seeds, hasRealClinicalData, unpaidCount);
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

  const stages: JourneyStageProgress[] = stageOrder.map((s, idx) => ({
    key: s.key,
    label: s.label,
    status: idx < activeIdx ? "done" : idx === activeIdx ? "active" : "upcoming"
  }));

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
