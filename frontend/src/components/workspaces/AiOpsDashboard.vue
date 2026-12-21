<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { Refresh } from "@element-plus/icons-vue";
import * as echarts from "echarts/core";
import { BarChart, GaugeChart, PieChart } from "echarts/charts";
import {
  GridComponent,
  LegendComponent,
  TitleComponent,
  TooltipComponent
} from "echarts/components";
import { CanvasRenderer } from "echarts/renderers";
import { aiOpsApi } from "../../api/services";
import type { AiAnomalyDetectionResponse, AiMcpToolsMetaResponse, AiOpsDashboardResponse } from "../../types";

echarts.use([
  BarChart,
  PieChart,
  GaugeChart,
  GridComponent,
  TooltipComponent,
  LegendComponent,
  TitleComponent,
  CanvasRenderer
]);

const loading = ref(false);
const error = ref("");
const demoMode = ref(false);
const realDashboard = ref<AiOpsDashboardResponse | null>(null);
const mcpMeta = ref<AiMcpToolsMetaResponse | null>(null);
const realAnomaly = ref<AiAnomalyDetectionResponse | null>(null);
const anomalyLoading = ref(false);
const anomalyError = ref("");

const scenarioChartEl = ref<HTMLElement | null>(null);
const modeChartEl = ref<HTMLElement | null>(null);
const ddiChartEl = ref<HTMLElement | null>(null);
const healthChartEl = ref<HTMLElement | null>(null);

let scenarioChart: echarts.ECharts | null = null;
let modeChart: echarts.ECharts | null = null;
let ddiChart: echarts.ECharts | null = null;
let healthChart: echarts.ECharts | null = null;
let resizeObserver: ResizeObserver | null = null;

const DEMO_SNAPSHOT: AiOpsDashboardResponse = {
  generatedAt: new Date().toISOString(),
  modeAndStatusSummary: {
    totalCalls: 128,
    springAiCalls: 114,
    degradedCalls: 11,
    failedCalls: 3,
    ragHitCount: 92,
    ragHitRate: 71.9,
    degradedRate: 8.6,
    successRate: 97.7
  },
  scenarioDistribution: [
    { scenario: "TRIAGE_AGENT", label: "智能导诊", count: 48, degradedCount: 4 },
    { scenario: "PRESCRIPTION_ASSISTANT", label: "处方助手", count: 36, degradedCount: 3 },
    { scenario: "MEDICAL_RECORD_ASSISTANT", label: "病历助手", count: 29, degradedCount: 2 },
    { scenario: "DIAGNOSTIC_ASSIST", label: "辅助诊断", count: 15, degradedCount: 2 }
  ],
  drugSafetyRiskDistribution: {
    highRuleCount: 8,
    mediumRuleCount: 9,
    lowRuleCount: 3,
    totalRuleCount: 20,
    prescriptionReviewHighCount: 5,
    prescriptionReviewMediumCount: 9,
    prescriptionReviewLowCount: 22
  },
  governanceStatus: {
    circuitBreakers: [
      { name: "deepseekAi", state: "CLOSED", failureRate: 2.4, bufferedCalls: 10, failedCalls: 0 },
      { name: "langchainSidecar", state: "CLOSED", failureRate: 0.0, bufferedCalls: 6, failedCalls: 0 }
    ],
    rateLimiters: [
      { name: "deepseekAi", availablePermissions: 28, waitingThreads: 0 },
      { name: "langchainSidecar", availablePermissions: 20, waitingThreads: 0 }
    ],
    mcpServerEnabled: true,
    mcpToolCount: 4,
    langchainSidecarEnabled: true
  },
  departmentSummary: {
    catalogAvailable: true,
    totalDepartments: 6,
    departments: [
      { id: 1, code: "DEPT-RESP", name: "呼吸内科" },
      { id: 2, code: "DEPT-CARD", name: "心血管内科" },
      { id: 3, code: "DEPT-GAST", name: "消化内科" },
      { id: 4, code: "DEPT-ORTH", name: "骨科" },
      { id: 5, code: "DEPT-PED", name: "儿科" },
      { id: 6, code: "DEPT-EMER", name: "急诊科" }
    ]
  }
};

