import { NAV_NODE_MAP, floorLabel } from "./pumchModel";
import type { JourneySnapshot, JourneyTaskSeed } from "./patientJourney";
import {
  buildSchedulePlan,
  findPath,
  type NavMode,
  type PathResult,
  type QueueState,
  type SchedulePlan,
  type ScheduledTaskItem
} from "./pathfinding";

/**
 * Single navigation lifecycle state consumed by SmartNavigationPanel.
 * - normal: unfinished clinical tasks remain.
 * - exit: all clinical tasks are done but the patient is not at the exit yet.
 * - blocked_closed: pending tasks exist but every target room is closed.
 * - completed: all clinical tasks are done and the patient already stands at the exit.
 */
export type PlanState = "normal" | "exit" | "blocked_closed" | "completed";

export interface NavigationPlanInput {
  journey: JourneySnapshot;
  /** Explicit direct-navigation target (3D room click / department search). */
  focusNodeId?: string | null;
  /** Temporary amenity detour target (restroom / water / printer / wheelchair). */
  detourNodeId?: string | null;
  /** Anti-missed-call urgent return target. */
  urgentNodeId?: string | null;
  /** Rooms temporarily closed by the admin console. */
  closedNodeIds?: string[];
  /** Patient's current position node id. */
  currentStartNodeId: string;
  mode: NavMode;
  elderlyAccessible: boolean;
  queueMap: Record<string, QueueState>;
  congestedShaft?: "EAST" | "WEST" | null;
  globalLoadBalance?: boolean;
  /**
   * Previously adopted AI exam ordering. When the candidate exam set is stable
   * this order is kept verbatim so simulation ticks cannot cause tiny reorder
   * churn; the panel clears it on explicit user / admin actions.
   */
  stableExamOrder?: string[];
}

export interface NearCallAlert {
  nodeId: string;
  navTargetNodeId: string;
  label: string;
  queueCount: number;
}

export interface NavigationPlanResult {
  planState: PlanState;
  plan: SchedulePlan;
  tasks: ScheduledTaskItem[];
  nextTarget: ScheduledTaskItem | null;
  activeLegPath: PathResult;
  activeLegNodeIds: string[];
  nearCallAlert: NearCallAlert | null;
  clinicalTaskCount: number;
  completedTasks: JourneyTaskSeed[];
  totalTaskCount: number;
  currentStepNumber: number;
  isExitTask: boolean;
  /** Exam ordering adopted for this evaluation (feed back as `stableExamOrder`). */
  examOrder: string[];
}

/**
 * Resolves the real on-map node for a journey seed: logical placeholders such
 * as `dept_unmapped` carry their physical target in `navTargetNodeId`.
 */
export function seedNavTargetId(seed: JourneyTaskSeed): string | null {
  if (seed.navTargetNodeId && NAV_NODE_MAP[seed.navTargetNodeId]) return seed.navTargetNodeId;
  if (NAV_NODE_MAP[seed.nodeId]) return seed.nodeId;
  return null;
}

function sameIdSet(a: string[], b: string[]): boolean {
  if (a.length !== b.length) return false;
  const set = new Set(a);
  return b.every((id) => set.has(id));
}

function dedupeSeeds(seeds: JourneyTaskSeed[]): JourneyTaskSeed[] {
  const seen = new Set<string>();
  const list: JourneyTaskSeed[] = [];
  for (const seed of seeds) {
    if (seen.has(seed.nodeId)) continue;
    seen.add(seed.nodeId);
    list.push(seed);
  }
  return list;
}

function emptyPlan(
  input: NavigationPlanInput,
  summary: string,
  combinedNodeIds: string[] = []
): SchedulePlan {
  return {
    mode: input.mode,
    elderlyAccessible: input.elderlyAccessible,
    startNodeId: input.currentStartNodeId,
    tasks: [],
    combinedNodeIds: combinedNodeIds.length ? combinedNodeIds : [input.currentStartNodeId],
    totalDistance: 0,
    totalWalkMinutes: 0,
    totalQueueWaitMinutes: 0,
    totalServiceMinutes: 0,
    totalMinutes: 0,
    floorChanges: 0,
    baselineMinutes: 0,
    baselineDistance: 0,
    savedMinutes: 0,
    savedDistance: 0,
    aiSummary: summary,
    steps: []
  };
}

/**
 * Pure navigation plan computation. All mapping (logical seed id -> physical
 * map node), lifecycle-state derivation, task ordering and leg routing happens
 * here so the Vue component only renders the result.
 */
