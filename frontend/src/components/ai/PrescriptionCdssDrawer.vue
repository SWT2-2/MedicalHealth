<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from "vue";
import { ElMessage } from "element-plus";
import * as echarts from "echarts/core";
import { GraphChart, RadarChart } from "echarts/charts";
import { LegendComponent, TooltipComponent } from "echarts/components";
import { CanvasRenderer } from "echarts/renderers";
import type { PrescriptionCdssResponse } from "../../types";

echarts.use([GraphChart, RadarChart, TooltipComponent, LegendComponent, CanvasRenderer]);

const props = withDefaults(defineProps<{
  modelValue: boolean
  analysis: PrescriptionCdssResponse | null
  loading?: boolean
  errorMessage?: string
  modeLabel?: string
}>(), {
  loading: false,
  errorMessage: "",
  modeLabel: "草稿实时预览"
});

const emit = defineEmits<{
  (event: "update:modelValue", value: boolean): void
  (event: "retry"): void
}>();

const activeTab = ref<"cdss" | "chrono">("cdss");
const isDrawerOpened = ref(false);
const radarRef = ref<HTMLElement | null>(null);
const graphRef = ref<HTMLElement | null>(null);
const copyFeedback = ref("");

let radarChart: echarts.ECharts | null = null;
let graphChart: echarts.ECharts | null = null;
let resizeObserver: ResizeObserver | null = null;

const WINDOW_START_MIN = 360; // 06:00
const WINDOW_END_MIN = 1410;  // 23:30
const WINDOW_SPAN = WINDOW_END_MIN - WINDOW_START_MIN;
const HOUR_TICKS = [6, 8, 10, 12, 14, 16, 18, 20, 22];

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit("update:modelValue", value)
});

const hasGraphNodes = computed(() => Boolean(props.analysis?.safetyGraph?.nodes?.length));
const schedule = computed(() => props.analysis?.chronopharmacologySchedule || null);
const hasUnassessable = computed(() => {
  if (!props.analysis) return false;
  return props.analysis.coverage.unassessableItems > 0
    || props.analysis.dimensionStatuses.some((d) => d.status === "UNASSESSABLE");
});

const totalFindingCount = computed(() => {
  const a = props.analysis;
  if (!a) return 0;
  return a.ddiFindings.length
    + a.tcmCompatibilityFindings.length
    + a.duplicateFindings.length
    + a.dosageFindings.filter((f) => f.status === "WARN" || f.status === "FAIL").length
    + a.populationFindings.filter((f) => f.status === "WARN" || f.status === "FAIL").length;
});

function riskTagType(risk?: string): "success" | "warning" | "danger" | "info" {
  const upper = String(risk || "").toUpperCase();
  if (upper === "CRITICAL" || upper === "HIGH") return "danger";
  if (upper === "MEDIUM" || upper === "INCOMPLETE") return "warning";
  if (upper === "LOW") return "info";
  return "success";
}

function riskLabel(risk?: string): string {
  const map: Record<string, string> = {
    SAFE: "安全通过",
    LOW: "低风险",
    MEDIUM: "中风险",
    HIGH: "高风险",
    CRITICAL: "极高风险 / 禁忌",
    INCOMPLETE: "部分未评估"
  };
  return map[String(risk || "").toUpperCase()] || risk || "-";
}

function statusTagType(status?: string): "success" | "warning" | "danger" | "info" {
  if (status === "FAIL") return "danger";
  if (status === "WARN") return "warning";
  if (status === "UNASSESSABLE") return "info";
  return "success";
}

function statusLabel(status?: string): string {
  const map: Record<string, string> = {
    PASS: "通过",
    WARN: "提示",
    FAIL: "拦截/告警",
    UNASSESSABLE: "未评估"
  };
  return map[String(status || "")] || status || "-";
}

function riskColor(risk?: string): string {
  const upper = String(risk || "").toUpperCase();
  if (upper === "CRITICAL") return "#dc2626";
  if (upper === "HIGH") return "#ea580c";
  if (upper === "MEDIUM") return "#d97706";
  if (upper === "LOW") return "#2563eb";
  return "#16a34a";
}

