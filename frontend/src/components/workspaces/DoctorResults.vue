<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { Refresh } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { medicalTechApi, outpatientApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import PatientSummary from "../common/PatientSummary.vue";
import EvidenceDrawer from "../common/EvidenceDrawer.vue";
import type { EvidenceDetailItem, EvidenceSection, EvidenceTimelineItem } from "../common/evidence";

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
const title = computed(() => props.mode === "LAB_TEST" ? "检验结果" : "检查结果");
const filteredResults = computed(() => results.value.filter((item) => item.taskType === props.mode));
const currentVisitLabel = computed(() => {
  const visit = workflow.visitCase;
  if (!visit) return "未选择就诊";
  return `${visit.visitNo || `就诊 #${visit.id}`} / ${visit.patientName || workflow.patient.realName || "-"}`;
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
    ARCHIVED: "已归档"
  };
  return map[status || ""] || status || "-";
}

function timelineType(status?: string): EvidenceTimelineItem["type"] {
  const normalized = String(status || "").toUpperCase();
  if (["COMPLETED", "FINAL_RESULT", "FINAL_RESULT_CONFIRMED", "REPORTED", "ARCHIVED"].includes(normalized)) return "success";
  if (["CREATED", "SAMPLE_COLLECTED", "ACCEPTED", "IN_PROGRESS"].includes(normalized)) return "warning";
  if (["FAILED", "REJECTED", "CANCELLED"].includes(normalized)) return "danger";
  return "info";
}

function openResultDetail(row: any) {
  const finalResult = row.finalResult || row;
  detailTitle.value = `${props.mode === "LAB_TEST" ? "检验" : "检查"}结果 #${row.id}`;
  detailSubtitle.value = "结果明细、结论、状态变化和就诊关联证据";
  detailSummary.value = [
    { label: "任务ID", value: row.id },
    { label: "类型", value: row.taskType },
    { label: "就诊ID", value: row.visitCaseId || selectedVisitCaseId.value || workflow.visitCase?.id },
    { label: "患者", value: row.patientName || workflow.visitCase?.patientName || workflow.patient.realName },
    { label: "项目", value: row.itemName, span: 2 },
    { label: "状态", value: formatStatus(row.status), tagType: timelineType(row.status) as any },
    { label: "最终结果ID", value: finalResult?.id },
    { label: "当前就诊", value: currentVisitLabel.value, span: 2 }
  ];
  detailTimeline.value = [
    { title: "医嘱生成", status: "ORDER_CONFIRMED", description: `医生确认 ${row.itemName || "-"} 后生成医技任务。`, type: "info" },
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
    `结果查询来源：/api/medical-tech/visit-results?visitCaseId=${selectedVisitCaseId.value || workflow.visitCase?.id || "-"}`,
    `当前筛选类型：${props.mode}`
  ];
  detailRaw.value = row;
  detailVisible.value = true;
}

async function applyVisit(visitCaseId: number) {
  workflow.visitCase = await outpatientApi.visitCase(visitCaseId);
  await workflow.loadMedicalRecordHome(visitCaseId);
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
      workflow.visitCase = await outpatientApi.visitCase(overview.visitCaseId);
      await workflow.loadMedicalRecordHome(overview.visitCaseId);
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

watch(() => props.mode, load);
onMounted(load);
</script>

<template>
  <div class="page">
    <section class="surface section">
      <h2 class="section-title">患者信息</h2>
      <PatientSummary />
    </section>
    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">{{ title }}</h2>
        <el-select
          v-model="selectedVisitCaseId"
          placeholder="选择就诊记录"
          filterable
          style="max-width: 320px"
          @change="applyVisit(Number(selectedVisitCaseId))"
        >
          <el-option
            v-for="item in visitOptions"
            :key="item.visitCaseId"
            :label="`${item.visitNo || `就诊 #${item.visitCaseId}`} / ${item.patientName || '-'} / ${item.status || '-'}`"
            :value="item.visitCaseId"
          />
        </el-select>
        <el-tag effect="plain">{{ currentVisitLabel }}</el-tag>
        <el-button :icon="Refresh" type="primary" :loading="loading" @click="load">查看结果</el-button>
      </div>
      <el-table v-loading="loading" :data="filteredResults" border stripe empty-text="暂无结果" class="full-width">
        <el-table-column prop="id" label="任务ID" width="90" />
        <el-table-column prop="taskType" label="类型" width="130" />
        <el-table-column prop="itemName" label="项目名称" min-width="160" />
        <el-table-column label="结果" min-width="220">
          <template #default="{ row }">{{ resultContent(row) }}</template>
        </el-table-column>
        <el-table-column label="结论" min-width="180">
          <template #default="{ row }">{{ resultConclusion(row) }}</template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="150" />
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button size="small" plain @click="openResultDetail(row)">详情</el-button>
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
