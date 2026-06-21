<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import {
  Box,
  Checked,
  DocumentChecked,
  FirstAidKit,
  Refresh,
  Sell,
  Switch,
  Tickets,
  Warning,
} from '@element-plus/icons-vue'
import NotificationCenter from '@/components/NotificationCenter.vue'
import { useAuthStore } from '@/stores/auth'
import { usePharmacyStore } from '@/stores/pharmacy'

const auth = useAuthStore()
const pharmacy = usePharmacyStore()
const router = useRouter()

const flowSteps = computed(() => [
  { label: '待发药队列', value: pharmacy.dispenseOrderId ? `dispenseOrderId ${pharmacy.dispenseOrderId}` : '待加载', icon: Tickets },
  { label: '配药', value: pharmacy.dispenseStatus === 'PREPARED' || pharmacy.dispenseStatus === 'DISPENSED' ? '已配药' : '待配药', icon: Box },
  { label: '发药', value: pharmacy.dispenseStatus, icon: Sell },
  { label: '退药', value: pharmacy.returnId ? `returnId ${pharmacy.returnId}` : '待申请', icon: Switch },
  { label: '药库', value: `${pharmacy.inventory.length} 项库存`, icon: FirstAidKit },
])

onMounted(() => {
  if (!pharmacy.orders.length) {
    void pharmacy.load('WAITING')
  }
})

async function logout() {
  await auth.logout()
  await router.push('/login')
}
</script>

