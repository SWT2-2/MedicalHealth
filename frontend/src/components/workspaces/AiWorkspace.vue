<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { Check, Edit, Plus, Refresh, Remove, Search, Upload } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { aiApi } from "../../api/services";
import { useAuthStore } from "../../stores/auth";
import type {
  KnowledgeChunkItem,
  KnowledgeDocumentItem,
  PromptTemplateItem,
  PromptTemplateVersionItem,
  RagQueryResult,
  VectorIndexItem
} from "../../types";

const props = defineProps<{ mode?: string }>();
const authStore = useAuthStore();

const activeMode = computed(() => props.mode || "AI_KNOWLEDGE");
const operatorName = computed(() => authStore.username || authStore.displayName || "ADMIN");
const loading = ref(false);
const actionLoading = ref("");
const error = ref("");

const documents = ref<KnowledgeDocumentItem[]>([]);
const chunks = ref<KnowledgeChunkItem[]>([]);
const chunkDrawer = ref(false);
const vectorIndexes = ref<VectorIndexItem[]>([]);
const ragResult = ref<RagQueryResult | null>(null);
const ragForm = reactive({ scenario: "TRIAGE", keyword: "咳嗽 咽痛 低热", topK: 3 });

const prompts = ref<PromptTemplateItem[]>([]);
const versions = ref<PromptTemplateVersionItem[]>([]);
const selectedPrompt = ref<PromptTemplateItem | null>(null);
const promptDialog = ref(false);
const promptActionDialog = ref<"publish" | "rollback" | "disable" | "edit" | "create" | "">("");
const form = reactive<Record<string, any>>({});

const scenarioOptions = [
  "TRIAGE",
  "PRE_CONSULTATION_CHAT",
  "DIAGNOSTIC_ASSIST",
  "ORDER_SUGGESTION",
  "PRESCRIPTION_REVIEW",
  "MEDICAL_RECORD_DRAFT",
  "EXAMINATION_REPORT_ASSIST",
  "LAB_REPORT_ASSIST",
  "IMAGE_ANALYSIS",
  "SCHEDULE_SUGGESTION"
];

function prettyJson(value: unknown) {
  if (!value || (typeof value === "object" && Object.keys(value as Record<string, unknown>).length === 0)) {
    return "{}";
  }
  return JSON.stringify(value, null, 2);
}

function listText(value?: string[]) {
  return value && value.length ? value.join("、") : "-";
}

function splitLines(value: unknown) {
  return String(value || "")
    .split(/\n/)
    .map((item) => item.trim())
    .filter(Boolean);
}

function splitWords(value: unknown) {
  return String(value || "")
    .split(/[,\s，]+/)
    .map((item) => item.trim())
    .filter(Boolean);
}

function parseOutputSchema(value: unknown) {
  const raw = String(value || "").trim();
  if (!raw) return {};
  try {
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      throw new Error("输出 Schema 必须是 JSON 对象");
    }
    return parsed as Record<string, unknown>;
  } catch (error) {
    if (error instanceof Error && error.message.includes("输出 Schema")) throw error;
    throw new Error("输出 Schema 需要填写有效 JSON 对象");
  }
}

function resetForm(data: Record<string, any>) {
  Object.keys(form).forEach((key) => delete form[key]);
  Object.assign(form, data);
}

function isCancelled(error: unknown) {
  return error === "cancel" || error === "close";
}

async function runAction(key: string, fn: () => Promise<void>, success?: string) {
  if (actionLoading.value) {
    ElMessage.warning("AI 管理操作正在处理中，请勿重复提交");
    return;
  }
  actionLoading.value = key;
  try {
    await fn();
    if (success) ElMessage.success(success);
  } catch (error) {
    if (isCancelled(error)) return;
    const message = error instanceof Error && error.message ? error.message : "AI 管理操作失败";
    ElMessage.error(message);
  } finally {
    actionLoading.value = "";
  }
}

async function loadKnowledge() {
  [documents.value, vectorIndexes.value] = await Promise.all([aiApi.knowledgeDocs(), aiApi.vectorIndexes()]);
}

