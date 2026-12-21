<script setup lang="ts">
import { computed, reactive } from "vue";
import type { MedicalRecordAgentContent, RecordField } from "../../types";
import { fieldLabels, fields, mandatory } from "./medicalRecordResponse";

const props = defineProps<{
  mode: "apply" | "save" | "resume";
  form: MedicalRecordAgentContent;
  modifiedFields?: RecordField[];
  draft: MedicalRecordAgentContent;
  original: MedicalRecordAgentContent;
  requiredFields: RecordField[];
  disabled: boolean;
}>();
const emit = defineEmits<{ cancel: []; submit: [content: MedicalRecordAgentContent] }>();
const applying = props.mode === "apply";
const resume = props.mode === "resume";
const choices = reactive<Partial<Record<RecordField, "form" | "draft" | "clear">>>({});
const differences = fields.filter(key => props.form[key] !== props.draft[key].trim());
for (const key of differences) {
  // 回填默认保留已有内容。保存时有主表单内容的差异必须由医生明确选择。
  if (applying) choices[key] = props.form[key] || props.modifiedFields?.includes(key) ? "form" : "draft";
  else if (!props.form[key] && !props.modifiedFields?.includes(key)) choices[key] = "draft";
}
const final = computed(() => {
  const result = { ...props.draft };
  for (const key of fields) {
    const choice = choices[key];
    result[key] = choice === "clear" ? "" : choice === "form" ? props.form[key] : props.draft[key].trim();
  }
  return result;
});
const unresolved = (key: RecordField) => !resume && differences.includes(key) && !choices[key];
const clearList = computed(() => fields.filter(key => !unresolved(key) && !final.value[key] && (applying ? props.form[key] : props.original[key])));
const missing = computed(() => props.requiredFields.filter(key => !final.value[key] && !unresolved(key)));
const invalid = computed(() => {
  if (resume) return false;
  if (applying) return fields.every(key => props.form[key] === final.value[key]);
  return fields.some(unresolved) || !final.value.chiefComplaint || !final.value.diagnosis
    || final.value.chiefComplaint.length > 2000 || final.value.diagnosis.length > 512;
});
</script>

<template>
  <el-dialog :model-value="true" :title="resume ? '核对正式病历' : applying ? '选择回填字段' : '复核最终病历'"
    width="min(1000px, 96vw)" align-center append-to-body :close-on-click-modal="false" @close="emit('cancel')">
    <p class="hint">{{ resume ? '请核对最新报告与正式正文。若诊断或处理意见需要修改，请暂停归档，按授权流程处理。'
      : applying ? '仅更新主表单，不保存病历或提交门诊诊断。' : '请选择差异项，核对最终正文。确认后将保存正式病历并尝试归档，正文将锁定。' }}</p>
    <div class="review" :class="{ resume }">
      <div v-if="!resume" class="line heading"><b>字段</b><b>主表单</b><b>助手草稿</b><b>采用</b><b>最终正文</b></div>
      <div v-for="key in fields" :key="key" class="line" :data-field="key">
        <strong>{{ fieldLabels[key] }}</strong>
        <template v-if="!resume">
          <span>{{ form[key] || '空' }}</span>
          <span>{{ draft[key].trim() || '空' }}</span>
          <div class="choices">
            <template v-if="differences.includes(key)">
              <label v-if="form[key] || (applying && modifiedFields?.includes(key))"><input v-model="choices[key]" type="radio" :name="key" value="form" />主表单</label>
              <label v-if="draft[key].trim()"><input v-model="choices[key]" type="radio" :name="key" value="draft" />草稿</label>
            </template>
            <small v-else>一致</small>
            <label v-if="!mandatory(key) && differences.includes(key)"><input v-model="choices[key]" type="radio" :name="key" value="clear" />{{ form[key] || original[key] ? '清除' : '留空' }}</label>
          </div>
        </template>
        <span :class="{ warn: unresolved(key) || (!resume && !applying && mandatory(key) && !final[key]) }">{{ unresolved(key) ? '请选择' : final[key] || (!resume && !applying && mandatory(key) ? '必须填写' : '空') }}</span>
      </div>
    </div>
    <p v-if="!resume && clearList.length" class="warn">将清除：{{ clearList.map(key => fieldLabels[key]).join('、') }}</p>
    <p v-if="mode === 'save' && missing.length" class="warn">规则待补录：{{ missing.map(key => fieldLabels[key]).join('、') }}</p>
    <p v-if="mode === 'save' && final.chiefComplaint.length > 2000" class="warn">主诉不能超过 2000 字。</p>
    <p v-if="mode === 'save' && final.diagnosis.length > 512" class="warn">诊断不能超过 512 字，请返回精简。</p>
    <template #footer>
      <el-button @click="emit('cancel')">取消</el-button>
      <el-button type="primary" :disabled="disabled || invalid" @click="emit('submit', final)">{{ resume ? '确认继续归档' : applying ? '确认回填' : '确认保存并归档' }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.review { max-height: 54vh; overflow: auto; border: 1px solid #dde6ef; border-radius: 8px; }
.line { display: grid; grid-template-columns: 98px 1fr 1fr 90px 1fr; gap: 14px; padding: 10px 14px; min-width: min(680px, 100%); line-height: 1.6; }
.resume .line { grid-template-columns: 98px 1fr; min-width: 0; }
.line + .line { border-top: 1px solid #e6edf4; }
.line span { white-space: pre-wrap; overflow-wrap: anywhere; }
.heading { position: sticky; top: 0; background: #f3f7fb; }
.choices { display: grid; justify-items: start; align-content: start; }
label { cursor: pointer; }
.hint { margin: 0 0 12px; }
.warn { color: #a7520a; }
</style>