function ganttStyle(startMinute: number, endMinute: number) {
  const clampedStart = Math.max(WINDOW_START_MIN, Math.min(WINDOW_END_MIN, startMinute));
  const clampedEnd = Math.max(clampedStart + 30, Math.min(WINDOW_END_MIN, endMinute));
  const left = ((clampedStart - WINDOW_START_MIN) / WINDOW_SPAN) * 100;
  const width = Math.max(6, ((clampedEnd - clampedStart) / WINDOW_SPAN) * 100);
  return {
    left: `${left.toFixed(2)}%`,
    width: `${Math.min(width, 100 - left).toFixed(2)}%`
  };
}

function disposeCharts() {
  if (resizeObserver) {
    resizeObserver.disconnect();
    resizeObserver = null;
  }
  if (radarChart) {
    radarChart.dispose();
    radarChart = null;
  }
  if (graphChart) {
    graphChart.dispose();
    graphChart = null;
  }
}

function canInitElement(el: HTMLElement | null): el is HTMLElement {
  if (!el) return false;
  // In jsdom tests clientWidth/clientHeight can be 0 when mocked; check style visibility + bounding box
  const style = window.getComputedStyle ? window.getComputedStyle(el) : null;
  if (style && style.display === "none") return false;
  return true;
}

function ensureResizeObserver() {
  if (resizeObserver || typeof ResizeObserver === "undefined") return;
  resizeObserver = new ResizeObserver(() => {
    if (activeTab.value === "cdss") {
      radarChart?.resize();
      graphChart?.resize();
    }
  });
  if (radarRef.value) resizeObserver.observe(radarRef.value);
  if (graphRef.value) resizeObserver.observe(graphRef.value);
}

function renderCharts() {
  if (!isDrawerOpened.value || activeTab.value !== "cdss" || !props.analysis) {
    return;
  }
  const analysis = props.analysis;

  // 1. 5-Dimension Safety Radar Chart
  if (canInitElement(radarRef.value)) {
    if (!radarChart) {
      radarChart = echarts.init(radarRef.value);
    }
    const r = analysis.radarScores;
    const rawValues = [r.interaction, r.duplicate, r.dosage, r.population, r.tcmCompatibility];
    const indicators = [
      { name: r.interaction == null ? "相互作用(未评估)" : "相互作用", max: 100 },
      { name: r.duplicate == null ? "重复用药(未评估)" : "重复用药", max: 100 },
      { name: r.dosage == null ? "剂量疗程(未评估)" : "剂量疗程", max: 100 },
      { name: r.population == null ? "人群过敏(未评估)" : "人群过敏", max: 100 },
      { name: r.tcmCompatibility == null ? "中药配伍(未评估)" : "中药配伍", max: 100 }
    ];
    radarChart.setOption({
      animation: false,
      tooltip: { trigger: "item" },
      radar: {
        indicator: indicators,
        radius: "62%",
        splitNumber: 4
      },
      series: [
        {
          type: "radar",
          data: [
            {
              value: rawValues.map((v) => (v == null ? 0 : v)),
              name: "5 维合理用药评分",
              areaStyle: { color: "rgba(37, 99, 235, 0.18)" },
              lineStyle: { color: "#2563eb", width: 2 },
              itemStyle: { color: "#1d4ed8" }
            }
          ]
        }
      ]
    }, true);
    radarChart.resize();
  }

  // 2. Fixed-Coordinate Safety Relationship Graph (layout: 'none', animation: false)
  if (hasGraphNodes.value && canInitElement(graphRef.value)) {
    if (!graphChart) {
      graphChart = echarts.init(graphRef.value);
    }
    const g = analysis.safetyGraph;
    graphChart.setOption({
      animation: false,
      tooltip: {
        trigger: "item",
        formatter: (params: any) => {
          if (params.dataType === "edge") {
            return `${params.data.source} → ${params.data.target}<br/>风险：${params.data.value || "-"}`;
          }
          return `${params.data.name}（${riskLabel(params.data.riskLevel)}）`;
        }
      },
      series: [
        {
          type: "graph",
          layout: "none",
          animation: false,
          roam: false,
          edgeSymbol: ["none", "arrow"],
          edgeSymbolSize: [4, 8],
          label: { show: true, position: "bottom", fontSize: 12, color: "#1e293b" },
          edgeLabel: { show: true, fontSize: 11, formatter: "{c}", color: "#475569" },
          data: g.nodes.map((node) => ({
            id: node.id,
            name: node.name,
            x: node.x,
            y: node.y,
            symbolSize: node.symbolSize || 34,
            riskLevel: node.riskLevel,
            itemStyle: {
              color: node.type === "DRUG" ? "#0f766e" : riskColor(node.riskLevel),
              borderColor: "#ffffff",
              borderWidth: 2
            }
          })),
          links: g.links.map((link) => ({
            source: link.source,
            target: link.target,
            value: link.label,
            lineStyle: {
              color: riskColor(link.riskLevel),
              width: link.riskLevel === "CRITICAL" || link.riskLevel === "HIGH" ? 3 : 2,
              curveness: 0.08
            }
          }))
        }
      ]
    }, true);
    graphChart.resize();
  }

  ensureResizeObserver();
}

