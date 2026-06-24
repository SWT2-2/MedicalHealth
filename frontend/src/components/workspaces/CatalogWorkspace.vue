<script setup lang="ts">
import { onMounted, ref } from "vue";
import dayjs from "dayjs";
import { Calendar, Refresh } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { catalogApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";

const workflow = useWorkflowStore();
const departments = ref<any[]>([]);
const templates = ref<any[]>([]);
const suggestion = ref<any>();

async function load() {
  await workflow.loadCatalogItems();
  departments.value = await catalogApi.departments();
  const page = await catalogApi.prescriptionTemplates();
  templates.value = page.items || [];
}

async function scheduleSuggestion() {
  const departmentId = workflow.visitCase?.departmentId || departments.value[0]?.id || 1;
  suggestion.value = await catalogApi.createScheduleSuggestion({
    departmentId,
    startDate: dayjs().add(1, "day").format("YYYY-MM-DD"),
    endDate: dayjs().add(2, "day").format("YYYY-MM-DD"),
    doctorProfileIds: [workflow.visitCase?.doctorProfileId || 101],
    constraints: { targetDailyQuota: 30, preferMorning: true },
    stream: false
  });
  await catalogApi.checkScheduleConflicts(suggestion.value.id);
  ElMessage.success("AI 排班建议已生成");
}

onMounted(load);
</script>

<template>
  <div class="page">
    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">基础数据与 AI 排班</h2>
        <el-button :icon="Refresh" @click="load">刷新</el-button>
        <el-button :icon="Calendar" type="primary" @click="scheduleSuggestion">生成排班建议</el-button>
      </div>
    </section>
    <section class="grid-2">
      <div class="surface section">
        <h2 class="section-title">科室</h2>
        <DataTable :rows="departments" :columns="[{ prop: 'id', label: '编号', width: 90 }, { prop: 'name', label: '科室名称' }, { prop: 'status', label: '状态' }]" />
      </div>
      <div class="surface section">
        <h2 class="section-title">处方模板</h2>
        <DataTable :rows="templates" :columns="[{ prop: 'id', label: '编号', width: 90 }, { prop: 'templateName', label: '模板名称' }, { prop: 'scope', label: '范围' }, { prop: 'status', label: '状态' }]" />
      </div>
    </section>
    <section v-if="suggestion" class="surface section">
      <h2 class="section-title">排班建议</h2>
      <pre class="json-box">{{ JSON.stringify(suggestion, null, 2) }}</pre>
    </section>
  </div>
</template>

<style scoped>
.json-box {
  max-height: 320px;
  overflow: auto;
  padding: 12px;
  border-radius: 8px;
  background: #0e2635;
  color: #e8f6fb;
}
</style>
