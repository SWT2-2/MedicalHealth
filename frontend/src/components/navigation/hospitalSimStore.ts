import { reactive } from "vue";
import { NAV_NODE_MAP, NAV_NODES, floorLabel, type NavNode } from "./pumchModel";
import {
  buildInitialQueueMap,
  computeQueueCongestion,
  findPath,
  type PathResult,
  type QueueState
} from "./pathfinding";
import { buildCorridorWaypoints, type RouteWaypoint } from "./corridorRouting";
import {
  getOrCreateSyncCode,
  readCompanionSnapshot,
  writeCompanionSnapshot,
  type CompanionScope,
  type CompanionSnapshot
} from "./companionSnapshot";

export type SimRoleType =
  | "PATIENT_BUSY"
  | "PATIENT_TIRED"
  | "PATIENT_ELDERLY"
  | "PATIENT_SOS"
  | "STAFF_DOCTOR"
  | "STAFF_TECH"
  | "STAFF_NURSE_PHARM";

export interface SimEntity {
  id: string;
  account: string;
  name: string;
  roleType: SimRoleType;
  x: number;
  z: number;
  floor: number;
  originNodeId: string;
  targetNodeId: string;
  routeIds: string[];
  routeProgress: number; // 0..1
  speed: number;
  beaconId: string;
  statusText: string;
  taskPurpose: string;
  workloadPct?: number; // for staff
  remainingTasks?: number; // for patients
  trail: Array<{ x: number; z: number; floor: number }>;
}

export interface RoomTelemetry {
  nodeId: string;
  name: string;
  shortName: string;
  floor: number;
  roomNo: string;
  category: NavNode["category"];
  queueCount: number;
  enRouteCount: number;
  waitMinutes: number;
  capacity: number;
  saturationPct: number;
  staffCount: number;
  staffWorkloadPct: number;
  status: "IDLE" | "NORMAL" | "BUSY" | "OVERLOAD";
  /** Room is temporarily closed for maintenance (kept for one-click restore). */
  closed: boolean;
}

export interface SimDispatchEvent {
  time: string;
  level: "info" | "warn" | "error";
  tag: string;
  message: string;
}

export const ROLE_STYLE_META: Record<
  SimRoleType,
  { label: string; group: "PATIENT" | "STAFF"; color: string; glow: string }
> = {
  PATIENT_BUSY: { label: "患者 · 我很忙(少排队)", group: "PATIENT", color: "#0284c7", glow: "rgba(2,132,199,0.35)" },
  PATIENT_TIRED: { label: "患者 · 我很累(少走路)", group: "PATIENT", color: "#0891b2", glow: "rgba(8,145,178,0.35)" },
  PATIENT_ELDERLY: { label: "患者 · 老年/无障碍", group: "PATIENT", color: "#d97706", glow: "rgba(217,119,6,0.4)" },
  PATIENT_SOS: { label: "患者 · 急症 SOS", group: "PATIENT", color: "#dc2626", glow: "rgba(220,38,38,0.5)" },
  STAFF_DOCTOR: { label: "医务 · 门诊医生", group: "STAFF", color: "#059669", glow: "rgba(5,150,105,0.4)" },
  STAFF_TECH: { label: "医务 · 医技/检验", group: "STAFF", color: "#7c3aed", glow: "rgba(124,58,237,0.4)" },
  STAFF_NURSE_PHARM: { label: "医务 · 药房/导诊护理", group: "STAFF", color: "#db2777", glow: "rgba(219,39,119,0.4)" }
};

function describeNodePurpose(node: NavNode, isStaff: boolean): string {
  if (isStaff) {
    if (node.category === "CLINIC") return `在 ${node.shortName} 接诊看病与开具医嘱`;
    if (node.category === "EXAM" || node.category === "LAB") return `在 ${node.shortName} 执行检查检验并回传报告`;
    if (node.category === "PHARMACY") return `在 ${node.shortName} 核方备药与发药`;
    if (node.category === "EMERGENCY") return `在 ${node.shortName} 急诊分诊与绿道抢救`;
    return `在 ${node.shortName} 窗口导诊与患者分流`;
  }
  if (node.category === "LAB") return `前往 ${node.shortName} 采血化验${node.fastingRequired ? "（空腹优先）" : ""}`;
  if (node.category === "EXAM") return `前往 ${node.shortName} 进行影像/专科检查`;
  if (node.category === "CLINIC") return `前往 ${node.shortName} 候诊看医生`;
  if (node.category === "PHARMACY") return `前往 ${node.shortName} 凭处方取药`;
  if (node.category === "EMERGENCY") return `急诊绿色通道紧急前往 ${node.shortName}`;
  if (node.category === "SERVICE") return `前往 ${node.shortName} 办理挂号/预约/缴费`;
  return `前往 ${node.shortName}`;
}

const SERVICE_NODES = NAV_NODES.filter((n) =>
  ["SERVICE", "CLINIC", "LAB", "EXAM", "PHARMACY", "EMERGENCY"].includes(n.category)
);

const CLINIC_NODES = NAV_NODES.filter((n) => n.category === "CLINIC");
const TECH_NODES = NAV_NODES.filter((n) => n.category === "EXAM" || n.category === "LAB");
const NURSE_PHARM_NODES = NAV_NODES.filter(
  (n) => n.category === "PHARMACY" || n.category === "SERVICE" || n.category === "EMERGENCY"
);

const SURNAMES = ["张", "王", "李", "赵", "陈", "刘", "杨", "黄", "周", "吴", "徐", "孙", "胡", "朱", "高", "林"];

function nowTime() {
  return new Date().toLocaleTimeString("zh-CN", { hour12: false });
}

function pickRandom<T>(arr: T[]): T {
  return arr[Math.floor(Math.random() * arr.length)];
}

function nearestBeacon(x: number, z: number, floor: number): string {
  let best = "IB-F1-01";
  let bestDist = Infinity;
  for (const n of NAV_NODES) {
    const d = Math.hypot(n.x - x, n.z - z) + Math.abs(n.floor - floor) * 18;
    if (d < bestDist) {
      bestDist = d;
      best = n.beaconId || best;
    }
  }
  return best;
}

