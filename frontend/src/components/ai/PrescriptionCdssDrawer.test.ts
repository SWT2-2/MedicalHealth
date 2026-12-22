import { defineComponent, nextTick } from "vue";
import { flushPromises, mount } from "@vue/test-utils";
import ElementPlus from "element-plus";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { PrescriptionCdssResponse } from "../../types";
import PrescriptionCdssDrawer from "./PrescriptionCdssDrawer.vue";

const { initMock, useMock } = vi.hoisted(() => ({
  initMock: vi.fn(),
  useMock: vi.fn()
}));

vi.mock("echarts/core", () => ({
  use: useMock,
  init: initMock
}));
vi.mock("echarts/charts", () => ({ GraphChart: {}, RadarChart: {} }));
vi.mock("echarts/components", () => ({ TooltipComponent: {}, LegendComponent: {} }));
vi.mock("echarts/renderers", () => ({ CanvasRenderer: {} }));

const DrawerStub = defineComponent({
  name: "ElDrawer",
  props: { modelValue: { type: Boolean, default: false } },
  emits: ["update:modelValue", "opened", "closed"],
  template: `<div class="el-drawer-stub"><slot /></div>`
});

type FakeChart = {
  setOption: ReturnType<typeof vi.fn>
  dispose: ReturnType<typeof vi.fn>
  resize: ReturnType<typeof vi.fn>
};

const createdCharts: FakeChart[] = [];
const resizeObservers: FakeResizeObserver[] = [];

class FakeResizeObserver {
  observe = vi.fn();
  unobserve = vi.fn();
  disconnect = vi.fn();
  constructor(_cb: ResizeObserverCallback) {
    resizeObservers.push(this);
  }
}

function makeAnalysis(overrides: Partial<PrescriptionCdssResponse> = {}): PrescriptionCdssResponse {
  return {
    analysisSource: "DETERMINISTIC_CDSS_ENGINE",
    catalogVersion: "CDSS-T42-CATALOG-V1",
    ruleVersion: "CDSS-T42-RULES-2026.12",
    asOf: "2026-12-22",
    advisoryOnly: true,
    prescriptionId: null,
    overallRiskLevel: "CRITICAL",
    overallScore: 62,
    dimensionStatuses: [
      { dimension: "INTERACTION", title: "药物相互作用", status: "FAIL", message: "检出 1 项高危告警" },
      { dimension: "DUPLICATE", title: "同类重复用药", status: "PASS", message: "未检出重复用药" },
      { dimension: "DOSAGE", title: "剂量与疗程", status: "UNASSESSABLE", message: "部分未评估" },
      { dimension: "POPULATION_SAFETY", title: "特殊人群与过敏", status: "PASS", message: "无禁忌" },
      { dimension: "TCM_COMPATIBILITY", title: "中药配伍禁忌", status: "FAIL", message: "检出十八反" }
    ],
    coverage: {
      totalItems: 3,
      catalogMatchedItems: 3,
      dosageEvaluatedItems: 2,
      scheduledItems: 2,
      unassessableItems: 1
    },
    limitations: ["第 3 项未填写剂量，标记为 UNASSESSABLE。"],
    radarScores: {
      interaction: 75,
      duplicate: 100,
      dosage: null,
      population: 100,
      tcmCompatibility: 55
    },
    ddiFindings: [
      {
        ruleCode: "CAT-DDI-001",
        source: "CATALOG_HIGH_FREQUENCY_COMBO",
        riskLevel: "HIGH",
        status: "FAIL",
        drugA: "左氧氟沙星片",
        drugB: "铝碳酸镁咀嚼片",
        warningMessage: "金属离子螯合降低吸收",
        clinicalAdvice: "错开至少 2 小时服用",
        separationMinutes: 120
      }
    ],
    tcmCompatibilityFindings: [
      {
        ruleCode: "TCM-DDI-001",
        incompatibilityType: "十八反",
        riskLevel: "CRITICAL",
        status: "FAIL",
        herbA: "川贝母",
        herbB: "炮附片",
        warningMessage: "川贝母反附子",
        clinicalAdvice: "禁止同方配伍",
        separationMinutes: 0
      }
    ],
    duplicateFindings: [],
    dosageFindings: [
      {
        itemIndex: "1",
        drugName: "左氧氟沙星片",
        dosageText: "0.5g",
        frequencyText: "qd",
        parsedDailyDose: "500mg/日",
        status: "PASS",
        message: "在安全上限内",
        clinicalAdvice: "符合常规"
      }
    ],
    populationFindings: [],
    safetyGraph: {
      layout: "none",
      nodes: [
        { id: "drug-1", name: "左氧氟沙星片", type: "DRUG", x: 160, y: 70, symbolSize: 36, riskLevel: "HIGH" },
        { id: "risk-ddi-1", name: "CAT-DDI-001 相互作用", type: "RISK", x: 620, y: 70, symbolSize: 38, riskLevel: "HIGH" }
      ],
      links: [
        { source: "drug-1", target: "risk-ddi-1", label: "HIGH", riskLevel: "HIGH" }
      ]
    },
    chronopharmacologySchedule: {
      scheduleStatus: "RESOLVED",
      windowStart: "06:00",
      windowEnd: "23:30",
      timelineSlots: [
        {
          slotLabel: "早餐后",
          minuteOfDay: 510,
          displayTime: "08:30",
          items: [{ drugName: "头孢呋辛酯片", dosage: "0.25g", usageMethod: "口服", frequency: "bid", note: "", riskLevel: "LOW" }]
        },
        {
          slotLabel: "上午间隔",
          minuteOfDay: 630,
          displayTime: "10:30",
          items: [{ drugName: "双歧杆菌三联活菌胶囊", dosage: "2粒", usageMethod: "口服", frequency: "bid", note: "自动错峰 120 分钟", riskLevel: "LOW" }]
        }
      ],
      ganttItems: [
        { id: "gantt-1", drugName: "头孢呋辛酯片", timeLabel: "08:30", startMinute: 510, endMinute: 540, riskLevel: "LOW", note: "" },
        { id: "gantt-2", drugName: "双歧杆菌三联活菌胶囊", timeLabel: "10:30", startMinute: 630, endMinute: 660, riskLevel: "LOW", note: "自动错峰" }
      ],
      staggerAlerts: [
        { ruleCode: "CAT-DDI-003", drugA: "头孢呋辛酯片", drugB: "双歧杆菌三联活菌胶囊", separationMinutes: 120, message: "间隔至少 2 小时" }
      ],
      unscheduledItems: [
        { drugName: "炉甘石洗剂", dosage: "适量", frequency: "必要时", reason: "外用制剂，不纳入固定时段" }
      ],
      unresolvedConflicts: [],
      patientSummaryText: "【患者 24 小时服药时间表（仅供参考）】\n08:30：头孢呋辛酯片"
    },
    disclaimer: "仅供参考，不替代医生判断。",
    ...overrides
  };
}