const DEMO_ANOMALY: AiAnomalyDetectionResponse = {
  generatedAt: new Date().toISOString(),
  overallRiskLevel: "MEDIUM",
  anomalyCount: 2,
  anomalies: [
    {
      code: "AI_DEGRADED_RATE_SPIKE",
      severity: "MEDIUM",
      message: "确定性降级率高于运行基线，建议检查 AI 服务可用性。",
      metric: "modeAndStatusSummary.degradedRate",
      observedValue: "8.6%",
      threshold: "5.0%"
    },
    {
      code: "CIRCUIT_BREAKER_HALF_OPEN",
      severity: "LOW",
      message: "LangGraph 侧车熔断器处于半开探测状态。",
      metric: "governanceStatus.circuitBreakers.langchainSidecar.state",
      observedValue: "HALF_OPEN",
      threshold: "CLOSED"
    }
  ]
};

const activeData = computed<AiOpsDashboardResponse | null>(() => {
  if (demoMode.value) return DEMO_SNAPSHOT;
  return realDashboard.value;
});

const activeAnomaly = computed<AiAnomalyDetectionResponse | null>(() => {
  if (demoMode.value) return DEMO_ANOMALY;
  return realAnomaly.value;
});

const summary = computed(() => activeData.value?.modeAndStatusSummary);
const governance = computed(() => activeData.value?.governanceStatus);
const ddi = computed(() => activeData.value?.drugSafetyRiskDistribution);
const deptSummary = computed(() => activeData.value?.departmentSummary);

const primaryBreakerState = computed(() => {
  const list = governance.value?.circuitBreakers || [];
  const deepseek = list.find((item) => item.name === "deepseekAi") || list[0];
  return deepseek?.state || "CLOSED";
});

const healthScore = computed(() => {
  if (!activeData.value) return 100;
  const s = activeData.value.modeAndStatusSummary;
  const openCount = (activeData.value.governanceStatus.circuitBreakers || []).filter(
    (cb) => cb.state === "OPEN"
  ).length;
  const base = s.totalCalls === 0 ? 100 : s.successRate;
  return Math.max(0, Math.round((base - openCount * 25) * 10) / 10);
});

const formattedGeneratedAt = computed(() => {
  const raw = activeData.value?.generatedAt;
  if (!raw) return "--";
  const date = new Date(raw);
  return Number.isNaN(date.getTime()) ? raw : date.toLocaleString("zh-CN", { hour12: false });
});

const anomalyCount = computed(() => {
  const data = activeAnomaly.value;
  if (!data) return 0;
  return typeof data.anomalyCount === "number" && Number.isFinite(data.anomalyCount)
    ? data.anomalyCount
    : data.anomalies?.length ?? 0;
});

const formattedAnomalyGeneratedAt = computed(() => {
  const raw = activeAnomaly.value?.generatedAt;
  if (!raw) return "--";
  const date = new Date(raw);
  return Number.isNaN(date.getTime()) ? raw : date.toLocaleString("zh-CN", { hour12: false });
});

function anomalyRiskText(level?: string) {
  const normalized = String(level || "").toUpperCase();
  if (normalized === "LOW") return "低风险";
  if (normalized === "MEDIUM") return "中风险";
  if (normalized === "HIGH") return "高风险";
  return "待检测";
}

function anomalyRiskTagType(level?: string): "success" | "warning" | "danger" | "info" {
  const normalized = String(level || "").toUpperCase();
  if (normalized === "HIGH") return "danger";
  if (normalized === "MEDIUM") return "warning";
  if (normalized === "LOW") return "success";
  return "info";
}

function breakerTagType(state: string) {
  if (state === "CLOSED") return "success";
  if (state === "HALF_OPEN") return "warning";
  if (state === "OPEN") return "danger";
  return "info";
}

