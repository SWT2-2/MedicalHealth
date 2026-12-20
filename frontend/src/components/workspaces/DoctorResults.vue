<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { Printer, Refresh } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import * as echarts from "echarts/core";
import { LineChart } from "echarts/charts";
import {
  GridComponent,
  LegendComponent,
  TitleComponent,
  TooltipComponent
} from "echarts/components";
import { CanvasRenderer } from "echarts/renderers";
import { medicalTechApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import PatientSummary from "../common/PatientSummary.vue";
import EvidenceDrawer from "../common/EvidenceDrawer.vue";
import type { EvidenceDetailItem, EvidenceSection, EvidenceTimelineItem } from "../common/evidence";
import { buildLabTrend } from "../../utils/labTrend";
import type { LabTrendData } from "../../utils/labTrend";
import { buildLabResultsPrintHtml } from "../../utils/printReport";

echarts.use([
  LineChart,
  GridComponent,
  TooltipComponent,
  LegendComponent,
  TitleComponent,
  CanvasRenderer
]);

const props = defineProps<{ mode: string }>();
const route = useRoute();
const workflow = useWorkflowStore();
const results = ref<any[]>([]);
const visitOptions = ref<any[]>([]);
const selectedVisitCaseId = ref<number>();
const loading = ref(false);
const detailVisible = ref(false);
const detailTitle = ref("结果详情");
const detailSubtitle = ref("");
const detailSummary = ref<EvidenceDetailItem[]>([]);
const detailTimeline = ref<EvidenceTimelineItem[]>([]);
const detailSections = ref<EvidenceSection[]>([]);
const detailEvidence = ref<string[]>([]);
const detailRaw = ref<unknown>();
const aiReportsByTask = ref<Record<number, any[]>>({});
const imageAnalysesByTask = ref<Record<number, any[]>>({});
const title = computed(() => props.mode === "LAB_TEST" ? "检验结果" : "检查结果");
const filteredResults = computed(() => results.value.filter((item) => item.taskType === props.mode));
const showTrendCard = computed(() => props.mode === "LAB_TEST");
const labTrend = computed<LabTrendData>(() => showTrendCard.value
  ? buildLabTrend(filteredResults.value)
  : { labels: [], series: [], totalReadings: 0 });
const trendHasData = computed(() => labTrend.value.labels.length > 0 && labTrend.value.series.length > 0);
const selectedTrendIndicator = ref("");
const trendSeries = computed(() =>
  labTrend.value.series.find((item) => item.name === selectedTrendIndicator.value)
  || labTrend.value.series[0]
);
const trendChartEl = ref<HTMLElement | null>(null);
let trendChart: echarts.ECharts | null = null;
const selectedVisitOverview = computed(() => visitOptions.value.find((item) => item.visitCaseId === selectedVisitCaseId.value));
const currentPatientName = computed(() => workflow.visitCase?.patientName || selectedVisitOverview.value?.patientName || workflow.patient.realName || "当前患者");
const displayPatientName = computed(() => friendlyPatientName(currentPatientName.value));
const currentVisitStatus = computed(() => formatStatus(selectedVisitOverview.value?.status || workflow.visitCase?.status));
const currentVisitLabel = computed(() => {
  if (!workflow.visitCase && !selectedVisitOverview.value) return "未选择就诊";
  return `${displayPatientName.value} · ${currentVisitStatus.value}`;
});
const resultCountText = computed(() => `${filteredResults.value.length} 条${title.value}`);
const confirmedCount = computed(() => filteredResults.value.filter((item) => String(item.status || "").toUpperCase().includes("CONFIRMED")).length);
const latestResult = computed(() => filteredResults.value[0]);
const resultSummaryText = computed(() => {
  if (!filteredResults.value.length) return "暂无已回流结果";
  const latest = latestResult.value;
  return `${latest?.itemName || "最近项目"} · ${formatStatus(latest?.status)}`;
});

function resultContent(row: any) {
  return row.finalResult?.resultContent || row.resultContent || row.executionSummary || "-";
}

function resultConclusion(row: any) {
  return row.finalResult?.conclusion || row.conclusion || "-";
}

function formatStatus(status?: string) {
  const map: Record<string, string> = {
    CREATED: "已创建",
    SAMPLE_COLLECTED: "已采样",
    ACCEPTED: "已接收",
    IN_PROGRESS: "执行中",
    COMPLETED: "执行完成",
    FINAL_RESULT: "结果已回流",
    FINAL_RESULT_CONFIRMED: "结果已确认",
    REPORTED: "报告已出",
    ARCHIVED: "已归档",
    ADOPTED: "已采纳",
    MODIFIED: "已修改采纳",
    MODIFIED_ADOPTED: "已修改采纳",
    REJECTED: "已拒绝",
    ORDER_CONFIRMED: "医嘱已确认"
  };
  return map[String(status || "").toUpperCase()] || status || "-";
}

function formatTaskType(type?: string) {
  const map: Record<string, string> = {
    LAB_TEST: "检验",
    EXAMINATION: "检查",
    TREATMENT: "处置"
  };
  return map[String(type || "").toUpperCase()] || type || "-";
}

function formatAiScenario(scenario?: string) {
  const map: Record<string, string> = {
    LAB_REPORT_ASSIST: "检验报告辅助",
    EXAMINATION_REPORT_ASSIST: "检查报告辅助",
    IMAGE_ANALYSIS_ASSIST: "影像分析辅助"
  };
  return map[String(scenario || "").toUpperCase()] || "AI 辅助";
}

function reportStatus(report?: any) {
  return formatStatus(report?.status || report?.reviewStatus);
}

function reportContent(report?: any) {
  return report?.reportContent || report?.content || report?.draftContent || report?.resultContent || "-";
}

function imageFindingText(analysis?: any) {
  return analysis?.findingText || analysis?.analysisText || analysis?.resultContent || analysis?.content || "-";
}

function parseJsonObject(value: unknown) {
  if (!value) return undefined;
  if (typeof value === "object") return value as Record<string, unknown>;
  if (typeof value !== "string") return undefined;
  try {
    const parsed = JSON.parse(value);
    return typeof parsed === "object" && parsed !== null ? parsed as Record<string, unknown> : undefined;
  } catch {
    return undefined;
  }
}

function structuredReportSummary(report?: any) {
  const data = parseJsonObject(report?.structuredResultJson);
  const lines = [
    data?.summary,
    data?.interpretation,
    data?.clinicalRelevance,
    data?.reviewHint
  ]
    .map((item) => typeof item === "string" ? item.trim() : "")
    .filter(Boolean);
  return Array.from(new Set(lines)).join("\n");
}

function reportDetailText(report?: any) {
  const structured = structuredReportSummary(report);
  return structured || reportContent(report);
}

function formatDateTime(value?: string) {
  return value ? value.replace("T", " ") : "-";
}

function friendlyPatientName(name?: string) {
  const value = String(name || "").trim();
  if (/^(分支患者|现场患者)\d{6,}$/.test(value)) return "当前患者";
  return value || "当前患者";
}

function visitOptionLabel(item: any) {
  const patient = friendlyPatientName(item.patientName || currentPatientName.value);
  const status = formatStatus(item.status);
  return `${patient} · ${status}`;
}

function visitOptionMeta(item: any) {
  if (item.departmentName || item.doctorName) {
    return [item.departmentName, item.doctorName].filter(Boolean).join(" · ");
  }
  return "本次门诊";
}

function statusClass(status?: string) {
  const normalized = String(status || "").toUpperCase();
  if (["FINAL_RESULT_CONFIRMED", "REPORTED", "ARCHIVED"].includes(normalized)) return "is-success";
  if (["COMPLETED", "FINAL_RESULT"].includes(normalized)) return "is-primary";
  if (["CREATED", "SAMPLE_COLLECTED", "ACCEPTED", "IN_PROGRESS"].includes(normalized)) return "is-warning";
  if (["FAILED", "REJECTED", "CANCELLED"].includes(normalized)) return "is-danger";
  return "is-muted";
}

function disposeTrendChart() {
  if (trendChart && !trendChart.isDisposed()) trendChart.dispose();
  trendChart = null;
}

function renderTrendChart() {
  const series = trendSeries.value;
  if (!showTrendCard.value || !trendHasData.value || !series || !trendChartEl.value) {
    disposeTrendChart();
    return;
  }
  if (!trendChart || trendChart.isDisposed()) {
    trendChart = echarts.init(trendChartEl.value);
  }
  trendChart.setOption({
    tooltip: { trigger: "axis" },
    grid: { left: 52, right: 24, top: 36, bottom: 34 },
    xAxis: {
      type: "category",
      boundaryGap: false,
      data: labTrend.value.labels,
      axisLabel: { color: "#6e6e73", fontSize: 11 },
      axisLine: { lineStyle: { color: "#d1d5db" } }
    },
    yAxis: {
      type: "value",
      name: series.unit || undefined,
      scale: true,
      axisLabel: { color: "#6e6e73", fontSize: 11 },
      splitLine: { lineStyle: { color: "#e5e7eb" } }
    },
    series: [
      {
        name: series.unit ? `${series.name}（${series.unit}）` : series.name,
        type: "line",
        smooth: true,
        connectNulls: true,
        symbol: "circle",
        symbolSize: 7,
        lineStyle: { width: 3, color: "#0a84ff" },
        itemStyle: { color: "#0a84ff" },
        areaStyle: { color: "rgba(10, 132, 255, 0.12)" },
        data: series.values
      }
    ]
  }, true);
}

function resizeTrendChart() {
  if (trendChart && !trendChart.isDisposed()) trendChart.resize();
}

function exportPdfReport() {
  if (!filteredResults.value.length) {
    ElMessage.warning("暂无可导出的检验结果");
    return;
  }
  const printWindow = window.open("", "_blank", "width=980,height=760");
  if (!printWindow) {
    ElMessage.warning("打印预览窗口被浏览器拦截，请允许弹出窗口后重试");
    return;
  }
  const html = buildLabResultsPrintHtml({
    title: title.value,
    patientName: displayPatientName.value,
    visitLabel: currentVisitLabel.value,
    generatedAt: new Date().toLocaleString("zh-CN", { hour12: false }),
    rows: filteredResults.value.map((row) => ({
      itemName: row.itemName,
      resultContent: resultContent(row),
      conclusion: resultConclusion(row),
      statusText: formatStatus(row.status)
    }))
  });
  printWindow.document.open();
  printWindow.document.write(html);
  printWindow.document.close();
  printWindow.focus();
}

function historyRows(rows: any[], type: "report" | "image") {
  return rows.map((row, index) => ({
    sequence: `第 ${index + 1} 次`,
    scenarioText: type === "report" ? formatAiScenario(row.aiScenario) : "影像分析辅助",
    imageId: row.imageId || "-",
    statusText: formatStatus(row.status || row.reviewStatus),
    reviewComment: row.reviewComment || "-",
    reviewedAt: formatDateTime(row.reviewedAt)
  }));
}

async function loadAiEvidence(taskId: number, taskType: string) {
  if (!taskId) return { reports: [], images: [] };
  const [reports, images] = await Promise.allSettled([
    medicalTechApi.aiReports(taskId),
    taskType === "EXAMINATION" ? medicalTechApi.imageAnalyses(taskId) : Promise.resolve([])
  ]);
  const reportRows = reports.status === "fulfilled" ? reports.value : [];
  const imageRows = images.status === "fulfilled" ? images.value : [];
  aiReportsByTask.value = { ...aiReportsByTask.value, [taskId]: reportRows };
  imageAnalysesByTask.value = { ...imageAnalysesByTask.value, [taskId]: imageRows };
  if (reports.status === "rejected" || images.status === "rejected") {
    ElMessage.warning("AI 复核证据加载不完整，请刷新后重试");
  }
  return { reports: reportRows, images: imageRows };
}

function timelineType(status?: string): EvidenceTimelineItem["type"] {
  const normalized = String(status || "").toUpperCase();
  if (["COMPLETED", "FINAL_RESULT", "FINAL_RESULT_CONFIRMED", "REPORTED", "ARCHIVED"].includes(normalized)) return "success";
  if (["CREATED", "SAMPLE_COLLECTED", "ACCEPTED", "IN_PROGRESS"].includes(normalized)) return "warning";
  if (["FAILED", "REJECTED", "CANCELLED"].includes(normalized)) return "danger";
  return "info";
}

async function openResultDetail(row: any) {
  const evidence = await loadAiEvidence(Number(row.id), String(row.taskType || props.mode));
  const latestReport = evidence.reports[0];
  const latestImage = evidence.images[0];
  const finalResult = row.finalResult || row;
  detailTitle.value = `${props.mode === "LAB_TEST" ? "检验" : "检查"}结果 #${row.id}`;
  detailSubtitle.value = "结果明细、AI 初步报告、影像分析复核、状态变化和就诊关联证据";
  detailSummary.value = [
    { label: "任务ID", value: row.id },
    { label: "类型", value: formatTaskType(row.taskType || props.mode) },
    { label: "就诊ID", value: row.visitCaseId || selectedVisitCaseId.value || workflow.visitCase?.id },
    { label: "患者", value: row.patientName || workflow.visitCase?.patientName || workflow.patient.realName },
    { label: "项目", value: row.itemName, span: 2 },
    { label: "状态", value: formatStatus(row.status), tagType: timelineType(row.status) as any },
    { label: "当前就诊", value: currentVisitLabel.value, span: 2 }
  ];
  detailTimeline.value = [
    { title: "医嘱生成", status: formatStatus("ORDER_CONFIRMED"), description: `医生确认 ${row.itemName || "-"} 后生成医技任务。`, type: "info" },
    { title: "医技执行", status: formatStatus(row.status), description: row.executionSummary || "检查/检验任务已由医技端推进。", type: timelineType(row.status) },
    { title: "结果回流", status: formatStatus(row.status), description: resultConclusion(row), type: timelineType(row.status) }
  ];
  detailSections.value = [
    {
      title: "结果明细",
      items: [
        { label: "执行摘要", value: row.executionSummary, span: 2 },
        { label: "结论", value: resultConclusion(row), span: 2 }
      ],
      text: resultContent(row)
    },
    ...(latestReport?.id ? [{
      title: "AI 初步报告复核",
      items: [
        { label: "辅助类型", value: formatAiScenario(latestReport?.aiScenario) },
        { label: "复核状态", value: reportStatus(latestReport), tagType: timelineType(latestReport?.status || latestReport?.reviewStatus) as any },
        { label: "复核时间", value: formatDateTime(latestReport?.reviewedAt) },
        { label: "复核意见", value: latestReport?.reviewComment, span: 2 }
      ],
      text: reportDetailText(latestReport),
      table: evidence.reports.length > 1 ? {
        title: "历史 AI 初步报告",
        rows: historyRows(evidence.reports, "report"),
        columns: [
          { prop: "sequence", label: "次数", width: 100 },
          { prop: "scenarioText", label: "辅助类型" },
          { prop: "statusText", label: "复核状态", width: 130 },
          { prop: "reviewComment", label: "复核意见" },
          { prop: "reviewedAt", label: "复核时间" }
        ],
        emptyText: "暂无 AI 初步报告"
      } : undefined
    }] : []),
    ...(props.mode === "EXAMINATION" && latestImage?.id ? [{
      title: "影像 AI 分析复核",
      items: [
        { label: "影像编号", value: latestImage?.imageId },
        { label: "复核状态", value: formatStatus(latestImage?.reviewStatus || latestImage?.status), tagType: timelineType(latestImage?.reviewStatus || latestImage?.status) as any },
        { label: "风险等级", value: latestImage?.riskLevel },
        { label: "置信度", value: latestImage?.confidence },
        { label: "复核时间", value: formatDateTime(latestImage?.reviewedAt) },
        { label: "复核意见", value: latestImage?.reviewComment, span: 2 }
      ],
      text: imageFindingText(latestImage),
      table: evidence.images.length > 1 ? {
        title: "历史影像 AI 分析",
        rows: historyRows(evidence.images, "image"),
        columns: [
          { prop: "sequence", label: "次数", width: 100 },
          { prop: "imageId", label: "影像编号" },
          { prop: "statusText", label: "复核状态", width: 130 },
          { prop: "reviewComment", label: "复核意见" },
          { prop: "reviewedAt", label: "复核时间" }
        ],
        emptyText: "暂无影像 AI 分析"
      } : undefined
    }] : []),
    {
      title: "病案归档关联",
      records: [
        `就诊：${workflow.visitCase?.visitNo || selectedVisitCaseId.value || "-"}`,
        `病历归档：${workflow.recordHome?.workflowStatus?.archived ? "已归档" : "未归档或未加载"}`,
        `医生可据此结果继续完善诊断、病历和归档。`
      ]
    }
  ];
  detailEvidence.value = [
    `当前就诊结果已加载：${selectedVisitCaseId.value || workflow.visitCase?.id || "-"}`,
    `当前查看：${formatTaskType(props.mode)}结果`,
    `AI 初步报告：${evidence.reports.length ? `${evidence.reports.length} 条，最新状态 ${reportStatus(latestReport)}` : "暂无"}`,
    ...(props.mode === "EXAMINATION" ? [
      `影像 AI 分析：${evidence.images.length ? `${evidence.images.length} 条，最新状态 ${formatStatus(latestImage?.reviewStatus || latestImage?.status)}` : "暂无"}`
    ] : [])
  ];
  detailRaw.value = row;
  detailVisible.value = true;
}

async function applyVisit(visitCaseId: number) {
  await workflow.loadVisitCaseById(visitCaseId);
  selectedVisitCaseId.value = visitCaseId;
  results.value = await medicalTechApi.visitResults(visitCaseId);
}

async function chooseVisitWithResult() {
  if (workflow.visitCase?.id) {
    await applyVisit(workflow.visitCase.id);
    return;
  }
  if (!visitOptions.value.length) {
    visitOptions.value = await workflow.loadDoctorVisitOverviews();
  }
  const queryVisitCaseId = Number(route.query.visitCaseId || 0);
  if (queryVisitCaseId) {
    await applyVisit(queryVisitCaseId);
    return;
  }
  for (const overview of visitOptions.value.slice(0, 30)) {
    const candidateResults = await medicalTechApi.visitResults(overview.visitCaseId);
    if (candidateResults.some((item) => item.taskType === props.mode)) {
      await workflow.loadVisitCaseById(overview.visitCaseId);
      selectedVisitCaseId.value = overview.visitCaseId;
      results.value = candidateResults;
      return;
    }
  }
  if (visitOptions.value[0]?.visitCaseId) {
    await applyVisit(visitOptions.value[0].visitCaseId);
  }
}

async function load() {
  loading.value = true;
  try {
    await chooseVisitWithResult();
  } catch (error) {
    const message = error instanceof Error && error.message ? error.message : "结果加载失败";
    ElMessage.error(message);
  } finally {
    loading.value = false;
  }
}

watch(labTrend, async (data) => {
  if (!data.series.some((item) => item.name === selectedTrendIndicator.value)) {
    selectedTrendIndicator.value = data.series[0]?.name || "";
  }
  await nextTick();
  renderTrendChart();
});
watch(selectedTrendIndicator, async () => {
  await nextTick();
  renderTrendChart();
});
watch(() => props.mode, load);
onMounted(() => {
  window.addEventListener("resize", resizeTrendChart);
  void load();
});
onBeforeUnmount(() => {
  window.removeEventListener("resize", resizeTrendChart);
  disposeTrendChart();
});
</script>

<template>
  <div class="page doctor-glass-page">
    <section class="surface section">
      <h2 class="section-title">患者信息</h2>
      <PatientSummary />
    </section>
    <section class="surface section">
      <div class="results-command">
        <div class="results-copy">
          <span class="command-kicker">医技结果回流</span>
          <h2 class="section-title">{{ title }}</h2>
          <p>查看当前患者已完成的{{ title }}，确认结论后继续完善诊断和病历归档。</p>
        </div>
        <div class="results-actions">
          <div class="visit-select-wrap">
            <span>就诊记录</span>
            <el-select
              v-model="selectedVisitCaseId"
              placeholder="选择就诊记录"
              filterable
              popper-class="doctor-glass-popper"
              @change="applyVisit(Number(selectedVisitCaseId))"
            >
              <el-option
                v-for="item in visitOptions"
                :key="item.visitCaseId"
                :label="visitOptionLabel(item)"
                :value="item.visitCaseId"
              >
                <div class="visit-option">
                  <strong>{{ visitOptionLabel(item) }}</strong>
                  <span>{{ visitOptionMeta(item) }}</span>
                </div>
              </el-option>
            </el-select>
          </div>
          <el-button
            v-if="showTrendCard"
            :icon="Printer"
            plain
            :disabled="!filteredResults.length"
            @click="exportPdfReport"
          >
            导出 PDF 报告
          </el-button>
          <el-button :icon="Refresh" type="primary" :loading="loading" @click="load">刷新结果</el-button>
        </div>
      </div>

      <div class="result-overview">
        <div class="overview-item">
          <span>当前就诊</span>
          <strong>{{ currentVisitLabel }}</strong>
        </div>
        <div class="overview-item">
          <span>结果数量</span>
          <strong>{{ resultCountText }}</strong>
        </div>
        <div class="overview-item">
          <span>已确认</span>
          <strong>{{ confirmedCount }} 条</strong>
        </div>
        <div class="overview-item">
          <span>最近回流</span>
          <strong>{{ resultSummaryText }}</strong>
        </div>
      </div>

      <div v-if="showTrendCard" class="trend-panel">
        <div class="trend-head">
          <div>
            <span class="command-kicker">检验趋势</span>
            <h2 class="section-title">检验指标趋势分析</h2>
          </div>
          <el-select
            v-if="trendHasData"
            v-model="selectedTrendIndicator"
            size="small"
            class="trend-select"
            placeholder="选择指标"
          >
            <el-option
              v-for="item in labTrend.series"
              :key="item.name"
              :label="item.unit ? `${item.name}（${item.unit}）` : item.name"
              :value="item.name"
            />
          </el-select>
        </div>
        <div v-if="trendHasData" ref="trendChartEl" class="trend-chart" />
        <el-empty
          v-else
          description="暂无检验指标趋势数据，完成检验结果回流后将自动生成趋势图"
          :image-size="64"
        />
      </div>

      <el-table v-loading="loading" :data="filteredResults" empty-text="暂无结果" class="full-width results-table">
        <el-table-column label="项目" min-width="220">
          <template #default="{ row }">
            <div class="result-item-cell">
              <strong>{{ row.itemName || "-" }}</strong>
              <span>{{ formatTaskType(row.taskType) }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="结果摘要" min-width="300">
          <template #default="{ row }">
            <div class="result-text">{{ resultContent(row) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="结论" min-width="220">
          <template #default="{ row }">
            <div class="conclusion-cell">{{ resultConclusion(row) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="150">
          <template #default="{ row }">
            <span :class="['status-pill', statusClass(row.status)]">{{ formatStatus(row.status) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button class="detail-button" size="small" plain @click="openResultDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <EvidenceDrawer
      v-model="detailVisible"
      :title="detailTitle"
      :subtitle="detailSubtitle"
      :summary="detailSummary"
      :timeline="detailTimeline"
      :sections="detailSections"
      :evidence="detailEvidence"
      :raw="detailRaw"
    />
  </div>
</template>

<style scoped>
.results-command {
  align-items: flex-start;
  display: flex;
  gap: 18px;
  justify-content: space-between;
}

.results-copy {
  max-width: 520px;
}

.results-copy p {
  color: #6e6e73;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.6;
  margin: 6px 0 0;
}

.command-kicker {
  color: #0a84ff;
  display: block;
  font-size: 12px;
  font-weight: 800;
  letter-spacing: 0.08em;
  margin-bottom: 4px;
}

.results-actions {
  align-items: flex-end;
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  justify-content: flex-end;
}

.visit-select-wrap {
  display: grid;
  gap: 7px;
  min-width: 300px;
}

.visit-select-wrap > span {
  color: #86868b;
  font-size: 12px;
  font-weight: 800;
}

.visit-select-wrap :deep(.el-select) {
  width: 100%;
}

.visit-option {
  display: flex;
  flex-direction: column;
  gap: 2px;
  line-height: 1.3;
}

.visit-option strong {
  color: #1d1d1f;
  font-size: 13px;
  font-weight: 800;
}

.visit-option span {
  color: #86868b;
  font-size: 12px;
  font-weight: 650;
}

.result-overview {
  display: grid;
  gap: 12px;
  grid-template-columns: minmax(0, 1.4fr) repeat(3, minmax(0, 1fr));
  margin: 18px 0;
}

.overview-item {
  background:
    linear-gradient(180deg, rgba(248, 250, 252, 0.92), rgba(255, 255, 255, 0.96));
  border: 1px solid rgba(15, 23, 42, 0.055);
  border-radius: 16px;
  min-width: 0;
  padding: 14px 16px;
}

.overview-item span {
  color: #86868b;
  display: block;
  font-size: 12px;
  font-weight: 800;
  margin-bottom: 6px;
}

.overview-item strong {
  color: #1d1d1f;
  display: block;
  font-size: 14px;
  font-weight: 800;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.trend-panel {
  background:
    linear-gradient(180deg, rgba(248, 250, 252, 0.92), rgba(255, 255, 255, 0.96));
  border: 1px solid rgba(15, 23, 42, 0.055);
  border-radius: 16px;
  margin-bottom: 18px;
  padding: 16px;
}

.trend-head {
  align-items: flex-start;
  display: flex;
  gap: 12px;
  justify-content: space-between;
  margin-bottom: 12px;
}

.trend-select {
  width: 220px;
}

.trend-chart {
  height: 280px;
  width: 100%;
}

.results-table {
  margin-top: 4px;
}

.results-table :deep(.el-table__cell) {
  padding: 14px 0;
}

.result-item-cell {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.result-item-cell strong,
.conclusion-cell {
  color: #1d1d1f;
  font-size: 14px;
  font-weight: 800;
}

.result-item-cell span {
  color: #6e6e73;
  font-size: 12px;
  font-weight: 700;
}

.result-text {
  color: #3a3a3c;
  font-size: 13px;
  font-weight: 650;
  line-height: 1.55;
}

.status-pill {
  border-radius: 999px;
  display: inline-flex;
  font-size: 12px;
  font-weight: 800;
  line-height: 1;
  padding: 7px 10px;
  white-space: nowrap;
}

.status-pill.is-success {
  background: rgba(52, 199, 89, 0.13);
  color: #248a3d;
}

.status-pill.is-primary {
  background: rgba(10, 132, 255, 0.12);
  color: #0a66c2;
}

.status-pill.is-warning {
  background: rgba(255, 149, 0, 0.13);
  color: #a15c00;
}

.status-pill.is-danger {
  background: rgba(255, 59, 48, 0.1);
  color: #b42318;
}

.status-pill.is-muted {
  background: rgba(142, 142, 147, 0.13);
  color: #6e6e73;
}

.detail-button {
  min-width: 70px;
}

@media (max-width: 1100px) {
  .results-command {
    flex-direction: column;
  }

  .results-actions {
    justify-content: flex-start;
    width: 100%;
  }

  .visit-select-wrap {
    min-width: min(100%, 360px);
  }

  .result-overview {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .results-actions,
  .visit-select-wrap {
    width: 100%;
  }

  .result-overview {
    grid-template-columns: 1fr;
  }

  .trend-head {
    flex-direction: column;
  }

  .trend-select {
    width: 100%;
  }
}
</style>
