<script setup lang="ts">
defineProps<{
  rows: any[];
  columns: Array<{ prop: string; label: string; width?: number; formatter?: (row: any, column: any, value: any) => string }>;
  emptyText?: string;
  maxHeight?: number | string;
}>();
</script>

<template>
  <div class="data-table-shell">
    <el-table
      :data="rows"
      :empty-text="emptyText || '暂无数据'"
      :max-height="maxHeight"
      class="full-width app-data-table"
    >
      <el-table-column
        v-for="column in columns"
        :key="column.prop"
        :prop="column.prop"
        :label="column.label"
        :width="column.width"
        :formatter="column.formatter"
        show-overflow-tooltip
      />
      <slot />
      <template #empty>
        <div class="data-empty-state">
          <span class="data-empty-mark" aria-hidden="true"></span>
          <strong>暂无可显示数据</strong>
          <p>{{ emptyText || '暂无数据' }}</p>
        </div>
      </template>
    </el-table>
  </div>
</template>

<style scoped>
.data-table-shell {
  overflow: hidden;
  border: 1px solid rgba(207, 224, 236, 0.86);
  border-radius: 8px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.96), rgba(248, 252, 253, 0.96));
}

.app-data-table {
  --el-table-header-bg-color: transparent;
  --el-table-row-hover-bg-color: #f5fafc;
  --el-table-border-color: rgba(217, 229, 238, 0.74);
  --el-table-border: 1px solid rgba(217, 229, 238, 0.74);
  --el-table-bg-color: transparent;
  --el-table-tr-bg-color: transparent;
  color: #263646;
}

.app-data-table :deep(.el-table__inner-wrapper::before),
.app-data-table :deep(.el-table__border-left-patch),
.app-data-table :deep(.el-table__border-right-patch),
.app-data-table :deep(.el-table::before),
.app-data-table :deep(.el-table::after) {
  display: none;
}

.app-data-table :deep(.el-table__header-wrapper) {
  background:
    linear-gradient(180deg, rgba(244, 249, 252, 0.98), rgba(238, 246, 249, 0.98));
}

.app-data-table :deep(th.el-table__cell) {
  height: 48px;
  color: #667788;
  font-size: 13px;
  font-weight: 800;
  letter-spacing: 0;
}

.app-data-table :deep(th.el-table__cell .cell) {
  white-space: nowrap;
}

.app-data-table :deep(td.el-table__cell) {
  height: 56px;
  color: #283848;
  font-size: 14px;
}

.app-data-table :deep(th.el-table__cell),
.app-data-table :deep(td.el-table__cell) {
  border-bottom-color: rgba(217, 229, 238, 0.68);
}

.app-data-table :deep(.el-table__row) {
  transition: background 0.18s ease, box-shadow 0.18s ease;
}

.app-data-table :deep(.el-table__row:hover > td.el-table__cell) {
  background: #f5fafc;
}

.app-data-table :deep(.el-table-fixed-column--right) {
  background: rgba(255, 255, 255, 0.96);
  box-shadow: -8px 0 18px rgba(30, 65, 88, 0.06);
}

.data-empty-state {
  display: grid;
  min-height: 116px;
  place-items: center;
  align-content: center;
  padding: 22px;
  color: #7a8797;
  text-align: center;
}

.data-empty-mark {
  display: block;
  width: 38px;
  height: 38px;
  margin-bottom: 10px;
  border: 1px solid rgba(47, 143, 184, 0.2);
  border-radius: 8px;
  background:
    linear-gradient(135deg, rgba(47, 143, 184, 0.14), rgba(47, 155, 124, 0.12)),
    #ffffff;
  box-shadow: inset 0 0 0 7px rgba(255, 255, 255, 0.72);
}

.data-empty-state strong {
  color: #425466;
  font-size: 14px;
}

.data-empty-state p {
  max-width: 560px;
  margin: 7px 0 0;
  color: #7a8797;
  line-height: 1.6;
}
</style>
