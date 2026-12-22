<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from "vue";
import { ElMessage } from "element-plus";
import * as echarts from "echarts/core";
import { GraphChart } from "echarts/charts";
import { LegendComponent, TooltipComponent } from "echarts/components";
import { CanvasRenderer } from "echarts/renderers";
import type { ClinicalGraphNode, MedicalRecordClinicalGraph } from "../../api/services";

echarts.use([GraphChart, TooltipComponent, LegendComponent, CanvasRenderer]);

const props = withDefaults(defineProps<{
  modelValue: boolean
  graph: MedicalRecordClinicalGraph | null
  loading?: boolean
  error?: string
}>(), {
  loading: false,
  error: ""
});

const emit = defineEmits<{
  (event: "update:modelValue", value: boolean): void
}>();

const FIELD_LABELS: Record<string, string> = {
  chiefComplaint: "主诉",
  presentIllness: "现病史",
  pastHistory: "既往史",
  physicalExam: "体格检查",
  auxiliaryExamSummary: "辅助检查",
  treatmentSummary: "处置摘要",
  diagnosis: "诊断",
  treatmentAdvice: "治疗意见"
};

const TYPE_COLUMN: Record<string, number> = {
  SYMPTOM: 0,
  FINDING: 1,
  DIAGNOSIS: 2,
  DIFFERENTIAL: 2,
  ICD10: 3,
  ADVICE: 4
};

const NODE_COLORS: Record<string, string> = {
  SYMPTOM: "#3b82f6",
  FINDING: "#14b8a6",
  DIAGNOSIS: "#6366f1",
  DIFFERENTIAL: "#8b5cf6",
  ICD10: "#f59e0b",
  ADVICE: "#22c55e"
};

const TYPE_LABELS: Record<string, string> = {
  SYMPTOM: "症状",
  FINDING: "体征/检查",
  DIAGNOSIS: "医生诊断",
  DIFFERENTIAL: "不确定诊断",
  ICD10: "ICD-10 候选",
  ADVICE: "诊疗建议"
};

const CONSISTENCY_LABELS: Record<string, string> = {
  CONSISTENT: "一致",
  ATTENTION: "需关注",
  INCONSISTENT: "存在矛盾",
  INSUFFICIENT: "信息不足"
};

const CONFIDENCE_LABELS: Record<string, string> = {
  HIGH: "高可信",
  MEDIUM: "中可信",
  LOW: "低可信"
};

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit("update:modelValue", value)
});

const chartEl = ref<HTMLElement | null>(null);
const isDrawerOpened = ref(false);
const selectedNodeId = ref("");
const copyFeedback = ref("");
let chart: ReturnType<typeof echarts.init> | null = null;
let resizeObserver: ResizeObserver | null = null;

const hasGraph = computed(() => (props.graph?.nodes?.length ?? 0) > 0);
const candidates = computed(() => props.graph?.icdCandidates ?? []);
const conflicts = computed(() => props.graph?.conflicts ?? []);
const missingFields = computed(() => props.graph?.missingFields ?? []);
const summary = computed(() => props.graph?.summary ?? null);
const selectedNode = computed<ClinicalGraphNode | null>(() => {
  if (!selectedNodeId.value) return null;
  return props.graph?.nodes?.find((node) => node.id === selectedNodeId.value) ?? null;
});
const sourceLabel = computed(() => {
  if (props.graph?.source === "SAVED_RECORD") return "已保存病历";
  if (props.graph?.source === "DRAFT_PREVIEW") return "草稿实时预览";
  return props.graph?.source || "";
});

function fieldLabel(field: string) {
  return FIELD_LABELS[field] ?? field;
}

function nodeTypeLabel(type: string) {
  return TYPE_LABELS[type] ?? type;
}

function consistencyLabel(level: string | null) {
  if (!level) return "—";
  return CONSISTENCY_LABELS[level] ?? level;
}

function confidenceLabel(confidence: string) {
  return CONFIDENCE_LABELS[confidence] ?? confidence;
}

function escapeHtml(value: unknown) {
  return String(value ?? "").replace(/[&<>"']/g, (character) => {
    if (character === "&") return "&amp;";
    if (character === "<") return "&lt;";
    if (character === ">") return "&gt;";
    if (character === '"') return "&quot;";
    return "&#39;";
  });
}

