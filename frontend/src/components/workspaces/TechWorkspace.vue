<script setup lang="ts">
import { computed, onMounted } from "vue";
import { DocumentChecked, MagicStick, Refresh, VideoPlay } from "@element-plus/icons-vue";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";

const props = defineProps<{ mode: string; pageKey: string }>();
const workflow = useWorkflowStore();
const isLab = computed(() => props.mode === "LAB_TEST");
const rows = computed(() => isLab.value ? workflow.labTasks : workflow.examTasks);
const pageTitle = computed(() => isLab.value ? "检验工作台" : "检查工作台");

async function complete() {
  await workflow.completeMedicalTask(isLab.value ? "LAB_TEST" : "EXAMINATION");
}

function refreshCurrentTasks() {
  return workflow.refreshMedicalTechTasks(isLab.value ? "LAB_TEST" : "EXAMINATION");
}

onMounted(() => refreshCurrentTasks());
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
        <strong>{{ rows[0]?.id || '-' }}</strong>
      </div>
      <div class="metric">
        <span class="muted">任务类型</span>
        <strong>{{ isLab ? '检验' : '检查' }}</strong>
      </div>
      <div class="metric">
        <span class="muted">AI 辅助</span>
        <strong>启用</strong>
      </div>
    </section>

    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">{{ pageTitle }}</h2>
        <el-input placeholder="请输入患者病历号" style="max-width: 220px" />
        <el-input placeholder="请输入患者姓名" style="max-width: 220px" />
        <el-button :icon="Refresh" @click="refreshCurrentTasks">查询</el-button>
        <el-button :icon="VideoPlay" type="primary" @click="complete">执行{{ isLab ? '检验' : '检查' }}</el-button>
        <el-button :icon="MagicStick" type="warning" @click="complete">AI 报告并提交结果</el-button>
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
            <el-button size="small" type="primary" :icon="DocumentChecked" @click="complete">结果提交</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>

    <section class="surface section">
      <h2 class="section-title">结果录入</h2>
      <el-form label-width="120px">
        <el-form-item label="科室选择">
          <el-input :model-value="isLab ? '检验科' : '放射/心电科'" />
        </el-form-item>
        <el-form-item label="医生选择">
          <el-input :model-value="isLab ? '检验医生' : '检查医生'" />
        </el-form-item>
        <el-form-item label="结果">
          <el-input type="textarea" :rows="3" :model-value="isLab ? '白细胞计数轻度升高，结合临床。' : '未见明显急性异常。'" />
        </el-form-item>
      </el-form>
    </section>
  </div>
</template>
