import {
  floorLabel,
  NAV_EDGES,
  NAV_NODE_MAP,
  NAV_NODES,
  type AmenityKind,
  type NavEdge,
  type NavNode
} from "./pumchModel";

export type NavMode = "SHORTEST_DISTANCE" | "SHORTEST_TIME";

export interface QueueState {
  nodeId: string;
  queueCount: number;
  enRouteCount?: number; // patients currently walking toward this room
  waitMinutes: number;
  saturationPct?: number; // projected load / capacity * 100
  congestion: "LOW" | "MEDIUM" | "HIGH";
  trend: "UP" | "DOWN" | "FLAT";
}

export interface RouteSegment {
  from: string;
  to: string;
  distance: number;
  walkMinutes: number;
  edgeType: NavEdge["type"];
}

export interface PathResult {
  nodeIds: string[];
  segments: RouteSegment[];
  totalDistance: number; // meters
  walkMinutes: number;
  elevatorWaitMinutes: number;
  floorChanges: number;
  totalMinutes: number;
  steps: string[];
  reachable: boolean;
}

export interface ScheduledTaskItem {
  nodeId: string;
  node: NavNode;
  orderIndex: number;
  queueCount: number;
  waitMinutes: number;
  travelDistanceFromPrev: number;
  travelMinutesFromPrev: number;
  serviceMinutes: number;
  cumulativeMinutes: number;
  congestion: QueueState["congestion"];
  checkedIn: boolean;
  reason: string;
  clinicalTag?: string;
  isExitTask?: boolean;
  navTargetNodeId?: string;
}

export interface SchedulePlan {
  mode: NavMode;
  elderlyAccessible: boolean;
  startNodeId: string;
  tasks: ScheduledTaskItem[];
  combinedNodeIds: string[];
  totalDistance: number;
  totalWalkMinutes: number;
  totalQueueWaitMinutes: number;
  totalServiceMinutes: number;
  totalMinutes: number;
  floorChanges: number;
  baselineMinutes: number;
  baselineDistance: number;
  savedMinutes: number;
  savedDistance: number;
  aiSummary: string;
  steps: string[];
}

// Build undirected adjacency list
const ADJACENCY: Record<string, Array<{ to: string; edge: NavEdge }>> = {};
for (const edge of NAV_EDGES) {
  if (!ADJACENCY[edge.from]) ADJACENCY[edge.from] = [];
  if (!ADJACENCY[edge.to]) ADJACENCY[edge.to] = [];
  ADJACENCY[edge.from].push({ to: edge.to, edge });
  ADJACENCY[edge.to].push({ to: edge.from, edge });
}

export function buildInitialQueueMap(): Record<string, QueueState> {
  const map: Record<string, QueueState> = {};
  for (const node of Object.values(NAV_NODE_MAP)) {
    const q = node.defaultQueue ?? 0;
    const svc = node.serviceMinutes ?? 2;
    const wait = q > 0 ? Math.max(1, Math.round(q * svc * 0.45)) : 0;
    map[node.id] = {
      nodeId: node.id,
      queueCount: q,
      waitMinutes: wait,
      congestion: wait >= 18 || q >= 15 ? "HIGH" : wait >= 8 || q >= 8 ? "MEDIUM" : "LOW",
      trend: "FLAT"
    };
  }
  return map;
}

export function computeQueueCongestion(queueCount: number, waitMinutes: number): QueueState["congestion"] {
  if (waitMinutes >= 18 || queueCount >= 15) return "HIGH";
  if (waitMinutes >= 8 || queueCount >= 8) return "MEDIUM";
  return "LOW";
}

const ELEVATOR_CONTINUATION_MINUTES = 0.15;
const ELEVATOR_CONGESTION_PENALTY_MINUTES = 4.5;

export function floorIndex(floor: number): number {
  // Continuous floor ordinal: B1 = 0, 1F = 1 ... 8F = 8.
  return floor < 0 ? 0 : floor;
}

export function heuristic(a: NavNode, b: NavNode): number {
  const d2d = Math.hypot(a.x - b.x, a.z - b.z);
  const dFloor = Math.abs(floorIndex(a.floor) - floorIndex(b.floor)) * 4.5;
  return d2d + dFloor;
}

