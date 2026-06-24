<script setup lang="ts">
import { computed, onMounted } from "vue";
import { CirclePlus, Money, Refresh } from "@element-plus/icons-vue";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";
import PatientSummary from "../common/PatientSummary.vue";

const props = defineProps<{ orderType: "EXAMINATION" | "LAB_TEST" | "TREATMENT" }>();
const workflow = useWorkflowStore();
const title = computed(() => props.orderType === "EXAMINATION" ? "检查申请" : props.orderType === "LAB_TEST" ? "检验申请" : "处置申请");
const items = computed(() => workflow.medicalItems.filter((item) => item.itemType === props.orderType));

onMounted(() => {
  if (!workflow.medicalItems.length) workflow.loadCatalogItems();
});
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
        <el-tag type="success">目录项目 {{ items.length }}</el-tag>
        <el-button :icon="Refresh" @click="workflow.loadCatalogItems()">刷新目录</el-button>
        <el-button :icon="CirclePlus" type="primary" @click="workflow.createOrder(orderType)">新增项目并提交</el-button>
        <el-button :icon="Money" type="success" @click="workflow.refreshBills(true)">查看待缴费</el-button>
      </div>
      <DataTable
        :rows="items"
        :columns="[
          { prop: 'id', label: '编码', width: 90 },
          { prop: 'name', label: '项目名称' },
          { prop: 'itemType', label: '费用分类' },
          { prop: 'specification', label: '规格' },
          { prop: 'price', label: '单价' },
          { prop: 'status', label: '状态' }
        ]"
      />
      <el-form label-width="110px" class="order-form">
        <el-form-item label="目的要求">
          <el-input type="textarea" :rows="2" model-value="根据初诊情况完善辅助检查，结果回流门诊医生端。" />
        </el-form-item>
        <el-form-item label="部位">
          <el-input model-value="咽部/胸部/相关部位" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input model-value="医生审核后提交，患者缴费后进入执行科室。" />
        </el-form-item>
      </el-form>
    </section>
  </div>
</template>

<style scoped>
.order-form {
  margin-top: 16px;
}
</style>
