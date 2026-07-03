<script setup lang="ts">
defineProps<{
  rows: any[];
  columns: Array<{ prop: string; label: string; width?: number; formatter?: (row: any, column: any, value: any) => string }>;
  emptyText?: string;
  maxHeight?: number | string;
}>();
</script>

<template>
  <el-table :data="rows" :empty-text="emptyText || '暂无数据'" :max-height="maxHeight" class="full-width">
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
  </el-table>
</template>
