<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { CirclePlus, Money, Refresh } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { useAuthStore } from "../../stores/auth";
import { useWorkflowStore } from "../../stores/workflow";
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
      <div class="toolbar">
        <h2 class="section-title">{{ title }}</h2>
        <el-tag type="success">目录项目 {{ items.length }}</el-tag>
          <el-button :icon="Refresh" :loading="workflow.busy" @click="workflow.loadCatalogItems().then(applySuggestionFromRoute)">刷新目录</el-button>
        <el-button :icon="CirclePlus" type="primary" :loading="submittingOrder || workflow.busy" :disabled="submittingOrder || workflow.busy" @click="submitOrder">新增项目并提交</el-button>
        <el-button :icon="Money" type="success" :loading="workflow.busy" @click="viewPendingBills">查看待缴费</el-button>
      </div>
      <el-alert
        class="mt-12"
        type="info"
        :closable="false"
        :title="postPaymentHint"
      />
      <el-alert
        v-if="!canQueryBills"
        class="mt-12"
        type="warning"
        :closable="false"
        title="医生端当前只能确认医嘱并查看已返回的收费单号，收费明细查询请在患者端或收费员端完成。"
      />
      <DataTable
        :rows="items"
        :columns="[
          { prop: 'itemCode', label: '编码', width: 110 },
          { prop: 'name', label: '项目名称' },
          { prop: 'itemType', label: '费用分类', formatter: (_row, _column, value) => orderTypeText(value) },
          { prop: 'bodyPart', label: '默认部位' },
          { prop: 'sampleRequirement', label: '标本要求' },
          { prop: 'executionDepartmentName', label: '执行科室' },
          { prop: 'price', label: '单价' },
          { prop: 'status', label: '状态', formatter: (_row, _column, value) => itemStatusText(value) }
        ]"
      />
      <el-form label-width="110px" class="order-form">
        <el-alert
          v-if="form.aiSuggestionDraftId"
          class="ai-review-alert"
          type="warning"
          :closable="false"
          title="该申请由 AI 建议带入，必须由医生填写复核结论后才能确认提交。"
        />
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
              <span class="option-meta">{{ item.price ? `￥${Number(item.price).toFixed(2)}` : "" }}</span>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="项目名称" required>
          <el-input v-model="form.itemName" placeholder="目录未覆盖时可按后端协议填写项目名称" />
        </el-form-item>
        <el-form-item label="数量" required>
          <el-input-number v-model="form.quantity" :min="1" :step="1" controls-position="right" />
        </el-form-item>
        <el-form-item label="目的要求">
          <el-input v-model="form.purpose" type="textarea" :rows="2" placeholder="填写申请目的、临床问题或医生要求" />
        </el-form-item>
        <el-form-item label="部位/标本">
          <el-input v-model="form.bodyPart" placeholder="如胸部、腹部、血液、尿液等" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.note" placeholder="填写注意事项、标本要求或执行说明" />
        </el-form-item>
        <el-form-item v-if="form.aiSuggestionDraftId" label="AI 草稿">
          <el-input :model-value="`#${form.aiSuggestionDraftId}`" disabled />
        </el-form-item>
        <el-form-item v-if="form.aiSuggestionDraftId" label="复核结论" required>
          <el-input
            v-model="form.doctorReviewConclusion"
            type="textarea"
            :rows="2"
            placeholder="请填写医生人工审核结论，说明为何确认或如何修改 AI 建议"
          />
        </el-form-item>
      </el-form>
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
.order-form {
  margin-top: 16px;
}

.ai-review-alert {
  margin-bottom: 12px;
}

.billing-alert {
  margin-bottom: 12px;
}

.option-meta {
  float: right;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