async function handleOpened() {
  isDrawerOpened.value = true;
  await nextTick();
  renderCharts();
}

function handleClosed() {
  isDrawerOpened.value = false;
  activeTab.value = "cdss";
  copyFeedback.value = "";
  disposeCharts();
}

watch(() => props.analysis, async () => {
  await nextTick();
  if (isDrawerOpened.value && activeTab.value === "cdss") {
    renderCharts();
  }
});

watch(activeTab, async (tab) => {
  if (tab === "cdss" && isDrawerOpened.value) {
    await nextTick();
    renderCharts();
  }
});

async function copyPatientSchedule() {
  const text = schedule.value?.patientSummaryText || "";
  if (!text) {
    copyFeedback.value = "暂无可复制的服药时间表";
    return;
  }
  try {
    if (navigator.clipboard && typeof navigator.clipboard.writeText === "function") {
      await navigator.clipboard.writeText(text);
      copyFeedback.value = "已复制《患者 24 小时服药时间表》";
      ElMessage.success(copyFeedback.value);
      return;
    }
  } catch {
    // fall through to textarea fallback
  }
  const textarea = document.createElement("textarea");
  textarea.value = text;
  textarea.setAttribute("readonly", "readonly");
  textarea.style.position = "fixed";
  textarea.style.opacity = "0";
  document.body.appendChild(textarea);
  textarea.select();
  let ok = false;
  try {
    ok = typeof document.execCommand === "function" && document.execCommand("copy");
  } finally {
    document.body.removeChild(textarea);
  }
  if (ok) {
    copyFeedback.value = "已复制《患者 24 小时服药时间表》";
    ElMessage.success(copyFeedback.value);
  } else {
    copyFeedback.value = "当前环境不支持自动复制，请手动全选复制时间表";
    ElMessage.warning(copyFeedback.value);
  }
}

onBeforeUnmount(() => {
  disposeCharts();
});
</script>

