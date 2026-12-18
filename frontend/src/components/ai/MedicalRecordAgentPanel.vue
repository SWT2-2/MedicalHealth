<template>
  <section class="agent-panel emr-agent-panel">
    <div class="agent-head">
      <div>
        <div class="agent-title-row">
          <h3>AI 病例助手（T4-3）</h3>
          <el-tag size="small" type="primary" effect="light">诊疗规则解析 · 健康数据/处方聚合 · Tool Calling 归档</el-tag>
          <el-tag v-if="archived" size="small" type="success">病案已归档</el-tag>
        </div>
        <p class="agent-sub">
          依据预设诊疗规则与医生意图自动聚合患者健康数据、检查检验与电子处方，结构化生成 8 字段规范病历并经 Tool Calling 完成归档。
        </p>
      </div>
      <el-button type="primary" :loading="loading" :disabled="!visitCaseId || archived" @click="runAssist">
        一键生成规范病历与归档预检
      </el-button>
    </div>

    <div class="rule-row">
      <el-select v-model="clinicalRuleCode" size="small" style="width: 220px" :disabled="archived">
        <el-option label="门诊初诊诊疗规则" value="OUTPATIENT_FIRST_VISIT" />
        <el-option label="复诊随访诊疗规则" value="FOLLOW_UP_VISIT" />
        <el-option label="慢病管理诊疗规则" value="CHRONIC_DISEASE_MANAGEMENT" />
      </el-select>
      <el-input
        v-model="doctorIntent"
        size="small"
        clearable
        maxlength="2000"
        :disabled="archived"
        placeholder="可选：输入医生意图指令（例如：按门诊初诊规范整理完整病历并检查是否可归档）"
      />
    </div>

    <div v-if="lastResponse" class="assist-body">
      <div class="reply-box">{{ lastResponse.reply }}</div>

      <div v-if="archiveBlocking.length" class="sub-block">
        <div class="sub-label">归档前置阻断项（纯只读预检，未写归档表）</div>
        <el-alert
          v-for="(item, idx) in archiveBlocking"
          :key="idx"
          type="warning"
          :title="item"
          :closable="false"
          show-icon
          class="status-alert"
        />
      </div>

      <div v-if="hasDraftContent" class="sub-block">
        <div class="draft-head">
          <span class="sub-label">结构化电子病历 8 字段预览（医生可直接微调）</span>
          <el-button size="small" link type="primary" @click="emit('apply-draft', { ...draftContent })">
            回填到下方主病历表单
          </el-button>
        </div>
        <div class="emr-grid">
          <div class="emr-field">
            <label>主诉</label>
            <el-input v-model="draftContent.chiefComplaint" type="textarea" :rows="2" maxlength="2000" />
          </div>
          <div class="emr-field">
            <label>现病史</label>
            <el-input v-model="draftContent.presentIllness" type="textarea" :rows="2" />
          </div>
          <div class="emr-field">
            <label>既往史</label>
            <el-input v-model="draftContent.pastHistory" type="textarea" :rows="2" />
          </div>
          <div class="emr-field">
            <label>体格检查</label>
            <el-input v-model="draftContent.physicalExam" type="textarea" :rows="2" />
          </div>
          <div class="emr-field">
            <label>辅助检查摘要</label>
            <el-input v-model="draftContent.auxiliaryExamSummary" type="textarea" :rows="2" />
          </div>
          <div class="emr-field">
            <label>处置与用药汇总</label>
            <el-input v-model="draftContent.treatmentSummary" type="textarea" :rows="2" />
          </div>
          <div class="emr-field">
            <label>诊断结论（含 ICD）</label>
            <el-input v-model="draftContent.diagnosis" type="textarea" :rows="2" />
          </div>
          <div class="emr-field">
            <label>处理意见与随访建议</label>
            <el-input v-model="draftContent.treatmentAdvice" type="textarea" :rows="2" />
          </div>
        </div>
      </div>

      <div v-if="pendingAction && !archived" class="confirm-banner">
        <div class="confirm-left">
          <div class="confirm-title">
            {{
              pendingAction.actionType === "ARCHIVE_EXISTING_RECORD"
                ? "正式病历已保存，待续接完成病案归档"
                : "待确认保存并归档电子病历（Tool Calling）"
            }}
          </div>
          <p class="confirm-desc">{{ pendingAction.payloadSummary }}</p>
        </div>
        <el-button type="success" :loading="confirming" @click="confirmArchive">
          {{
            pendingAction.actionType === "ARCHIVE_EXISTING_RECORD"
              ? "续接通过 Tool Calling 完成归档"
              : "确认并通过 Tool Calling 保存并归档"
          }}
        </el-button>
      </div>

      <el-alert
        v-if="archiveResultText"
        :type="archiveResultType"
        show-icon
        :closable="false"
        class="status-alert"
        :title="archiveResultText"
      />
    </div>

    <AiToolTracePanel
      :tool-calls="lastToolCalls"
      :mode="lastMode"
      :record-id="lastRecordId"
      :default-expanded="lastToolCalls.length > 0"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import { aiAgentApi } from "../../api/services";
