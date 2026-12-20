<template>
  <el-drawer
    :model-value="modelValue"
    title="数据出处与仿真边界说明"
    size="min(480px, 92vw)"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="prov-wrap">
      <div class="prov-hero">
        <div class="prov-badge-row">
          <span class="prov-badge official">真实公开资料对齐</span>
          <span class="prov-badge sim">仿真参数透明声明</span>
        </div>
        <h4>{{ HOSPITAL_META.name }}</h4>
        <p>{{ HOSPITAL_META.address }}</p>
      </div>

      <div
        v-for="sec in DATA_PROVENANCE_SECTIONS"
        :key="sec.id"
        class="prov-card"
        :class="sec.kind === 'SIMULATED' ? 'is-sim' : 'is-official'"
      >
        <div class="prov-card-head">
          <strong>{{ sec.title }}</strong>
          <el-tag
            size="small"
            :type="sec.kind === 'OFFICIAL' ? 'success' : 'warning'"
            effect="light"
          >
            {{ sec.kind === "OFFICIAL" ? "官方公开事实" : "仿真补全数据" }}
          </el-tag>
        </div>
        <p class="prov-summary">{{ sec.summary }}</p>
        <ul class="prov-list">
          <li v-for="(item, idx) in sec.bullets" :key="idx">{{ item }}</li>
        </ul>
        <div v-if="sec.sources && sec.sources.length" class="prov-links">
          <span class="prov-link-label">权威出处：</span>
          <a
            v-for="src in sec.sources"
            :key="src.url"
            :href="src.url"
            target="_blank"
            rel="noopener noreferrer"
            class="prov-link"
          >
            {{ src.label }} ↗
          </a>
        </div>
      </div>
    </div>
  </el-drawer>
</template>

<script setup lang="ts">
import { DATA_PROVENANCE_SECTIONS, HOSPITAL_META } from "./pumchModel";

defineProps<{
  modelValue: boolean;
}>();

const emit = defineEmits<{
  (e: "update:modelValue", value: boolean): void;
}>();
</script>

<style scoped>
.prov-wrap {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding-bottom: 16px;
}

.prov-hero {
  padding: 14px 16px;
  border-radius: 12px;
  background: linear-gradient(135deg, #1f7aa8 0%, #0e4f6d 100%);
  color: #f8fafc;
}

.prov-badge-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 8px;
}

.prov-badge {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
}

.prov-badge.official {
  background: rgba(16, 185, 129, 0.22);
  color: #6ee7b7;
  border: 1px solid rgba(110, 231, 183, 0.4);
}

.prov-badge.sim {
  background: rgba(245, 158, 11, 0.22);
  color: #fcd34d;
  border: 1px solid rgba(252, 211, 77, 0.4);
}

.prov-hero h4 {
  margin: 0 0 4px;
  font-size: 15px;
  font-weight: 700;
}

.prov-hero p {
  margin: 0;
  font-size: 12px;
  color: #cbd5e1;
}

.prov-card {
  padding: 13px 15px;
  border-radius: 12px;
  border: 1px solid #e2e8f0;
  background: #ffffff;
}

.prov-card.is-sim {
  background: #fffbeb;
  border-color: #fde68a;
}

.prov-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
}

.prov-card-head strong {
  font-size: 13.5px;
  color: #0f172a;
}

.prov-summary {
  margin: 0 0 8px;
  font-size: 12px;
  color: #475569;
}

.prov-list {
  margin: 0;
  padding-left: 18px;
  display: flex;
  flex-direction: column;
  gap: 5px;
  font-size: 12.5px;
  line-height: 1.5;
  color: #1e293b;
}

.prov-links {
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px dashed #cbd5e1;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.prov-link-label {
  font-size: 11px;
  font-weight: 600;
  color: #64748b;
}

.prov-link {
  font-size: 12px;
  color: #0284c7;
  text-decoration: none;
  word-break: break-all;
}

.prov-link:hover {
  text-decoration: underline;
  color: #0369a1;
}
</style>