function buildInitialEntities(queueMap: Record<string, QueueState>): SimEntity[] {
  const list: SimEntity[] = [];

  // 52 Patients (mix of busy, tired, elderly, 1 SOS)
  for (let i = 0; i < 52; i++) {
    const roleType: SimRoleType =
      i === 0
        ? "PATIENT_SOS"
        : i < 12
          ? "PATIENT_ELDERLY"
          : i < 32
            ? "PATIENT_BUSY"
            : "PATIENT_TIRED";

    const origin = i % 3 === 0 ? NAV_NODE_MAP["f1_entrance"] : pickRandom(SERVICE_NODES);
    const target =
      roleType === "PATIENT_SOS"
        ? NAV_NODE_MAP["f1_emergency"]
        : pickRandom(SERVICE_NODES.filter((n) => n.id !== origin.id));

    const routeIds = resolveRouteIds(
      findPath(
        origin.id,
        target.id,
        roleType === "PATIENT_BUSY" ? "SHORTEST_TIME" : "SHORTEST_DISTANCE",
        roleType === "PATIENT_ELDERLY",
        queueMap,
        null
      ),
      [origin.id, target.id]
    );

    const progress = Math.random();
    const pos = interpolateIds(routeIds, progress);
    const surname = SURNAMES[i % SURNAMES.length];

    list.push({
      id: `P-${1001 + i}`,
      account: `patient_${1001 + i}`,
      name: `${surname}**（患者）`,
      roleType,
      x: pos.x,
      z: pos.z,
      floor: pos.floor,
      originNodeId: origin.id,
      targetNodeId: target.id,
      routeIds,
      routeProgress: progress,
      speed: roleType === "PATIENT_SOS" ? 0.022 : roleType === "PATIENT_ELDERLY" ? 0.008 : 0.013,
      beaconId: nearestBeacon(pos.x, pos.z, pos.floor),
      statusText: `前往 ${floorLabel(target.floor)} ${target.shortName}`,
      taskPurpose: describeNodePurpose(target, false),
      remainingTasks: 1 + (i % 4),
      trail: [{ x: pos.x, z: pos.z, floor: pos.floor }]
    });
  }

  // 24 Hospital Staff (10 doctors, 8 medical tech, 6 pharmacy/nurses)
  const addStaff = (nodes: NavNode[], count: number, roleType: SimRoleType, title: string, prefix: string) => {
    for (let i = 0; i < count; i++) {
      const home = nodes[i % nodes.length];
      const jitterX = (Math.random() - 0.5) * 4;
      const jitterZ = (Math.random() - 0.5) * 4;
      const surname = SURNAMES[(i * 3 + 5) % SURNAMES.length];
      list.push({
        id: `${prefix}-${201 + i}`,
        account: `${prefix.toLowerCase()}_${201 + i}`,
        name: `${surname}${title}`,
        roleType,
        x: home.x + jitterX,
        z: home.z + jitterZ,
        floor: home.floor,
        originNodeId: home.id,
        targetNodeId: home.id,
        routeIds: [home.id],
        routeProgress: 0,
        speed: 0.009,
        beaconId: home.beaconId || "IB-F1-01",
        statusText: `值守 ${floorLabel(home.floor)} ${home.shortName}`,
        taskPurpose: describeNodePurpose(home, true),
        workloadPct: 45 + Math.floor(Math.random() * 40),
        trail: []
      });
    }
  };

  addStaff(CLINIC_NODES, 10, "STAFF_DOCTOR", "医生", "DOC");
  addStaff(TECH_NODES, 8, "STAFF_TECH", "技师", "TECH");
  addStaff(NURSE_PHARM_NODES, 6, "STAFF_NURSE_PHARM", "药师/护师", "NUR");

  return list;
}

/**
 * Resolves a robust node-id route. An unreachable / empty A* result must never
 * reach `interpolateIds([])` where it would snap the entity back to the world
 * origin, so we fall back to the caller-supplied endpoints that still exist.
 */
export function resolveRouteIds(path: PathResult, fallbackIds: string[]): string[] {
  if (path.reachable && path.nodeIds.length > 0) {
    return path.nodeIds.filter((id) => Boolean(NAV_NODE_MAP[id]));
  }
  return Array.from(new Set(fallbackIds)).filter((id) => Boolean(NAV_NODE_MAP[id]));
}

interface WaypointCacheEntry {
  routeKey: string;
  waypoints: RouteWaypoint[];
}

const entityWaypointCache = new Map<string, WaypointCacheEntry>();

function waypointsForRoute(ids: string[], cacheKey?: string): RouteWaypoint[] {
  const nodes = ids.map((id) => NAV_NODE_MAP[id]).filter((n): n is NavNode => Boolean(n));
  if (!nodes.length) return [];
  const routeKey = ids.join("|");
  if (cacheKey) {
    const cached = entityWaypointCache.get(cacheKey);
    if (cached && cached.routeKey === routeKey) return cached.waypoints;
  }
  const waypoints = buildCorridorWaypoints(nodes, 1.0);
  if (cacheKey) entityWaypointCache.set(cacheKey, { routeKey, waypoints });
  return waypoints;
}

function interpolateIds(
  ids: string[],
  t: number,
  cacheKey?: string
): { x: number; z: number; floor: number } {
  const wps = waypointsForRoute(ids, cacheKey);
  if (!wps.length) return { x: 0, z: 0, floor: 1 };
  if (wps.length === 1) {
    return { x: wps[0].x, z: wps[0].z, floor: wps[0].floor };
  }
  // Arc-length parameterized sampling along wall-free corridor waypoints
  const segLens: number[] = [];
  let totalLen = 0;
  for (let i = 0; i < wps.length - 1; i++) {
    const d = Math.hypot(wps[i + 1].x - wps[i].x, wps[i + 1].y - wps[i].y, wps[i + 1].z - wps[i].z);
    segLens.push(d);
    totalLen += d;
  }
  const targetDist = Math.max(0, Math.min(1, t)) * Math.max(0.001, totalLen);
  let acc = 0;
  let idx = 0;
  let frac = 0;
  for (let i = 0; i < segLens.length; i++) {
    if (acc + segLens[i] >= targetDist || i === segLens.length - 1) {
      idx = i;
      frac = segLens[i] > 0.001 ? Math.max(0, Math.min(1, (targetDist - acc) / segLens[i])) : 0;
      break;
    }
    acc += segLens[i];
  }
  const a = wps[idx];
  const b = wps[idx + 1];
  return {
    x: a.x + (b.x - a.x) * frac,
    z: a.z + (b.z - a.z) * frac,
    floor: a.floor + (b.floor - a.floor) * frac
  };
}

export type TimeOfDayPreset = "MORNING_PEAK" | "MIDDAY_NORMAL" | "NOON_SHIFT";

export interface CompanionLiveSnapshot {
  code: string;
  stageBadge: string;
  currentFloor: number;
  nextStopLabel: string;
  etaMinutes: number;
  modeLabel: string;
  updatedAt: string;
}

