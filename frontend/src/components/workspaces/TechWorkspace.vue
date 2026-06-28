<script setup lang="ts">
import { computed, reactive, ref, watch, onMounted } from "vue";
import { DocumentChecked, MagicStick, Refresh, Select, VideoPlay } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { medicalTechApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import type { MedicalTask } from "../../types";
import DataTable from "../common/DataTable.vue";

const props = defineProps<{ mode: string; pageKey: string }>();
const workflow = useWorkflowStore();
const isLab = computed(() => props.mode === "LAB_TEST");
const rows = computed(() => isLab.value ? workflow.labTasks : workflow.examTasks);
const pageTitle = computed(() => isLab.value ? "检验工作台" : "检查工作台");
const selectedTaskId = ref<number>();
const aiReport = ref<any>();
const imageAnalysis = ref<any>();
const form = reactive({
  executionSummary: "",
  resultContent: "",
  conclusion: "",
  symptom: "",
  imageId: "",
  reportReviewComment: "",
  imageReviewComment: ""
});
const selectedTask = computed(() => rows.value.find((task) => task.id === selectedTaskId.value) || rows.value[0]);
const canCollectSample = computed(() => isLab.value && selectedTask.value?.status === "CREATED");
const canAccept = computed(() => Boolean(selectedTask.value)
  && (isLab.value ? selectedTask.value?.status === "SAMPLE_COLLECTED" : selectedTask.value?.status === "CREATED"));
const canStart = computed(() => selectedTask.value?.status === "ACCEPTED");
const canCompleteExecution = computed(() => selectedTask.value?.status === "IN_PROGRESS" && form.executionSummary.trim().length > 0);
const canRequestAi = computed(() => selectedTask.value?.status === "COMPLETED");
const canSubmitFinal = computed(() => selectedTask.value?.status === "COMPLETED"
  && form.resultContent.trim().length > 0 && form.conclusion.trim().length > 0);

function selectTask(row: MedicalTask) {
  selectedTaskId.value = row.id;
  aiReport.value = undefined;
  imageAnalysis.value = undefined;
}

async function refreshCurrentTasks() {
  await workflow.refreshMedicalTechTasks(isLab.value ? "LAB_TEST" : "EXAMINATION");
  if (!selectedTask.value && rows.value[0]) selectedTaskId.value = rows.value[0].id;
}

async function runForSelected(action: () => Promise<unknown>, message: string) {
  if (!selectedTask.value) throw new Error("请先选择任务");
  await workflow.run(action, message);
  try {
    await refreshCurrentTasks();
  } catch (error) {
    const detail = error instanceof Error && error.message ? `：${error.message}` : "";
    ElMessage.warning(`任务动作已提交，但列表刷新失败，请手动查询确认${detail}`);
  }
}

async function collectSample() {
  await runForSelected(() => medicalTechApi.sampleCollect(selectedTask.value!.id), "标本采集已登记");
}

async function acceptTask() {
  await runForSelected(() => medicalTechApi.accept(selectedTask.value!.id), "任务已接收");
}

async function startTask() {
  await ElMessageBox.confirm(
    `确认开始执行任务 ${selectedTask.value?.id} / ${selectedTask.value?.itemName}？`,
    "确认开始执行",
    { type: "warning", confirmButtonText: "确认开始", cancelButtonText: "取消" }
  );
  await runForSelected(() => medicalTechApi.start(selectedTask.value!.id), "任务已开始执行");
}

async function completeExecution() {
  await ElMessageBox.confirm(
    "确认执行摘要已来自真实检查/检验过程，并将任务推进为已完成执行状态？",
    "确认完成执行",
    { type: "warning", confirmButtonText: "确认完成", cancelButtonText: "取消" }
  );
  await runForSelected(
    () => medicalTechApi.complete(selectedTask.value!.id, form.executionSummary.trim()),
    "执行状态已完成"
  );
}

async function generateAiReport() {
  if (!selectedTask.value) throw new Error("请先选择任务");
  await ElMessageBox.confirm("AI 初步报告只作为辅助草稿，必须人工复核后才能保存最终结果。确认生成？", "生成 AI 初步报告", {
    type: "warning"
  });
  aiReport.value = await workflow.run(() => medicalTechApi.generateAiReport(selectedTask.value!.id, {
    symptom: form.symptom.trim(),
    itemName: selectedTask.value!.itemName,
    executionSummary: form.executionSummary.trim()
  }), "AI 初步报告已生成，待人工复核");
}

async function reviewAiReport() {
  if (!aiReport.value?.id) throw new Error("请先生成 AI 初步报告");
  aiReport.value = await workflow.run(() => medicalTechApi.reviewReport(aiReport.value.id, {
    action: "ADOPT",
    reviewComment: form.reportReviewComment.trim() || "人工复核采纳。"
  }), "AI 初步报告已人工复核");
}

async function generateImageAnalysis() {
  if (!selectedTask.value) throw new Error("请先选择任务");
  if (!form.imageId.trim()) {
    ElMessage.warning("请填写来自影像设备或附件系统的影像编号");
    return;
  }
  await ElMessageBox.confirm("影像分析只作为辅助判断，必须人工复核后才能保存最终结果。确认生成？", "生成影像分析", {
    type: "warning"
  });
  imageAnalysis.value = await workflow.run(() => medicalTechApi.imageAnalysis(selectedTask.value!.id, {
    imageId: form.imageId.trim(),
    itemName: selectedTask.value!.itemName,
    symptom: form.symptom.trim()
  }), "AI 影像分析已生成，待人工复核");
}

async function reviewImageAnalysis() {
  if (!imageAnalysis.value?.id) throw new Error("请先生成影像分析");
  imageAnalysis.value = await workflow.run(() => medicalTechApi.reviewImage(imageAnalysis.value.id, {
    action: "ADOPT",
    version: imageAnalysis.value.version,
    reviewComment: form.imageReviewComment.trim() || "影像分析人工复核采纳。"
  }), "影像分析已人工复核");
}

async function submitFinalResult() {
  await runForSelected(() => medicalTechApi.finalResult(selectedTask.value!.id, {
    resultContent: form.resultContent.trim(),
    conclusion: form.conclusion.trim()
  }), isLab.value ? "检验最终结果已保存" : "检查最终结果已保存");
}

watch(selectedTask, (task) => {
  if (!task) return;
  form.executionSummary = task.status === "IN_PROGRESS" ? form.executionSummary : task.itemName + " 执行完成。";
  form.symptom = "";
  form.imageId = "";
  form.reportReviewComment = "";
  form.imageReviewComment = "";
  form.resultContent = task.itemName ? `${task.itemName}：` : "";
  form.conclusion = "";
}, { immediate: true });

onMounted(refreshCurrentTasks);
</script>

<template>
  <div class="page">
    <section class="metrics">
      <div class="metric">
        <span class="muted">当前排队</span>
        <strong>{{ rows.length }}</strong>
      </div>
      <div class="metric">
        <span class="muted">已选择任务</span>
        <strong>{{ selectedTask?.id || '-' }}</strong>
      </div>
      <div class="metric">
        <span class="muted">任务类型</span>
        <strong>{{ isLab ? '检验' : '检查' }}</strong>
      </div>
      <div class="metric">
        <span class="muted">AI 辅助</span>
        <strong>{{ aiReport || imageAnalysis ? '待复核/已复核' : '按需生成' }}</strong>
      </div>
    </section>

    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">{{ pageTitle }}</h2>
        <el-input placeholder="请输入患者病历号" style="max-width: 220px" />
        <el-input placeholder="请输入患者姓名" style="max-width: 220px" />
        <el-button :icon="Refresh" @click="refreshCurrentTasks">查询</el-button>
        <el-button v-if="isLab" :icon="Select" :disabled="!canCollectSample" @click="collectSample">标本采集</el-button>
        <el-button :icon="Select" :disabled="!canAccept" @click="acceptTask">接收任务</el-button>
        <el-button :icon="VideoPlay" type="primary" :disabled="!canStart" @click="startTask">开始执行</el-button>
      </div>
      <DataTable
        :rows="rows"
        :columns="[
          { prop: 'id', label: '编号', width: 90 },
          { prop: 'visitCaseId', label: '就诊ID' },
          { prop: 'patientName', label: '患者姓名' },
          { prop: 'itemName', label: '项目名称' },
          { prop: 'status', label: '状态' }
        ]"
      >
        <el-table-column label="操作" width="180">
          <template #default="{ row }">
            <el-button size="small" type="primary" :icon="DocumentChecked" @click="selectTask(row)">选择</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>

    <section class="surface section">
      <h2 class="section-title">结果录入</h2>
      <el-form label-width="120px">
        <el-form-item label="当前任务">
          <el-input :model-value="selectedTask ? `${selectedTask.id} / ${selectedTask.itemName} / ${selectedTask.status}` : '暂无任务'" disabled />
        </el-form-item>
        <el-form-item label="执行摘要">
          <el-input v-model="form.executionSummary" type="textarea" :rows="2" placeholder="录入真实执行摘要后完成执行状态" />
        </el-form-item>
        <el-form-item>
          <el-button :disabled="!canCompleteExecution" @click="completeExecution">完成执行状态</el-button>
        </el-form-item>
        <el-form-item label="症状/依据">
          <el-input v-model="form.symptom" placeholder="供 AI 辅助生成使用，不替代人工结果" />
        </el-form-item>
        <el-form-item label="AI 初步报告">
          <el-button :icon="MagicStick" type="warning" :disabled="!canRequestAi" @click="generateAiReport">生成初步报告</el-button>
          <el-button :disabled="!aiReport?.id" @click="reviewAiReport">人工复核采纳</el-button>
        </el-form-item>
        <el-form-item v-if="!isLab" label="影像编号">
          <el-input v-model="form.imageId" placeholder="填写真实影像附件或设备编号后再调用影像分析" />
        </el-form-item>
        <el-form-item v-if="!isLab" label="影像分析">
          <el-button :icon="MagicStick" type="warning" :disabled="!canRequestAi" @click="generateImageAnalysis">生成影像分析</el-button>
          <el-button :disabled="!imageAnalysis?.id" @click="reviewImageAnalysis">人工复核采纳</el-button>
        </el-form-item>
        <el-form-item label="AI 复核意见">
          <el-input v-model="form.reportReviewComment" placeholder="报告复核意见" />
        </el-form-item>
        <el-form-item v-if="!isLab" label="影像复核意见">
          <el-input v-model="form.imageReviewComment" placeholder="影像复核意见" />
        </el-form-item>
        <el-form-item label="最终结果">
          <el-input v-model="form.resultContent" type="textarea" :rows="3" placeholder="医技人员确认后的最终结果" />
        </el-form-item>
        <el-form-item label="结论">
          <el-input v-model="form.conclusion" placeholder="最终结论" />
        </el-form-item>
        <el-form-item>
          <el-button type="success" :disabled="!canSubmitFinal" @click="submitFinalResult">保存最终结果并回流</el-button>
        </el-form-item>
      </el-form>
    </section>
  </div>
</template>
