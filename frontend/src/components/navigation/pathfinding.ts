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

function heuristic(a: NavNode, b: NavNode): number {
  const d2d = Math.hypot(a.x - b.x, a.z - b.z);
  const dFloor = Math.abs(a.floor - b.floor) * 4.5;
  return d2d + dFloor;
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
  if (startId === goalId) {
    return {
      nodeIds: [startId],
      segments: [],
      totalDistance: 0,
      walkMinutes: 0,
      elevatorWaitMinutes: 0,
      floorChanges: 0,
      totalMinutes: 0,
      steps: [`当前已位于「${NAV_NODE_MAP[startId]?.shortName || startId}」`]
    };
  }

  const walkSpeedMpm = elderlyAccessible ? 45 : 68; // meters per minute
  const openSet = new Set<string>([startId]);
  const cameFrom = new Map<string, { prev: string; edge: NavEdge }>();
  const gScore = new Map<string, number>([[startId, 0]]);
  const fScore = new Map<string, number>();

  const startNode = NAV_NODE_MAP[startId];
  const goalNode = NAV_NODE_MAP[goalId];
  if (!startNode || !goalNode) {
    return {
      nodeIds: [startId, goalId],
      segments: [],
      totalDistance: 0,
      walkMinutes: 0,
      elevatorWaitMinutes: 0,
      floorChanges: 0,
      totalMinutes: 0,
      steps: ["未找到有效路径节点"]
    };
  }

  fScore.set(startId, heuristic(startNode, goalNode));

  while (openSet.size > 0) {
    let current = "";
    let bestF = Infinity;
    for (const id of openSet) {
      const f = fScore.get(id) ?? Infinity;
      if (f < bestF) {
        bestF = f;
        current = id;
      }
    }

    if (current === goalId) break;
    openSet.delete(current);

    const neighbors = ADJACENCY[current] || [];
    for (const { to, edge } of neighbors) {
      const targetNode = NAV_NODE_MAP[to];
      if (!targetNode) continue;

      // Accessibility rule: elderly/wheelchair mode strictly forbids escalators (elevator-only)
      if (elderlyAccessible && edge.type === "ESCALATOR") {
        continue;
      }

      let cost = edge.distance;

      if (mode === "SHORTEST_TIME") {
        const walkMin = edge.distance / walkSpeedMpm;
        let waitMin = edge.baseWaitMinutes ?? 0;
        if (edge.type === "ELEVATOR") {
          const isEast = to.includes("_elev_e") || current.includes("_elev_e");
          const isWest = to.includes("_elev_w") || current.includes("_elev_w");
          if (congestedShaft === "EAST" && isEast) waitMin += 4.5;
          if (congestedShaft === "WEST" && isWest) waitMin += 4.5;
        }
        const corridorCrowd = (queueMap[to]?.waitMinutes ?? 0) * 0.04;
        cost = (walkMin + waitMin + corridorCrowd) * 40;
      } else {
        // SHORTEST_DISTANCE still adds tiny penalty for switching floors unnecessarily
        if (edge.type === "ELEVATOR") cost += 2;
      }

      const tentativeG = (gScore.get(current) ?? Infinity) + cost;
      if (tentativeG < (gScore.get(to) ?? Infinity)) {
        cameFrom.set(to, { prev: current, edge });
        gScore.set(to, tentativeG);
        fScore.set(to, tentativeG + heuristic(targetNode, goalNode) * (mode === "SHORTEST_TIME" ? 0.5 : 1));
        openSet.add(to);
      }
    }
  }

  // Reconstruct path
  const nodeIds: string[] = [goalId];
  const segments: RouteSegment[] = [];
  let cursor = goalId;
  while (cameFrom.has(cursor)) {
    const step = cameFrom.get(cursor)!;
    const isEast = cursor.includes("_elev_e") || step.prev.includes("_elev_e");
    const isWest = cursor.includes("_elev_w") || step.prev.includes("_elev_w");
    let extraWait = 0;
    if (step.edge.type === "ELEVATOR") {
      if (congestedShaft === "EAST" && isEast) extraWait = 4.5;
      if (congestedShaft === "WEST" && isWest) extraWait = 4.5;
    }
    const walkMin = step.edge.type === "WALK" ? step.edge.distance / walkSpeedMpm : (step.edge.baseWaitMinutes ?? 0.5) + extraWait;
    segments.unshift({
      from: step.prev,
      to: cursor,
      distance: step.edge.distance,
      walkMinutes: Number(walkMin.toFixed(1)),
      edgeType: step.edge.type
    });
    nodeIds.unshift(step.prev);
    cursor = step.prev;
  }

  let totalDistance = 0;
  let walkMinutes = 0;
  let elevatorWaitMinutes = 0;
  let floorChanges = 0;
  for (const seg of segments) {
    totalDistance += seg.distance;
    if (seg.edgeType === "WALK") {
      walkMinutes += seg.walkMinutes;
    } else {
      elevatorWaitMinutes += seg.walkMinutes;
      floorChanges += 1;
    }
  }

  const steps = buildTurnByTurnSteps(segments);
  return {
    nodeIds,
    segments,
    totalDistance: Math.round(totalDistance),
    walkMinutes: Number(walkMinutes.toFixed(1)),
    elevatorWaitMinutes: Number(elevatorWaitMinutes.toFixed(1)),
    floorChanges,
    totalMinutes: Number((walkMinutes + elevatorWaitMinutes).toFixed(1)),
    steps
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
    const stage1 = remList.filter((id) => (NAV_NODE_MAP[id].priorityStage ?? 3) === 1);
    const fasting = remList.filter(
      (id) => NAV_NODE_MAP[id].fastingRequired || NAV_NODE_MAP[id].clinicalRule === "FASTING_FIRST"
    );
    const nonPharmacy = remList.filter((id) => (NAV_NODE_MAP[id].priorityStage ?? 3) < 5);

    let candidates: string[];
    let reasonBase = "";
    let forcedTag: string | undefined;

    if (stage1.length > 0) {
      candidates = stage1;
      reasonBase = "前置手续优先";
    } else if (fasting.length > 0) {
      candidates = fasting;
      reasonBase = "空腹检查优先（防久等低血糖）";
      forcedTag = "空腹优先";
    } else if (nonPharmacy.length > 0) {
      let eligible = completedBloodDraw
        ? nonPharmacy
        : nonPharmacy.filter((id) => NAV_NODE_MAP[id].clinicalRule !== "CONTRAST_AFTER_BLOOD");
      if (!eligible.length) eligible = nonPharmacy;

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
      candidates = remList;
      reasonBase = "药房取药收尾";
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
    if (!best || path.totalDistance + path.floorChanges * 18 < best.path.totalDistance + best.path.floorChanges * 18) {
      best = { node, path };
    }
  }
  return best;
}