<template>
  <el-drawer
    v-model="visible"
    size="72%"
    :title="`合理用药 CDSS 与 24h 择时用药引擎 · ${modeLabel}`"
    destroy-on-close
    @opened="handleOpened"
    @closed="handleClosed"
  >
    <div v-loading="loading" class="cdss-drawer-body">
      <el-alert
        v-if="errorMessage"
        type="error"
        show-icon
        :closable="false"
        :title="errorMessage"
        class="mb-12"
      >
        <template #default>
          <el-button size="small" type="primary" plain @click="emit('retry')">重新校验</el-button>
        </template>
      </el-alert>

      <el-empty v-if="!loading && !analysis && !errorMessage" description="暂无 CDSS 分析结果" />

      <template v-if="analysis">
        <div class="cdss-header-bar">
          <div class="cdss-badges">
            <el-tag :type="riskTagType(analysis.overallRiskLevel)" size="large" effect="dark">
              综合结论：{{ riskLabel(analysis.overallRiskLevel) }}
            </el-tag>
            <el-tag type="info" size="large">综合评分 {{ analysis.overallScore }} / 100</el-tag>
            <el-tag type="info">目录命中 {{ analysis.coverage.catalogMatchedItems }}/{{ analysis.coverage.totalItems }}</el-tag>
            <el-tag type="info">可排程 {{ analysis.coverage.scheduledItems }} 项</el-tag>
            <el-tag v-if="analysis.coverage.unassessableItems > 0" type="warning">
              未评估 {{ analysis.coverage.unassessableItems }} 项
            </el-tag>
          </div>
          <div class="cdss-meta">
            <span>规则库 {{ analysis.ruleVersion }}</span>
            <span>·</span>
            <span>目录 {{ analysis.catalogVersion }}</span>
            <span>·</span>
            <span>0 Token 确定性引擎</span>
          </div>
        </div>

        <el-alert
          type="info"
          :closable="false"
          show-icon
          class="mb-12"
          title="临床辅助声明（Advisory Only）：不替代 AI 审方与执业医师/药师最终确认"
          :description="analysis.disclaimer"
        />

        <el-alert
          v-if="hasUnassessable"
          type="warning"
          :closable="false"
          show-icon
          class="mb-12"
          title="部分维度或药品未评估（UNASSESSABLE），当前结论不完整"
          :description="analysis.limitations.join(' ')"
        />

        <el-tabs v-model="activeTab" class="cdss-tabs">
          <el-tab-pane :label="`合理用药 5 维审查 (${totalFindingCount})`" name="cdss">
            <div class="cdss-dim-grid mb-12">
              <div
                v-for="dim in analysis.dimensionStatuses"
                :key="dim.dimension"
                class="cdss-dim-card"
              >
                <div class="cdss-dim-top">
                  <strong>{{ dim.title }}</strong>
                  <el-tag :type="statusTagType(dim.status)" size="small">{{ statusLabel(dim.status) }}</el-tag>
                </div>
                <p class="cdss-dim-msg">{{ dim.message }}</p>
              </div>
            </div>

            <div class="cdss-chart-grid mb-12">
              <div class="cdss-chart-card">
                <h3 class="chart-title">5 维合理用药安全雷达（未评估维度不计满分）</h3>
                <div ref="radarRef" class="cdss-radar-chart" />
              </div>
              <div class="cdss-chart-card">
                <h3 class="chart-title">处方安全关系图（固定分层确定性拓扑）</h3>
                <div v-if="hasGraphNodes" ref="graphRef" class="cdss-graph-chart" />
                <el-empty v-else description="暂无关系图节点" />
              </div>
            </div>

            <div class="cdss-findings-section">
              <el-alert
                v-if="totalFindingCount === 0 && !hasUnassessable"
                type="success"
                show-icon
                :closable="false"
                title="5 维合理用药确定性校验全部通过，未检出配伍禁忌、重复用药或超量告警"
                class="mb-12"
              />

              <template v-if="analysis.tcmCompatibilityFindings.length">
                <h4 class="finding-group-title">中药十八反 / 十九畏配伍禁忌</h4>
                <el-alert
                  v-for="(item, idx) in analysis.tcmCompatibilityFindings"
                  :key="`tcm-${idx}`"
                  type="error"
                  show-icon
                  :closable="false"
                  class="mb-8"
                  :title="`[${item.ruleCode} · ${item.incompatibilityType}] ${item.herbA} × ${item.herbB}`"
                  :description="`${item.warningMessage} 建议：${item.clinicalAdvice}`"
                />
              </template>

              <template v-if="analysis.ddiFindings.length">
                <h4 class="finding-group-title">西药 / 中西药相互作用（DDI）</h4>
                <el-alert
                  v-for="(item, idx) in analysis.ddiFindings"
                  :key="`ddi-${idx}`"
                  :type="['CRITICAL', 'HIGH'].includes(item.riskLevel) ? 'error' : 'warning'"
                  show-icon
                  :closable="false"
                  class="mb-8"
                  :title="`[${item.ruleCode} · ${riskLabel(item.riskLevel)}] ${item.drugA} × ${item.drugB}${item.separationMinutes ? `（建议间隔 ≥${item.separationMinutes} 分钟）` : ''}`"
                  :description="`${item.warningMessage} 建议：${item.clinicalAdvice}`"
                />
              </template>

              <template v-if="analysis.duplicateFindings.length">
                <h4 class="finding-group-title">同类 / 同成分重复用药</h4>
                <el-alert
                  v-for="(item, idx) in analysis.duplicateFindings"
                  :key="`dup-${idx}`"
                  type="error"
                  show-icon
                  :closable="false"
                  class="mb-8"
                  :title="`[${item.ruleCode}] ${item.drugA} × ${item.drugB}（重复成分：${item.ingredient}）`"
                  :description="`${item.warningMessage} 建议：${item.clinicalAdvice}`"
                />
              </template>

              <template v-if="analysis.populationFindings.length">
                <h4 class="finding-group-title">特殊人群与过敏交叉校验</h4>
                <el-alert
                  v-for="(item, idx) in analysis.populationFindings"
                  :key="`pop-${idx}`"
                  :type="item.status === 'FAIL' ? 'error' : (item.status === 'WARN' ? 'warning' : 'info')"
                  show-icon
                  :closable="false"
                  class="mb-8"
                  :title="`[${statusLabel(item.status)}] ${item.drugName} · ${item.message}`"
                  :description="item.clinicalAdvice"
                />
              </template>

              <template v-if="analysis.dosageFindings.length">
                <h4 class="finding-group-title">双轨日剂量与疗程核验</h4>
                <el-table :data="analysis.dosageFindings" size="small" border>
                  <el-table-column prop="drugName" label="药品" min-width="140" />
                  <el-table-column prop="dosageText" label="单次剂量" width="100" />
                  <el-table-column prop="frequencyText" label="频次" width="140" />
                  <el-table-column label="换算日剂量" width="110">
                    <template #default="{ row }">{{ row.parsedDailyDose || "未评估" }}</template>
                  </el-table-column>
                  <el-table-column label="状态" width="96">
                    <template #default="{ row }">
                      <el-tag :type="statusTagType(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column prop="message" label="核验说明" min-width="220" show-overflow-tooltip />
                </el-table>
              </template>
            </div>
          </el-tab-pane>

          <el-tab-pane label="24h 择时服药时间轴" name="chrono">
            <template v-if="schedule">
              <div class="chrono-toolbar mb-12">
                <el-tag :type="schedule.scheduleStatus === 'RESOLVED' ? 'success' : 'danger'" effect="dark">
                  排程状态：{{ schedule.scheduleStatus === "RESOLVED" ? "已生成无冲突 24h 时间轴" : "存在未解决间隔冲突（UNRESOLVED）" }}
                </el-tag>
                <el-button type="primary" plain size="small" @click="copyPatientSchedule">
                  复制《患者 24 小时服药时间表》
                </el-button>
                <span v-if="copyFeedback" class="copy-feedback">{{ copyFeedback }}</span>
              </div>

              <el-alert
                v-for="(conflict, idx) in schedule.unresolvedConflicts"
                :key="`unres-${idx}`"
                type="error"
                show-icon
                :closable="false"
                class="mb-8"
                :title="`无法在当日完成自动错峰：${conflict.drugA} × ${conflict.drugB}（需 ≥${conflict.separationMinutes} 分钟）`"
                :description="conflict.message"
              />

              <el-alert
                v-for="(alert, idx) in schedule.staggerAlerts"
                :key="`stag-${idx}`"
                type="warning"
                show-icon
                :closable="false"
                class="mb-8"
                :title="`自动错峰提醒（≥${alert.separationMinutes} 分钟）：${alert.drugA} × ${alert.drugB}`"
                :description="alert.message"
              />

              <div v-if="schedule.ganttItems.length" class="gantt-board mb-12">
                <div class="gantt-axis">
                  <span v-for="hour in HOUR_TICKS" :key="hour" class="gantt-tick">
                    {{ String(hour).padStart(2, "0") }}:00
                  </span>
                </div>
                <div
                  v-for="item in schedule.ganttItems"
                  :key="item.id"
                  class="gantt-row"
                >
                  <div class="gantt-drug-label" :title="item.drugName">{{ item.drugName }}</div>
                  <div class="gantt-track">
                    <div
                      class="gantt-bar"
                      :style="{
                        ...ganttStyle(item.startMinute, item.endMinute),
                        backgroundColor: riskColor(item.riskLevel)
                      }"
                      :title="`${item.timeLabel} ${item.drugName} ${item.note || ''}`"
                    >
                      {{ item.timeLabel }}
                    </div>
                  </div>
                </div>
              </div>
              <el-empty v-else description="当前处方暂无可排入固定 24h 时段的口服药品" />

              <div v-if="schedule.timelineSlots.length" class="slot-cards mb-12">
                <div
                  v-for="slot in schedule.timelineSlots"
                  :key="`${slot.minuteOfDay}-${slot.displayTime}`"
                  class="slot-card"
                >
                  <div class="slot-card-header">
                    <span class="slot-time">{{ slot.displayTime }}</span>
                    <el-tag size="small" type="info">{{ slot.slotLabel }}</el-tag>
                  </div>
                  <ul class="slot-list">
                    <li v-for="(entry, idx) in slot.items" :key="idx">
                      <strong>{{ entry.drugName }}</strong>
                      <span v-if="entry.dosage"> · {{ entry.dosage }}</span>
                      <span v-if="entry.usageMethod">（{{ entry.usageMethod }}）</span>
                      <div v-if="entry.note" class="slot-note">{{ entry.note }}</div>
                    </li>
                  </ul>
                </div>
              </div>

              <div v-if="schedule.unscheduledItems.length" class="unscheduled-box">
                <h4 class="finding-group-title">按需 / 外用 / 特殊给药说明（未排入固定时段）</h4>
                <el-alert
                  v-for="(item, idx) in schedule.unscheduledItems"
                  :key="`unsch-${idx}`"
                  type="info"
                  show-icon
                  :closable="false"
                  class="mb-8"
                  :title="`${item.drugName}${item.dosage ? ` · ${item.dosage}` : ''}${item.frequency ? `（${item.frequency}）` : ''}`"
                  :description="item.reason"
                />
              </div>
            </template>
          </el-tab-pane>
        </el-tabs>
      </template>
    </div>
  </el-drawer>