function elevatorShaftOf(nodeId: string): "EAST" | "WEST" | null {
  if (nodeId.includes("_elev_e")) return "EAST";
  if (nodeId.includes("_elev_w")) return "WEST";
  return null;
}

function elevatorCongestionPenalty(
  nodeId: string,
  congestedShaft: "EAST" | "WEST" | null
): number {
  if (!congestedShaft) return 0;
  return elevatorShaftOf(nodeId) === congestedShaft ? ELEVATOR_CONGESTION_PENALTY_MINUTES : 0;
}

function stateKey(nodeId: string, inShaft: boolean): string {
  return `${nodeId}|${inShaft ? "1" : "0"}`;
}

function stateNodeId(key: string): string {
  return key.split("|")[0] || "";
}

function unreachablePath(reason: string): PathResult {
  return {
    nodeIds: [],
    segments: [],
    totalDistance: 0,
    walkMinutes: 0,
    elevatorWaitMinutes: 0,
    floorChanges: 0,
    totalMinutes: 0,
    steps: [reason],
    reachable: false
  };
}

/**
 * Multi-objective A* pathfinding between two hospital nodes.
 * - SHORTEST_DISTANCE: minimizes physical walking distance (favored by elderly/mobility-impaired).
 * - SHORTEST_TIME: minimizes total time (walk + elevator wait + dynamic congestion penalty).
 */
