<script setup lang="ts">
import { computed, onMounted } from "vue";
import { CirclePlus, DocumentChecked, MagicStick, Money, Refresh } from "@element-plus/icons-vue";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";
import PatientSummary from "../common/PatientSummary.vue";

const workflow = useWorkflowStore();
const total = computed(() => workflow.prescription?.totalAmount || workflow.medicines.slice(0, 1).reduce((sum, item) => sum + Number(item.price || 0), 0));
const review = computed(() => workflow.prescriptionAiReview || workflow.prescription?.aiReview);

onMounted(() => {
  if (!workflow.medicines.length) workflow.loadCatalogItems();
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
        <h2 class="section-title">开设处方</h2>
        <el-tag type="success">处方金额 {{ Number(total || 0).toFixed(2) }} 元</el-tag>
        <el-button :icon="Refresh" @click="workflow.loadCatalogItems()">搜索药品</el-button>
        <el-button :icon="CirclePlus" type="primary" @click="workflow.createPrescription()">开立处方</el-button>
        <el-button :icon="MagicStick" type="warning" @click="workflow.generatePrescriptionAiReview()">生成 AI 审核意见</el-button>
        <el-button :icon="DocumentChecked" type="primary" @click="workflow.confirmReviewedPrescription()">医生确认处方</el-button>
        <el-button :icon="Money" type="success" @click="workflow.refreshBills(false, { patientId: workflow.patient.patientId })">刷新收费状态</el-button>
      </div>
      <DataTable
        :rows="workflow.medicines"
        :columns="[
          { prop: 'id', label: '药品编码', width: 100 },
          { prop: 'genericName', label: '药品名称' },
          { prop: 'specification', label: '药品规格' },
          { prop: 'packageUnit', label: '包装单位' },
          { prop: 'manufacturer', label: '生产厂家' },
          { prop: 'price', label: '单价' }
        ]"
      />
    </section>

    <section v-if="workflow.prescription" class="surface section">
      <h2 class="section-title">处方状态</h2>
      <el-descriptions :column="4" border>
        <el-descriptions-item label="处方ID">{{ workflow.prescription.id }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ workflow.prescription.status }}</el-descriptions-item>
        <el-descriptions-item label="收费单">{{ workflow.prescription.chargeBillId || '-' }}</el-descriptions-item>
        <el-descriptions-item label="操作">
          <el-button size="small" :icon="MagicStick" @click="workflow.generatePrescriptionAiReview()">AI 审核</el-button>
          <el-button size="small" :icon="DocumentChecked" type="primary" @click="workflow.confirmReviewedPrescription()">医生确认</el-button>
        </el-descriptions-item>
      </el-descriptions>
      <el-alert
        v-if="review"
        class="review-alert"
        type="warning"
        :closable="false"
        title="AI 审核意见仅供医生确认前参考"
        :description="`${review.riskLevel || '-'}：${review.medicationSuggestions || ''} ${review.interactionWarnings || ''}`"
      />
    </section>
  </div>
</template>

<style scoped>
.review-alert {
  margin-top: 16px;
}
</style>