<template>
  <main class="role-page pharmacy-page">
    <header class="role-topbar">
      <div class="role-title">
        <span class="role-icon"><el-icon><Box /></el-icon></span>
        <div>
          <h1>药房端</h1>
          <p>待发药队列、配药、发药、退药与药库状态</p>
        </div>
      </div>
      <div class="topbar-actions">
        <NotificationCenter />
        <el-button :icon="Refresh" @click="pharmacy.load(pharmacy.statusFilter)">刷新队列</el-button>
        <el-button @click="router.push('/workspace')">工作台</el-button>
        <el-button @click="logout">退出</el-button>
      </div>
    </header>

    <section class="journey-strip" aria-label="药房业务流程">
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
              <span class="section-kicker">Dispense Queue</span>
              <h2>待发药列表和详情</h2>
            </div>
            <el-segmented
              v-model="pharmacy.statusFilter"
              :options="['WAITING', 'PREPARED', 'DISPENSED']"
              @change="(value: string | number) => pharmacy.load(String(value))"
            />
          </div>

          <el-table :data="pharmacy.orders" v-loading="pharmacy.loading" @row-click="(row) => { pharmacy.selectedOrder = row }">
            <el-table-column prop="id" label="dispenseOrderId" width="150" />
            <el-table-column prop="dispenseNo" label="发药单号" min-width="156" />
            <el-table-column prop="prescriptionId" label="prescriptionId" width="138" />
            <el-table-column prop="patientId" label="patientId" width="110" />
            <el-table-column prop="paidAmount" label="金额" width="90" />
            <el-table-column prop="status" label="状态" width="120" />
          </el-table>
        </section>

        <section class="workflow-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Prepare / Dispense</span>
              <h2>配药与发药</h2>
            </div>
            <el-button
              data-testid="pharmacy-dispense-flow"
              type="primary"
              :loading="pharmacy.loading"
              @click="pharmacy.runDispenseFlow()"
            >
              配药并发药
            </el-button>
          </div>

          <el-descriptions :column="2" border>
            <el-descriptions-item label="dispenseOrderId"><span data-testid="pharmacy-dispense-order-id">{{ pharmacy.dispenseOrderId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="status"><span data-testid="pharmacy-dispense-status">{{ pharmacy.dispenseStatus }}</span></el-descriptions-item>
            <el-descriptions-item label="prescriptionId">{{ pharmacy.selectedOrder?.prescriptionId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="chargeBillId">{{ pharmacy.selectedOrder?.chargeBillId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="paymentRecordId">{{ pharmacy.selectedOrder?.paymentRecordId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="returnStatus">{{ pharmacy.returnStatus }}</el-descriptions-item>
          </el-descriptions>

          <div class="clinical-note">
            <strong>{{ pharmacy.selectedOrder?.items?.[0]?.drugName || '等待处方药品' }}</strong>
            <span>{{ pharmacy.selectedOrder?.items?.[0]?.usageMethod || '配药后会记录 preparedAt，发药后记录 dispensedAt。' }}</span>
          </div>
        </section>
      </div>

      <aside class="role-column">
        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Return</span>
              <h2>退药申请</h2>
            </div>
            <el-button
              data-testid="pharmacy-return-flow"
              type="warning"
              :disabled="!pharmacy.dispenseOrderId"
              :loading="pharmacy.loading"
              @click="pharmacy.runReturnFlow()"
            >
              申请退药
            </el-button>
          </div>
          <dl class="id-list">
            <div><dt>returnId</dt><dd data-testid="pharmacy-return-id">{{ pharmacy.returnId || '-' }}</dd></div>
            <div><dt>refundRecordId</dt><dd data-testid="pharmacy-refund-record-id">{{ pharmacy.refundRecordId || '-' }}</dd></div>
            <div><dt>returnStatus</dt><dd data-testid="pharmacy-return-status">{{ pharmacy.returnStatus }}</dd></div>
            <div><dt>reason</dt><dd>{{ pharmacy.returnRecord?.reason || '-' }}</dd></div>
          </dl>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Inventory</span>
              <h2>基础药库维护与自动配药</h2>
            </div>
            <el-icon><FirstAidKit /></el-icon>
          </div>
          <el-form label-position="top" class="review-form">
            <el-form-item label="药品名称">
              <el-input v-model="pharmacy.inventoryForm.drugName" data-testid="pharmacy-inventory-drug-name" />
            </el-form-item>
            <el-row :gutter="8">
              <el-col :span="9">
                <el-form-item label="药品ID">
                  <el-input-number v-model="pharmacy.inventoryForm.drugId" :min="1" controls-position="right" />
                </el-form-item>
              </el-col>
              <el-col :span="10">
                <el-form-item label="库存">
                  <el-input-number v-model="pharmacy.inventoryForm.stockQuantity" :min="0" controls-position="right" />
                </el-form-item>
              </el-col>
              <el-col :span="5">
                <el-form-item label="单位">
                  <el-input v-model="pharmacy.inventoryForm.unit" />
                </el-form-item>
              </el-col>
            </el-row>
            <el-checkbox v-model="pharmacy.inventoryForm.autoDispenseEnabled">自动配药</el-checkbox>
            <el-button class="wide-action" type="primary" :loading="pharmacy.loading" @click="pharmacy.saveInventory()">
              保存药库
            </el-button>
          </el-form>
          <el-table :data="pharmacy.inventory" empty-text="暂无药库数据">
            <el-table-column prop="drugName" label="药品" min-width="140" />
            <el-table-column prop="availableQuantity" label="可用" width="74" />
            <el-table-column prop="stockQuantity" label="总量" width="74" />
            <el-table-column prop="lockedQuantity" label="锁定" width="74" />
            <el-table-column prop="unit" label="单位" width="64" />
            <el-table-column label="自动" width="64">
              <template #default="{ row }">{{ row.autoDispenseEnabled ? '是' : '否' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="76">
              <template #default="{ row }">
                <el-button text type="danger" @click="pharmacy.disableInventory(row)">停用</el-button>
              </template>
            </el-table-column>
          </el-table>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Boundary</span>
              <h2>处方支付边界</h2>
            </div>
            <el-icon><Checked /></el-icon>
          </div>
          <div class="clinical-note">
            <strong>{{ pharmacy.selectedOrder?.prescriptionNo || '等待支付处方' }}</strong>
            <span>
              <el-icon><Warning /></el-icon>
              已支付处方进入药房发药队列，退药申请关联 refundRecordId 后由退款终态驱动完成。
            </span>
          </div>
        </section>
      </aside>
    </section>
  </main>
</template>