export function findPath(
  startId: string,
  goalId: string,
  mode: NavMode,
  elderlyAccessible: boolean,
  queueMap: Record<string, QueueState>,
  congestedShaft: "EAST" | "WEST" | null = null
): PathResult {
  const startNode = NAV_NODE_MAP[startId];
  const goalNode = NAV_NODE_MAP[goalId];
  if (!startNode || !goalNode) {
    return unreachablePath("未找到有效路径节点");
  }

  if (startId === goalId) {
    return {
      nodeIds: [startId],
      segments: [],
      totalDistance: 0,
      walkMinutes: 0,
      elevatorWaitMinutes: 0,
      floorChanges: 0,
      totalMinutes: 0,
      steps: [`当前已位于「${startNode.shortName || startId}」`],
      reachable: true
    };
  }

  const walkSpeedMpm = elderlyAccessible ? 45 : 68; // meters per minute
  const heuristicsWeight = mode === "SHORTEST_TIME" ? 0.5 : 1;
  const startKey = stateKey(startId, false);
  const openSet = new Set<string>([startKey]);
  const cameFrom = new Map<string, { prevState: string; edge: NavEdge }>();
  const gScore = new Map<string, number>([[startKey, 0]]);
  const fScore = new Map<string, number>();

  fScore.set(startKey, heuristic(startNode, goalNode) * heuristicsWeight);
  let goalStateKey: string | null = null;

  while (openSet.size > 0) {
    let currentState = "";
    let bestF = Infinity;
    for (const key of openSet) {
      const f = fScore.get(key) ?? Infinity;
      if (f < bestF) {
        bestF = f;
        currentState = key;
      }
    }

    if (!currentState) break;
    const currentNodeId = stateNodeId(currentState);
    if (currentNodeId === goalId) {
      goalStateKey = currentState;
      break;
    }
    openSet.delete(currentState);
    const inShaft = currentState.endsWith("|1");

    const neighbors = ADJACENCY[currentNodeId] || [];
    for (const { to, edge } of neighbors) {
      const targetNode = NAV_NODE_MAP[to];
      if (!targetNode) continue;

      // Accessibility rule: elderly/wheelchair mode strictly forbids escalators (elevator-only)
      if (elderlyAccessible && edge.type === "ESCALATOR") {
        continue;
      }

      const continuingElevator = edge.type === "ELEVATOR" && inShaft;
      let edgeMinutes = 0;
      if (edge.type === "WALK") {
        edgeMinutes = edge.distance / walkSpeedMpm;
      } else if (edge.type === "ELEVATOR") {
        edgeMinutes = continuingElevator
          ? ELEVATOR_CONTINUATION_MINUTES
          : (edge.baseWaitMinutes ?? 0) + elevatorCongestionPenalty(to, congestedShaft);
      } else {
        edgeMinutes = edge.baseWaitMinutes ?? 0;
      }

      let cost: number;

      if (mode === "SHORTEST_TIME") {
        const corridorCrowd = (queueMap[to]?.waitMinutes ?? 0) * 0.04;
        cost = (edgeMinutes + corridorCrowd) * 40;
      } else {
        // SHORTEST_DISTANCE still adds tiny penalty for switching floors unnecessarily
        cost = edge.distance + (edge.type === "ELEVATOR" ? 2 : 0);
      }

      const nextState = stateKey(to, edge.type === "ELEVATOR");
      const tentativeG = (gScore.get(currentState) ?? Infinity) + cost;
      if (tentativeG < (gScore.get(nextState) ?? Infinity)) {
        cameFrom.set(nextState, { prevState: currentState, edge });
        gScore.set(nextState, tentativeG);
        fScore.set(nextState, tentativeG + heuristic(targetNode, goalNode) * heuristicsWeight);
        openSet.add(nextState);
      }
    }
  }

  if (!goalStateKey) {
    return unreachablePath("未找到可达路径");
  }

  // Reconstruct path
  const pathSteps: Array<{ from: string; to: string; edge: NavEdge }> = [];
  let cursorState = goalStateKey;
  while (cursorState !== startKey) {
    const step = cameFrom.get(cursorState);
    if (!step) return unreachablePath("路径回溯失败");
    pathSteps.unshift({
      from: stateNodeId(step.prevState),
      to: stateNodeId(cursorState),
      edge: step.edge
    });
    cursorState = step.prevState;
  }

  const nodeIds: string[] = [startId, ...pathSteps.map((step) => step.to)];
  const segments: RouteSegment[] = [];
  let totalDistance = 0;
  let walkMinutes = 0;
  let elevatorWaitMinutes = 0;
  let floorChanges = 0;
  let previousEdgeType: NavEdge["type"] | null = null;
  for (const step of pathSteps) {
    const { edge } = step;
    let segmentMinutes = 0;
    if (edge.type === "WALK") {
      segmentMinutes = edge.distance / walkSpeedMpm;
    } else if (edge.type === "ELEVATOR") {
      const continuingElevator = previousEdgeType === "ELEVATOR";
      segmentMinutes = continuingElevator
        ? ELEVATOR_CONTINUATION_MINUTES
        : (edge.baseWaitMinutes ?? 0) + elevatorCongestionPenalty(step.to, congestedShaft);
    } else {
      segmentMinutes = edge.baseWaitMinutes ?? 0;
    }
    segments.push({
      from: step.from,
      to: step.to,
      distance: edge.distance,
      walkMinutes: Number(segmentMinutes.toFixed(2)),
      edgeType: edge.type
    });
    totalDistance += edge.distance;
    if (edge.type === "WALK") {
      walkMinutes += segmentMinutes;
    } else {
      elevatorWaitMinutes += segmentMinutes;
      floorChanges += 1;
    }
    previousEdgeType = edge.type;
  }

  const steps = buildTurnByTurnSteps(segments);
  return {
    nodeIds,
    segments,
    totalDistance: Math.round(totalDistance),
    walkMinutes: Number(walkMinutes.toFixed(2)),
    elevatorWaitMinutes: Number(elevatorWaitMinutes.toFixed(2)),
    floorChanges,
    totalMinutes: Number((walkMinutes + elevatorWaitMinutes).toFixed(2)),
    steps,
    reachable: true
  };
}

function buildTurnByTurnSteps(segments: RouteSegment[]): string[] {
  if (!segments.length) return [];
  const steps: string[] = [];
  let i = 0;
  while (i < segments.length) {
    const seg = segments[i];
    const fromNode = NAV_NODE_MAP[seg.from];
    if (seg.edgeType === "ELEVATOR" || seg.edgeType === "ESCALATOR") {
      const startFloor = fromNode.floor;
      const modeName = seg.edgeType === "ELEVATOR"
        ? (seg.from.includes("_elev_e") ? "东侧主电梯" : "西侧医技电梯")
        : "中庭扶梯";
      let j = i;
      while (j + 1 < segments.length && segments[j + 1].edgeType === seg.edgeType) {
        j++;
      }
      const endNode = NAV_NODE_MAP[segments[j].to];
      const dir = endNode.floor > startFloor ? "上行" : "下行";
      steps.push(`乘坐${modeName}从 ${floorLabel(startFloor)} ${dir}至 ${floorLabel(endNode.floor)}`);
      i = j + 1;
    } else {
      const toNode = NAV_NODE_MAP[seg.to];
      steps.push(`沿 ${floorLabel(fromNode.floor)} 走廊步行 ${seg.distance} 米至「${toNode.shortName}」`);
      i++;
    }
  }
  return steps;
}

