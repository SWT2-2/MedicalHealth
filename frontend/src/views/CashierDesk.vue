<script setup lang="ts">
import { computed } from 'vue'
import { DocumentChecked, Money, Tickets } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useClinicStore } from '../stores/clinic'
import { useBillingPaymentStore } from '../stores/billingPayment'

const clinic = useClinicStore()
const billing = useBillingPaymentStore()

const billRows = computed(() => {
  if (!clinic.registration.chargeBillId) return []
  return [{
    type: clinic.registration.department || '门诊收费',
    amount: clinic.bill.total,
    status: clinic.registration.payment || '-',
    bill: clinic.registration.chargeBillId,
  }]
})
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-8">
      <PanelHeader eyebrow="Billing" title="收费记录">
        <el-button
          :icon="Money"
          type="primary"
          :loading="clinic.actionLoading.charge || billing.actionLoading.pay"
          :disabled="(clinic.actionLoading.charge || billing.actionLoading.pay) || !clinic.registration.chargeBillId"
          @click="billing.payBill(clinic.registration.chargeBillId)"
        >
          确认收费
        </el-button>
      </PanelHeader>
      <el-table :data="billRows" size="small" class="clean-table">
        <el-table-column prop="bill" label="收费单" />
        <el-table-column prop="type" label="业务类型" />
        <el-table-column prop="amount" label="金额" width="100" />
        <el-table-column prop="status" label="状态" width="110">
          <template #default="{ row }"><el-tag type="success">{{ row.status }}</el-tag></template>
        </el-table-column>
      </el-table>
      <div v-if="!billRows.length" class="empty-panel compact mt">
        <strong>暂无收费单</strong>
        <span>挂号或医嘱生成费用后将在此处处理收费。</span>
      </div>
    </section>

    <section class="work-card span-4">
      <PanelHeader eyebrow="Invoice" title="发票与补打">
        <div class="button-row">
          <el-button
            :icon="Tickets"
            :loading="billing.actionLoading.invoice"
            :disabled="billing.actionLoading.invoice || !clinic.registration.chargeBillId"
            @click="billing.issueInvoice(clinic.registration.chargeBillId)"
          >
            开票
          </el-button>
          <el-button
            :loading="billing.actionLoading.reprint"
            :disabled="billing.actionLoading.reprint || !(billing.selectedInvoiceId || clinic.bill.invoiceNo)"
            @click="billing.reprintInvoice()"
          >
            补打
          </el-button>
        </div>
      </PanelHeader>
      <div class="receipt-box">
        <span>{{ clinic.bill.invoiceNo || '-' }}</span>
        <strong>{{ clinic.bill.total }} 元</strong>
        <p>{{ clinic.bill.invoiceNo ? '当前发票可查询或补打。' : '收费完成并开票后显示发票号。' }}</p>
      </div>
    </section>

    <section class="work-card span-5">
      <PanelHeader eyebrow="Refund" title="退款处理">
        <div class="button-row">
          <el-button
            :loading="billing.actionLoading.refund"
            :disabled="billing.actionLoading.refund || !clinic.registration.chargeBillId"
            @click="billing.applyRefund(clinic.registration.chargeBillId)"
          >
            申请退费
          </el-button>
          <el-button
            :loading="billing.actionLoading.rejectRefund"
            :disabled="billing.actionLoading.rejectRefund || !billing.selectedRefundId"
            @click="billing.rejectRefund()"
          >
            驳回复核
          </el-button>
        </div>
      </PanelHeader>
      <div class="status-stack">
        <div><span>退号</span><strong>-</strong></div>
        <div><span>处方退款</span><strong>{{ clinic.bill.refund || '-' }}</strong></div>
        <div><span>退药联动</span><strong>{{ clinic.pharmacy.returnStatus || '-' }}</strong></div>
        <div><span>退费单</span><strong>{{ billing.selectedRefundId || '-' }}</strong></div>
      </div>
    </section>

    <section class="work-card span-7">
      <PanelHeader eyebrow="Settlement" title="门诊收费日结">
        <div class="button-row">
          <el-button
            :loading="billing.actionLoading.settlement"
            :disabled="billing.actionLoading.settlement"
            @click="billing.createSettlement"
          >
            创建日结
          </el-button>
          <el-button
            :icon="DocumentChecked"
            type="success"
            :loading="billing.actionLoading.confirmSettlement"
            :disabled="billing.actionLoading.confirmSettlement || !billing.selectedSettlementId"
            @click="billing.confirmSettlement()"
          >
            确认日结
          </el-button>
          <el-button
            :loading="billing.actionLoading.exportSettlement"
            :disabled="billing.actionLoading.exportSettlement || !billing.selectedSettlementId"
            @click="billing.exportSettlement()"
          >
            导出
          </el-button>
        </div>
      </PanelHeader>
      <div class="settlement-board">
        <article><span>收入</span><strong>{{ clinic.bill.paid.toFixed(2) }}</strong><p>{{ billRows.length }} 张收费单</p></article>
        <article><span>退款</span><strong>{{ clinic.bill.refund || '-' }}</strong><p>以退费接口返回为准</p></article>
        <article><span>状态</span><strong>{{ clinic.bill.settlement || billing.selectedSettlementId || '-' }}</strong><p>日结创建后可确认和导出</p></article>
      </div>
    </section>
  </div>
</template>