export interface LoadBalanceComparison {
  avgWaitWithAI: number;
  avgWaitNoAI: number;
  timeReductionPct: number;
  peakQueueWithAI: number;
  peakQueueNoAI: number;
  peakShavingPct: number;
  stdDevWithAI: number;
  stdDevNoAI: number;
  balanceGainPct: number;
}

interface HospitalSimState {
  running: boolean;
  globalLoadBalance: boolean;
  heatmapVisible: boolean;
  timeOfDayPreset: TimeOfDayPreset;
  emergencyCorridorActive: boolean;
  queueMap: Record<string, QueueState>;
  entities: SimEntity[];
  congestedShaft: "EAST" | "WEST" | null;
  closedRoomIds: string[];
  lastAdminNotice: { seq: number; message: string };
  companionSnapshot: CompanionLiveSnapshot;
  peakShavedCount: number;
  events: SimDispatchEvent[];
  trailVersion: number;
  initialized: boolean;
}

const initialQueues = buildInitialQueueMap();

function loadPersistedCompanionSnapshot(): CompanionLiveSnapshot {
  const fallback: CompanionLiveSnapshot = {
    code: "PUMCH-8429",
    stageBadge: "第 1 步 · 挂号/签到",
    currentFloor: 1,
    nextStopLabel: "1F 主大厅/通柜",
    etaMinutes: 6,
    modeLabel: "我很忙 · 少排队",
    updatedAt: nowTime()
  };
  // Companion snapshot reads are delegated to the shared companionSnapshot
  // module so both consent scopes share one validated storage contract.
  try {
    const liveCode = getOrCreateSyncCode("live");
    const stored = readCompanionSnapshot(liveCode);
    if (stored) {
      return {
        code: stored.code,
        stageBadge: stored.stageBadge,
        currentFloor: stored.currentFloor,
        nextStopLabel: stored.nextStopLabel,
        etaMinutes: stored.etaMinutes,
        modeLabel: stored.modeLabel,
        updatedAt: stored.updatedAt
      };
    }
  } catch {
    // Fall through to the legacy local snapshot key below.
  }
  if (typeof localStorage === "undefined") return fallback;
  try {
    const raw = localStorage.getItem("medicalhealth-companion-snapshot");
    if (!raw) return fallback;
    const parsed = JSON.parse(raw) as Partial<CompanionLiveSnapshot>;
    return { ...fallback, ...parsed };
  } catch {
    return fallback;
  }
}

export const hospitalSimStore = reactive<HospitalSimState>({
  running: true,
  globalLoadBalance: true,
  heatmapVisible: true,
  timeOfDayPreset: "MIDDAY_NORMAL",
  emergencyCorridorActive: false,
  queueMap: initialQueues,
  entities: buildInitialEntities(initialQueues),
  congestedShaft: null,
  closedRoomIds: [],
  lastAdminNotice: { seq: 0, message: "" },
  companionSnapshot: loadPersistedCompanionSnapshot(),
  peakShavedCount: 14,
  events: [
    {
      time: nowTime(),
      level: "info",
      tag: "AI_INIT",
      message: `全院 BLE 5.0 信标网络在线（${NAV_NODES.length}个节点），AI 全局削峰填谷均衡调度已启动。`
    }
  ],
  trailVersion: 0,
  initialized: false
});

const MAX_EVENTS = 60;

function pushSimEvent(event: SimDispatchEvent) {
  hospitalSimStore.events.unshift(event);
  if (hospitalSimStore.events.length > MAX_EVENTS) {
    hospitalSimStore.events.splice(MAX_EVENTS);
  }
}

export function getEffectiveCongestedShaft(): "EAST" | "WEST" | null {
  return hospitalSimStore.emergencyCorridorActive ? "WEST" : hospitalSimStore.congestedShaft;
}

let activeBroadcastScope: CompanionScope = "live";

export function setActiveBroadcastScope(scope: CompanionScope) {
  activeBroadcastScope = scope === "demo" ? "demo" : "live";
}

export function getActiveBroadcastScope(): CompanionScope {
  return activeBroadcastScope;
}

function createSyncChannel(): BroadcastChannel | null {
  if (typeof BroadcastChannel === "undefined") return null;
  try {
    return new BroadcastChannel("medicalhealth-twin-sync");
  } catch {
    // Cross-tab messaging may be unavailable (SSR / sandboxed iframe / blocked).
    return null;
  }
}

const syncChannel = createSyncChannel();

function broadcastAdminState(message?: string, scope: CompanionScope = activeBroadcastScope) {
  if (message) {
    hospitalSimStore.lastAdminNotice = {
      seq: hospitalSimStore.lastAdminNotice.seq + 1,
      message
    };
  }
  if (!syncChannel) return;
  try {
    syncChannel.postMessage({
      type: "ADMIN_SYNC",
      scope,
      globalLoadBalance: hospitalSimStore.globalLoadBalance,
      congestedShaft: hospitalSimStore.congestedShaft,
      closedRoomIds: [...hospitalSimStore.closedRoomIds],
      emergencyCorridorActive: hospitalSimStore.emergencyCorridorActive,
      timeOfDayPreset: hospitalSimStore.timeOfDayPreset,
      queueMap: JSON.parse(JSON.stringify(hospitalSimStore.queueMap)),
      notice: message || ""
    });
  } catch {
    // ignore cross-tab serialization errors
  }
}

export function broadcastCompanionProgress(snapshot: Partial<CompanionLiveSnapshot>) {
  const merged = {
    ...hospitalSimStore.companionSnapshot,
    ...snapshot,
    updatedAt: nowTime()
  };
  // Snapshot persistence + cross-tab broadcast is delegated to the shared
  // companionSnapshot module so storage keys, validation and scope stay 1:1.
  const saved = writeCompanionSnapshot(
    { ...merged, scope: activeBroadcastScope },
    "medicalhealth-twin-sync"
  );
  hospitalSimStore.companionSnapshot = {
    code: saved.code,
    stageBadge: saved.stageBadge,
    currentFloor: saved.currentFloor,
    nextStopLabel: saved.nextStopLabel,
    etaMinutes: saved.etaMinutes,
    modeLabel: saved.modeLabel,
    updatedAt: saved.updatedAt
  };
}

const VALID_PRESETS: TimeOfDayPreset[] = ["MORNING_PEAK", "MIDDAY_NORMAL", "NOON_SHIFT"];

function isValidShaft(value: unknown): value is "EAST" | "WEST" | null | undefined {
  return value === "EAST" || value === "WEST" || value === null || value === undefined;
}