/**
 * AI Smart Task Scheduler:
 * Optimizes multi-stop outpatient task order respecting clinical precedence
 * (register -> fasting blood lab -> clinic -> exams -> pharmacy) while adapting
 * dynamically to real-time queue waits and walking distance.
 */
export function buildSchedulePlan(
  startNodeId: string,
  taskNodeIds: string[],
  mode: NavMode,
  elderlyAccessible: boolean,
  queueMap: Record<string, QueueState>,
  checkedInIds: Set<string>,
  congestedShaft: "EAST" | "WEST" | null = null,
  globalLoadBalance = true
): SchedulePlan {
  const uniqueIds = Array.from(new Set(taskNodeIds)).filter((id) => Boolean(NAV_NODE_MAP[id]));
  if (!uniqueIds.length) {
    return {
      mode,
      elderlyAccessible,
      startNodeId,
      tasks: [],
      combinedNodeIds: [startNodeId],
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
      aiSummary: "请至少选择一个就诊/检查任务以生成 AI 智能调度方案。",
      steps: []
    };
  }

  // Baseline = naive user order (just sort alphabetically by floor? No, raw order given)
  const baselineEval = evaluateSequence(startNodeId, uniqueIds, "SHORTEST_DISTANCE", false, queueMap, null);

  // AI Smart Ordering: clinical prerequisite graph (fasting -> bladder-fill interleaving -> contrast exclusion -> pharmacy)
  const remaining = new Set(uniqueIds);
  const ordered: Array<{ id: string; reason: string; clinicalTag?: string }> = [];
  let current = startNodeId;
  let completedBloodDraw = !remaining.has("f2_blood");
  let interleavedBeforeBladder = false;

  while (remaining.size > 0) {
    const remList = Array.from(remaining);
    const priorityStageOf = (id: string) => NAV_NODE_MAP[id].priorityStage ?? 3;
    const minStage = remList.reduce(
      (min, id) => Math.min(min, priorityStageOf(id)),
      Number.POSITIVE_INFINITY
    );
    const stagePool = remList.filter((id) => priorityStageOf(id) === minStage);

    let candidates: string[];
    let reasonBase = "";
    let forcedTag: string | undefined;

    if (minStage <= 1) {
      candidates = stagePool;
      reasonBase = "前置手续优先";
    } else {
      const fasting = stagePool.filter(
        (id) => NAV_NODE_MAP[id].fastingRequired || NAV_NODE_MAP[id].clinicalRule === "FASTING_FIRST"
      );
      if (fasting.length > 0) {
        candidates = fasting;
        reasonBase = "空腹检查优先（防久等低血糖）";
        forcedTag = "空腹优先";
      } else if (minStage < 5) {
        let eligible = completedBloodDraw
          ? stagePool
          : stagePool.filter((id) => NAV_NODE_MAP[id].clinicalRule !== "CONTRAST_AFTER_BLOOD");
        if (!eligible.length) eligible = stagePool;

        const hasBladder = eligible.some((id) => NAV_NODE_MAP[id].clinicalRule === "BLADDER_FILL");
        const nonBladder = eligible.filter((id) => NAV_NODE_MAP[id].clinicalRule !== "BLADDER_FILL");
        if (hasBladder && nonBladder.length > 0 && !interleavedBeforeBladder) {
          candidates = nonBladder;
          interleavedBeforeBladder = true;
          reasonBase = "趁饮水憋尿窗口穿插检查";
          forcedTag = "憋尿穿插省时";
        } else {
          candidates = eligible;
          reasonBase = mode === "SHORTEST_TIME" ? "避开拥堵最优耗时" : "最少步行距离优先";
        }
      } else {
        candidates = stagePool;
        reasonBase = "药房取药收尾";
      }
    }

    let bestId = candidates[0];
    let bestScore = Infinity;
    let bestReason = reasonBase;
    let bestTag = forcedTag;

    for (const cid of candidates) {
      const node = NAV_NODE_MAP[cid];
      const q = queueMap[cid];
      const path = findPath(current, cid, mode, elderlyAccessible, queueMap, congestedShaft);
      const wait = q?.waitMinutes ?? 0;
      const enRoute = q?.enRouteCount ?? 0;
      const capacity = Math.max(6, node.capacity ?? 12);
      const projectedRatio = ((q?.queueCount ?? 0) + enRoute * 0.7) / capacity;

      let loadPenalty = 0;
      if (globalLoadBalance) {
        if (projectedRatio > 0.85) {
          loadPenalty = (projectedRatio - 0.85) * 45;
        } else if (projectedRatio < 0.28) {
          loadPenalty = -8;
        }
      }

      const sameFloorBonus = node.floor === NAV_NODE_MAP[current]?.floor ? -14 : 0;

      const score =
        mode === "SHORTEST_TIME"
          ? path.totalMinutes * 2.0 + (wait + enRoute * 1.2) * 1.45 + loadPenalty + sameFloorBonus * 0.15
          : path.totalDistance * 1.65 + path.floorChanges * 22 + wait * 0.12 + loadPenalty * 0.35 + sameFloorBonus;

      if (score < bestScore) {
        bestScore = score;
        bestId = cid;
        bestTag = forcedTag || node.clinicalRuleLabel;
        if (globalLoadBalance && projectedRatio < 0.35 && candidates.length > 1) {
          bestReason = `${reasonBase} · AI错峰引流(空闲率高)`;
        } else if (q?.congestion === "LOW" && mode === "SHORTEST_TIME" && candidates.length > 1) {
          bestReason = `${reasonBase} · 当前低拥堵(${q.queueCount}人)`;
        } else if (node.floor === NAV_NODE_MAP[current]?.floor && candidates.length > 1) {
          bestReason = `${reasonBase} · 同层顺路减少换层`;
        } else {
          bestReason = reasonBase;
        }
      }
    }

    if (bestId === "f2_blood") completedBloodDraw = true;
    ordered.push({ id: bestId, reason: bestReason, clinicalTag: bestTag });
    remaining.delete(bestId);
    current = bestId;
  }

  // Evaluate optimized sequence
  const tasks: ScheduledTaskItem[] = [];
  const combinedNodeIds: string[] = [startNodeId];
  const allSteps: string[] = [];
  let cursor = startNodeId;
  let totalDistance = 0;
  let totalWalkMinutes = 0;
  let totalQueueWaitMinutes = 0;
  let totalServiceMinutes = 0;
  let floorChanges = 0;
  let cumulative = 0;

  ordered.forEach((item, idx) => {
    const node = NAV_NODE_MAP[item.id];
    const q = queueMap[item.id];
    const path = findPath(cursor, item.id, mode, elderlyAccessible, queueMap, congestedShaft);

    if (idx === 0) {
      combinedNodeIds.push(...path.nodeIds.slice(1));
    } else {
      combinedNodeIds.push(...path.nodeIds.slice(1));
    }

    const wait = checkedInIds.has(item.id) ? 0 : (q?.waitMinutes ?? 0);
    const svc = node.serviceMinutes ?? 3;

    totalDistance += path.totalDistance;
    totalWalkMinutes += path.totalMinutes;
    totalQueueWaitMinutes += wait;
    totalServiceMinutes += svc;
    floorChanges += path.floorChanges;
    cumulative += path.totalMinutes + wait + svc;

    allSteps.push(`【第 ${idx + 1} 站 · ${node.shortName}】${path.steps.join(" → ")}（排队约 ${wait} 分钟）`);

    tasks.push({
      nodeId: item.id,
      node,
      orderIndex: idx + 1,
      queueCount: q?.queueCount ?? 0,
      waitMinutes: wait,
      travelDistanceFromPrev: path.totalDistance,
      travelMinutesFromPrev: path.totalMinutes,
      serviceMinutes: svc,
      cumulativeMinutes: Math.round(cumulative),
      congestion: q?.congestion ?? "LOW",
      checkedIn: checkedInIds.has(item.id),
      reason: item.reason,
      clinicalTag: item.clinicalTag || node.clinicalRuleLabel
    });

    cursor = item.id;
  });

  const totalMinutes = Number((totalWalkMinutes + totalQueueWaitMinutes + totalServiceMinutes).toFixed(1));
  const savedMinutes = Math.max(0, Number((baselineEval.totalMinutes - totalMinutes).toFixed(1)));
  const savedDistance = Math.max(0, Math.round(baselineEval.totalDistance - totalDistance));

  const modeDesc =
    mode === "SHORTEST_TIME"
      ? "「我很忙」模式（少排队省时优先 · 允许绕路避堵）"
      : "「我很累」模式（少走路优先 · 减少换层与折返）";
  const balanceDesc = globalLoadBalance ? " + 全院AI削峰填谷均衡" : "";
  const shaftDesc = congestedShaft
    ? `；检测到${congestedShaft === "EAST" ? "东侧主电梯" : "西侧医技电梯"}高峰拥堵，已自动分流`
    : "";
  const aiSummary = `已按${modeDesc}${elderlyAccessible ? " + 老年无障碍电梯" : ""}${balanceDesc}生成 ${tasks.length} 站最优调度：预计步行 ${Math.round(totalDistance)} 米、总耗时约 ${Math.round(totalMinutes)} 分钟${savedMinutes > 0 ? `（较默认顺序省约 ${Math.round(savedMinutes)} 分钟）` : ""}${shaftDesc}。`;

  return {
    mode,
    elderlyAccessible,
    startNodeId,
    tasks,
    combinedNodeIds,
    totalDistance: Math.round(totalDistance),
    totalWalkMinutes: Number(totalWalkMinutes.toFixed(1)),
    totalQueueWaitMinutes: Math.round(totalQueueWaitMinutes),
    totalServiceMinutes: Math.round(totalServiceMinutes),
    totalMinutes,
    floorChanges,
    baselineMinutes: Number(baselineEval.totalMinutes.toFixed(1)),
    baselineDistance: Math.round(baselineEval.totalDistance),
    savedMinutes,
    savedDistance,
    aiSummary,
    steps: allSteps
  };
}

