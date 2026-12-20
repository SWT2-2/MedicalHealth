import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import * as THREE from "three";
import { installCanvasStub } from "../../test/canvasStub";
import { buildHospital3DModel } from "./threeHospitalBuilder";
import { computeNavigationPlan, seedNavTargetId } from "./navigationPlan";
import { buildPatientJourney } from "./patientJourney";
import { buildInitialQueueMap, type PathResult, type QueueState } from "./pathfinding";
import { floorLabel, NAV_NODE_MAP, NAV_NODES } from "./pumchModel";
import type { MedicalTask, RegistrationRecord } from "../../types";

// BroadcastChannel is deliberately unavailable: importing the simulation store
// must have zero top-level side effects, and no cross-tab channel may exist.
installCanvasStub();
vi.stubGlobal("BroadcastChannel", undefined);

// The hospital simulation store is imported AFTER the environment stub so that
// `new BroadcastChannel(...)` is exercised through its guarded factory.
const sim = await import("./hospitalSimStore");

// Never leave the 180ms simulation interval alive after a test: a running
// interval would keep the Vitest process from exiting cleanly.
afterEach(() => {
  sim.stopHospitalSimulation();
});

const TARGET_FLOOR_COLORS = new Set([0xf1f5f9, 0xdbeafe, 0xbae6fd]);

function makeRegistration(overrides: Partial<RegistrationRecord> = {}): RegistrationRecord {
  return {
    id: 1,
    registrationNo: "REG-1",
    patientId: 1,
    scheduleId: 1,
    departmentId: 1,
    departmentName: "呼吸内科",
    doctorProfileId: 1,
    doctorStaffId: 1,
    doctorName: "张医生",
    doctorTitle: "主任医师",
    appointmentDate: "2026-01-01",
    timeSlot: "AM",
    registrationFee: 50,
    status: "WAITING",
    paymentStatus: "PAID",
    ...overrides
  };
}

function makeJourney(
  registration: RegistrationRecord,
  completed: string[] = [],
  demoFallback = false
) {
  return buildPatientJourney(
    {
      triageDepartment: undefined,
      registration,
      registrations: [],
      bills: [],
      examTasks: [],
      labTasks: [],
      treatmentTasks: [],
      prescriptions: [],
      dispenseOrders: [],
      hasArchivedRecord: false,
      visitCaseId: 1
    },
    new Set(completed),
    demoFallback
  );
}

function makeMedicalTask(overrides: Partial<MedicalTask> = {}): MedicalTask {
  return {
    id: 1,
    visitCaseId: 1,
    itemName: "血常规",
    taskType: "LAB_TEST",
    status: "PENDING",
    ...overrides
  };
}

function basePlanInput(journey: ReturnType<typeof makeJourney>) {
  return {
    journey,
    currentStartNodeId: "f1_entrance",
    mode: "SHORTEST_TIME" as const,
    elderlyAccessible: false,
    queueMap: buildInitialQueueMap(),
    congestedShaft: null,
    globalLoadBalance: true
  };
}

interface OpacitySample {
  base: number;
  opacity: number;
}

/**
 * Collects opacity-managed mesh/line materials of a floor group. Point sprites
 * (room labels) are excluded because `updateExplode` toggles their visibility
 * instead of their alpha.
 */
function opacitySamples(group: THREE.Object3D): OpacitySample[] {
  const samples: OpacitySample[] = [];
  group.traverse((obj) => {
    const mesh = obj as THREE.Mesh & { material?: THREE.Material | THREE.Material[] };
    if (!mesh.isMesh && !(obj as THREE.LineSegments).isLineSegments) return;
    const material = mesh.material;
    if (!material || Array.isArray(material)) return;
    const color = (material as THREE.MeshStandardMaterial).color;
    if (!color) return;
    const hex = color.getHex();
    if (!TARGET_FLOOR_COLORS.has(hex)) return;
    if (hex === 0xf1f5f9 && material.type !== "MeshStandardMaterial") return;
    if (hex !== 0xf1f5f9 && material.type !== "MeshPhysicalMaterial") return;
    const base = (obj.userData as { baseOpacity?: unknown }).baseOpacity;
    if (typeof base !== "number") return;
    if (typeof material.opacity !== "number") return;
    samples.push({ base, opacity: material.opacity });
  });
  return samples;
}