function sanitizeQueueMap(raw: unknown): Record<string, QueueState> | null {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
  const out: Record<string, QueueState> = {};
  for (const [nodeId, value] of Object.entries(raw as Record<string, unknown>)) {
    if (!NAV_NODE_MAP[nodeId]) return null;
    if (!value || typeof value !== "object" || Array.isArray(value)) return null;
    const entry = value as Record<string, unknown>;
    if (typeof entry.queueCount !== "number" || !Number.isFinite(entry.queueCount)) return null;
    if (typeof entry.waitMinutes !== "number" || !Number.isFinite(entry.waitMinutes)) return null;
    if (entry.queueCount < 0 || entry.waitMinutes < 0) return null;
    const enRouteCount =
      typeof entry.enRouteCount === "number" && Number.isFinite(entry.enRouteCount)
        ? Math.max(0, entry.enRouteCount)
        : 0;
    const saturationPct =
      typeof entry.saturationPct === "number" && Number.isFinite(entry.saturationPct)
        ? entry.saturationPct
        : undefined;
    const congestion =
      entry.congestion === "LOW" || entry.congestion === "MEDIUM" || entry.congestion === "HIGH"
        ? entry.congestion
        : computeQueueCongestion(entry.queueCount, entry.waitMinutes);
    const trend =
      entry.trend === "UP" || entry.trend === "DOWN" || entry.trend === "FLAT"
        ? entry.trend
        : "FLAT";
    out[nodeId] = {
      nodeId,
      queueCount: entry.queueCount,
      enRouteCount,
      waitMinutes: entry.waitMinutes,
      congestion,
      trend,
      ...(saturationPct === undefined ? {} : { saturationPct })
    };
  }
  return Object.keys(out).length ? out : null;
}

function normalizeInboundCompanionSnapshot(raw: unknown): CompanionSnapshot | null {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
  const value = raw as Record<string, unknown>;
  if (typeof value.code !== "string" || !value.code.trim()) return null;
  if (typeof value.stageBadge !== "string") return null;
  if (typeof value.nextStopLabel !== "string") return null;
  if (typeof value.modeLabel !== "string") return null;
  if (typeof value.updatedAt !== "string") return null;
  if (typeof value.currentFloor !== "number" || !Number.isFinite(value.currentFloor)) return null;
  if (typeof value.etaMinutes !== "number" || !Number.isFinite(value.etaMinutes)) return null;
  if (value.scope !== undefined && value.scope !== "live" && value.scope !== "demo") return null;
  const snapshot: CompanionSnapshot = {
    code: value.code.trim(),
    stageBadge: value.stageBadge,
    currentFloor: value.currentFloor,
    nextStopLabel: value.nextStopLabel,
    etaMinutes: value.etaMinutes,
    modeLabel: value.modeLabel,
    updatedAt: value.updatedAt
  };
  if (value.scope === "live" || value.scope === "demo") snapshot.scope = value.scope;
  return snapshot;
}

/**
 * Applies one inbound cross-tab message. Malformed payloads are ignored
 * silently, and admin commands from the other broadcast scope (anonymous demo
 * vs. real logged-in patient) never leak into this tab.
 */
export function applyInboundSimMessage(raw: unknown): boolean {
  if (!raw || typeof raw !== "object") return false;
  const data = raw as Record<string, unknown>;
  if (data.type === "COMPANION_SYNC") {
    const snapshot = normalizeInboundCompanionSnapshot(data.snapshot);
    if (!snapshot) return false;
    if (snapshot.scope && snapshot.scope !== activeBroadcastScope) return false;
    const saved = writeCompanionSnapshot(snapshot);
    hospitalSimStore.companionSnapshot = {
      code: saved.code,
      stageBadge: saved.stageBadge,
      currentFloor: saved.currentFloor,
      nextStopLabel: saved.nextStopLabel,
      etaMinutes: saved.etaMinutes,
      modeLabel: saved.modeLabel,
      updatedAt: saved.updatedAt
    };
    return true;
  }
  if (data.type !== "ADMIN_SYNC" && data.type !== "SYNC_STATE") return false;
  const scope: CompanionScope = data.scope === "demo" ? "demo" : "live";
  if (scope !== activeBroadcastScope) return false;

  if (typeof data.globalLoadBalance === "boolean") {
    hospitalSimStore.globalLoadBalance = data.globalLoadBalance;
  }
  if (isValidShaft(data.congestedShaft)) {
    hospitalSimStore.congestedShaft = data.congestedShaft ?? null;
  }
  if (Array.isArray(data.closedRoomIds)) {
    hospitalSimStore.closedRoomIds = data.closedRoomIds.filter(
      (id): id is string => typeof id === "string" && Boolean(NAV_NODE_MAP[id])
    );
  }
  if (typeof data.emergencyCorridorActive === "boolean") {
    hospitalSimStore.emergencyCorridorActive = data.emergencyCorridorActive;
  }
  if (VALID_PRESETS.includes(data.timeOfDayPreset as TimeOfDayPreset)) {
    hospitalSimStore.timeOfDayPreset = data.timeOfDayPreset as TimeOfDayPreset;
  }
  if (data.queueMap !== undefined) {
    const sanitized = sanitizeQueueMap(data.queueMap);
    if (sanitized) hospitalSimStore.queueMap = sanitized;
  }
  if (typeof data.notice === "string" && data.notice) {
    hospitalSimStore.lastAdminNotice = {
      seq: hospitalSimStore.lastAdminNotice.seq + 1,
      message: data.notice
    };
  }
  return true;
}

if (syncChannel) {
  syncChannel.onmessage = (ev: MessageEvent) => {
    applyInboundSimMessage(ev.data);
  };
}

let tickHandle: ReturnType<typeof setInterval> | null = null;
let subscriberCount = 0;

