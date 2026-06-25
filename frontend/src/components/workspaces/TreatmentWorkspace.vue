<script setup lang="ts">
import { computed, onMounted } from "vue";
import { DocumentChecked, Refresh, VideoPlay } from "@element-plus/icons-vue";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";

const props = defineProps<{ pageKey: string }>();
const workflow = useWorkflowStore();
const title = computed(() => props.pageKey.includes("management") ? "处置管理" : props.pageKey.includes("result") ? "录入处置结果" : "处置申请");

onMounted(() => workflow.refreshTreatmentTasks());
</script>

<template>
  <div class="page">
    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">{{ title }}</h2>
        <el-input placeholder="请输入患者病历号" style="max-width: 220px" />
        <el-input placeholder="请输入患者姓名" style="max-width: 220px" />
        <el-button :icon="Refresh" @click="workflow.refreshTreatmentTasks()">查询</el-button>
        <el-button :icon="VideoPlay" type="primary" @click="workflow.completeTreatmentTask()">执行处置</el-button>
        <el-button :icon="DocumentChecked" type="success" @click="workflow.completeTreatmentTask()">录入结果</el-button>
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
      />
    </section>
    <section class="surface section">
      <h2 class="section-title">处置记录</h2>
      <el-form label-width="120px">
        <el-form-item label="处置内容">
          <el-input type="textarea" :rows="3" model-value="完成雾化吸入一次，患者耐受良好。" />
        </el-form-item>
        <el-form-item label="材料使用">
          <el-input model-value="雾化面罩、雾化药液" />
        </el-form-item>
      </el-form>
    </section>
  </div>
</template>
