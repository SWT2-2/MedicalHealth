export type TriagePriority = "EMERGENCY" | "HIGH" | "FASTING" | "NORMAL";

export interface TriageTaskLike {
  itemName?: string | null;
  executionSummary?: string | null;
  departmentName?: string | null;
  sampleCollectedAt?: string | null;
  acceptedAt?: string | null;
  startedAt?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface TriagePriorityDefinition {
  level: TriagePriority;
  label: string;
  rank: number;
}

export interface TriageRankedTask<T extends TriageTaskLike = TriageTaskLike> {
  task: T;
  priority: TriagePriority;
  priorityLabel: string;
  priorityRank: number;
  waitingMinutes: number;
  originalIndex: number;
}

export const TRIAGE_PRIORITY_DEFINITIONS: Record<TriagePriority, TriagePriorityDefinition> = {
  EMERGENCY: { level: "EMERGENCY", label: "急症优先", rank: 0 },
  HIGH: { level: "HIGH", label: "高优优先", rank: 1 },
  FASTING: { level: "FASTING", label: "空腹优先", rank: 2 },
  NORMAL: { level: "NORMAL", label: "常规", rank: 3 }
};

const EMERGENCY_KEYWORDS = [
  "急症", "急诊", "急救", "抢救", "危重", "危急", "高危", "重症", "加急",
  "胸痛", "卒中", "中风", "昏迷", "休克", "呼吸困难", "大出血", "高热", "惊厥",
  "中毒", "严重过敏", "孕产妇", "emergency", "urgent", "critical", "stat"
];

const HIGH_PRIORITY_KEYWORDS = [
  "高优", "优先", "重点", "会诊", "发热", "感染", "疼痛", "儿童", "老年",
  "priority", "high"
];

const FASTING_KEYWORDS = [
  "空腹", "禁食", "晨起", "糖耐量", "ogtt", "fasting"
];

function taskText(task: TriageTaskLike | null | undefined) {
  if (!task) return "";
  return [task.itemName, task.executionSummary, task.departmentName]
    .filter((value): value is string => typeof value === "string" && value.trim().length > 0)
    .join(" ")
    .toLowerCase();
}

export function detectTriagePriority(task: TriageTaskLike | null | undefined): TriagePriorityDefinition {
  const text = taskText(task);
  if (!text) return TRIAGE_PRIORITY_DEFINITIONS.NORMAL;
  if (EMERGENCY_KEYWORDS.some((keyword) => text.includes(keyword))) return TRIAGE_PRIORITY_DEFINITIONS.EMERGENCY;
  if (HIGH_PRIORITY_KEYWORDS.some((keyword) => text.includes(keyword))) return TRIAGE_PRIORITY_DEFINITIONS.HIGH;
  if (FASTING_KEYWORDS.some((keyword) => text.includes(keyword))) return TRIAGE_PRIORITY_DEFINITIONS.FASTING;
  return TRIAGE_PRIORITY_DEFINITIONS.NORMAL;
}

function parseTimestamp(value?: string | null): number | null {
  if (!value) return null;
  const parsed = Date.parse(value);
  return Number.isFinite(parsed) ? parsed : null;
}

export function getTriageWaitingMinutes(
  task: TriageTaskLike | null | undefined,
  now: number = Date.now()
): number {
  if (!task) return 0;
  const referenceNow = Number.isFinite(now) ? now : Date.now();
  const timestamps = [task.createdAt, task.sampleCollectedAt, task.acceptedAt, task.startedAt]
    .map(parseTimestamp)
    .filter((value): value is number => value !== null);
  if (!timestamps.length) {
    const fallback = parseTimestamp(task.updatedAt);
    return fallback === null ? 0 : Math.max(0, Math.floor((referenceNow - fallback) / 60000));
  }
  const earliest = Math.min(...timestamps);
  return Math.max(0, Math.floor((referenceNow - earliest) / 60000));
}

/**
 * Pure front-end priority ordering. The input array is never mutated and the sort is stable.
 */
export function sortTasksByTriage<T extends TriageTaskLike>(
  tasks: readonly T[] | null | undefined,
  now: number = Date.now()
): TriageRankedTask<T>[] {
  if (!Array.isArray(tasks) || !tasks.length) return [];
  return tasks
    .filter((task): task is T => Boolean(task))
    .map((task, originalIndex) => {
      const priority = detectTriagePriority(task);
      return {
        task,
        priority: priority.level,
        priorityLabel: priority.label,
        priorityRank: priority.rank,
        waitingMinutes: getTriageWaitingMinutes(task, now),
        originalIndex
      };
    })
    .sort((left, right) =>
      left.priorityRank - right.priorityRank
      || right.waitingMinutes - left.waitingMinutes
      || left.originalIndex - right.originalIndex
    );
}