function buildOption(graph: MedicalRecordClinicalGraph) {
  const columnRows = [0, 0, 0, 0, 0];
  const data = graph.nodes.map((node) => {
    const column = TYPE_COLUMN[node.type] ?? 2;
    const row = columnRows[column] ?? 0;
    columnRows[column] = row + 1;
    return {
      id: node.id,
      name: node.name,
      displayName: node.shortLabel || node.name,
      x: 90 + column * 250,
      y: 80 + row * 92,
      symbolSize: node.type === "ICD10" ? 42 : 36,
      meta: node,
      itemStyle: {
        color: NODE_COLORS[node.type] ?? "#64748b",
        opacity: node.negated ? 0.45 : 1,
        borderColor: node.uncertain ? "#ef4444" : "#ffffff",
        borderWidth: node.uncertain ? 2 : 1
      },
      label: {
        show: true,
        formatter: node.shortLabel || node.name,
        color: "#1f2937",
        fontSize: 11
      }
    };
  });
  const links = graph.edges.map((edge) => ({
    source: edge.source,
    target: edge.target,
    value: edge.label,
    conflict: edge.conflict,
    edgeType: edge.type,
    lineStyle: {
      color: edge.conflict ? "#ef4444" : "#94a3b8",
      type: edge.conflict ? "dashed" : "solid",
      width: edge.conflict ? 2.4 : 1.4,
      opacity: 0.9
    },
    label: {
      show: edge.conflict,
      formatter: edge.label,
      fontSize: 10,
      color: "#64748b"
    }
  }));
  return {
    animation: false,
    tooltip: {
      trigger: "item",
      confine: true,
      formatter: (params: any) => tooltipContent(params)
    },
    legend: {
      show: false,
      data: ["症状", "体征/检查", "医生诊断", "ICD-10 候选", "诊疗建议"]
    },
    series: [
      {
        type: "graph",
        layout: "none",
        animation: false,
        roam: true,
        draggable: false,
        labelLayout: { hideOverlap: true },
        edgeSymbol: ["none", "arrow"],
        edgeSymbolSize: 6,
        data,
        links,
        emphasis: { focus: "adjacency", lineStyle: { width: 2.2 } },
        lineStyle: { color: "#94a3b8", width: 1.4, curveness: 0.12 }
      }
    ]
  };
}

function tooltipContent(params: any) {
  const meta = params?.data?.meta as ClinicalGraphNode | undefined;
  if (meta) {
    const tags = [
      nodeTypeLabel(meta.type),
      fieldLabel(meta.sourceField),
      meta.negated ? "否定" : "",
      meta.uncertain ? "不确定" : ""
    ].filter(Boolean).map(escapeHtml).join(" · ");
    return `<div class="clinical-graph-tooltip"><strong>${escapeHtml(meta.name)}</strong>`
      + `<div>${tags}</div><div>${escapeHtml(meta.evidenceSnippet)}</div></div>`;
  }
  if (params?.data?.target) {
    return `<strong>${escapeHtml(params.data.value || params.data.edgeType || "")}</strong>`;
  }
  return "";
}

function handleChartClick(params: any) {
  const id = params?.data?.id;
  if (typeof id === "string") {
    selectedNodeId.value = id;
  }
}

function bindResizeObserver(container: HTMLElement) {
  if (typeof ResizeObserver === "undefined") return;
  if (resizeObserver) {
    resizeObserver.disconnect();
  }
  resizeObserver = new ResizeObserver(() => {
    chart?.resize();
  });
  resizeObserver.observe(container);
}

function disposeGraph() {
  if (resizeObserver) {
    resizeObserver.disconnect();
    resizeObserver = null;
  }
  if (chart) {
    chart.dispose();
    chart = null;
  }
}

async function renderGraph() {
  await nextTick();
  if (!props.modelValue || !isDrawerOpened.value) return;
  const graph = props.graph;
  if (!graph || !Array.isArray(graph.nodes) || graph.nodes.length === 0) {
    disposeGraph();
    return;
  }
  const container = chartEl.value;
  if (!container) return;
  let instance = chart;
  if (!instance) {
    instance = echarts.init(container);
    instance.on("click", handleChartClick);
    chart = instance;
  }
  instance.setOption(buildOption(graph), true);
  bindResizeObserver(container);
  if (selectedNodeId.value && !graph.nodes.some((node) => node.id === selectedNodeId.value)) {
    selectedNodeId.value = "";
  }
}

function handleOpened() {
  isDrawerOpened.value = true;
  void renderGraph();
}