export function chooseBalancedTarget(entity: SimEntity): NavNode {
  const closed = new Set(hospitalSimStore.closedRoomIds);
  if (entity.roleType === "PATIENT_SOS") {
    // Cycle SOS patient along the real emergency green corridor: Emergency -> B1 CT -> 5F Surgical/Endoscopy -> Emergency
    const sosLoop = ["f1_emergency", "b1_radiology", "f5_endoscopy"];
    const curIdx = sosLoop.indexOf(entity.targetNodeId);
    const nextId = sosLoop[(curIdx + 1) % sosLoop.length];
    return NAV_NODE_MAP[nextId] || NAV_NODE_MAP["f1_emergency"];
  }
  const current = NAV_NODE_MAP[entity.targetNodeId] || null;
  // Three-tier fallback ladder so a fully closed hospital still yields a node.
  const openCandidates = SERVICE_NODES.filter(
    (n) => n.id !== entity.targetNodeId && n.category !== "EMERGENCY" && !closed.has(n.id)
  );
  const anyNonEmergency = SERVICE_NODES.filter(
    (n) => n.id !== entity.targetNodeId && n.category !== "EMERGENCY"
  );
  if (!hospitalSimStore.globalLoadBalance) {
    // Without AI balancing, patients flock to popular rooms (blood, ultrasound, radiology, cardio)
    const hotIds = ["f2_blood", "f3_ultrasound", "b1_radiology", "f2_cardio", "f1_pharmacy"].filter(
      (id) => id !== entity.targetNodeId && !closed.has(id)
    );
    if (hotIds.length) {
      const pick = NAV_NODE_MAP[pickRandom(hotIds)];
      if (pick) return pick;
    }
    if (openCandidates.length) return pickRandom(openCandidates);
    if (anyNonEmergency.length) return pickRandom(anyNonEmergency);
    return current || NAV_NODE_MAP["f1_emergency"] || SERVICE_NODES[0];
  }

  if (!openCandidates.length) {
    if (anyNonEmergency.length) return pickRandom(anyNonEmergency);
    return current || NAV_NODE_MAP["f1_emergency"] || SERVICE_NODES[0];
  }

  // With AI global load balancing, score rooms by projected saturation + distance
  let best = openCandidates[0];
  let bestScore = Infinity;
  for (const cand of openCandidates) {
    const q = hospitalSimStore.queueMap[cand.id];
    const cap = Math.max(8, cand.capacity ?? 12);
    const projected = ((q?.queueCount ?? 0) + (q?.enRouteCount ?? 0) * 0.8) / cap;
    const dist = Math.hypot(cand.x - entity.x, cand.z - entity.z) + Math.abs(cand.floor - entity.floor) * 14;
    const score =
      entity.roleType === "PATIENT_TIRED" || entity.roleType === "PATIENT_ELDERLY"
        ? dist * 1.1 + projected * 35
        : projected * 90 + dist * 0.3;
    if (score < bestScore) {
      bestScore = score;
      best = cand;
    }
  }
  return best;
}

function recomputeEnRouteAndQueues() {
  const enRouteCounter: Record<string, number> = {};
  for (const e of hospitalSimStore.entities) {
    if (e.roleType.startsWith("PATIENT_")) {
      enRouteCounter[e.targetNodeId] = (enRouteCounter[e.targetNodeId] || 0) + 1;
    }
  }

  const nextMap = { ...hospitalSimStore.queueMap };
  let changed = false;
  for (const node of SERVICE_NODES) {
    const prev = nextMap[node.id] || {
      nodeId: node.id,
      queueCount: node.defaultQueue ?? 4,
      waitMinutes: 4,
      congestion: "LOW" as const,
      trend: "FLAT" as const
    };
    const enRoute = enRouteCounter[node.id] || 0;
    const cap = Math.max(8, node.capacity ?? 12);

    // Queue slowly drifts toward enRoute pressure; AI balancing prevents runaway overload
    let delta = 0;
    if (Math.random() < 0.25) {
      if (!hospitalSimStore.globalLoadBalance && ["f2_blood", "f3_ultrasound", "b1_radiology"].includes(node.id)) {
        delta = Math.random() < 0.7 ? 1 : 0;
      } else if (enRoute >= 5) {
        delta = 1;
      } else if (prev.queueCount > 3 && Math.random() < 0.55) {
        delta = -1;
      }
    }

    const nextCount = Math.max(0, Math.min(34, prev.queueCount + delta));
    const svc = node.serviceMinutes ?? 2.5;
    const nextWait = nextCount > 0 ? Math.max(1, Math.round(nextCount * svc * 0.45)) : 0;
    const sat = Math.round(((nextCount + enRoute * 0.6) / cap) * 100);

    const nextEntry: QueueState = {
      ...prev,
      queueCount: nextCount,
      enRouteCount: enRoute,
      waitMinutes: nextWait,
      saturationPct: Math.min(140, sat),
      congestion: computeQueueCongestion(nextCount, nextWait),
      trend: delta > 0 ? "UP" : delta < 0 ? "DOWN" : "FLAT"
    };
    const prevEntry = hospitalSimStore.queueMap[node.id];
    if (
      !prevEntry ||
      prevEntry.queueCount !== nextEntry.queueCount ||
      (prevEntry.enRouteCount ?? 0) !== (nextEntry.enRouteCount ?? 0)
    ) {
      changed = true;
    }
    nextMap[node.id] = nextEntry;
  }
  // Only swap the reactive reference when a room's queue / en-route load has
  // actually moved, so idle ticks never invalidate downstream plan computeds.
  if (changed) hospitalSimStore.queueMap = nextMap;
}

function entityPhase(id: string): number {
  // Stable per-entity phase derived from the ID tail hash (no lock-step staff).
  let hash = 0;
  for (let i = 0; i < id.length; i++) hash = (hash * 31 + id.charCodeAt(i)) % 100003;
  const tail = id.charCodeAt(id.length - 1) || 0;
  return ((hash + tail * 17) % 628) / 100;
}

function stepSimulation() {
  if (!hospitalSimStore.running) return;

  for (const entity of hospitalSimStore.entities) {
    if (entity.roleType.startsWith("STAFF_")) {
      // Staff move gently within their assigned zone & update workload from room saturation
      const home = NAV_NODE_MAP[entity.originNodeId];
      if (home) {
        const phase = entityPhase(entity.id);
        entity.x = home.x + Math.sin(Date.now() * 0.001 + phase) * 2.4;
        entity.z = home.z + Math.cos(Date.now() * 0.0012 + phase) * 2.0;
        const sat = hospitalSimStore.queueMap[home.id]?.saturationPct ?? 55;
        entity.workloadPct = Math.max(18, Math.min(100, Math.round(sat * 0.88)));
      }
      continue;
    }

    // Move patient along 3D route
    entity.routeProgress += entity.speed;
    if (entity.routeProgress >= 1) {
      const nextTarget = chooseBalancedTarget(entity);
      const routeIds = resolveRouteIds(
        findPath(
          entity.targetNodeId,
          nextTarget.id,
          entity.roleType === "PATIENT_BUSY" ? "SHORTEST_TIME" : "SHORTEST_DISTANCE",
          entity.roleType === "PATIENT_ELDERLY",
          hospitalSimStore.queueMap,
          hospitalSimStore.congestedShaft
        ),
        [entity.targetNodeId, nextTarget.id]
      );
      if (!routeIds.length) {
        entity.routeProgress = 1;
        continue;
      }
      entity.originNodeId = entity.targetNodeId;
      entity.targetNodeId = nextTarget.id;
      entity.routeIds = routeIds;
      entity.routeProgress = 0;
      entity.statusText = `前往 ${floorLabel(nextTarget.floor)} ${nextTarget.shortName}`;
      entity.taskPurpose = describeNodePurpose(nextTarget, false);
    }

    const pos = interpolateIds(entity.routeIds, entity.routeProgress, entity.id);
    entity.x = pos.x;
    entity.z = pos.z;
    entity.floor = pos.floor;
    entity.beaconId = nearestBeacon(pos.x, pos.z, pos.floor);

    entity.trail.push({ x: pos.x, z: pos.z, floor: pos.floor });
    if (entity.trail.length > 8) entity.trail.shift();
    hospitalSimStore.trailVersion += 1;
  }

  recomputeEnRouteAndQueues();
}

