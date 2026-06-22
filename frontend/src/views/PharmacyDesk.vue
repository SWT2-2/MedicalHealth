<script setup lang="ts">
import { Box, RefreshLeft } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useClinicStore } from '../stores/clinic'

const clinic = useClinicStore()
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-5">
      <PanelHeader eyebrow="Dispense Queue" title="待发药队列">
        <el-button :icon="Box" type="success" @click="clinic.dispense">确认发药</el-button>
      </PanelHeader>
      <div class="task-card active">
        <span>{{ clinic.pharmacy.orderId }}</span>
        <strong>{{ clinic.patient.name }} / {{ clinic.prescription.id }}</strong>
        <p>{{ clinic.pharmacy.status }} · {{ clinic.pharmacy.prepareLine }}</p>
      </div>
      <el-alert title="药房只消费 PrescriptionPaidEvent 建单，避免支付事件双源触发。" type="info" :closable="false" />
    </section>

    <section class="work-card span-7">
      <PanelHeader eyebrow="Medicine Basket" title="处方明细与库存">
        <el-button :icon="RefreshLeft">申请退药</el-button>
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
    </section>

    <section class="work-card span-12">
      <PanelHeader eyebrow="Automation Line" title="模拟自动配药状态" />
      <div class="dispense-line">
        <span class="line-dot done">审方</span>
        <span class="line-dot done">打印标签</span>
        <span class="line-dot done">自动配药</span>
        <span class="line-dot done">药师核对</span>
        <span class="line-dot done">窗口发药</span>
      </div>
    </section>
  </div>
</template>
