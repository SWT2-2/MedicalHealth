<template>
  <div class="xray-container" ref="containerRef">
    <canvas ref="canvasRef" class="webgl-canvas"></canvas>

    <div v-if="webglError" class="webgl-error-card" role="alert">
      <strong>数字孪生 3D 视图暂时不可用</strong>
      <p>{{ webglError }}</p>
      <p class="webgl-error-hint">右侧科室饱和度与 AI 调度事件流仍会正常工作。</p>
    </div>

    <!-- Floating Role Legend & Quick Filter with Live Counts -->
    <div class="xray-legend">
      <div class="legend-title">全院实时人员分布图例（点击按角色筛选）</div>
      <div class="legend-items">
        <button
          v-for="(meta, key) in ROLE_STYLE_META"
          :key="key"
          type="button"
          class="legend-pill"
          :class="{ off: !enabledRoles.has(key as SimRoleType) }"
          @click="toggleRole(key as SimRoleType)"
        >
          <i class="dot" :style="{ background: meta.color }"></i>
          <span>{{ meta.label.replace(/^患者 · |^医务 · /, '') }}</span>
          <em class="cnt">{{ roleCounts[key as SimRoleType] || 0 }}</em>
        </button>
      </div>
    </div>

    <!-- Top-Right AI Load-Balancing & Emergency Status Pills -->
    <div class="status-stack">
      <div class="ai-status-pill" :class="{ off: !globalLoadBalance }">
        <span class="st-dot"></span>
        <span>{{ globalLoadBalance ? "AI 全局削峰均衡运行中" : "AI 均衡已关闭（扎堆对照）" }}</span>
      </div>
      <div v-if="emergencyCorridorActive" class="emerg-status-pill">
        <span class="em-dot"></span>
        <span>胸痛/卒中急救绿道清道中（急诊→西梯→B1 CT/5F 手术）</span>
      </div>
    </div>

    <!-- Bottom-Left Camera Presets -->
    <div class="cam-presets">
      <button type="button" class="cp-btn" @click="setView('OVERVIEW')">全景实景</button>
      <button type="button" class="cp-btn" @click="setView('TOP')">俯视热力</button>
      <button type="button" class="cp-btn" @click="setView('EAST')">东翼门诊</button>
      <button type="button" class="cp-btn" @click="setView('WEST')">西翼医技</button>
    </div>

    <!-- Bottom-Right Architectural Transparency & Floor Explode Controls -->
    <div class="xray-toolbar">
      <div class="slider-row">
        <span class="lbl">外墙透视</span>
        <input type="range" min="0" max="1" step="0.05" v-model.number="shellAlpha" />
        <span class="val">{{ Math.round(shellAlpha * 100) }}%</span>
      </div>
      <div class="slider-row">
        <span class="lbl">楼层展开</span>
        <input type="range" min="1" max="1.65" step="0.05" v-model.number="explode" />
        <span class="val">{{ explode.toFixed(2) }}x</span>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from "vue";
import * as THREE from "three";
import { OrbitControls } from "three/examples/jsm/controls/OrbitControls.js";
import { RoomEnvironment } from "three/examples/jsm/environments/RoomEnvironment.js";
import { floorElevation, interpolateFloorElevation, NAV_NODE_MAP, type NavNode } from "./pumchModel";
import type { QueueState } from "./pathfinding";
import { buildCorridorWaypoints } from "./corridorRouting";
import { ROLE_STYLE_META, type SimEntity, type SimRoleType } from "./hospitalSimStore";
import { buildHospital3DModel, type BuiltHospitalScene } from "./threeHospitalBuilder";

const props = withDefaults(
  defineProps<{
    entities: SimEntity[];
    queueMap: Record<string, QueueState>;
    congestedShaft?: "EAST" | "WEST" | null;
    globalLoadBalance: boolean;
    heatmapVisible?: boolean;
    emergencyCorridorActive?: boolean;
    selectedEntityId?: string | null;
    closedRoomIds?: string[];
    trailVersion?: number;
  }>(),
  {
    congestedShaft: null,
    heatmapVisible: true,
    emergencyCorridorActive: false,
    selectedEntityId: null,
    closedRoomIds: () => [],
    trailVersion: 0
  }
);

const emit = defineEmits<{
  (e: "select-entity", entity: SimEntity): void;
}>();

const containerRef = ref<HTMLDivElement | null>(null);
const canvasRef = ref<HTMLCanvasElement | null>(null);
const webglError = ref("");
const shellAlpha = ref(0.55);
const explode = ref(1.0);

const enabledRoles = reactive(
  new Set<SimRoleType>(Object.keys(ROLE_STYLE_META) as SimRoleType[])
);

const roleCounts = computed(() => {
  const counts: Partial<Record<SimRoleType, number>> = {};
  for (const e of props.entities) {
    counts[e.roleType] = (counts[e.roleType] || 0) + 1;
  }
  return counts;
});

function toggleRole(role: SimRoleType) {
  if (enabledRoles.has(role)) enabledRoles.delete(role);
  else enabledRoles.add(role);
}

