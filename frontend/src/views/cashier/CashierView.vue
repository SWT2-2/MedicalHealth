<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { Coin, CreditCard, Document, Download, Refresh, Tickets, Warning } from '@element-plus/icons-vue'
import NotificationCenter from '@/components/NotificationCenter.vue'
import { useAuthStore } from '@/stores/auth'
import { useCashierStore } from '@/stores/cashier'

const auth = useAuthStore()
const cashier = useCashierStore()
const router = useRouter()

const flowSteps = computed(() => [
  { label: '收费单', value: cashier.chargeBillId ? `chargeBillId ${cashier.chargeBillId}` : '待加载', icon: Tickets },
  { label: '线下挂号', value: cashier.offlineRegistrationId ? `registrationId ${cashier.offlineRegistrationId}` : '待办理', icon: Tickets },
  { label: '收款', value: cashier.paymentRecordId ? `paymentRecordId ${cashier.paymentRecordId}` : cashier.billStatus, icon: CreditCard },
  { label: '退款', value: cashier.refundId ? `refundId ${cashier.refundId}` : '待处理', icon: Warning },
  { label: '发票', value: cashier.invoiceId ? `invoiceId ${cashier.invoiceId}` : '待开票', icon: Document },
  { label: '日结', value: cashier.settlementId ? `settlementId ${cashier.settlementId}` : '待日结', icon: Download },
])

onMounted(() => {
  if (!cashier.bills.length) {
    void cashier.load()
  }
})

async function logout() {
  await auth.logout()
  await router.push('/login')
}
</script>

