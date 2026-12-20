import { beforeEach, describe, expect, it } from "vitest";
import {
  NAV_EDGES,
  NAV_NODE_MAP,
  NAV_NODES,
  floorLabel,
  matchDepartmentToNodeId
} from "./pumchModel";
import {
  buildPatientJourney,
  mapDepartmentToNodeId,
  mapMedicalItemToNodeId,
  resolveActiveVisitCaseId,
  type WorkflowNavInput
} from "./patientJourney";
import { buildCorridorWaypoints } from "./corridorRouting";
import {
  buildInitialQueueMap,
  buildSchedulePlan,
  findNearestAmenity,
  findPath,
  floorIndex,
  heuristic
} from "./pathfinding";
import { useHospitalNavigation } from "./useHospitalNavigation";
import {
  clearLiveCompanionSnapshot,
  getOrCreateSyncCode,
  navLiveSnapshot,
  readCompanionSnapshot,
  updateNavLiveSnapshot,
  writeCompanionSnapshot,
  type CompanionSnapshot
} from "./companionSnapshot";
import type {
  ChargeBill,
  DispenseOrder,
  MedicalTask,
  PrescriptionRecord,
  RegistrationRecord,
  TreatmentTask
} from "../../types";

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

function makeWorkflow(overrides: Partial<WorkflowNavInput> = {}): WorkflowNavInput {
  return {
    triageDepartment: undefined,
    registration: undefined,
    registrations: [],
    bills: [],
    examTasks: [],
    labTasks: [],
    treatmentTasks: [],
    prescriptions: [],
    dispenseOrders: [],
    hasArchivedRecord: false,
    visitCaseId: undefined,
    ...overrides
  };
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

function makeTreatmentTask(overrides: Partial<TreatmentTask> = {}): TreatmentTask {
  return {
    id: 1,
    visitCaseId: 1,
    itemName: "雾化吸入",
    status: "PENDING",
    ...overrides
  };
}

function makePrescription(overrides: Partial<PrescriptionRecord> = {}): PrescriptionRecord {
  return {
    id: 1,
    visitCaseId: 1,
    patientId: 1,
    status: "CONFIRMED",
    items: [],
    ...overrides
  };
}

function makeDispenseOrder(overrides: Partial<DispenseOrder> = {}): DispenseOrder {
  return {
    id: 1,
    prescriptionId: 1,
    status: "PENDING",
    ...overrides
  };
}

function makeBill(overrides: Partial<ChargeBill> = {}): ChargeBill {
  return {
    id: 1,
    businessType: "PRESCRIPTION",
    status: "UNPAID",
    ...overrides
  };
}

describe("hospital topology", () => {
  it("has 64 nodes / 82 edges and is fully connected", () => {
    expect(NAV_NODES).toHaveLength(64);
    expect(NAV_EDGES).toHaveLength(82);

    const adjacency = new Map<string, string[]>();
    for (const node of NAV_NODES) adjacency.set(node.id, []);
    for (const edge of NAV_EDGES) {
      adjacency.get(edge.from)?.push(edge.to);
      adjacency.get(edge.to)?.push(edge.from);
    }

    const visited = new Set<string>([NAV_NODES[0].id]);
    const queue: string[] = [NAV_NODES[0].id];
    while (queue.length > 0) {
      const current = queue.shift();
      if (!current) break;
      for (const next of adjacency.get(current) || []) {
        if (!visited.has(next)) {
          visited.add(next);
          queue.push(next);
        }
      }
    }
    expect(visited.size).toBe(NAV_NODES.length);
  });

  it("has zero escalator leaks for all 4032 accessible directed pairs", () => {
    const queueMap = buildInitialQueueMap();
    const ids = NAV_NODES.map((node) => node.id);
    let pairCount = 0;
    for (const from of ids) {
      for (const to of ids) {
        if (from === to) continue;
        pairCount += 1;
        const path = findPath(from, to, "SHORTEST_DISTANCE", true, queueMap);
        expect(path.reachable, `${from} -> ${to}`).toBe(true);
        expect(
          path.segments.some((segment) => segment.edgeType === "ESCALATOR"),
          `${from} -> ${to}`
        ).toBe(false);
      }
    }
    expect(pairCount).toBe(4032);
  }, 60000);
});

describe("patientJourney", () => {
  it("only keeps Stage 1 for an unregistered patient with no triage", () => {
    const journey = buildPatientJourney(makeWorkflow(), new Set(), false);
    expect(journey.pendingTasks).toHaveLength(1);
    expect(journey.pendingTasks[0]).toMatchObject({ nodeId: "f1_register", stage: "REGISTER" });
    expect(journey.allOrderedSeeds.some((seed) => seed.stage === "EXAMS")).toBe(false);
    expect(journey.allOrderedSeeds.some((seed) => seed.stage === "PHARMACY")).toBe(false);
    expect(journey.currentStage).toBe("REGISTER");
    expect(journey.stages.find((stage) => stage.key === "EXAMS")?.status).toBe("skipped");
    expect(journey.stages.find((stage) => stage.key === "PHARMACY")?.status).toBe("skipped");
  });

  it("does not treat a fresh registration with archived history as completed", () => {
    const journey = buildPatientJourney(
      makeWorkflow({
        registration: makeRegistration({ id: 1, status: "WAITING" }),
        visitCaseId: 1,
        hasArchivedRecord: true
      }),
      new Set(),
      false
    );
    expect(journey.currentStage).toBe("CONSULT");
    expect(journey.currentStage).not.toBe("EXIT");
    const consultSeed = journey.pendingTasks.find((task) => task.stage === "CONSULT");
    expect(consultSeed).toBeDefined();
    expect(consultSeed?.done).toBe(false);
  });

  it("keeps IN_CONSULTATION without orders at CONSULT", () => {
    const journey = buildPatientJourney(
      makeWorkflow({
        registration: makeRegistration({ id: 1, status: "IN_CONSULTATION" }),
        visitCaseId: 1
      }),
      new Set(),
      false
    );
    expect(journey.currentStage).toBe("CONSULT");
    const consultSeed = journey.allOrderedSeeds.find((task) => task.stage === "CONSULT");
    expect(consultSeed?.done).toBe(false);
  });

  it("maps an unmapped specialty to dept_unmapped and advances to EXIT after check-in", () => {
    const workflow = makeWorkflow({
      registration: makeRegistration({ id: 1, status: "WAITING", departmentName: "眼科" }),
      visitCaseId: 1
    });
    const journey = buildPatientJourney(workflow, new Set(), false);
    const consultSeed = journey.pendingTasks.find((task) => task.stage === "CONSULT");
    expect(consultSeed).toMatchObject({
      nodeId: "dept_unmapped",
      navTargetNodeId: "f1_register",
      stage: "CONSULT",
      customLabel: "1F 综合服务台 · 眼科导诊"
    });

    const afterCheckIn = buildPatientJourney(workflow, new Set(["dept_unmapped"]), false);
    expect(afterCheckIn.pendingTasks).toHaveLength(0);
    expect(afterCheckIn.currentStage).toBe("EXIT");
  });

  it("uses the newest CANCELLED registration and ignores residual orders", () => {
    const historical = makeRegistration({ id: 1, status: "COMPLETED", departmentName: "呼吸内科" });
    const cancelled = makeRegistration({ id: 2, status: "CANCELLED", departmentName: "呼吸内科" });
    const journey = buildPatientJourney(
      makeWorkflow({
        registration: historical,
        registrations: [historical, cancelled],
        visitCaseId: 2,
        examTasks: [makeMedicalTask({ id: 1, visitCaseId: 2, itemName: "CT增强", taskType: "EXAMINATION" })],
        labTasks: [makeMedicalTask({ id: 2, visitCaseId: 2, itemName: "血常规", taskType: "LAB_TEST" })],
        prescriptions: [makePrescription({ id: 1, visitCaseId: 2 })],
        dispenseOrders: [makeDispenseOrder({ id: 1, visitCaseId: 2, prescriptionId: 1 })]
      }),
      new Set(),
      false
    );
    expect(journey.currentStage).not.toBe("EXIT");
    expect(journey.allOrderedSeeds.map((seed) => seed.stage)).toEqual(["REGISTER"]);
    expect(journey.pendingTasks[0]).toMatchObject({ nodeId: "f1_register", done: false });
  });

  it("keeps tasks when visitCaseId is undefined", () => {
    const journey = buildPatientJourney(
      makeWorkflow({
        registration: makeRegistration({ id: 1, status: "WAITING" }),
        visitCaseId: undefined,
        labTasks: [makeMedicalTask({ id: 1, visitCaseId: 99, itemName: "血常规", taskType: "LAB_TEST" })],
        examTasks: [makeMedicalTask({ id: 2, visitCaseId: 99, itemName: "CT增强", taskType: "EXAMINATION" })]
      }),
      new Set(),
      false
    );
    expect(journey.allOrderedSeeds.some((seed) => seed.stage === "EXAMS" && seed.nodeId === "f2_blood")).toBe(true);
    expect(journey.allOrderedSeeds.some((seed) => seed.stage === "EXAMS" && seed.nodeId === "b1_radiology")).toBe(true);
  });

  it("filters orders by the current visitCaseId when provided", () => {
    const journey = buildPatientJourney(
      makeWorkflow({
        registration: makeRegistration({ id: 1, status: "WAITING" }),
        visitCaseId: 5,
        labTasks: [
          makeMedicalTask({ id: 1, visitCaseId: 5, itemName: "血常规", taskType: "LAB_TEST" }),
          makeMedicalTask({ id: 2, visitCaseId: 99, itemName: "CT增强", taskType: "EXAMINATION" })
        ]
      }),
      new Set(),
      false
    );
    const examSeedIds = journey.allOrderedSeeds
      .filter((seed) => seed.stage === "EXAMS")
      .map((seed) => seed.nodeId);
    expect(examSeedIds).toContain("f2_blood");
    expect(examSeedIds).not.toContain("b1_radiology");
  });

  it("points a WAITING_PAYMENT registration to billing", () => {
    const journey = buildPatientJourney(
      makeWorkflow({
        registration: makeRegistration({ id: 1, status: "WAITING_PAYMENT", paymentStatus: "UNPAID" }),
        visitCaseId: 1
      }),
      new Set(),
      false
    );
    const registerSeed = journey.allOrderedSeeds.find((seed) => seed.stage === "REGISTER");
    expect(registerSeed?.done).toBe(false);
    expect(registerSeed?.portalTab).toBe("billing");
    expect(registerSeed?.customLabel).toContain("待完成挂号缴费");
    expect(journey.currentStage).toBe("REGISTER");
  });

  it("decides prescription-only pharmacy routing from prescription bills, not global unpaid bills", () => {
    const registration = makeRegistration({ id: 1, status: "ORDER_CONFIRMED" });

    const paidWorkflow = makeWorkflow({
      registration,
      visitCaseId: 1,
      prescriptions: [
        makePrescription({
          id: 10,
          visitCaseId: 1,
          chargeBillId: 100,
          payment: { id: 1, chargeBillId: 100, paymentStatus: "PAID" }
        })
      ],
      bills: [makeBill({ id: 100, status: "PAID" }), makeBill({ id: 999, status: "UNPAID" })]
    });
    const paidJourney = buildPatientJourney(paidWorkflow, new Set(), false);
    const paidPharmacy = paidJourney.pendingTasks.find((task) => task.stage === "PHARMACY");
    expect(paidPharmacy).toBeDefined();
    expect(paidPharmacy?.customLabel).toBe("1F 门诊药房取药（待缴费/待药房接单）");
    expect(paidPharmacy?.portalTab).toBe("medicine");

    const unpaidBillWorkflow = makeWorkflow({
      registration,
      visitCaseId: 1,
      prescriptions: [makePrescription({ id: 11, visitCaseId: 1, chargeBillId: 101 })],
      bills: [makeBill({ id: 101, status: "UNPAID" })]
    });
    const unpaidBillJourney = buildPatientJourney(unpaidBillWorkflow, new Set(), false);
    expect(unpaidBillJourney.pendingTasks.find((task) => task.stage === "PHARMACY")?.portalTab).toBe("billing");

    const unpaidPaymentWorkflow = makeWorkflow({
      registration,
      visitCaseId: 1,
      prescriptions: [
        makePrescription({
          id: 12,
          visitCaseId: 1,
          chargeBillId: 102,
          payment: { id: 2, chargeBillId: 102, paymentStatus: "UNPAID" }
        })
      ],
      bills: [makeBill({ id: 102, status: "PAID" })]
    });
    const unpaidPaymentJourney = buildPatientJourney(unpaidPaymentWorkflow, new Set(), false);
    expect(unpaidPaymentJourney.pendingTasks.find((task) => task.stage === "PHARMACY")?.portalTab).toBe("billing");
  });

  it("finishes without fake exams/pharmacy and marks empty stages skipped", () => {
    const journey = buildPatientJourney(
      makeWorkflow({
        registration: makeRegistration({ id: 1, status: "ORDER_CONFIRMED" }),
        visitCaseId: 1
      }),
      new Set(["f3_resp"]),
      false
    );
    expect(journey.currentStage).toBe("EXIT");
    expect(journey.pendingTasks).toHaveLength(0);
    expect(journey.allOrderedSeeds.filter((seed) => seed.stage === "EXAMS")).toHaveLength(0);
    expect(journey.allOrderedSeeds.filter((seed) => seed.stage === "PHARMACY")).toHaveLength(0);
    expect(journey.stages.find((stage) => stage.key === "REGISTER")?.status).toBe("done");
    expect(journey.stages.find((stage) => stage.key === "CONSULT")?.status).toBe("done");
    expect(journey.stages.find((stage) => stage.key === "EXAMS")?.status).toBe("skipped");
    expect(journey.stages.find((stage) => stage.key === "PHARMACY")?.status).toBe("skipped");
  });

  it("keeps the demo fallback journey with its standard exam stops", () => {
    const journey = buildPatientJourney(makeWorkflow(), new Set(), true);
    expect(journey.isLiveWorkflow).toBe(false);
    expect(journey.allOrderedSeeds.filter((seed) => seed.stage === "EXAMS")).toHaveLength(4);
    expect(journey.allOrderedSeeds.some((seed) => seed.stage === "PHARMACY")).toBe(true);
    expect(journey.allOrderedSeeds.find((seed) => seed.stage === "CONSULT")?.nodeId).toBe("f3_resp");
  });
});

describe("department and medical item mapping", () => {
  it("maps and excludes departments in the required order", () => {
    expect(matchDepartmentToNodeId("心理科")).toBeNull();
    expect(matchDepartmentToNodeId("体检中心")).toBeNull();
    expect(matchDepartmentToNodeId("健康管理中心")).toBeNull();
    expect(matchDepartmentToNodeId("眼科")).toBeNull();
    expect(matchDepartmentToNodeId("内镜中心")).toBe("f5_endoscopy");
    expect(matchDepartmentToNodeId("心内科")).toBe("f2_cardio");
    expect(matchDepartmentToNodeId("心血管内科")).toBe("f2_cardio");
    expect(matchDepartmentToNodeId("心内镜门诊")).toBe("f5_endoscopy");
    expect(mapDepartmentToNodeId("眼科")).toBeNull();
    expect(mapDepartmentToNodeId("呼吸内科")).toBe("f3_resp");
    expect(mapDepartmentToNodeId("不存在的科室")).toBeNull();
  });

  it("maps medical items with latin boundaries and blood-pressure precedence", () => {
    expect(mapMedicalItemToNodeId("CT增强")).toBe("b1_radiology");
    expect(mapMedicalItemToNodeId("DR胸片")).toBe("b1_radiology");
    expect(mapMedicalItemToNodeId("PCT", "LAB")).toBe("f2_blood");
    expect(mapMedicalItemToNodeId("ACTH", "LAB")).toBe("f2_blood");
    expect(mapMedicalItemToNodeId("动态血压")).toBe("f2_internal_exam");
    expect(mapMedicalItemToNodeId("血常规", "LAB")).toBe("f2_blood");
    expect(mapMedicalItemToNodeId("普通换药", "TREATMENT")).toBe("f2_picc");
  });

  it("normalizes floor labels around B1 and 1F", () => {
    expect(floorLabel(-1)).toBe("B1");
    expect(floorLabel(0)).toBe("1F");
    expect(floorLabel(1)).toBe("1F");
    expect(floorLabel(8)).toBe("8F");
  });
});

describe("corridorRouting", () => {
  const eastShaft = { minX: 12.85, maxX: 17.15, minZ: 1.85, maxZ: 6.15 };

  function waypointsFor(ids: string[]) {
    return buildCorridorWaypoints(ids.map((id) => NAV_NODE_MAP[id]));
  }

  function segmentEntersRect(
    a: { x: number; z: number },
    b: { x: number; z: number },
    rect: { minX: number; maxX: number; minZ: number; maxZ: number }
  ): boolean {
    const steps = 240;
    for (let i = 0; i <= steps; i++) {
      const t = i / steps;
      const x = a.x + (b.x - a.x) * t;
      const z = a.z + (b.z - a.z) * t;
      if (x > rect.minX && x < rect.maxX && z > rect.minZ && z < rect.maxZ) return true;
    }
    return false;
  }

  it("does not spike through intermediate elevator doors on a multi-floor ride", () => {
    const waypoints = waypointsFor(["f1_register", "f1_elev_e", "f2_elev_e", "f3_elev_e", "f3_resp"]);
    const floorTwo = waypoints.filter((point) => point.floor === 2);
    expect(floorTwo.length).toBeGreaterThan(0);
    expect(floorTwo.every((point) => Math.abs(point.x - 11.6) > 0.5)).toBe(true);
  });

  it("routes f1_printer -> f1_elev_e around the east shaft in both directions", () => {
    for (const ids of [
      ["f1_printer", "f1_elev_e"],
      ["f1_elev_e", "f1_printer"]
    ]) {
      const waypoints = waypointsFor(ids);
      expect(waypoints.length).toBeGreaterThanOrEqual(2);
      for (let i = 0; i < waypoints.length - 1; i++) {
        const a = waypoints[i];
        const b = waypoints[i + 1];
        if (a.floor !== 1 || b.floor !== 1) continue;
        expect(segmentEntersRect(a, b, eastShaft), `${ids.join(" -> ")} segment ${i}`).toBe(false);
      }
    }
  });

  it("links f1_entrance and f1_wheelchair directly in under 8m", () => {
    for (const ids of [
      ["f1_entrance", "f1_wheelchair"],
      ["f1_wheelchair", "f1_entrance"]
    ]) {
      const waypoints = waypointsFor(ids);
      let length = 0;
      for (let i = 0; i < waypoints.length - 1; i++) {
        length += Math.hypot(waypoints[i + 1].x - waypoints[i].x, waypoints[i + 1].z - waypoints[i].z);
      }
      expect(length).toBeLessThan(8);
    }
  });
});

describe("pathfinding", () => {
  it("returns a boolean reachable flag on every branch and avoids Infinity when unreachable", () => {
    const queueMap = buildInitialQueueMap();
    const same = findPath("f1_register", "f1_register", "SHORTEST_TIME", true, queueMap);
    expect(same.reachable).toBe(true);
    expect(Number.isFinite(same.totalMinutes)).toBe(true);

    const normal = findPath("f1_register", "f2_cardio", "SHORTEST_TIME", true, queueMap);
    expect(normal.reachable).toBe(true);
    expect(Number.isFinite(normal.totalMinutes)).toBe(true);

    const badStart = findPath("missing-node", "f1_register", "SHORTEST_TIME", true, queueMap);
    expect(badStart.reachable).toBe(false);
    expect(badStart.nodeIds).toEqual([]);
    expect(badStart.totalDistance).toBe(0);
    expect(badStart.totalMinutes).toBe(0);
    expect(
      [badStart.walkMinutes, badStart.elevatorWaitMinutes, badStart.totalMinutes, badStart.totalDistance].every(
        Number.isFinite
      )
    ).toBe(true);

    const badGoal = findPath("f1_register", "missing-node", "SHORTEST_TIME", true, queueMap);
    expect(badGoal.reachable).toBe(false);
    expect(badGoal.nodeIds).toEqual([]);
    expect(Number.isFinite(badGoal.totalMinutes)).toBe(true);
  });

  it("charges elevator waiting and congestion only on the first shaft segment", () => {
    const queueMap = buildInitialQueueMap();
    // Floors 6F-8F have no west shaft alternative, so the route must take the
    // east elevator and is congested on the east shaft.
    const path = findPath("f6_elev_e", "f8_elev_e", "SHORTEST_TIME", true, queueMap, "EAST");
    expect(path.reachable).toBe(true);
    const elevatorSegments = path.segments.filter((segment) => segment.edgeType === "ELEVATOR");
    expect(elevatorSegments).toHaveLength(2);
    expect(elevatorSegments[0].walkMinutes).toBeCloseTo(1.4 + 4.5, 2);
    for (const segment of elevatorSegments.slice(1)) {
      expect(segment.walkMinutes).toBeCloseTo(0.15, 2);
    }
    expect(path.elevatorWaitMinutes).toBeCloseTo(1.4 + 4.5 + 0.15, 2);

    const calm = findPath("f1_elev_e", "f5_elev_e", "SHORTEST_TIME", true, queueMap, null);
    const calmElevatorSegments = calm.segments.filter((segment) => segment.edgeType === "ELEVATOR");
    expect(calmElevatorSegments).toHaveLength(4);
    expect(calmElevatorSegments[0].walkMinutes).toBeCloseTo(1.4, 2);
    for (const segment of calmElevatorSegments.slice(1)) {
      expect(segment.walkMinutes).toBeCloseTo(0.15, 2);
    }
  });

  it("uses continuous floor ordinals so B1<->1F heuristic stays admissible", () => {
    expect(floorIndex(-1)).toBe(0);
    expect(floorIndex(1)).toBe(1);
    expect(floorIndex(8)).toBe(8);
    const b1Elevator = NAV_NODE_MAP["b1_elev_e"];
    const f1Elevator = NAV_NODE_MAP["f1_elev_e"];
    expect(heuristic(b1Elevator, f1Elevator)).toBeCloseTo(4.5, 5);

    const queueMap = buildInitialQueueMap();
    const path = findPath("b1_elev_e", "f1_elev_e", "SHORTEST_DISTANCE", true, queueMap);
    expect(path.reachable).toBe(true);
    expect(path.totalDistance).toBeGreaterThanOrEqual(heuristic(b1Elevator, f1Elevator) - 0.001);
  });

  it("skips unreachable amenity paths", () => {
    const queueMap = buildInitialQueueMap();
    const reachable = findNearestAmenity("f1_register", "RESTROOM", false, queueMap);
    expect(reachable).not.toBeNull();
    expect(reachable?.path.reachable).toBe(true);
    expect(findNearestAmenity("missing-node", "RESTROOM", false, queueMap)).toBeNull();
  });

  it("hardens priorityStage ordering while preserving all-exam clinical constraints", () => {
    const queueMap = buildInitialQueueMap();
    const mixed = buildSchedulePlan(
      "f1_entrance",
      ["f1_register", "f3_resp", "b1_radiology", "f1_pharmacy"],
      "SHORTEST_TIME",
      false,
      queueMap,
      new Set()
    );
    const mixedIds = mixed.tasks.map((task) => task.nodeId);
    expect(mixedIds[0]).toBe("f1_register");
    expect(mixedIds[mixedIds.length - 1]).toBe("f1_pharmacy");
    expect(mixedIds.indexOf("f3_resp")).toBeLessThan(mixedIds.indexOf("b1_radiology"));

    const examsOnly = buildSchedulePlan(
      "f1_entrance",
      ["b1_radiology", "f2_blood", "f3_ultrasound"],
      "SHORTEST_TIME",
      true,
      queueMap,
      new Set()
    );
    const examIds = examsOnly.tasks.map((task) => task.nodeId);
    expect(examIds).toHaveLength(3);
    expect(examIds[0]).toBe("f2_blood");
    expect(examIds.indexOf("f2_blood")).toBeLessThan(examIds.indexOf("b1_radiology"));
  });
});

describe("useHospitalNavigation and companionSnapshot", () => {
  const navigation = useHospitalNavigation();

  beforeEach(() => {
    localStorage.clear();
    navigation.resetNavProgress();
  });

  it("never writes dept_unmapped into currentNodeId when completing an unmapped department", () => {
    navigation.markNodeCompleted("dept_unmapped", "f1_register");
    expect(navigation.navState.completedNodeIds).toContain("dept_unmapped");
    expect(navigation.navState.currentNodeId).toBe("f1_register");
    expect(navigation.navState.currentNodeId).not.toBe("dept_unmapped");

    navigation.markNodeCompleted("not-a-real-node");
    expect(navigation.navState.completedNodeIds).not.toContain("not-a-real-node");
  });

  it("falls back to the f1_register information desk for unmapped departments", () => {
    navigation.openNavigation({ departmentName: "眼科" });
    expect(navigation.navState.focusNodeId).toBe("f1_register");
    expect(navigation.navState.focusLabel).toBe("1F 综合服务台 · 眼科导诊");

    navigation.openNavigation({ departmentName: "心内科" });
    expect(navigation.navState.focusNodeId).toBe("f2_cardio");
  });

  it("clears open state and the live AI snapshot on reset", () => {
    navigation.openNavigation();
    updateNavLiveSnapshot({
      stageBadge: "第 2 步 · 门诊看医生",
      currentFloor: 2,
      nextStopLabel: "2F 抽血室",
      etaMinutes: 7,
      modeLabel: "我很忙 · 少排队",
      journeySignature: "stage-2"
    });
    expect(navigation.navState.open).toBe(true);
    expect(navLiveSnapshot.stageBadge).toBe("第 2 步 · 门诊看医生");

    navigation.resetNavProgress();
    expect(navigation.navState.open).toBe(false);
    expect(navigation.navState.focusNodeId).toBeNull();
    expect(navigation.navState.currentNodeId).toBe("f1_entrance");
    expect(navLiveSnapshot.stageBadge).toBe("");
    expect(navLiveSnapshot.journeySignature).toBe("");
    expect(navLiveSnapshot.etaMinutes).toBe(0);
  });

  it("isolates snapshots by sync code, validates inbound fields, and clears only live snapshots", () => {
    const liveCode = getOrCreateSyncCode("live");
    const demoCode = getOrCreateSyncCode("demo");
    expect(liveCode).toBeTruthy();
    expect(demoCode).toBeTruthy();
    expect(liveCode).not.toBe(demoCode);
    expect(getOrCreateSyncCode("live")).toBe(liveCode);

    const liveSnapshot: CompanionSnapshot = {
      code: liveCode,
      stageBadge: "第 1 步 · 挂号报到",
      currentFloor: 1,
      nextStopLabel: "1F 主大厅",
      etaMinutes: 5,
      modeLabel: "标准导航",
      updatedAt: "10:00:00",
      scope: "live"
    };
    const demoSnapshot: CompanionSnapshot = {
      ...liveSnapshot,
      code: demoCode,
      stageBadge: "演示行程",
      scope: "demo"
    };

    const written = writeCompanionSnapshot(liveSnapshot);
    expect(written.code).toBe(liveCode);
    expect(readCompanionSnapshot(liveCode)).toEqual(liveSnapshot);
    expect(readCompanionSnapshot()).toEqual(liveSnapshot);

    writeCompanionSnapshot(demoSnapshot);
    expect(readCompanionSnapshot(demoCode)?.stageBadge).toBe("演示行程");

    updateNavLiveSnapshot({
      stageBadge: "第 2 步",
      currentFloor: 2,
      nextStopLabel: "2F 抽血室",
      etaMinutes: 4,
      modeLabel: "我很忙",
      journeySignature: "sig"
    });

    clearLiveCompanionSnapshot();
    expect(navLiveSnapshot.stageBadge).toBe("");
    expect(navLiveSnapshot.journeySignature).toBe("");
    expect(readCompanionSnapshot(liveCode)).toBeNull();
    expect(readCompanionSnapshot(demoCode)?.stageBadge).toBe("演示行程");
    expect(localStorage.getItem(`medicalhealth.companion.v1.${liveCode}`)).toBeNull();

    const malformedCode = "BAD-CODE";
    localStorage.setItem(
      `medicalhealth.companion.v1.${malformedCode}`,
      JSON.stringify({ ...liveSnapshot, code: malformedCode, currentFloor: "2" })
    );
    expect(readCompanionSnapshot(malformedCode)).toBeNull();
    localStorage.setItem(`medicalhealth.companion.v1.${malformedCode}`, "{not-json");
    expect(readCompanionSnapshot(malformedCode)).toBeNull();
  });

  it("broadcasts companion snapshots without top-level channel side effects", () => {
    const original = (globalThis as { BroadcastChannel?: typeof BroadcastChannel }).BroadcastChannel;
    const posted: Array<{ name: string; data: { type?: string; snapshot?: CompanionSnapshot } }> = [];
    class FakeBroadcastChannel {
      name: string;
      constructor(name: string) {
        this.name = name;
      }
      postMessage(data: { type?: string; snapshot?: CompanionSnapshot }) {
        posted.push({ name: this.name, data });
      }
      close() {
        // No resources to release in the test double.
      }
    }
    (globalThis as { BroadcastChannel?: typeof BroadcastChannel }).BroadcastChannel =
      FakeBroadcastChannel as unknown as typeof BroadcastChannel;
    try {
      const code = getOrCreateSyncCode("live");
      writeCompanionSnapshot(
        {
          code,
          stageBadge: "同步测试",
          currentFloor: 1,
          nextStopLabel: "1F 大厅",
          etaMinutes: 3,
          modeLabel: "标准",
          updatedAt: "12:00:00",
          scope: "live"
        },
        "medicalhealth-twin-sync"
      );
      expect(posted.some((entry) => entry.name === "medicalhealth-twin-sync")).toBe(true);
      const message = posted.find((entry) => entry.name === "medicalhealth-twin-sync")?.data;
      expect(message?.type).toBe("COMPANION_SYNC");
      expect(message?.snapshot?.code).toBe(code);

      // Logout rotates the live sync code, removes legacy key, and broadcasts COMPANION_CLEAR.
      localStorage.setItem("medicalhealth-companion-snapshot", "{}");
      clearLiveCompanionSnapshot();
      expect(localStorage.getItem("medicalhealth-companion-snapshot")).toBeNull();
      expect(getOrCreateSyncCode("live")).not.toBe(code);
      expect(posted.some((entry) => entry.data?.type === "COMPANION_CLEAR")).toBe(true);
    } finally {
      (globalThis as { BroadcastChannel?: typeof BroadcastChannel }).BroadcastChannel = original;
    }
  });

  it("isolates returning patients' historical tasks via visitOverviews even when visitCase is undefined", () => {
    const oldReg = {
      id: 101,
      registrationNo: "REG-OLD",
      patientId: 1,
      scheduleId: 10,
      departmentId: 1,
      departmentName: "呼吸内科",
      doctorProfileId: 1,
      doctorStaffId: 11,
      doctorName: "张医生",
      doctorTitle: "主任医师",
      appointmentDate: "2026-12-01",
      timeSlot: "MORNING",
      registrationFee: 25,
      status: "COMPLETED",
      paymentStatus: "PAID"
    };
    const newReg = {
      id: 202,
      registrationNo: "REG-NEW",
      patientId: 1,
      scheduleId: 20,
      departmentId: 2,
      departmentName: "心内科",
      doctorProfileId: 2,
      doctorStaffId: 22,
      doctorName: "李医生",
      doctorTitle: "副主任医师",
      appointmentDate: "2026-12-20",
      timeSlot: "MORNING",
      registrationFee: 25,
      status: "WAITING",
      paymentStatus: "PAID"
    };
    const historicalOverview = {
      visitCaseId: 80100,
      visitNo: "VC-OLD",
      registrationId: 101,
      patientId: 1,
      departmentId: 1,
      departmentName: "呼吸内科",
      doctorProfileId: 1,
      doctorName: "张医生",
      appointmentDate: "2026-12-01",
      status: "COMPLETED",
      hasInitialConsultation: true,
      diagnosisCount: 1,
      orderCount: 2
    };
    const oldExam = {
      id: 901,
      visitCaseId: 80100,
      itemName: "胸部CT平扫",
      taskType: "EXAMINATION" as const,
      status: "COMPLETED"
    };
    const oldRx = {
      id: 902,
      visitCaseId: 80100,
      patientId: 1,
      status: "CONFIRMED",
      items: []
    };

    // Before doctor accepts the new registration, visitOverviews only has the historical visit.
    expect(resolveActiveVisitCaseId(newReg, [newReg, oldReg], undefined, [historicalOverview])).toBeUndefined();
    const awaitingDoctor = buildPatientJourney(
      {
        registration: newReg,
        registrations: [newReg, oldReg],
        bills: [],
        examTasks: [oldExam],
        labTasks: [],
        treatmentTasks: [],
        prescriptions: [oldRx],
        dispenseOrders: [],
        visitOverviews: [historicalOverview]
      },
      new Set(),
      false
    );
    expect(awaitingDoctor.currentStage).toBe("CONSULT");
    expect(awaitingDoctor.pendingTasks.map((t) => t.nodeId)).toEqual(["f2_cardio"]);

    // Once doctor accepts reg 202 and creates visitCase 80200, only visit 80200 orders attach.
    const newOverview = { ...historicalOverview, visitCaseId: 80200, visitNo: "VC-NEW", registrationId: 202, departmentName: "心内科", status: "IN_CONSULTATION" };
    const newLab = { id: 903, visitCaseId: 80200, itemName: "血常规", taskType: "LAB_TEST" as const, status: "PENDING" };
    expect(resolveActiveVisitCaseId(newReg, [newReg, oldReg], undefined, [newOverview, historicalOverview])).toBe(80200);
    const activeVisit = buildPatientJourney(
      {
        registration: newReg,
        registrations: [newReg, oldReg],
        bills: [],
        examTasks: [oldExam],
        labTasks: [newLab],
        treatmentTasks: [],
        prescriptions: [oldRx],
        dispenseOrders: [],
        visitOverviews: [newOverview, historicalOverview]
      },
      new Set(),
      false
    );
    expect(activeVisit.currentStage).toBe("EXAMS");
    expect(activeVisit.pendingTasks.map((t) => t.nodeId)).toEqual(["f2_blood"]);
  });
});
