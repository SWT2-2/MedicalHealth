<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { ElMessageBox } from "element-plus";
import { aiAgentApi } from "../../api/services";
import type {
  MedicalRecordAgentContent, MedicalRecordAssistResponse, MedicalRecordConfirmResponse,
  MedicalRecordPending, MedicalRecordReadback, MedicalRecordRule, RecordField, VisitCase
} from "../../types";
import AiToolTracePanel from "../common/AiToolTracePanel.vue";
import MedicalRecordReviewDialog from "./MedicalRecordReviewDialog.vue";
import { confirmState, fieldLabels, fields, issueText, mandatory, parseContent, verifiedState, revisions } from "./medicalRecordResponse";

const props = defineProps<{
  visit: VisitCase;
  form: MedicalRecordAgentContent;
  modifiedFields?: RecordField[];
  needsVerification?: boolean;
  snapshot: MedicalRecordReadback;
  refresh: (visitCaseId: number) => Promise<MedicalRecordReadback | undefined>;
  archived: boolean;
  disabled: boolean;
}>();
const emit = defineEmits<{
  'apply-draft': [content: MedicalRecordAgentContent];
  busy: [value: boolean]; dirty: [value: boolean];
  archived: []; saved: []; uncertain: []; empty: [];
}>();
const rules = ref<MedicalRecordRule[]>([]);
const ruleError = ref(false);
const ruleCode = ref("");
const intent = ref("");
const busy = ref<"assist" | "confirm" | "read" | "">("");
const review = ref<"apply" | "save" | "resume" | null>(null);
const assist = ref<MedicalRecordAssistResponse>();
const receipt = ref<MedicalRecordConfirmResponse>();
const pending = ref<MedicalRecordPending>();
const draft = ref<MedicalRecordAgentContent | null>(null);
const notice = ref("");
const uncertain = ref(false);
const readAfterAssist = ref(false);
let generation = 0;
const data = computed(() => assist.value?.structuredData);
const ruleReview = computed(() => assist.value?.stage === "MEDICAL_RECORD_RULE_REVIEW");
const original = computed(() => parseContent(data.value?.medicalRecordContent));
const status = computed(() => props.snapshot.status);
const record = computed(() => props.snapshot.record);
const formal = computed(() => parseContent(record.value));
const verifying = computed(() => uncertain.value || props.needsVerification);
const locked = computed(() => Boolean(props.archived || record.value || status.value?.recordConfirmed || verifying.value));
const disabled = computed(() => Boolean(props.disabled || busy.value));
const preview = computed(() => data.value?.archivePreview?.available ? data.value.archivePreview : undefined);
const blocking = computed(() => {
  const latest = locked.value || readAfterAssist.value ? status.value : preview.value || status.value;
  return [...new Set([...(latest?.externalBlocking || []), ...(receipt.value?.structuredData.blocking || [])].map(issueText))];
});
const warnings = computed(() => [...new Set([
  ...((locked.value || readAfterAssist.value ? status.value : preview.value || status.value)?.warnings || []), ...(receipt.value?.structuredData.warnings || [])
].map(issueText))]);
const requiredFields = computed(() => [...new Set<RecordField>(["chiefComplaint", "diagnosis",
  ...(data.value?.clinicalRule?.requiredFields || []), ...(data.value?.missingFields || [])
])].filter(key => fields.includes(key)));
const missing = computed(() => requiredFields.value.filter(key => !draft.value?.[key].trim()));
const edited = computed(() => Boolean(draft.value && fields.some(key => draft.value![key] !== original.value?.[key])));
const canResume = computed(() => !props.archived && !verifying.value && formal.value && pending.value?.actionType === "ARCHIVE_EXISTING_RECORD");
const latest = computed(() => receipt.value || assist.value);
const stateLabel = computed(() => {
  if (verifying.value) return "结果待核实";
  if (props.archived) return "已归档";
  if (status.value?.archiveStatus === "CHECKED") return record.value ? "已保存 · 已检查，尚未归档" : "已检查，尚未归档";
  if (locked.value) return "已保存，待归档";
  if (ruleReview.value) return "待选择规则";
  return draft.value ? "草稿待复核" : "未生成草稿";
});
const sourceLabels: Record<string, string> = {
  INITIAL_CONSULTATION: "初诊记录", FINAL_REPORT: "已复核报告", PRESCRIPTION: "处方", DIAGNOSIS: "门诊诊断",
  PATIENT_PROFILE: "患者档案", MEDICAL_ORDER: "医嘱", PRE_CONSULTATION: "预问诊"
};
const stepLabels: Record<string, string> = {
  COMPLETED: "已核对", MISSING_DATA: "缺资料", REVIEW: "需复核", NOT_APPLICABLE: "不适用", FAILED: "读取失败", BLOCKED: "有阻断"
};
function evidence(key: RecordField) {
  const refs = data.value?.fieldEvidence?.[key] || [];
  return refs.map(item => {
    const source = sourceLabels[item.source] || item.source;
    return item.ref?.includes(source) ? item.ref : `${source} ${item.ref || ""}`;
  }).join("、");
}
const fallbackRuleNames: Record<string, string> = {
  OUTPATIENT_FIRST_VISIT: "门诊初诊诊疗规则",
  FOLLOW_UP_VISIT: "门诊复诊诊疗规则",
  CHRONIC_DISEASE_MANAGEMENT: "慢性病管理诊疗规则"
};
function ruleName(code?: string) {
  return rules.value.find(item => item.ruleCode === code)?.name
    || (code ? fallbackRuleNames[code] : undefined) || code || "自动匹配";
}
// Even when the rules endpoint fails, a rule-review response always offers its selected and
// suggested rule codes, so the doctor can confirm the rule and continue instead of deadlocking.
const ruleOptions = computed(() => {
  const options = [...rules.value];
  if (!ruleReview.value) return options;
  for (const code of [data.value?.selectedRuleCode, data.value?.suggestedRuleCode]) {
    if (code && !options.some(item => item.ruleCode === code)) {
      options.push({ ruleCode: code, name: ruleName(code), version: "", requiredFields: [], workflowSteps: [] });
    }
  }
  return options;
});

