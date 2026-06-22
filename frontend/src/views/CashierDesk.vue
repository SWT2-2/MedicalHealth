<script setup lang="ts">
import { DocumentChecked, Money, Tickets } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useClinicStore } from '../stores/clinic'

const clinic = useClinicStore()

const billRows = [
  { type: '挂号', amount: 25, status: 'PAID', bill: clinic.registration.chargeBillId },
  { type: '检查检验', amount: 96.5, status: 'PAID', bill: 'BILL-MT-3308' },
  { type: '处置', amount: 38, status: 'PAID', bill: 'BILL-TRT-5512' },
  { type: '处方', amount: 127, status: 'PAID', bill: 'BILL-RX-2188' },
]
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-8">
      <PanelHeader eyebrow="Billing" title="收费记录">
        <el-button :icon="Money" type="primary">模拟支付</el-button>
      </PanelHeader>
      <el-table :data="billRows" size="small" class="clean-table">
        <el-table-column prop="bill" label="收费单" />
        <el-table-column prop="type" label="业务类型" />
        <el-table-column prop="amount" label="金额" width="100" />
        <el-table-column prop="status" label="状态" width="110">
          <template #default="{ row }"><el-tag type="success">{{ row.status }}</el-tag></template>
        </el-table-column>
      </el-table>
    </section>

    <section class="work-card span-4">
      <PanelHeader eyebrow="Invoice" title="发票与补打">
        <el-button :icon="Tickets">补打</el-button>
      </PanelHeader>
      <div class="receipt-box">
        <span>{{ clinic.bill.invoiceNo }}</span>
        <strong>{{ clinic.bill.total }} 元</strong>
        <p>挂号、检查检验、处置与处方费用均已纳入本日结。</p>
      </div>
    </section>

    <section class="work-card span-5">
      <PanelHeader eyebrow="Refund" title="退款处理" />
      <div class="status-stack">
        <div><span>退号</span><strong>无申请</strong></div>
        <div><span>处方退款</span><strong>{{ clinic.bill.refund }}</strong></div>
        <div><span>退药联动</span><strong>{{ clinic.pharmacy.returnStatus }}</strong></div>
      </div>
    </section>

    <section class="work-card span-7">
      <PanelHeader eyebrow="Settlement" title="门诊收费日结">
        <el-button :icon="DocumentChecked" type="success">确认日结</el-button>
      </PanelHeader>
      <div class="settlement-board">
        <article><span>收入</span><strong>286.50</strong><p>4 张收费单</p></article>
        <article><span>退款</span><strong>0.00</strong><p>0 张退款单</p></article>
        <article><span>状态</span><strong>{{ clinic.bill.settlement }}</strong><p>可导出 CSV</p></article>
      </div>
    </section>
  </div>
</template>
