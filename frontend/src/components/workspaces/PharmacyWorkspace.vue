<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { Refresh, Sell, Switch } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { pharmacyApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";

const props = defineProps<{ pageKey: string }>();
const workflow = useWorkflowStore();
const inventory = ref<any[]>([]);
const title = computed(() => props.pageKey.includes("inventory") ? "药库管理" : props.pageKey.includes("return") ? "药房退药" : props.pageKey.includes("transactions") ? "交易记录" : "药房发药");

async function refresh() {
  await workflow.refreshPharmacy();
  if (props.pageKey.includes("inventory") || props.pageKey.includes("transactions")) {
    inventory.value = await pharmacyApi.inventory();
  }
}

async function returnFirst() {
  const order = workflow.selectedDispenseOrder;
  if (!order) {
    ElMessage.info("暂无可退药订单");
    return;
  }
  await pharmacyApi.returnOrder(order.id);
  ElMessage.success("退药申请已提交");
  await refresh();
}

onMounted(refresh);
</script>

<template>
  <div class="page">
    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">{{ title }}</h2>
        <el-input placeholder="请输入患者病历号" style="max-width: 220px" />
        <el-input placeholder="请输入患者姓名" style="max-width: 220px" />
        <el-button :icon="Refresh" @click="refresh">查询</el-button>
        <el-button v-if="!pageKey.includes('inventory')" :icon="Sell" type="primary" @click="workflow.dispenseSelected()">发药</el-button>
        <el-button v-if="pageKey.includes('return')" :icon="Switch" type="warning" @click="returnFirst">退药</el-button>
      </div>
      <DataTable
        v-if="!pageKey.includes('inventory')"
        :rows="workflow.dispenseOrders"
        :columns="[
          { prop: 'id', label: '编号', width: 90 },
          { prop: 'prescriptionId', label: '处方ID' },
          { prop: 'patientName', label: '患者姓名' },
          { prop: 'status', label: '状态' }
        ]"
      />
      <DataTable
        v-else
        :rows="inventory"
        :columns="[
          { prop: 'id', label: '编号', width: 90 },
          { prop: 'drugName', label: '药品名称' },
          { prop: 'stockQuantity', label: '库存' },
          { prop: 'status', label: '状态' }
        ]"
      />
    </section>
  </div>
</template>
