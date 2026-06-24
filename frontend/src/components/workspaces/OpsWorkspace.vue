<script setup lang="ts">
import { onMounted, ref } from "vue";
import { Refresh } from "@element-plus/icons-vue";
import { opsApi } from "../../api/services";
import DataTable from "../common/DataTable.vue";

const targets = ref<any[]>([]);
const outbox = ref<any[]>([]);
const inbox = ref<any[]>([]);

async function load() {
  const result = await Promise.allSettled([opsApi.targets(), opsApi.outbox(), opsApi.inbox()]);
  targets.value = result[0].status === "fulfilled" ? result[0].value : [];
  outbox.value = result[1].status === "fulfilled" ? result[1].value : [];
  inbox.value = result[2].status === "fulfilled" ? result[2].value : [];
}

onMounted(load);
</script>

<template>
  <div class="page">
    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">运维事件中心</h2>
        <el-button :icon="Refresh" type="primary" @click="load">刷新</el-button>
      </div>
    </section>
    <section class="grid-3">
      <div class="surface section">
        <h2 class="section-title">目标服务</h2>
        <DataTable :rows="targets" :columns="[{ prop: 'serviceName', label: '服务' }, { prop: 'status', label: '状态' }]" />
      </div>
      <div class="surface section">
        <h2 class="section-title">Outbox</h2>
        <DataTable :rows="outbox" :columns="[{ prop: 'id', label: '编号', width: 80 }, { prop: 'eventType', label: '事件' }, { prop: 'status', label: '状态' }]" />
      </div>
      <div class="surface section">
        <h2 class="section-title">Inbox</h2>
        <DataTable :rows="inbox" :columns="[{ prop: 'id', label: '编号', width: 80 }, { prop: 'eventType', label: '事件' }, { prop: 'status', label: '状态' }]" />
      </div>
    </section>
  </div>
</template>
