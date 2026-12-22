import { defineComponent, nextTick } from "vue";
import { flushPromises, mount } from "@vue/test-utils";
import ElementPlus, { ElEmpty } from "element-plus";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { MedicalRecordClinicalGraph } from "../../api/services";
import ClinicalKnowledgeGraphDrawer from "./ClinicalKnowledgeGraphDrawer.vue";

const { initMock, useMock } = vi.hoisted(() => ({
  initMock: vi.fn(),
  useMock: vi.fn()
}));

vi.mock("echarts/core", () => ({
  use: useMock,
  init: initMock
}));
vi.mock("echarts/charts", () => ({ GraphChart: {} }));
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
  on: ReturnType<typeof vi.fn>
  off: ReturnType<typeof vi.fn>
};

const resizeObservers: FakeResizeObserver[] = [];

class FakeResizeObserver {
  observe = vi.fn();
  unobserve = vi.fn();
  disconnect = vi.fn();

  constructor(_callback: ResizeObserverCallback) {
    resizeObservers.push(this);
  }
}

let chart: FakeChart;

function createChart(): FakeChart {
  return {
    setOption: vi.fn(),
    dispose: vi.fn(),
    resize: vi.fn(),
    on: vi.fn(),
    off: vi.fn()
  };
}

const baseGraph: MedicalRecordClinicalGraph = {
  source: "DRAFT_PREVIEW",
  recordId: null,
  recordNo: null,
  engine: "DETERMINISTIC_GRAPHRAG_V1",
  catalogVersion: "ICD10-CLINICAL-42-V1",
  generatedAt: "2026-12-22T12:00:00",
  summary: {
    nodeCount: 2,
    edgeCount: 1,
    icdCandidateCount: 1,
    conflictCount: 0,
    warningCount: 0,
    consistencyLevel: "CONSISTENT",
    consistencyScore: 84
  },
  missingFields: [],
  icdCandidates: [
    {
      code: "J06.9",
      name: "急性上呼吸道感染",
      category: "呼吸系统疾病",
      primary: true,
      uncertain: false,
      confidence: "HIGH",
      score: 84,
      matchedTerms: ["急性上呼吸道感染", "发热"],
      sourceFields: ["diagnosis", "chiefComplaint"],
      differentialDiagnoses: ["急性支气管炎 (J20.9)"]
    }
  ],
  nodes: [
    {
      id: "sym:fever",
      name: "发热",
      shortLabel: "发热",
      type: "SYMPTOM",
      sourceField: "chiefComplaint",
      evidenceSnippet: "发热2天",
      negated: false,
      uncertain: false
    },
    {
      id: "diag:J06.9",
      name: "急性上呼吸道感染",
      shortLabel: "上感",
      type: "DIAGNOSIS",
      sourceField: "diagnosis",
      evidenceSnippet: "急性上呼吸道感染",
      negated: false,
      uncertain: false
    }
  ],
  edges: [
    {
      source: "sym:fever",
      target: "diag:J06.9",
      type: "SUPPORTS",
      label: "症状支持",
      conflict: false
    }
  ],
  conflicts: []
};

function mountDrawer(graph: MedicalRecordClinicalGraph | null, modelValue = true) {
  return mount(ClinicalKnowledgeGraphDrawer, {
    props: { modelValue, graph },
    global: {
      plugins: [ElementPlus],
      stubs: { ElDrawer: DrawerStub }
    }
  });
}

async function flushRender() {
  await flushPromises();
  await nextTick();
  await flushPromises();
}

beforeEach(() => {
  chart = createChart();
  initMock.mockReset();
  initMock.mockReturnValue(chart);
  resizeObservers.length = 0;
  vi.stubGlobal("ResizeObserver", FakeResizeObserver);
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.clearAllMocks();
  document.body.innerHTML = "";
});