let renderer: THREE.WebGLRenderer | null = null;
let scene: THREE.Scene | null = null;
let camera: THREE.PerspectiveCamera | null = null;
let controls: OrbitControls | null = null;
let pmremEnv: THREE.WebGLRenderTarget | null = null;
let built: BuiltHospitalScene | null = null;
let animId = 0;
let resizeObs: ResizeObserver | null = null;

// Shared geometries for refined 3D humanoid markers (high FPS, zero bloat)
let sharedTorsoGeo: THREE.CapsuleGeometry | null = null;
let sharedHeadGeo: THREE.SphereGeometry | null = null;
let sharedBaseRingGeo: THREE.RingGeometry | null = null;
let sharedBaseFillGeo: THREE.CircleGeometry | null = null;
let sharedCollarGeo: THREE.TorusGeometry | null = null;
let sharedRadarRingGeo: THREE.RingGeometry | null = null;
let sharedHitProxyGeo: THREE.CylinderGeometry | null = null;
let sharedHitProxyMat: THREE.MeshBasicMaterial | null = null;

type HumanoidVisual = {
  group: THREE.Group;
  bodyMat: THREE.MeshPhysicalMaterial;
  ringMat: THREE.MeshBasicMaterial;
  fillMat: THREE.MeshBasicMaterial;
  collarMesh: THREE.Mesh;
};

const entityAvatars = new Map<string, HumanoidVisual>();
const TRAIL_POINTS = 8;

interface EntityTrailVisual {
  line: THREE.Line;
  attribute: THREE.BufferAttribute;
  material: THREE.LineBasicMaterial;
}

const entityTrails = new Map<string, EntityTrailVisual>();
const sosRings = new Map<string, THREE.Mesh>();
const heatDiscs = new Map<string, THREE.Mesh>();
let agentsGroup: THREE.Group | null = null;
let heatGroup: THREE.Group | null = null;
let emergencyGroup: THREE.Group | null = null;
let selectedRouteGroup: THREE.Group | null = null;
let lastRenderedSelectedRouteKey = "";
let lastTrailSyncKey = "";
let webglContextLost = false;
let resumeAnimation: (() => void) | null = null;
let downX = 0;
let downY = 0;
let dragging = false;
let lastHoverAt = 0;
const HOVER_INTERVAL_MS = 80;

const desiredCamPos = new THREE.Vector3(104, 56, 94);
const desiredTarget = new THREE.Vector3(4, 15, 0);
let shouldLerpCam = false;

function setView(preset: "OVERVIEW" | "TOP" | "EAST" | "WEST") {
  shouldLerpCam = true;
  if (preset === "OVERVIEW") {
    desiredCamPos.set(102, 54, 92);
    desiredTarget.set(4, 15, 0);
  } else if (preset === "TOP") {
    desiredCamPos.set(4, 138, 22);
    desiredTarget.set(4, 12, 0);
  } else if (preset === "EAST") {
    desiredCamPos.set(96, 36, 32);
    desiredTarget.set(24, 16, 2);
  } else {
    desiredCamPos.set(-92, 42, 42);
    desiredTarget.set(-22, 12, 2);
  }
}

function createHumanoidVisual(entityId: string, colorHex: string, isStaff: boolean): HumanoidVisual {
  const group = new THREE.Group();
  group.userData = { entityId };

  const bodyMat = new THREE.MeshPhysicalMaterial({
    color: new THREE.Color(colorHex),
    roughness: 0.28,
    metalness: 0.08,
    clearcoat: 0.65,
    clearcoatRoughness: 0.2
  });

  // Soft floor shadow/status fill disc
  const fillMat = new THREE.MeshBasicMaterial({
    color: new THREE.Color(colorHex),
    transparent: true,
    opacity: 0.22,
    side: THREE.DoubleSide,
    depthWrite: false
  });
  const baseFill = new THREE.Mesh(sharedBaseFillGeo!, fillMat);
  baseFill.rotation.x = -Math.PI / 2;
  baseFill.position.y = 0.06;
  baseFill.userData = { entityId };
  group.add(baseFill);

  // Crisp status perimeter ring on floor
  const ringMat = new THREE.MeshBasicMaterial({
    color: new THREE.Color(colorHex),
    transparent: true,
    opacity: 0.85,
    side: THREE.DoubleSide,
    depthWrite: false
  });
  const baseRing = new THREE.Mesh(sharedBaseRingGeo!, ringMat);
  baseRing.rotation.x = -Math.PI / 2;
  baseRing.position.y = 0.08;
  baseRing.userData = { entityId };
  group.add(baseRing);

  // Sleek capsule torso
  const torso = new THREE.Mesh(sharedTorsoGeo!, bodyMat);
  torso.position.y = 0.72;
  torso.castShadow = true;
  torso.userData = { entityId };
  group.add(torso);

  // Proportional head sphere
  const head = new THREE.Mesh(sharedHeadGeo!, bodyMat);
  head.position.y = 1.44;
  head.castShadow = true;
  head.userData = { entityId };
  group.add(head);

  // Crisp white medical collar accent ring to distinguish staff from patients at a glance
  const collarMat = new THREE.MeshStandardMaterial({
    color: 0xffffff,
    roughness: 0.25,
    metalness: 0.1
  });
  const collarMesh = new THREE.Mesh(sharedCollarGeo!, collarMat);
  collarMesh.rotation.x = Math.PI / 2;
  collarMesh.position.y = 1.15;
  collarMesh.visible = isStaff;
  collarMesh.userData = { entityId };
  group.add(collarMesh);

  // Invisible generous hit-cylinder so clicking any person works effortlessly at overview zoom
  const hitProxy = new THREE.Mesh(sharedHitProxyGeo!, sharedHitProxyMat!);
  hitProxy.position.y = 1.45;
  hitProxy.userData = { entityId };
  group.add(hitProxy);

  return { group, bodyMat, ringMat, fillMat, collarMesh };
}

