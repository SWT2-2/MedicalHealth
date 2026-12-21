<template>
  <el-drawer
    :model-value="modelValue"
    :title="drawerTitle"
    size="min(480px, 94vw)"
    destroy-on-close
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <div v-loading="loading" class="monograph-body">
      <div class="monograph-header">
        <div class="monograph-tags">
          <el-tag type="success" effect="plain" size="small">《中国药典》2025年版一部</el-tag>
          <el-tag v-if="monograph?.variant" type="warning" effect="plain" size="small">
            炮制规格：{{ monograph.variant }}
          </el-tag>
          <el-tag v-if="monograph?.specification" type="info" effect="plain" size="small">
            {{ monograph.specification }} / {{ monograph.unit || "袋" }}
          </el-tag>
        </div>
        <div class="section-switcher">
          <el-radio-group v-model="activePreset" size="small" @change="loadMonograph">
            <el-radio-button value="DOCTOR">临床审方（注意 / 用法用量 / 功能主治）</el-radio-button>
            <el-radio-button value="PHARMACIST">药房养护（贮藏 / 性状 / 鉴别 / 注意）</el-radio-button>
          </el-radio-group>
        </div>
      </div>

      <el-alert
        v-if="errorMessage"
        :title="errorMessage"
        type="warning"
        :closable="false"
        show-icon
        style="margin-bottom: 12px"
      />

      <template v-else-if="monograph && monograph.available && monograph.items.length">
        <div
          v-for="item in monograph.items"
          :key="item.citationId"
          class="monograph-card"
          :class="{ 'monograph-card--alert': item.section === '注意' || item.section === '禁忌' }"
        >
          <div class="monograph-card-head">
            <span class="monograph-section-title">【{{ item.section }}】</span>
            <span class="monograph-meta">
              {{ item.herbName }}<template v-if="item.variant">（{{ item.variant }}）</template>
              <template v-if="item.page"> · 第 {{ item.page }} 页</template>
            </span>
          </div>
          <p class="monograph-snippet">{{ item.snippet }}</p>
          <div class="monograph-cite-id">条文编号：{{ item.citationId }}</div>
        </div>
      </template>

      <el-empty
        v-else-if="!loading"
        :description="monograph?.message || '暂无对应药典条文'"
        :image-size="64"
      />

      <el-collapse v-if="monograph && monograph.available" class="monograph-tech-collapse">
        <el-collapse-item title="检索技术详情" name="tech">
          <div class="tech-row">
            <span>检索模式</span>
            <strong>{{ retrievalModeLabel(monograph.retrievalMode) }}</strong>
          </div>
          <div class="tech-row">
            <span>检索耗时</span>
            <strong>{{ monograph.elapsedMs ?? 0 }} ms</strong>
          </div>
          <div class="tech-row">
            <span>院内药品编码</span>
            <strong>{{ monograph.medicineCode || `#${monograph.medicineId}` }}</strong>
          </div>
        </el-collapse-item>
      </el-collapse>
    </div>
  </el-drawer>
</template>

<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { tcmRagApi } from "../../api/services";
import type { RagMonographResponse } from "../../types";

const props = withDefaults(
  defineProps<{
    modelValue: boolean;
    medicineId?: number | null;
    medicineName?: string;
    defaultRole?: "DOCTOR" | "PHARMACIST";
  }>(),
  {
    medicineId: null,
    medicineName: "",
    defaultRole: "DOCTOR"
  }
);

defineEmits<{
  (e: "update:modelValue", value: boolean): void;
}>();

const loading = ref(false);
const errorMessage = ref("");
const monograph = ref<RagMonographResponse | null>(null);
const activePreset = ref<"DOCTOR" | "PHARMACIST">(props.defaultRole);

const drawerTitle = computed(() => {
  const name = monograph.value?.genericName || props.medicineName || "中药饮片";
  return `药典信息 · ${name}`;
});

function retrievalModeLabel(mode?: string | null) {
  const map: Record<string, string> = {
    BM25_ONLY: "全文关键词检索（BM25）",
    HYBRID: "混合语义检索（向量 + BM25）",
    DENSE_ONLY: "语义向量检索"
  };
  return map[String(mode || "").toUpperCase()] || "全文关键词检索";
}

async function loadMonograph() {
  if (!props.medicineId) {
    monograph.value = null;
    return;
  }
  loading.value = true;
  errorMessage.value = "";
  try {
    const sections =
      activePreset.value === "PHARMACIST"
        ? ["贮藏", "性状", "鉴别", "注意"]
        : ["注意", "用法与用量", "功能与主治"];
    const data = await tcmRagApi.monograph(props.medicineId, activePreset.value, sections);
    monograph.value = data;
    if (!data.available && data.message) {
      errorMessage.value = data.message;
    }
  } catch (err: any) {
    monograph.value = null;
    errorMessage.value = err?.message || "未查询到对应《中国药典》条文";
  } finally {
    loading.value = false;
  }
}

watch(
  () => [props.modelValue, props.medicineId, props.defaultRole] as const,
  ([open, id, role]) => {
    if (open) {
      activePreset.value = role;
      if (id) {
        void loadMonograph();
      }
    }
  }
);
</script>

<style scoped>
.monograph-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.monograph-header {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.monograph-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.monograph-card {
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid #dbe4ee;
  background: #f8fafc;
}

.monograph-card--alert {
  border-color: #f59e0b;
  background: #fffbeb;
}

.monograph-card-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 6px;
}

.monograph-section-title {
  font-weight: 700;
  color: #0f172a;
}

.monograph-meta {
  font-size: 12px;
  color: #64748b;
}

.monograph-snippet {
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
  color: #1e293b;
  white-space: pre-wrap;
}

.monograph-cite-id {
  margin-top: 6px;
  font-size: 11px;
  color: #94a3b8;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.monograph-tech-collapse {
  margin-top: 8px;
}

.tech-row {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  padding: 4px 0;
  color: #475569;
}
</style>
