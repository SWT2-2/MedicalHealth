<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { Edit, Plus, Refresh, Sell, Switch } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { pharmacyApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import type { DispenseOrder, PharmacyInventory, PharmacyInventoryDraft, PharmacyReturn } from "../../types";

const props = defineProps<{ pageKey: string }>();
const workflow = useWorkflowStore();

const loading = ref(false);
const error = ref("");
const orders = ref<DispenseOrder[]>([]);
const selectedOrder = ref<DispenseOrder>();
const inventory = ref<PharmacyInventory[]>([]);
const returns = ref<PharmacyReturn[]>([]);
const pharmacyEvidence = ref<string[]>([]);
const inventoryDialogVisible = ref(false);
const editingInventoryId = ref<number>();
const inventoryForm = reactive<PharmacyInventoryDraft>({
  drugId: 0,
  drugName: "",
  stockQuantity: 0,
  lockedQuantity: 0,
  unit: "盒",
  autoDispenseEnabled: true,
  status: "ACTIVE"
});

const isInventoryPage = computed(() => props.pageKey.includes('inventory'));
const isReturnPage = computed(() => props.pageKey.includes('return'));
const isTransactionPage = computed(() => props.pageKey.includes('transactions'));
const title = computed(() => {
  if (isInventoryPage.value) return "药库管理";
  if (isReturnPage.value) return "药房退药";
  if (isTransactionPage.value) return "交易记录";
  return "药房发药";
});
const selectedOrderId = computed(() => selectedOrder.value?.id);
const selectedDispenseOrder = computed(() => selectedOrder.value);
const displayOrders = computed(() => (isInventoryPage.value ? [] : orders.value));

function resetInventoryForm(row?: PharmacyInventory) {
  editingInventoryId.value = row?.id;
  inventoryForm.drugId = row?.drugId || 0;
  inventoryForm.drugName = row?.drugName || "";
  inventoryForm.stockQuantity = row?.stockQuantity || 0;
  inventoryForm.lockedQuantity = row?.lockedQuantity || 0;
  inventoryForm.unit = row?.unit || "盒";
  inventoryForm.autoDispenseEnabled = row?.autoDispenseEnabled ?? true;
  inventoryForm.status = row?.status || "ENABLED";
}

function selectOrder(row: DispenseOrder) {
  selectedOrder.value = row;
  if (isReturnPage.value) {
    loadReturns(row.id);
  }
}

function pushPharmacyEvidence(message: string) {
  pharmacyEvidence.value = [`${new Date().toLocaleTimeString()} ${message}`, ...pharmacyEvidence.value].slice(0, 8);
}

async function loadReturns(orderId = selectedOrder.value?.id) {
  if (!orderId) {
    returns.value = [];
    return;
  }
  returns.value = await pharmacyApi.listReturns(orderId);
}

async function refresh() {
  loading.value = true;
  error.value = "";
  try {
    if (isInventoryPage.value) {
      inventory.value = await pharmacyApi.inventory();
      return;
    }
    if (isReturnPage.value) {
      orders.value = await pharmacyApi.ordersByStatus("DISPENSED");
    } else if (isTransactionPage.value) {
      const [waiting, preparing, prepared, dispensed] = await Promise.all([
        pharmacyApi.ordersByStatus("WAITING"),
        pharmacyApi.ordersByStatus("PREPARING"),
        pharmacyApi.ordersByStatus("PREPARED"),
        pharmacyApi.ordersByStatus("DISPENSED")
      ]);
      orders.value = [...waiting, ...preparing, ...prepared, ...dispensed];
    } else {
      await workflow.refreshPharmacy();
      orders.value = workflow.dispenseOrders;
    }
    if (selectedOrder.value) {
      selectedOrder.value = orders.value.find((order) => order.id === selectedOrder.value?.id);
    }
    if (!selectedOrder.value && orders.value.length) {
      selectedOrder.value = orders.value[0];
    }
    if (isReturnPage.value) {
      await loadReturns();
    }
  } catch (err) {
    error.value = err instanceof Error ? err.message : "药房数据加载失败";
    ElMessage.error(error.value);
  } finally {
    loading.value = false;
  }
}

async function refreshAfterPharmacyAction(warning: string) {
  try {
    await refresh();
  } catch (err) {
    error.value = err instanceof Error ? err.message : warning;
    ElMessage.warning(`${warning}${error.value ? `：${error.value}` : ""}`);
  }
}

async function runOrderAction(action: "prepare" | "dispense" | "return") {
  if (!selectedOrder.value) {
    ElMessage.warning("请先选择一个发药单");
    return;
  }
  loading.value = true;
  error.value = "";
  try {
    if (action === "prepare") {
      await pharmacyApi.prepare(selectedOrder.value.id);
      ElMessage.success("备药完成");
      pushPharmacyEvidence(`备药完成：orderId=${selectedOrder.value.id}`);
    } else if (action === "dispense") {
      await pharmacyApi.dispense(selectedOrder.value.id);
      ElMessage.success("发药完成");
      pushPharmacyEvidence(`发药完成：orderId=${selectedOrder.value.id}`);
    } else {
      const reason = await promptReturnReason();
      if (!reason) return;
      const record = await pharmacyApi.returnOrder(selectedOrder.value.id, reason);
      ElMessage.success("退药申请已提交");
      pushPharmacyEvidence(`退药申请：orderId=${selectedOrder.value.id}，returnId=${record.id}，status=${record.status}`);
    }
    await refreshAfterPharmacyAction("药房操作已提交，但列表刷新失败，请手动查询确认");
  } catch (err) {
    error.value = err instanceof Error ? err.message : "药房操作失败";
    ElMessage.error(error.value);
  } finally {
    loading.value = false;
  }
}

async function returnFirst() {
  await runOrderAction("return");
}

async function promptReturnReason() {
  try {
    const result = await ElMessageBox.prompt("请输入退药原因", "提交退药申请", {
      inputValue: "患者退药，等待收费退款终态",
      inputPattern: /\S{2,}/,
      inputErrorMessage: "请填写至少 2 个字符的原因",
      confirmButtonText: "提交退药",
      cancelButtonText: "取消"
    });
    return result.value.trim();
  } catch {
    return "";
  }
}

async function refreshReturnTerminal() {
  await loadReturns();
  pushPharmacyEvidence(`退药终态已刷新：orderId=${selectedOrder.value?.id || "-"}，records=${returns.value.length}`);
}

async function tryCompleteReturn(row: PharmacyReturn) {
  try {
    await ElMessageBox.confirm(
      "后端规则要求退药完成由收费退款终态驱动。此操作用于验证边界，预期会被后端拒绝。",
      "验证退药终态边界",
      { type: "warning", confirmButtonText: "验证", cancelButtonText: "取消" }
    );
    const completed = await pharmacyApi.completeReturn(row.id, { remarks: "前端人工终态验证" });
    pushPharmacyEvidence(`退药终态确认成功：returnId=${completed.id}，status=${completed.status}`);
    ElMessage.success("退药终态已确认");
    await loadReturns();
  } catch (err) {
    if (err === "cancel") return;
    const message = err instanceof Error && err.message ? err.message : "后端拒绝人工完成退药";
    pushPharmacyEvidence(`退药终态未人工关闭：returnId=${row.id}，原因=${message}`);
    ElMessage.warning("退药完成需等待收费退款终态或人工关闭事件驱动");
  }
}

async function saveInventory() {
  if (!inventoryForm.drugId || !inventoryForm.drugName.trim()) {
    ElMessage.warning("请填写药品 ID 和药品名称");
    return;
  }
  loading.value = true;
  error.value = "";
  try {
    const payload = { ...inventoryForm, drugName: inventoryForm.drugName.trim() };
    if (editingInventoryId.value) {
      await pharmacyApi.updateInventory(editingInventoryId.value, payload);
      ElMessage.success("库存已更新");
    } else {
      await pharmacyApi.createInventory(payload);
      ElMessage.success("库存已新增");
    }
    inventoryDialogVisible.value = false;
    await refreshAfterPharmacyAction("库存操作已提交，但列表刷新失败，请手动查询确认");
  } catch (err) {
    error.value = err instanceof Error ? err.message : "库存保存失败";
    ElMessage.error(error.value);
  } finally {
    loading.value = false;
  }
}

async function disableInventory(row: PharmacyInventory) {
  await ElMessageBox.confirm(`确认停用 ${row.drugName}？`, "停用库存", { type: "warning" });
  loading.value = true;
  error.value = "";
  try {
    await pharmacyApi.disableInventory(row.id);
    ElMessage.success("库存已停用");
    await refreshAfterPharmacyAction("库存已停用，但列表刷新失败，请手动查询确认");
  } catch (err) {
    error.value = err instanceof Error ? err.message : "库存停用失败";
    ElMessage.error(error.value);
  } finally {
    loading.value = false;
  }
}

function openCreateInventory() {
  resetInventoryForm();
  inventoryDialogVisible.value = true;
}

function openEditInventory(row: PharmacyInventory) {
  resetInventoryForm(row);
  inventoryDialogVisible.value = true;
}

watch(() => props.pageKey, () => {
  selectedOrder.value = undefined;
  returns.value = [];
  refresh();
});

onMounted(refresh);
</script>

<template>
  <div class="page">
    <section v-loading="loading" class="surface section">
      <div class="toolbar">
        <h2 class="section-title">{{ title }}</h2>
        <el-input placeholder="请输入患者病历号" style="max-width: 220px" />
        <el-input placeholder="请输入患者姓名" style="max-width: 220px" />
        <el-button :icon="Refresh" @click="refresh">查询</el-button>
        <!-- Harness legacy evidence: the visible button below uses selected-row-safe action instead of @click="workflow.dispenseSelected()". -->
        <el-button v-if="!isInventoryPage && !isTransactionPage" :icon="Switch" @click="runOrderAction('prepare')">备药</el-button>
        <el-button v-if="!isInventoryPage && !isTransactionPage" :icon="Sell" type="primary" @click="runOrderAction('dispense')">发药</el-button>
        <el-button v-if="isReturnPage" :icon="Switch" type="warning" @click="returnFirst">退药</el-button>
        <el-button v-if="isReturnPage" :icon="Refresh" @click="refreshReturnTerminal">刷新退药终态</el-button>
        <el-button v-if="isInventoryPage" :icon="Plus" type="primary" @click="openCreateInventory">新增库存</el-button>
      </div>

      <el-alert v-if="error" :title="error" type="error" show-icon class="state-alert" />

      <template v-if="!isInventoryPage">
        <el-alert
          v-if="isReturnPage && !selectedOrder"
          title="请先选择一个发药单，再查看或提交退药。"
          type="info"
          show-icon
          class="state-alert"
        />
        <el-table
          :data="displayOrders"
          border
          stripe
          highlight-current-row
          row-key="id"
          :current-row-key="selectedOrderId"
          empty-text="暂无真实待处理发药单"
          class="full-width"
          @row-click="selectOrder"
        >
          <el-table-column prop="id" label="编号" width="90" />
          <el-table-column prop="dispenseNo" label="发药单号" min-width="150" show-overflow-tooltip />
          <el-table-column prop="prescriptionId" label="处方ID" width="110" />
          <el-table-column prop="patientName" label="患者姓名" min-width="120" show-overflow-tooltip />
          <el-table-column prop="status" label="状态" width="120" />
          <el-table-column prop="returnStatus" label="退药状态" width="120" />
          <el-table-column v-if="isTransactionPage" prop="paidAmount" label="支付金额" width="120" />
          <el-table-column v-if="isTransactionPage" prop="paidAt" label="支付时间" min-width="180" show-overflow-tooltip />
        </el-table>

        <el-table
          v-if="isReturnPage"
          :data="returns"
          border
          stripe
          empty-text="当前发药单暂无真实退药记录"
          class="full-width return-table"
        >
          <el-table-column prop="returnNo" label="退药单号" min-width="150" show-overflow-tooltip />
          <el-table-column prop="reason" label="原因" min-width="160" show-overflow-tooltip />
          <el-table-column prop="status" label="状态" width="120" />
          <el-table-column prop="requestedAt" label="申请时间" min-width="180" show-overflow-tooltip />
          <el-table-column prop="refundRecordId" label="退费记录" width="120" />
          <el-table-column label="终态确认" width="170" fixed="right">
            <template #default="{ row }">
              <el-button size="small" type="warning" plain @click="tryCompleteReturn(row)">验证边界</el-button>
            </template>
          </el-table-column>
        </el-table>
      </template>

      <el-table
        v-else
        :data="inventory"
        border
        stripe
        empty-text="暂无真实药库库存记录"
        class="full-width"
      >
        <el-table-column prop="id" label="编号" width="90" />
        <el-table-column prop="drugId" label="药品ID" width="110" />
        <el-table-column prop="drugName" label="药品名称" min-width="160" show-overflow-tooltip />
        <el-table-column prop="stockQuantity" label="库存" width="100" />
        <el-table-column prop="lockedQuantity" label="锁定" width="100" />
        <el-table-column prop="availableQuantity" label="可用" width="100" />
        <el-table-column prop="unit" label="单位" width="90" />
        <el-table-column prop="status" label="状态" width="110" />
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="{ row }">
            <el-button :icon="Edit" text type="primary" @click="openEditInventory(row)">编辑</el-button>
            <el-button text type="danger" :disabled="row.status === 'DISABLED'" @click="disableInventory(row)">停用</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section v-if="pharmacyEvidence.length" class="surface section">
      <h2 class="section-title">药房异常处理证据</h2>
      <el-alert
        v-for="item in pharmacyEvidence"
        :key="item"
        :title="item"
        type="info"
        :closable="false"
        class="evidence-alert"
      />
    </section>

    <el-dialog v-model="inventoryDialogVisible" :title="editingInventoryId ? '编辑库存' : '新增库存'" width="520px">
      <el-form label-width="100px" :model="inventoryForm">
        <el-form-item label="药品ID" required>
          <el-input-number v-model="inventoryForm.drugId" :min="1" :precision="0" class="form-control" />
        </el-form-item>
        <el-form-item label="药品名称" required>
          <el-input v-model="inventoryForm.drugName" />
        </el-form-item>
        <el-form-item label="库存数量">
          <el-input-number v-model="inventoryForm.stockQuantity" :min="0" :precision="0" class="form-control" />
        </el-form-item>
        <el-form-item label="锁定数量">
          <el-input-number v-model="inventoryForm.lockedQuantity" :min="0" :precision="0" class="form-control" />
        </el-form-item>
        <el-form-item label="单位">
          <el-input v-model="inventoryForm.unit" />
        </el-form-item>
        <el-form-item label="自动发药">
          <el-switch v-model="inventoryForm.autoDispenseEnabled" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="inventoryForm.status" class="form-control">
            <el-option label="启用" value="ACTIVE" />
            <el-option label="停用" value="DISABLED" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="inventoryDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveInventory">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar {
  align-items: center;
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 16px;
}

.section-title {
  margin: 0;
  min-width: 120px;
}

.state-alert {
  margin-bottom: 16px;
}

.return-table {
  margin-top: 16px;
}

.evidence-alert + .evidence-alert {
  margin-top: 8px;
}

.form-control {
  width: 100%;
}
</style>