function handleClosed() {
  isDrawerOpened.value = false;
  disposeGraph();
}

async function copyCode(code: string) {
  try {
    const clipboard = typeof navigator !== "undefined" ? navigator.clipboard : undefined;
    if (clipboard?.writeText) {
      await clipboard.writeText(code);
      copyFeedback.value = `已复制候选编码 ${code}`;
      ElMessage.success(copyFeedback.value);
      return;
    }
  } catch {
    copyFeedback.value = "剪贴板不可用，尝试兼容复制";
  }
  try {
    const textarea = document.createElement("textarea");
    textarea.value = code;
    textarea.setAttribute("readonly", "true");
    textarea.style.position = "fixed";
    textarea.style.opacity = "0";
    document.body.appendChild(textarea);
    textarea.select();
    const copied = document.execCommand?.("copy");
    document.body.removeChild(textarea);
    if (copied) {
      copyFeedback.value = `已复制候选编码 ${code}`;
      ElMessage.success(copyFeedback.value);
    } else {
      copyFeedback.value = `请手动复制候选编码 ${code}`;
      ElMessage.warning(copyFeedback.value);
    }
  } catch {
    copyFeedback.value = `请手动复制候选编码 ${code}`;
    ElMessage.warning(copyFeedback.value);
  }
}

watch(() => props.graph, () => {
  if (props.modelValue && isDrawerOpened.value) {
    void renderGraph();
  }
});

watch(() => props.modelValue, (open) => {
  if (!open) {
    disposeGraph();
  }
});

onBeforeUnmount(disposeGraph);
</script>