import type { AiAgentResponse, AiPendingActionView, MedicalRecordAgentContent, ToolCallTrace } from "../../types";
import AiToolTracePanel from "../common/AiToolTracePanel.vue";

const props = defineProps<{
  visitCaseId?: number | null;
  targetDoctorStaffId?: number | null;
  archived?: boolean;
}>();

const emit = defineEmits<{
  (e: "apply-draft", content: MedicalRecordAgentContent): void;
  (e: "archived", payload: Record<string, any>): void;
}>();

const loading = ref(false);
const confirming = ref(false);
const clinicalRuleCode = ref("OUTPATIENT_FIRST_VISIT");
const doctorIntent = ref("");
const lastResponse = ref<AiAgentResponse | null>(null);
const pendingAction = ref<AiPendingActionView | null>(null);
const lastToolCalls = ref<ToolCallTrace[]>([]);
const lastMode = ref("SPRING_AI");
const lastRecordId = ref<number | null>(null);
const archiveResultText = ref("");
const archiveResultType = ref<"success" | "warning">("success");

const draftContent = reactive<MedicalRecordAgentContent>({
  chiefComplaint: "",
  presentIllness: "",
  pastHistory: "",
  physicalExam: "",
  auxiliaryExamSummary: "",
  treatmentSummary: "",
  diagnosis: "",
  treatmentAdvice: ""
});

const structured = computed<Record<string, any>>(() => lastResponse.value?.structuredData || {});

const hasDraftContent = computed(() =>
  Object.values(draftContent).some((v) => typeof v === "string" && v.trim().length > 0)
);

const archiveBlocking = computed<string[]>(() => {
  const list = structured.value.archiveReadiness?.externalBlocking || structured.value.blocking || [];
  return Array.isArray(list) ? list.map((x) => String(x)) : [];
});

async function runAssist() {
  if (!props.visitCaseId) {
    ElMessage.warning("请先选择当前就诊记录");
    return;
  }
  loading.value = true;
  archiveResultText.value = "";
  try {
    const res = await aiAgentApi.medicalRecordAssist({
      visitCaseId: props.visitCaseId,
      targetDoctorStaffId: props.targetDoctorStaffId || undefined,
      clinicalRuleCode: clinicalRuleCode.value,
      doctorIntent: doctorIntent.value.trim() || undefined
    });
    lastResponse.value = res;
    lastToolCalls.value = res.toolCalls || [];
    lastMode.value = res.mode || "SPRING_AI";
    lastRecordId.value = res.recordId ?? null;
    pendingAction.value = res.pendingAction || null;
    const content = res.structuredData?.content || res.structuredData?.recordDraft || {};
    draftContent.chiefComplaint = content.chiefComplaint || "";
    draftContent.presentIllness = content.presentIllness || "";
    draftContent.pastHistory = content.pastHistory || "";
    draftContent.physicalExam = content.physicalExam || "";
    draftContent.auxiliaryExamSummary = content.auxiliaryExamSummary || "";
    draftContent.treatmentSummary = content.treatmentSummary || "";
    draftContent.diagnosis = content.diagnosis || "";
    draftContent.treatmentAdvice = content.treatmentAdvice || "";
    ElMessage.success("AI 规范病历草案已生成");
  } catch (error: any) {
    ElMessage.error(error?.message || "AI 病例助手请求失败");
  } finally {
    loading.value = false;
  }
}

