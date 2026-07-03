<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { CirclePlus, Money, Refresh } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { useAuthStore } from "../../stores/auth";
import { useWorkflowStore } from "../../stores/workflow";
import type { MedicalItem } from "../../types";
import DataTable from "../common/DataTable.vue";
import PatientSummary from "../common/PatientSummary.vue";

const props = defineProps<{ orderType: "EXAMINATION" | "LAB_TEST" | "TREATMENT" }>();
const auth = useAuthStore();
const workflow = useWorkflowStore();
const route = useRoute();
const billsVisible = ref(false);
const submittingOrder = ref(false);
const title = computed(() => props.orderType === "EXAMINATION" ? "检查申请" : props.orderType === "LAB_TEST" ? "检验申请" : "处置申请");
const executionRoleText = computed(() => props.orderType === "EXAMINATION" ? "检查医生" : props.orderType === "LAB_TEST" ? "检验医生" : "处置人员");
const executionQueueText = computed(() => props.orderType === "EXAMINATION" ? "检查申请队列" : props.orderType === "LAB_TEST" ? "检验申请队列" : "处置申请队列");
const postPaymentHint = computed(() => `${title.value}提交后会先生成待缴费收费单；患者端或收费员端缴费完成后，任务才会进入${executionRoleText.value}的${executionQueueText.value}。未缴费前执行端搜不到。`);
const items = computed(() => workflow.medicalItems.filter((item) => item.itemType === props.orderType));
const enabledItems = computed(() => items.value.filter((item) => itemStatusText(item.status) === "启用"));
const bodyPartLabel = computed(() => props.orderType === "LAB_TEST" ? "标本类型" : props.orderType === "TREATMENT" ? "处置部位" : "检查部位");
const noteLabel = computed(() => props.orderType === "LAB_TEST" ? "采样说明" : props.orderType === "TREATMENT" ? "执行说明" : "检查说明");
const purposePlaceholder = computed(() => props.orderType === "TREATMENT" ? "填写处置目的、适应证或注意事项" : "填写申请目的、临床问题或医生要求");
const bodyPartPlaceholder = computed(() => props.orderType === "LAB_TEST" ? "如血液、尿液、咽拭子等" : props.orderType === "TREATMENT" ? "如鼻腔、咽喉、伤口部位等" : "如胸部、腹部、心脏、甲状腺等");
const flowSteps = computed(() => [
  `开立${title.value}`,
  "患者缴费",
  `${executionRoleText.value}执行`
]);
const form = reactive({
  itemId: undefined as number | undefined,
  itemName: "",
  quantity: 1,
  purpose: "",
  bodyPart: "",
  note: "",
  aiSuggestionDraftId: undefined as number | undefined,
  doctorReviewConclusion: ""
});
const currentOrders = computed(() => workflow.orders.filter((order) => {
  return order.orderType === props.orderType && (!workflow.visitCase?.id || order.visitCaseId === workflow.visitCase.id);
}));
const currentBills = computed(() => workflow.bills.filter((bill) => {
  const sameBusinessType = bill.businessType === props.orderType;
  const samePatient = !workflow.patient.patientId || bill.patientId === workflow.patient.patientId;
  const sameVisit = !workflow.visitCase?.id || bill.visitCaseId === workflow.visitCase.id || currentOrders.value.some((order) => order.chargeBillId === bill.id);
  return sameBusinessType && samePatient && sameVisit;
}));
const unpaidBills = computed(() => currentBills.value.filter((bill) => bill.status === "UNPAID"));
const unresolvedOrders = computed(() => currentOrders.value.filter((order) => {
  return order.chargeBillId && !currentBills.value.some((bill) => bill.id === order.chargeBillId);
}));
const canQueryBills = computed(() => Boolean(workflow.patientToken) || ["CASHIER", "ADMIN", "ROOT"].includes(auth.role));

async function restoreRouteVisitContext() {
  const visitCaseId = Number(route.query.visitCaseId || 0);
  if (visitCaseId && workflow.visitCase?.id !== visitCaseId) {
    await workflow.loadVisitCaseById(visitCaseId);
  }
  applySuggestionFromRoute();
}