<template>
  <el-drawer
    v-model="visible"
    class="clinical-graph-drawer"
    title="临床推理图谱 & ICD-10"
    size="88%"
    append-to-body
    @opened="handleOpened"
    @closed="handleClosed"
  >
    <div class="clinical-graph-body">
      <div class="clinical-graph-header">
        <div class="clinical-graph-title-row">
          <strong>临床推理图谱 & ICD-10 候选编码</strong>
          <el-tag v-if="props.graph" size="small" type="info">{{ sourceLabel }}</el-tag>
          <el-tag v-if="props.graph" size="small" type="info">{{ props.graph.catalogVersion }}</el-tag>
          <el-tag v-if="props.graph" size="small" type="info">{{ props.graph.engine }}</el-tag>
        </div>
        <p class="clinical-graph-notice">
          确定性规则引擎生成 · 候选编码 · 需医生确认，不自动写入病历
        </p>
      </div>

      <el-alert
        v-if="props.error"
        class="graph-alert"
        type="error"
        :closable="false"
        :title="props.error"
      />

      <div v-if="props.loading" class="graph-loading">正在构建临床推理图谱…</div>

      <template v-else-if="props.graph">
        <div v-if="summary" class="graph-kpi-grid">
          <div class="graph-kpi">
            <span>一致性评分</span>
            <strong>{{ summary.consistencyScore ?? "—" }}</strong>
            <em>{{ consistencyLabel(summary.consistencyLevel) }}</em>
          </div>
          <div class="graph-kpi">
            <span>ICD-10 候选</span>
            <strong>{{ summary.icdCandidateCount }}</strong>
            <em>需医生确认</em>
          </div>
          <div class="graph-kpi">
            <span>图谱节点</span>
            <strong>{{ summary.nodeCount }}</strong>
            <em>仅只读展示</em>
          </div>
          <div class="graph-kpi">
            <span>证据关系</span>
            <strong>{{ summary.edgeCount }}</strong>
            <em>支持 / 编码 / 建议</em>
          </div>
          <div class="graph-kpi">
            <span>逻辑冲突</span>
            <strong>{{ summary.conflictCount ?? "—" }}</strong>
            <em>高优先级矛盾</em>
          </div>
          <div class="graph-kpi">
            <span>待核实项</span>
            <strong>{{ summary.warningCount ?? "—" }}</strong>
            <em>建议医生复核</em>
          </div>
        </div>

        <div v-if="missingFields.length" class="missing-fields">
          <span>缺失字段：</span>
          <el-tag v-for="field in missingFields" :key="field" size="small" type="info">
            {{ fieldLabel(field) }}
          </el-tag>
        </div>

        <section class="graph-section">
          <div class="graph-section-head">
            <h4>ICD-10 候选编码</h4>
            <span class="candidate-warning">候选编码 · 需医生确认，不自动写入病历</span>
          </div>
          <div v-if="candidates.length" class="candidate-list">
            <article v-for="candidate in candidates" :key="candidate.code" class="candidate-card">
              <div class="candidate-head">
                <el-tag type="warning" effect="dark">{{ candidate.code }}</el-tag>
                <strong>{{ candidate.name }}</strong>
                <el-tag v-if="candidate.primary" type="success" size="small">主诊断候选</el-tag>
                <el-tag v-else type="info" size="small">次诊断候选</el-tag>
                <el-tag v-if="candidate.uncertain" type="warning" size="small">不确定</el-tag>
                <el-tag type="info" size="small">{{ candidate.category }}</el-tag>
                <span class="candidate-score">
                  评分 {{ candidate.score }} · {{ confidenceLabel(candidate.confidence) }}
                </span>
              </div>
              <p class="candidate-terms">
                命中词：{{ candidate.matchedTerms?.join("、") || "—" }}
              </p>
              <p class="candidate-terms">
                来源字段：{{ (candidate.sourceFields || []).map(fieldLabel).join("、") || "—" }}
              </p>
              <p v-if="candidate.differentialDiagnoses?.length" class="candidate-diff">
                鉴别提示：{{ candidate.differentialDiagnoses.join("、") }}
              </p>
              <el-button class="candidate-copy" size="small" @click="copyCode(candidate.code)">
                复制编码 {{ candidate.code }}
              </el-button>
            </article>
          </div>
          <el-empty v-else :image-size="60" description="未命中内置高频词典，未生成候选编码" />
        </section>

        <section v-if="conflicts.length" class="graph-section">
          <div class="graph-section-head">
            <h4>逻辑一致性与冲突清单</h4>
          </div>
          <div class="conflict-list">
            <article
              v-for="conflict in conflicts"
              :key="conflict.code"
              class="conflict-card"
              :class="{ 'is-high': conflict.severity === 'HIGH' }"
            >
              <div class="conflict-head">
                <el-tag :type="conflict.severity === 'HIGH' ? 'danger' : 'warning'" size="small">
                  {{ conflict.severity === "HIGH" ? "冲突" : "待核实" }}
                </el-tag>
                <strong>{{ conflict.title }}</strong>
              </div>
              <p>{{ conflict.detail }}</p>
              <span class="conflict-fields">
                涉及字段：{{ conflict.involvedFields.map(fieldLabel).join("、") }}
              </span>
            </article>
          </div>
        </section>

        <section class="graph-section">
          <div class="graph-section-head">
            <h4>临床推理图谱</h4>
            <span class="graph-hint">固定分层布局 · 点击节点查看证据摘录</span>
          </div>
          <div class="graph-visual-layout">
            <template v-if="hasGraph">
              <div class="graph-canvas-wrap">
                <div ref="chartEl" class="graph-chart" />
                <div class="graph-legend-row">
                  <span><i class="dot symptom" />症状</span>
                  <span><i class="dot finding" />体征/检查</span>
                  <span><i class="dot diagnosis" />医生诊断</span>
                  <span><i class="dot icd" />ICD-10 候选</span>
                  <span><i class="dot advice" />诊疗建议</span>
                  <span><i class="dot conflict" />矛盾关系</span>
                </div>
              </div>
              <aside class="graph-side-panel">
                <div v-if="selectedNode" class="evidence-card is-active">
                  <span class="evidence-type">{{ nodeTypeLabel(selectedNode.type) }}</span>
                  <strong>{{ selectedNode.name }}</strong>
                  <p>来源字段：{{ fieldLabel(selectedNode.sourceField) }}</p>
                  <p>证据摘录：{{ selectedNode.evidenceSnippet }}</p>
                  <div class="tag-row">
                    <el-tag v-if="selectedNode.negated" type="warning" size="small">否定表述</el-tag>
                    <el-tag v-if="selectedNode.uncertain" type="danger" size="small">不确定</el-tag>
                  </div>
                </div>
                <div v-else class="evidence-card">
                  <span class="evidence-type">证据卡片</span>
                  <strong>点击图中节点查看证据</strong>
                  <p>图谱仅展示确定性抽取结果，诊断与候选编码均来自医生诊断原文。</p>
                </div>
                <div v-if="copyFeedback" class="copy-feedback">{{ copyFeedback }}</div>
              </aside>
            </template>
            <el-empty
              v-else
              description="当前病历暂无可抽取的临床实体，请补充主诉、现病史、诊断或治疗建议"
            />
          </div>
        </section>
      </template>

      <el-empty
        v-else-if="!props.loading && !props.error"
        description="暂无临床推理图谱数据，请先打开或填写病历"
      />
    </div>
  </el-drawer>