</template>

<style scoped>
.cdss-drawer-body {
  padding: 4px 2px 16px;
}

.mb-12 {
  margin-bottom: 12px;
}

.mb-8 {
  margin-bottom: 8px;
}

.cdss-header-bar {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.cdss-badges {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.cdss-meta {
  display: flex;
  gap: 6px;
  font-size: 12px;
  color: #64748b;
}

.cdss-dim-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  gap: 10px;
}

.cdss-dim-card {
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 10px 12px;
  background: #f8fafc;
}

.cdss-dim-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
}

.cdss-dim-msg {
  margin: 0;
  font-size: 12px;
  color: #475569;
  line-height: 1.45;
}

.cdss-chart-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: 12px;
}

.cdss-chart-card {
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 12px;
  background: #ffffff;
}

.chart-title {
  margin: 0 0 8px;
  font-size: 14px;
  color: #0f172a;
}

.cdss-radar-chart,
.cdss-graph-chart {
  width: 100%;
  height: 300px;
}

.finding-group-title {
  margin: 12px 0 8px;
  font-size: 14px;
  font-weight: 600;
  color: #0f172a;
}

.chrono-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

.copy-feedback {
  font-size: 12px;
  color: #0f766e;
}

.gantt-board {
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 12px;
  background: #ffffff;
}

