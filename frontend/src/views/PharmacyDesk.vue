<script setup lang="ts">
import { computed } from 'vue'
import { Box, RefreshLeft } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useClinicStore } from '../stores/clinic'
import { usePharmacyStore } from '../stores/pharmacy'

const clinic = useClinicStore()
const pharmacy = usePharmacyStore()

const lineSteps = computed(() => [
  { label: '审方', done: Boolean(clinic.prescription.status) },
  { label: '打印标签', done: ['PREPARING', 'READY', 'DISPENSED'].includes(clinic.pharmacy.status) },
  { label: '配药', done: ['READY', 'DISPENSED'].includes(clinic.pharmacy.status) },
  { label: '药师核对', done: ['READY', 'DISPENSED'].includes(clinic.pharmacy.status) },
  { label: '窗口发药', done: clinic.pharmacy.status === 'DISPENSED' },
])
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-5">
      <PanelHeader eyebrow="发药队列" title="待发药队列">
        <div class="button-row">
          <el-button :loading="pharmacy.loading" :disabled="pharmacy.loading" @click="pharmacy.loadQueue">刷新</el-button>
          <el-button
            :loading="pharmacy.actionLoading.prepare"
            :disabled="pharmacy.actionLoading.prepare || !clinic.pharmacy.orderId"
            @click="pharmacy.prepare(clinic.pharmacy.orderId)"
          >
            配药
          </el-button>
          <el-button
            :icon="Box"
            type="success"
            :loading="clinic.actionLoading.dispense || pharmacy.actionLoading.dispense"
            :disabled="(clinic.actionLoading.dispense || pharmacy.actionLoading.dispense) || !clinic.pharmacy.orderId"
            @click="pharmacy.dispense(clinic.pharmacy.orderId)"
          >
            确认发药
          </el-button>
        </div>
      </PanelHeader>
      <div v-if="clinic.pharmacy.orderId" class="task-card active">
        <span>{{ clinic.pharmacy.orderId }}</span>
        <strong>{{ clinic.patient.name || '未命名患者' }} · {{ clinic.prescription.id || '-' }}</strong>
        <p>{{ clinic.pharmacy.status || '-' }} · {{ clinic.pharmacy.prepareLine || '-' }}</p>
      </div>
      <div v-else class="empty-panel compact">
        <strong>暂无待发药处方</strong>
        <span>缴费完成后的发药单会进入药房队列。</span>
      </div>
      <el-alert title="发药确认会提交到药房服务，提交期间不可重复操作。" type="info" :closable="false" />
    </section>

    <section class="work-card span-7">
      <PanelHeader eyebrow="处方库存" title="处方明细与库存">
        <div class="button-row">
          <el-button :loading="pharmacy.actionLoading.inventory" :disabled="pharmacy.actionLoading.inventory" @click="pharmacy.createInventory">维护药库</el-button>
          <el-button
            :icon="RefreshLeft"
            :loading="pharmacy.actionLoading.return"
            :disabled="pharmacy.actionLoading.return || !clinic.pharmacy.orderId"
            @click="pharmacy.requestReturn(clinic.pharmacy.orderId)"
          >
            申请退药
          </el-button>
          <el-button
            :loading="pharmacy.actionLoading.completeReturn"
            :disabled="pharmacy.actionLoading.completeReturn || !pharmacy.selectedReturnId"
            @click="pharmacy.completeReturn()"
          >
            完成退药
          </el-button>
        </div>
      </PanelHeader>
      <el-table :data="clinic.prescription.items" size="small" class="clean-table">
        <el-table-column prop="name" label="药品" />
        <el-table-column prop="dose" label="剂量" />
        <el-table-column prop="frequency" label="用法" />
        <el-table-column prop="days" label="天数" width="90" />
        <el-table-column label="库存" width="100">
          <template #default>
            <el-tag type="success">充足</el-tag>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="!clinic.prescription.items.length" class="empty-panel compact mt">
        <strong>暂无处方明细</strong>
        <span>处方支付后将展示药品、剂量与库存校验结果。</span>
      </div>
      <div v-if="pharmacy.inventory.length" class="inventory-strip mt">
        <article v-for="item in pharmacy.inventory.slice(0, 3)" :key="String(item.id || item.inventoryId || item.drugName)">
          <span>{{ item.drugName }}</span>
          <strong>{{ item.stockQuantity || 0 }} {{ item.unit || '' }}</strong>
        </article>
      </div>
    </section>

    <section class="work-card span-12">
      <PanelHeader eyebrow="配药状态" title="自动配药线状态" />
      <div class="dispense-line">
        <span v-for="step in lineSteps" :key="step.label" :class="['line-dot', { done: step.done }]">{{ step.label }}</span>
      </div>
    </section>
  </div>
</template>