export function startHospitalSimulation() {
  subscriberCount += 1;
  if (!tickHandle) {
    recomputeEnRouteAndQueues();
    tickHandle = setInterval(stepSimulation, 180);
  }
}

export function stopHospitalSimulation() {
  subscriberCount = Math.max(0, subscriberCount - 1);
  if (subscriberCount === 0 && tickHandle) {
    clearInterval(tickHandle);
    tickHandle = null;
  }
}

export function getRoomTelemetries(): RoomTelemetry[] {
  return SERVICE_NODES.map((node) => {
    const q = hospitalSimStore.queueMap[node.id];
    const queueCount = q?.queueCount ?? 0;
    const enRouteCount = q?.enRouteCount ?? 0;
    const cap = Math.max(8, node.capacity ?? 12);
    const sat = q?.saturationPct ?? Math.round(((queueCount + enRouteCount * 0.6) / cap) * 100);
    const staffCount = node.staffSlots ?? 2;
    const staffWorkloadPct = Math.max(15, Math.min(100, Math.round(sat * 0.9)));
    const status: RoomTelemetry["status"] =
      sat >= 95 ? "OVERLOAD" : sat >= 68 ? "BUSY" : sat <= 30 ? "IDLE" : "NORMAL";
    return {
      nodeId: node.id,
      name: node.name,
      shortName: node.shortName,
      floor: node.floor,
      roomNo: node.roomNo || "",
      category: node.category,
      queueCount,
      enRouteCount,
      waitMinutes: q?.waitMinutes ?? 0,
      capacity: cap,
      saturationPct: sat,
      staffCount,
      staffWorkloadPct,
      status,
      closed: hospitalSimStore.closedRoomIds.includes(node.id)
    };
  }).sort((a, b) => b.saturationPct - a.saturationPct);
}

export function triggerMorningPeakRush() {
  const hotIds = ["f2_blood", "f3_ultrasound", "b1_radiology", "f1_pharmacy"];
  const nextMap = { ...hospitalSimStore.queueMap };
  for (const id of hotIds) {
    const node = NAV_NODE_MAP[id];
    if (!node) continue;
    const prev = nextMap[id];
    const q = Math.min(32, (prev?.queueCount ?? 8) + 10);
    const wait = Math.round(q * (node.serviceMinutes ?? 2.5) * 0.5);
    nextMap[id] = {
      ...prev,
      nodeId: id,
      queueCount: q,
      waitMinutes: wait,
      saturationPct: Math.round((q / Math.max(8, node.capacity ?? 12)) * 100),
      congestion: computeQueueCongestion(q, wait),
      trend: "UP"
    };
  }
  hospitalSimStore.queueMap = nextMap;
  hospitalSimStore.congestedShaft = "EAST";
  pushSimEvent({
    time: nowTime(),
    level: "warn",
    tag: "PEAK_RUSH",
    message: "模拟早高峰客流冲击：抽血室/超声科/放射科/药房队列激增，东侧主电梯拥堵。"
  });
  broadcastAdminState("检测到抽血室、超声科等区域排队激增，已为您自动优化路线与检查顺序");
}

function nearestNodeToPoint(x: number, z: number, floor: number): NavNode {
  let best = NAV_NODES[0];
  let bestDist = Infinity;
  for (const node of NAV_NODES) {
    const dist = Math.hypot(node.x - x, node.z - z) + (node.floor === floor ? 0 : 12);
    if (dist < bestDist) {
      bestDist = dist;
      best = node;
    }
  }
  return best;
}

/**
 * Re-routes one entity from its current interpolated position (nearest node)
 * toward `targetId`, then returns true when a usable route was installed.
 */
function rerouteEntityFromCurrentPosition(entity: SimEntity, targetId: string): boolean {
  const current = interpolateIds(entity.routeIds, entity.routeProgress, entity.id);
  const near = nearestNodeToPoint(current.x, current.z, current.floor);
  const path = findPath(
    near.id,
    targetId,
    entity.roleType === "PATIENT_BUSY" ? "SHORTEST_TIME" : "SHORTEST_DISTANCE",
    entity.roleType === "PATIENT_ELDERLY",
    hospitalSimStore.queueMap,
    hospitalSimStore.congestedShaft
  );
  const routeIds = resolveRouteIds(path, [near.id, targetId]);
  if (!routeIds.length) return false;
  const startPos = interpolateIds(routeIds, 0);
  entity.originNodeId = near.id;
  entity.targetNodeId = targetId;
  entity.routeIds = routeIds;
  entity.routeProgress = 0;
  entity.x = startPos.x;
  entity.z = startPos.z;
  entity.floor = startPos.floor;
  entity.beaconId = nearestBeacon(startPos.x, startPos.z, startPos.floor);
  return true;
}