onMounted(async () => {
  await restoreRouteVisitContext().catch((error) => {
    const message = error instanceof Error && error.message ? error.message : "就诊上下文加载失败";
    ElMessage.warning(message);
  });
  if (!workflow.medicalItems.length) {
    await workflow.loadCatalogItems();
  }
  applySuggestionFromRoute();
});

watch(() => props.orderType, () => resetForm());

function resetForm() {
  form.itemId = undefined;
  form.itemName = "";
  form.quantity = 1;
  form.purpose = "";
  form.bodyPart = "";
  form.note = "";
  form.aiSuggestionDraftId = undefined;
  form.doctorReviewConclusion = "";
}

function queryText(key: string) {
  const value = route.query[key];
  if (Array.isArray(value)) return String(value[0] || "");
  return value == null ? "" : String(value);
}

function applySuggestionFromRoute() {
  const suggestedItemName = queryText("suggestedItemName").trim();
  const suggestedInstructions = queryText("suggestedInstructions").trim();
  const doctorReviewConclusion = queryText("doctorReviewConclusion").trim();
  const aiSuggestionDraftId = Number(route.query.aiSuggestionDraftId || 0);
  if (!suggestedItemName && !suggestedInstructions && !aiSuggestionDraftId) return;
  form.itemName = suggestedItemName || form.itemName;
  form.purpose = suggestedInstructions || form.purpose;
  form.doctorReviewConclusion = doctorReviewConclusion || "已结合患者初诊记录、体征和禁忌证人工复核，同意该建议。";
  form.aiSuggestionDraftId = aiSuggestionDraftId || undefined;
  const matched = items.value.find((item) => item.itemType === props.orderType && (
    item.name === form.itemName
    || item.name.includes(form.itemName)
    || form.itemName.includes(item.name)
  ));
  if (matched) {
    form.itemId = matched.id;
    applyCatalogItem(matched.id);
    form.itemName = matched.name;
    if (suggestedInstructions) form.purpose = suggestedInstructions;
  }
}

function applyCatalogItem(itemId?: number) {
  const item = items.value.find((entry) => entry.id === itemId);
  if (!item) {
    form.itemName = "";
    return;
  }
  form.itemName = item.name;
  form.bodyPart = item.bodyPart || "";
  form.note = item.sampleRequirement || item.treatmentInstruction || "";
}

function orderTypeText(type?: string) {
  return {
    EXAMINATION: "检查",
    LAB_TEST: "检验",
    TREATMENT: "处置"
  }[String(type || "").toUpperCase()] || type || "-";
}

function itemStatusText(status?: string) {
  return {
    ENABLED: "启用",
    DISABLED: "停用",
    ACTIVE: "启用"
  }[String(status || "").toUpperCase()] || status || "-";
}

function itemStatusClass(status?: string) {
  return itemStatusText(status) === "启用" ? "is-enabled" : "is-disabled";
}

function priceText(value?: number) {
  const amount = Number(value || 0);
  return amount > 0 ? `￥${amount.toFixed(2)}` : "价格待维护";
}

function catalogMeta(item: MedicalItem) {
  return [
    item.bodyPart,
    item.sampleRequirement,
    item.treatmentInstruction
  ].filter(Boolean).join(" · ") || "按医生申请内容执行";
}

function selectCatalogItem(item: MedicalItem) {
  form.itemId = item.id;
  applyCatalogItem(item.id);
}

function billStatusText(status?: string) {
  return {
    UNPAID: "待缴费",
    PAID: "已缴费",
    SETTLED: "已结算",
    REFUNDING: "退费中",
    REFUNDED: "已退费",
    CANCELLED: "已取消"
  }[String(status || "").toUpperCase()] || status || "-";
}

function buildInstructions() {
  return [
    form.purpose && `目的要求：${form.purpose}`,
    form.bodyPart && `部位/标本：${form.bodyPart}`,
    form.note && `备注：${form.note}`
  ].filter(Boolean).join("；");
}

