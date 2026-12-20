<template>
  <div class="viewer-shell" :class="{ compact }" ref="containerRef">
    <canvas
      ref="canvasRef"
      class="webgl-canvas"
      @pointerdown="onCanvasPointerDown"
      @pointermove="onCanvasPointerMove"
      @pointerup="onCanvasPointerUp"
      @pointercancel="onCanvasPointerUp"
    ></canvas>

    <!-- Friendly WebGL degradation card (no WebGL / lost context / blocked GPU) -->
    <div v-if="webglError" class="webgl-error-card" role="alert">
      <strong>当前浏览器无法启动 3D 实景导航</strong>
      <p>{{ webglError }}</p>
      <p class="webgl-error-hint">
        您仍可继续使用下方的行程清单与报到码完成就诊；如需 3D 实景，请开启浏览器硬件加速或更换支持
        WebGL 的浏览器。
      </p>
    </div>

    <!-- Minimalist Commercial AR Turn-by-Turn Capsule -->
    <div v-if="nextTargetNode" class="ar-hud" :class="{ compact }">
      <div class="ar-arrow-box" :class="{ vertical: isVerticalStep }">
        <svg viewBox="0 0 36 36" class="ar-svg" :style="{ transform: `rotate(${hudArrowDeg}deg)` }">
          <path d="M18 4 L30 18 H22 V32 H14 V18 H6 Z" fill="currentColor" />
        </svg>
      </div>
      <div class="ar-info">
        <div class="ar-primary">
          <span class="ar-verb">{{ hudInstruction }}</span>
          <span class="ar-dist">{{ Math.max(0, Math.round(distanceToNext)) }}m</span>
        </div>
        <div class="ar-sub">
          前往 <strong>{{ nextTargetNode.shortName }}</strong>
          <span class="dot">·</span>
          <span>{{ floorLabel(nextTargetNode.floor) }}</span>
          <span v-if="nextTargetNode.roomNo">({{ nextTargetNode.roomNo }}室)</span>
        </div>
      </div>
    </div>

    <!-- Compact View Switcher -->
    <div class="view-controls" :class="{ compact }">
      <button
        type="button"
        class="ctrl-pill"
        :class="{ active: camPreset === 'FIRST_PERSON' }"
        @click="setCamPreset('FIRST_PERSON')"
      >
        {{ compact ? "第一视角" : "第一人称实景" }}
      </button>
      <button
        type="button"
        class="ctrl-pill"
        :class="{ active: camPreset === 'FLOOR' }"
        @click="setCamPreset('FLOOR')"
      >
        {{ compact ? floorLabel(activePos.floor) + "俯视" : floorLabel(activePos.floor) + "楼层剖面" }}
      </button>
      <button
        type="button"
        class="ctrl-pill"
        :class="{ active: camPreset === 'EXTERIOR' }"
        @click="setCamPreset('EXTERIOR')"
      >
        {{ compact ? "整楼" : "协和实景" }}
      </button>
      <button
        v-if="!compact"
        type="button"
        class="ctrl-pill"
        :class="{ active: explodeMode }"
        @click="toggleExplode"
      >
        {{ explodeMode ? "还原整楼" : "楼层展开" }}
      </button>
    </div>

    <!-- Clean Non-Technical Floor Indicator Pill -->
    <div class="telemetry-chip" :class="{ compact }">
      <span class="pulse-dot"></span>
      <strong>{{ floorLabel(activePos.floor) }}</strong>
      <span class="sep">·</span>
      <span>{{ camPreset === "FIRST_PERSON" ? "实景漫游" : "室内定位中" }}</span>
    </div>

    <!-- Elevator Floor Picker / Escalator Status in First-Person -->
    <transition name="lift-fade">
      <div v-if="camPreset === 'FIRST_PERSON' && nearElevatorLobby" class="elevator-panel">
        <div class="elev-head">
          <span>电梯厅 · 选择楼层</span>
          <button
            v-if="canUseLift && nextTargetNode && availableElevatorFloors.includes(nextTargetNode.floor)"
            type="button"
            class="elev-quick-btn"
            @click="rideToFloor(nextTargetNode.floor)"
          >
            直达 {{ floorLabel(nextTargetNode.floor) }}
          </button>
        </div>
        <div class="elev-floors">
          <button
            v-for="fl in availableElevatorFloors"
            :key="fl"
            type="button"
            class="elev-floor-btn"
            :class="{
              current: activePos.floor === fl,
              target: nextTargetNode?.floor === fl
            }"
            @click="rideToFloor(fl)"
          >
            {{ floorLabel(fl) }}
          </button>
        </div>
      </div>
      <div v-else-if="camPreset === 'FIRST_PERSON' && activeEscalatorLabel" class="escalator-chip">
        <span>{{ activeEscalatorLabel }}</span>
      </div>
      <button
        v-else-if="camPreset === 'FIRST_PERSON' && canUseLift && nextTargetNode"
        type="button"
        class="lift-action-btn"
        @click="rideToFloor(nextTargetNode.floor)"
      >
        乘梯前往 {{ floorLabel(nextTargetNode.floor) }} ↑↓
      </button>
    </transition>

    <!-- Game-Style Virtual Movement Joystick (Bottom-Left in First-Person Mode) -->
    <div
      v-if="camPreset === 'FIRST_PERSON'"
      class="fp-joystick-wrap"
      :class="{ compact }"
    >
      <div
        ref="joyBaseRef"
        class="fp-joystick-base"
        :class="{ active: joyActive }"
        @pointerdown.stop="onJoyPointerDown"
        @pointermove.stop="onJoyPointerMove"
        @pointerup.stop="onJoyPointerUp"
        @pointercancel.stop="onJoyPointerUp"
      >
        <span class="joy-dir n">▲</span>
        <span class="joy-dir s">▼</span>
        <span class="joy-dir w">◀</span>
        <span class="joy-dir e">▶</span>
        <div
          class="fp-joystick-knob"
          :style="{ transform: `translate(${joyKnobX}px, ${joyKnobY}px)` }"
        ></div>
      </div>
      <span class="joy-hint">{{ hasMovedOnce ? "滑屏环顾" : "拖动行走 · 滑屏转头" }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from "vue";
import * as THREE from "three";
import { OrbitControls } from "three/examples/jsm/controls/OrbitControls.js";
import { RoomEnvironment } from "three/examples/jsm/environments/RoomEnvironment.js";
import {
  FLOOR_DEFS,
  floorElevation,
  floorLabel,
  NAV_NODE_MAP,
  type NavNode
} from "./pumchModel";
import type { QueueState, ScheduledTaskItem } from "./pathfinding";
import { buildCorridorWaypoints, type RouteWaypoint } from "./corridorRouting";
import { buildHospital3DModel, type BuiltHospitalScene } from "./threeHospitalBuilder";

const props = withDefaults(
  defineProps<{
    queueMap: Record<string, QueueState>;
    routeNodeIds: string[];
    scheduledTasks: ScheduledTaskItem[];
    simProgress: number;
    autoWalk?: boolean;
    congestedShaft?: "EAST" | "WEST" | null;
    activeNodeId?: string | null;
    compact?: boolean;
    elderlyAccessible?: boolean;
    anchorSnapSeq?: number;
    anchorNodeId?: string | null;
  }>(),
  {
    autoWalk: false,
    congestedShaft: null,
    activeNodeId: null,
    compact: false,
    elderlyAccessible: false,
    anchorSnapSeq: 0,
    anchorNodeId: null
  }
);

const emit = defineEmits<{
  (e: "select-node", node: NavNode): void;
  (e: "manual-walk"): void;
  (e: "near-target", nodeId: string): void;
}>();

const containerRef = ref<HTMLDivElement | null>(null);
const canvasRef = ref<HTMLCanvasElement | null>(null);
const joyBaseRef = ref<HTMLDivElement | null>(null);
const webglError = ref("");
const camPreset = ref<"FIRST_PERSON" | "EXTERIOR" | "FLOOR">(props.compact ? "FIRST_PERSON" : "EXTERIOR");
const explodeMode = ref(false);

const routeNodes = computed<NavNode[]>(() =>
  props.routeNodeIds
    .map((id) => NAV_NODE_MAP[id])
    .filter((n): n is NavNode => Boolean(n))
);

function sampleWaypointsAt(wps: RouteWaypoint[], t: number) {
  if (wps.length === 0) {
    return { x: 35, z: 16, y: floorElevation(1, 1.0), floor: 1, heading: -Math.PI * 0.65, segIdx: 0 };
  }
  if (wps.length === 1) {
    return {
      x: wps[0].x,
      z: wps[0].z,
      y: wps[0].y,
      floor: wps[0].floor,
      heading: 0,
      segIdx: 0
    };
  }
  // Arc-length parameterized sampling for constant-speed smooth movement
  const segLens: number[] = [];
  let totalLen = 0;
  for (let i = 0; i < wps.length - 1; i++) {
    const d = Math.hypot(wps[i + 1].x - wps[i].x, wps[i + 1].y - wps[i].y, wps[i + 1].z - wps[i].z);
    segLens.push(d);
    totalLen += d;
  }
  const targetDist = Math.max(0, Math.min(1, t)) * Math.max(0.001, totalLen);
  let acc = 0;
  let segIdx = 0;
  let localT = 0;
  for (let i = 0; i < segLens.length; i++) {
    if (acc + segLens[i] >= targetDist || i === segLens.length - 1) {
      segIdx = i;
      localT = segLens[i] > 0.001 ? Math.max(0, Math.min(1, (targetDist - acc) / segLens[i])) : 0;
      break;
    }
    acc += segLens[i];
  }

  const a = wps[segIdx];
  const b = wps[segIdx + 1];
  const x = a.x + (b.x - a.x) * localT;
  const z = a.z + (b.z - a.z) * localT;
  const y = a.y + (b.y - a.y) * localT;
  const floor = localT < 0.5 ? a.floor : b.floor;

  let dx = b.x - a.x;
  let dz = b.z - a.z;
  if (Math.hypot(dx, dz) < 0.2 && segIdx + 2 < wps.length) {
    const c = wps[segIdx + 2];
    dx = c.x - b.x;
    dz = c.z - b.z;
  }
  const heading = Math.hypot(dx, dz) > 0.05 ? Math.atan2(dx, dz) : 0;
  return { x, z, y, floor, heading, segIdx };
}

function sampleRouteAt(nodes: NavNode[], t: number, ex: number) {
  return sampleWaypointsAt(buildCorridorWaypoints(nodes, ex), t);
}

// Physical First-Person Player State (controlled by virtual joystick / WASD / free-look drag)
const fpState = reactive({
  x: 35,
  z: 16,
  y: floorElevation(1, 1.0),
  targetY: floorElevation(1, 1.0),
  floor: 1,
  yaw: -Math.PI * 0.65,
  pitch: -0.06
});

// Smooth Inertia Physics & Angular Damping State
let velX = 0;
let velZ = 0;
let targetYaw = fpState.yaw;
let targetPitch = fpState.pitch;

const ESC_FLOORS = [-1, 1, 2, 3, 4, 5, 6, 7, 8];
const EAST_ELEVATOR_FLOORS = [-1, 1, 2, 3, 4, 5, 6, 7, 8];
const WEST_ELEVATOR_FLOORS = [-1, 1, 2, 3, 4, 5];
const PLAYER_RADIUS = 0.46;

interface FloorBounds {
  minX: number;
  maxX: number;
  minZ: number;
  maxZ: number;
}

/**
 * Walkable footprint per floor: 6F–8F have no west surgical wing and B1/3F–8F
 * have no north emergency wing, so the first-person player must not wander
 * into empty air outside the actual building outline.
 */
function floorBounds(floor: number): FloorBounds {
  const def = FLOOR_DEFS.find((item) => item.floor === floor);
  const hasWestWing = Boolean(def?.wings.includes("SURGICAL_WEST"));
  const hasNorthWing = Boolean(def?.wings.includes("EMERGENCY_NORTH"));
  return {
    minX: hasWestWing ? -40 : -9.4,
    maxX: 41,
    minZ: hasNorthWing ? -28 : -22,
    maxZ: 24
  };
}

type ActiveEscalatorFlight = {
  fromFloor: number;
  toFloor: number;
  xFrom: number;
  xTo: number;
  yFrom: number;
  yTo: number;
};
let activeEscalator: ActiveEscalatorFlight | null = null;
const activeEscalatorLabel = ref("");
let escalatorCooldown = 0;

const isManualControl = ref(true);
const hasMovedOnce = ref(false);

// Virtual Joystick State
const joyActive = ref(false);
const joyKnobX = ref(0);
const joyKnobY = ref(0);
let joyVecX = 0; // -1..1 (right)
let joyVecY = 0; // -1..1 (down; negative = forward)
let joyPointerId: number | null = null;
const JOY_MAX_RADIUS = 28;

// Keyboard WASD / Arrow Keys State
const pressedKeys = new Set<string>();

// Canvas Free-Look Drag State
let lookDragging = false;
let lookPointerId: number | null = null;
let lastLookX = 0;
let lastLookY = 0;

function syncPlayerToRouteStart() {
  const start = sampleRouteAt(routeNodes.value, 0.02, 1.0);
  fpState.x = start.x;
  fpState.z = start.z;
  fpState.floor = start.floor;
  fpState.y = start.y;
  fpState.targetY = start.y;
  fpState.yaw = start.heading;
  fpState.pitch = -0.05;
  targetYaw = start.heading;
  targetPitch = -0.05;
  velX = 0;
  velZ = 0;
  activeEscalator = null;
  activeEscalatorLabel.value = "";
}

const corridorWaypoints = computed(() =>
  buildCorridorWaypoints(routeNodes.value, explodeMode.value ? 1.48 : 1.0)
);

// Reuses the memoized corridor waypoints (same explode factor) instead of
// rebuilding them for every auto-walk animation frame.
const routeSamplePos = computed(() =>
  sampleWaypointsAt(corridorWaypoints.value, props.simProgress)
);

const activePos = computed(() => {
  if (isManualControl.value) {
    return {
      x: fpState.x,
      z: fpState.z,
      y: fpState.y,
      floor: fpState.floor,
      heading: fpState.yaw
    };
  }
  return {
    x: routeSamplePos.value.x,
    z: routeSamplePos.value.z,
    y: routeSamplePos.value.y,
    floor: routeSamplePos.value.floor,
    heading: routeSamplePos.value.heading
  };
});

const nextTargetNode = computed<NavNode | null>(() => {
  if (props.activeNodeId) {
    const n = NAV_NODE_MAP[props.activeNodeId];
    if (n) return n;
  }
  const firstPending = props.scheduledTasks.find((t) => !t.checkedIn) || props.scheduledTasks[0];
  if (firstPending) {
    const resolvedId = firstPending.navTargetNodeId || firstPending.nodeId;
    return NAV_NODE_MAP[resolvedId] ?? NAV_NODE_MAP[firstPending.nodeId] ?? null;
  }
  const nodes = routeNodes.value;
  return nodes.length ? nodes[nodes.length - 1] : null;
});

/**
 * Finds the next unobstructed corridor waypoint ahead of the player on the current floor
 * so the AR arrow guides around corners and doorways rather than pointing through walls.
 */
const lookaheadWaypoint = computed(() => {
  const wps = corridorWaypoints.value;
  const px = activePos.value.x;
  const pz = activePos.value.z;
  const pFloor = activePos.value.floor;

  if (wps.length >= 2) {
    let bestIdx = 0;
    let bestDist = Infinity;
    for (let i = 0; i < wps.length; i++) {
      if (wps[i].floor !== pFloor) continue;
      const d = Math.hypot(wps[i].x - px, wps[i].z - pz);
      if (d < bestDist) {
        bestDist = d;
        bestIdx = i;
      }
    }
    if (bestDist < 12) {
      let acc = 0;
      for (let j = bestIdx; j < wps.length - 1; j++) {
        if (wps[j + 1].floor !== pFloor) {
          return { x: wps[j].x, z: wps[j].z, idx: j };
        }
        acc += Math.hypot(wps[j + 1].x - wps[j].x, wps[j + 1].z - wps[j].z);
        if (acc >= 3.0) {
          return { x: wps[j + 1].x, z: wps[j + 1].z, idx: j + 1 };
        }
      }
      const lastSame = wps[wps.length - 1];
      if (lastSame.floor === pFloor) {
        return { x: lastSame.x, z: lastSame.z, idx: wps.length - 1 };
      }
    }
  }
  const tn = nextTargetNode.value;
  return tn ? { x: tn.x, z: tn.z, idx: -1 } : null;
});

const distanceToNext = computed(() => {
  const tn = nextTargetNode.value;
  if (!tn) return 0;
  const wps = corridorWaypoints.value;
  const px = activePos.value.x;
  const pz = activePos.value.z;
  const pFloor = activePos.value.floor;

  if (wps.length >= 2) {
    // Compute remaining along-corridor walking distance when near the active route
    let bestIdx = -1;
    let bestDist = Infinity;
    for (let i = 0; i < wps.length; i++) {
      if (wps[i].floor !== pFloor) continue;
      const d = Math.hypot(wps[i].x - px, wps[i].z - pz);
      if (d < bestDist) {
        bestDist = d;
        bestIdx = i;
      }
    }
    if (bestIdx >= 0 && bestDist < 12) {
      let rem = bestDist;
      for (let i = bestIdx; i < wps.length - 1; i++) {
        rem += Math.hypot(
          wps[i + 1].x - wps[i].x,
          wps[i + 1].y - wps[i].y,
          wps[i + 1].z - wps[i].z
        );
      }
      return rem;
    }
  }
  const dx = tn.x - px;
  const dz = tn.z - pz;
  // B1 <-> 1F share a 0.5 floor ordinal step, so use the continuous elevation
  // helper instead of a naive integer floor delta.
  const df = Math.abs(floorElevation(tn.floor, 1) - floorElevation(pFloor, 1));
  return Math.hypot(dx, dz) + df;
});

const isVerticalStep = computed(() => {
  const tn = nextTargetNode.value;
  return Boolean(tn && tn.floor !== activePos.value.floor);
});

const nearElevatorLobby = computed(() => {
  const px = activePos.value.x;
  const pz = activePos.value.z;
  const nearEastElev = Math.hypot(px - 15, pz - 4) < 7.5;
  // The west surgical lift bank only serves B1–5F; 6F–8F have no west lobby.
  const nearWestElev = activePos.value.floor <= 5 && Math.hypot(px + 15, pz - 4) < 7.5;
  return nearEastElev || nearWestElev;
});

const availableElevatorFloors = computed(() => {
  const px = activePos.value.x;
  const pz = activePos.value.z;
  const nearWestElev =
    activePos.value.floor <= 5 && Math.hypot(px + 15, pz - 4) < 7.5;
  const nearEastElev = Math.hypot(px - 15, pz - 4) < 7.5;
  if (nearWestElev && !nearEastElev) return WEST_ELEVATOR_FLOORS;
  return EAST_ELEVATOR_FLOORS;
});

const canUseLift = computed(() => {
  const tn = nextTargetNode.value;
  if (!tn || tn.floor === activePos.value.floor) return false;
  const px = activePos.value.x;
  const pz = activePos.value.z;
  // Accessible mode forbids escalators, so proximity to the escalator ramp must
  // not offer a "take the lift" shortcut either.
  const nearEsc = !props.elderlyAccessible && Math.hypot(px, pz + 6) < 8.5;
  return nearElevatorLobby.value || nearEsc;
});

function rideToFloor(targetFloor: number) {
  if (targetFloor === fpState.floor) return;
  if (nearElevatorLobby.value && !availableElevatorFloors.value.includes(targetFloor)) return;
  isManualControl.value = true;
  hasMovedOnce.value = true;
  activeEscalator = null;
  activeEscalatorLabel.value = "";
  fpState.floor = targetFloor;
  fpState.targetY = floorElevation(targetFloor, 1.0);
  fpState.y = fpState.targetY;
  const tn = nextTargetNode.value;
  if (tn && tn.floor === targetFloor) {
    fpState.yaw = Math.atan2(tn.x - fpState.x, tn.z - fpState.z);
    targetYaw = fpState.yaw;
  }
  velX = 0;
  velZ = 0;
  applyBuildingView();
  // A manual lift ride hands control back to the player.
  emit("manual-walk");
}

const hudArrowDeg = computed(() => {
  const aim = lookaheadWaypoint.value;
  if (!aim) return 0;
  const dx = aim.x - activePos.value.x;
  const dz = aim.z - activePos.value.z;
  if (Math.hypot(dx, dz) < 0.4) return 0;
  const targetAngle = Math.atan2(dx, dz);
  // In Three.js right-handed space (+Y up, forward=(sin(yaw), cos(yaw))), decreasing yaw turns right.
  // So positive (heading - targetAngle) means target is to the viewer's RIGHT (clockwise SVG rotation).
  let rel = ((activePos.value.heading - targetAngle) * 180) / Math.PI;
  while (rel > 180) rel -= 360;
  while (rel < -180) rel += 360;
  return Math.max(-85, Math.min(85, Math.round(rel)));
});

const hudInstruction = computed(() => {
  const tn = nextTargetNode.value;
  if (!tn) return "规划路线中";
  const liftText = props.elderlyAccessible ? "无障碍直梯" : "电梯/扶梯";
  if (tn.floor > activePos.value.floor) {
    return canUseLift.value ? `请乘${liftText}上至 ${floorLabel(tn.floor)}` : `前往${liftText}上 ${floorLabel(tn.floor)}`;
  }
  if (tn.floor < activePos.value.floor) {
    return canUseLift.value ? `请乘${liftText}下至 ${floorLabel(tn.floor)}` : `前往${liftText}下 ${floorLabel(tn.floor)}`;
  }
  if (distanceToNext.value <= 5.5) return "已到达目标诊室门口";
  if (hudArrowDeg.value > 28) return "向右前方转弯";
  if (hudArrowDeg.value < -28) return "向左前方转弯";
  return "沿地面发光箭头直行";
});

// Joystick Handlers
function updateJoystickFromClient(clientX: number, clientY: number) {
  const base = joyBaseRef.value;
  if (!base) return;
  const rect = base.getBoundingClientRect();
  const cx = rect.left + rect.width / 2;
  const cy = rect.top + rect.height / 2;
  let dx = clientX - cx;
  let dy = clientY - cy;
  const dist = Math.hypot(dx, dy);
  if (dist > JOY_MAX_RADIUS) {
    dx = (dx / dist) * JOY_MAX_RADIUS;
    dy = (dy / dist) * JOY_MAX_RADIUS;
  }
  joyKnobX.value = dx;
  joyKnobY.value = dy;
  joyVecX = dx / JOY_MAX_RADIUS;
  joyVecY = dy / JOY_MAX_RADIUS;
}

function onJoyPointerDown(ev: PointerEvent) {
  joyActive.value = true;
  hasMovedOnce.value = true;
  joyPointerId = ev.pointerId;
  if (!isManualControl.value) {
    // Take over seamlessly from current auto-walk position
    fpState.x = routeSamplePos.value.x;
    fpState.z = routeSamplePos.value.z;
    fpState.y = routeSamplePos.value.y;
    fpState.targetY = routeSamplePos.value.y;
    fpState.floor = routeSamplePos.value.floor;
    fpState.yaw = routeSamplePos.value.heading;
    targetYaw = routeSamplePos.value.heading;
    targetPitch = fpState.pitch;
    velX = 0;
    velZ = 0;
    isManualControl.value = true;
  }
  emit("manual-walk");
  (ev.currentTarget as HTMLElement)?.setPointerCapture?.(ev.pointerId);
  updateJoystickFromClient(ev.clientX, ev.clientY);
}

function onJoyPointerMove(ev: PointerEvent) {
  if (!joyActive.value || ev.pointerId !== joyPointerId) return;
  updateJoystickFromClient(ev.clientX, ev.clientY);
}

function onJoyPointerUp(ev: PointerEvent) {
  if (ev.pointerId !== joyPointerId) return;
  joyActive.value = false;
  joyPointerId = null;
  joyKnobX.value = 0;
  joyKnobY.value = 0;
  joyVecX = 0;
  joyVecY = 0;
}

// Canvas Free-Look Handlers (First-Person)
function onCanvasPointerDown(ev: PointerEvent) {
  if (camPreset.value !== "FIRST_PERSON") return;
  lookDragging = true;
  lookPointerId = ev.pointerId;
  lastLookX = ev.clientX;
  lastLookY = ev.clientY;
  (ev.currentTarget as HTMLElement)?.setPointerCapture?.(ev.pointerId);
}

function onCanvasPointerMove(ev: PointerEvent) {
  if (!lookDragging || ev.pointerId !== lookPointerId || camPreset.value !== "FIRST_PERSON") return;
  const dx = ev.clientX - lastLookX;
  const dy = ev.clientY - lastLookY;
  lastLookX = ev.clientX;
  lastLookY = ev.clientY;
  // Dragging left turns view right (natural touchscreen pan with smooth damping)
  targetYaw -= dx * 0.0062;
  targetPitch = Math.max(-0.5, Math.min(0.45, targetPitch - dy * 0.0042));
  if (!isManualControl.value) {
    fpState.x = routeSamplePos.value.x;
    fpState.z = routeSamplePos.value.z;
    fpState.y = routeSamplePos.value.y;
    fpState.targetY = routeSamplePos.value.y;
    fpState.floor = routeSamplePos.value.floor;
    fpState.yaw = routeSamplePos.value.heading;
    targetYaw = fpState.yaw;
    velX = 0;
    velZ = 0;
    isManualControl.value = true;
    emit("manual-walk");
  }
}

function onCanvasPointerUp(ev: PointerEvent) {
  if (ev.pointerId !== lookPointerId) return;
  lookDragging = false;
  lookPointerId = null;
}

function onKeyDown(ev: KeyboardEvent) {
  if (camPreset.value !== "FIRST_PERSON") return;
  const tag = (ev.target as HTMLElement | null)?.tagName;
  if (tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT") return;
  const k = ev.key.toLowerCase();
  if (["w", "a", "s", "d", "arrowup", "arrowdown", "arrowleft", "arrowright"].includes(k)) {
    pressedKeys.add(k);
    hasMovedOnce.value = true;
    if (!isManualControl.value) {
      fpState.x = routeSamplePos.value.x;
      fpState.z = routeSamplePos.value.z;
      fpState.y = routeSamplePos.value.y;
      fpState.targetY = routeSamplePos.value.y;
      fpState.floor = routeSamplePos.value.floor;
      fpState.yaw = routeSamplePos.value.heading;
      targetYaw = routeSamplePos.value.heading;
      targetPitch = fpState.pitch;
      velX = 0;
      velZ = 0;
      isManualControl.value = true;
      emit("manual-walk");
    }
  }
}

function onKeyUp(ev: KeyboardEvent) {
  pressedKeys.delete(ev.key.toLowerCase());
}

function onWindowBlur() {
  // Never keep walking with a "stuck" key after the window loses focus.
  pressedKeys.clear();
  joyActive.value = false;
  joyVecX = 0;
  joyVecY = 0;
  joyKnobX.value = 0;
  joyKnobY.value = 0;
}

// Three.js Scene Handles
let renderer: THREE.WebGLRenderer | null = null;
let scene: THREE.Scene | null = null;
let camera: THREE.PerspectiveCamera | null = null;
let controls: OrbitControls | null = null;
let pmremEnv: THREE.WebGLRenderTarget | null = null;
let built: BuiltHospitalScene | null = null;
let animId = 0;
let resizeObs: ResizeObserver | null = null;
let resumeAnimation: (() => void) | null = null;
let canvasClickHandler: ((ev: MouseEvent) => void) | null = null;

let routeGroup: THREE.Group | null = null;
let chevronMeshes: Array<{ mesh: THREE.Mesh; start: THREE.Vector3; end: THREE.Vector3; phase: number; isVert: boolean }> = [];
let patientGroup: THREE.Group | null = null;
let patientRing: THREE.Mesh | null = null;
let targetBeaconGroup: THREE.Group | null = null;
let targetBeaconRing: THREE.Mesh | null = null;

function disposeObject3D(root: THREE.Object3D | null) {
  if (!root) return;
  root.traverse((obj) => {
    const mesh = obj as THREE.Mesh & { material?: THREE.Material | THREE.Material[] };
    mesh.geometry?.dispose();
    if (!mesh.material) return;
    const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
    for (const material of materials) {
      const map = (material as THREE.MeshStandardMaterial).map;
      map?.dispose();
      material.dispose();
    }
  });
  root.clear();
}

function onCanvasContextLost(ev: Event) {
  // Keeping the default behaviour would make the context impossible to restore.
  ev.preventDefault();
  cancelAnimationFrame(animId);
  animId = 0;
  webglError.value = "3D 渲染上下文暂时丢失，正在尝试自动恢复…";
}

function onCanvasContextRestored() {
  webglError.value = "";
  resumeAnimation?.();
}

const desiredCamPos = new THREE.Vector3(96, 46, 82);
const desiredTarget = new THREE.Vector3(6, 15, 2);
const smoothedAutoLook = new THREE.Vector3(6, 1.5, 2);
let autoLookInitialized = false;
let shouldLerpCamera = true;
let walkBobPhase = 0;
let lastNotifiedTargetId = "";

function currentExplode(): number {
  return explodeMode.value ? 1.48 : 1.0;
}

function createChevronGeometry(): THREE.ExtrudeGeometry {
  // Sleek, refined directional chevron arrow (0.56m wide x 0.46m long x 0.032m thin)
  const shape = new THREE.Shape();
  shape.moveTo(0, 0.28);
  shape.lineTo(0.28, -0.14);
  shape.lineTo(0.18, -0.22);
  shape.lineTo(0, 0.06);
  shape.lineTo(-0.18, -0.22);
  shape.lineTo(-0.28, -0.14);
  shape.closePath();
  const geo = new THREE.ExtrudeGeometry(shape, {
    depth: 0.028,
    bevelEnabled: true,
    bevelThickness: 0.008,
    bevelSize: 0.008,
    bevelSegments: 2
  });
  geo.center();
  geo.rotateX(Math.PI / 2);
  return geo;
}

function applyBuildingView() {
  if (!built) return;
  const ex = currentExplode();
  if (camPreset.value === "FIRST_PERSON") {
    built.updateExplode(1.0, activePos.value.floor, 0.78, true);
  } else if (camPreset.value === "EXTERIOR") {
    built.updateExplode(ex, null, explodeMode.value ? 0.12 : 0.92, false);
  } else {
    built.updateExplode(ex, activePos.value.floor, 0.0, false);
  }
}

function setCamPreset(preset: "FIRST_PERSON" | "EXTERIOR" | "FLOOR") {
  camPreset.value = preset;
  shouldLerpCamera = true;
  if (preset === "FIRST_PERSON") {
    explodeMode.value = false;
  }
  if (controls) {
    controls.enabled = preset !== "FIRST_PERSON";
  }
  const ex = currentExplode();
  if (camera) {
    const targetFov = preset === "FIRST_PERSON" ? 68 : 40;
    if (camera.fov !== targetFov) {
      camera.fov = targetFov;
      camera.near = preset === "FIRST_PERSON" ? 0.2 : 0.5;
      camera.updateProjectionMatrix();
    }
  }
  if (preset === "EXTERIOR") {
    desiredCamPos.set(96, 46, 82);
    desiredTarget.set(6, 15, 2);
  } else if (preset === "FLOOR") {
    const fy = floorElevation(activePos.value.floor, ex);
    desiredCamPos.set(activePos.value.x + 18, fy + 38, activePos.value.z + 36);
    desiredTarget.set(activePos.value.x * 0.4, fy + 0.8, activePos.value.z * 0.4);
  }
  applyBuildingView();
  rebuildRouteVisuals();
}

function toggleExplode() {
  explodeMode.value = !explodeMode.value;
  applyBuildingView();
  rebuildRouteVisuals();
}

function rebuildRouteVisuals() {
  if (!scene || !routeGroup) return;
  while (routeGroup.children.length > 0) {
    const child = routeGroup.children.pop()!;
    const m = child as THREE.Mesh;
    if (m.geometry) m.geometry.dispose();
    if (Array.isArray(m.material)) m.material.forEach((mm) => mm.dispose());
    else if (m.material) m.material.dispose();
  }
  chevronMeshes = [];

  const ex = currentExplode();
  const waypoints = buildCorridorWaypoints(routeNodes.value, ex);
  const pts = waypoints.map((wp) => new THREE.Vector3(wp.x, wp.y + 0.075, wp.z));
  if (pts.length < 2) return;

  const chevronGeo = createChevronGeometry();
  const jointGeo = new THREE.CylinderGeometry(0.15, 0.15, 0.022, 16);
  const jointMat = new THREE.MeshStandardMaterial({
    color: 0x1f7aa8,
    emissive: 0x0ea5e9,
    emissiveIntensity: 0.65,
    roughness: 0.2
  });

  for (let i = 0; i < pts.length - 1; i++) {
    const p1 = pts[i];
    const p2 = pts[i + 1];
    const dist = p1.distanceTo(p2);
    if (dist < 0.18) continue;

    const isVert = Math.abs(p1.y - p2.y) > 1.2;
    const dir = new THREE.Vector3().subVectors(p2, p1).normalize();

    if (isVert) {
      // Refined translucent vertical light shaft for elevator/escalator transitions
      const colGeo = new THREE.CylinderGeometry(0.15, 0.15, dist, 16);
      const colMat = new THREE.MeshStandardMaterial({
        color: 0x2f9b7c,
        emissive: 0x10b981,
        emissiveIntensity: 0.75,
        transparent: true,
        opacity: 0.78
      });
      const col = new THREE.Mesh(colGeo, colMat);
      col.position.lerpVectors(p1, p2, 0.5);
      col.quaternion.setFromUnitVectors(new THREE.Vector3(0, 1, 0), dir);
      routeGroup.add(col);
    } else {
      // Sleek, crisp floor wayfinding core strip (0.26m wide, flush to terrazzo floor)
      const ribbonGeo = new THREE.BoxGeometry(0.26, 0.022, dist);
      const ribbonMat = new THREE.MeshStandardMaterial({
        color: 0x1f7aa8,
        emissive: 0x0ea5e9,
        emissiveIntensity: 0.72,
        roughness: 0.18,
        transparent: true,
        opacity: 0.92
      });
      const ribbon = new THREE.Mesh(ribbonGeo, ribbonMat);
      ribbon.position.lerpVectors(p1, p2, 0.5);
      ribbon.quaternion.setFromUnitVectors(new THREE.Vector3(0, 0, 1), dir);
      routeGroup.add(ribbon);

      // Delicate luminous edge aura flanking the core strip
      const haloGeo = new THREE.PlaneGeometry(0.68, dist);
      // Bake the flat-on-floor orientation into the geometry, then aim its long
      // axis (local +Z) along the segment with a quaternion. Setting rotation
      // afterwards would compose on top and twist the ribbon off the floor.
      haloGeo.rotateX(-Math.PI / 2);
      const haloMat = new THREE.MeshBasicMaterial({
        color: 0x38bdf8,
        transparent: true,
        opacity: 0.2,
        side: THREE.DoubleSide,
        depthWrite: false
      });
      const halo = new THREE.Mesh(haloGeo, haloMat);
      halo.position.lerpVectors(p1, p2, 0.5);
      halo.position.y -= 0.012;
      halo.quaternion.setFromUnitVectors(new THREE.Vector3(0, 0, 1), dir);
      routeGroup.add(halo);

      // Smooth rounded cap at joints (cloned geometry/material so disposal at end of loop never corrupts scene meshes)
      const joint = new THREE.Mesh(jointGeo.clone(), jointMat.clone());
      joint.position.copy(p2);
      routeGroup.add(joint);
    }

    const arrowCount = isVert
      ? Math.max(1, Math.min(5, Math.floor(dist / 2.6)))
      : Math.max(1, Math.min(10, Math.floor(dist / 2.8)));
    for (let k = 0; k < arrowCount; k++) {
      const chev = new THREE.Mesh(
        chevronGeo.clone(),
        new THREE.MeshStandardMaterial({
          color: isVert ? 0xecfdf5 : 0xffffff,
          emissive: isVert ? 0x10b981 : 0x0ea5e9,
          emissiveIntensity: 1.15,
          roughness: 0.15,
          transparent: true,
          opacity: 0.95
        })
      );
      chev.quaternion.setFromUnitVectors(new THREE.Vector3(0, 0, 1), dir);
      routeGroup.add(chev);
      chevronMeshes.push({
        mesh: chev,
        start: p1.clone(),
        end: p2.clone(),
        phase: k / arrowCount,
        isVert
      });
    }
  }
  chevronGeo.dispose();
  jointGeo.dispose();
  jointMat.dispose();
}

function updateRoomHighlights() {
  if (!built) return;
  const targetId = nextTargetNode.value?.id;
  for (const [id, mesh] of built.roomMeshes.entries()) {
    const mat = mesh.material as THREE.MeshPhysicalMaterial;
    if (id === targetId) {
      mat.emissive.setHex(0x10b981);
      mat.emissiveIntensity = 0.85;
      mat.opacity = 0.45;
    } else {
      mat.emissive.copy(mat.color);
      mat.emissiveIntensity = 0.08;
      mat.opacity = 0.24;
    }
  }
}

/**
 * Tints the managed lift shaft (east / west) so the congested shaft responsible
 * for the current detour is visible directly on the 3D building.
 */
function applyShaftHighlight() {
  if (!built) return;
  const apply = (mesh: THREE.Mesh, active: boolean, colorHex: number) => {
    const material = mesh.material as THREE.MeshPhysicalMaterial | undefined;
    if (!material) return;
    material.color.setHex(active ? colorHex : 0xdbeafe);
    material.emissive?.setHex(active ? colorHex : 0x000000);
    material.emissiveIntensity = active ? 0.55 : 0;
    material.opacity = active ? 0.42 : 0.16;
  };
  apply(built.shaftMeshes.east, props.congestedShaft === "EAST", 0xef4444);
  apply(built.shaftMeshes.west, props.congestedShaft === "WEST", 0xf59e0b);
}

watch(
  () => props.autoWalk,
  (val) => {
    if (val) {
      autoLookInitialized = false;
      isManualControl.value = false;
    } else if (!isManualControl.value) {
      // Seamlessly hand off position & orientation back to manual joystick/WASD mode
      const cur = routeSamplePos.value;
      fpState.x = cur.x;
      fpState.z = cur.z;
      fpState.y = cur.y;
      fpState.targetY = cur.y;
      fpState.floor = cur.floor;
      fpState.yaw = cur.heading;
      targetYaw = cur.heading;
      targetPitch = -0.05;
      velX = 0;
      velZ = 0;
      isManualControl.value = true;
    }
  }
);

watch(
  () => props.routeNodeIds,
  () => {
    rebuildRouteVisuals();
    if (isManualControl.value && routeNodes.value.length > 0 && !hasMovedOnce.value) {
      syncPlayerToRouteStart();
    }
  },
  { deep: true }
);

watch(
  () => [props.activeNodeId, props.scheduledTasks],
  () => {
    lastNotifiedTargetId = "";
    updateRoomHighlights();
  },
  { deep: true }
);

watch(
  () => props.congestedShaft,
  () => applyShaftHighlight()
);

watch(
  () => activePos.value.floor,
  () => {
    if (camPreset.value !== "EXTERIOR") applyBuildingView();
  }
);

// Zero-error QR Check-in Positioning Anchor Snap (resets PDR drift to 0.0m & aligns camera toward next doorway/route)
watch(
  () => props.anchorSnapSeq,
  (seq) => {
    if (!seq) return;
    lastNotifiedTargetId = "";
    autoLookInitialized = false;
    isManualControl.value = true;
    activeEscalator = null;
    activeEscalatorLabel.value = "";
    velX = 0;
    velZ = 0;
    if (routeNodes.value.length >= 2) {
      const start = sampleRouteAt(routeNodes.value, 0.02, 1.0);
      fpState.x = start.x;
      fpState.z = start.z;
      fpState.floor = start.floor;
      fpState.y = start.y;
      fpState.targetY = start.y;
      fpState.yaw = start.heading;
      fpState.pitch = -0.05;
      targetYaw = start.heading;
      targetPitch = -0.05;
    } else {
      const node = props.anchorNodeId ? NAV_NODE_MAP[props.anchorNodeId] : nextTargetNode.value;
      if (!node) return;
      fpState.x = node.x;
      fpState.z = node.z;
      fpState.floor = node.floor;
      fpState.y = floorElevation(node.floor, 1.0);
      fpState.targetY = fpState.y;
    }
    applyBuildingView();
  }
);

// Accessible Voice Guidance (Web Speech API) when elderlyAccessible mode is ON
let lastSpokenAt = 0;
let lastSpokenKey = "";
watch(
  () => [props.elderlyAccessible, hudInstruction.value, nextTargetNode.value?.id] as const,
  ([enabled, instr, targetId]) => {
    if (!enabled || camPreset.value !== "FIRST_PERSON" || !targetId) return;
    const key = `${targetId}:${instr}`;
    const now = Date.now();
    if (key === lastSpokenKey || now - lastSpokenAt < 3800) return;
    lastSpokenKey = key;
    lastSpokenAt = now;
    if (typeof window !== "undefined" && "speechSynthesis" in window) {
      try {
        window.speechSynthesis.cancel();
        const tn = nextTargetNode.value;
        const utter = new SpeechSynthesisUtterance(
          `${instr}${tn ? `，前往${floorLabel(tn.floor)}${tn.shortName}` : ""}`
        );
        utter.lang = "zh-CN";
        utter.rate = 0.96;
        window.speechSynthesis.speak(utter);
      } catch {
        // ignore speech synthesis restrictions
      }
    }
  }
);

onMounted(() => {
  const canvas = canvasRef.value;
  const container = containerRef.value;
  if (!canvas || !container) return;

  window.addEventListener("keydown", onKeyDown);
  window.addEventListener("keyup", onKeyUp);
  window.addEventListener("blur", onWindowBlur);
  canvas.addEventListener("webglcontextlost", onCanvasContextLost);
  canvas.addEventListener("webglcontextrestored", onCanvasContextRestored);

  syncPlayerToRouteStart();

  scene = new THREE.Scene();
  scene.background = new THREE.Color(0xdceaf7);
  scene.fog = new THREE.FogExp2(0xe4effa, 0.0022);

  const w = Math.max(280, container.clientWidth);
  const h = Math.max(280, container.clientHeight);
  camera = new THREE.PerspectiveCamera(props.compact ? 68 : 40, w / h, 0.2, 560);
  camera.position.copy(desiredCamPos);

  let pmrem: THREE.PMREMGenerator | null = null;
  let env: RoomEnvironment | null = null;
  try {
    renderer = new THREE.WebGLRenderer({ canvas, antialias: true, powerPreference: "high-performance" });
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    renderer.setSize(w, h, false);
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 0.98;
    renderer.shadowMap.enabled = true;
    renderer.shadowMap.type = THREE.PCFShadowMap;

    pmrem = new THREE.PMREMGenerator(renderer);
    env = new RoomEnvironment();
    pmremEnv = pmrem.fromScene(env, 0.04);
    // The room environment geometry/material is only needed for the bake.
    env.dispose();
    env = null;
    scene.environment = pmremEnv.texture;
    scene.environmentIntensity = 0.58;
    pmrem.dispose();
    pmrem = null;
  } catch (error) {
    try { env?.dispose(); } catch { /* ignore */ }
    try { pmrem?.dispose(); } catch { /* ignore */ }
    try { pmremEnv?.dispose(); } catch { /* ignore */ }
    pmremEnv = null;
    try { renderer?.forceContextLoss(); } catch { /* ignore */ }
    try { renderer?.dispose(); } catch { /* ignore */ }
    renderer = null;
    webglError.value =
      error instanceof Error && error.message
        ? `3D 渲染初始化失败：${error.message}`
        : "3D 渲染初始化失败：浏览器未能创建 WebGL 上下文。";
    return;
  }
  if (!renderer) return;

  scene.add(new THREE.HemisphereLight(0xf0f7ff, 0x7c8ea3, 0.8));

  const sun = new THREE.DirectionalLight(0xfff7ea, 1.2);
  sun.position.set(88, 125, 70);
  sun.castShadow = true;
  sun.shadow.mapSize.set(2048, 2048);
  sun.shadow.bias = -0.0004;
  sun.shadow.camera.near = 20;
  sun.shadow.camera.far = 280;
  sun.shadow.camera.left = -95;
  sun.shadow.camera.right = 95;
  sun.shadow.camera.top = 95;
  sun.shadow.camera.bottom = -95;
  scene.add(sun);

  const fill = new THREE.DirectionalLight(0xbae6fd, 0.4);
  fill.position.set(-70, 52, -65);
  scene.add(fill);

  controls = new OrbitControls(camera, renderer.domElement);
  controls.enableDamping = true;
  controls.dampingFactor = 0.07;
  controls.maxPolarAngle = Math.PI / 2.04;
  controls.minDistance = 12;
  controls.maxDistance = 210;
  controls.target.copy(desiredTarget);
  controls.addEventListener("start", () => {
    shouldLerpCamera = false;
  });

  built = buildHospital3DModel("PATIENT");
  scene.add(built.root);
  applyShaftHighlight();

  routeGroup = new THREE.Group();
  scene.add(routeGroup);

  // Patient 3D Blue Marker (visible in FLOOR / EXTERIOR views)
  patientGroup = new THREE.Group();
  const pDot = new THREE.Mesh(
    new THREE.SphereGeometry(1.15, 24, 24),
    new THREE.MeshStandardMaterial({ color: 0x0284c7, emissive: 0x0ea5e9, emissiveIntensity: 0.9 })
  );
  pDot.position.y = 1.15;
  patientGroup.add(pDot);

  const coneGeo = new THREE.ConeGeometry(2.6, 5.2, 24, 1, true);
  coneGeo.rotateX(Math.PI / 2);
  coneGeo.translate(0, 0, 2.6);
  const fovCone = new THREE.Mesh(
    coneGeo,
    new THREE.MeshBasicMaterial({
      color: 0x38bdf8,
      transparent: true,
      opacity: 0.24,
      side: THREE.DoubleSide,
      depthWrite: false
    })
  );
  fovCone.position.y = 0.24;
  patientGroup.add(fovCone);

  patientRing = new THREE.Mesh(
    new THREE.RingGeometry(1.75, 2.45, 32),
    new THREE.MeshBasicMaterial({ color: 0x0284c7, side: THREE.DoubleSide, transparent: true, opacity: 0.8 })
  );
  patientRing.rotation.x = -Math.PI / 2;
  patientRing.position.y = 0.22;
  patientGroup.add(patientRing);
  scene.add(patientGroup);

  // Destination Floating Vertical Light Beam + Bobbing Pin Marker
  targetBeaconGroup = new THREE.Group();
  const beam = new THREE.Mesh(
    new THREE.CylinderGeometry(0.55, 1.65, 3.8, 20, 1, true),
    new THREE.MeshBasicMaterial({
      color: 0x10b981,
      transparent: true,
      opacity: 0.28,
      side: THREE.DoubleSide,
      depthWrite: false
    })
  );
  beam.position.y = 1.9;
  targetBeaconGroup.add(beam);

  const pinMarker = new THREE.Mesh(
    new THREE.OctahedronGeometry(0.75, 0),
    new THREE.MeshStandardMaterial({ color: 0x10b981, emissive: 0x059669, emissiveIntensity: 1.2 })
  );
  pinMarker.position.y = 2.6;
  targetBeaconGroup.add(pinMarker);

  targetBeaconRing = new THREE.Mesh(
    new THREE.RingGeometry(1.5, 2.1, 32),
    new THREE.MeshBasicMaterial({ color: 0x10b981, side: THREE.DoubleSide, transparent: true, opacity: 0.88 })
  );
  targetBeaconRing.rotation.x = -Math.PI / 2;
  targetBeaconRing.position.y = 0.22;
  targetBeaconGroup.add(targetBeaconRing);
  scene.add(targetBeaconGroup);

  const raycaster = new THREE.Raycaster();
  const pointer = new THREE.Vector2();
  canvasClickHandler = (ev: MouseEvent) => {
    if (camPreset.value === "FIRST_PERSON" || !camera || !built || !renderer) return;
    const rect = renderer.domElement.getBoundingClientRect();
    // A zero-sized canvas (hidden tab / not laid out yet) would divide by zero.
    if (rect.width <= 0 || rect.height <= 0) return;
    pointer.x = ((ev.clientX - rect.left) / rect.width) * 2 - 1;
    pointer.y = -((ev.clientY - rect.top) / rect.height) * 2 + 1;
    raycaster.setFromCamera(pointer, camera);
    const hits = raycaster.intersectObjects(Array.from(built.roomMeshes.values()), false);
    if (hits.length > 0) {
      // In the FLOOR view hidden upper storeys still sit in the scene graph, so
      // walk the parent chain and reject any hit whose ancestors are invisible.
      let target: THREE.Object3D | null = hits[0].object;
      while (target) {
        if (!target.visible) return;
        target = target.parent;
      }
      const node = hits[0].object.userData?.node as NavNode | undefined;
      if (node) emit("select-node", node);
    }
  };
  renderer.domElement.addEventListener("click", canvasClickHandler);

  rebuildRouteVisuals();
  updateRoomHighlights();
  if (props.compact) {
    setCamPreset("FIRST_PERSON");
  }

  resizeObs = new ResizeObserver(() => {
    if (!container || !renderer || !camera) return;
    const nw = Math.max(260, container.clientWidth);
    const nh = Math.max(260, container.clientHeight);
    camera.aspect = nw / nh;
    camera.updateProjectionMatrix();
    renderer.setSize(nw, nh, false);
  });
  resizeObs.observe(container);

  let prevTime = performance.now();
  const startTimeMs = prevTime;

  const animate = () => {
    animId = requestAnimationFrame(animate);
    const now = performance.now();
    const dt = Math.min(0.05, (now - prevTime) / 1000);
    prevTime = now;
    const t = (now - startTimeMs) / 1000;
    const ex = currentExplode();

    // 1. Smooth Physical First-Person Movement (Inertia + Wall-Sliding + Walkable Escalators)
    if (camPreset.value === "FIRST_PERSON" && isManualControl.value) {
      // Smooth angular damping for head rotation
      const rotBlend = 1 - Math.exp(-18 * dt);
      fpState.yaw += (targetYaw - fpState.yaw) * rotBlend;
      fpState.pitch += (targetPitch - fpState.pitch) * rotBlend;

      let fwd = -joyVecY;
      let right = joyVecX;
      if (pressedKeys.has("w") || pressedKeys.has("arrowup")) fwd += 1;
      if (pressedKeys.has("s") || pressedKeys.has("arrowdown")) fwd -= 1;
      if (pressedKeys.has("d") || pressedKeys.has("arrowright")) right += 1;
      if (pressedKeys.has("a") || pressedKeys.has("arrowleft")) right -= 1;

      const mag = Math.hypot(fwd, right);
      let desiredVx = 0;
      let desiredVz = 0;
      if (mag > 0.05) {
        const clampedMag = Math.min(1, mag);
        const nf = fwd / mag;
        const nr = right / mag;
        const maxSpeed = activeEscalator ? 4.8 : 6.4;
        const sinY = Math.sin(fpState.yaw);
        const cosY = Math.cos(fpState.yaw);
        desiredVx = (sinY * nf - cosY * nr) * maxSpeed * clampedMag;
        desiredVz = (cosY * nf + sinY * nr) * maxSpeed * clampedMag;
      }

      // Exponential acceleration & friction damping for buttery-smooth walking feel
      const accelRate = mag > 0.05 ? 11.5 : 13.5;
      const velBlend = 1 - Math.exp(-accelRate * dt);
      velX += (desiredVx - velX) * velBlend;
      velZ += (desiredVz - velZ) * velBlend;

      const bounds = floorBounds(fpState.floor);
      let nextX = Math.max(bounds.minX, Math.min(bounds.maxX, fpState.x + velX * dt));
      let nextZ = Math.max(bounds.minZ, Math.min(bounds.maxZ, fpState.z + velZ * dt));

      // Wall-sliding AABB collision on current floor (bypassed while on escalator incline)
      if (built && !activeEscalator) {
        for (const col of built.colliders) {
          if (col.floor !== fpState.floor) continue;
          const closestX = Math.max(col.minX, Math.min(nextX, col.maxX));
          const closestZ = Math.max(col.minZ, Math.min(nextZ, col.maxZ));
          const dx = nextX - closestX;
          const dz = nextZ - closestZ;
          const distSq = dx * dx + dz * dz;
          if (distSq < PLAYER_RADIUS * PLAYER_RADIUS) {
            if (distSq > 0.00001) {
              const dist = Math.sqrt(distSq);
              const push = PLAYER_RADIUS - dist;
              nextX += (dx / dist) * push;
              nextZ += (dz / dist) * push;
            } else {
              const penLeft = Math.abs(nextX - col.minX);
              const penRight = Math.abs(col.maxX - nextX);
              const penTop = Math.abs(nextZ - col.minZ);
              const penBot = Math.abs(col.maxZ - nextZ);
              const minPen = Math.min(penLeft, penRight, penTop, penBot);
              if (minPen === penLeft) nextX = col.minX - PLAYER_RADIUS;
              else if (minPen === penRight) nextX = col.maxX + PLAYER_RADIUS;
              else if (minPen === penTop) nextZ = col.minZ - PLAYER_RADIUS;
              else nextZ = col.maxZ + PLAYER_RADIUS;
            }
          }
        }
      }

      fpState.x = nextX;
      fpState.z = nextZ;

      const curSpeed = Math.hypot(velX, velZ);
      if (curSpeed > 0.15) {
        walkBobPhase += dt * (4.2 + curSpeed * 1.15);
      }

      if (escalatorCooldown > 0) {
        escalatorCooldown = Math.max(0, escalatorCooldown - dt);
      }

      // Real Walkable Central Atrium Escalator / Stair Ramp Physics (z ∈ [-7.4, -4.6], x ∈ [-4.4, 4.4])
      if (activeEscalator) {
        // Keep player safely inside escalator glass balustrades while ascending/descending
        fpState.z = Math.max(-6.9, Math.min(-5.1, fpState.z));
        const span = activeEscalator.xTo - activeEscalator.xFrom;
        const progress = (fpState.x - activeEscalator.xFrom) / span;
        const clampedP = Math.max(0, Math.min(1, progress));
        fpState.y = activeEscalator.yFrom + (activeEscalator.yTo - activeEscalator.yFrom) * clampedP;
        fpState.targetY = fpState.y;

        if (progress >= 0.98) {
          const arrivedFloor = activeEscalator.toFloor;
          fpState.floor = arrivedFloor;
          fpState.y = activeEscalator.yTo;
          fpState.targetY = activeEscalator.yTo;
          fpState.x = activeEscalator.xTo + Math.sign(span) * 0.55;
          activeEscalator = null;
          activeEscalatorLabel.value = "";
          escalatorCooldown = 0.7;
          applyBuildingView();
        } else if (progress <= -0.04) {
          fpState.y = activeEscalator.yFrom;
          fpState.targetY = activeEscalator.yFrom;
          activeEscalator = null;
          activeEscalatorLabel.value = "";
          escalatorCooldown = 0.5;
        }
      } else if (
        !props.elderlyAccessible &&
        escalatorCooldown <= 0 &&
        fpState.z >= -7.35 &&
        fpState.z <= -4.65 &&
        fpState.x >= -4.35 &&
        fpState.x <= 4.35
      ) {
        const idx = ESC_FLOORS.indexOf(fpState.floor);
        if (idx !== -1) {
          const canUp = idx < ESC_FLOORS.length - 1;
          const canDown = idx > 0;
          const tn = nextTargetNode.value;
          // Choose up vs down seamlessly based on destination floor (or north/south lane if same floor)
          let goUp = false;
          if (canUp && !canDown) goUp = true;
          else if (!canUp && canDown) goUp = false;
          else if (tn && tn.floor > fpState.floor) goUp = true;
          else if (tn && tn.floor < fpState.floor) goUp = false;
          else goUp = fpState.z <= -6.0;

          const flightIdx = goUp ? idx : idx - 1;
          const rawStart = flightIdx % 2 === 0 ? -4.2 : 4.2;
          const rawEnd = -rawStart;
          const xFrom = goUp ? rawStart : rawEnd;
          const xTo = goUp ? rawEnd : rawStart;
          const toFloor = goUp ? ESC_FLOORS[idx + 1] : ESC_FLOORS[idx - 1];

          // Engage ramp when stepping in from the entry side of that flight
          if (Math.abs(fpState.x - xFrom) < 2.2) {
            activeEscalator = {
              fromFloor: fpState.floor,
              toFloor,
              xFrom,
              xTo,
              yFrom: floorElevation(fpState.floor, 1.0),
              yTo: floorElevation(toFloor, 1.0)
            };
            activeEscalatorLabel.value = `${goUp ? "正在上行扶梯" : "正在下行扶梯"}：${floorLabel(fpState.floor)} → ${floorLabel(toFloor)}`;
          }
        }
      } else {
        // Smooth vertical glide when riding elevator
        fpState.y += (fpState.targetY - fpState.y) * Math.min(1, dt * 6.0);
      }

      // Emit arrival hint once when player walks right up to target doorway
      const tn = nextTargetNode.value;
      if (tn && tn.floor === fpState.floor && distanceToNext.value <= 5.5 && lastNotifiedTargetId !== tn.id) {
        lastNotifiedTargetId = tn.id;
        emit("near-target", tn.id);
      }
    }

    if (built) {
      for (const car of built.elevatorCars) {
        const ratio = (Math.sin(t * car.speed + car.phase) + 1) / 2;
        car.mesh.position.set(car.x, car.minY + (car.maxY - car.minY) * ratio, car.z);
      }
    }

    for (const c of chevronMeshes) {
      const frac = (c.phase + t * 0.36) % 1;
      c.mesh.position.lerpVectors(c.start, c.end, frac);
      c.mesh.position.y += c.isVert ? 0 : 0.045;
      // Smooth fade-in/fade-out at segment ends so arrows never pop abruptly
      const edgeFade = Math.min(1, frac * 6, (1 - frac) * 6);
      const pulse = 0.94 + 0.08 * Math.sin(t * 4.5 + c.phase * 10);
      c.mesh.scale.setScalar(pulse);
      const mat = c.mesh.material as THREE.MeshStandardMaterial;
      if (mat) mat.opacity = 0.95 * edgeFade;
    }

    const p = activePos.value;
    if (patientGroup) {
      patientGroup.visible = camPreset.value !== "FIRST_PERSON";
      patientGroup.position.set(p.x, p.y, p.z);
      patientGroup.rotation.y = p.heading;
      if (patientRing) {
        const frac = (t * 1.05) % 1;
        patientRing.scale.set(1 + 0.45 * frac, 1 + 0.45 * frac, 1);
        (patientRing.material as THREE.MeshBasicMaterial).opacity = 0.85 * (1 - frac);
      }
    }

    if (targetBeaconGroup) {
      const tn = nextTargetNode.value;
      targetBeaconGroup.visible = Boolean(tn);
      if (tn) {
        const ty = floorElevation(tn.floor, ex);
        targetBeaconGroup.position.set(tn.x, ty, tn.z);
        targetBeaconGroup.children[1].position.y = 2.4 + Math.sin(t * 3.6) * 0.35;
        targetBeaconGroup.children[1].rotation.y = t * 1.8;
        if (targetBeaconRing) {
          const frac = (t * 0.85) % 1;
          targetBeaconRing.scale.set(1 + 0.45 * frac, 1 + 0.45 * frac, 1);
          (targetBeaconRing.material as THREE.MeshBasicMaterial).opacity = 0.85 * (1 - frac);
        }
      }
    }

    // 2. Camera Update
    if (camera) {
      if (camPreset.value === "FIRST_PERSON") {
        if (isManualControl.value) {
          const speedFactor = Math.min(1, Math.hypot(velX, velZ) / 6.0);
          const bob = Math.sin(walkBobPhase) * 0.042 * speedFactor;
          const eyeY = fpState.y + 1.78 + bob;
          camera.position.set(fpState.x, eyeY, fpState.z);
          const lookDist = 12;
          const lx = fpState.x + Math.sin(fpState.yaw) * Math.cos(fpState.pitch) * lookDist;
          const ly = eyeY + Math.sin(fpState.pitch) * lookDist;
          const lz = fpState.z + Math.cos(fpState.yaw) * Math.cos(fpState.pitch) * lookDist;
          camera.lookAt(lx, ly, lz);
        } else {
          // Auto-walk cinematic first-person follow (smooth human stroll pace & gentle turn damping)
          const bob = Math.sin(t * 3.6) * 0.026;
          const lookStep = Math.min(0.055, 0.025 + 0.03 / Math.max(1, routeNodes.value.length * 0.25));
          const ahead = sampleWaypointsAt(
            corridorWaypoints.value,
            Math.min(1, props.simProgress + lookStep)
          );
          const dirX = ahead.x - p.x;
          const dirZ = ahead.z - p.z;
          const dirLen = Math.hypot(dirX, dirZ);
          const fx = dirLen > 0.35 ? dirX / dirLen : Math.sin(p.heading);
          const fz = dirLen > 0.35 ? dirZ / dirLen : Math.cos(p.heading);
          desiredCamPos.set(p.x - fx * 0.65, p.y + 1.76 + bob, p.z - fz * 0.65);
          desiredTarget.set(p.x + fx * 10, p.y + 1.58 + (ahead.y - p.y) * 0.35, p.z + fz * 10);
          const posAlpha = 1 - Math.exp(-5.5 * dt);
          const lookAlpha = 1 - Math.exp(-4.2 * dt);
          camera.position.lerp(desiredCamPos, posAlpha);
          if (!autoLookInitialized) {
            smoothedAutoLook.copy(desiredTarget);
            autoLookInitialized = true;
          } else {
            smoothedAutoLook.lerp(desiredTarget, lookAlpha);
          }
          camera.lookAt(smoothedAutoLook);
        }
      } else if (controls) {
        if (shouldLerpCamera) {
          camera.position.lerp(desiredCamPos, 0.07);
          controls.target.lerp(desiredTarget, 0.09);
          if (camera.position.distanceTo(desiredCamPos) < 0.45) {
            shouldLerpCamera = false;
          }
        }
        controls.update();
      }
    }

    if (renderer && scene && camera) {
      renderer.render(scene, camera);
    }
  };
  animate();
  resumeAnimation = () => {
    if (animId) return;
    animate();
  };
});

onBeforeUnmount(() => {
  window.removeEventListener("keydown", onKeyDown);
  window.removeEventListener("keyup", onKeyUp);
  window.removeEventListener("blur", onWindowBlur);
  const canvas = canvasRef.value;
  if (canvas) {
    canvas.removeEventListener("webglcontextlost", onCanvasContextLost);
    canvas.removeEventListener("webglcontextrestored", onCanvasContextRestored);
  }
  if (canvasClickHandler && renderer) {
    renderer.domElement.removeEventListener("click", canvasClickHandler);
  }
  canvasClickHandler = null;
  resumeAnimation = null;
  cancelAnimationFrame(animId);
  animId = 0;
  resizeObs?.disconnect();
  controls?.dispose();
  disposeObject3D(routeGroup);
  disposeObject3D(patientGroup);
  disposeObject3D(targetBeaconGroup);
  routeGroup = null;
  patientGroup = null;
  targetBeaconGroup = null;
  patientRing = null;
  targetBeaconRing = null;
  chevronMeshes = [];
  built?.dispose();
  built = null;
  scene?.clear();
  pmremEnv?.dispose();
  pmremEnv = null;
  try {
    window.speechSynthesis?.cancel();
  } catch {
    // ignore speech synthesis availability errors
  }
  renderer?.forceContextLoss();
  renderer?.dispose();
  renderer = null;
  scene = null;
  camera = null;
});
</script>

<style scoped>
.viewer-shell {
  position: relative;
  width: 100%;
  height: 560px;
  border-radius: 18px;
  overflow: hidden;
  background: linear-gradient(180deg, #cde3f7 0%, #e7f0f9 100%);
  border: 1px solid #cbd5e1;
  box-shadow: 0 12px 32px rgba(15, 23, 42, 0.09);
  user-select: none;
  touch-action: none;
}

.viewer-shell.compact {
  height: 100%;
  min-height: 360px;
  border-radius: 0;
  border: none;
  box-shadow: none;
}

.webgl-canvas {
  display: block;
  width: 100%;
  height: 100%;
  cursor: grab;
}

.webgl-canvas:active {
  cursor: grabbing;
}

.webgl-error-card {
  position: absolute;
  top: 16px;
  left: 16px;
  right: 16px;
  z-index: 45;
  padding: 14px 16px;
  border-radius: 14px;
  background: rgba(255, 251, 235, 0.97);
  border: 1px solid #f3d28e;
  box-shadow: 0 12px 28px rgba(120, 80, 10, 0.16);
  color: #7c4a03;
}

.webgl-error-card strong {
  display: block;
  font-size: 13.5px;
  color: #92400e;
  margin-bottom: 4px;
}

.webgl-error-card p {
  margin: 0 0 4px;
  font-size: 12px;
  line-height: 1.5;
}

.webgl-error-hint {
  color: #8a6414;
}

.ar-hud {
  position: absolute;
  top: 14px;
  left: 14px;
  max-width: 390px;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 15px;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(14px);
  border: 1px solid rgba(14, 165, 233, 0.32);
  box-shadow: 0 10px 26px rgba(15, 23, 42, 0.14);
  color: #0f172a;
  pointer-events: none;
}

.ar-hud.compact {
  top: 56px;
  left: 12px;
  right: 12px;
  max-width: none;
  padding: 9px 12px;
  border-radius: 14px;
}

.ar-arrow-box {
  width: 40px;
  height: 40px;
  border-radius: 11px;
  background: linear-gradient(135deg, #1f7aa8, #0e4f6d);
  display: flex;
  align-items: center;
  justify-content: center;
  color: #ffffff;
  flex-shrink: 0;
  box-shadow: 0 4px 12px rgba(31, 122, 168, 0.35);
}

.ar-arrow-box.vertical {
  background: linear-gradient(135deg, #d97706, #f59e0b);
}

.ar-svg {
  width: 22px;
  height: 22px;
  transition: transform 0.16s ease;
}

.ar-info {
  min-width: 0;
}

.ar-primary {
  display: flex;
  align-items: baseline;
  gap: 8px;
  font-size: 14px;
  font-weight: 700;
  color: #0f172a;
}

.ar-dist {
  color: #1f7aa8;
  font-variant-numeric: tabular-nums;
}

.ar-sub {
  margin-top: 2px;
  font-size: 11.5px;
  color: #475569;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ar-sub strong {
  color: #0f172a;
}

.ar-sub .dot {
  margin: 0 4px;
  opacity: 0.45;
}

.view-controls {
  position: absolute;
  bottom: 14px;
  right: 14px;
  display: flex;
  gap: 4px;
  padding: 5px;
  border-radius: 13px;
  background: rgba(255, 255, 255, 0.9);
  backdrop-filter: blur(12px);
  border: 1px solid rgba(148, 163, 184, 0.35);
  box-shadow: 0 6px 18px rgba(15, 23, 42, 0.1);
}

.view-controls.compact {
  top: 126px;
  bottom: auto;
  right: 12px;
  flex-direction: column;
  padding: 4px;
  border-radius: 12px;
}

.ctrl-pill {
  border: none;
  background: transparent;
  color: #334155;
  font-size: 12px;
  font-weight: 600;
  padding: 6px 10px;
  border-radius: 9px;
  cursor: pointer;
  transition: all 0.18s ease;
}

.view-controls.compact .ctrl-pill {
  padding: 5px 8px;
  font-size: 11px;
}

.ctrl-pill.active {
  color: #ffffff;
  background: linear-gradient(135deg, #1f7aa8, #0e4f6d);
  box-shadow: 0 2px 8px rgba(31, 122, 168, 0.32);
}

.telemetry-chip {
  position: absolute;
  bottom: 14px;
  left: 14px;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 5px 11px;
  border-radius: 11px;
  background: rgba(255, 255, 255, 0.9);
  backdrop-filter: blur(10px);
  border: 1px solid rgba(148, 163, 184, 0.35);
  color: #1e293b;
  font-size: 11.5px;
  font-weight: 600;
}

.telemetry-chip.compact {
  top: 126px;
  bottom: auto;
  left: 12px;
  padding: 5px 9px;
  font-size: 11px;
}

.pulse-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #2f9b7c;
  box-shadow: 0 0 0 3px rgba(47, 155, 124, 0.24);
}

/* Elevator Quick Action Pill & Floor Picker */
.lift-action-btn {
  position: absolute;
  bottom: 34px;
  right: 14px;
  z-index: 15;
  border: 1px solid rgba(255, 255, 255, 0.7);
  background: linear-gradient(135deg, #f59e0b, #d97706);
  color: #ffffff;
  font-size: 12px;
  font-weight: 700;
  padding: 9px 13px;
  border-radius: 999px;
  box-shadow: 0 8px 20px rgba(217, 119, 6, 0.38);
  cursor: pointer;
}

.elevator-panel {
  position: absolute;
  bottom: 28px;
  right: 12px;
  z-index: 16;
  width: 176px;
  padding: 8px 10px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.94);
  backdrop-filter: blur(12px);
  border: 1px solid rgba(31, 122, 168, 0.28);
  box-shadow: 0 10px 26px rgba(15, 23, 42, 0.16);
}

.elev-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  margin-bottom: 6px;
  font-size: 11px;
  font-weight: 700;
  color: #1e293b;
}

.elev-quick-btn {
  border: none;
  background: linear-gradient(135deg, #f59e0b, #d97706);
  color: #ffffff;
  font-size: 10.5px;
  font-weight: 700;
  padding: 3px 7px;
  border-radius: 999px;
  cursor: pointer;
}

.elev-floors {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 5px;
}

.elev-floor-btn {
  border: 1px solid #cbd5e1;
  background: #f8fafc;
  color: #1e293b;
  font-size: 11px;
  font-weight: 700;
  padding: 5px 0;
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.16s ease;
}

.elev-floor-btn.current {
  background: #1f7aa8;
  border-color: #1f7aa8;
  color: #ffffff;
}

.elev-floor-btn.target:not(.current) {
  border-color: #f59e0b;
  background: #fffbeb;
  color: #b45309;
}

.escalator-chip {
  position: absolute;
  bottom: 34px;
  right: 14px;
  z-index: 15;
  padding: 7px 12px;
  border-radius: 999px;
  background: rgba(14, 79, 109, 0.88);
  color: #ffffff;
  font-size: 11.5px;
  font-weight: 700;
  box-shadow: 0 6px 18px rgba(14, 79, 109, 0.32);
  pointer-events: none;
}

.lift-fade-enter-active,
.lift-fade-leave-active {
  transition: opacity 0.2s ease, transform 0.2s ease;
}

.lift-fade-enter-from,
.lift-fade-leave-to {
  opacity: 0;
  transform: translateY(8px);
}

/* Game-Style Virtual Movement Joystick */
.fp-joystick-wrap {
  position: absolute;
  bottom: 28px;
  left: 16px;
  z-index: 15;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 5px;
}

.fp-joystick-base {
  position: relative;
  width: 92px;
  height: 92px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.38);
  backdrop-filter: blur(10px);
  border: 2px solid rgba(255, 255, 255, 0.78);
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.18), inset 0 0 14px rgba(31, 122, 168, 0.12);
  display: flex;
  align-items: center;
  justify-content: center;
  touch-action: none;
  cursor: pointer;
}

.fp-joystick-base.active {
  border-color: #1f7aa8;
  background: rgba(255, 255, 255, 0.52);
}

.joy-dir {
  position: absolute;
  font-size: 9px;
  color: rgba(14, 79, 109, 0.65);
  pointer-events: none;
}

.joy-dir.n { top: 6px; }
.joy-dir.s { bottom: 6px; }
.joy-dir.w { left: 7px; }
.joy-dir.e { right: 7px; }

.fp-joystick-knob {
  width: 38px;
  height: 38px;
  border-radius: 50%;
  background: radial-gradient(circle at 35% 30%, #38bdf8, #1f7aa8 65%, #0e4f6d);
  border: 2px solid rgba(255, 255, 255, 0.92);
  box-shadow: 0 4px 14px rgba(14, 79, 109, 0.42);
  pointer-events: none;
  transition: transform 0.04s linear;
}

.joy-hint {
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.56);
  color: #ffffff;
  font-size: 10px;
  font-weight: 600;
  pointer-events: none;
  white-space: nowrap;
}
</style>