interface ShellBucket {
  base: number;
  material: THREE.Material;
  opacity: number;
}

/** Groups exterior shell meshes into glass/solid buckets keyed by base opacity. */
function shellBuckets(group: THREE.Object3D): Map<string, ShellBucket> {
  const buckets = new Map<string, ShellBucket>();
  group.traverse((obj) => {
    const mesh = obj as THREE.Mesh & { material?: THREE.Material | THREE.Material[] };
    if (!mesh.isMesh && !(obj as THREE.LineSegments).isLineSegments) return;
    const material = mesh.material;
    if (!material || Array.isArray(material)) return;
    const userData = obj.userData as { baseOpacity?: unknown; isShellGlass?: boolean };
    if (typeof userData.baseOpacity !== "number") return;
    if (typeof material.opacity !== "number") return;
    const key = `${userData.isShellGlass ? "glass" : "solid"}:${userData.baseOpacity}`;
    if (!buckets.has(key)) {
      buckets.set(key, { base: userData.baseOpacity, material, opacity: material.opacity });
    }
  });
  return buckets;
}

describe("P0-5 3D builder per-floor / per-shell transparency isolation", () => {
  it("keeps every storey's wall, frosted glass and railing materials independent and dims only unfocused floors", () => {
    const built = buildHospital3DModel("PATIENT");
    try {
      // Focus 3F with the shell nearly transparent, exactly like the FLOOR view.
      built.updateExplode(1.0, 3, 0.12, false);

      const floorMaterialIds = new Map<number, Map<number, Set<string>>>();
      for (const [floor, group] of built.floorGroups.entries()) {
        const byColor = new Map<number, Set<string>>();
        group.traverse((obj) => {
          const mesh = obj as THREE.Mesh & { material?: THREE.Material | THREE.Material[] };
          if (!mesh.material || Array.isArray(mesh.material)) return;
          const material = mesh.material as THREE.MeshStandardMaterial;
          if (!material.color) return;
          const hex = material.color.getHex();
          if (!TARGET_FLOOR_COLORS.has(hex)) return;
          // 0xf1f5f9 is also the marble column colour; only the plain standard
          // material is the per-floor solid wall clone.
          if (hex === 0xf1f5f9 && material.type !== "MeshStandardMaterial") return;
          if (hex !== 0xf1f5f9 && material.type !== "MeshPhysicalMaterial") return;
          const set = byColor.get(hex) ?? new Set<string>();
          set.add(material.uuid);
          byColor.set(hex, set);
        });
        floorMaterialIds.set(floor, byColor);
      }

      // Every floor that has a given translucent material has exactly one
      // instance of it, and neighbouring storeys never share that instance.
      const owners = new Map<string, number>();
      for (const [floor, byColor] of floorMaterialIds.entries()) {
        for (const [hex, ids] of byColor.entries()) {
          expect(ids.size, `${floor}F ${hex.toString(16)} instance count`).toBe(1);
          for (const id of ids) {
            const existing = owners.get(id);
            expect(
              existing === undefined || existing === floor,
              `floor ${floor} color ${hex} material shared with floor ${existing}`
            ).toBe(true);
            owners.set(id, floor);
          }
        }
      }

      // B1 / 1F have no atrium balustrade (floors >= 2 only), but every floor has
      // its own dedicated wall + frosted-glass clones.
      for (const floor of [-1, 1, 2, 3, 4, 5, 6, 7, 8]) {
        const byColor = floorMaterialIds.get(floor);
        expect(byColor, `floor ${floor} present`).toBeDefined();
        expect(byColor?.get(0xf1f5f9)?.size, `${floor}F solid wall`).toBe(1);
        expect(byColor?.get(0xdbeafe)?.size, `${floor}F frosted glass`).toBe(1);
        if (floor >= 2) {
          expect(byColor?.get(0xbae6fd)?.size, `${floor}F railing glass`).toBe(1);
        }
      }

      // Focused floor keeps its authored alpha; every other storey is dimmed.
      const focusedSamples = opacitySamples(built.floorGroups.get(3)!);
      expect(focusedSamples.length).toBeGreaterThan(0);
      for (const sample of focusedSamples) {
        expect(sample.opacity).toBeCloseTo(sample.base, 5);
      }
      for (const floor of [-1, 1, 2, 4, 5, 6, 7, 8]) {
        const samples = opacitySamples(built.floorGroups.get(floor)!);
        expect(samples.length, `${floor}F opacity samples`).toBeGreaterThan(0);
        for (const sample of samples) {
          expect(sample.opacity, `${floor}F dimmed`).toBeLessThan(sample.base - 1e-6);
        }
      }

      // Exterior shell: skylight / canopy / truss rib / truss beam were split
      // into four materials with independent base opacities.
      const shell = shellBuckets(built.exteriorShellGroup);
      const skyRoof = shell.get("glass:0.4");
      const canopy = shell.get("glass:0.55");
      const rib = shell.get("solid:0.55");
      const beam = shell.get("solid:0.94");
      expect(skyRoof, "skyRoofMat base 0.40").toBeDefined();
      expect(canopy, "canopyGlassMat base 0.55").toBeDefined();
      expect(rib, "trussRibMat base 0.55").toBeDefined();
      expect(beam, "trussBeamMat base 0.94").toBeDefined();

      const shellIds = new Set([
        skyRoof!.material.uuid,
        canopy!.material.uuid,
        rib!.material.uuid,
        beam!.material.uuid
      ]);
      expect(shellIds.size, "shell materials are distinct").toBe(4);

      expect(skyRoof!.opacity).toBeCloseTo(0.4 * 0.12, 4);
      expect(canopy!.opacity).toBeCloseTo(0.55 * 0.12, 4);
      expect(rib!.opacity).toBeCloseTo(0.55 * 0.12, 4);
      expect(beam!.opacity).toBeCloseTo(0.94 * 0.12, 4);

      // Restoring the shell / focusing another floor must not contaminate 3F.
      built.updateExplode(1.0, 1, 0.12, false);
      const floorThree = opacitySamples(built.floorGroups.get(3)!);
      expect(floorThree.every((sample) => sample.opacity < sample.base - 1e-6)).toBe(true);
      const floorOne = opacitySamples(built.floorGroups.get(1)!);
      expect(floorOne.every((sample) => Math.abs(sample.opacity - sample.base) < 1e-5)).toBe(true);
    } finally {
      expect(() => built.dispose()).not.toThrow();
    }
  });
});