async function submitOrder() {
  if (submittingOrder.value || workflow.busy) {
    ElMessage.warning("医嘱正在提交，请勿重复点击");
    return;
  }
  if (!workflow.visitCase?.id) {
    ElMessage.warning("请先在门诊队列中接诊或选择患者");
    return;
  }
  if (!form.itemName.trim()) {
    ElMessage.warning(`请选择${title.value}项目`);
    return;
  }
  let instructions = buildInstructions();
  try {
    if (!instructions) {
      const result = await ElMessageBox.prompt("请填写申请目的、临床依据或执行备注", "补充医嘱说明", {
        inputValue: "",
        inputPattern: /\S{2,}/,
        inputErrorMessage: "请填写至少 2 个字符的说明",
        confirmButtonText: "继续确认",
        cancelButtonText: "取消"
      });
      instructions = result.value.trim();
    }
    if (form.aiSuggestionDraftId && !form.doctorReviewConclusion.trim()) {
      const review = await ElMessageBox.prompt("请填写医生对 AI 建议的复核结论", "AI 建议人工复核", {
        inputValue: "已结合患者初诊记录、体征和禁忌证人工复核，同意该建议。",
        inputPattern: /\S{4,}/,
        inputErrorMessage: "请填写至少 4 个字符的复核结论",
        confirmButtonText: "继续确认",
        cancelButtonText: "取消"
      });
      form.doctorReviewConclusion = review.value.trim();
    }
    await ElMessageBox.confirm(
      `确认提交${title.value}医嘱？\n项目：${form.itemName}\n数量：${form.quantity}\n说明：${instructions}\n${form.aiSuggestionDraftId ? `AI草稿：#${form.aiSuggestionDraftId}\n复核结论：${form.doctorReviewConclusion}` : ""}`,
      "确认提交医嘱",
      { type: "warning", confirmButtonText: "确认提交", cancelButtonText: "取消" }
    );
    submittingOrder.value = true;
    const order = await workflow.createOrder(props.orderType, {
      itemId: form.itemId,
      itemName: form.itemName,
      quantity: form.quantity,
      instructions,
      aiSuggestionDraftId: form.aiSuggestionDraftId,
      doctorReviewConclusion: form.doctorReviewConclusion.trim()
    });
    if (order?.chargeBillId) {
      ElMessage.success(`已生成收费单 ${order.chargeBillId}，缴费后进入${executionRoleText.value}${executionQueueText.value}`);
    }
    resetForm();
    billsVisible.value = true;
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "医嘱提交失败";
    ElMessage.error(message);
  } finally {
    submittingOrder.value = false;
  }
}

async function viewPendingBills() {
  if (!workflow.visitCase?.id || !workflow.patient.patientId) {
    ElMessage.warning("请先在门诊队列中接诊或选择患者");
    return;
  }
  const loaded = await workflow.refreshCurrentVisitBills({
    usePatientToken: Boolean(workflow.patientToken),
    allowStaffQuery: ["CASHIER", "ADMIN", "ROOT"].includes(auth.role),
    status: "UNPAID"
  });
  billsVisible.value = true;
  if (!loaded) {
    return;
  }
  if (unpaidBills.value.length) {
    ElMessage.success(`已找到 ${unpaidBills.value.length} 条待缴费记录`);
  } else {
    ElMessage.info("当前患者暂无待缴费记录");
  }
}
</script>