</template>

<style scoped>
.clinical-graph-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.clinical-graph-header {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.clinical-graph-title-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  font-size: 16px;
  color: #1f2937;
}

.clinical-graph-notice {
  margin: 0;
  font-size: 13px;
  color: #b45309;
  font-weight: 600;
}

.graph-loading {
  padding: 28px 0;
  text-align: center;
  color: #64748b;
  font-size: 14px;
}

.graph-kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(130px, 1fr));
  gap: 10px;
}

.graph-kpi {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 14px;
  border: 1px solid #e5e7eb;
  border-radius: 12px;
  background: #f8fafc;
}

.graph-kpi span {
  font-size: 12px;
  color: #64748b;
}

.graph-kpi strong {
  font-size: 22px;
  color: #0f172a;
  line-height: 1.2;
}

.graph-kpi em {
  font-style: normal;
  font-size: 12px;
  color: #475569;
}

.missing-fields {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: #475569;
}

.graph-section {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-top: 4px;
}

.graph-section-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.graph-section-head h4 {
  margin: 0;
  font-size: 15px;
  color: #1f2937;
}

.candidate-warning {
  font-size: 12px;
  font-weight: 700;
  color: #b45309;
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 999px;
  padding: 3px 10px;
}

.candidate-list,
.conflict-list {
  display: grid;
  gap: 10px;
}

.candidate-card,
.conflict-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px 14px;
  border: 1px solid #e5e7eb;
  border-radius: 12px;
  background: #ffffff;
}

.candidate-head,
.conflict-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.candidate-score {
  margin-left: auto;
  font-size: 12px;
  color: #475569;
}

.candidate-terms,
.candidate-diff,
.conflict-card p {
  margin: 0;
  font-size: 13px;
  color: #475569;
  line-height: 1.6;
}

.candidate-diff {
  color: #6d28d9;
}

.candidate-copy {
  align-self: flex-start;
}

.conflict-card {
  border-color: #fde68a;
  background: #fffdf5;
}

.conflict-card.is-high {
  border-color: #fecaca;
  background: #fff5f5;
}

.conflict-fields {
  font-size: 12px;
  color: #64748b;
}

.graph-hint {
  font-size: 12px;
  color: #64748b;
}

.graph-visual-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 240px;
  gap: 12px;
  align-items: stretch;
}

.graph-canvas-wrap {
  min-width: 0;
  border: 1px solid #e5e7eb;
  border-radius: 12px;
  background:
    radial-gradient(circle at 1px 1px, rgba(148, 163, 184, 0.25) 1px, transparent 0) 0 0 / 20px 20px,
    #f8fafc;
  padding: 8px;
}

.graph-chart {
  width: 100%;
  height: 440px;
}

.graph-legend-row {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  padding: 4px 8px 6px;
  font-size: 12px;
  color: #475569;
}

.graph-legend-row span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.dot {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 50%;
}

.dot.symptom { background: #3b82f6; }
.dot.finding { background: #14b8a6; }
.dot.diagnosis { background: #6366f1; }
.dot.icd { background: #f59e0b; }
.dot.advice { background: #22c55e; }
.dot.conflict { background: #ef4444; }

.graph-side-panel {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.evidence-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px;
  border: 1px solid #e5e7eb;
  border-radius: 12px;
  background: #ffffff;
  font-size: 13px;
  color: #475569;
}

.evidence-card.is-active {
  border-color: #93c5fd;
  background: #eff6ff;
}

.evidence-card strong {
  font-size: 14px;
  color: #1f2937;
}

.evidence-card p {
  margin: 0;
  line-height: 1.6;
}

.evidence-type {
  align-self: flex-start;
  padding: 2px 8px;
  border-radius: 999px;
  background: #e0e7ff;
  color: #3730a3;
  font-size: 12px;
  font-weight: 700;
}

.copy-feedback {
  padding: 8px 10px;
  border-radius: 10px;
  background: #ecfdf5;
  color: #047857;
  font-size: 12px;
  font-weight: 600;
}

@media (max-width: 900px) {
  .graph-visual-layout {
    grid-template-columns: 1fr;
  }
}
</style>