watch(busy, value => emit("busy", Boolean(value)), { flush: "sync" });
watch(() => !locked.value && (edited.value || Boolean(intent.value.trim())), value => emit("dirty", value));
watch(() => props.visit.id, () => {
  generation++;
  busy.value = "";
  clearAssist();
  ruleCode.value = intent.value = "";
  uncertain.value = false;
});
watch(() => [props.archived, record.value?.id], () => {
  review.value = null;
  if (props.archived || record.value) {
    draft.value = null;
    if (props.archived || pending.value?.actionType === "SAVE_AND_ARCHIVE_RECORD") pending.value = undefined;
  }
});
onBeforeUnmount(() => { generation++; });
onMounted(loadRules);

async function loadRules() {
  try {
    rules.value = await aiAgentApi.medicalRecordRules();
    ruleError.value = !rules.value?.length;
  } catch { ruleError.value = true; }
}
function clearAssist() {
  readAfterAssist.value = false;
  assist.value = receipt.value = pending.value = undefined;
  draft.value = review.value = null;
  notice.value = "";
}

async function runAssist() {
  if (disabled.value || props.archived || verifying.value || (ruleReview.value && !ruleCode.value)) return;
  const request = ++generation;
  const { id, doctorStaffId } = props.visit;
  if (edited.value) {
    try { await ElMessageBox.confirm("重新生成会替换助手中的未保存修改，主表单保持不变。", "重新生成草稿"); }
    catch { return; }
    if (request !== generation || disabled.value || props.archived) return;
  }
  const confirmingRule = ruleReview.value;
  busy.value = "assist";
  notice.value = "";
  try {
    const result = await aiAgentApi.medicalRecordAssist({
      visitCaseId: id, targetDoctorStaffId: doctorStaffId,
      ...(ruleCode.value ? { clinicalRuleCode: ruleCode.value } : {}),
      ...(confirmingRule ? { ruleConfirmed: true } : {}),
      ...(intent.value.trim() ? { doctorIntent: intent.value.trim() } : {})
    });
    if (request !== generation) return;
    clearAssist();
    const info = result.structuredData;
    if (info?.visitCaseId != null && info.visitCaseId !== id) throw new Error("响应就诊不匹配，请刷新后重试。");
    if (result.stage === "MEDICAL_RECORD_RULE_REVIEW") {
      assist.value = result;
      ruleCode.value = "";
      return;
    }
    if (info?.visitCaseId !== id || !["MEDICAL_RECORD_ASSIST", "MEDICAL_RECORD_ARCHIVED"].includes(result.stage)) throw new Error("助手响应异常，请重新核对。");
    const action = result.pendingAction;
    const preview = info.archivePreview?.available ? info.archivePreview : undefined;
    if (preview && preview.visitCaseId !== id) throw new Error("预检就诊不匹配，请刷新后重试。");
    assist.value = result;
    if (action?.actionType === "ARCHIVE_EXISTING_RECORD" || preview?.recordConfirmed || record.value || result.stage === "MEDICAL_RECORD_ARCHIVED") {
      await readBack(request, action, preview);
      return;
    }
    draft.value = parseContent(info.medicalRecordContent);
    if (!draft.value) throw new Error("草稿正文缺失或格式异常，无法确认，请重新生成。");
    if (action?.actionType === "SAVE_AND_ARCHIVE_RECORD" && action.confirmationToken && action.pendingActionId) pending.value = action;
    else notice.value = "没有可用的保存待办，可回填主表单或重新生成。";
  } catch (error) {
    if (request === generation) notice.value = error instanceof Error ? error.message : "助手请求失败，请重试。";
  } finally {
    if (request === generation) busy.value = "";
  }
}

