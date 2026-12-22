<script setup lang="ts">
import { computed, defineAsyncComponent, onMounted, reactive, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { CirclePlus, Delete, DocumentChecked, MagicStick, Money, Refresh, Remove } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import dayjs from "dayjs";
import { catalogApi, prescriptionApi } from "../../api/services";
import { useAuthStore } from "../../stores/auth";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";
import HerbMonographDrawer from "../common/HerbMonographDrawer.vue";
import PatientSummary from "../common/PatientSummary.vue";
import PrescriptionAgentPanel from "../ai/PrescriptionAgentPanel.vue";
import type {
  MedicineItem,
  PrescriptionAiReviewResponse,
  PrescriptionCdssResponse,
  PrescriptionItemDraft,
  PrescriptionRecord,
  PrescriptionTemplateCatalogItem,
  PrescriptionTemplateDrugItem,
  TcmCompatibilityEvidence,
  TcmExternalCitation
} from "../../types";

const PrescriptionCdssDrawer = defineAsyncComponent(() => import("../ai/PrescriptionCdssDrawer.vue"));

const auth = useAuthStore();
const workflow = useWorkflowStore();
const route = useRoute();
const billsVisible = ref(false);
const reviewVisible = ref(false);
const selectedTemplateId = ref<number>();
const selectedMedicineId = ref<number>();
const prescriptionAction = ref("");
const prescriptionItems = reactive<PrescriptionItemDraft[]>([]);
const templates = ref<PrescriptionTemplateCatalogItem[]>([]);
const selectedTemplate = ref<PrescriptionTemplateCatalogItem>();
const selectedPrescriptionId = ref<number>();
const templateLoading = ref(false);
const historyLoading = ref(false);
const onlyTcmMedicines = ref(false);
const draftDirtyAfterReview = ref(false);
const monographVisible = ref(false);
const monographMedicineId = ref<number | null>(null);
const monographMedicineName = ref("");
const cdssDrawerMounted = ref(false);
const cdssVisible = ref(false);
const cdssLoading = ref(false);
const cdssAnalysis = ref<PrescriptionCdssResponse | null>(null);
const cdssError = ref("");
const cdssModeLabel = ref("草稿实时预览");
let cdssRequestSeq = 0;
let lastCdssAction: (() => Promise<void>) | null = null;

function resetCdssState() {
  cdssRequestSeq += 1;
  cdssAnalysis.value = null;
  cdssError.value = "";
  cdssLoading.value = false;
}

watch(
  () => `${workflow.patient.patientId || ""}|${workflow.visitCase?.id || ""}|${selectedPrescriptionId.value || ""}`,
  () => {
    resetCdssState();
  }
);

async function openDraftCdssPreview() {
  if (!hasPrescriptionItems.value) {
    ElMessage.warning("请先新增或带入至少 1 味药品后再进行合理用药校验");
    return;
  }
  if (cdssLoading.value) return;
  cdssDrawerMounted.value = true;
  cdssModeLabel.value = "草稿实时预览";
  cdssVisible.value = true;
  cdssError.value = "";
  cdssLoading.value = true;
  const seq = ++cdssRequestSeq;
  const run = async () => {
    cdssLoading.value = true;
    cdssError.value = "";
    try {
      const res = await prescriptionApi.previewCdss({
        visitCaseId: workflow.visitCase?.id ?? null,
        diagnosisSummary: diagnosisText.value === "-" ? undefined : diagnosisText.value,
        items: prescriptionItems.map((item) => ({
          drugId: item.drugId,
          drugName: item.drugName,
          dosage: item.dosage,
          usageMethod: item.usageMethod,
          frequency: item.frequency,
          remarks: item.remarks,
          durationDays: item.durationDays,
          quantity: item.quantity
        }))
      });
      if (seq !== cdssRequestSeq) return;
      cdssAnalysis.value = res;
    } catch (error) {
      if (seq !== cdssRequestSeq) return;
      cdssError.value = error instanceof Error && error.message ? error.message : "合理用药 CDSS 校验失败";
    } finally {
      if (seq === cdssRequestSeq) {
        cdssLoading.value = false;
      }
    }
  };
  lastCdssAction = run;
  await run();
}

async function openSavedPrescriptionCdss(row: PrescriptionRecord) {
  if (!row?.id || cdssLoading.value) return;
  cdssDrawerMounted.value = true;
  cdssModeLabel.value = `已保存处方 #${row.id} 只读分析`;
  cdssVisible.value = true;
  cdssError.value = "";
  cdssLoading.value = true;
  const seq = ++cdssRequestSeq;
  const run = async () => {
    cdssLoading.value = true;
    cdssError.value = "";
    try {
      const res = await prescriptionApi.getCdss(row.id);
      if (seq !== cdssRequestSeq) return;
      cdssAnalysis.value = res;
    } catch (error) {
      if (seq !== cdssRequestSeq) return;
      cdssError.value = error instanceof Error && error.message ? error.message : "历史处方 CDSS 加载失败";
    } finally {
      if (seq === cdssRequestSeq) {
        cdssLoading.value = false;
      }
    }
  };
  lastCdssAction = run;
  await run();
}

async function retryCdssAction() {
  if (lastCdssAction) {
    await lastCdssAction();
  }
}

const filteredMedicines = computed(() => {
  if (!onlyTcmMedicines.value) return workflow.medicines;
  return workflow.medicines.filter((item) => isTcmMedicine(item));
});

function isTcmMedicine(item?: { dosageForm?: string; medicineCode?: string } | null) {
  if (!item) return false;
  return item.dosageForm === "中药饮片" || String(item.medicineCode || "").startsWith("MED-TCM-");
}

function medicineMetaById(drugId?: number) {
  if (!drugId) return undefined;
  return workflow.medicines.find((m) => m.id === drugId);
}

function openMonograph(drugId?: number, drugName?: string) {
  if (!drugId) {
    ElMessage.warning("请先选择一味中药饮片");
    return;
  }
  monographMedicineId.value = drugId;
  monographMedicineName.value = drugName || medicineMetaById(drugId)?.genericName || "";
  monographVisible.value = true;
}

watch(
  () => prescriptionItems.map((i) => `${i.drugId}|${i.drugName}|${i.dosage}|${i.quantity}|${i.durationDays}`).join(";"),
  () => {
    if (review.value?.id) {
      draftDirtyAfterReview.value = true;
    }
  }
);
const hasPrescriptionItems = computed(() => prescriptionItems.length > 0);
const draftTotal = computed(() => prescriptionItems.reduce((sum, item) => {
  return sum + Number(item.quantity || 0) * Number(item.unitPrice || 0);
}, 0));
const total = computed(() => workflow.prescription?.totalAmount || draftTotal.value);
const prescriptionEvidence = ref<string[]>([]);
const review = computed(() => workflow.prescriptionAiReview || workflow.prescription?.aiReview);
const currentContext = computed(() => workflow.prescriptionReviewContext());
const diagnosisText = computed(() => {
  const diagnoses = currentContext.value.diagnoses || [];
  return diagnoses.map((item: any) => item.diagnosisName).filter(Boolean).join("；")
    || workflow.prescription?.diagnosisSummary
    || "-";
});
const initialConsultationText = computed(() => {
  const initial = currentContext.value.initialConsultation as any;
  if (!initial) return "-";
  return [initial.chiefComplaint, initial.presentIllness, initial.physicalExam].filter(Boolean).join("；") || "-";
});
const resultSummaryRows = computed(() => [
  ...(currentContext.value.examResults || []).map((item: any) => ({
    ...item,
    resultType: "检查",
    statusText: medicalTechStatusText(item.status || item.reviewStatus)
  })),
  ...(currentContext.value.labResults || []).map((item: any) => ({
    ...item,
    resultType: "检验",
    statusText: medicalTechStatusText(item.status || item.reviewStatus)
  }))
]);
const templateOptions = computed(() => templates.value.filter((item) => item.status === "ENABLED"));
const selectedTemplateItemRows = computed(() => selectedTemplate.value?.items || []);
const historyRows = computed(() => workflow.prescriptions.filter((item) => {
  if (workflow.visitCase?.id) return item.visitCaseId === workflow.visitCase.id;
  if (workflow.patient.patientId) return item.patientId === workflow.patient.patientId;
  return true;
}));
const canManagePrescription = computed(() => ["DOCTOR", "ADMIN", "ROOT"].includes(auth.role));
const canQueryBills = computed(() => Boolean(workflow.patientToken) || ["CASHIER", "ADMIN", "ROOT"].includes(auth.role));
const prescriptionBills = computed(() => workflow.bills.filter((bill) => {
  const sameBusinessType = bill.businessType === "PRESCRIPTION";
  const samePatient = !workflow.patient.patientId || bill.patientId === workflow.patient.patientId;
  const samePrescription = !workflow.prescription?.id
    || bill.businessId === workflow.prescription.id
    || bill.id === workflow.prescription.chargeBillId;
  return sameBusinessType && samePatient && samePrescription;
}));
const unpaidPrescriptionBills = computed(() => prescriptionBills.value.filter((bill) => bill.status === "UNPAID"));
const unpaidPrescriptionBillRows = computed(() => unpaidPrescriptionBills.value.map((bill) => ({
  ...bill,
  statusText: billStatusText(bill.status)
})));
const canWithdrawPrescription = computed(() => {
  const prescription = workflow.prescription;
  if (!prescription) return false;
  const paymentStatus = prescription.payment?.paymentStatus;
  return prescription.status === "CONFIRMED"
    && paymentStatus !== "PAID";
});
const createDisabledReason = computed(() => {
  if (!canManagePrescription.value) return "当前账号没有门诊处方操作权限";
  if (!workflow.visitCase?.id || !workflow.patient.patientId) return "请先接诊或选择患者";
  if (!hasPrescriptionItems.value) return "请先点击“带入模板”或选择药品新增处方明细";
  return "";
});
const reviewDisabledReason = computed(() => {
  if (!workflow.prescription?.id) return "请先点击“开立处方”，生成处方草稿后才能进行 AI 辅助审核";
  return "";
});
const confirmDisabledReason = computed(() => {
  if (!workflow.prescription?.id) return "请先开立处方";
  if (!review.value?.id) return "请先点击“AI 辅助审核”，医生阅读审核意见后才能确认处方";
  return "";
});
const actionBusy = computed(() => Boolean(prescriptionAction.value) || workflow.busy);

async function restoreRouteVisitContext() {
  const visitCaseId = Number(route.query.visitCaseId || 0);
  if (visitCaseId && workflow.visitCase?.id !== visitCaseId) {
    await workflow.loadVisitCaseById(visitCaseId);
  } else if (!workflow.visitCase?.id) {
    await workflow.restoreActiveDoctorVisit({ appointmentDate: dayjs().format("YYYY-MM-DD") });
  }
  if (workflow.visitCase?.id) {
    await workflow.loadMedicalRecordHome(workflow.visitCase.id);
  }
}

onMounted(async () => {
  await restoreRouteVisitContext().catch((error) => {
    const message = error instanceof Error && error.message ? error.message : "就诊上下文加载失败";
    ElMessage.warning(message);
  });
  await Promise.allSettled([
    workflow.medicines.length ? Promise.resolve() : workflow.loadCatalogItems(),
    loadPrescriptionTemplates(),
    workflow.refreshCurrentVisitMedicalTechResults(workflow.visitCase?.id),
    refreshPrescriptionHistory()
  ]);
});

function ensureDoctorContext() {
  if (!canManagePrescription.value) {
    ElMessage.warning("当前账号没有门诊处方操作权限，请使用门诊医生或管理员身份");
    return false;
  }
  if (!workflow.visitCase?.id || !workflow.patient.patientId) {
    ElMessage.warning("请先在门诊队列中接诊或选择患者");
    return false;
  }
  return true;
}

function addMedicine() {
  const medicine = workflow.medicines.find((item) => item.id === selectedMedicineId.value);
  if (!medicine) {
    ElMessage.warning("请先选择药品");
    return;
  }
  prescriptionItems.push(toPrescriptionItem(medicine));
  selectedMedicineId.value = undefined;
}

function toPrescriptionItem(medicine: MedicineItem): PrescriptionItemDraft {
  return {
    drugId: medicine.id,
    drugName: medicine.genericName,
    dosage: "",
    usageMethod: "",
    frequency: "",
    durationDays: 1,
    quantity: 1,
    unitPrice: Number(medicine.price || 0),
    remarks: ""
  };
}

function toPrescriptionItemFromTemplate(item: PrescriptionTemplateDrugItem): PrescriptionItemDraft {
  const matchedMedicine = workflow.medicines.find((medicine) => {
    return medicine.id === item.medicineId
      || (item.medicineCode && medicine.medicineCode === item.medicineCode)
      || medicine.genericName === item.medicineName;
  });
  return {
    drugId: item.medicineId || matchedMedicine?.id,
    drugName: item.medicineName || matchedMedicine?.genericName || "",
    dosage: item.dosage || "",
    usageMethod: item.usageMethod || "",
    frequency: item.frequency || "",
    durationDays: item.days || 1,
    quantity: Number(item.quantity || 1),
    unitPrice: Number(item.unitPrice ?? matchedMedicine?.price ?? 0),
    remarks: selectedTemplate.value?.name ? `来自模板：${selectedTemplate.value.name}` : ""
  };
}

function removePrescriptionItem(index: number) {
  prescriptionItems.splice(index, 1);
}

async function loadPrescriptionTemplates() {
  templateLoading.value = true;
  try {
    const [publicPage, departmentPage, doctorPage] = await Promise.all([
      catalogApi.prescriptionTemplates({ scope: "PUBLIC", size: 100 }),
      workflow.visitCase?.departmentId
        ? catalogApi.prescriptionTemplates({ scope: "DEPARTMENT", departmentId: workflow.visitCase.departmentId, size: 100 })
        : Promise.resolve({ items: [] }),
      auth.profileId
        ? catalogApi.prescriptionTemplates({ scope: "DOCTOR", doctorProfileId: auth.profileId, size: 100 })
        : Promise.resolve({ items: [] })
    ]);
    const merged = [...(publicPage.items || []), ...(departmentPage.items || []), ...(doctorPage.items || [])];
    templates.value = Array.from(new Map(merged.map((item) => [item.id, item])).values());
    if (!selectedTemplateId.value && templates.value.length) {
      selectedTemplateId.value = templates.value[0].id;
    }
    if (selectedTemplateId.value) {
      selectedTemplate.value = templates.value.find((item) => item.id === selectedTemplateId.value);
      if (selectedTemplate.value && !selectedTemplate.value.items) {
        await selectTemplate(selectedTemplateId.value);
      }
    }
  } catch (error) {
    const message = error instanceof Error && error.message ? error.message : "处方模板加载失败";
    ElMessage.warning(message);
  } finally {
    templateLoading.value = false;
  }
}

async function selectTemplate(templateId?: number) {
  if (!templateId) {
    selectedTemplate.value = undefined;
    return;
  }
  templateLoading.value = true;
  try {
    selectedTemplate.value = await catalogApi.prescriptionTemplateDetail(templateId);
    selectedTemplateId.value = selectedTemplate.value.id;
  } catch (error) {
    const message = error instanceof Error && error.message ? error.message : "处方模板详情加载失败";
    ElMessage.error(message);
  } finally {
    templateLoading.value = false;
  }
}

async function applyTemplateToDraft() {
  if (!selectedTemplateId.value) {
    ElMessage.warning("请先选择处方模板");
    return;
  }
  if (!selectedTemplate.value || selectedTemplate.value.id !== selectedTemplateId.value || !selectedTemplate.value.items) {
    await selectTemplate(selectedTemplateId.value);
  }
  const items = selectedTemplate.value?.items || [];
  if (!items.length) {
    ElMessage.warning("当前模板没有药品明细");
    return;
  }
  try {
    await ElMessageBox.confirm(
      `确认将模板“${selectedTemplate.value?.name}”带入处方草稿？带入后仍需医生调整、AI 审核并人工确认。`,
      "带入处方模板",
      { type: "warning", confirmButtonText: "确认带入", cancelButtonText: "取消" }
    );
    prescriptionItems.splice(0, prescriptionItems.length, ...items.map(toPrescriptionItemFromTemplate));
    pushPrescriptionEvidence(`已将“${selectedTemplate.value?.name || "处方模板"}”带入草稿，共 ${items.length} 种药品，仍需 AI 审核和医生确认`);
    ElMessage.success("模板已带入处方草稿");
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "模板带入失败";
    ElMessage.error(message);
  }
}

async function saveDraftAsPersonalTemplate() {
  if (!canManagePrescription.value) {
    ElMessage.warning("当前账号没有保存处方模板权限");
    return;
  }
  if (!auth.profileId) {
    ElMessage.warning("当前医生账号缺少 profileId，无法保存个人模板");
    return;
  }
  if (!prescriptionItems.length) {
    ElMessage.warning("请先填写处方明细");
    return;
  }
  const incomplete = prescriptionItems.some((item) => !item.drugName?.trim());
  if (incomplete) {
    ElMessage.warning("请先补全药品名称再保存模板");
    return;
  }
  try {
    const result = await ElMessageBox.prompt("请输入个人模板名称", "保存为个人模板", {
      inputValue: `${diagnosisText.value === "-" ? "常用" : diagnosisText.value.slice(0, 12)}处方模板`,
      inputPattern: /\S{2,}/,
      inputErrorMessage: "请填写至少 2 个字符的模板名称",
      confirmButtonText: "保存模板",
      cancelButtonText: "取消"
    });
    const payload = {
      templateCode: `TPL-DR-${auth.profileId}-${Date.now().toString().slice(-8)}`,
      name: result.value.trim(),
      scope: "DOCTOR",
      departmentId: workflow.visitCase?.departmentId || auth.departmentId,
      doctorProfileId: auth.profileId,
      description: `医生从就诊 ${workflow.visitCase?.id || "-"} 的处方草稿保存，后续开方仍需 AI 审核和人工确认。`,
      status: "ENABLED",
      items: prescriptionItems.map((item, index) => ({
        medicineId: item.drugId,
        medicineCode: workflow.medicines.find((medicine) => medicine.id === item.drugId)?.medicineCode,
        medicineName: item.drugName,
        unitPrice: item.unitPrice,
        quantity: item.quantity,
        dosage: item.dosage,
        frequency: item.frequency,
        usageMethod: item.usageMethod,
        days: item.durationDays,
        sortOrder: index + 1
      }))
    };
    templateLoading.value = true;
    const saved = await catalogApi.createPrescriptionTemplate(payload);
    templates.value = [saved, ...templates.value.filter((item) => item.id !== saved.id)];
    selectedTemplateId.value = saved.id;
    selectedTemplate.value = saved;
    pushPrescriptionEvidence(`个人模板“${saved.name}”已保存，共 ${saved.items?.length || prescriptionItems.length} 种药品`);
    ElMessage.success("个人处方模板已保存");
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "个人模板保存失败";
    ElMessage.error(message);
  } finally {
    templateLoading.value = false;
  }
}

async function refreshPrescriptionHistory() {
  if (!workflow.visitCase?.id && !workflow.patient.patientId) return;
  historyLoading.value = true;
  try {
    const history = await workflow.refreshDoctorPrescriptionHistory(
      workflow.visitCase?.id
        ? { visitCaseId: workflow.visitCase.id }
        : { patientId: workflow.patient.patientId }
    );
    const activePrescription = workflow.prescription?.id
      ? history.find((item) => item.id === workflow.prescription?.id) || workflow.prescription
      : history[0];
    selectedPrescriptionId.value = activePrescription?.id;
    if (activePrescription) {
      await selectPrescription(activePrescription);
    }
  } catch (error) {
    const message = error instanceof Error && error.message ? error.message : "历史处方加载失败";
    ElMessage.warning(message);
  } finally {
    historyLoading.value = false;
  }
}

async function selectPrescription(row: PrescriptionRecord) {
  selectedPrescriptionId.value = row.id;
  workflow.prescription = row;
  workflow.prescriptionAiReview = row.aiReview;
  prescriptionItems.splice(0, prescriptionItems.length, ...(row.items || []).map((item) => ({
    drugId: item.drugId,
    drugName: item.drugName,
    dosage: item.dosage || "",
    usageMethod: item.usageMethod || "",
    frequency: item.frequency || "",
    durationDays: item.durationDays || 1,
    quantity: item.quantity,
    unitPrice: Number(item.unitPrice || 0),
    remarks: item.remarks || ""
  })));
  if (row.templateId) {
    selectedTemplateId.value = row.templateId;
    await selectTemplate(row.templateId);
  }
}

function draftSummary() {
  return prescriptionItems
    .slice(0, 5)
    .map((item) => `${item.drugName || "未命名药品"} x${item.quantity || 0}，${item.dosage || "未填剂量"}，${item.usageMethod || "未填用法"}，${item.frequency || "未填频次"}`)
    .join("；");
}

async function createPrescription() {
  if (prescriptionAction.value || workflow.busy) {
    ElMessage.warning("处方操作正在处理中，请勿重复点击");
    return;
  }
  if (!ensureDoctorContext()) return;
  if (!prescriptionItems.length) {
    ElMessage.warning("请先新增处方药品明细");
    return;
  }
  const incomplete = prescriptionItems.filter((item) => {
    return !item.drugName?.trim() || !item.dosage?.trim() || !item.usageMethod?.trim() || !item.frequency?.trim();
  });
  if (incomplete.length) {
    ElMessage.warning("请补全药品名称、剂量、用法和频次后再开立处方");
    return;
  }
  try {
    await ElMessageBox.confirm(
      `确认开立处方草稿？\n患者：${workflow.patient.realName}\n药品：${draftSummary()}\n预计金额：￥${draftTotal.value.toFixed(2)}`,
      "确认开立处方",
      { type: "warning", confirmButtonText: "确认开立", cancelButtonText: "取消" }
    );
    prescriptionAction.value = "create";
    const prescription = await workflow.createPrescription(prescriptionItems, { templateId: selectedTemplateId.value });
    selectedPrescriptionId.value = prescription.id;
    pushPrescriptionEvidence(`处方草稿已开立，共 ${prescription.items?.length || prescriptionItems.length} 种药品，预计金额 ${Number(prescription.totalAmount || draftTotal.value || 0).toFixed(2)} 元`);
    await refreshPrescriptionHistory();
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "处方开立失败";
    ElMessage.error(message);
  } finally {
    prescriptionAction.value = "";
  }
}

async function generateReview() {
  if (prescriptionAction.value || workflow.busy) {
    ElMessage.warning("处方操作正在处理中，请勿重复点击");
    return;
  }
  if (!ensureDoctorContext()) return;
  if (!workflow.prescription) {
    ElMessage.warning("请先开立处方草稿");
    return;
  }
  try {
    await ElMessageBox.confirm(
      "确认生成 AI 处方审核意见？AI 结果仅作为辅助，医生必须阅读后再确认处方。",
      "生成 AI 审核",
      { type: "warning", confirmButtonText: "确认生成", cancelButtonText: "取消" }
    );
    prescriptionAction.value = "review";
    const result = await workflow.generatePrescriptionAiReview();
    draftDirtyAfterReview.value = false;
    pushPrescriptionEvidence(`AI 辅助审核已生成：${riskText(result.riskLevel)}，${reviewStatusText(result.reviewStatus)}`);
    reviewVisible.value = true;
    await refreshPrescriptionHistory();
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "AI 审核生成失败";
    ElMessage.error(message);
  } finally {
    prescriptionAction.value = "";
  }
}

async function confirmPrescription() {
  if (prescriptionAction.value || workflow.busy) {
    ElMessage.warning("处方操作正在处理中，请勿重复点击");
    return;
  }
  if (!ensureDoctorContext()) return;
  const currentReview = review.value;
  if (!currentReview?.id) {
    ElMessage.warning("请先生成 AI 审核意见");
    return;
  }
  let manualOverrideReason = "";
  const riskLevel = String(currentReview.riskLevel || "").toUpperCase();
  try {
    if (["HIGH", "CRITICAL"].includes(riskLevel)) {
      const result = await ElMessageBox.prompt("该处方存在高风险提示，请填写医生人工覆盖原因", "高风险处方确认", {
        inputValue: "已人工核对诊断、过敏史和用药禁忌，确认继续用药。",
        inputPattern: /\S{6,}/,
        inputErrorMessage: "请填写至少 6 个字符的覆盖原因",
        confirmButtonText: "继续确认",
        cancelButtonText: "取消"
      });
      manualOverrideReason = result.value.trim();
    }
    await ElMessageBox.confirm(
      `确认提交处方并生成收费单？\n处方：${workflow.prescription?.prescriptionNo || workflow.prescription?.id}\nAI 风险：${currentReview.riskLevel || "-"}\n医生已阅读审核意见并确认负责。`,
      "医生确认处方",
      { type: "warning", confirmButtonText: "确认提交", cancelButtonText: "取消" }
    );
    prescriptionAction.value = "confirm";
    const prescription = await workflow.confirmReviewedPrescription(manualOverrideReason);
    if (prescription?.chargeBillId) {
      ElMessage.success(`已生成处方收费单 ${prescription.chargeBillId}`);
    }
    pushPrescriptionEvidence(`处方已确认${prescription.chargeBillId ? `，已生成收费单 ${prescription.chargeBillId}` : ""}，AI 风险为${riskText(currentReview.riskLevel)}`);
    billsVisible.value = true;
    await refreshPrescriptionHistory();
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "医生确认处方失败";
    ElMessage.error(message);
  } finally {
    prescriptionAction.value = "";
  }
}

function pushPrescriptionEvidence(message: string) {
  prescriptionEvidence.value = [`${new Date().toLocaleTimeString()} ${message}`, ...prescriptionEvidence.value].slice(0, 8);
}

function reviewRaw(reviewRecord?: PrescriptionAiReviewResponse) {
  if (!reviewRecord?.rawResult) return undefined;
  try {
    return JSON.parse(reviewRecord.rawResult);
  } catch {
    return undefined;
  }
}

function reviewResult(reviewRecord?: PrescriptionAiReviewResponse) {
  const raw = reviewRaw(reviewRecord);
  return raw?.result || raw || {};
}

function reviewChecks(reviewRecord?: PrescriptionAiReviewResponse): string[] {
  const result = reviewResult(reviewRecord);
  const fields = [
    result.checkItems,
    result.detectedInteractions,
    result.interactions,
    result.riskTips,
    result.safetyWarnings,
    result.warnings
  ];
  return fields.flatMap((value) => {
    if (!value) return [];
    if (Array.isArray(value)) {
      return value.map((item) => typeof item === "string" ? item : JSON.stringify(item));
    }
    return [String(value)];
  }).filter(Boolean);
}

function reviewRagHits(reviewRecord?: PrescriptionAiReviewResponse): string[] {
  const raw = reviewRaw(reviewRecord);
  const metadataHits = raw?.metadata?.ragHits || raw?.ragHits || raw?.ragContext?.hits;
  if (Array.isArray(metadataHits)) {
    return metadataHits.map((item: any) => item.content || item.documentTitle || item.chunkNo || JSON.stringify(item)).filter(Boolean);
  }
  if (raw?.ragHit) return ["AI 调用记录标记已命中 RAG 知识片段"];
  return [];
}

function reviewDrugSafetyFindings(reviewRecord?: PrescriptionAiReviewResponse): any[] {
  const result = reviewResult(reviewRecord);
  const list = result?.drugSafetyFindings || result?.findings;
  return Array.isArray(list) ? list : [];
}

function reviewExternalCitations(reviewRecord?: PrescriptionAiReviewResponse): (TcmExternalCitation & TcmCompatibilityEvidence)[] {
  const result = reviewResult(reviewRecord);
  const cites = Array.isArray(result?.externalCitations) ? result.externalCitations : [];
  const compat = Array.isArray(result?.compatibilityEvidences) ? result.compatibilityEvidences : [];
  const merged = [...compat, ...cites];
  const seen = new Set<string>();
  return merged.filter((item: any) => {
    const key = String(item?.citationId || `${item?.herbA || item?.herbName || ""}-${item?.section || ""}-${item?.snippet || ""}`);
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

function riskTagType(risk?: string) {
  const normalized = String(risk || "").toUpperCase();
  if (["HIGH", "CRITICAL"].includes(normalized)) return "danger";
  if (normalized === "MEDIUM") return "warning";
  return "success";
}

function riskText(risk?: string) {
  return ({
    LOW: "低风险",
    MEDIUM: "中风险",
    HIGH: "高风险",
    CRITICAL: "极高风险"
  } as Record<string, string>)[String(risk || "").toUpperCase()] || risk || "-";
}

function templateScopeText(scope?: string) {
  return ({
    PUBLIC: "公共模板",
    DEPARTMENT: "科室模板",
    DOCTOR: "个人模板"
  } as Record<string, string>)[String(scope || "").toUpperCase()] || "处方模板";
}

function prescriptionStatusText(status?: string) {
  return ({
    DRAFT: "草稿",
    REVIEWED: "已审核",
    CONFIRMED: "已确认",
    PAID: "已缴费",
    DISPENSED: "已发药",
    WITHDRAWN: "已撤回",
    CANCELLED: "已取消"
  } as Record<string, string>)[String(status || "").toUpperCase()] || status || "-";
}

function reviewStatusText(status?: string) {
  return ({
    PENDING: "待审核",
    COMPLETED: "已生成",
    CONFIRMED: "已确认",
    FAILED: "失败",
    READY_FOR_CONFIRM: "待医生确认",
    CONFIRMED_BOUND: "已绑定确认",
    SUPERSEDED: "已被新审核替代"
  } as Record<string, string>)[String(status || "").toUpperCase()] || status || "-";
}

function medicalTechStatusText(status?: string) {
  return ({
    DRAFT: "草稿",
    SUBMITTED: "已提交",
    PAID: "已缴费",
    ACCEPTED: "已受理",
    SAMPLE_COLLECTED: "已采样",
    IN_PROGRESS: "执行中",
    COMPLETED: "已完成",
    FINAL_RESULT: "结果已出",
    FINAL_RESULT_CONFIRMED: "结果已确认",
    REPORTED: "已报告",
    CANCELLED: "已取消"
  } as Record<string, string>)[String(status || "").toUpperCase()] || status || "-";
}

function billStatusText(status?: string) {
  return ({
    UNPAID: "待缴费",
    PAID: "已缴费",
    SETTLED: "已结算",
    CANCELLED: "已取消",
    REFUNDED: "已退费",
    PARTIAL_REFUNDED: "部分退费"
  } as Record<string, string>)[String(status || "").toUpperCase()] || status || "-";
}

async function withdrawPrescription() {
  if (!ensureDoctorContext()) return;
  if (!workflow.prescription?.id) {
    ElMessage.warning("暂无可撤回处方");
    return;
  }
  try {
    const result = await ElMessageBox.prompt("请输入撤回原因", "撤回未支付处方", {
      inputValue: "发现处方需纠错，撤回后重新开立。",
      inputPattern: /\S{2,}/,
      inputErrorMessage: "请填写至少 2 个字符的撤回原因",
      confirmButtonText: "确认撤回",
      cancelButtonText: "取消"
    });
    const prescription = await workflow.withdrawPrescription(result.value.trim());
    pushPrescriptionEvidence(`处方已撤回，当前状态：${prescriptionStatusText(prescription.status)}`);
    await refreshPrescriptionHistory();
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "处方撤回失败";
    pushPrescriptionEvidence(`撤回失败：prescriptionId=${workflow.prescription?.id || "-"}，${message}`);
    ElMessage.error(message);
  }
}

async function viewPrescriptionBills() {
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
  if (unpaidPrescriptionBills.value.length) {
    ElMessage.success(`已找到 ${unpaidPrescriptionBills.value.length} 条处方待缴费记录`);
  } else {
    ElMessage.info("当前处方暂无待缴费记录");
  }
}
</script>

<template>
  <div class="page doctor-glass-page">
    <section class="surface section">
      <h2 class="section-title">患者信息</h2>
      <PatientSummary />
    </section>

    <PrescriptionAgentPanel
      :visit-case-id="workflow.visitCase?.id ?? null"
      :target-doctor-staff-id="auth.role === 'ADMIN' ? (workflow.visitCase?.doctorStaffId ?? null) : null"
      @saved="refreshPrescriptionHistory()"
    />

    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">诊疗上下文</h2>
        <el-button :icon="Refresh" :loading="workflow.busy" @click="workflow.loadMedicalRecordHome(workflow.visitCase?.id)">刷新上下文</el-button>
      </div>
      <el-descriptions :column="3" border>
        <el-descriptions-item label="就诊ID">{{ workflow.visitCase?.id || '-' }}</el-descriptions-item>
        <el-descriptions-item label="诊断结论">{{ diagnosisText }}</el-descriptions-item>
        <el-descriptions-item label="预问诊">{{ currentContext.preConsultation?.summary || '-' }}</el-descriptions-item>
        <el-descriptions-item label="初诊记录" :span="3">{{ initialConsultationText }}</el-descriptions-item>
      </el-descriptions>
      <el-table
        class="mt-12"
        :data="resultSummaryRows"
        size="small"
        border
        empty-text="暂无检查 / 检验结果回流"
      >
        <el-table-column prop="resultType" label="类型" width="90" />
        <el-table-column prop="itemName" label="项目" min-width="150" />
        <el-table-column prop="statusText" label="状态" width="120" />
        <el-table-column prop="resultContent" label="结果明细" min-width="220" show-overflow-tooltip />
        <el-table-column prop="conclusion" label="结论" min-width="220" show-overflow-tooltip />
      </el-table>
    </section>

    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">开立处方</h2>
        <el-tag type="success">处方金额 {{ Number(total || 0).toFixed(2) }} 元</el-tag>
        <el-button :icon="Refresh" :loading="workflow.busy" @click="workflow.loadCatalogItems()">刷新药品</el-button>
        <el-tooltip :disabled="!createDisabledReason" :content="createDisabledReason" placement="top">
          <span class="inline-action">
            <el-button :icon="CirclePlus" type="primary" :loading="prescriptionAction === 'create' || workflow.busy" :disabled="actionBusy || Boolean(createDisabledReason)" @click="createPrescription">1 开立处方</el-button>
          </span>
        </el-tooltip>
        <el-tooltip :disabled="!reviewDisabledReason" :content="reviewDisabledReason" placement="top">
          <span class="inline-action">
            <el-button :icon="MagicStick" type="warning" :loading="prescriptionAction === 'review' || workflow.busy" :disabled="actionBusy || Boolean(reviewDisabledReason)" @click="generateReview">2 AI 辅助审核</el-button>
          </span>
        </el-tooltip>
        <el-tooltip :disabled="!confirmDisabledReason" :content="confirmDisabledReason" placement="top">
          <span class="inline-action">
            <el-button :icon="DocumentChecked" type="primary" :loading="prescriptionAction === 'confirm' || workflow.busy" :disabled="actionBusy || Boolean(confirmDisabledReason)" @click="confirmPrescription">3 医生确认处方</el-button>
          </span>
        </el-tooltip>
        <el-button :icon="Remove" type="danger" plain :disabled="!canWithdrawPrescription" :loading="workflow.busy" @click="withdrawPrescription">撤回纠错</el-button>
        <el-button :icon="Money" type="success" :loading="workflow.busy" @click="viewPrescriptionBills">4 查看待缴费</el-button>
        <el-button type="primary" plain :loading="cdssLoading" :disabled="!hasPrescriptionItems || cdssLoading" @click="openDraftCdssPreview">
          合理用药 CDSS & 24h 用药轴
        </el-button>
      </div>
      <el-alert
        class="mt-12"
        type="info"
        :closable="false"
        title="处方流程：先带入模板或新增药品，再开立处方，随后进行 AI 辅助审核，最后由医生确认并生成待缴费记录。"
      />
      <el-alert
        v-if="!canManagePrescription"
        class="mt-12"
        type="warning"
        :closable="false"
        title="当前页面需要门诊医生或管理员权限；全功能查看账号需确认后端 token 的 activeRole 为 ADMIN。"
      />
      <el-alert
        v-else-if="!canQueryBills"
        class="mt-12"
        type="warning"
          :closable="false"
          title="医生端可开立并确认处方，但收费明细查询请在患者端或收费员端完成。"
      />
      <el-form label-width="100px" class="prescription-form">
        <el-form-item label="处方模板">
          <div class="medicine-picker">
            <el-select
              v-model="selectedTemplateId"
              filterable
              clearable
              placeholder="选择公共 / 科室 / 个人模板"
              class="medicine-select"
              popper-class="doctor-glass-popper"
              :loading="templateLoading"
              @change="selectTemplate"
            >
              <el-option
                v-for="item in templateOptions"
                :key="item.id"
                :label="`${item.name}（${templateScopeText(item.scope)}）`"
                :value="item.id"
              >
                <span>{{ item.name }}</span>
                <span class="option-meta">{{ templateScopeText(item.scope) }}</span>
              </el-option>
            </el-select>
            <el-button :icon="Refresh" :loading="templateLoading" @click="loadPrescriptionTemplates">刷新模板</el-button>
            <el-button :icon="CirclePlus" type="primary" plain :loading="templateLoading" @click="applyTemplateToDraft">带入模板</el-button>
            <el-button :icon="DocumentChecked" plain :loading="templateLoading" @click="saveDraftAsPersonalTemplate">保存为个人模板</el-button>
          </div>
        </el-form-item>
        <el-form-item v-if="selectedTemplate" label="模板说明">
          <div class="template-summary">
            <el-tag>{{ templateScopeText(selectedTemplate.scope) }}</el-tag>
            <span>{{ selectedTemplate.description || '暂无说明' }}</span>
            <span class="muted">模板药品 {{ selectedTemplate.items?.length || 0 }} 种</span>
          </div>
        </el-form-item>
        <el-form-item label="选择药品">
          <div class="medicine-picker">
            <el-checkbox v-model="onlyTcmMedicines" border size="small">仅看中药饮片</el-checkbox>
            <el-select v-model="selectedMedicineId" filterable placeholder="请选择药品" class="medicine-select" popper-class="doctor-glass-popper">
              <el-option
                v-for="item in filteredMedicines"
                :key="item.id"
                :label="`${item.genericName}${item.specification ? `（${item.specification}/${item.unit || '件'}）` : ''}`"
                :value="item.id"
              >
                <span>{{ item.genericName }}</span>
                <span class="option-meta">{{ item.dosageForm || "" }} {{ item.specification || "" }}/{{ item.unit || "件" }} {{ item.price ? `￥${Number(item.price).toFixed(2)}` : "" }}</span>
              </el-option>
            </el-select>
            <el-button :icon="CirclePlus" type="primary" plain @click="addMedicine">新增药品</el-button>
            <el-button
              plain
              type="success"
              :disabled="!isTcmMedicine(medicineMetaById(selectedMedicineId))"
              @click="openMonograph(selectedMedicineId)"
            >
              药典信息
            </el-button>
          </div>
        </el-form-item>
      </el-form>
      <el-table
        v-if="selectedTemplateItemRows.length"
        :data="selectedTemplateItemRows"
        size="small"
        border
        stripe
        class="mt-12"
        empty-text="当前模板暂无明细"
      >
        <el-table-column prop="medicineName" label="模板药品" min-width="150" />
        <el-table-column prop="dosage" label="剂量" width="120" />
        <el-table-column prop="usageMethod" label="用法" width="120" />
        <el-table-column prop="frequency" label="频次" width="130" />
        <el-table-column prop="days" label="疗程" width="90" />
        <el-table-column prop="quantity" label="数量" width="90" />
      </el-table>
      <el-alert
        v-if="selectedTemplateItemRows.length && !hasPrescriptionItems"
        class="mt-12"
        type="warning"
        :closable="false"
        title="上方表格只是模板预览，点击“带入模板”后药品才会进入下方处方明细。"
      />
      <el-table :data="prescriptionItems" border stripe empty-text="暂无处方明细，请先选择药品新增">
        <el-table-column label="药品" min-width="170">
          <template #default="{ row }">
            <el-input v-model="row.drugName" />
          </template>
        </el-table-column>
        <el-table-column label="剂量" min-width="110">
          <template #default="{ row }">
            <el-input v-model="row.dosage" placeholder="如 10ml" />
          </template>
        </el-table-column>
        <el-table-column label="用法" min-width="110">
          <template #default="{ row }">
            <el-input v-model="row.usageMethod" placeholder="口服/外用" />
          </template>
        </el-table-column>
        <el-table-column label="频次" min-width="120">
          <template #default="{ row }">
            <el-input v-model="row.frequency" placeholder="每日三次" />
          </template>
        </el-table-column>
        <el-table-column label="天数" width="110">
          <template #default="{ row }">
            <el-input-number v-model="row.durationDays" :min="1" :step="1" controls-position="right" />
          </template>
        </el-table-column>
        <el-table-column label="数量" width="110">
          <template #default="{ row }">
            <el-input-number v-model="row.quantity" :min="1" :step="1" controls-position="right" />
          </template>
        </el-table-column>
        <el-table-column label="单价" width="130">
          <template #default="{ row }">
            <el-input-number v-model="row.unitPrice" :min="0" :precision="2" controls-position="right" />
          </template>
        </el-table-column>
        <el-table-column label="备注" min-width="150">
          <template #default="{ row }">
            <el-input v-model="row.remarks" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="140" fixed="right">
          <template #default="{ row, $index }">
            <el-button
              v-if="isTcmMedicine(medicineMetaById(row.drugId))"
              link
              type="success"
              size="small"
              @click="openMonograph(row.drugId, row.drugName)"
            >
              药典
            </el-button>
            <el-button :icon="Delete" circle text type="danger" @click="removePrescriptionItem($index)" />
          </template>
        </el-table-column>
      </el-table>
      <el-collapse class="mt-12">
        <el-collapse-item :title="`院内药品目录参考（共 ${workflow.medicines.length} 种，点击展开）`" name="medicine-catalog">
          <DataTable
            :rows="workflow.medicines.filter((m) => !String(m.genericName || '').includes('超库存边界'))"
            :columns="[
              { prop: 'medicineCode', label: '药品编码', width: 165 },
              { prop: 'genericName', label: '药品名称' },
              { prop: 'specification', label: '药品规格' },
              { prop: 'dosageForm', label: '剂型', width: 100 },
              { prop: 'unit', label: '单位', width: 80 },
              { prop: 'price', label: '单价', width: 90 }
            ]"
          />
        </el-collapse-item>
      </el-collapse>
    </section>

    <section v-if="workflow.prescription" class="surface section">
      <h2 class="section-title">处方状态</h2>
      <el-descriptions :column="4" border>
        <el-descriptions-item label="处方ID">{{ workflow.prescription.id }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ prescriptionStatusText(workflow.prescription.status) }}</el-descriptions-item>
        <el-descriptions-item label="来源模板">{{ selectedTemplate?.name || '-' }}</el-descriptions-item>
        <el-descriptions-item label="收费单">{{ workflow.prescription.chargeBillId || '-' }}</el-descriptions-item>
        <el-descriptions-item label="操作">
          <el-tooltip :disabled="!reviewDisabledReason" :content="reviewDisabledReason" placement="top">
            <span class="inline-action">
              <el-button size="small" :icon="MagicStick" :loading="prescriptionAction === 'review' || workflow.busy" :disabled="actionBusy || Boolean(reviewDisabledReason)" @click="generateReview">AI 辅助审核</el-button>
            </span>
          </el-tooltip>
          <el-tooltip :disabled="!confirmDisabledReason" :content="confirmDisabledReason" placement="top">
            <span class="inline-action">
              <el-button size="small" :icon="DocumentChecked" type="primary" :loading="prescriptionAction === 'confirm' || workflow.busy" :disabled="actionBusy || Boolean(confirmDisabledReason)" @click="confirmPrescription">医生确认</el-button>
            </span>
          </el-tooltip>
          <el-button size="small" :icon="Remove" type="danger" plain :disabled="!canWithdrawPrescription" :loading="workflow.busy" @click="withdrawPrescription">撤回</el-button>
          <el-button size="small" plain :disabled="!review" @click="reviewVisible = true">审核详情</el-button>
        </el-descriptions-item>
      </el-descriptions>
      <el-alert
        v-if="draftDirtyAfterReview && review"
        class="review-alert"
        type="warning"
        :closable="false"
        title="药单已修改 · 原审核结果标记为「待复核」"
        description="您已调整处方药品、剂量或数量，请重新保存草稿并点击「AI 辅助审核」以更新配伍风险与药典依据。"
      />
      <el-alert
        v-if="review"
        class="review-alert"
        type="warning"
        :closable="false"
        title="AI 审核意见仅供医生确认前参考"
        :description="`${riskText(review.riskLevel)}：${review.medicationSuggestions || ''} ${review.interactionWarnings || ''}`"
      />
      <el-alert
        v-if="review && ['HIGH', 'CRITICAL'].includes(String(review.riskLevel || '').toUpperCase())"
        class="review-alert"
        type="error"
        :closable="false"
        title="高风险处方需医生人工覆盖确认"
        description="确认时必须填写人工覆盖原因；如需纠错，请先撤回未支付处方后重新开立。"
      />
    </section>

    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">历史处方与 AI 审核</h2>
        <el-button :icon="Refresh" :loading="historyLoading" @click="refreshPrescriptionHistory">刷新历史</el-button>
      </div>
      <el-table
        :data="historyRows"
        border
        stripe
        highlight-current-row
        row-key="id"
        :current-row-key="selectedPrescriptionId"
        empty-text="当前就诊暂无历史处方"
        @row-click="selectPrescription"
      >
        <el-table-column prop="id" label="处方ID" width="100" />
        <el-table-column prop="prescriptionNo" label="处方号" min-width="170" show-overflow-tooltip />
        <el-table-column prop="diagnosisSummary" label="诊断" min-width="160" show-overflow-tooltip />
        <el-table-column label="状态" width="120">
          <template #default="{ row }">{{ prescriptionStatusText(row.status) }}</template>
        </el-table-column>
        <el-table-column label="AI风险" width="120">
          <template #default="{ row }">
            <el-tag :type="riskTagType(row.aiReview?.riskLevel)">{{ riskText(row.aiReview?.riskLevel) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="审核状态" width="150">
          <template #default="{ row }">{{ reviewStatusText(row.aiReview?.reviewStatus) }}</template>
        </el-table-column>
        <el-table-column label="检测项" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">{{ reviewChecks(row.aiReview).join('；') || row.aiReview?.interactionWarnings || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button size="small" plain @click.stop="selectPrescription(row); reviewVisible = Boolean(row.aiReview)">详情</el-button>
            <el-button size="small" type="primary" plain :loading="cdssLoading" @click.stop="openSavedPrescriptionCdss(row)">CDSS/用药轴</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section v-if="prescriptionEvidence.length" class="surface section">
      <h2 class="section-title">处方异常处理证据</h2>
      <el-alert
        v-for="item in prescriptionEvidence"
        :key="item"
        :title="item"
        type="info"
        :closable="false"
        class="evidence-alert"
      />
    </section>

    <el-drawer v-model="reviewVisible" size="54%" title="AI 处方审核详情">
      <div class="page">
        <section class="surface section">
          <h2 class="section-title">审核结论</h2>
          <el-descriptions v-if="review" :column="2" border>
            <el-descriptions-item label="审核记录">{{ review.id }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ reviewStatusText(review.reviewStatus) }}</el-descriptions-item>
            <el-descriptions-item label="风险等级">
              <el-tag :type="riskTagType(review.riskLevel)">{{ riskText(review.riskLevel) }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="审核时间">{{ review.reviewedAt || '-' }}</el-descriptions-item>
            <el-descriptions-item label="用药建议" :span="2">{{ review.medicationSuggestions || '-' }}</el-descriptions-item>
            <el-descriptions-item label="相互作用" :span="2">{{ review.interactionWarnings || '-' }}</el-descriptions-item>
          </el-descriptions>
          <el-empty v-else description="暂无 AI 审核结果" />
        </section>

        <section class="surface section">
          <h2 class="section-title">检测项与依据</h2>
          <el-alert
            v-for="(finding, idx) in reviewDrugSafetyFindings(review)"
            :key="finding.ruleCode || idx"
            :title="`[${finding.riskLevel || 'WARN'}] ${finding.warningMessage || finding.ruleCode}`"
            :description="finding.clinicalAdvice || ''"
            :type="['HIGH', 'CRITICAL'].includes(String(finding.riskLevel || '').toUpperCase()) ? 'error' : 'warning'"
            :closable="false"
            show-icon
            class="evidence-alert"
          />
          <el-alert
            v-for="item in reviewChecks(review)"
            :key="item"
            :title="item"
            type="warning"
            :closable="false"
            class="evidence-alert"
          />
          <el-empty v-if="!reviewDrugSafetyFindings(review).length && !reviewChecks(review).length" description="AI 未返回额外检测项" />
          <el-divider content-position="left">《中国药典》配伍与原文依据</el-divider>
          <div
            v-for="(cite, idx) in reviewExternalCitations(review)"
            :key="cite.citationId || idx"
            style="padding: 10px 12px; margin-bottom: 8px; border-radius: 8px; background: #fffbeb; border: 1px solid #f59e0b"
          >
            <div style="display: flex; justify-content: space-between; font-weight: 600; color: #92400e; margin-bottom: 4px">
              <span>
                {{ cite.herbA && cite.herbB ? `${cite.herbA} × ${cite.herbB}` : (cite.herbName || "中药饮片") }}
                · 【{{ cite.section || "注意" }}】
              </span>
              <span style="font-size: 12px; font-weight: 400">
                {{ cite.source || "《中国药典》2025年版一部" }}<template v-if="cite.page"> · P{{ cite.page }}</template>
              </span>
            </div>
            <div style="font-size: 13px; line-height: 1.55; color: #1e293b">{{ cite.snippet || "-" }}</div>
            <div v-if="cite.citationId" style="font-size: 11px; color: #94a3b8; margin-top: 4px">条文编号：{{ cite.citationId }}</div>
          </div>
          <el-alert
            v-for="item in reviewRagHits(review)"
            :key="item"
            :title="item"
            type="info"
            :closable="false"
            class="evidence-alert"
          />
          <el-empty v-if="!reviewExternalCitations(review).length && !reviewRagHits(review).length" description="暂无对应药典条文" />
        </section>

        <section class="surface section">
          <h2 class="section-title">处方明细</h2>
          <DataTable
            :rows="workflow.prescription?.items || []"
            empty-text="暂无处方明细"
            :columns="[
              { prop: 'drugName', label: '药品' },
              { prop: 'dosage', label: '剂量' },
              { prop: 'usageMethod', label: '用法' },
              { prop: 'frequency', label: '频次' },
              { prop: 'quantity', label: '数量', width: 90 },
              { prop: 'amount', label: '金额', width: 100 }
            ]"
          />
        </section>
      </div>
    </el-drawer>

    <HerbMonographDrawer
      v-model="monographVisible"
      :medicine-id="monographMedicineId"
      :medicine-name="monographMedicineName"
      default-role="DOCTOR"
    />

    <PrescriptionCdssDrawer
      v-if="cdssDrawerMounted"
      v-model="cdssVisible"
      :analysis="cdssAnalysis"
      :loading="cdssLoading"
      :error-message="cdssError"
      :mode-label="cdssModeLabel"
      @retry="retryCdssAction"
    />

    <el-drawer v-model="billsVisible" size="58%" title="处方待缴费">
      <div class="page">
        <section class="surface section">
          <h2 class="section-title">处方状态</h2>
          <el-descriptions v-if="workflow.prescription" :column="4" border>
            <el-descriptions-item label="处方ID">{{ workflow.prescription.id }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ prescriptionStatusText(workflow.prescription.status) }}</el-descriptions-item>
            <el-descriptions-item label="收费单">{{ workflow.prescription.chargeBillId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="AI审核">{{ reviewStatusText(review?.reviewStatus) }}</el-descriptions-item>
          </el-descriptions>
          <el-empty v-else description="暂无处方" />
        </section>

        <section class="surface section">
          <h2 class="section-title">待缴费记录</h2>
          <el-alert
            v-if="!canQueryBills && workflow.prescription?.chargeBillId"
            class="billing-alert"
            type="warning"
            :closable="false"
            title="收费明细查询未就绪"
            description="当前医生账号没有收费单查询权限；处方已返回收费单号，患者端或收费员端可继续完成缴费。"
          />
          <DataTable
            :rows="unpaidPrescriptionBillRows"
            empty-text="暂无可直接读取的处方待缴费明细"
            :columns="[
              { prop: 'id', label: '收费单', width: 100 },
              { prop: 'billNo', label: '单据号' },
              { prop: 'itemName', label: '项目' },
              { prop: 'totalAmount', label: '金额', width: 100 },
              { prop: 'statusText', label: '状态', width: 100 }
            ]"
          />
        </section>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.review-alert {
  margin-top: 16px;
}

.billing-alert {
  margin-bottom: 12px;
}

.prescription-form {
  margin-top: 16px;
}

.medicine-picker {
  display: flex;
  gap: 8px;
  width: 100%;
}

.medicine-select {
  flex: 1;
}

.inline-action {
  display: inline-flex;
}

.option-meta {
  float: right;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.template-summary {
  align-items: center;
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  line-height: 1.5;
}

.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.evidence-alert + .evidence-alert {
  margin-top: 8px;
}
</style>