function ensureChart(el: HTMLElement | null, current: echarts.ECharts | null): echarts.ECharts | null {
  if (!el) return current;
  if (current && !current.isDisposed()) return current;
  return echarts.init(el);
}

function renderCharts() {
  const data = activeData.value;
  if (!data) return;

  scenarioChart = ensureChart(scenarioChartEl.value, scenarioChart);
  if (scenarioChart) {
    const items = data.scenarioDistribution || [];
    scenarioChart.setOption({
      tooltip: { trigger: "axis", axisPointer: { type: "shadow" } },
      legend: { bottom: 0, textStyle: { color: "#475569" } },
      grid: { left: 108, right: 24, top: 14, bottom: 56 },
      xAxis: { type: "value", minInterval: 1, splitLine: { lineStyle: { color: "#e2e8f0" } } },
      yAxis: {
        type: "category",
        inverse: true,
        data: items.length ? items.map((i) => i.label || i.scenario) : ["暂无调用"],
        axisLabel: { color: "#475569", width: 96, overflow: "truncate" }
      },
      series: [
        {
          name: "总调用次数",
          type: "bar",
          barMaxWidth: 18,
          itemStyle: { color: "#2563eb", borderRadius: [0, 6, 6, 0] },
          data: items.length ? items.map((i) => i.count) : [0]
        },
        {
          name: "确定性降级",
          type: "bar",
          barMaxWidth: 18,
          itemStyle: { color: "#f59e0b", borderRadius: [0, 6, 6, 0] },
          data: items.length ? items.map((i) => i.degradedCount) : [0]
        }
      ]
    });
  }

  modeChart = ensureChart(modeChartEl.value, modeChart);
  if (modeChart) {
    const m = data.modeAndStatusSummary;
    const pieData =
      m.totalCalls > 0
        ? [
            { value: m.springAiCalls, name: "大模型正常响应", itemStyle: { color: "#10b981" } },
            { value: m.degradedCalls, name: "确定性工具降级", itemStyle: { color: "#f59e0b" } },
            { value: m.failedCalls, name: "调用失败", itemStyle: { color: "#ef4444" } }
          ]
        : [{ value: 1, name: "暂无调用记录", itemStyle: { color: "#cbd5e1" } }];
    modeChart.setOption({
      tooltip: { trigger: "item", formatter: "{b}: {c} ({d}%)" },
      legend: { bottom: 0, textStyle: { color: "#475569", fontSize: 12 } },
      series: [
        {
          name: "调用模式",
          type: "pie",
          radius: ["48%", "74%"],
          center: ["50%", "42%"],
          avoidLabelOverlap: true,
          label: { show: false },
          emphasis: {
            label: { show: true, fontSize: 13, fontWeight: 700, formatter: "{b}\n{c} ({d}%)" }
          },
          labelLine: { show: false },
          data: pieData
        }
      ]
    });
  }

  ddiChart = ensureChart(ddiChartEl.value, ddiChart);
  if (ddiChart) {
    const r = data.drugSafetyRiskDistribution;
    ddiChart.setOption({
      tooltip: { trigger: "item", formatter: "{a}<br/>{b}: {c} ({d}%)" },
      legend: { bottom: 0, textStyle: { color: "#475569", fontSize: 12 } },
      series: [
        {
          name: "已启用 DDI 规则",
          type: "pie",
          roseType: "radius",
          radius: ["26%", "70%"],
          center: ["50%", "42%"],
          itemStyle: { borderRadius: 6 },
          label: { show: false },
          labelLine: { show: false },
          data: [
            { value: r.highRuleCount, name: "高危 / 严重禁忌", itemStyle: { color: "#dc2626" } },
            { value: r.mediumRuleCount, name: "中危需谨慎", itemStyle: { color: "#f59e0b" } },
            { value: r.lowRuleCount, name: "低危提示", itemStyle: { color: "#3b82f6" } }
          ]
        }
      ]
    });
  }

  healthChart = ensureChart(healthChartEl.value, healthChart);
  if (healthChart) {
    healthChart.setOption({
      tooltip: { formatter: "{a}: {c}%" },
      series: [
        {
          name: "系统高可用健康度",
          type: "gauge",
          startAngle: 200,
          endAngle: -20,
          min: 0,
          max: 100,
          center: ["50%", "58%"],
          radius: "88%",
          progress: { show: true, width: 14, roundCap: true },
          axisLine: { lineStyle: { width: 14, color: [[1, "#e2e8f0"]] } },
          pointer: { show: false },
          axisTick: { show: false },
          splitLine: { show: false },
          axisLabel: { show: false },
          detail: {
            valueAnimation: true,
            fontSize: 28,
            fontWeight: 700,
            offsetCenter: [0, "0%"],
            color: healthScore.value >= 80 ? "#059669" : healthScore.value >= 50 ? "#d97706" : "#dc2626",
            formatter: "{value}%"
          },
          title: { offsetCenter: [0, "34%"], fontSize: 12, color: "#64748b" },
          data: [{ value: healthScore.value, name: `主熔断器: ${primaryBreakerState.value}` }]
        }
      ]
    });
  }
}

