<template>
  <section class="agent-panel rx-agent-panel">
    <div class="agent-head">
      <div>
        <div class="agent-title-row">
          <h3>AI 处方助手（T4-2）</h3>
          <el-tag size="small" type="primary" effect="light">诊断分析 · 药品匹配 · DDI 检查 · Tool Calling 保存</el-tag>
          <el-tag v-if="isDualEngine" size="small" type="success" effect="dark">
            Spring AI + LangGraph 双引擎{{ langGraphMode ? ` (${langGraphMode})` : "" }}
          </el-tag>
          <el-tag v-if="riskLevel" size="small" :type="riskTagType(riskLevel)">
            风险等级：{{ riskLevel }}
          </el-tag>
        </div>
        <p class="agent-sub">
          基于本次就诊体征/病史/检查结果自动匹配药品知识库并进行药物相互作用分析，经医生审核确认后通过 Tool Calling 安全保存电子处方。
        </p>
      </div>
      <el-button type="primary" :loading="loading" :disabled="!visitCaseId" @click="runAssist">
        一键生成 AI 处方方案
      </el-button>
    </div>

    <div class="intent-row">
      <el-input
        v-model="doctorIntent"
        size="small"
        clearable
        maxlength="2000"
        placeholder="可选：补充医生用药意图或关注点（例如：患者咳嗽伴发热，避免使用青霉素类）"
      />
    </div>

    <div v-if="lastResponse" class="assist-body">
      <div class="reply-box">{{ lastResponse.reply }}</div>

      <div v-if="diagnosisSuggestions.length" class="sub-block">
        <div class="sub-label">1. 病情分析与初步诊断建议</div>
        <div class="tag-list">
          <el-tag v-for="(d, idx) in diagnosisSuggestions" :key="idx" effect="plain" type="info">
            {{ typeof d === "string" ? d : d.diagnosisName || d.name || JSON.stringify(d) }}
          </el-tag>
        </div>
      </div>

      <div v-if="safetyWarnings.length || compatibilityEvidences.length" class="sub-block">
        <div class="sub-label">2. 药物相互作用（DDI）、过敏禁忌与药典依据</div>
        <el-alert
          v-for="(w, idx) in safetyWarnings"
          :key="idx"
          :type="riskLevel === 'HIGH' || riskLevel === 'CRITICAL' ? 'error' : 'warning'"
          :title="w"
          :closable="false"
          show-icon
          class="warn-alert"
        />
        <div
          v-for="(pair, idx) in compatibilityEvidences"
          :key="pair.citationId || idx"
          class="tcm-evidence-card tcm-evidence-card--danger"
        >
          <div class="tcm-evidence-head">
            <strong>配伍冲突：{{ pair.herbA }} × {{ pair.herbB }}（{{ pair.severity || "CRITICAL" }}）</strong>
            <span>{{ pair.source || "《中国药典》2025年版一部" }} · 【{{ pair.section || "注意" }}】<template v-if="pair.page"> · P{{ pair.page }}</template></span>
          </div>
          <p class="tcm-evidence-text">{{ pair.snippet }}</p>
          <div v-if="pair.citationId" class="tcm-evidence-id">条文编号：{{ pair.citationId }}</div>
        </div>
      </div>

      <div v-if="editableItems.length" class="sub-block">
        <div class="sub-label">3. 个性化处方草案（医生可微调，修改后服务端自动重算 DDI 安全规则与药典依据）</div>
        <el-table :data="editableItems" size="small" border>
          <el-table-column prop="drugName" label="药品名称" min-width="140">
            <template #default="{ row }">
              <div><strong>{{ row.drugName }}</strong></div>
              <div v-if="reasonForItem(row)" class="item-reason-text">推荐理由：{{ reasonForItem(row) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="单次剂量" width="120">
            <template #default="{ row }">
              <el-input v-model="row.dosage" size="small" />
            </template>
          </el-table-column>
          <el-table-column label="频次" width="110">
            <template #default="{ row }">
              <el-input v-model="row.frequency" size="small" />
            </template>
          </el-table-column>
          <el-table-column label="疗程(天)" width="90">
            <template #default="{ row }">
              <el-input-number v-model="row.durationDays" :min="1" :max="365" size="small" controls-position="right" style="width: 72px" />
            </template>
          </el-table-column>
          <el-table-column label="数量" width="90">
            <template #default="{ row }">
              <el-input-number v-model="row.quantity" :min="1" :max="100" size="small" controls-position="right" style="width: 72px" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="120">
            <template #default="{ row, $index }">
              <el-button
                v-if="row.drugId && row.drugId >= 1101 && row.drugId <= 1116"
                link
                type="success"
                size="small"
                @click="openMonograph(row.drugId, row.drugName)"
              >
                查看依据
              </el-button>
              <el-button link type="danger" size="small" @click="editableItems.splice($index, 1)">移除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div v-if="externalCitations.length" class="sub-block">
        <el-collapse>
          <el-collapse-item :title="`《中国药典》原文依据（${externalCitations.length} 条）`" name="tcm-citations">
            <div v-for="(cite, idx) in externalCitations" :key="cite.citationId || idx" class="tcm-evidence-card">
              <div class="tcm-evidence-head">
                <strong>{{ cite.herbName }}<template v-if="cite.variant">（{{ cite.variant }}）</template> · 【{{ cite.section }}】</strong>
                <span>{{ cite.source || "《中国药典》2025年版一部" }}<template v-if="cite.page"> · P{{ cite.page }}</template></span>
              </div>
              <p class="tcm-evidence-text">{{ cite.snippet }}</p>
              <div v-if="cite.citationId" class="tcm-evidence-id">条文编号：{{ cite.citationId }}</div>
            </div>
          </el-collapse-item>
        </el-collapse>
      </div>

      <div v-if="counselingPoints.length" class="sub-block counseling-card">
        <div class="sub-label">4. 患者用药指导（AI 临床宣教）</div>
        <ul class="counseling-list">
          <li v-for="(point, idx) in counselingPoints" :key="idx">{{ point }}</li>
        </ul>
      </div>

      <div v-if="langGraphTrace.length" class="sub-block langgraph-card">
        <div class="sub-label">
          5. LangGraph 4 节点处方安全编排轨迹
          <el-tag v-if="langGraphMode" size="small" effect="plain" type="success" style="margin-left: 6px">
            {{ langGraphMode }}
          </el-tag>
        </div>
        <div class="lg-steps">
          <div v-for="(step, idx) in langGraphTrace" :key="step.node + '-' + idx" class="lg-step-item">
            <div class="lg-step-head">
              <span class="lg-step-index">{{ idx + 1 }}</span>
              <span class="lg-step-name">{{ step.node }}</span>
              <el-tag size="small" :type="step.status === 'DEGRADED' ? 'warning' : 'success'" effect="light">
                {{ step.status }}
              </el-tag>
              <span class="lg-step-ms">{{ step.elapsedMs }} ms</span>
            </div>
            <div class="lg-step-detail">{{ step.detail }}</div>
          </div>
        </div>
        <div v-if="langGraphSummary" class="lg-summary">{{ langGraphSummary }}</div>
      </div>

      <div v-if="pendingAction" class="confirm-banner">
        <div class="confirm-left">
          <div class="confirm-title">
            {{
              pendingAction.actionType === "CONFIRM_PRESCRIPTION_OVERRIDE"
                ? "高风险 / 降级处方人工复核确认"
                : "待确认保存电子处方（Tool Calling）"
            }}
          </div>
          <p class="confirm-desc">{{ pendingAction.payloadSummary }}</p>
          <el-input
            v-if="requiresOverrideInput"
            v-model="manualOverrideReason"
            size="small"
            class="override-input"
            placeholder="高风险或离线降级模式确认时，请填写医生人工复核理由（至少 4 个字符）"
          />
        </div>
        <el-button
          type="success"
          :loading="confirming"
          :disabled="pendingAction.actionType === 'SAVE_PRESCRIPTION' && !editableItems.length"
          @click="confirmSave"
        >
          {{
            pendingAction.actionType === "CONFIRM_PRESCRIPTION_OVERRIDE"
              ? "提交人工复核并确认处方"
              : "确认并通过 Tool Calling 保存处方"
          }}
        </el-button>
      </div>

      <el-alert
        v-if="savedSummary"
        type="success"
        show-icon
        :closable="false"
        class="warn-alert"
        :title="savedSummary"
      />
    </div>

    <AiToolTracePanel
      :tool-calls="lastToolCalls"
      :mode="lastMode"
      :record-id="lastRecordId"
      :default-expanded="lastToolCalls.length > 0"
    />

    <HerbMonographDrawer
      v-model="monographVisible"
      :medicine-id="monographMedicineId"
      :medicine-name="monographMedicineName"
      default-role="DOCTOR"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import { ElMessage } from "element-plus";
import { aiAgentApi } from "../../api/services";
import type {
  AiAgentResponse,
  AiPendingActionView,
  LangGraphNodeTrace,
  PrescriptionAgentItem,
  TcmCompatibilityEvidence,
  TcmExternalCitation,
  ToolCallTrace
} from "../../types";
import AiToolTracePanel from "../common/AiToolTracePanel.vue";
import HerbMonographDrawer from "../common/HerbMonographDrawer.vue";

const props = defineProps<{
  visitCaseId?: number | null;
  targetDoctorStaffId?: number | null;
}>();

const emit = defineEmits<{
  (e: "saved", payload: Record<string, any>): void;
}>();

const loading = ref(false);
const confirming = ref(false);
const doctorIntent = ref("");
const manualOverrideReason = ref("");
const lastResponse = ref<AiAgentResponse | null>(null);
const pendingAction = ref<AiPendingActionView | null>(null);
const editableItems = ref<PrescriptionAgentItem[]>([]);
const lastToolCalls = ref<ToolCallTrace[]>([]);
const lastMode = ref("SPRING_AI");
const lastRecordId = ref<number | null>(null);
const savedSummary = ref("");
const monographVisible = ref(false);
const monographMedicineId = ref<number | null>(null);
const monographMedicineName = ref("");

const structured = computed<Record<string, any>>(() => lastResponse.value?.structuredData || {});
const externalCitations = computed<TcmExternalCitation[]>(() => {
  const list = structured.value.externalCitations;
  return Array.isArray(list) ? list : [];
});
const compatibilityEvidences = computed<TcmCompatibilityEvidence[]>(() => {
  const list = structured.value.compatibilityEvidences;
  return Array.isArray(list) ? list : [];
});
const itemReasonsMap = computed<Record<string, string>>(() => {
  const raw = structured.value.itemReasons;
  return raw && typeof raw === "object" && !Array.isArray(raw) ? raw : {};
});

function reasonForItem(row: PrescriptionAgentItem): string {
  const byName = row.drugName ? itemReasonsMap.value[row.drugName] : "";
  const byId = row.drugId ? itemReasonsMap.value[String(row.drugId)] : "";
  return String(byName || byId || row.remarks || "").trim();
}

function openMonograph(drugId?: number, drugName?: string) {
  if (!drugId) return;
  monographMedicineId.value = drugId;
  monographMedicineName.value = drugName || "";
  monographVisible.value = true;
}
const riskLevel = computed(() => String(structured.value.riskLevel || structured.value.safetyEvaluation?.riskLevel || ""));
const isDualEngine = computed(() => structured.value.orchestrationEngine === "SPRING_AI+LANGGRAPH_SIDECAR");
const langGraphMode = computed(() => String(structured.value.langGraphMode || ""));
const langGraphSummary = computed(() => String(structured.value.langGraphSummary || ""));
const langGraphTrace = computed<LangGraphNodeTrace[]>(() => {
  const trace = structured.value.langGraphTrace;
  return Array.isArray(trace) ? trace : [];
});
const counselingPoints = computed<string[]>(() => {
  const points = structured.value.counselingPoints;
  return Array.isArray(points) ? points.map((p) => String(p)).filter((p) => p.trim().length > 0) : [];
});

const diagnosisSuggestions = computed<any[]>(() => {
  const list = structured.value.diagnosisSuggestions || structured.value.diagnosticReferences;
  if (Array.isArray(list)) return list;
  if (structured.value.primaryDiagnosis) return [structured.value.primaryDiagnosis];
  return [];
});

const safetyWarnings = computed<string[]>(() => {
  const out: string[] = [];
  const ddi = structured.value.ddiWarnings || structured.value.interactionWarnings || structured.value.safetyWarnings;
  if (Array.isArray(ddi)) {
    ddi.forEach((item) => out.push(typeof item === "string" ? item : item.warningMessage || item.message || JSON.stringify(item)));
  } else if (typeof ddi === "string" && ddi.trim()) {
    out.push(ddi.trim());
  }
  const findings = structured.value.safetyEvaluation?.findings;
  if (Array.isArray(findings)) {
    findings.forEach((f: any) => {
      if (f?.warningMessage) out.push(`[${f.riskLevel || "WARN"}] ${f.warningMessage}`);
    });
  }
  const lgAlerts = structured.value.langGraphAlerts;
  if (Array.isArray(lgAlerts)) {
    lgAlerts.forEach((alert: any) => {
      const text = typeof alert === "string" ? alert.trim() : String(alert || "").trim();
      if (text) out.push(`[LangGraph] ${text}`);
    });
  }
  return Array.from(new Set(out));
});

const requiresOverrideInput = computed(() => {
  if (!pendingAction.value) return false;
  if (pendingAction.value.actionType === "CONFIRM_PRESCRIPTION_OVERRIDE") return true;
  return riskLevel.value === "HIGH" || riskLevel.value === "CRITICAL" || lastMode.value === "DEGRADED";
});

function riskTagType(level: string) {
  if (level === "CRITICAL" || level === "HIGH") return "danger";
  if (level === "MEDIUM") return "warning";
  return "success";
}

async function runAssist() {
  if (!props.visitCaseId) {
    ElMessage.warning("请先选择或接诊当前就诊记录");
    return;
  }
  loading.value = true;
  savedSummary.value = "";
  try {
    const res = await aiAgentApi.prescriptionAssist({
      visitCaseId: props.visitCaseId,
      targetDoctorStaffId: props.targetDoctorStaffId || undefined,
      doctorIntent: doctorIntent.value.trim() || undefined
    });
    lastResponse.value = res;
    lastToolCalls.value = res.toolCalls || [];
    lastMode.value = res.mode || "SPRING_AI";
    lastRecordId.value = res.recordId ?? null;
    pendingAction.value = res.pendingAction || null;
    const rawItems = res.structuredData?.prescriptionDraft?.items || res.structuredData?.draftItems || [];
    editableItems.value = Array.isArray(rawItems)
      ? rawItems.map((item: any) => ({
          drugId: item.drugId ?? item.medicineId ?? undefined,
          drugName: item.drugName || item.genericName || "",
          dosage: item.dosage || "按说明书",
          usageMethod: item.usageMethod || "口服",
          frequency: item.frequency || "每日2次",
          durationDays: Number(item.durationDays || 3),
          quantity: Number(item.quantity || 1),
          remarks: item.remarks || ""
        }))
      : [];
    ElMessage.success("AI 处方方案已生成，请医生审核");
  } catch (error: any) {
    ElMessage.error(error?.message || "AI 处方助手请求失败");
  } finally {
    loading.value = false;
  }
}

async function confirmSave() {
  if (!pendingAction.value) return;
  if (pendingAction.value.actionType === "CONFIRM_PRESCRIPTION_OVERRIDE" && manualOverrideReason.value.trim().length < 4) {
    ElMessage.warning("高风险/降级处方确认需填写至少 4 个字符的医生人工复核理由");
    return;
  }
  confirming.value = true;
  try {
    const isOverride = pendingAction.value.actionType === "CONFIRM_PRESCRIPTION_OVERRIDE";
    const res = await aiAgentApi.prescriptionConfirm({
      pendingActionId: pendingAction.value.pendingActionId,
      confirmationToken: pendingAction.value.confirmationToken,
      manualOverrideReason: manualOverrideReason.value.trim() || undefined,
      items: isOverride ? undefined : editableItems.value
    });
    lastResponse.value = res;
    lastToolCalls.value = res.toolCalls || [];
    lastMode.value = res.mode || "SPRING_AI";
    lastRecordId.value = res.recordId ?? null;
    pendingAction.value = res.pendingAction || null;
    const rxNo = res.structuredData?.prescriptionNo || res.structuredData?.prescription?.prescriptionNo || "-";
    const status = res.structuredData?.status || res.stage;
    if (status === "DRAFT_REQUIRES_OVERRIDE" && res.pendingAction) {
      ElMessage.warning("处方草稿与审核已保存，因存在高风险或降级模式，请填写人工复核理由后再次点击确认");
    } else {
      savedSummary.value = `Tool Calling 电子处方保存成功！处方号：${rxNo}，状态：${status}`;
      manualOverrideReason.value = "";
      ElMessage.success("AI Tool Calling 处方已保存");
    }
    emit("saved", res.structuredData || {});
  } catch (error: any) {
    ElMessage.error(error?.message || "处方保存确认失败");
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

.intent-row {
  margin-bottom: 10px;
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

.sub-label {
  font-size: 12.5px;
  font-weight: 600;
  color: #334e68;
  margin-bottom: 6px;
}

.tag-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.warn-alert {
  margin-top: 6px;
}

.item-reason-text {
  font-size: 12px;
  color: #475569;
  line-height: 1.4;
  margin-top: 2px;
}

.tcm-evidence-card {
  padding: 10px 12px;
  margin-bottom: 8px;
  border-radius: 8px;
  border: 1px solid #cbd5e1;
  background: #f8fafc;
}

.tcm-evidence-card--danger {
  border-color: #f59e0b;
  background: #fffbeb;
}

.tcm-evidence-head {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  color: #0f172a;
  margin-bottom: 4px;
}

.tcm-evidence-text {
  margin: 0;
  font-size: 13px;
  line-height: 1.55;
  color: #334155;
}

.tcm-evidence-id {
  margin-top: 4px;
  font-size: 11px;
  color: #94a3b8;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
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

.override-input {
  margin-top: 8px;
}

.counseling-card {
  padding: 10px 12px;
  border-radius: 8px;
  background: #f0f9ff;
  border: 1px solid #bae6fd;
}

.counseling-list {
  margin: 4px 0 0;
  padding-left: 18px;
  font-size: 12.5px;
  line-height: 1.6;
  color: #0c4a6e;
}

.langgraph-card {
  padding: 10px 12px;
  border-radius: 8px;
  background: #f8fafc;
  border: 1px solid #cbd5e1;
}

.lg-steps {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
  gap: 8px;
}

.lg-step-item {
  padding: 8px 10px;
  border-radius: 6px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
}

.lg-step-head {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.lg-step-index {
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: #2563eb;
  color: #ffffff;
  font-size: 11px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.lg-step-name {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
  font-weight: 600;
  color: #1e293b;
}

.lg-step-ms {
  margin-left: auto;
  font-size: 11px;
  color: #64748b;
}

.lg-step-detail {
  margin-top: 4px;
  font-size: 11.5px;
  color: #475569;
  word-break: break-word;
}

.lg-summary {
  margin-top: 8px;
  font-size: 12px;
  color: #334155;
  line-height: 1.5;
}
</style>
