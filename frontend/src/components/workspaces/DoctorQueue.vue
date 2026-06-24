<script setup lang="ts">
import { onMounted } from "vue";
import { Phone, Refresh, User } from "@element-plus/icons-vue";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";
import PatientSummary from "../common/PatientSummary.vue";

defineProps<{ mode: string }>();
const workflow = useWorkflowStore();

async function refreshAll() {
  await workflow.refreshQueue();
}

async function callAndAccept() {
  await workflow.callAndAccept();
  await refreshAll();
}

onMounted(refreshAll);
</script>

<template>
  <div class="page">
    <section class="metrics">
      <div class="metric">
        <span class="muted">今日已看诊</span>
        <strong>{{ workflow.visitCase ? 1 : 0 }}</strong>
      </div>
      <div class="metric">
        <span class="muted">当前排队</span>
        <strong>{{ workflow.queue.length }}</strong>
      </div>
      <div class="metric">
        <span class="muted">当前挂号</span>
        <strong>{{ workflow.registration?.registrationNo || '-' }}</strong>
      </div>
      <div class="metric">
        <span class="muted">就诊单</span>
        <strong>{{ workflow.visitCase?.visitNo || '-' }}</strong>
      </div>
    </section>

    <section class="surface section">
      <div class="toolbar">
        <el-input placeholder="请输入患者病历号" style="max-width: 220px" />
        <el-input v-model="workflow.patient.realName" placeholder="请输入患者姓名" style="max-width: 220px" />
        <el-button :icon="Refresh" @click="refreshAll">查询</el-button>
        <el-button :icon="Phone" type="primary" @click="callAndAccept">叫号并接诊</el-button>
      </div>
    </section>

    <section class="surface section">
      <h2 class="section-title">患者信息</h2>
      <PatientSummary />
    </section>

    <section class="surface section">
      <h2 class="section-title">挂号患者列表</h2>
      <DataTable
        :rows="workflow.registrations"
        :columns="[
          { prop: 'id', label: '编号', width: 90 },
          { prop: 'registrationNo', label: '挂号单' },
          { prop: 'departmentName', label: '科室' },
          { prop: 'doctorName', label: '医生' },
          { prop: 'appointmentDate', label: '日期' },
          { prop: 'paymentStatus', label: '支付' },
          { prop: 'queueTicketId', label: '队列票' }
        ]"
      >
        <el-table-column label="操作" width="170">
          <template #default>
            <el-button size="small" :icon="User" type="primary" @click="callAndAccept">创建病历</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>
  </div>
</template>
