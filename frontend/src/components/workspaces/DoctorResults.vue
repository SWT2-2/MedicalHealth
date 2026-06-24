<script setup lang="ts">
import { computed, ref } from "vue";
import { Refresh } from "@element-plus/icons-vue";
import { medicalTechApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";
import PatientSummary from "../common/PatientSummary.vue";

const props = defineProps<{ mode: string }>();
const workflow = useWorkflowStore();
const results = ref<any[]>([]);
const title = computed(() => props.mode === "LAB_TEST" ? "检验结果" : "检查结果");

async function load() {
  if (!workflow.visitCase) await workflow.loadVisitCase();
  results.value = await medicalTechApi.visitResults(workflow.visitCase!.id);
}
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
        <el-button :icon="Refresh" type="primary" @click="load">查看结果</el-button>
      </div>
      <DataTable
        :rows="results"
        :columns="[
          { prop: 'taskId', label: '任务ID', width: 90 },
          { prop: 'taskType', label: '类型' },
          { prop: 'itemName', label: '项目名称' },
          { prop: 'resultContent', label: '结果' },
          { prop: 'conclusion', label: '结论' }
        ]"
      />
    </section>
  </div>
</template>