<template>
  <div class="page doctor-glass-page">
    <section class="surface section">
      <h2 class="section-title">患者信息</h2>
      <PatientSummary />
    </section>

    <section class="surface section">
      <div class="order-command">
        <div class="order-command-copy">
          <span class="command-kicker">医生工作台</span>
          <h2 class="section-title">{{ title }}</h2>
          <p>选择目录项目，补充临床目的，提交后由患者或收费员完成缴费，再进入{{ executionRoleText }}执行队列。</p>
        </div>
        <div class="order-command-actions">
          <el-tag type="success">可用项目 {{ enabledItems.length }}</el-tag>
          <el-button :icon="Refresh" :loading="workflow.busy" @click="workflow.loadCatalogItems().then(applySuggestionFromRoute)">刷新目录</el-button>
          <el-button :icon="CirclePlus" type="primary" :loading="submittingOrder || workflow.busy" :disabled="submittingOrder || workflow.busy" @click="submitOrder">新增项目并提交</el-button>
          <el-button :icon="Money" type="success" :loading="workflow.busy" @click="viewPendingBills">查看待缴费</el-button>
        </div>
      </div>

      <div class="flow-card">
        <div class="flow-steps">
          <template v-for="(step, index) in flowSteps" :key="step">
            <div class="flow-step">
              <span>{{ index + 1 }}</span>
              <strong>{{ step }}</strong>
            </div>
            <i v-if="index < flowSteps.length - 1" class="flow-line" />
          </template>
        </div>
        <p>{{ postPaymentHint }}</p>
        <p v-if="!canQueryBills" class="permission-note">当前医生账号可提交医嘱并查看已返回的收费单号；收费明细请在患者端或收费员端处理。</p>
      </div>

      <div class="catalog-panel">
        <div class="panel-heading">
          <div>
            <h3>项目目录</h3>
            <span>优先选择目录项目，系统会自动带入默认部位、执行科室和价格。</span>
          </div>
          <el-tag>{{ orderTypeText(props.orderType) }} · {{ items.length }} 项</el-tag>
        </div>
        <div v-if="items.length" class="catalog-list">
          <button
            v-for="item in items"
            :key="item.id"
            type="button"
            :class="['catalog-row', { 'is-selected': form.itemId === item.id }]"
            @click="selectCatalogItem(item)"
          >
            <span class="catalog-main">
              <strong>{{ item.name }}</strong>
              <small>{{ catalogMeta(item) }}</small>
            </span>
            <span class="catalog-side">
              <span>{{ item.executionDepartmentName || "待分配科室" }}</span>
              <strong>{{ priceText(item.price) }}</strong>
              <i :class="itemStatusClass(item.status)">{{ itemStatusText(item.status) }}</i>
            </span>
          </button>
        </div>
        <el-empty v-else description="暂无可用目录项目" />
      </div>

      <div class="compose-panel">
        <div class="panel-heading">
          <div>
            <h3>申请内容</h3>
            <span>补齐医生意图和执行要求后提交。</span>
          </div>
        </div>
        <div
          v-if="form.aiSuggestionDraftId"
          class="review-note"
        >
          <strong>AI 建议已带入</strong>
          <span>提交前需要医生补充人工复核结论。</span>
        </div>
        <el-form label-position="top" class="order-form">
          <div class="order-form-grid">
            <el-form-item :label="`${title}项目`" required>
              <el-select
                v-model="form.itemId"
                filterable
                class="full-width"
                popper-class="doctor-glass-popper"
                placeholder="请选择目录项目"
                @change="applyCatalogItem"
              >
                <el-option
                  v-for="item in items"
                  :key="item.id"
                  :label="`${item.name}${item.bodyPart ? `（${item.bodyPart}）` : ''}`"
                  :value="item.id"
                >
                  <span>{{ item.name }}</span>
                  <span class="option-meta">{{ priceText(item.price) }}</span>
                </el-option>
              </el-select>
            </el-form-item>
            <el-form-item label="项目名称" required>
              <el-input v-model="form.itemName" placeholder="目录未覆盖时可手动填写项目名称" />
            </el-form-item>
            <el-form-item class="quantity-item" label="数量" required>
              <el-input-number v-model="form.quantity" :min="1" :step="1" controls-position="right" />
            </el-form-item>
            <el-form-item :label="bodyPartLabel">
              <el-input v-model="form.bodyPart" :placeholder="bodyPartPlaceholder" />
            </el-form-item>
            <el-form-item class="wide-field" label="目的要求">
              <el-input v-model="form.purpose" type="textarea" :rows="3" :placeholder="purposePlaceholder" />
            </el-form-item>
            <el-form-item class="wide-field" :label="noteLabel">
              <el-input v-model="form.note" type="textarea" :rows="2" placeholder="填写注意事项、禁忌提醒或其他执行要求" />
            </el-form-item>
            <el-form-item v-if="form.aiSuggestionDraftId" label="AI 草稿">
              <el-input :model-value="`#${form.aiSuggestionDraftId}`" disabled />
            </el-form-item>
            <el-form-item
              v-if="form.aiSuggestionDraftId"
              class="wide-field"
              label="复核结论"
              required
            >
              <el-input
                v-model="form.doctorReviewConclusion"
                type="textarea"
                :rows="2"
                placeholder="请填写医生人工审核结论，说明为何确认或如何修改 AI 建议"
              />
            </el-form-item>
          </div>
        </el-form>
      </div>
    </section>

    <el-drawer v-model="billsVisible" size="58%" :title="`${title}待缴费`">
      <div class="page">
        <section class="surface section">
          <h2 class="section-title">已提交申请</h2>
          <DataTable
            :rows="currentOrders"
            :empty-text="`暂无${title}医嘱`"
            :columns="[
              { prop: 'id', label: '医嘱ID', width: 90 },
              { prop: 'itemName', label: '项目名称' },
              { prop: 'quantity', label: '数量', width: 90 },
              { prop: 'chargeBillId', label: '收费单', width: 120 }
            ]"
          />
        </section>

        <section class="surface section">
          <h2 class="section-title">待缴费记录</h2>
          <el-alert
            v-if="!canQueryBills && unresolvedOrders.length"
            class="billing-alert"
            type="warning"
            :closable="false"
            title="收费明细查询未就绪"
            :description="`当前医生账号没有收费单查询权限；已提交医嘱返回收费单号，患者端或收费员端可继续完成缴费。缴费后进入${executionRoleText}${executionQueueText}。`"
          />
          <DataTable
            :rows="unpaidBills"
            empty-text="暂无可直接读取的待缴费明细"
            :columns="[
              { prop: 'id', label: '收费单', width: 100 },
              { prop: 'billNo', label: '单据号' },
              { prop: 'itemName', label: '项目' },
              { prop: 'totalAmount', label: '金额', width: 100 },
              { prop: 'status', label: '状态', width: 100, formatter: (_row, _column, value) => billStatusText(value) }
            ]"
          />
        </section>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.order-command {
  align-items: flex-start;
  display: flex;
  gap: 18px;
  justify-content: space-between;
}

