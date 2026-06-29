<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { useRoute } from "vue-router";
import { DocumentChecked, MagicStick, Refresh } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { useWorkflowStore } from "../../stores/workflow";
import PatientSummary from "../common/PatientSummary.vue";

const props = defineProps<{ mode: string }>();
const workflow = useWorkflowStore();
const route = useRoute();
const loading = ref(false);
const loadError = ref("");
const recordAction = ref("");

const form = reactive({
  chiefComplaint: "",
  presentIllness: "",
  physicalExam: "",
  diagnosisCode: "",
  diagnosisName: "",
  treatmentAdvice: ""
});

const isDiagnosis = computed(() => props.mode.includes("diagnosis"));
const home = computed(() => workflow.recordHome);
const primaryDiagnosis = computed(() => home.value?.diagnoses.find((item) => item.primaryDiagnosis) || home.value?.diagnoses[0]);
const latestAiSuggestion = computed(() => home.value?.aiSuggestions[0]);
const archived = computed(() => Boolean(home.value?.workflowStatus.archived || workflow.archive?.status === "ARCHIVED"));
const terminalLocked = computed(() => archived.value || String(home.value?.visitCase.status || "").toUpperCase() === "COMPLETED");
const operationDisabled = computed(() => Boolean(recordAction.value) || workflow.busy || terminalLocked.value);

function fillFormFromHome() {
  const initial = home.value?.initialConsultation;
  form.chiefComplaint = initial?.chiefComplaint || "";
  form.presentIllness = initial?.presentIllness || "";
  form.physicalExam = initial?.physicalExam || "";
  form.diagnosisCode = primaryDiagnosis.value?.diagnosisCode || "";
  form.diagnosisName = primaryDiagnosis.value?.diagnosisName || "";
}

async function load() {
  loading.value = true;
  loadError.value = "";
  try {
    const routeVisitCaseId = Number(route.query.visitCaseId || 0);
    if (routeVisitCaseId && workflow.visitCase?.id !== routeVisitCaseId) {
      await workflow.loadVisitCaseById(routeVisitCaseId);
    } else if (workflow.visitCase?.id) {
      await workflow.loadMedicalRecordHome(workflow.visitCase.id);
    } else {
      await workflow.loadVisitCase();
    }
    fillFormFromHome();
  } catch (error: any) {
    loadError.value = error?.message || "病例首页加载失败";
  } finally {
    loading.value = false;
  }
}

async function withRecordAction<T>(key: string, action: () => Promise<T>): Promise<T | undefined> {
  if (terminalLocked.value) {
    ElMessage.warning("病案已归档，诊疗记录进入终态，不能继续编辑或重复归档");
    return undefined;
  }
  if (recordAction.value || workflow.busy) {
    ElMessage.warning("病历操作正在处理中，请勿重复提交");
    return undefined;
  }
  recordAction.value = key;
  try {
    return await action();
  } catch (error) {
    if (error === "cancel") return undefined;
    const message = error instanceof Error && error.message ? error.message : "病历操作失败";
    ElMessage.error(message);
    return undefined;
  } finally {
    recordAction.value = "";
  }
}

async function save() {
  if (!isDiagnosis.value && !form.chiefComplaint.trim()) {
    ElMessage.warning("请填写主诉");
    return;
  }
  if (isDiagnosis.value && !form.diagnosisName.trim()) {
    ElMessage.warning("请填写诊断结果");
    return;
  }
  await withRecordAction("save", async () => {
    await ElMessageBox.confirm(
      isDiagnosis.value
        ? `确认提交诊断？\n诊断：${form.diagnosisName.trim()}`
        : `确认保存病历首页？\n主诉：${form.chiefComplaint.trim()}`,
      isDiagnosis.value ? "确认诊断提交" : "确认保存病历",
      { type: "warning", confirmButtonText: "确认提交", cancelButtonText: "取消" }
    );
    if (!isDiagnosis.value) {
      await workflow.saveInitialRecord({
        chiefComplaint: form.chiefComplaint.trim(),
        presentIllness: form.presentIllness.trim(),
        physicalExam: form.physicalExam.trim()
      });
    }
    if (form.diagnosisName.trim()) {
      await workflow.saveDiagnosisRecord({
        diagnosisCode: form.diagnosisCode.trim(),
        diagnosisName: form.diagnosisName.trim(),
        primaryDiagnosis: true
      });
    }
    fillFormFromHome();
  });
}