function evaluateSequence(
  startId: string,
  seq: string[],
  mode: NavMode,
  elderlyAccessible: boolean,
  queueMap: Record<string, QueueState>,
  congestedShaft: "EAST" | "WEST" | null
) {
  let cursor = startId;
  let totalDistance = 0;
  let totalMinutes = 0;
  for (const id of seq) {
    const p = findPath(cursor, id, mode, elderlyAccessible, queueMap, congestedShaft);
    totalDistance += p.totalDistance;
    totalMinutes += p.totalMinutes + (queueMap[id]?.waitMinutes ?? 0) + (NAV_NODE_MAP[id]?.serviceMinutes ?? 3);
    cursor = id;
  }
  return { totalDistance, totalMinutes };
}

/**
 * Finds the genuinely closest hospital amenity (Restroom / Water / Report Printer / Wheelchair)
 * from the patient's current node using real A* pathfinding.
 */
export function findNearestAmenity(
  fromNodeId: string,
  kind: AmenityKind,
  elderlyAccessible: boolean,
  queueMap: Record<string, QueueState>,
  congestedShaft: "EAST" | "WEST" | null = null
): { node: NavNode; path: PathResult } | null {
  const candidates = NAV_NODES.filter((n) => n.category === "AMENITY" && n.amenityKind === kind);
  if (!candidates.length) return null;

  let best: { node: NavNode; path: PathResult } | null = null;
  for (const node of candidates) {
    const path = findPath(fromNodeId, node.id, "SHORTEST_DISTANCE", elderlyAccessible, queueMap, congestedShaft);
    if (!path.reachable) continue;
    if (!best || path.totalDistance + path.floorChanges * 18 < best.path.totalDistance + best.path.floorChanges * 18) {
      best = { node, path };
    }
  }
  return best;
}