.order-command-copy {
  max-width: 520px;
}

.order-command-copy p,
.flow-card p,
.panel-heading span {
  color: #6e6e73;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.6;
  margin: 6px 0 0;
}

.command-kicker {
  color: #0a84ff;
  display: block;
  font-size: 12px;
  font-weight: 800;
  letter-spacing: 0.08em;
  margin-bottom: 4px;
}

.order-command-actions {
  align-items: center;
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  justify-content: flex-end;
}

.flow-card,
.catalog-panel,
.compose-panel {
  background: linear-gradient(180deg, rgba(248, 250, 252, 0.92), rgba(255, 255, 255, 0.96));
  border: 1px solid rgba(15, 23, 42, 0.055);
  border-radius: 18px;
  margin-top: 16px;
  padding: 18px;
}

.flow-card {
  background:
    linear-gradient(135deg, rgba(10, 132, 255, 0.08), rgba(52, 199, 89, 0.08)),
    rgba(255, 255, 255, 0.94);
}

.flow-steps {
  align-items: center;
  display: grid;
  grid-template-columns: max-content minmax(24px, 1fr) max-content minmax(24px, 1fr) max-content;
  gap: 10px;
}

.flow-step {
  align-items: center;
  display: inline-flex;
  gap: 8px;
  min-width: 0;
}

.flow-step span {
  align-items: center;
  background: #1d1d1f;
  border-radius: 50%;
  color: #ffffff;
  display: inline-flex;
  flex: 0 0 26px;
  font-size: 12px;
  font-weight: 800;
  height: 26px;
  justify-content: center;
}

.flow-step strong {
  color: #1d1d1f;
  font-size: 13px;
  font-weight: 800;
  white-space: nowrap;
}

.flow-line {
  background: linear-gradient(90deg, rgba(29, 29, 31, 0.2), rgba(10, 132, 255, 0.18));
  display: block;
  height: 1px;
}

.permission-note {
  background: rgba(255, 149, 0, 0.11);
  border-radius: 12px;
  color: #a15c00 !important;
  padding: 10px 12px;
}