async function generateAiSuggestion() {
  if (!form.chiefComplaint.trim() && !form.diagnosisName.trim()) {
    ElMessage.warning("请先填写主诉或诊断上下文");
    return;
  }
  await withRecordAction("ai-suggestion", async () => {
    await ElMessageBox.confirm(
      "确认生成 AI 建议？AI 内容仅作为辅助，医生需复核后再用于诊疗记录。",
      "生成 AI 建议",
      { type: "warning", confirmButtonText: "确认生成", cancelButtonText: "取消" }
    );
    await workflow.createAiSuggestionDraft({
      chiefComplaint: form.chiefComplaint,
      presentIllness: form.presentIllness,
      physicalExam: form.physicalExam,
      diagnosisName: form.diagnosisName,
      treatmentAdvice: form.treatmentAdvice
    }, isDiagnosis.value ? "DIAGNOSIS" : "ORDER");
  });
}

async function archive() {
  await withRecordAction("archive", async () => {
    await ElMessageBox.confirm("确认基于后端材料检查结果生成正式病历并归档？", "确认归档", {
      type: "warning",
      confirmButtonText: "确认归档",
      cancelButtonText: "取消"
    });
    await workflow.generateRecordAndArchive();
    if (workflow.visitCase?.id) await workflow.loadMedicalRecordHome(workflow.visitCase.id);
    ElMessage.success("病案已归档");
  });
}

function clear() {
  if (terminalLocked.value) {
    ElMessage.warning("病案已归档，不能清空已归档资料");
    return;
  }
  form.chiefComplaint = "";
  form.presentIllness = "";
  form.physicalExam = "";
  form.diagnosisCode = "";
  form.diagnosisName = "";
  form.treatmentAdvice = "";
}

onMounted(load);
</script>