function rebuildSelectedEntityRoute() {
  if (!selectedRouteGroup) return;
  const selected = props.selectedEntityId
    ? props.entities.find((e) => e.id === props.selectedEntityId) ?? null
    : null;
  const routeKey = selected ? `${selected.id}:${selected.routeIds.join(",")}:${explode.value}` : "";
  if (routeKey === lastRenderedSelectedRouteKey) return;
  lastRenderedSelectedRouteKey = routeKey;

  while (selectedRouteGroup.children.length > 0) {
    const child = selectedRouteGroup.children.pop() as THREE.Mesh;
    child.geometry?.dispose();
    if (Array.isArray(child.material)) child.material.forEach((m) => m.dispose());
    else child.material?.dispose();
  }
  if (!selected || !selected.routeIds || selected.routeIds.length < 2) return;

  const meta = ROLE_STYLE_META[selected.roleType];
  const routeColor = new THREE.Color(meta.color);
  const ex = explode.value;
  const routeNodes = selected.routeIds
    .map((id) => NAV_NODE_MAP[id])
    .filter((n): n is NavNode => Boolean(n));
  const pts = buildCorridorWaypoints(routeNodes, ex).map(
    (wp) => new THREE.Vector3(wp.x, wp.y + 0.45, wp.z)
  );
  if (pts.length < 2) return;

  const tubeMat = new THREE.MeshStandardMaterial({
    color: routeColor,
    emissive: routeColor,
    emissiveIntensity: 0.65,
    roughness: 0.25,
    transparent: true,
    opacity: 0.92
  });

  for (let i = 0; i < pts.length - 1; i++) {
    const p1 = pts[i];
    const p2 = pts[i + 1];
    const dir = new THREE.Vector3().subVectors(p2, p1);
    const len = dir.length();
    if (len < 0.15) continue;
    const seg = new THREE.Mesh(new THREE.CylinderGeometry(0.22, 0.22, len, 10), tubeMat.clone());
    seg.position.copy(p1).addScaledVector(dir, 0.5);
    seg.quaternion.setFromUnitVectors(new THREE.Vector3(0, 1, 0), dir.clone().normalize());
    selectedRouteGroup.add(seg);
  }
  tubeMat.dispose();

  // Origin ring & destination beacon pin
  const startPt = pts[0];
  const endPt = pts[pts.length - 1];
  const startDot = new THREE.Mesh(
    new THREE.SphereGeometry(0.62, 14, 14),
    new THREE.MeshStandardMaterial({ color: 0x2f9b7c, emissive: 0x10b981, emissiveIntensity: 0.5 })
  );
  startDot.position.copy(startPt);
  selectedRouteGroup.add(startDot);

  const endPin = new THREE.Mesh(
    new THREE.OctahedronGeometry(0.95, 0),
    new THREE.MeshStandardMaterial({ color: routeColor, emissive: routeColor, emissiveIntensity: 0.85 })
  );
  endPin.position.set(endPt.x, endPt.y + 1.4, endPt.z);
  selectedRouteGroup.add(endPin);

  const endRing = new THREE.Mesh(
    new THREE.RingGeometry(1.1, 1.65, 28),
    new THREE.MeshBasicMaterial({ color: routeColor, side: THREE.DoubleSide, transparent: true, opacity: 0.85 })
  );
  endRing.rotation.x = -Math.PI / 2;
  endRing.position.set(endPt.x, endPt.y - 0.4, endPt.z);
  selectedRouteGroup.add(endRing);
}

function syncHeatDiscs(t: number) {
  if (!heatGroup) return;
  heatGroup.visible = props.heatmapVisible;
  if (!props.heatmapVisible) return;
  for (const [nodeId, qs] of Object.entries(props.queueMap)) {
    const node = NAV_NODE_MAP[nodeId];
    if (!node || !node.capacity) continue;
    const ratio = qs.queueCount / node.capacity;
    let disc = heatDiscs.get(nodeId);
    if (ratio >= 0.45) {
      const hex = ratio >= 1.0 ? 0xe11d48 : ratio >= 0.72 ? 0xd97706 : 0x2f9b7c;
      if (!disc) {
        disc = new THREE.Mesh(
          new THREE.CircleGeometry(6.4, 32),
          new THREE.MeshBasicMaterial({
            color: hex,
            transparent: true,
            opacity: 0.22,
            side: THREE.DoubleSide,
            depthWrite: false
          })
        );
        disc.rotation.x = -Math.PI / 2;
        heatGroup.add(disc);
        heatDiscs.set(nodeId, disc);
      }
      disc.visible = true;
      disc.position.set(node.x, floorElevation(node.floor, explode.value) + 0.12, node.z);
      const pulse = 0.88 + Math.min(0.35, ratio * 0.28) + 0.08 * Math.sin(t * 3.6 + node.x);
      disc.scale.set(pulse, pulse, 1);
      const mat = disc.material as THREE.MeshBasicMaterial;
      mat.color.setHex(hex);
      mat.opacity = ratio >= 1.0 ? 0.3 : ratio >= 0.72 ? 0.22 : 0.14;
    } else if (disc) {
      disc.visible = false;
    }
  }
}

