<script setup lang="ts">
import { computed, ref } from "vue";
import { DocumentChecked, MagicStick, Refresh } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { useWorkflowStore } from "../../stores/workflow";
import PatientSummary from "../common/PatientSummary.vue";

const props = defineProps<{ mode: string }>();
const workflow = useWorkflowStore();
const diagnosis = ref("急性上呼吸道感染");
const advice = ref("休息、多饮水，按处方用药，症状加重随诊。");
const isDiagnosis = computed(() => props.mode.includes("diagnosis"));

async function save() {
  if (isDiagnosis.value) {
    if (!workflow.visitCase) await workflow.loadVisitCase();
    await workflow.run(() => Promise.all([
      workflow.saveInitialRecord(),
      Promise.resolve()
    ]), "确诊信息已提交");
  } else {
    await workflow.saveInitialRecord();
  }
}

async function archive() {
  await workflow.generateRecordAndArchive();
}

function clear() {
  diagnosis.value = "";
  advice.value = "";
  ElMessage.success("已清空输入");
}
</script>

<template>
  <div class="page">
    <section class="surface section">
      <h2 class="section-title">患者信息</h2>
      <PatientSummary />
    </section>

    <section class="surface section">
      <h2 class="section-title">{{ isDiagnosis ? '确诊信息录入' : '病案首页' }}</h2>
      <el-form label-width="110px">
        <template v-if="!isDiagnosis">
          <el-form-item label="主诉">
            <el-input type="textarea" :rows="2" model-value="咳嗽、咽痛两天，低热" />
          </el-form-item>
          <el-form-item label="现病史">
            <el-input type="textarea" :rows="3" model-value="受凉后出现咽痛、鼻塞、干咳，低热，无胸闷气促。" />
          </el-form-item>
          <el-form-item label="既往史">
            <el-input model-value="既往体健，无药物过敏史。" />
          </el-form-item>
          <el-form-item label="体格检查">
            <el-input type="textarea" :rows="2" model-value="体温37.8℃，咽部充血，双肺呼吸音清。" />
          </el-form-item>
          <el-form-item label="检查检验建议">
            <el-input type="textarea" :rows="2" model-value="建议完成血常规、心电图和雾化处置评估。" />
          </el-form-item>
        </template>
        <el-form-item label="诊断结果">
          <el-input v-model="diagnosis" />
        </el-form-item>
        <el-form-item label="处理意见">
          <el-input v-model="advice" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <div class="toolbar">
        <el-button :icon="DocumentChecked" type="primary" :loading="workflow.busy" @click="save">{{ isDiagnosis ? '确诊提交' : '保存' }}</el-button>
        <el-button :icon="MagicStick" type="success" @click="archive">AI 生成病历并归档</el-button>
        <el-button :icon="Refresh" @click="clear">清空</el-button>
      </div>
    </section>

    <section v-if="workflow.archive" class="surface section">
      <h2 class="section-title">归档结果</h2>
      <el-descriptions :column="4" border>
        <el-descriptions-item label="病历ID">{{ workflow.record?.id }}</el-descriptions-item>
        <el-descriptions-item label="归档ID">{{ workflow.archive.id }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ workflow.archive.status }}</el-descriptions-item>
        <el-descriptions-item label="就诊单">{{ workflow.visitCase?.visitNo }}</el-descriptions-item>
      </el-descriptions>
    </section>
  </div>
</template>