describe("P0-3 pure navigation plan mapping", () => {
  it("resolves the unmapped department seed to f1_register while keeping dept_unmapped identity", () => {
    const journey = makeJourney(
      makeRegistration({ status: "WAITING", departmentName: "眼科" })
    );
    expect(journey.pendingTasks).toHaveLength(1);

    const result = computeNavigationPlan(basePlanInput(journey));
    expect(result.planState).toBe("normal");
    expect(result.tasks).toHaveLength(1);
    expect(result.tasks[0].node.id).toBe("f1_register");
    expect(result.tasks[0].nodeId).toBe("dept_unmapped");
    expect(result.tasks[0].navTargetNodeId).toBe("f1_register");
    expect(result.activeLegPath.reachable).toBe(true);
    expect(result.activeLegPath.nodeIds.length).toBeGreaterThanOrEqual(2);
    expect(result.activeLegPath.nodeIds[0]).toBe("f1_entrance");
    expect(result.activeLegPath.nodeIds[result.activeLegPath.nodeIds.length - 1]).toBe(
      "f1_register"
    );
  });

  it("keeps the stabilised exam ordering instead of re-sorting on every queue tick", () => {
    const journey = buildPatientJourney(
      {
        triageDepartment: undefined,
        registration: makeRegistration({ status: "WAITING", departmentName: "呼吸内科" }),
        registrations: [],
        bills: [],
        examTasks: [
          makeMedicalTask({ id: 2, itemName: "胸部CT增强", taskType: "EXAMINATION" })
        ],
        labTasks: [makeMedicalTask({ id: 1, itemName: "血常规", taskType: "LAB_TEST" })],
        treatmentTasks: [],
        prescriptions: [],
        dispenseOrders: [],
        hasArchivedRecord: false,
        visitCaseId: 1
      },
      new Set(["f3_resp"]),
      false
    );
    const examNavIds = journey.pendingTasks
      .filter((seed) => seed.stage === "EXAMS")
      .map((seed) => seedNavTargetId(seed))
      .filter((id): id is string => Boolean(id));
    expect(examNavIds.length).toBeGreaterThanOrEqual(2);

    const first = computeNavigationPlan(basePlanInput(journey));
    expect(first.examOrder.length).toBe(examNavIds.length);

    // Simulate an admin/user-triggered reorder being adopted, then a later tick
    // that must keep the adopted order even though live queue data changed.
    const adopted = [...first.examOrder].reverse();
    const second = computeNavigationPlan({
      ...basePlanInput(journey),
      stableExamOrder: adopted
    });
    expect(second.examOrder).toEqual(adopted);
    const examSet = new Set(examNavIds);
    const appliedExamOrder = second.tasks
      .map((task) => task.navTargetNodeId || task.nodeId)
      .filter((id) => examSet.has(id));
    expect(appliedExamOrder).toEqual(adopted);
  });
});