function rebuildEmergencyCorridor() {
  if (!emergencyGroup) return;
  while (emergencyGroup.children.length > 0) {
    const c = emergencyGroup.children.pop() as THREE.Mesh;
    c.geometry?.dispose();
    if (Array.isArray(c.material)) c.material.forEach((m) => m.dispose());
    else c.material?.dispose();
  }
  emergencyGroup.visible = props.emergencyCorridorActive;
  if (!props.emergencyCorridorActive) return;

  const ex = explode.value;
  const chains: string[][] = [
    ["f1_emergency", "f1_esc", "f1_atrium", "f1_elev_w", "b1_elev_w", "b1_radiology"],
    ["f1_elev_w", "f5_elev_w"]
  ];
  const mat = new THREE.MeshStandardMaterial({
    color: 0xdc2626,
    emissive: 0xef4444,
    emissiveIntensity: 0.9,
    transparent: true,
    opacity: 0.88
  });

  for (const chain of chains) {
    const nodes = chain
      .map((id) => NAV_NODE_MAP[id])
      .filter((n): n is NavNode => Boolean(n));
    const pts = buildCorridorWaypoints(nodes, ex).map(
      (wp) => new THREE.Vector3(wp.x, wp.y + 0.65, wp.z)
    );
    if (pts.length < 2) continue;
    for (let i = 0; i < pts.length - 1; i++) {
      const p1 = pts[i];
      const p2 = pts[i + 1];
      const dir = new THREE.Vector3().subVectors(p2, p1);
      const len = dir.length();
      if (len < 0.2) continue;
      const tube = new THREE.Mesh(new THREE.CylinderGeometry(0.28, 0.28, len, 12), mat.clone());
      tube.position.copy(p1).addScaledVector(dir, 0.5);
      tube.quaternion.setFromUnitVectors(new THREE.Vector3(0, 1, 0), dir.clone().normalize());
      emergencyGroup.add(tube);
    }
  }
  mat.dispose();
}