describe("ClinicalKnowledgeGraphDrawer", () => {
  it("waits for @opened before initialising ECharts and uses replace mode with links", async () => {
    const wrapper = mountDrawer(baseGraph);

    expect(initMock).not.toHaveBeenCalled();
    wrapper.findComponent(DrawerStub).vm.$emit("opened");
    await flushRender();

    expect(initMock).toHaveBeenCalledTimes(1);
    expect(chart.setOption).toHaveBeenCalledTimes(1);
    const option = chart.setOption.mock.calls[0]![0] as any;
    expect(chart.setOption.mock.calls[0]![1]).toBe(true);
    expect(option.animation).toBe(false);
    expect(option.series[0].layout).toBe("none");
    expect(option.series[0].animation).toBe(false);
    expect(option.series[0].links).toHaveLength(1);
    expect(option.series[0].links[0]).toMatchObject({
      source: "sym:fever",
      target: "diag:J06.9",
      value: "症状支持"
    });
    expect(option.series[0].links[0]).not.toHaveProperty("edges");
    const feverData = option.series[0].data.find((item: any) => item.id === "sym:fever");
    expect(feverData.label.formatter).toBe("发热");
    expect(resizeObservers).toHaveLength(1);
    expect(resizeObservers[0]!.observe).toHaveBeenCalled();
    expect(wrapper.text()).toContain("候选编码 · 需医生确认，不自动写入病历");
    wrapper.unmount();
  });

  it("renders late-arriving graph data after the drawer was already opened", async () => {
    const wrapper = mountDrawer(null);

    wrapper.findComponent(DrawerStub).vm.$emit("opened");
    await flushRender();
    expect(initMock).not.toHaveBeenCalled();

    await wrapper.setProps({ graph: baseGraph });
    await flushRender();

    expect(initMock).toHaveBeenCalledTimes(1);
    expect(chart.setOption).toHaveBeenCalledTimes(1);
    expect(chart.setOption.mock.calls[0]![1]).toBe(true);
    const option = chart.setOption.mock.calls[0]![0] as any;
    expect(option.series[0].links.map((link: any) => `${link.source}->${link.target}`))
      .toEqual(["sym:fever->diag:J06.9"]);
    wrapper.unmount();
  });

  it("shows el-empty for an empty graph and never initialises a chart", async () => {
    const emptyGraph: MedicalRecordClinicalGraph = {
      ...baseGraph,
      summary: { ...baseGraph.summary, nodeCount: 0, edgeCount: 0 },
      nodes: [],
      edges: []
    };
    const wrapper = mountDrawer(emptyGraph);

    wrapper.findComponent(DrawerStub).vm.$emit("opened");
    await flushRender();

    expect(initMock).not.toHaveBeenCalled();
    expect(chart.setOption).not.toHaveBeenCalled();
    expect(wrapper.findComponent(ElEmpty).exists()).toBe(true);
    expect(wrapper.find(".graph-chart").exists()).toBe(false);
    wrapper.unmount();
  });

  it("disposes the chart and resize observer on @closed and on unmount", async () => {
    const wrapper = mountDrawer(baseGraph);
    wrapper.findComponent(DrawerStub).vm.$emit("opened");
    await flushRender();
    expect(chart.on).toHaveBeenCalledWith("click", expect.any(Function));

    wrapper.findComponent(DrawerStub).vm.$emit("closed");
    await flushRender();
    expect(resizeObservers[0]!.disconnect).toHaveBeenCalledTimes(1);
    expect(chart.dispose).toHaveBeenCalledTimes(1);

    const second = mountDrawer(baseGraph);
    second.findComponent(DrawerStub).vm.$emit("opened");
    await flushRender();
    expect(initMock).toHaveBeenCalledTimes(2);
    second.unmount();
    expect(resizeObservers[1]!.disconnect).toHaveBeenCalledTimes(1);
  });

  it("shows the confirmation warning and falls back to textarea copy outside HTTPS", async () => {
    const wrapper = mountDrawer(baseGraph);
    wrapper.findComponent(DrawerStub).vm.$emit("opened");
    await flushRender();

    expect(wrapper.text()).toContain("需医生确认，不自动写入病历");
    expect(wrapper.text()).toContain("J06.9");
    expect(wrapper.text()).toContain("急性上呼吸道感染");
    expect(wrapper.text()).toContain("鉴别提示");

    vi.stubGlobal("navigator", { clipboard: undefined });
    const execCommand = vi.fn(() => true);
    Object.defineProperty(document, "execCommand", {
      value: execCommand,
      configurable: true,
      writable: true
    });
    const copyButton = wrapper.findAll("button").find((button) => button.text().includes("复制编码"));
    expect(copyButton).toBeTruthy();

    await copyButton!.trigger("click");
    await flushPromises();

    expect(execCommand).toHaveBeenCalledWith("copy");
    expect(document.querySelectorAll("textarea")).toHaveLength(0);
    expect(wrapper.text()).toContain("已复制候选编码 J06.9");

    execCommand.mockReturnValueOnce(false);
    await copyButton!.trigger("click");
    await flushPromises();
    expect(wrapper.text()).toContain("请手动复制候选编码 J06.9");
    expect(document.querySelectorAll("textarea")).toHaveLength(0);
    wrapper.unmount();
  });
});