describe("P0-4 / P1-2 exit task lifecycle and demo isolation", () => {
  it("creates an exit pseudo task only after all clinical work is done", () => {
    const journey = makeJourney(
      makeRegistration({ status: "ORDER_CONFIRMED", departmentName: "呼吸内科" }),
      ["f3_resp"]
    );
    expect(journey.pendingTasks).toHaveLength(0);

    const result = computeNavigationPlan({
      ...basePlanInput(journey),
      currentStartNodeId: "f2_blood"
    });
    expect(result.planState).toBe("exit");
    expect(result.tasks).toHaveLength(1);
    expect(result.tasks[0].isExitTask).toBe(true);
    expect(result.tasks[0].nodeId).toBe("f1_entrance");
    expect(result.tasks[0].navTargetNodeId).toBe("f1_entrance");
    expect(result.clinicalTaskCount).toBe(0);
    expect(result.currentStepNumber).toBe(0);
    expect(result.totalTaskCount).toBe(result.completedTasks.length);
  });

  it("never fabricates an exit task when every pending room is closed", () => {
    const journey = makeJourney(
      makeRegistration({ status: "WAITING", departmentName: "眼科" })
    );
    expect(journey.pendingTasks).toHaveLength(1);

    const result = computeNavigationPlan({
      ...basePlanInput(journey),
      closedNodeIds: ["f1_register"]
    });
    expect(result.planState).toBe("blocked_closed");
    expect(result.tasks).toHaveLength(0);
    expect(result.completedTasks).toHaveLength(0);
    expect(result.isExitTask).toBe(false);
    expect(result.nextTarget).toBeNull();
  });

  it("keeps demo interactions out of the shared navState overlay", async () => {
    const { mount } = await import("@vue/test-utils");
    const { createPinia, setActivePinia } = await import("pinia");
    const { default: SmartNavigationPanel } = await import("./SmartNavigationPanel.vue");
    const { useHospitalNavigation } = await import("./useHospitalNavigation");

    const pinia = createPinia();
    setActivePinia(pinia);
    const navigation = useHospitalNavigation();
    navigation.resetNavProgress();
    expect(navigation.navState.currentNodeId).toBe("f1_entrance");

    const wrapper = mount(SmartNavigationPanel, {
      props: { demoFallback: true },
      global: { plugins: [pinia], stubs: { "el-icon": true } }
    });
    try {
      await vi.waitFor(() => {
        expect(wrapper.find(".next-stop-box").exists()).toBe(true);
      });
      const checkIn = wrapper
        .findAll("button")
        .find((button) => button.text().includes("扫码报到"));
      expect(checkIn, "check-in button rendered").toBeTruthy();
      await checkIn!.trigger("click");
      await vi.waitFor(() => {
        // The demo journey advanced to the 3F consultation stop…
        expect(wrapper.find(".next-stop-box").text()).toContain("呼吸内科");
      });

      // …while the shared real-patient overlay state is completely untouched.
      expect(navigation.navState.currentNodeId).toBe("f1_entrance");
      expect(navigation.navState.completedNodeIds).toEqual([]);
    } finally {
      wrapper.unmount();
    }
  }, 15000);
});