function syncEntities(t: number) {
  if (!agentsGroup || !sharedTorsoGeo) return;
  const activeIds = new Set<string>();
  const trailSyncKey = `${props.trailVersion}:${explode.value}`;
  const refreshTrails = trailSyncKey !== lastTrailSyncKey;

  for (const e of props.entities) {
    activeIds.add(e.id);
    const meta = ROLE_STYLE_META[e.roleType];
    const show = enabledRoles.has(e.roleType);
    const isSos = e.roleType === "PATIENT_SOS";
    const isSelected = e.id === props.selectedEntityId;
    const isStaff = meta.group === "STAFF";

    let avatar = entityAvatars.get(e.id);
    if (!avatar) {
      avatar = createHumanoidVisual(e.id, meta.color, isStaff);
      agentsGroup.add(avatar.group);
      entityAvatars.set(e.id, avatar);
    }

    avatar.group.visible = show;
    const floorY = interpolateFloorElevation(e.floor, explode.value);
    const bob = isSos ? Math.abs(Math.sin(t * 6.5 + e.x)) * 0.25 : 0.04 * Math.sin(t * 2.8 + e.z);
    avatar.group.position.set(e.x, floorY + bob, e.z);
    avatar.bodyMat.color.set(meta.color);
    avatar.ringMat.color.set(meta.color);
    avatar.fillMat.color.set(meta.color);
    avatar.collarMesh.visible = isStaff;

    const scale = isSelected ? 1.85 : isSos ? 1.55 : isStaff ? 1.38 : 1.28;
    avatar.group.scale.setScalar(scale);

    // Subtle ankle-height 3D motion trail
    let trail = entityTrails.get(e.id);
    if (e.trail && e.trail.length >= 2) {
      if (!trail) {
        // Pre-allocated fixed-length buffer: positions are rewritten in place
        // and drawRange trims it, so paused simulation rebuilds nothing.
        const attribute = new THREE.BufferAttribute(new Float32Array(TRAIL_POINTS * 3), 3);
        attribute.setUsage(THREE.DynamicDrawUsage);
        const geometry = new THREE.BufferGeometry();
        geometry.setAttribute("position", attribute);
        geometry.setDrawRange(0, 0);
        const material = new THREE.LineBasicMaterial({
          color: new THREE.Color(meta.color),
          transparent: true,
          opacity: 0.42
        });
        const line = new THREE.Line(geometry, material);
        trail = { line, attribute, material };
        agentsGroup.add(line);
        entityTrails.set(e.id, trail);
      }
      trail.material.color.set(meta.color);
      trail.line.visible = show;
      if (refreshTrails) {
        const points = e.trail.slice(-TRAIL_POINTS);
        const array = trail.attribute.array as Float32Array;
        array.fill(0);
        for (let i = 0; i < points.length; i++) {
          const tp = points[i];
          array[i * 3] = tp.x;
          array[i * 3 + 1] = interpolateFloorElevation(tp.floor, explode.value) + 0.16;
          array[i * 3 + 2] = tp.z;
        }
        trail.attribute.needsUpdate = true;
        trail.line.geometry.setDrawRange(0, points.length);
      }
    } else if (trail) {
      trail.line.visible = false;
    }

    // Expanding SOS / Selected Radar Ring
    let ring = sosRings.get(e.id);
    if ((isSos || isSelected) && show) {
      if (!ring) {
        ring = new THREE.Mesh(
          sharedRadarRingGeo!,
          new THREE.MeshBasicMaterial({
            color: isSos ? 0xe11d48 : 0x1f7aa8,
            side: THREE.DoubleSide,
            transparent: true,
            opacity: 0.85,
            depthWrite: false
          })
        );
        ring.rotation.x = -Math.PI / 2;
        agentsGroup.add(ring);
        sosRings.set(e.id, ring);
      }
      ring.visible = true;
      ring.position.set(e.x, floorY + 0.14, e.z);
      (ring.material as THREE.MeshBasicMaterial).color.setHex(isSos ? 0xe11d48 : 0x1f7aa8);
      const frac = (t * 1.15) % 1;
      const rs = 1 + frac * 3.6;
      ring.scale.set(rs, rs, 1);
      (ring.material as THREE.MeshBasicMaterial).opacity = 0.85 * (1 - frac);
    } else if (ring) {
      ring.visible = false;
    }
  }

  for (const [id, av] of entityAvatars.entries()) {
    if (!activeIds.has(id)) {
      agentsGroup.remove(av.group);
      av.bodyMat.dispose();
      av.ringMat.dispose();
      av.fillMat.dispose();
      (av.collarMesh.material as THREE.Material).dispose();
      entityAvatars.delete(id);
      const trail = entityTrails.get(id);
      if (trail) {
        agentsGroup.remove(trail.line);
        trail.line.geometry.dispose();
        trail.material.dispose();
        entityTrails.delete(id);
      }
      const ring = sosRings.get(id);
      if (ring) {
        agentsGroup.remove(ring);
        (ring.material as THREE.Material).dispose();
        sosRings.delete(id);
      }
    }
  }
  lastTrailSyncKey = trailSyncKey;
}

const raycaster = new THREE.Raycaster();
const pointerVec = new THREE.Vector2();

function pickEntityAt(clientX: number, clientY: number): SimEntity | null {
  if (!camera || !renderer || !agentsGroup) return null;
  const rect = renderer.domElement.getBoundingClientRect();
  if (rect.width <= 0 || rect.height <= 0) return null;
  pointerVec.x = ((clientX - rect.left) / rect.width) * 2 - 1;
  pointerVec.y = -((clientY - rect.top) / rect.height) * 2 + 1;
  raycaster.setFromCamera(pointerVec, camera);
  const hits = raycaster.intersectObjects(agentsGroup.children, true);
  for (const hit of hits) {
    let obj: THREE.Object3D | null = hit.object;
    let visible = true;
    let id: string | undefined;
    while (obj) {
      if (!obj.visible) {
        visible = false;
        break;
      }
      if (!id && typeof obj.userData?.entityId === "string") {
        id = obj.userData.entityId;
      }
      obj = obj.parent;
    }
    if (visible && id) {
      const found = props.entities.find((entity) => entity.id === id);
      if (found) return found;
    }
  }
  return null;
}

function onCanvasPointerDown(ev: PointerEvent) {
  downX = ev.clientX;
  downY = ev.clientY;
  dragging = false;
}

function onCanvasPointerMove(ev: PointerEvent) {
  if (!renderer) return;
  // Any button-held movement means the user is orbiting the camera: skip hover
  // raycasts entirely, and otherwise throttle them to ~12Hz.
  if (ev.buttons !== 0) {
    dragging = true;
    return;
  }
  const now = performance.now();
  if (now - lastHoverAt < HOVER_INTERVAL_MS) return;
  lastHoverAt = now;
  const hit = pickEntityAt(ev.clientX, ev.clientY);
  renderer.domElement.style.cursor = hit ? "pointer" : "grab";
}

function onCanvasPointerUp(ev: PointerEvent) {
  const wasDragging = dragging || Math.hypot(ev.clientX - downX, ev.clientY - downY) > 6;
  dragging = false;
  // Selection never depends on the throttled hover path above.
  if (wasDragging) return;
  const found = pickEntityAt(ev.clientX, ev.clientY);
  if (found) emit("select-entity", found);
}

function onCanvasContextLost(ev: Event) {
  ev.preventDefault();
  cancelAnimationFrame(animId);
  animId = 0;
  webglContextLost = true;
  webglError.value = "数字孪生 3D 渲染上下文暂时丢失，正在尝试自动恢复…";
}