.panel-heading {
  align-items: center;
  display: flex;
  gap: 14px;
  justify-content: space-between;
  margin-bottom: 14px;
}

.panel-heading h3 {
  color: #1d1d1f;
  font-size: 16px;
  font-weight: 800;
  line-height: 1.2;
  margin: 0;
}

.catalog-list {
  display: grid;
  gap: 10px;
}

.catalog-row {
  align-items: center;
  appearance: none;
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid rgba(15, 23, 42, 0.055);
  border-radius: 14px;
  color: inherit;
  cursor: pointer;
  display: grid;
  gap: 12px;
  grid-template-columns: minmax(0, 1fr) minmax(210px, max-content);
  padding: 14px 16px;
  text-align: left;
  transition: background 0.18s ease, border-color 0.18s ease, box-shadow 0.18s ease, transform 0.18s ease;
  width: 100%;
}

.catalog-row:hover,
.catalog-row:focus-visible,
.catalog-row.is-selected {
  background: #ffffff;
  border-color: rgba(10, 132, 255, 0.22);
  box-shadow: 0 12px 24px rgba(15, 23, 42, 0.055);
  outline: none;
  transform: translateY(-1px);
}

.catalog-row.is-selected {
  box-shadow: 0 0 0 2px rgba(10, 132, 255, 0.12), 0 12px 24px rgba(15, 23, 42, 0.055);
}

.catalog-main,
.catalog-side {
  display: flex;
  min-width: 0;
}

.catalog-main {
  flex-direction: column;
  gap: 5px;
}

.catalog-main strong {
  color: #1d1d1f;
  font-size: 14px;
  font-weight: 800;
}

.catalog-main small {
  color: #6e6e73;
  font-size: 12px;
  font-weight: 650;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.catalog-side {
  align-items: center;
  gap: 10px;
  justify-content: flex-end;
}

.catalog-side span {
  color: #6e6e73;
  font-size: 12px;
  font-weight: 700;
  white-space: nowrap;
}

.catalog-side strong {
  color: #1d1d1f;
  font-size: 13px;
  font-weight: 800;
  white-space: nowrap;
}

.catalog-side i {
  border-radius: 999px;
  font-size: 12px;
  font-style: normal;
  font-weight: 800;
  padding: 5px 9px;
  white-space: nowrap;
}

.catalog-side i.is-enabled {
  background: rgba(52, 199, 89, 0.13);
  color: #248a3d;
}

.catalog-side i.is-disabled {
  background: rgba(142, 142, 147, 0.14);
  color: #6e6e73;
}

.order-form {
  margin-top: 0;
}

.order-form-grid {
  display: grid;
  gap: 14px 16px;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
}

.order-form-grid :deep(.el-form-item) {
  margin-bottom: 0;
}

.order-form-grid :deep(.el-form-item__label) {
  color: #6e6e73;
  font-size: 12px;
  font-weight: 800;
  line-height: 1.3;
  margin-bottom: 7px;
}

.wide-field {
  grid-column: 1 / -1;
}

.quantity-item :deep(.el-input-number) {
  height: 44px;
  width: 180px;
}

.review-note {
  align-items: center;
  background: rgba(255, 149, 0, 0.1);
  border-radius: 14px;
  color: #8a4b00;
  display: flex;
  gap: 10px;
  margin-bottom: 14px;
  padding: 12px 14px;
}

.review-note strong {
  color: #6f3b00;
  font-size: 13px;
  font-weight: 800;
  white-space: nowrap;
}

.review-note span {
  font-size: 13px;
  font-weight: 650;
  line-height: 1.5;
}

.billing-alert {
  margin-bottom: 12px;
}

.option-meta {
  float: right;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

@media (max-width: 1100px) {
  .order-command {
    flex-direction: column;
  }

  .order-command-actions {
    justify-content: flex-start;
  }
}

@media (max-width: 760px) {
  .flow-steps,
  .catalog-row,
  .order-form-grid {
    grid-template-columns: 1fr;
  }

  .flow-line {
    display: none;
  }

  .catalog-side {
    flex-wrap: wrap;
    justify-content: flex-start;
  }

  .quantity-item :deep(.el-input-number) {
    width: 100%;
  }
}
</style>