async function loadPrompts() {
  prompts.value = await aiApi.promptTemplates();
  if (selectedPrompt.value) {
    const refreshed = prompts.value.find((item) => item.id === selectedPrompt.value?.id);
    selectedPrompt.value = refreshed || null;
  }
}

async function load() {
  loading.value = true;
  error.value = "";
  try {
    if (activeMode.value === "AI_KNOWLEDGE") await loadKnowledge();
    if (activeMode.value === "AI_PROMPTS") await loadPrompts();
  } catch (err: any) {
    error.value = err?.response?.data?.message || err?.message || "加载失败";
  } finally {
    loading.value = false;
  }
}

async function openChunks(row: KnowledgeDocumentItem) {
  await runAction(`chunks-${row.id}`, async () => {
    chunks.value = await aiApi.knowledgeChunks(row.id);
    chunkDrawer.value = true;
  });
}

function openImport() {
  promptActionDialog.value = "create";
  resetForm({
    title: "",
    scenario: "TRIAGE",
    sourceType: "ADMIN_IMPORT",
    sourceKey: "",
    versionLabel: "v1",
    keywordsText: "",
    content: ""
  });
  promptDialog.value = true;
}

async function submitKnowledgeImport() {
  await runAction("knowledge-import", async () => {
    const { value: reason } = await ElMessageBox.prompt("请输入知识库导入原因", "知识库导入", {
      inputValue: "管理员维护 AI 知识库内容。",
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的导入原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await ElMessageBox.confirm(
      `确认导入该知识文档并写入 AI 知识库？\n标题：${form.title || "-"}\n场景：${form.scenario || "-"}\n原因：${reason.trim()}`,
      "知识库导入终态确认",
      { type: "warning", confirmButtonText: "确认导入", cancelButtonText: "取消" }
    );
    await aiApi.importKnowledgeDocument({
      title: form.title,
      scenario: form.scenario,
      sourceType: form.sourceType,
      sourceKey: form.sourceKey,
      versionLabel: form.versionLabel,
      keywords: String(form.keywordsText || "").split(/[,\s，]+/).filter(Boolean),
      content: form.content,
      operationReason: reason.trim()
    });
    promptDialog.value = false;
    await loadKnowledge();
  }, "知识文档已导入");
}

async function setDocumentEnabled(row: KnowledgeDocumentItem, enabled: boolean) {
  await runAction(`doc-${row.id}-${enabled}`, async () => {
    const { value: reason } = await ElMessageBox.prompt(`请输入${enabled ? "启用" : "停用"}原因`, "知识库状态", {
      inputValue: enabled ? "管理员确认该知识文档可用于 RAG 检索。" : "管理员确认该知识文档暂不用于 RAG 检索。",
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的操作原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await ElMessageBox.confirm(
      `确认${enabled ? "启用" : "停用"}该知识文档？\n文档：${row.documentNo || row.id}\n标题：${row.title || "-"}\n原因：${reason.trim()}`,
      "知识文档状态终态确认",
      { type: "warning", confirmButtonText: enabled ? "确认启用" : "确认停用", cancelButtonText: "取消" }
    );
    await aiApi.setKnowledgeDocumentEnabled(row.id, enabled, reason.trim());
    await loadKnowledge();
  }, enabled ? "文档已启用" : "文档已停用");
}

async function createAndExecuteJob(row: KnowledgeDocumentItem) {
  await runAction(`embed-${row.id}`, async () => {
    const { value: reason } = await ElMessageBox.prompt("请输入索引任务原因", "知识索引", {
      inputValue: "管理员确认文档内容已复核，创建并执行向量索引。",
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的索引原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await ElMessageBox.confirm(
      `确认为文档 ${row.documentNo || row.id} 创建并执行索引任务？\n标题：${row.title || "-"}\n原因：${reason.trim()}`,
      "知识索引终态确认",
      { type: "warning", confirmButtonText: "确认执行", cancelButtonText: "取消" }
    );
    const job = await aiApi.createEmbeddingJob(row.id, reason.trim());
    await aiApi.executeEmbeddingJob(job.jobNo, reason.trim());
    await loadKnowledge();
  }, "索引任务已执行");
}

async function activateIndex(row: VectorIndexItem) {
  await runAction(`activate-${row.indexVersion}`, async () => {
    const { value: reason } = await ElMessageBox.prompt("请输入激活原因", "激活向量索引", {
      inputValue: "管理员确认索引构建结果可作为当前 RAG 检索版本。",
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的激活原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await ElMessageBox.confirm(
      `确认激活向量索引 ${row.indexVersion}？\n片段数：${row.chunkCount || 0}\n原因：${reason.trim()}`,
      "向量索引激活终态确认",
      { type: "warning", confirmButtonText: "确认激活", cancelButtonText: "取消" }
    );
    await aiApi.activateVectorIndex(row.indexVersion, reason.trim());
    await loadKnowledge();
  }, "向量索引已激活");
}

async function runRag() {
  await runAction("rag", async () => {
    ragResult.value = await aiApi.rag({ scenario: ragForm.scenario, keyword: ragForm.keyword, topK: ragForm.topK });
  });
}

async function selectPrompt(row: PromptTemplateItem) {
  selectedPrompt.value = row;
  versions.value = await aiApi.promptTemplateVersions(Number(row.id));
}

function openPromptCreate() {
  selectedPrompt.value = null;
  promptActionDialog.value = "create";
  resetForm({
    scene: "TRIAGE",
    name: "",
    variablesText: "chiefComplaint,patientAge",
    outputSchemaText: "{\n  \"type\": \"object\",\n  \"required\": []\n}",
    safetyRulesText: "不得替代医生诊断",
    content: "",
    versionNote: ""
  });
  promptDialog.value = true;
}

async function openPromptEdit(row: PromptTemplateItem) {
  selectedPrompt.value = row;
  await runAction(`prompt-edit-${row.id}`, async () => {
    versions.value = await aiApi.promptTemplateVersions(Number(row.id));
    const base = versions.value.find((item) => item.version === (row.latestVersion || row.templateVersion))
      || versions.value[0];
    promptActionDialog.value = "edit";
    resetForm({
      name: row.title,
      variablesText: (base?.variables || []).join(","),
      outputSchemaText: prettyJson(base?.outputSchema || {}),
      safetyRulesText: (base?.safetyRules || []).join("\n"),
      baseVersion: base?.version || row.latestVersion || row.templateVersion,
      content: base?.content || "",
      editNote: ""
    });
    promptDialog.value = true;
  });
}

function openPromptAction(action: "publish" | "rollback" | "disable", row: PromptTemplateItem) {
  selectedPrompt.value = row;
  promptActionDialog.value = action;
  resetForm({
    version: row.latestVersion || row.templateVersion,
    targetVersion: row.activeVersion || row.templateVersion,
    reason: "",
    publishNote: "",
    publishedBy: operatorName.value
  });
  promptDialog.value = true;
}

async function submitPromptAction() {
  if (!selectedPrompt.value && promptActionDialog.value !== "create") return;
  if (promptActionDialog.value === "publish" && !String(form.publishNote || "").trim()) {
    ElMessage.error("发布说明必填。");
    return;
  }
  if (["rollback", "disable"].includes(promptActionDialog.value) && !String(form.reason || "").trim()) {
    ElMessage.error("原因必填。");
    return;
  }
  try {
    if (promptActionDialog.value !== "create" && promptActionDialog.value !== "edit") {
      await ElMessageBox.confirm("该操作会写入 ai-service Prompt 状态，确认继续？", "确认 Prompt 操作", { type: "warning" });
    }
  } catch (error) {
    if (!isCancelled(error)) {
      const message = error instanceof Error && error.message ? error.message : "Prompt 操作取消失败";
      ElMessage.error(message);
    }
    return;
  }
  await runAction(`prompt-${promptActionDialog.value}`, async () => {
    if (promptActionDialog.value === "create") {
      await aiApi.createPromptTemplate({
        scene: form.scene,
        name: form.name,
        variables: splitWords(form.variablesText),
        outputSchema: parseOutputSchema(form.outputSchemaText),
        safetyRules: splitLines(form.safetyRulesText),
        content: form.content,
        versionNote: form.versionNote
      });
    } else if (promptActionDialog.value === "edit") {
      await aiApi.patchPromptTemplate(Number(selectedPrompt.value!.id), {
        name: form.name,
        variables: splitWords(form.variablesText),
        outputSchema: parseOutputSchema(form.outputSchemaText),
        safetyRules: splitLines(form.safetyRulesText),
        content: form.content,
        editNote: form.editNote,
        baseVersion: form.baseVersion
      });
    } else if (promptActionDialog.value === "publish") {
      await aiApi.publishPromptTemplate(Number(selectedPrompt.value!.id), {
        version: form.version,
        publishNote: form.publishNote,
        publishedBy: form.publishedBy
      });
    } else if (promptActionDialog.value === "rollback") {
      await aiApi.rollbackPromptTemplate(Number(selectedPrompt.value!.id), {
        targetVersion: form.targetVersion,
        reason: form.reason
      });
    } else if (promptActionDialog.value === "disable") {
      await aiApi.disablePromptTemplate(Number(selectedPrompt.value!.id), {
        version: form.version,
        reason: form.reason
      });
    }
    promptDialog.value = false;
    await loadPrompts();
    if (selectedPrompt.value) await selectPrompt(selectedPrompt.value);
  }, "Prompt 操作已提交");
}

function tagType(value?: string | boolean) {
  if (value === true || ["ACTIVE", "PUBLISHED", "READY", "COMPLETED"].includes(String(value))) return "success";
  if (value === false || ["DISABLED", "FAILED"].includes(String(value))) return "danger";
  if (["DRAFT", "RUNNING", "CREATED"].includes(String(value))) return "warning";
  return "info";
}

watch(activeMode, load);
onMounted(load);
</script>

<template>
  <div class="page" v-loading="loading">
    <el-alert v-if="error" :title="error" type="error" show-icon class="mb-12" />

    <section v-if="activeMode === 'AI_KNOWLEDGE'" class="surface section">
      <div class="toolbar">
        <h2 class="section-title">知识库/RAG</h2>
        <div class="toolbar">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button :icon="Upload" type="primary" @click="openImport">导入文档</el-button>
        </div>
      </div>
      <el-table :data="documents" empty-text="暂无知识文档">
        <el-table-column prop="documentNo" label="文档号" width="150" />
        <el-table-column prop="title" label="标题" />
        <el-table-column prop="scenario" label="场景" width="190" />
        <el-table-column prop="sourceType" label="来源" width="140" />
        <el-table-column prop="versionLabel" label="版本" width="110" />
        <el-table-column prop="chunkCount" label="片段" width="90" />
        <el-table-column prop="enabled" label="状态" width="100">
          <template #default="{ row }"><el-tag :type="tagType(row.enabled)">{{ row.enabled ? '启用' : '停用' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="操作" width="300">
          <template #default="{ row }">
            <el-button :icon="Search" link type="primary" @click="openChunks(row)">片段</el-button>
            <el-button :icon="Check" link type="success" @click="createAndExecuteJob(row)">索引</el-button>
            <el-button v-if="row.enabled" :icon="Remove" link type="danger" @click="setDocumentEnabled(row, false)">停用</el-button>
            <el-button v-else :icon="Check" link type="success" @click="setDocumentEnabled(row, true)">启用</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-divider />
      <div class="grid-2">
        <div>
          <div class="toolbar">
            <h3>向量索引</h3>
          </div>
          <el-table :data="vectorIndexes" empty-text="暂无索引">
            <el-table-column prop="indexVersion" label="索引版本" />
            <el-table-column prop="provider" label="Provider" />
            <el-table-column prop="chunkCount" label="片段" width="90" />
            <el-table-column label="状态" width="140">
              <template #default="{ row }">
                <el-tag :type="tagType(row.status)">{{ row.status }}</el-tag>
                <el-tag v-if="row.active" class="ml-8" type="success">当前</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="110">
              <template #default="{ row }"><el-button link type="primary" :disabled="row.active || row.status !== 'READY'" @click="activateIndex(row)">激活</el-button></template>
            </el-table-column>
          </el-table>
        </div>
        <div>
          <h3>RAG 检索测试</h3>
          <el-form label-width="80px" :model="ragForm">
            <el-form-item label="场景"><el-select v-model="ragForm.scenario"><el-option v-for="item in scenarioOptions" :key="item" :label="item" :value="item" /></el-select></el-form-item>
            <el-form-item label="关键词"><el-input v-model="ragForm.keyword" /></el-form-item>
            <el-form-item label="TopK"><el-input-number v-model="ragForm.topK" :min="1" :max="10" /></el-form-item>
            <el-button :icon="Search" type="primary" :loading="actionLoading === 'rag'" @click="runRag">真实检索</el-button>
          </el-form>
          <el-empty v-if="!ragResult" description="尚未检索" />
          <el-alert v-else-if="!ragResult.hit" title="无命中，未构造假结果" type="warning" show-icon class="mt-12" />
          <el-table v-else class="mt-12" :data="ragResult.hits">
            <el-table-column prop="documentTitle" label="文档" width="160" />
            <el-table-column prop="score" label="分数" width="80" />
            <el-table-column prop="content" label="命中片段" />
          </el-table>
        </div>
      </div>

      <el-drawer v-model="chunkDrawer" title="知识片段" size="60%" @closed="chunks = []">
        <el-table :data="chunks">
          <el-table-column prop="sequenceNo" label="#" width="70" />
          <el-table-column prop="content" label="片段内容" />
          <el-table-column prop="indexVersion" label="索引版本" width="180" />
        </el-table>
      </el-drawer>
    </section>

    <section v-else class="surface section">
      <div class="toolbar">
        <h2 class="section-title">Prompt 模板</h2>
        <div class="toolbar">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button :icon="Plus" type="primary" @click="openPromptCreate">新增模板</el-button>
        </div>
      </div>
      <el-table :data="prompts" empty-text="暂无 Prompt 模板">
        <el-table-column prop="scenario" label="场景" width="210" />
        <el-table-column prop="title" label="模板名称" />
        <el-table-column prop="activeVersion" label="生效版本" width="130" />
        <el-table-column prop="latestVersion" label="最新版本" width="130" />
        <el-table-column prop="status" label="状态" width="110">
          <template #default="{ row }"><el-tag :type="tagType(row.status)">{{ row.status }}</el-tag></template>
        </el-table-column>
        <el-table-column label="操作" width="330">
          <template #default="{ row }">
            <el-button :icon="Search" link type="primary" @click="selectPrompt(row)">版本</el-button>
            <el-button :icon="Edit" link type="primary" @click="openPromptEdit(row)">编辑</el-button>
            <el-button :icon="Check" link type="success" @click="openPromptAction('publish', row)">发布</el-button>
            <el-button link type="warning" @click="openPromptAction('rollback', row)">回滚</el-button>
            <el-button :icon="Remove" link type="danger" @click="openPromptAction('disable', row)">禁用</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-table v-if="selectedPrompt" class="mt-12" :data="versions" empty-text="暂无版本">
        <el-table-column prop="version" label="版本" width="130" />
        <el-table-column prop="status" label="状态" width="120">
          <template #default="{ row }"><el-tag :type="tagType(row.status)">{{ row.status }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="title" label="标题" />
        <el-table-column prop="publishedBy" label="发布人" width="120" />
        <el-table-column prop="publishedAt" label="发布时间" width="180" />
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="prompt-version-detail">
              <el-descriptions :column="1" border>
                <el-descriptions-item label="输入变量">{{ listText(row.variables) }}</el-descriptions-item>
                <el-descriptions-item label="安全规则">{{ listText(row.safetyRules) }}</el-descriptions-item>
                <el-descriptions-item label="版本说明">{{ row.versionNote || '-' }}</el-descriptions-item>
              </el-descriptions>
              <div class="detail-grid">
                <div>
                  <div class="detail-title">输出 Schema</div>
                  <pre>{{ prettyJson(row.outputSchema) }}</pre>
                </div>
                <div>
                  <div class="detail-title">校验报告</div>
                  <pre>{{ prettyJson(row.validationReport) }}</pre>
                </div>
              </div>
              <div class="detail-title">Prompt 正文</div>
              <el-input :model-value="row.content" type="textarea" :rows="8" readonly />
            </div>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="promptDialog" :title="promptActionDialog === 'create' ? (activeMode === 'AI_KNOWLEDGE' ? '导入知识文档' : '新增 Prompt') : 'Prompt 操作'" width="760px">
      <el-form label-width="120px" :model="form">
        <template v-if="activeMode === 'AI_KNOWLEDGE'">
          <el-form-item label="标题"><el-input v-model="form.title" /></el-form-item>
          <el-form-item label="场景"><el-select v-model="form.scenario"><el-option v-for="item in scenarioOptions" :key="item" :label="item" :value="item" /></el-select></el-form-item>
          <el-form-item label="来源类型"><el-input v-model="form.sourceType" /></el-form-item>
          <el-form-item label="来源键"><el-input v-model="form.sourceKey" /></el-form-item>
          <el-form-item label="关键词"><el-input v-model="form.keywordsText" placeholder="逗号或空格分隔" /></el-form-item>
          <el-form-item label="内容"><el-input v-model="form.content" type="textarea" :rows="8" /></el-form-item>
        </template>
        <template v-else-if="promptActionDialog === 'create'">
          <el-form-item label="场景"><el-select v-model="form.scene"><el-option v-for="item in scenarioOptions" :key="item" :label="item" :value="item" /></el-select></el-form-item>
          <el-form-item label="名称"><el-input v-model="form.name" /></el-form-item>
          <el-form-item label="变量"><el-input v-model="form.variablesText" /></el-form-item>
          <el-form-item label="输出 Schema"><el-input v-model="form.outputSchemaText" type="textarea" :rows="5" /></el-form-item>
          <el-form-item label="安全规则"><el-input v-model="form.safetyRulesText" type="textarea" :rows="3" /></el-form-item>
          <el-form-item label="内容"><el-input v-model="form.content" type="textarea" :rows="8" /></el-form-item>
          <el-form-item label="版本说明"><el-input v-model="form.versionNote" /></el-form-item>
        </template>
        <template v-else-if="promptActionDialog === 'edit'">
          <el-form-item label="名称"><el-input v-model="form.name" /></el-form-item>
          <el-form-item label="变量"><el-input v-model="form.variablesText" /></el-form-item>
          <el-form-item label="输出 Schema"><el-input v-model="form.outputSchemaText" type="textarea" :rows="5" /></el-form-item>
          <el-form-item label="安全规则"><el-input v-model="form.safetyRulesText" type="textarea" :rows="3" /></el-form-item>
          <el-form-item label="基线版本"><el-input v-model="form.baseVersion" /></el-form-item>
          <el-form-item label="内容"><el-input v-model="form.content" type="textarea" :rows="8" placeholder="后端会创建新版本，不能为空" /></el-form-item>
          <el-form-item label="编辑说明"><el-input v-model="form.editNote" /></el-form-item>
        </template>
        <template v-else-if="promptActionDialog === 'publish'">
          <el-form-item label="发布版本"><el-input v-model="form.version" /></el-form-item>
          <el-form-item label="发布人"><el-input v-model="form.publishedBy" /></el-form-item>
          <el-form-item label="说明"><el-input v-model="form.publishNote" /></el-form-item>
        </template>
        <template v-else-if="promptActionDialog === 'rollback'">
          <el-form-item label="目标版本"><el-input v-model="form.targetVersion" /></el-form-item>
          <el-form-item label="原因"><el-input v-model="form.reason" /></el-form-item>
        </template>
        <template v-else-if="promptActionDialog === 'disable'">
          <el-form-item label="禁用版本"><el-input v-model="form.version" /></el-form-item>
          <el-form-item label="原因"><el-input v-model="form.reason" /></el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="promptDialog = false">取消</el-button>
        <el-button type="primary" :loading="Boolean(actionLoading)" @click="activeMode === 'AI_KNOWLEDGE' ? submitKnowledgeImport() : submitPromptAction()">提交</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-12 { margin-bottom: 12px; }
.mt-12 { margin-top: 12px; }
.ml-8 { margin-left: 8px; }
.prompt-version-detail {
  display: grid;
  gap: 12px;
}
.detail-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.detail-title {
  margin-bottom: 6px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
pre {
  min-height: 120px;
  margin: 0;
  padding: 10px;
  overflow: auto;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-primary);
  font-size: 12px;
  line-height: 1.45;
  white-space: pre-wrap;
}
@media (max-width: 900px) {
  .detail-grid {
    grid-template-columns: 1fr;
  }
}
</style>