export function computeNavigationPlan(input: NavigationPlanInput): NavigationPlanResult {
  const closedSet = new Set(input.closedNodeIds ?? []);
  const isClosedTarget = (nodeId: string) => closedSet.has(nodeId);

  const seedList = [...input.journey.pendingTasks];
  const seedByNodeId = new Map<string, JourneyTaskSeed>();
  const seedByNavTarget = new Map<string, JourneyTaskSeed>();
  for (const seed of input.journey.allOrderedSeeds) {
    if (!seedByNodeId.has(seed.nodeId)) seedByNodeId.set(seed.nodeId, seed);
    const navId = seedNavTargetId(seed);
    if (navId && !seedByNavTarget.has(navId)) seedByNavTarget.set(navId, seed);
  }

  const seedFor = (nodeId: string, navTargetId?: string): JourneyTaskSeed | null =>
    seedByNodeId.get(nodeId) ?? (navTargetId ? seedByNavTarget.get(navTargetId) ?? null : null);

  const seedLabel = (nodeId: string, navTargetId?: string): string => {
    const seed = seedFor(nodeId, navTargetId);
    return seed?.customLabel || "";
  };

  const pendingSeeds = seedList.filter((seed) => {
    const navId = seedNavTargetId(seed);
    return !isClosedTarget(seed.nodeId) && !(navId && isClosedTarget(navId));
  });

  const allPendingClosed = pendingSeeds.length === 0 && input.journey.pendingTasks.length > 0;
  const clinicalPending = input.journey.pendingTasks.length > 0;

  const hasValidExplicitTarget = Boolean(
    (input.detourNodeId && NAV_NODE_MAP[input.detourNodeId] && !isClosedTarget(input.detourNodeId)) ||
      (input.urgentNodeId && NAV_NODE_MAP[input.urgentNodeId] && !isClosedTarget(input.urgentNodeId)) ||
      (input.focusNodeId && NAV_NODE_MAP[input.focusNodeId] && !isClosedTarget(input.focusNodeId))
  );

  let planState: PlanState;
  if (allPendingClosed && !hasValidExplicitTarget) {
    planState = "blocked_closed";
  } else if (!clinicalPending) {
    if (input.currentStartNodeId === "f1_entrance") {
      planState = hasValidExplicitTarget ? "normal" : "completed";
    } else {
      planState = "exit";
    }
  } else {
    planState = "normal";
  }

  const completedTasks =
    planState === "blocked_closed" ? [] : dedupeSeeds(input.journey.completedTasks);

  const resolvedStart = NAV_NODE_MAP[input.currentStartNodeId]
    ? input.currentStartNodeId
    : "f1_entrance";

  if (planState === "blocked_closed" || planState === "completed") {
    const plan = emptyPlan(
      input,
      planState === "blocked_closed"
        ? "相关诊室临时停诊维护，导航已暂停生成前往路线，请等待恢复开放。"
        : "本次就诊全部完成，祝您早日康复。"
    );
    if (planState === "completed") {
      plan.totalMinutes = 0;
    }
    const legTarget = "f1_entrance";
    const activeLegPath = findPath(
      resolvedStart,
      legTarget,
      input.mode,
      input.elderlyAccessible,
      input.queueMap,
      input.congestedShaft ?? null
    );
    return {
      planState,
      plan,
      tasks: [],
      nextTarget: null,
      activeLegPath,
      activeLegNodeIds:
        activeLegPath.nodeIds.length >= 2
          ? activeLegPath.nodeIds
          : plan.combinedNodeIds,
      nearCallAlert: null,
      clinicalTaskCount: 0,
      completedTasks,
      totalTaskCount: completedTasks.length,
      currentStepNumber: completedTasks.length,
      isExitTask: false,
      examOrder: []
    };
  }

  // ---------------------------------------------------------------
  // Ordered real navigation node ids (dedupe + closed-room validation)
  // ---------------------------------------------------------------
  const orderedIds: string[] = [];
  const identityByNavId = new Map<string, string>();
  const clinicalTagMap = new Map<string, string>();
  let urgentNavId: string | null = null;

  const pushTarget = (id: string | null | undefined, identityId?: string, tag?: string) => {
    if (!id || !NAV_NODE_MAP[id] || isClosedTarget(id) || orderedIds.includes(id)) return;
    orderedIds.push(id);
    identityByNavId.set(id, identityId && identityId !== id ? identityId : id);
    if (tag) clinicalTagMap.set(id, tag);
  };

  pushTarget(input.detourNodeId);
  if (input.urgentNodeId && NAV_NODE_MAP[input.urgentNodeId] && !isClosedTarget(input.urgentNodeId)) {
    urgentNavId = input.urgentNodeId;
    pushTarget(input.urgentNodeId, undefined, "防过号优先");
  }
  pushTarget(input.focusNodeId);

  const pendingByStage = new Map<string, JourneyTaskSeed[]>();
  for (const seed of pendingSeeds) {
    const navId = seedNavTargetId(seed);
    if (!navId) continue;
    const list = pendingByStage.get(seed.stage) ?? [];
    list.push(seed);
    pendingByStage.set(seed.stage, list);
    identityByNavId.set(navId, seed.nodeId);
  }

  for (const seed of [...(pendingByStage.get("REGISTER") ?? []), ...(pendingByStage.get("CONSULT") ?? [])]) {
    pushTarget(seedNavTargetId(seed), seed.nodeId);
  }

  let examOrder: string[] = [];
  const examSeeds = pendingByStage.get("EXAMS") ?? [];
  if (examSeeds.length) {
    const examIds = examSeeds
      .map((seed) => seedNavTargetId(seed))
      .filter((id): id is string => typeof id === "string" && !isClosedTarget(id));
    if (examIds.length) {
      const examStart = orderedIds.length ? orderedIds[orderedIds.length - 1] : resolvedStart;
      const examPlan = buildSchedulePlan(
        examStart,
        examIds,
        input.mode,
        input.elderlyAccessible,
        input.queueMap,
        new Set(),
        input.congestedShaft ?? null,
        input.globalLoadBalance ?? true
      );
      const candidate = examPlan.tasks
        .map((task) => task.nodeId)
        .filter((id) => Boolean(NAV_NODE_MAP[id]) && !isClosedTarget(id));
      const stable = (input.stableExamOrder ?? []).filter((id) =>
        candidate.includes(id)
      );
      if (stable.length && sameIdSet(stable, candidate)) {
        examOrder = [...stable];
      } else {
        examOrder = [...candidate];
      }
      const examTaskById = new Map(examPlan.tasks.map((task) => [task.nodeId, task]));
      // Apply the (hysteresis-stabilised) exam order to the real task sequence,
      // not just the returned hint, so simulation ticks cannot reshuffle stops.
      const appliedExamOrder = [
        ...examOrder,
        ...candidate.filter((id) => !examOrder.includes(id))
      ];
      for (const examNodeId of appliedExamOrder) {
        const task = examTaskById.get(examNodeId);
        if (!orderedIds.includes(examNodeId)) {
          pushTarget(examNodeId, identityByNavId.get(examNodeId), task?.clinicalTag);
        } else if (task?.clinicalTag && !clinicalTagMap.has(examNodeId)) {
          clinicalTagMap.set(examNodeId, task.clinicalTag);
        }
      }
    }
  }

  for (const seed of pendingByStage.get("PHARMACY") ?? []) {
    pushTarget(seedNavTargetId(seed), seed.nodeId);
  }

  // ---------------------------------------------------------------
  // Sequential leg routing + task materialisation
  // ---------------------------------------------------------------
  let cursor = resolvedStart;
  let totalDist = 0;
  let totalWalk = 0;
  let totalWait = 0;
  let totalSvc = 0;
  let totalFloors = 0;
  const combinedNodeIds: string[] = [];
  const steps: string[] = [];
  const tasks: ScheduledTaskItem[] = [];

  const appendLeg = (targetId: string) => {
    const node = NAV_NODE_MAP[targetId];
    const seg = findPath(
      cursor,
      targetId,
      input.mode,
      input.elderlyAccessible,
      input.queueMap,
      input.congestedShaft ?? null
    );
    if (combinedNodeIds.length === 0) combinedNodeIds.push(...seg.nodeIds);
    else combinedNodeIds.push(...seg.nodeIds.slice(1));
    const q = input.queueMap[targetId];
    const wait = q?.waitMinutes ?? 4;
    const svc = node?.serviceMinutes ?? 3;
    totalDist += seg.totalDistance;
    totalWalk += seg.totalMinutes;
    totalWait += wait;
    totalSvc += svc;
    totalFloors += seg.floorChanges;
    steps.push(...seg.steps);
    return { seg, q, wait, svc };
  };

  for (let index = 0; index < orderedIds.length; index++) {
    const navId = orderedIds[index];
    const node = NAV_NODE_MAP[navId];
    if (!node) continue;
    const { seg, q, wait, svc } = appendLeg(navId);
    tasks.push({
      nodeId: identityByNavId.get(navId) ?? navId,
      navTargetNodeId: navId,
      node,
      orderIndex: index + 1,
      queueCount: q?.queueCount ?? 4,
      waitMinutes: wait,
      travelDistanceFromPrev: seg.totalDistance,
      travelMinutesFromPrev: seg.totalMinutes,
      serviceMinutes: svc,
      cumulativeMinutes: Math.round(totalWalk + totalWait + totalSvc),
      congestion: q?.congestion ?? "LOW",
      checkedIn: false,
      reason: input.mode === "SHORTEST_TIME" ? "少排队优先" : "少走路优先",
      clinicalTag: clinicalTagMap.get(navId) || node.clinicalRuleLabel
    });
    cursor = navId;
  }

  let isExitTask = false;
  if (planState === "exit") {
    const exitNode = NAV_NODE_MAP["f1_entrance"];
    if (exitNode) {
      const { seg, q, wait, svc } = appendLeg("f1_entrance");
      tasks.push({
        nodeId: "f1_entrance",
        navTargetNodeId: "f1_entrance",
        node: exitNode,
        orderIndex: tasks.length + 1,
        queueCount: q?.queueCount ?? 0,
        waitMinutes: wait,
        travelDistanceFromPrev: seg.totalDistance,
        travelMinutesFromPrev: seg.totalMinutes,
        serviceMinutes: svc,
        cumulativeMinutes: Math.round(totalWalk + totalWait + totalSvc),
        congestion: q?.congestion ?? "LOW",
        checkedIn: false,
        reason: "离院指引",
        isExitTask: true
      });
      cursor = "f1_entrance";
    }
  }

  // Only treat the active leg as an exit task when the next immediate stop is actually the exit task
  // (e.g., an active focus/detour target placed ahead of the exit task still uses normal check-in/walk).
  isExitTask = Boolean(tasks[0]?.isExitTask);

  const clinicalTaskCount = tasks.filter((task) => !task.isExitTask).length;
  const totalMinutes = Math.round((totalWalk + totalWait + totalSvc) * 10) / 10;
  const plan: SchedulePlan = {
    mode: input.mode,
    elderlyAccessible: input.elderlyAccessible,
    startNodeId: resolvedStart,
    tasks,
    combinedNodeIds: combinedNodeIds.length ? combinedNodeIds : [resolvedStart],
    totalDistance: totalDist,
    totalWalkMinutes: Math.round(totalWalk * 10) / 10,
    totalQueueWaitMinutes: totalWait,
    totalServiceMinutes: totalSvc,
    totalMinutes,
    floorChanges: totalFloors,
    baselineMinutes: totalMinutes,
    baselineDistance: totalDist,
    savedMinutes: 0,
    savedDistance: 0,
    aiSummary:
      planState === "exit"
        ? "全部就诊步骤已完成，请按指引前往 1F 东门离院。"
        : input.journey.stageHeadline,
    steps
  };

  const nextTarget = tasks[0] ?? null;
  const legTarget =
    nextTarget?.navTargetNodeId ?? nextTarget?.nodeId ?? (planState === "exit" ? "f1_entrance" : resolvedStart);
  const activeLegPath = findPath(
    resolvedStart,
    legTarget,
    input.mode,
    input.elderlyAccessible,
    input.queueMap,
    input.congestedShaft ?? null
  );

  let nearCallAlert: NearCallAlert | null = null;
  if (
    input.journey.currentStage !== "REGISTER" &&
    !urgentNavId &&
    tasks.length >= 2
  ) {
    for (const task of tasks.slice(1)) {
      if (task.isExitTask) continue;
      if (task.node.category !== "CLINIC" && task.node.category !== "EXAM") continue;
      if (task.queueCount <= 2) {
        nearCallAlert = {
          nodeId: task.nodeId,
          navTargetNodeId: task.navTargetNodeId ?? task.nodeId,
          label:
            seedLabel(task.nodeId, task.navTargetNodeId) ||
            task.node.shortName ||
            floorLabel(task.node.floor),
          queueCount: task.queueCount
        };
        break;
      }
    }
  }

  const totalTaskCount = completedTasks.length + clinicalTaskCount;
  const currentStepNumber =
    clinicalTaskCount === 0
      ? 0
      : Math.min(clinicalTaskCount + completedTasks.length, completedTasks.length + 1);

  return {
    planState,
    plan,
    tasks,
    nextTarget,
    activeLegPath,
    activeLegNodeIds:
      activeLegPath.nodeIds.length >= 2 ? activeLegPath.nodeIds : plan.combinedNodeIds,
    nearCallAlert,
    clinicalTaskCount,
    completedTasks,
    totalTaskCount,
    currentStepNumber,
    isExitTask,
    examOrder
  };
}
