<script setup lang="ts">
import { computed } from "vue";
import type { EvidenceDetailItem, EvidenceSection, EvidenceTimelineItem } from "./evidence";

interface EvidenceDrawerProps {
  modelValue: boolean;
  title?: string;
  subtitle?: string;
  summary?: EvidenceDetailItem[];
  timeline?: EvidenceTimelineItem[];
  sections?: EvidenceSection[];
  evidence?: string[];
  raw?: unknown;
  showRaw?: boolean;
}

const props = withDefaults(defineProps<EvidenceDrawerProps>(), {
  title: "详情",
  subtitle: "",
  summary: () => [],
  timeline: () => [],
  sections: () => [],
  evidence: () => [],
  raw: undefined,
  showRaw: false
});

const emit = defineEmits<{ "update:modelValue": [value: boolean] }>();

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit("update:modelValue", value)
});

function isEmpty(value: unknown) {
  return value === undefined || value === null || value === "";
}

function stringify(value: unknown) {
  if (isEmpty(value)) return "-";
  if (typeof value === "boolean") return value ? "是" : "否";
  if (typeof value === "number") return Number.isFinite(value) ? String(value) : "-";
  if (typeof value === "object") return JSON.stringify(value, null, 2);
  return String(value);
}

function complex(value: unknown) {
  return typeof value === "object" && value !== null;
}

function hasSectionContent(section: EvidenceSection) {
  return Boolean(
    section.items?.length
    || section.records?.length
    || section.table
    || !isEmpty(section.text)
  );
}
</script>

<template>
  <el-drawer v-model="visible" :title="title" size="68%" class="evidence-drawer">
    <div class="evidence-body">
      <p v-if="subtitle" class="muted evidence-subtitle">{{ subtitle }}</p>

      <section v-if="summary.length" class="evidence-block">
        <h3>基础信息</h3>
        <el-descriptions :column="2" border>
          <el-descriptions-item
            v-for="item in summary"
            :key="item.label"
            :label="item.label"
            :span="item.span || 1"
          >
            <el-tag v-if="item.tagType" :type="item.tagType">{{ stringify(item.value) }}</el-tag>
            <pre v-else-if="complex(item.value)" class="evidence-pre">{{ stringify(item.value) }}</pre>
            <span v-else>{{ stringify(item.value) }}</span>
          </el-descriptions-item>
        </el-descriptions>
      </section>

      <section v-if="timeline.length" class="evidence-block">
        <h3>状态变化历史</h3>
        <el-timeline>
          <el-timeline-item
            v-for="item in timeline"
            :key="`${item.title}-${item.status || ''}-${item.time || ''}`"
            :timestamp="item.time || ''"
            :type="item.type || 'primary'"
          >
            <div class="timeline-title">
              <strong>{{ item.title }}</strong>
              <el-tag v-if="item.status" size="small" :type="item.type || 'info'">{{ item.status }}</el-tag>
            </div>
            <p v-if="item.description" class="muted">{{ item.description }}</p>
          </el-timeline-item>
        </el-timeline>
      </section>

      <section v-if="evidence.length" class="evidence-block">
        <h3>操作记录与复核证据</h3>
        <el-alert
          v-for="item in evidence"
          :key="item"
          :title="item"
          type="info"
          :closable="false"
          class="evidence-alert"
        />
      </section>

      <section
        v-for="section in sections.filter(hasSectionContent)"
        :key="section.title"
        class="evidence-block"
      >
        <h3>{{ section.title }}</h3>
        <el-descriptions v-if="section.items?.length" :column="2" border>
          <el-descriptions-item
            v-for="item in section.items"
            :key="item.label"
            :label="item.label"
            :span="item.span || 1"
          >
            <el-tag v-if="item.tagType" :type="item.tagType">{{ stringify(item.value) }}</el-tag>
            <pre v-else-if="complex(item.value)" class="evidence-pre">{{ stringify(item.value) }}</pre>
            <span v-else>{{ stringify(item.value) }}</span>
          </el-descriptions-item>
        </el-descriptions>
        <pre v-if="!isEmpty(section.text)" class="evidence-pre evidence-text">{{ stringify(section.text) }}</pre>
        <el-alert
          v-for="record in section.records || []"
          :key="record"
          :title="record"
          type="success"
          :closable="false"
          class="evidence-alert"
        />
        <el-table
          v-if="section.table"
          :data="section.table.rows"
          border
          stripe
          :empty-text="section.table.emptyText || '暂无明细'"
          class="full-width"
        >
          <el-table-column
            v-for="column in section.table.columns"
            :key="column.prop"
            :prop="column.prop"
            :label="column.label"
            :width="column.width"
            show-overflow-tooltip
          />
        </el-table>
      </section>

      <section v-if="showRaw && raw" class="evidence-block">
        <h3>原始回显</h3>
        <pre class="evidence-pre">{{ stringify(raw) }}</pre>
      </section>
    </div>
  </el-drawer>
</template>

<style scoped>
.evidence-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.evidence-subtitle {
  margin: 0;
}

.evidence-block {
  padding: 14px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #fff;
}

.evidence-block h3 {
  margin: 0 0 12px;
  font-size: 15px;
}

.timeline-title {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.timeline-title + p {
  margin: 6px 0 0;
}

.evidence-pre {
  overflow: auto;
  max-height: 260px;
  margin: 0;
  padding: 10px;
  border: 1px solid #e3ebf2;
  border-radius: 8px;
  background: #f8fbfd;
  color: #253040;
  white-space: pre-wrap;
  word-break: break-word;
}

.evidence-text {
  line-height: 1.7;
}

.evidence-alert + .evidence-alert {
  margin-top: 8px;
}

@media (max-width: 900px) {
  :deep(.el-drawer) {
    width: 92% !important;
  }
}
</style>