describe("P1-8 simulation store hardening", () => {
  beforeEach(() => {
    sim.resetHospitalSimulation();
    sim.setActiveBroadcastScope("live");
  });

  afterEach(() => {
    sim.stopHospitalSimulation();
    sim.setActiveBroadcastScope("live");
  });

  it("always chooses a target even when every service room is closed", () => {
    const serviceRooms = NAV_NODES.filter((node) =>
      ["SERVICE", "CLINIC", "LAB", "EXAM", "PHARMACY", "EMERGENCY"].includes(node.category)
    );
    for (const room of serviceRooms) sim.toggleRoomClosed(room.id);

    const patients = sim.hospitalSimStore.entities.filter((entity) =>
      entity.roleType.startsWith("PATIENT_")
    );
    expect(patients.length).toBeGreaterThan(0);
    for (const patient of patients) {
      const target = sim.chooseBalancedTarget(patient);
      expect(target).toBeTruthy();
      expect(NAV_NODE_MAP[target.id]).toBeTruthy();
    }
    expect(sim.hospitalSimStore.entities.every((entity) => entity.routeIds.length > 0)).toBe(true);

    for (const room of serviceRooms) sim.toggleRoomClosed(room.id);
    expect(sim.hospitalSimStore.closedRoomIds).toHaveLength(0);
  });

  it("keeps closed rooms in telemetry but excludes them from the load-balance comparison", () => {
    sim.setGlobalLoadBalance(false);
    sim.hospitalSimStore.queueMap = {
      ...sim.hospitalSimStore.queueMap,
      f2_blood: {
        nodeId: "f2_blood",
        queueCount: 999,
        enRouteCount: 0,
        waitMinutes: 999,
        congestion: "HIGH",
        trend: "UP",
        saturationPct: 999
      }
    };
    sim.toggleRoomClosed("f2_blood");

    const closedRow = sim.getRoomTelemetries().find((room) => room.nodeId === "f2_blood");
    expect(closedRow).toBeDefined();
    expect(closedRow?.closed).toBe(true);

    const compare = sim.getLoadBalanceComparison();
    expect(compare.peakQueueNoAI).toBeLessThan(999);
    expect(compare.peakQueueWithAI).toBeLessThanOrEqual(compare.peakQueueNoAI);
    expect(compare.peakShavingPct).toBeGreaterThanOrEqual(0);

    sim.toggleRoomClosed("f2_blood");
    expect(sim.getRoomTelemetries().find((room) => room.nodeId === "f2_blood")?.closed).toBe(false);
  });

  it("lets the emergency green corridor override every congestion preset", () => {
    expect(sim.getEffectiveCongestedShaft()).toBeNull();
    sim.toggleEmergencyCorridor();
    expect(sim.getEffectiveCongestedShaft()).toBe("WEST");

    sim.applyTimeOfDayPreset("MORNING_PEAK");
    expect(sim.hospitalSimStore.congestedShaft).toBe("EAST");
    expect(sim.getEffectiveCongestedShaft()).toBe("WEST");

    sim.applyTimeOfDayPreset("NOON_SHIFT");
    expect(sim.getEffectiveCongestedShaft()).toBe("WEST");

    sim.runAiGlobalRebalance();
    expect(sim.hospitalSimStore.congestedShaft).toBeNull();
    expect(sim.getEffectiveCongestedShaft()).toBe("WEST");

    sim.toggleEmergencyCorridor();
    expect(sim.getEffectiveCongestedShaft()).toBeNull();
  });

  it("normalizes floor labels, caps events and fully resets the simulation", () => {
    expect(floorLabel(0)).toBe("1F");
    expect(floorLabel(0)).not.toContain("0F");
    expect(floorLabel(Math.round(0.4))).not.toContain("0F");

    for (let index = 0; index < 90; index++) {
      sim.setGlobalLoadBalance(index % 2 === 0);
    }
    expect(sim.hospitalSimStore.events.length).toBe(60);

    sim.resetHospitalSimulation();
    expect(sim.hospitalSimStore.events).toHaveLength(1);
    expect(sim.hospitalSimStore.events[0].tag).toBe("RESET");
    expect(sim.hospitalSimStore.peakShavedCount).toBe(0);
    expect(sim.hospitalSimStore.closedRoomIds).toHaveLength(0);
  });

  it("ignores malformed inbound messages and enforces the broadcast scope", () => {
    const queueReference = sim.hospitalSimStore.queueMap;
    const shaftBefore = sim.hospitalSimStore.congestedShaft;

    expect(sim.applyInboundSimMessage(null)).toBe(false);
    expect(sim.applyInboundSimMessage("garbage")).toBe(false);
    expect(sim.applyInboundSimMessage({ type: "COMPANION_SYNC", snapshot: { code: 42 } })).toBe(
      false
    );
    expect(
      sim.applyInboundSimMessage({
        type: "ADMIN_SYNC",
        scope: "live",
        congestedShaft: "NORTH",
        queueMap: { f2_blood: { queueCount: "many" } }
      })
    ).toBe(true);
    expect(sim.hospitalSimStore.congestedShaft).toBe(shaftBefore);
    expect(sim.hospitalSimStore.queueMap).toBe(queueReference);

    sim.setActiveBroadcastScope("demo");
    expect(
      sim.applyInboundSimMessage({
        type: "ADMIN_SYNC",
        scope: "live",
        notice: "真实患者端指令不应泄漏到匿名演示"
      })
    ).toBe(false);
    sim.setActiveBroadcastScope("live");
  });

  it("never lets an unreachable path replay as interpolateIds([]) origin teleport", () => {
    const unreachable: PathResult = {
      nodeIds: [],
      segments: [],
      totalDistance: 0,
      walkMinutes: 0,
      elevatorWaitMinutes: 0,
      floorChanges: 0,
      totalMinutes: 0,
      steps: [],
      reachable: false
    };
    expect(sim.resolveRouteIds(unreachable, ["missing-node"])).toEqual([]);
    expect(sim.resolveRouteIds(unreachable, ["f2_blood"])).toEqual(["f2_blood"]);

    const busy = sim.hospitalSimStore.entities.find(
      (entity) => entity.roleType === "PATIENT_BUSY"
    );
    expect(busy).toBeDefined();
    busy!.routeIds = [];
    busy!.targetNodeId = "missing-node";
    busy!.routeProgress = 0.5;
    busy!.x = 0;
    busy!.z = 0;

    const diverted = sim.runAiGlobalRebalance("missing-node");
    expect(diverted).toBeGreaterThan(0);
    expect(busy!.routeIds.length).toBeGreaterThan(0);
    expect(busy!.routeIds).not.toContain("missing-node");
    expect(busy!.routeIds.every((id) => Boolean(NAV_NODE_MAP[id]))).toBe(true);
    expect(Number.isFinite(busy!.x) && Number.isFinite(busy!.z)).toBe(true);
  });

  it("shaves peaks without fake counting: zero diversions stay at zero", () => {
    const quiet: Record<string, QueueState> = {};
    for (const [nodeId, entry] of Object.entries(sim.hospitalSimStore.queueMap)) {
      quiet[nodeId] = {
        ...entry,
        queueCount: 0,
        enRouteCount: 0,
        waitMinutes: 0,
        saturationPct: 0,
        congestion: "LOW",
        trend: "FLAT"
      };
    }
    sim.hospitalSimStore.queueMap = quiet;
    sim.setGlobalLoadBalance(true);
    const shavedBefore = sim.hospitalSimStore.peakShavedCount;

    expect(sim.runAiGlobalRebalance()).toBe(0);
    expect(sim.hospitalSimStore.peakShavedCount).toBe(shavedBefore);

    sim.setGlobalLoadBalance(false);
    const compare = sim.getLoadBalanceComparison();
    expect(compare.peakShavingPct).toBeGreaterThanOrEqual(0);
    expect(compare.peakQueueWithAI).toBeLessThanOrEqual(compare.peakQueueNoAI);
  });

  it("honors explicit focus/detour targets in completed and exit states without turning them into exit actions", () => {
    const completedJourney = buildPatientJourney(
      {
        registration: {
          id: 301,
          registrationNo: "REG-301",
          patientId: 1,
          scheduleId: 30,
          departmentId: 1,
          departmentName: "呼吸内科",
          doctorProfileId: 1,
          doctorStaffId: 31,
          doctorName: "张医生",
          doctorTitle: "主任医师",
          appointmentDate: "2026-12-20",
          timeSlot: "MORNING",
          registrationFee: 25,
          status: "COMPLETED",
          paymentStatus: "PAID"
        },
        registrations: [],
        bills: [],
        examTasks: [],
        labTasks: [],
        treatmentTasks: [],
        prescriptions: [],
        dispenseOrders: []
      },
      new Set(),
      false
    );

    // At entrance with all clinical stops done, explicit focus ("导航去药房") must still route.
    const completedWithFocus = computeNavigationPlan({
      journey: completedJourney,
      mode: "SHORTEST_TIME",
      elderlyAccessible: false,
      currentStartNodeId: "f1_entrance",
      queueMap: sim.hospitalSimStore.queueMap,
      closedNodeIds: [],
      focusNodeId: "f1_pharmacy"
    });
    expect(completedWithFocus.planState).toBe("normal");
    expect(completedWithFocus.nextTarget?.nodeId).toBe("f1_pharmacy");
    expect(completedWithFocus.nextTarget?.isExitTask).toBeFalsy();
    expect(completedWithFocus.isExitTask).toBe(false);

    // Away from entrance with an active detour ("顺路找卫生间"), nextTarget is the detour, NOT exit.
    const exitWithDetour = computeNavigationPlan({
      journey: completedJourney,
      mode: "SHORTEST_TIME",
      elderlyAccessible: false,
      currentStartNodeId: "f3_resp",
      queueMap: sim.hospitalSimStore.queueMap,
      closedNodeIds: [],
      detourNodeId: "f3_restroom"
    });
    expect(exitWithDetour.nextTarget?.nodeId).toBe("f3_restroom");
    expect(exitWithDetour.nextTarget?.isExitTask).toBeFalsy();
    expect(exitWithDetour.isExitTask).toBe(false);
    expect(exitWithDetour.tasks.some((t) => t.isExitTask)).toBe(true);
  });
});