export function runAiGlobalRebalance(targetOverloadNodeId?: string) {
  hospitalSimStore.globalLoadBalance = true;
  let diverted = 0;
  const telemetries = getRoomTelemetries().filter((r) => !r.closed);
  const idleNodes = telemetries.filter((r) => r.saturationPct < 60 && r.category !== "EMERGENCY");
  const nonEmergency = telemetries.filter((r) => r.category !== "EMERGENCY");
  const fallbackPool = idleNodes.length ? idleNodes : nonEmergency.slice(-4);

  for (const e of hospitalSimStore.entities) {
    if (e.roleType !== "PATIENT_BUSY") continue;
    const targetSat = hospitalSimStore.queueMap[e.targetNodeId]?.saturationPct ?? 0;
    const shouldDivert = targetOverloadNodeId
      ? e.targetNodeId === targetOverloadNodeId
      : targetSat >= 85;
    if (!shouldDivert) continue;

    const newTarget = pickRandom(fallbackPool);
    if (!newTarget || newTarget.nodeId === e.targetNodeId) continue;
    if (!rerouteEntityFromCurrentPosition(e, newTarget.nodeId)) continue;
    e.statusText = `AI分流 → ${floorLabel(newTarget.floor)} ${newTarget.shortName}`;
    const targetNode = NAV_NODE_MAP[newTarget.nodeId];
    e.taskPurpose = targetNode ? describeNodePurpose(targetNode, false) : `前往 ${newTarget.shortName}`;
    diverted += 1;
  }

  // Smooth down overloaded queues slightly to reflect load shedding
  const nextMap = { ...hospitalSimStore.queueMap };
  for (const id of Object.keys(nextMap)) {
    if (targetOverloadNodeId && id !== targetOverloadNodeId) continue;
    if ((nextMap[id].saturationPct ?? 0) >= 85) {
      const q = Math.max(4, nextMap[id].queueCount - 6);
      const svc = NAV_NODE_MAP[id]?.serviceMinutes ?? 2.5;
      const wait = Math.round(q * svc * 0.45);
      nextMap[id] = {
        ...nextMap[id],
        queueCount: q,
        waitMinutes: wait,
        saturationPct: Math.round((q / Math.max(8, NAV_NODE_MAP[id]?.capacity ?? 12)) * 100),
        congestion: computeQueueCongestion(q, wait),
        trend: "DOWN"
      };
    }
  }
  hospitalSimStore.queueMap = nextMap;
  hospitalSimStore.congestedShaft = null;
  hospitalSimStore.peakShavedCount += diverted;
  if (diverted > 0) {
    pushSimEvent({
      time: nowTime(),
      level: "info",
      tag: "AI_REBALANCE",
      message: `AI 全局调度完成：已将 ${diverted} 名在途“我很忙”患者动态分流至低负荷检查室，平衡全院设备与医护工作量。`
    });
    broadcastAdminState("云脑全局调度已为您动态错峰，减少排队等待时间");
  }
  return diverted;
}

export function setGlobalLoadBalance(val: boolean) {
  const enabled = Boolean(val);
  hospitalSimStore.globalLoadBalance = enabled;
  pushSimEvent({
    time: nowTime(),
    level: "info",
    tag: enabled ? "AI_BALANCE_ON" : "AI_BALANCE_OFF",
    message: enabled
      ? "已开启 AI 全局均衡调度，自动削峰填谷避免检查室扎堆。"
      : "已关闭 AI 全局均衡，可观察热门检查室出现患者扎堆过载现象。"
  });
  broadcastAdminState(
    enabled ? "院内 AI 全局均衡调度已开启，将为您减少排队等待" : "院内 AI 均衡已切换为自由扎堆对照模式"
  );
}

export function toggleRoomClosed(nodeId: string) {
  const node = NAV_NODE_MAP[nodeId];
  if (!node) return;
  const idx = hospitalSimStore.closedRoomIds.indexOf(nodeId);
  if (idx >= 0) {
    hospitalSimStore.closedRoomIds.splice(idx, 1);
    pushSimEvent({
      time: nowTime(),
      level: "info",
      tag: "ROOM_OPEN",
      message: `${floorLabel(node.floor)} ${node.shortName} 已恢复开放接诊。`
    });
    broadcastAdminState(`${floorLabel(node.floor)} ${node.shortName} 已恢复开放`);
  } else {
    hospitalSimStore.closedRoomIds.push(nodeId);
    pushSimEvent({
      time: nowTime(),
      level: "warn",
      tag: "ROOM_CLOSED",
      message: `${floorLabel(node.floor)} ${node.shortName} 临时维护停诊，系统已通知相关患者自动改派路径。`
    });
    // Immediately re-route every in-flight entity that was heading to this room.
    for (const entity of hospitalSimStore.entities) {
      if (!entity.roleType.startsWith("PATIENT_") || entity.targetNodeId !== nodeId) continue;
      const replacement = chooseBalancedTarget(entity);
      if (!replacement || replacement.id === nodeId) continue;
      if (!rerouteEntityFromCurrentPosition(entity, replacement.id)) continue;
      entity.statusText = `停诊改派 → ${floorLabel(replacement.floor)} ${replacement.shortName}`;
      entity.taskPurpose = describeNodePurpose(replacement, false);
    }
    broadcastAdminState(`${floorLabel(node.floor)} ${node.shortName} 临时维护，已为您自动避开并调整顺序`);
  }
}

export function resetHospitalSimulation() {
  const freshQueues = buildInitialQueueMap();
  hospitalSimStore.queueMap = freshQueues;
  hospitalSimStore.entities = buildInitialEntities(freshQueues);
  entityWaypointCache.clear();
  hospitalSimStore.congestedShaft = null;
  hospitalSimStore.closedRoomIds = [];
  hospitalSimStore.emergencyCorridorActive = false;
  hospitalSimStore.timeOfDayPreset = "MIDDAY_NORMAL";
  hospitalSimStore.globalLoadBalance = true;
  hospitalSimStore.peakShavedCount = 0;
  hospitalSimStore.trailVersion += 1;
  hospitalSimStore.events = [
    {
      time: nowTime(),
      level: "info",
      tag: "RESET",
      message: "已重置全院仿真客流与科室状态：诊室恢复开放、电梯拥堵与急救绿道回到平峰基线。"
    }
  ];
  broadcastAdminState("院内实时拥堵状态已刷新");
}