async function flushRender() {
  await flushPromises();
  await nextTick();
  await flushPromises();
}

beforeEach(() => {
  createdCharts.length = 0;
  resizeObservers.length = 0;
  initMock.mockReset();
  initMock.mockImplementation(() => {
    const c: FakeChart = { setOption: vi.fn(), dispose: vi.fn(), resize: vi.fn() };
    createdCharts.push(c);
    return c;
  });
  vi.stubGlobal("ResizeObserver", FakeResizeObserver);
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.clearAllMocks();
  document.body.innerHTML = "";
});

describe("PrescriptionCdssDrawer", () => {
  it("initialises radar and fixed-layout graph only after @opened and disposes on @closed", async () => {
    const wrapper = mount(PrescriptionCdssDrawer, {
      props: { modelValue: true, analysis: makeAnalysis() },
      global: { plugins: [ElementPlus], stubs: { ElDrawer: DrawerStub } }
    });

    expect(initMock).not.toHaveBeenCalled();
    wrapper.findComponent(DrawerStub).vm.$emit("opened");
    await flushRender();

    expect(initMock).toHaveBeenCalledTimes(2);
    expect(wrapper.text()).toContain("部分维度或药品未评估（UNASSESSABLE）");
    expect(wrapper.text()).toContain("川贝母");
    expect(wrapper.text()).toContain("CAT-DDI-001");

    const graphOption = createdCharts[1]!.setOption.mock.calls[0]![0] as any;
    expect(graphOption.series[0].layout).toBe("none");
    expect(graphOption.series[0].animation).toBe(false);

    wrapper.findComponent(DrawerStub).vm.$emit("closed");
    await flushRender();
    expect(createdCharts[0]!.dispose).toHaveBeenCalledTimes(1);
    expect(createdCharts[1]!.dispose).toHaveBeenCalledTimes(1);
    expect(resizeObservers[0]!.disconnect).toHaveBeenCalledTimes(1);
    wrapper.unmount();
  });

  it("renders UNRESOLVED schedule warning and copies schedule via textarea fallback", async () => {
    const unresolved = makeAnalysis({
      chronopharmacologySchedule: {
        ...makeAnalysis().chronopharmacologySchedule,
        scheduleStatus: "UNRESOLVED",
        unresolvedConflicts: [
          { drugA: "药物A", drugB: "药物B", separationMinutes: 360, message: "当日无法满足 6 小时间隔" }
        ]
      }
    });
    const wrapper = mount(PrescriptionCdssDrawer, {
      props: { modelValue: true, analysis: unresolved },
      global: { plugins: [ElementPlus], stubs: { ElDrawer: DrawerStub } }
    });
    wrapper.findComponent(DrawerStub).vm.$emit("opened");
    await flushRender();

    expect(wrapper.text()).toContain("存在未解决间隔冲突（UNRESOLVED）");
    expect(wrapper.text()).toContain("当日无法满足 6 小时间隔");

    vi.stubGlobal("navigator", { clipboard: undefined });
    const execCommand = vi.fn(() => true);
    Object.defineProperty(document, "execCommand", {
      value: execCommand,
      configurable: true,
      writable: true
    });

    const copyBtn = wrapper.findAll("button").find((b) => b.text().includes("复制《患者 24 小时服药时间表》"));
    expect(copyBtn).toBeTruthy();
    await copyBtn!.trigger("click");
    await flushPromises();

    expect(execCommand).toHaveBeenCalledWith("copy");
    expect(document.querySelectorAll("textarea")).toHaveLength(0);
    expect(wrapper.text()).toContain("已复制《患者 24 小时服药时间表》");
    wrapper.unmount();
  });
});