<template>
  <main class="role-page cashier-page">
    <header class="role-topbar">
      <div class="role-title">
        <span class="role-icon"><el-icon><Coin /></el-icon></span>
        <div>
          <h1>收费员端</h1>
          <p>收费、退款、发票补打、日结调整与导出</p>
        </div>
      </div>
      <div class="topbar-actions">
        <NotificationCenter />
        <el-button :icon="Refresh" @click="cashier.load()">刷新收费单</el-button>
        <el-button @click="router.push('/workspace')">工作台</el-button>
        <el-button @click="logout">退出</el-button>
      </div>
    </header>

    <section class="journey-strip" aria-label="收费业务流程">
      <div v-for="step in flowSteps" :key="step.label" class="journey-step">
        <el-icon><component :is="step.icon" /></el-icon>
        <span>{{ step.label }}</span>
        <strong>{{ step.value }}</strong>
      </div>
    </section>

    <section class="role-layout">
      <div class="role-column">
        <section class="workflow-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Charge Bills</span>
              <h2>收费单列表和详情</h2>
            </div>
            <el-button
              data-testid="cashier-payment-invoice-flow"
              type="primary"
              :loading="cashier.loading"
              @click="cashier.runPaymentInvoiceFlow()"
            >
              收款并开票
            </el-button>
          </div>

          <el-table :data="cashier.bills" v-loading="cashier.loading" @row-click="(row) => { cashier.selectedBill = row }">
            <el-table-column prop="id" label="chargeBillId" width="132" />
            <el-table-column prop="billNo" label="收费单号" min-width="152" />
            <el-table-column prop="businessType" label="业务类型" width="128" />
            <el-table-column prop="patientId" label="patientId" width="112" />
            <el-table-column prop="totalAmount" label="金额" width="90" />
            <el-table-column prop="status" label="状态" width="112" />
          </el-table>
        </section>

        <section class="workflow-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Payment / Invoice</span>
              <h2>模拟收款、发票开具和补打</h2>
            </div>
            <el-tag effect="light" type="success" data-testid="cashier-bill-status">{{ cashier.billStatus }}</el-tag>
          </div>

          <el-descriptions :column="2" border>
            <el-descriptions-item label="chargeBillId"><span data-testid="cashier-charge-bill-id">{{ cashier.chargeBillId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="paymentRecordId"><span data-testid="cashier-payment-record-id">{{ cashier.paymentRecordId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="invoiceId"><span data-testid="cashier-invoice-id">{{ cashier.invoiceId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="printedCount"><span data-testid="cashier-invoice-printed-count">{{ cashier.invoice?.printedCount ?? '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="invoiceAmount">{{ cashier.invoice?.invoiceAmount || '-' }}</el-descriptions-item>
            <el-descriptions-item label="invoiceStatus">{{ cashier.invoice?.status || '-' }}</el-descriptions-item>
          </el-descriptions>
        </section>
      </div>

      <aside class="role-column">
        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Offline Registration</span>
              <h2>线下挂号和退号</h2>
            </div>
            <el-button
              data-testid="cashier-offline-registration-flow"
              type="primary"
              :loading="cashier.loading"
              @click="cashier.runOfflineRegistrationFlow()"
            >
              办理挂号
            </el-button>
          </div>
          <el-form label-position="top" class="review-form">
            <el-form-item label="患者 ID">
              <el-input v-model="cashier.offlineRegistrationForm.patientId" />
            </el-form-item>
            <el-form-item label="医生档案 ID">
              <el-input v-model="cashier.offlineRegistrationForm.doctorProfileId" />
            </el-form-item>
            <el-form-item label="退号原因">
              <el-input v-model="cashier.offlineRegistrationForm.cancelReason" />
            </el-form-item>
          </el-form>
          <dl class="id-list">
            <div><dt>registrationId</dt><dd data-testid="cashier-offline-registration-id">{{ cashier.offlineRegistrationId || '-' }}</dd></div>
            <div><dt>chargeBillId</dt><dd>{{ cashier.offlineRegistration?.chargeBillId || '-' }}</dd></div>
            <div><dt>registrationStatus</dt><dd>{{ cashier.offlineRegistration?.status || '-' }}</dd></div>
            <div><dt>cancelledStatus</dt><dd data-testid="cashier-offline-cancel-status">{{ cashier.cancelledRegistration?.status || '-' }}</dd></div>
          </dl>
          <el-button
            data-testid="cashier-offline-cancel"
            :disabled="!cashier.offlineRegistrationId"
            :loading="cashier.loading"
            @click="cashier.cancelOfflineRegistration()"
          >
            退号
          </el-button>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Refund</span>
              <h2>退款审核、驳回和人工关闭</h2>
            </div>
            <el-button
              data-testid="cashier-refund-flow"
              type="warning"
              :disabled="!cashier.chargeBillId"
              :loading="cashier.loading"
              @click="cashier.runRefundFlow()"
            >
              处理退款
            </el-button>
          </div>
          <dl class="id-list">
            <div><dt>approvedRefundId</dt><dd data-testid="cashier-refund-id">{{ cashier.approvedRefund?.id || '-' }}</dd></div>
            <div><dt>approvedStatus</dt><dd data-testid="cashier-refund-status">{{ cashier.approvedRefund?.status || '-' }}</dd></div>
            <div><dt>rejectedStatus</dt><dd data-testid="cashier-refund-rejected-status">{{ cashier.rejectedRefund?.status || '-' }}</dd></div>
            <div><dt>manualClosedStatus</dt><dd data-testid="cashier-refund-manual-status">{{ cashier.manualClosedRefund?.status || '-' }}</dd></div>
          </dl>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Settlement</span>
              <h2>门诊收费日结</h2>
            </div>
            <el-button
              data-testid="cashier-settlement-flow"
              type="success"
              :loading="cashier.loading"
              @click="cashier.runSettlementFlow()"
            >
              日结并导出
            </el-button>
          </div>
          <div class="status-list">
            <div><span>settlementId</span><strong data-testid="cashier-settlement-id">{{ cashier.settlementId || '-' }}</strong></div>
            <div><span>status</span><strong data-testid="cashier-settlement-status">{{ cashier.settlement?.status || '-' }}</strong></div>
            <div><span>queriedStatus</span><strong data-testid="cashier-settlement-query-status">{{ cashier.settlementDetail?.status || '-' }}</strong></div>
            <div><span>paidAmount</span><strong>{{ cashier.settlementDetail?.totalPaidAmount ?? '-' }}</strong></div>
            <div><span>refundCount</span><strong>{{ cashier.settlementDetail?.refundCount ?? '-' }}</strong></div>
            <div><span>adjustmentReason</span><strong>{{ cashier.settlement?.adjustmentReason || '-' }}</strong></div>
            <div><span>exportFormat</span><strong data-testid="cashier-settlement-export-format">{{ cashier.settlement?.exportFormat || '-' }}</strong></div>
            <div><span>exportCount</span><strong>{{ cashier.settlement?.exportCount ?? '-' }}</strong></div>
          </div>
          <el-table
            :data="cashier.settlements"
            data-testid="cashier-settlement-list"
            size="small"
            empty-text="暂无日结记录"
          >
            <el-table-column prop="id" label="settlementId" width="120" />
            <el-table-column prop="settlementDate" label="日期" width="120" />
            <el-table-column prop="status" label="状态" width="118" />
            <el-table-column prop="totalPaidAmount" label="实收" width="100" />
            <el-table-column prop="refundCount" label="退款数" width="100" />
            <el-table-column prop="exportCount" label="导出数" width="100" />
          </el-table>
        </section>
      </aside>
    </section>
  </main>
</template>