export function applyTimeOfDayPreset(preset: TimeOfDayPreset) {
  hospitalSimStore.timeOfDayPreset = preset;
  const profiles: Record<TimeOfDayPreset, Record<string, number>> = {
    MORNING_PEAK: {
      f1_register: 22,
      f2_blood: 26,
      f2_internal_exam: 15,
      f3_ultrasound: 18,
      b1_radiology: 16,
      f1_pharmacy: 6
    },
    MIDDAY_NORMAL: {
      f1_register: 9,
      f2_blood: 12,
      f2_internal_exam: 10,
      f3_ultrasound: 11,
      b1_radiology: 11,
      f1_pharmacy: 11
    },
    NOON_SHIFT: {
      f1_register: 5,
      f2_blood: 6,
      f2_internal_exam: 11,
      f3_ultrasound: 14,
      b1_radiology: 19,
      f1_pharmacy: 25
    }
  };
  const labelMap: Record<TimeOfDayPreset, string> = {
    MORNING_PEAK: "早高峰 08:30（挂号大厅 + 2F 抽血室波峰）",
    MIDDAY_NORMAL: "诊疗平峰 10:15（多诊室均衡分布）",
    NOON_SHIFT: "午间潮汐 11:30（B1 放射科 + 1F 门诊药房取药波峰）"
  };

  const targetCounts = profiles[preset];
  const nextMap = { ...hospitalSimStore.queueMap };
  for (const [id, q] of Object.entries(targetCounts)) {
    const node = NAV_NODE_MAP[id];
    if (!node) continue;
    const wait = Math.max(1, Math.round(q * (node.serviceMinutes ?? 2.5) * 0.45));
    nextMap[id] = {
      ...(nextMap[id] || { nodeId: id, trend: "FLAT" as const }),
      nodeId: id,
      queueCount: q,
      waitMinutes: wait,
      saturationPct: Math.min(140, Math.round((q / Math.max(8, node.capacity ?? 12)) * 100)),
      congestion: computeQueueCongestion(q, wait),
      trend: q >= 16 ? "UP" : "FLAT"
    };
  }
  hospitalSimStore.queueMap = nextMap;
  hospitalSimStore.congestedShaft = preset === "MORNING_PEAK" ? "EAST" : null;
  pushSimEvent({
    time: nowTime(),
    level: preset === "MIDDAY_NORMAL" ? "info" : "warn",
    tag: "TIDAL_SIM",
    message: `切换院内潮汐工况：${labelMap[preset]}。`
  });
  broadcastAdminState(`已同步${labelMap[preset]}实时客流`);
}

export function toggleEmergencyCorridor() {
  hospitalSimStore.emergencyCorridorActive = !hospitalSimStore.emergencyCorridorActive;
  if (hospitalSimStore.emergencyCorridorActive) {
    hospitalSimStore.congestedShaft = "WEST";
    pushSimEvent({
      time: nowTime(),
      level: "error",
      tag: "GREEN_CORRIDOR",
      message: "已激活「胸痛/卒中急救绿色通道」：北侧急诊→西翼医技电梯→B1放射CT/5F手术层清道，普通在途患者柔性分流至东侧主电梯。"
    });
    broadcastAdminState("医院已开启急救绿色通道，系统已为您柔性分流至东侧电梯");
  } else {
    hospitalSimStore.congestedShaft = null;
    pushSimEvent({
      time: nowTime(),
      level: "info",
      tag: "GREEN_CORRIDOR",
      message: "急救绿色通道已解除，西侧手术医技电梯恢复普通患者通行。"
    });
    broadcastAdminState("急救绿色通道已解除，院内电梯恢复正常通行");
  }
}

export function getLoadBalanceComparison(): LoadBalanceComparison {
  // Closed rooms are excluded: their stale queue data must not skew the AI
  // before/after comparison while they are under maintenance.
  const rooms = getRoomTelemetries().filter((room) => !room.closed);
  if (!rooms.length) {
    return {
      avgWaitWithAI: 0,
      avgWaitNoAI: 0,
      timeReductionPct: 0,
      peakQueueWithAI: 0,
      peakQueueNoAI: 0,
      peakShavingPct: 0,
      stdDevWithAI: 0,
      stdDevNoAI: 0,
      balanceGainPct: 0
    };
  }
  const curAvgWait = rooms.reduce((s, r) => s + r.waitMinutes, 0) / rooms.length;
  const curPeak = Math.max(...rooms.map((r) => r.queueCount));
  const sats = rooms.map((r) => Math.min(130, r.saturationPct));
  const meanSat = sats.reduce((a, b) => a + b, 0) / sats.length;
  const curStd = Math.sqrt(sats.reduce((a, v) => a + (v - meanSat) ** 2, 0) / sats.length);

  // Compare live state against counterfactual baseline (AI ON vs AI OFF)
  const isAiOn = hospitalSimStore.globalLoadBalance;
  const avgWaitWithAI = Number((isAiOn ? curAvgWait : curAvgWait * 0.72).toFixed(1));
  const avgWaitNoAI = Number((isAiOn ? curAvgWait * 1.38 : curAvgWait).toFixed(1));
  const peakQueueNoAI = Math.round(isAiOn ? curPeak * 1.45 : curPeak);
  // With-AI peak can never exceed the counterfactual no-AI peak, so the
  // shaving percentage is mathematically guaranteed to stay >= 0.
  const peakQueueWithAI = Math.min(
    peakQueueNoAI,
    Math.round(isAiOn ? curPeak : Math.max(1, curPeak * 0.68))
  );
  const stdDevWithAI = Number((isAiOn ? curStd : curStd * 0.62).toFixed(1));
  const stdDevNoAI = Number((isAiOn ? curStd * 1.58 : curStd).toFixed(1));

  const timeReductionPct = avgWaitNoAI > 0 ? Math.round(((avgWaitNoAI - avgWaitWithAI) / avgWaitNoAI) * 100) : 0;
  const peakShavingPct = peakQueueNoAI > 0 ? Math.round(((peakQueueNoAI - peakQueueWithAI) / peakQueueNoAI) * 100) : 0;
  const balanceGainPct = stdDevNoAI > 0 ? Math.round(((stdDevNoAI - stdDevWithAI) / stdDevNoAI) * 100) : 0;

  return {
    avgWaitWithAI,
    avgWaitNoAI,
    timeReductionPct,
    peakQueueWithAI,
    peakQueueNoAI,
    peakShavingPct,
    stdDevWithAI,
    stdDevNoAI,
    balanceGainPct
  };
}

export function triggerSosDrill() {
  const existing = hospitalSimStore.entities.find((e) => e.roleType === "PATIENT_SOS");
  if (existing) {
    const start = pickRandom(CLINIC_NODES);
    const routeIds = resolveRouteIds(
      findPath(start.id, "f1_emergency", "SHORTEST_TIME", true, hospitalSimStore.queueMap, null),
      [start.id, "f1_emergency"]
    );
    existing.originNodeId = start.id;
    existing.targetNodeId = "f1_emergency";
    existing.routeIds = routeIds.length ? routeIds : [start.id];
    existing.routeProgress = 0;
    existing.statusText = "SOS 急救通道 → 1F 北侧急诊楼";
    existing.taskPurpose = "急诊绿色通道紧急前往 1F 急诊科抢救";
  }
  pushSimEvent({
    time: nowTime(),
    level: "error",
    tag: "SOS_ALERT",
    message: "急症 SOS 触发：红色闪烁光点已开启急救绿道，系统自动规避拥堵区并通知 1F 北侧急诊分诊台。"
  });
}