// 确认、续接和异常恢复均回读正式病历。只有同一记录、同一版本才可沿用续接待办。
async function readBack(request: number, action?: MedicalRecordPending | null,
  expected?: { recordId?: number | null; recordNo?: string | null; recordVersion?: number | null; archiveNo?: string | null },
  final?: MedicalRecordAgentContent) {
  const snapshot = await props.refresh(props.visit.id).catch(() => undefined);
  if (request !== generation) return;
  readAfterAssist.value = Boolean(snapshot?.status);
  const actual = snapshot?.record;
  const state = verifiedState(snapshot, props.visit.id);
  const content = parseContent(actual);
  const mismatch = !actual || !content
    || (expected?.recordId != null && expected.recordId !== actual.id) || (expected?.recordNo && expected.recordNo !== actual.recordNo)
    || (expected?.archiveNo && state === "archived" && expected.archiveNo !== snapshot?.status?.archiveNo);
  pending.value = undefined;
  if (state === "empty" && !actual && !expected && (!uncertain.value || busy.value === "read")) {
    uncertain.value = false;
    emit("empty");
    notice.value = "当前未查到正式病历。若上次请求超时，请核实后重新生成，避免重复提交。";
    return;
  }
  if (mismatch || state === "unknown" || state === "empty") {
    uncertain.value = true;
    notice.value = "结果待核实：未能核对正式病历和归档状态。请稍后只读回查，避免重复提交。";
    emit("uncertain");
    return;
  }
  uncertain.value = false;
  draft.value = null;
  if (final && fields.some(key => content[key] !== final[key].trim())) {
    notice.value = "正式正文与本次确认版有差异，请核对正式病历，暂停续接。";
  } else if (state === "saved" && action?.actionType === "ARCHIVE_EXISTING_RECORD" && action.pendingActionId && action.confirmationToken) {
    if (expected?.recordId === actual.id && expected.recordVersion != null && expected.recordVersion === actual.version) pending.value = action;
    else notice.value = "病历版本缺失或已变化，请重新核对正式病历。";
  }
  if (!snapshot?.homeUpdated) notice.value += " 首页刷新失败，请稍后刷新。";
  if (state === "archived") emit("archived");
  else emit("saved");
}
async function checkStatus() {
  if (disabled.value) return;
  const request = ++generation;
  busy.value = "read";
  notice.value = "";
  receipt.value = undefined;
  const previous = verifying.value ? undefined : pending.value;
  await readBack(request, previous, record.value ? { recordId: record.value.id, recordVersion: record.value.version } : undefined);
  if (request !== generation) return;
  if (!locked.value && draft.value) pending.value = previous;
  busy.value = "";
}
async function submit(final: MedicalRecordAgentContent) {
  if (disabled.value || !review.value || props.archived || verifying.value) return;
  const mode = review.value;
  review.value = null;
  if (mode === "apply") {
    if (!locked.value) emit("apply-draft", final);
    return;
  }
  const action = pending.value;
  const resume = mode === "resume";
  if (!action || (resume ? !canResume.value : locked.value || !original.value || action.actionType !== "SAVE_AND_ARCHIVE_RECORD")) return;
  const request = ++generation;
  const expectedRecordId = record.value?.id;
  busy.value = "confirm";
  notice.value = "";
  try {
    const result = await aiAgentApi.medicalRecordConfirm({
      pendingActionId: action.pendingActionId, confirmationToken: action.confirmationToken,
      ...(resume ? {} : revisions(original.value!, final))
    });
    if (request !== generation) return;
    const state = confirmState(result, props.visit.id);
    const info = result.structuredData;
    if (state === "unknown" || (resume && (info.recordId !== expectedRecordId || info.savedNow !== false))) {
      throw new Error("确认结果不完整或矛盾，已尝试只读回查。");
    }
    receipt.value = result;
    uncertain.value = true;
    await readBack(request, result.pendingAction, info, resume ? undefined : final);
  } catch (error) {
    if (request !== generation) return;
    const failure = error instanceof Error ? error.message : "未取得确认结果，请核实。";
    notice.value = failure;
    const response = (error as { response?: { status: number; data?: { code?: string } } })?.response;
    if (response?.status === 400 && response.data?.code === "VALIDATION_FAILED") return;
    receipt.value = undefined;
    uncertain.value = response?.status !== 409 && response?.status !== 404;
    await readBack(request, null, expectedRecordId ? { recordId: expectedRecordId } : undefined, resume ? undefined : final);
    if (request === generation && !uncertain.value && props.archived && notice.value === failure) {
      notice.value = "已通过只读回查核实归档结果。";
    }
    if (request === generation && !uncertain.value && !record.value) notice.value = "待办已失效，当前未查到正式记录，请重新生成并核对。";
  } finally {
    if (request === generation) busy.value = "";
  }
}
</script>