function resizeAll() {
  scenarioChart?.resize();
  modeChart?.resize();
  ddiChart?.resize();
  healthChart?.resize();
}

async function load() {
  loading.value = true;
  error.value = "";
  const anomalyTask = loadAnomalyDetection();
  try {
    const [dashboardRes, mcpRes] = await Promise.all([
      aiOpsApi.dashboard(),
      aiOpsApi.mcpTools().catch(() => null)
    ]);
    realDashboard.value = dashboardRes;
    mcpMeta.value = mcpRes;
    await nextTick();
    renderCharts();
  } catch (err: any) {
    error.value = err?.response?.data?.message || err?.message || "加载 AI 运营驾驶舱失败";
  } finally {
    await anomalyTask;
    loading.value = false;
  }
}

async function loadAnomalyDetection() {
  anomalyLoading.value = true;
  anomalyError.value = "";
  try {
    realAnomaly.value = await aiOpsApi.getAnomalyDetection();
  } catch (err: any) {
    realAnomaly.value = null;
    anomalyError.value = err?.response?.data?.message || err?.message || "异常检测数据加载失败";
  } finally {
    anomalyLoading.value = false;
  }
}

watch(demoMode, async () => {
  await nextTick();
  renderCharts();
});

onMounted(async () => {
  await load();
  resizeObserver = new ResizeObserver(() => resizeAll());
  [scenarioChartEl.value, modeChartEl.value, ddiChartEl.value, healthChartEl.value].forEach((el) => {
    if (el) resizeObserver?.observe(el);
  });
});

onBeforeUnmount(() => {
  resizeObserver?.disconnect();
  resizeObserver = null;
  scenarioChart?.dispose();
  modeChart?.dispose();
  ddiChart?.dispose();
  healthChart?.dispose();
  scenarioChart = null;
  modeChart = null;
  ddiChart = null;
  healthChart = null;
});
</script>

