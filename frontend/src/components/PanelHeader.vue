<script setup lang="ts">
defineProps<{
  eyebrow?: string
  title: string
  desc?: string
}>()
</script>

<template>
  <div class="panel-header">
    <div>
      <p v-if="eyebrow" class="eyebrow">{{ eyebrow }}</p>
      <h2>{{ title }}</h2>
      <span v-if="desc">{{ desc }}</span>
    </div>
    <slot />
  </div>
</template>