function onCanvasContextRestored() {
  if (!webglContextLost) return;
  webglContextLost = false;
  webglError.value = "";
  resumeAnimation?.();
}

/** Tints temporarily closed rooms red (restorable) from the admin console. */
function applyRoomClosures() {
  if (!built) return;
  const closed = new Set(props.closedRoomIds);
  for (const [roomId, mesh] of built.roomMeshes.entries()) {
    const material = mesh.material as THREE.MeshPhysicalMaterial;
    const baseColor =
      typeof mesh.userData.baseColor === "number" ? mesh.userData.baseColor : material.color.getHex();
    const baseOpacity =
      typeof mesh.userData.baseOpacity === "number" ? mesh.userData.baseOpacity : 0.28;
    if (closed.has(roomId)) {
      material.color.setHex(0xef4444);
      material.emissive.setHex(0xef4444);
      material.emissiveIntensity = 0.6;
      material.opacity = 0.42;
    } else {
      material.color.setHex(baseColor);
      material.emissive.setHex(baseColor);
      material.emissiveIntensity = 0.24;
      material.opacity = baseOpacity;
    }
  }
}

/** Highlights the elevator shaft currently managed for congestion. */
function applyShaftHighlight() {
  if (!built) return;
  const apply = (mesh: THREE.Mesh, active: boolean, colorHex: number) => {
    const material = mesh.material as THREE.MeshPhysicalMaterial | undefined;
    if (!material) return;
    material.color.setHex(active ? colorHex : 0xdbeafe);
    material.emissive?.setHex(active ? colorHex : 0x000000);
    material.emissiveIntensity = active ? 0.6 : 0;
    material.opacity = active ? 0.42 : 0.18;
  };
  apply(built.shaftMeshes.east, props.congestedShaft === "EAST", 0xef4444);
  apply(built.shaftMeshes.west, props.congestedShaft === "WEST", 0xf59e0b);
}