<template>
  <div class="ai-ops-dashboard">
    <div class="dashboard-header">
      <div>
        <h2>AI 医疗运营驾驶舱</h2>
        <p class="subtitle">
          全院 AI 诊疗调用趋势 · 用药安全规则风控 · 高可用健康度实时总览
        </p>
      </div>
      <div class="header-actions">
        <span class="snapshot-time">快照时间：{{ formattedGeneratedAt }}</span>
        <el-tag :type="demoMode ? 'warning' : 'success'" effect="dark" size="small">
          {{ demoMode ? "当前：演示数据" : "当前：实时数据" }}
        </el-tag>
        <el-switch
          v-model="demoMode"
          inline-prompt
          active-text="演示"
          inactive-text="实时"
          style="--el-switch-off-color: #059669; --el-switch-on-color: #d97706;"
        />
        <el-button type="primary" :icon="Refresh" :loading="loading" @click="load">
          刷新指标
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="demoMode"
      type="warning"
      show-icon
      :closable="false"
      title="当前为答辩演示示例数据（前端预览态），关闭右上角“演示预览”开关即可恢复真实数据库聚合指标。"
      class="mb-12"
    />

    <el-alert
      v-if="error && !demoMode"
      type="error"
      show-icon
      :closable="false"
      :title="error"
      class="mb-12"
    />

    <div class="kpi-grid" v-loading="loading && !demoMode">
      <el-card shadow="never" class="kpi-card">
        <div class="kpi-label">AI 累计调用量</div>
        <div class="kpi-value">{{ summary?.totalCalls ?? 0 }}</div>
        <div class="kpi-note">Spring AI {{ summary?.springAiCalls ?? 0 }} 次 / 失败 {{ summary?.failedCalls ?? 0 }} 次</div>
      </el-card>
      <el-card shadow="never" class="kpi-card">
        <div class="kpi-label">综合可用率</div>
        <div class="kpi-value text-success">{{ summary?.successRate ?? 0 }}%</div>
        <div class="kpi-note">含确定性工具降级保底响应</div>
      </el-card>
      <el-card shadow="never" class="kpi-card">
        <div class="kpi-label">确定性降级率</div>
        <div class="kpi-value text-warning">{{ summary?.degradedRate ?? 0 }}%</div>
        <div class="kpi-note">降级触发 {{ summary?.degradedCalls ?? 0 }} 次</div>
      </el-card>
      <el-card shadow="never" class="kpi-card">
        <div class="kpi-label">知识库 RAG 命中率</div>
        <div class="kpi-value text-primary">{{ summary?.ragHitRate ?? 0 }}%</div>
        <div class="kpi-note">命中 {{ summary?.ragHitCount ?? 0 }} 次</div>
      </el-card>
      <el-card shadow="never" class="kpi-card">
        <div class="kpi-label">Resilience4j 熔断器</div>
        <div class="kpi-value">
          <el-tag :type="breakerTagType(primaryBreakerState)" size="large">{{ primaryBreakerState }}</el-tag>
        </div>
        <div class="kpi-note">实例数：{{ governance?.circuitBreakers?.length ?? 0 }}</div>
      </el-card>
      <el-card shadow="never" class="kpi-card">
        <div class="kpi-label">异构扩展引擎</div>
        <div class="kpi-badges">
          <el-tag :type="governance?.mcpServerEnabled ? 'success' : 'info'" size="small">
            MCP: {{ governance?.mcpServerEnabled ? `${governance.mcpToolCount} Tools` : "关闭" }}
          </el-tag>
          <el-tag :type="governance?.langchainSidecarEnabled ? 'success' : 'info'" size="small">
            LangGraph: {{ governance?.langchainSidecarEnabled ? "启用" : "关闭" }}
          </el-tag>
          <el-tag
            :type="governance?.ragSidecarEnabled ? (governance?.ragSidecarStatus?.status === 'UP' ? 'success' : 'warning') : 'info'"
            size="small"
          >
            TCM RAG: {{ governance?.ragSidecarEnabled ? (governance?.ragSidecarStatus?.retrievalMode || governance?.ragSidecarStatus?.status || "启用") : "关闭" }}
          </el-tag>
        </div>
        <div class="kpi-note">支持零侵入热开关回退</div>
      </el-card>
    </div>

    <div class="chart-grid">
      <el-card shadow="never" class="chart-card">
        <template #header>
          <div class="card-title">
            <span>各 AI 场景调用量分布</span>
            <el-tag size="small" type="info">T4-1 / T4-2 / T4-3 + 传统场景</el-tag>
          </div>
        </template>
        <div ref="scenarioChartEl" class="chart-box" />
      </el-card>

      <el-card shadow="never" class="chart-card">
        <template #header>
          <div class="card-title">
            <span>调用模式与状态占比</span>
            <el-tag size="small" type="success">Spring AI vs 确定性降级</el-tag>
          </div>
        </template>
        <div ref="modeChartEl" class="chart-box" />
      </el-card>

      <el-card shadow="never" class="chart-card">
        <template #header>
          <div class="card-title">
            <span>用药安全 DDI 规则风险分布</span>
            <el-tag size="small" type="danger">
              共 {{ ddi?.totalRuleCount ?? 0 }} 条规则 · 处方高危拦截 {{ ddi?.prescriptionReviewHighCount ?? 0 }}
            </el-tag>
          </div>
        </template>
        <div ref="ddiChartEl" class="chart-box" />
      </el-card>

      <el-card shadow="never" class="chart-card">
        <template #header>
          <div class="card-title">
            <span>Resilience4j 高可用健康度</span>
            <el-tag size="small" :type="breakerTagType(primaryBreakerState)">{{ primaryBreakerState }}</el-tag>
          </div>
        </template>
        <div ref="healthChartEl" class="chart-box" />
      </el-card>
    </div>

    <el-card shadow="never" v-loading="anomalyLoading && !demoMode" class="anomaly-card">
      <template #header>
        <div class="card-title">
          <span>医疗数据异常检测</span>
          <div class="anomaly-header-tags">
            <el-tag size="small" :type="anomalyRiskTagType(activeAnomaly?.overallRiskLevel)">
              总体风险：{{ anomalyRiskText(activeAnomaly?.overallRiskLevel) }}
            </el-tag>
            <el-tag size="small" type="info" effect="plain">异常 {{ anomalyCount }} 条</el-tag>
            <el-tag v-if="demoMode" size="small" type="warning" effect="plain">演示示例</el-tag>
          </div>
        </div>
      </template>
      <el-alert
        v-if="!demoMode && anomalyError"
        type="warning"
        show-icon
        :closable="false"
        :title="anomalyError"
      />
      <template v-else>
        <div class="anomaly-meta">
          <span>检测时间：{{ formattedAnomalyGeneratedAt }}</span>
          <span>快照为空时按低风险、零异常兜底展示</span>
        </div>
        <el-table v-if="activeAnomaly?.anomalies?.length" :data="activeAnomaly.anomalies" size="small" stripe>
          <el-table-column label="严重级别" width="110">
            <template #default="{ row }">
              <el-tag :type="anomalyRiskTagType(row.severity)" size="small" effect="light">
                {{ anomalyRiskText(row.severity) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="code" label="规则编码" min-width="170" />
          <el-table-column prop="message" label="异常说明" min-width="260" show-overflow-tooltip />
          <el-table-column prop="metric" label="指标" min-width="170" show-overflow-tooltip />
          <el-table-column prop="observedValue" label="观测值" width="110" />
          <el-table-column prop="threshold" label="阈值" width="110" />
        </el-table>
        <el-empty v-else description="当前未发现医疗数据异常，整体处于低风险状态" :image-size="56" />
      </template>
    </el-card>

    <div class="detail-grid">
      <el-card shadow="never">
        <template #header>
          <div class="card-title">
            <span>Resilience4j 熔断与限流实时状态</span>
            <el-tag size="small" type="info">Prometheus /actuator/prometheus 同步暴露</el-tag>
          </div>
        </template>
        <el-table :data="governance?.circuitBreakers || []" size="small" stripe>
          <el-table-column prop="name" label="实例名称" min-width="140" />
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <el-tag :type="breakerTagType(row.state)" size="small">{{ row.state }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="failureRate" label="失败率(%)" width="100" />
          <el-table-column prop="bufferedCalls" label="窗口调用" width="90" />
          <el-table-column prop="failedCalls" label="失败次数" width="90" />
        </el-table>
        <div class="rate-limiter-strip" v-if="governance?.rateLimiters?.length">
          <span v-for="rl in governance.rateLimiters" :key="rl.name" class="rl-pill">
            限流器 {{ rl.name }}：剩余许可 <strong>{{ rl.availablePermissions }}</strong>（等待 {{ rl.waitingThreads }}）
          </span>
        </div>
      </el-card>

      <el-card shadow="never">
        <template #header>
          <div class="card-title">
            <span>Spring AI MCP 只读工具与科室目录状态</span>
            <el-tag size="small" :type="mcpMeta?.enabled ? 'success' : 'info'">
              {{ mcpMeta?.protocol || "STREAMABLE" }} {{ mcpMeta?.endpoint || "/mcp" }}
            </el-tag>
          </div>
        </template>

        <div class="section-sub">
          <div class="sub-heading">MCP Server 注册工具（仅只读医疗查询）</div>
          <div v-if="mcpMeta?.tools?.length" class="tag-list">
            <el-tag v-for="tool in mcpMeta.tools" :key="tool.name" type="success" effect="plain">
              {{ tool.name }} · {{ tool.description }}
            </el-tag>
          </div>
          <el-empty v-else description="MCP Server 当前处于默认关闭态（设置 MCP_SERVER_ENABLED=true 即可开启）" :image-size="48" />
        </div>

        <div class="section-sub mt-12">
          <div class="sub-heading">
            在岗科室目录（{{ (deptSummary?.departments || []).filter((d) => !String(d.name || '').startsWith('已停用') && !String(d.code || '').startsWith('DEPT-ADM-')).length }} 个）
            <el-tag v-if="deptSummary && !deptSummary.catalogAvailable" size="small" type="warning">
              目录服务暂不可达，已优雅降级
            </el-tag>
          </div>
          <div v-if="deptSummary?.departments?.length" class="tag-list">
            <el-tag
              v-for="dept in deptSummary.departments.filter((d) => !String(d.name || '').startsWith('已停用') && !String(d.code || '').startsWith('DEPT-ADM-'))"
              :key="dept.id"
              type="info"
              effect="light"
            >
              {{ dept.name }} ({{ dept.code }})
            </el-tag>
          </div>
          <span v-else class="muted-text">暂无科室数据</span>
        </div>
      </el-card>
    </div>
  </div>
</template>

<style scoped>
.ai-ops-dashboard {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.dashboard-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}
.dashboard-header h2 {
  margin: 0;
  font-size: 20px;
  color: #0f172a;
}
.subtitle {
  margin: 4px 0 0;
  font-size: 13px;
  color: #64748b;
}
.header-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.snapshot-time {
  font-size: 12px;
  color: #64748b;
}
.mb-12 {
  margin-bottom: 4px;
}
.mt-12 {
  margin-top: 12px;
}
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}
.kpi-card {
  border-radius: 10px;
}
.kpi-label {
  font-size: 12px;
  color: #64748b;
}
.kpi-value {
  font-size: 26px;
  font-weight: 700;
  margin: 6px 0 4px;
  color: #0f172a;
}
.kpi-badges {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin: 8px 0 6px;
}
.kpi-note {
  font-size: 12px;
  color: #94a3b8;
}
.text-success {
  color: #059669;
}
.text-warning {
  color: #d97706;
}
.text-primary {
  color: #2563eb;
}
.chart-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

@media (max-width: 1080px) {
  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .chart-grid {
    grid-template-columns: 1fr;
  }
}
.chart-card {
  border-radius: 10px;
}
.anomaly-card {
  border-radius: 10px;
}
.anomaly-header-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  justify-content: flex-end;
}
.anomaly-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
  color: #64748b;
  font-size: 12px;
  margin-bottom: 10px;
}
.card-title {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  font-weight: 600;
  color: #1e293b;
}
.chart-box {
  width: 100%;
  height: 280px;
}
.detail-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(380px, 1fr));
  gap: 16px;
}
.rate-limiter-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
}
.rl-pill {
  font-size: 12px;
  padding: 4px 10px;
  border-radius: 999px;
  background: #f1f5f9;
  color: #334155;
}
.sub-heading {
  font-size: 13px;
  font-weight: 600;
  color: #334155;
  margin-bottom: 8px;
  display: flex;
  align-items: center;
  gap: 8px;
}
.tag-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.muted-text {
  font-size: 12px;
  color: #94a3b8;
}
</style>
