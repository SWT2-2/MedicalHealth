<script setup lang="ts">
import { computed, reactive, ref, watch, onMounted } from "vue";
import { DocumentChecked, Edit, Refresh, Select, Warning, VideoPlay } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { treatmentApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import type { TreatmentTask } from "../../types";
import DataTable from "../common/DataTable.vue";

const props = defineProps<{ pageKey: string }>();
const workflow = useWorkflowStore();
const title = computed(() => props.pageKey.includes("management") ? "处置管理" : props.pageKey.includes("result") ? "录入处置结果" : "处置申请");
const selectedTaskId = ref<number>();
const executionRecords = ref<any[]>([]);
const manualReviews = ref<any[]>([]);
const treatmentEvidence = ref<string[]>([]);
const form = reactive({
  executionContent: "",
  materialsUsed: "",
  executionSummary: "",
  correctionContent: "",
  correctionMaterials: "",
  correctionReason: "",
  reviewResolution: "",
  reviewReason: "",
  financialReference: "",
  allowArchive: true
});
const selectedTask = computed(() => workflow.treatmentTasks.find((task) => task.id === selectedTaskId.value) || workflow.treatmentTasks[0]);
const canAccept = computed(() => selectedTask.value?.status === "CREATED");
const canStart = computed(() => selectedTask.value?.status === "ACCEPTED");
const canRecord = computed(() => selectedTask.value?.status === "IN_PROGRESS"
  && form.executionContent.trim().length > 0);
const canComplete = computed(() => selectedTask.value?.status === "IN_PROGRESS"
  && form.executionSummary.trim().length > 0);
const canManualClose = computed(() => selectedTask.value?.status === "IN_PROGRESS" || selectedTask.value?.status === "COMPLETED");

function selectTask(row: TreatmentTask) {
  selectedTaskId.value = row.id;
  loadRecords();
  loadManualReviews();
}

function pushTreatmentEvidence(message: string) {
  treatmentEvidence.value = [`${new Date().toLocaleTimeString()} ${message}`, ...treatmentEvidence.value].slice(0, 8);
}

async function refreshTasks() {
  await workflow.refreshTreatmentTasks();
  if (!selectedTask.value && workflow.treatmentTasks[0]) selectedTaskId.value = workflow.treatmentTasks[0].id;
}

async function runForSelected(action: () => Promise<unknown>, message: string) {
  if (!selectedTask.value) throw new Error("请先选择处置任务");
  await workflow.run(action, message);
  try {
    await refreshTasks();
    await loadRecords();
  } catch (error) {
    const detail = error instanceof Error && error.message ? `：${error.message}` : "";
    ElMessage.warning(`处置动作已提交，但任务列表刷新失败，请手动查询确认${detail}`);
  }
}

async function acceptTask() {
  await runForSelected(() => treatmentApi.accept(selectedTask.value!.id), "处置任务已接收");
}

async function startTask() {
  await ElMessageBox.confirm(
    `确认开始处置任务 ${selectedTask.value?.id} / ${selectedTask.value?.itemName}？`,
    "确认开始处置",
    { type: "warning", confirmButtonText: "确认开始", cancelButtonText: "取消" }
  );
  await runForSelected(() => treatmentApi.start(selectedTask.value!.id), "处置已开始");
}

async function saveRecord() {
  await ElMessageBox.confirm(
    "确认处置内容和材料使用来自本次真实执行记录？",
    "确认保存处置记录",
    { type: "warning", confirmButtonText: "确认保存", cancelButtonText: "取消" }
  );
  await runForSelected(() => treatmentApi.record(selectedTask.value!.id, {
    executionContent: form.executionContent.trim(),
    materialsUsed: form.materialsUsed.trim()
  }), "处置记录已保存");
}

async function completeTask() {
  await ElMessageBox.confirm(
    "确认处置已完成并允许结果回流医生端和病案材料？",
    "确认完成处置",
    { type: "warning", confirmButtonText: "确认完成", cancelButtonText: "取消" }
  );
  await runForSelected(() => treatmentApi.complete(selectedTask.value!.id, {
    executionSummary: form.executionSummary.trim(),
    materialsUsed: form.materialsUsed.trim()
  }), "处置已完成并回流");
}

async function loadRecords() {
  if (!selectedTask.value) {
    executionRecords.value = [];
    return;
  }
  executionRecords.value = await treatmentApi.records(selectedTask.value.id);
}

async function loadManualReviews() {
  if (!selectedTask.value) {
    manualReviews.value = [];
    return;
  }
  manualReviews.value = await treatmentApi.manualReviews(selectedTask.value.id);
}

async function correctRecord(row: any) {
  if (!row?.id) return;
  if (!form.correctionContent.trim() || !form.correctionReason.trim()) {
    ElMessage.warning("请填写纠错内容和纠错原因");
    return;
  }
  await ElMessageBox.confirm(
    `确认纠正执行记录 ${row.id}？原记录会标记为已作废并保留追溯。`,
    "确认纠错",
    { type: "warning", confirmButtonText: "确认纠错", cancelButtonText: "取消" }
  );
  const corrected = await workflow.run(() => treatmentApi.correctRecord(row.id, {
    executionContent: form.correctionContent.trim(),
    materialsUsed: form.correctionMaterials.trim(),
    reason: form.correctionReason.trim()
  }), "处置记录已纠错");
  pushTreatmentEvidence(`处置纠错：oldRecordId=${row.id}，newRecordId=${corrected.id}，reason=${corrected.correctionReason || form.correctionReason}`);
  await loadRecords();
}

async function resolveManualReview() {
  if (!selectedTask.value) return;
  if (!canManualClose.value) {
    ElMessage.warning("仅开始后或完成后的处置任务可人工复核关闭");
    return;
  }
  if (!form.reviewResolution.trim() || !form.reviewReason.trim()) {
    ElMessage.warning("请填写复核结论和原因");
    return;
  }
  await ElMessageBox.confirm(
    "确认提交人工复核关闭？该任务会进入人工关闭终态并记录是否允许归档。",
    "人工复核关闭",
    { type: "warning", confirmButtonText: "确认关闭", cancelButtonText: "取消" }
  );
  const review = await workflow.run(() => treatmentApi.manualReview(selectedTask.value!.id, {
    resolution: form.reviewResolution.trim(),
    reason: form.reviewReason.trim(),
    financialReference: form.financialReference.trim(),
    allowArchive: form.allowArchive
  }), "处置任务已人工复核关闭");
  pushTreatmentEvidence(`人工复核关闭：taskId=${review.taskId}，reviewId=${review.id}，allowArchive=${review.allowArchive ? "是" : "否"}`);
  await refreshTasks();
  await loadManualReviews();
}

watch(selectedTask, (task) => {
  if (!task) return;
  form.executionContent = "";
  form.materialsUsed = "";
  form.executionSummary = task.executionSummary || "";
  form.correctionContent = "";
  form.correctionMaterials = "";
  form.correctionReason = "";
  form.reviewResolution = task.status === "COMPLETED" ? "已复核完成记录，允许归档。" : "";
  form.reviewReason = "";
  form.financialReference = "";
  form.allowArchive = true;
}, { immediate: true });

onMounted(refreshTasks);
</script>

<template>
  <div class="page">
    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">{{ title }}</h2>
        <el-input placeholder="请输入患者病历号" style="max-width: 220px" />
        <el-input placeholder="请输入患者姓名" style="max-width: 220px" />
        <el-button :icon="Refresh" @click="refreshTasks">查询</el-button>
        <el-button :icon="Select" :disabled="!canAccept" @click="acceptTask">接收任务</el-button>
        <el-button :icon="VideoPlay" type="primary" :disabled="!canStart" @click="startTask">开始处置</el-button>
      </div>
      <DataTable
        :rows="workflow.treatmentTasks"
        :columns="[
          { prop: 'id', label: '编号', width: 90 },
          { prop: 'visitCaseId', label: '就诊ID' },
          { prop: 'patientName', label: '患者姓名' },
          { prop: 'itemName', label: '处置项目' },
          { prop: 'status', label: '状态' }
        ]"
      >
        <el-table-column label="操作" width="160">
          <template #default="{ row }">
            <el-button size="small" type="primary" :icon="DocumentChecked" @click="selectTask(row)">选择</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>
    <section class="surface section">
      <h2 class="section-title">处置记录</h2>
      <el-form label-width="120px">
        <el-form-item label="当前任务">
          <el-input :model-value="selectedTask ? `${selectedTask.id} / ${selectedTask.itemName} / ${selectedTask.status}` : '暂无任务'" disabled />
        </el-form-item>
        <el-form-item label="处置内容">
          <el-input v-model="form.executionContent" type="textarea" :rows="3" placeholder="录入本次真实处置记录" />
        </el-form-item>
        <el-form-item label="材料使用">
          <el-input v-model="form.materialsUsed" placeholder="录入本次实际材料使用" />
        </el-form-item>
        <el-form-item>
          <el-button :disabled="!canRecord" @click="saveRecord">保存执行记录</el-button>
        </el-form-item>
        <el-form-item label="完成摘要">
          <el-input v-model="form.executionSummary" type="textarea" :rows="2" placeholder="完成处置前填写人工确认摘要" />
        </el-form-item>
        <el-form-item>
          <el-button type="success" :disabled="!canComplete" @click="completeTask">完成处置并回流</el-button>
        </el-form-item>
        <el-divider />
        <el-form-item label="纠错内容">
          <el-input v-model="form.correctionContent" type="textarea" :rows="2" placeholder="完成后发现处置记录错误时，填写修正后的内容" />
        </el-form-item>
        <el-form-item label="纠错材料">
          <el-input v-model="form.correctionMaterials" placeholder="修正后的材料使用，可选" />
        </el-form-item>
        <el-form-item label="纠错原因">
          <el-input v-model="form.correctionReason" placeholder="填写纠错原因后，在下方记录列表点击纠错" />
        </el-form-item>
        <el-divider />
        <el-form-item label="复核结论">
          <el-input v-model="form.reviewResolution" type="textarea" :rows="2" placeholder="异常处置或线下补录后填写人工复核结论" />
        </el-form-item>
        <el-form-item label="复核原因">
          <el-input v-model="form.reviewReason" placeholder="人工关闭原因" />
        </el-form-item>
        <el-form-item label="财务参考">
          <el-input v-model="form.financialReference" placeholder="可选：退费单、线下单据或审批编号" />
        </el-form-item>
        <el-form-item label="允许归档">
          <el-switch v-model="form.allowArchive" />
        </el-form-item>
        <el-form-item>
          <el-button type="warning" :icon="Warning" :disabled="!canManualClose" @click="resolveManualReview">人工复核关闭</el-button>
        </el-form-item>
      </el-form>
      <DataTable
        :rows="executionRecords"
        :columns="[
          { prop: 'id', label: '记录ID', width: 90 },
          { prop: 'executionContent', label: '处置内容' },
          { prop: 'materialsUsed', label: '材料' },
          { prop: 'recordStatus', label: '状态' }
        ]"
      >
        <el-table-column label="纠错" width="120">
          <template #default="{ row }">
            <el-button size="small" :icon="Edit" type="warning" plain :disabled="selectedTask?.status !== 'COMPLETED' || row.recordStatus !== 'CONFIRMED'" @click="correctRecord(row)">纠错</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>

    <section v-if="manualReviews.length || treatmentEvidence.length" class="surface section">
      <h2 class="section-title">处置异常处理证据</h2>
      <el-alert
        v-for="item in treatmentEvidence"
        :key="item"
        :title="item"
        type="info"
        :closable="false"
        class="evidence-alert"
      />
      <DataTable
        v-if="manualReviews.length"
        :rows="manualReviews"
        :columns="[
          { prop: 'id', label: '复核ID', width: 90 },
          { prop: 'taskId', label: '任务ID', width: 90 },
          { prop: 'resolution', label: '结论' },
          { prop: 'reason', label: '原因' },
          { prop: 'financialReference', label: '财务参考' },
          { prop: 'allowArchive', label: '允许归档', width: 100 },
          { prop: 'resolvedAt', label: '复核时间' }
        ]"
      />
    </section>
  </div>
</template>

<style scoped>
.evidence-alert + .evidence-alert {
  margin-top: 8px;
}
</style>