onMounted(() => {
  const canvas = canvasRef.value;
  const container = containerRef.value;
  if (!canvas || !container) return;

  scene = new THREE.Scene();
  scene.background = new THREE.Color(0xe8f1f8);
  scene.fog = new THREE.FogExp2(0xe8f1f8, 0.0018);

  const w = Math.max(360, container.clientWidth);
  const h = Math.max(360, container.clientHeight);
  camera = new THREE.PerspectiveCamera(40, w / h, 0.5, 580);
  camera.position.copy(desiredCamPos);

  let pmrem: THREE.PMREMGenerator | null = null;
  let env: RoomEnvironment | null = null;
  try {
    renderer = new THREE.WebGLRenderer({ canvas, antialias: true, powerPreference: "high-performance" });
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    renderer.setSize(w, h, false);
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 1.02;
    renderer.shadowMap.enabled = true;
    renderer.shadowMap.type = THREE.PCFShadowMap;

    pmrem = new THREE.PMREMGenerator(renderer);
    env = new RoomEnvironment();
    pmremEnv = pmrem.fromScene(env, 0.04);
    env.dispose();
    env = null;
    scene.environment = pmremEnv.texture;
    scene.environmentIntensity = 0.55;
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

  canvas.addEventListener("webglcontextlost", onCanvasContextLost);
  canvas.addEventListener("webglcontextrestored", onCanvasContextRestored);
  renderer.domElement.addEventListener("pointerdown", onCanvasPointerDown);
  renderer.domElement.addEventListener("pointermove", onCanvasPointerMove);
  renderer.domElement.addEventListener("pointerup", onCanvasPointerUp);

  // Natural Architectural Daylight Lighting Rig
  scene.add(new THREE.HemisphereLight(0xf5faff, 0x8ea0b5, 0.92));

  const sun = new THREE.DirectionalLight(0xfff9f0, 1.25);
  sun.position.set(84, 128, 72);
  sun.castShadow = true;
  sun.shadow.mapSize.set(2048, 2048);
  sun.shadow.bias = -0.0004;
  sun.shadow.camera.near = 20;
  sun.shadow.camera.far = 290;
  sun.shadow.camera.left = -95;
  sun.shadow.camera.right = 95;
  sun.shadow.camera.top = 95;
  sun.shadow.camera.bottom = -95;
  scene.add(sun);

  const coolFill = new THREE.DirectionalLight(0xc7e5f7, 0.45);
  coolFill.position.set(-72, 54, -68);
  scene.add(coolFill);

  controls = new OrbitControls(camera, renderer.domElement);
  controls.enableDamping = true;
  controls.dampingFactor = 0.06;
  controls.maxPolarAngle = Math.PI / 2.05;
  controls.minDistance = 24;
  controls.maxDistance = 235;
  controls.target.copy(desiredTarget);
  controls.addEventListener("start", () => {
    shouldLerpCam = false;
  });

  sharedTorsoGeo = new THREE.CapsuleGeometry(0.28, 0.56, 6, 12);
  sharedHeadGeo = new THREE.SphereGeometry(0.24, 12, 12);
  sharedBaseRingGeo = new THREE.RingGeometry(0.46, 0.62, 24);
  sharedBaseFillGeo = new THREE.CircleGeometry(0.46, 20);
  sharedCollarGeo = new THREE.TorusGeometry(0.24, 0.055, 8, 18);
  sharedRadarRingGeo = new THREE.RingGeometry(0.95, 1.35, 32);
  sharedHitProxyGeo = new THREE.CylinderGeometry(1.75, 1.75, 3.2, 10);
  sharedHitProxyMat = new THREE.MeshBasicMaterial({
    transparent: true,
    opacity: 0,
    depthWrite: false
  });

  built = buildHospital3DModel("XRAY");
  built.updateExplode(explode.value, null, shellAlpha.value);
  scene.add(built.root);
  applyRoomClosures();
  applyShaftHighlight();

  heatGroup = new THREE.Group();
  agentsGroup = new THREE.Group();
  emergencyGroup = new THREE.Group();
  selectedRouteGroup = new THREE.Group();
  scene.add(heatGroup, agentsGroup, emergencyGroup, selectedRouteGroup);
  rebuildEmergencyCorridor();
  rebuildSelectedEntityRoute();

  resizeObs = new ResizeObserver(() => {
    if (!container || !renderer || !camera) return;
    const nw = Math.max(320, container.clientWidth);
    const nh = Math.max(320, container.clientHeight);
    camera.aspect = nw / nh;
    camera.updateProjectionMatrix();
    renderer.setSize(nw, nh, false);
  });
  resizeObs.observe(container);

  const startTimeMs = performance.now();
  const animate = () => {
    animId = requestAnimationFrame(animate);
    const t = (performance.now() - startTimeMs) / 1000;

    if (built) {
      for (const car of built.elevatorCars) {
        const ratio = (Math.sin(t * car.speed + car.phase) + 1) / 2;
        car.mesh.position.set(car.x, car.minY + (car.maxY - car.minY) * ratio, car.z);
      }
    }

    syncEntities(t);
    syncHeatDiscs(t);
    rebuildSelectedEntityRoute();
    if (emergencyGroup && emergencyGroup.visible) {
      const pulse = 0.72 + 0.28 * Math.sin(t * 7.5);
      emergencyGroup.children.forEach((child) => {
        const m = (child as THREE.Mesh).material as THREE.MeshStandardMaterial;
        if (m) m.opacity = pulse;
      });
    }

    if (shouldLerpCam && camera && controls) {
      camera.position.lerp(desiredCamPos, 0.07);
      controls.target.lerp(desiredTarget, 0.08);
      if (camera.position.distanceTo(desiredCamPos) < 0.5) shouldLerpCam = false;
    }

    controls?.update();
    renderer?.render(scene!, camera!);
  };
  animate();
  resumeAnimation = () => {
    if (animId) return;
    animate();
  };
});

watch(
  () => [explode.value, shellAlpha.value, props.emergencyCorridorActive],
  () => {
    built?.updateExplode(explode.value, null, shellAlpha.value);
    rebuildEmergencyCorridor();
  }
);

watch(
  () => [props.closedRoomIds, props.congestedShaft],
  () => {
    applyRoomClosures();
    applyShaftHighlight();
  },
  { deep: true }
);

onBeforeUnmount(() => {
  cancelAnimationFrame(animId);
  animId = 0;
  resumeAnimation = null;
  resizeObs?.disconnect();
  controls?.dispose();
  const canvas = canvasRef.value;
  if (canvas) {
    canvas.removeEventListener("webglcontextlost", onCanvasContextLost);
    canvas.removeEventListener("webglcontextrestored", onCanvasContextRestored);
  }
  if (renderer) {
    renderer.domElement.removeEventListener("pointerdown", onCanvasPointerDown);
    renderer.domElement.removeEventListener("pointermove", onCanvasPointerMove);
    renderer.domElement.removeEventListener("pointerup", onCanvasPointerUp);
  }
  built?.dispose();
  built = null;

  for (const av of entityAvatars.values()) {
    av.bodyMat.dispose();
    av.ringMat.dispose();
    av.fillMat.dispose();
    (av.collarMesh.material as THREE.Material).dispose();
  }
  entityAvatars.clear();

  for (const tr of entityTrails.values()) {
    tr.line.geometry.dispose();
    tr.material.dispose();
  }
  entityTrails.clear();

  for (const r of sosRings.values()) {
    (r.material as THREE.Material).dispose();
  }
  sosRings.clear();

  for (const d of heatDiscs.values()) {
    d.geometry.dispose();
    (d.material as THREE.Material).dispose();
  }
  heatDiscs.clear();

  for (const grp of [emergencyGroup, selectedRouteGroup]) {
    if (!grp) continue;
    while (grp.children.length > 0) {
      const c = grp.children.pop() as THREE.Mesh;
      c.geometry?.dispose();
      if (Array.isArray(c.material)) c.material.forEach((m) => m.dispose());
      else c.material?.dispose();
    }
  }

  sharedTorsoGeo?.dispose();
  sharedHeadGeo?.dispose();
  sharedBaseRingGeo?.dispose();
  sharedBaseFillGeo?.dispose();
  sharedCollarGeo?.dispose();
  sharedRadarRingGeo?.dispose();
  sharedHitProxyGeo?.dispose();
  sharedHitProxyMat?.dispose();
  scene?.clear();
  pmremEnv?.dispose();
  pmremEnv = null;
  renderer?.forceContextLoss();
  renderer?.dispose();
  renderer = null;
  scene = null;
  camera = null;
});
</script>

<style scoped>
.xray-container {
  position: relative;
  width: 100%;
  height: 580px;
  border-radius: 16px;
  overflow: hidden;
  background: linear-gradient(180deg, #e5f0f8 0%, #eef5fa 100%);
  border: 1px solid #d9e5ee;
  box-shadow: 0 12px 28px rgba(19, 43, 64, 0.08);
}
.webgl-canvas {
  display: block;
  width: 100%;
  height: 100%;
}
.webgl-error-card {
  position: absolute;
  top: 16px;
  left: 16px;
  right: 16px;
  z-index: 40;
  padding: 13px 15px;
  border-radius: 13px;
  background: rgba(255, 251, 235, 0.97);
  border: 1px solid #f3d28e;
  box-shadow: 0 10px 24px rgba(120, 80, 10, 0.14);
  color: #7c4a03;
}
.webgl-error-card strong {
  display: block;
  font-size: 13px;
  color: #92400e;
  margin-bottom: 4px;
}
.webgl-error-card p {
  margin: 0;
  font-size: 11.5px;
  line-height: 1.5;
}
.webgl-error-hint {
  margin-top: 4px !important;
  color: #8a6414;
}
.xray-legend {
  position: absolute;
  bottom: 12px;
  left: 12px;
  max-width: min(560px, calc(100% - 24px));
  padding: 6px 10px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.88);
  backdrop-filter: blur(12px);
  border: 1px solid rgba(217, 229, 238, 0.92);
  box-shadow: 0 6px 16px rgba(19, 43, 64, 0.08);
  color: #203243;
}
.legend-title {
  font-size: 11px;
  font-weight: 700;
  color: #1f7aa8;
  margin-bottom: 4px;
}
.legend-items {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.legend-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 9px;
  border-radius: 999px;
  border: 1px solid #d9e5ee;
  background: #f6fbfe;
  color: #203243;
  font-size: 11px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.16s ease;
}
.legend-pill:hover {
  border-color: #1f7aa8;
  background: #edf7fa;
}
.legend-pill.off {
  opacity: 0.36;
}
.cnt {
  font-style: normal;
  font-variant-numeric: tabular-nums;
  color: #6e7f8d;
  font-size: 10.5px;
}
.dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
}
.status-stack {
  position: absolute;
  top: 14px;
  right: 14px;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 8px;
}
.ai-status-pill {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 7px 13px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(10px);
  border: 1px solid rgba(47, 155, 124, 0.42);
  box-shadow: 0 6px 16px rgba(19, 43, 64, 0.08);
  color: #1c6b54;
  font-size: 11.5px;
  font-weight: 600;
}
.emerg-status-pill {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 7px 13px;
  border-radius: 999px;
  background: rgba(254, 242, 242, 0.95);
  backdrop-filter: blur(10px);
  border: 1px solid rgba(220, 38, 38, 0.5);
  color: #b91c1c;
  font-size: 11.5px;
  font-weight: 700;
  box-shadow: 0 6px 18px rgba(220, 38, 38, 0.16);
}
.em-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #dc2626;
  box-shadow: 0 0 8px rgba(220, 38, 38, 0.6);
}
.ai-status-pill.off {
  background: rgba(255, 251, 235, 0.95);
  border-color: rgba(183, 119, 22, 0.45);
  color: #92400e;
}
.st-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #2f9b7c;
  box-shadow: 0 0 6px rgba(47, 155, 124, 0.55);
}
.ai-status-pill.off .st-dot {
  background: #d97706;
  box-shadow: 0 0 6px rgba(217, 119, 6, 0.55);
}
.cam-presets {
  position: absolute;
  bottom: 14px;
  left: 14px;
  display: flex;
  gap: 5px;
  padding: 4px;
  border-radius: 11px;
  background: rgba(255, 255, 255, 0.9);
  backdrop-filter: blur(12px);
  border: 1px solid rgba(217, 229, 238, 0.95);
  box-shadow: 0 6px 16px rgba(19, 43, 64, 0.08);
}
.cp-btn {
  border: none;
  background: transparent;
  color: #203243;
  font-size: 11.5px;
  font-weight: 600;
  padding: 5px 10px;
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.16s ease;
}
.cp-btn:hover {
  color: #1f7aa8;
  background: #edf7fa;
}
.xray-toolbar {
  position: absolute;
  bottom: 14px;
  right: 14px;
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 9px 14px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.9);
  backdrop-filter: blur(12px);
  border: 1px solid rgba(217, 229, 238, 0.95);
  box-shadow: 0 6px 16px rgba(19, 43, 64, 0.08);
  color: #203243;
  font-size: 11.5px;
  font-weight: 600;
}
.slider-row {
  display: flex;
  align-items: center;
  gap: 7px;
}
.slider-row input[type="range"] {
  width: 74px;
  accent-color: #1f7aa8;
}
.val {
  min-width: 34px;
  text-align: right;
  font-variant-numeric: tabular-nums;
  color: #1f7aa8;
}
</style>
