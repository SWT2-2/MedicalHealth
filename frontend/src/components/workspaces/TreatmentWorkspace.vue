<script setup lang="ts">
import { computed, reactive, ref, watch, onMounted } from "vue";
import { DocumentChecked, Refresh, Select, VideoPlay } from "@element-plus/icons-vue";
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
const form = reactive({
  executionContent: "",
  materialsUsed: "",
  executionSummary: ""
});
const selectedTask = computed(() => workflow.treatmentTasks.find((task) => task.id === selectedTaskId.value) || workflow.treatmentTasks[0]);
const canAccept = computed(() => selectedTask.value?.status === "CREATED");
const canStart = computed(() => selectedTask.value?.status === "ACCEPTED");
const canRecord = computed(() => selectedTask.value?.status === "IN_PROGRESS"
  && form.executionContent.trim().length > 0);
const canComplete = computed(() => selectedTask.value?.status === "IN_PROGRESS"
  && form.executionSummary.trim().length > 0);

function selectTask(row: TreatmentTask) {
  selectedTaskId.value = row.id;
  loadRecords();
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

watch(selectedTask, (task) => {
  if (!task) return;
  form.executionContent = "";
  form.materialsUsed = "";
  form.executionSummary = task.executionSummary || "";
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
      </el-form>
      <DataTable
        :rows="executionRecords"
        :columns="[
          { prop: 'id', label: '记录ID', width: 90 },
          { prop: 'executionContent', label: '处置内容' },
          { prop: 'materialsUsed', label: '材料' },
          { prop: 'recordStatus', label: '状态' }
        ]"
      />
    </section>
  </div>
</template>