.gantt-axis {
  display: flex;
  justify-content: space-between;
  padding-left: 150px;
  margin-bottom: 8px;
  font-size: 11px;
  color: #64748b;
  border-bottom: 1px dashed #cbd5e1;
  padding-bottom: 4px;
}

.gantt-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 0;
  border-bottom: 1px solid #f1f5f9;
}

.gantt-drug-label {
  width: 140px;
  flex-shrink: 0;
  font-size: 13px;
  font-weight: 500;
  color: #1e293b;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.gantt-track {
  position: relative;
  flex: 1;
  height: 26px;
  background: #f8fafc;
  border-radius: 6px;
}

.gantt-bar {
  position: absolute;
  top: 2px;
  height: 22px;
  line-height: 22px;
  padding: 0 6px;
  border-radius: 5px;
  color: #ffffff;
  font-size: 11px;
  font-weight: 600;
  text-align: center;
  white-space: nowrap;
}

.slot-cards {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(240px, 1fr));
  gap: 10px;
}

.slot-card {
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 10px 12px;
  background: #f8fafc;
}

.slot-card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}

.slot-time {
  font-size: 16px;
  font-weight: 700;
  color: #0f172a;
}

.slot-list {
  margin: 0;
  padding-left: 16px;
  font-size: 13px;
  color: #1e293b;
}

.slot-note {
  font-size: 12px;
  color: #b45309;
  margin-top: 2px;
}
</style>