async function confirmArchive() {
  if (!pendingAction.value) return;
  confirming.value = true;
  try {
    const isFollowUp = pendingAction.value.actionType === "ARCHIVE_EXISTING_RECORD";
    const res = await aiAgentApi.medicalRecordConfirm({
      pendingActionId: pendingAction.value.pendingActionId,
      confirmationToken: pendingAction.value.confirmationToken,
      content: isFollowUp ? undefined : { ...draftContent }
    });
    lastResponse.value = res;
    lastToolCalls.value = res.toolCalls || [];
    lastMode.value = res.mode || "SPRING_AI";
    lastRecordId.value = res.recordId ?? null;
    pendingAction.value = res.pendingAction || null;
    const status = res.structuredData?.status || res.stage;
    const recordNo = res.structuredData?.recordNo || "-";
    const archiveNo = res.structuredData?.archiveNo || "-";
    if (status === "SAVED_PENDING_ARCHIVE") {
      archiveResultType.value = "warning";
      archiveResultText.value = `正式病历 ${recordNo} 已保存，但存在外部归档阻断项；处理完毕后可点击上方“续接通过 Tool Calling 完成归档”。`;
      ElMessage.warning("正式病历已保存，待外部阻断解除后续接归档");
    } else {
      archiveResultType.value = "success";
      archiveResultText.value = `Tool Calling 电子病历归档成功！病历号：${recordNo}，归档号：${archiveNo}，状态：${status}`;
      ElMessage.success("AI Tool Calling 病历归档成功");
    }
    emit("archived", res.structuredData || {});
  } catch (error: any) {
    ElMessage.error(error?.message || "病历归档确认失败");
  } finally {
    confirming.value = false;
  }
}
</script>

<style scoped>
.agent-panel {
  border: 1px solid #d9e6f5;
  border-radius: 14px;
  padding: 16px;
  background: #ffffff;
  margin-bottom: 16px;
}

.agent-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

.agent-title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.agent-title-row h3 {
  margin: 0;
  font-size: 16px;
  color: #162b40;
}

.agent-sub {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: #5b7083;
}

.rule-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

.rule-row :deep(.el-input) {
  flex: 1;
  min-width: 240px;
}

.reply-box {
  padding: 10px 12px;
  border-radius: 8px;
  background: #f6f9fc;
  border: 1px solid #e6eef7;
  font-size: 13px;
  line-height: 1.6;
  white-space: pre-wrap;
}

.sub-block {
  margin-top: 12px;
}

.draft-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}

.sub-label {
  font-size: 12.5px;
  font-weight: 600;
  color: #334e68;
}

.emr-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: 10px;
}

.emr-field {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.emr-field label {
  font-size: 12px;
  font-weight: 600;
  color: #486581;
}

.confirm-banner {
  margin-top: 14px;
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid #86efac;
  background: #f0fdf4;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.confirm-left {
  flex: 1;
  min-width: 240px;
}

.confirm-title {
  font-weight: 600;
  font-size: 13.5px;
  color: #166534;
}

.confirm-desc {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: #15803d;
}

.status-alert {
  margin-top: 8px;
}
</style>