<template>
  <div class="page">
    <section class="surface section">
      <div class="section-head">
        <h2 class="section-title">患者信息</h2>
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      </div>
      <PatientSummary />
    </section>

    <section v-if="loadError" class="surface section">
      <el-empty :description="loadError" />
    </section>

    <section v-else v-loading="loading" class="surface section">
      <div class="section-head">
        <h2 class="section-title">{{ isDiagnosis ? "确诊信息录入" : "病例首页" }}</h2>
        <el-tag v-if="archived" type="success">已归档</el-tag>
        <el-tag v-else type="warning">未归档</el-tag>
      </div>

      <el-alert
        v-if="terminalLocked"
        class="terminal-alert"
        type="success"
        :closable="false"
        title="该就诊已完成归档，诊断、AI 建议和归档操作已锁定。"
      />

      <el-descriptions v-if="home" :column="4" border class="summary-grid">
        <el-descriptions-item label="就诊号">{{ home.visitCase.visitNo }}</el-descriptions-item>
        <el-descriptions-item label="科室">{{ home.visitCase.departmentName }}</el-descriptions-item>
        <el-descriptions-item label="医生">{{ home.visitCase.doctorName }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ home.visitCase.status }}</el-descriptions-item>
        <el-descriptions-item label="挂号收费">{{ home.workflowStatus.registrationFeeLinked ? "已关联" : "未关联" }}</el-descriptions-item>
        <el-descriptions-item label="医嘱收费">{{ home.workflowStatus.orderChargeLinked ? "已关联" : "待关联" }}</el-descriptions-item>
        <el-descriptions-item label="诊断数">{{ home.diagnoses.length }}</el-descriptions-item>
        <el-descriptions-item label="医嘱数">{{ home.medicalOrders.length }}</el-descriptions-item>
      </el-descriptions>

      <el-empty v-if="!home" description="请先从医生队列接诊或选择一个就诊病例" />

      <template v-else>
        <el-form label-width="110px" class="record-form">
          <template v-if="!isDiagnosis">
            <el-form-item label="主诉">
              <el-input v-model="form.chiefComplaint" type="textarea" :rows="2" :disabled="terminalLocked" />
            </el-form-item>
            <el-form-item label="现病史">
              <el-input v-model="form.presentIllness" type="textarea" :rows="3" :disabled="terminalLocked" />
            </el-form-item>
            <el-form-item label="体格检查">
              <el-input v-model="form.physicalExam" type="textarea" :rows="2" :disabled="terminalLocked" />
            </el-form-item>
          </template>
          <el-form-item label="诊断编码">
            <el-input v-model="form.diagnosisCode" :disabled="terminalLocked" />
          </el-form-item>
          <el-form-item label="诊断结果">
            <el-input v-model="form.diagnosisName" :disabled="terminalLocked" />
          </el-form-item>
          <el-form-item label="处理意见">
            <el-input v-model="form.treatmentAdvice" type="textarea" :rows="3" :disabled="terminalLocked" />
          </el-form-item>
        </el-form>

        <div class="toolbar">
          <el-button :icon="DocumentChecked" type="primary" :loading="recordAction === 'save' || workflow.busy" :disabled="operationDisabled" @click="save">
            {{ isDiagnosis ? "确诊提交" : "保存" }}
          </el-button>
          <el-button :icon="MagicStick" type="success" :loading="recordAction === 'ai-suggestion' || workflow.busy" :disabled="operationDisabled" @click="generateAiSuggestion">
            生成 AI 建议
          </el-button>
          <el-button :icon="DocumentChecked" :loading="recordAction === 'archive' || workflow.busy" :disabled="operationDisabled" @click="archive">
            归档检查并生成病历
          </el-button>
          <el-button :icon="Refresh" :disabled="operationDisabled" @click="clear">清空</el-button>
        </div>

        <el-divider />

        <el-table :data="home.diagnoses" empty-text="暂无诊断记录">
          <el-table-column prop="diagnosisCode" label="编码" width="140" />
          <el-table-column prop="diagnosisName" label="诊断" />
          <el-table-column prop="primaryDiagnosis" label="主诊断" width="100">
            <template #default="{ row }">{{ row.primaryDiagnosis ? "是" : "否" }}</template>
          </el-table-column>
        </el-table>

        <el-table :data="home.medicalOrders" empty-text="暂无医嘱记录" class="data-table">
          <el-table-column prop="orderType" label="类型" width="140" />
          <el-table-column prop="itemName" label="项目" />
          <el-table-column prop="quantity" label="数量" width="90" />
          <el-table-column prop="chargeBillId" label="收费单" width="140" />
        </el-table>

        <el-alert
          v-if="latestAiSuggestion"
          class="ai-suggestion"
          type="success"
          :closable="false"
          title="最新 AI 建议"
          :description="latestAiSuggestion.contentJson"
        />
      </template>
    </section>

    <section v-if="workflow.archive" class="surface section">
      <h2 class="section-title">归档结果</h2>
      <el-descriptions :column="4" border>
        <el-descriptions-item label="病历ID">{{ workflow.record?.id }}</el-descriptions-item>
        <el-descriptions-item label="归档ID">{{ workflow.archive.id }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ workflow.archive.status }}</el-descriptions-item>
        <el-descriptions-item label="就诊号">{{ workflow.visitCase?.visitNo }}</el-descriptions-item>
      </el-descriptions>
    </section>
  </div>
</template>

<style scoped>
.section-head {
  align-items: center;
  display: flex;
  justify-content: space-between;
  gap: 12px;
}

.summary-grid,
.record-form,
.data-table,
.ai-suggestion,
.terminal-alert {
  margin-top: 16px;
}

.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 16px;
}
</style>