<template>
  <section class="surface section emr-assistant">
    <div class="row">
      <h2 class="section-title">AI 病历助手</h2>
      <el-tag :type="verifying ? 'warning' : archived ? 'success' : 'primary'">{{ stateLabel }}</el-tag>
      <span v-if="record">病历号 {{ record.recordNo }} · 版本 {{ record.version ?? '待核实' }}</span>
      <span v-if="archived && status?.archiveNo">归档号 {{ status.archiveNo }}</span>
      <el-button class="right" text type="primary" :loading="busy === 'read'" :disabled="disabled" @click="checkStatus">只读回查</el-button>
    </div>
    <div class="meta">门诊号 {{ visit.visitNo || '待核实' }}　科室 {{ visit.departmentName || '待核实' }}　接诊医生 {{ visit.doctorName || '待核实' }}　就诊时间待核实　签名待核验</div>
    <div v-if="!archived && !verifying && (!locked || ruleReview)" class="row">
      <el-select v-model="ruleCode" aria-label="诊疗规则" :disabled="disabled" style="width: 230px" :placeholder="ruleReview ? '选择诊疗规则' : '自动匹配规则'">
        <el-option v-if="!ruleReview" value="" label="自动匹配规则" />
        <el-option v-for="rule in ruleOptions" :key="rule.ruleCode" :value="rule.ruleCode" :label="rule.name" />
      </el-select>
      <el-input v-model="intent" class="intent" maxlength="2000" clearable :disabled="disabled || ruleReview" aria-label="书写重点" placeholder="书写重点（选填），如核对本次用药与复查结果" />
      <el-button type="primary" :loading="busy === 'assist'" :disabled="disabled || (ruleReview && !ruleCode)" @click="runAssist">{{ ruleReview ? '确认规则并继续' : draft ? '重新生成草稿' : '生成草稿' }}</el-button>
    </div>
    <div v-if="ruleError && !archived && !verifying" class="warn">规则列表不可用，可使用自动匹配或手工填写。<el-button link type="primary" @click="loadRules">重新读取</el-button></div>
    <el-alert v-if="ruleReview && archived" type="info" :closable="false"
      title="病案已归档，无需确认规则，请点击上方只读回查核对正式病历" />
    <el-alert v-else-if="ruleReview && !archived && !verifying" type="warning" :closable="false" :title="assist?.reply || '请确认诊疗规则'"
      :description="`原选择：${ruleName(data?.selectedRuleCode)}；建议：${ruleName(data?.suggestedRuleCode)}。请在上方选择。`" />
    <el-alert v-if="notice" type="warning" show-icon :closable="false" :title="notice" />
    <template v-if="data && !ruleReview && !locked">
      <div class="row">
        <strong v-if="data.clinicalRule">本次使用：{{ data.clinicalRule.name }} · {{ data.clinicalRule.version }}</strong>
        <el-tag v-if="data.degraded || assist?.mode === 'DEGRADED'" type="warning">已降级，按规则整理</el-tag>
        <span v-if="draft" :class="{ warn: missing.length }">{{ missing.length ? `待补录：${missing.map(key => fieldLabels[key]).join('、')}` : '规则字段已填齐' }}</span>
      </div>
      <div v-if="data.workflowTrace?.length" class="checks">
        <div v-for="step in data.workflowTrace" :key="step.step"><strong>{{ step.label || step.step }}</strong> · {{ stepLabels[step.status] || step.status }}　{{ step.reason }}</div>
      </div>
      <div v-for="(issue, i) in data.toolWarnings" :key="i" class="warn">资料读取：{{ issueText(issue) }}</div>
      <div v-for="issue in data.qualityIssues?.filter(item => !fields.some(key => key === item.field))" :key="issue.code" class="warn">内容核对：{{ issueText(issue) }}</div>
      <div v-if="!preview && !readAfterAssist" class="warn">归档预检不可用，请回查归档状态。</div>
      <div v-else-if="!blocking.length" class="meta">归档预检：未发现外部阻断，最终以保存时的检查为准。</div>
    </template>
    <div v-if="blocking.length" class="warn">归档阻断：{{ blocking.join('；') }}</div>
    <div v-if="warnings.length" class="meta">归档提醒：{{ warnings.join('；') }}</div>
    <template v-if="draft && !locked">
      <div class="grid">
        <div v-for="key in fields" :key="key" class="field">
          <div class="row">
            <strong>{{ fieldLabels[key] }}</strong>
            <small v-if="mandatory(key) && !draft[key].trim()" class="warn">保存前必须填写</small>
            <small v-if="original?.[key] !== draft[key]">医生已修改</small>
          </div>
          <el-input v-model="draft[key]" type="textarea" :rows="2" :aria-label="fieldLabels[key]" :maxlength="key === 'chiefComplaint' ? 2000 : undefined" :disabled="disabled" placeholder="暂无内容，可补录" />
          <small v-if="evidence(key)">草稿依据：{{ evidence(key) }}</small>
          <small v-for="(issue, i) in data?.qualityIssues?.filter(item => item.field === key)" :key="i" class="warn">{{ issueText(issue) }}</small>
        </div>
      </div>
      <div class="row">
        <span class="meta">草稿尚未保存。请核对来源及主表单差异。</span>
        <el-button class="right" :disabled="disabled" @click="review = 'apply'">对比并回填主表单</el-button>
        <el-button type="primary" :disabled="disabled || !pending || !draft.chiefComplaint.trim() || !draft.diagnosis.trim()" :loading="busy === 'confirm'" @click="review = 'save'">复核并保存归档</el-button>
      </div>
    </template>
    <template v-if="record && formal">
      <details :open="!archived">
        <summary>正式病历（只读） · {{ record.confirmedByStaffId ? `账号已确认 ${record.confirmedAt || ''}` : '账号确认待核实' }}</summary>
        <div class="grid"><div v-for="key in fields" :key="key"><strong>{{ fieldLabels[key] }}</strong><p>{{ formal[key] || '空' }}</p></div></div>
      </details>
      <div v-if="!archived && !verifying && !ruleReview" class="row">
        <span class="meta">仅归档原病历。请先核对新报告，也可使用下方分步归档。</span>
        <el-button v-if="canResume" class="right" type="primary" :disabled="disabled" :loading="busy === 'confirm'" @click="review = 'resume'">核对并继续归档</el-button>
        <el-button v-else class="right" type="primary" :disabled="disabled" :loading="busy === 'assist'" @click="runAssist">重新核对正式病历</el-button>
      </div>
    </template>
    <details v-if="latest && !ruleReview">
      <summary>执行详情 · {{ latest.mode === 'DIRECT_TOOL' ? '后端直接执行' : latest.mode === 'DEGRADED' ? '规则降级' : '模型辅助' }}</summary>
      <AiToolTracePanel :tool-calls="latest.toolCalls || []" :mode="latest.mode" :record-id="latest.recordId" default-expanded />
    </details>
    <MedicalRecordReviewDialog v-if="review && (draft || formal)" :mode="review" :disabled="disabled" :form="form" :modified-fields="modifiedFields"
      :draft="(review === 'resume' ? formal : draft)!" :original="(original || formal)!" :required-fields="requiredFields"
      @cancel="review = null" @submit="submit" />
  </section>
</template>

<style scoped>
.emr-assistant { display: grid; gap: 12px; color: #254560; font-size: 14px; line-height: 1.55; overflow-wrap: anywhere; }
.row { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; }
.row .right { margin-left: auto; }
.row .intent { flex: 1 1 260px; }
.meta, small { color: #536e83; font-size: 13px; }
.warn { color: #a7520a; }
.checks { display: grid; gap: 5px; border-radius: 10px; padding: 12px 14px; background: #f2f7fb; }
.grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px 20px; }
.field { display: flex; flex-direction: column; gap: 4px; }
summary { cursor: pointer; color: #215e91; font-weight: 600; }
details .grid { margin-top: 10px; }
p { white-space: pre-wrap; margin: 4px 0; }
@media (max-width: 820px) { .grid { grid-template-columns: 1fr; } }
</style>
