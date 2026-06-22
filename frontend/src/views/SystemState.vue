<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'

const props = defineProps<{ status: 401 | 403 | 404 | 500 }>()
const router = useRouter()

const state = computed(() => {
  const map = {
    401: ['登录已失效', '请重新登录后继续访问业务系统。'],
    403: ['权限不足', '当前账号没有访问该工作台或操作的权限。'],
    404: ['页面不存在', '访问地址不存在或已被调整。'],
    500: ['服务异常', '业务服务暂不可用，请稍后重试或联系运维。'],
  }
  return map[props.status]
})
</script>

<template>
  <main class="system-state-page">
    <section class="system-state-card">
      <span>{{ props.status }}</span>
      <h1>{{ state[0] }}</h1>
      <p>{{ state[1] }}</p>
      <div class="button-row">
        <el-button type="primary" @click="router.push('/workspace')">返回工作台</el-button>
        <el-button @click="router.push('/login')">重新登录</el-button>
      </div>
    </section>
  </main>
</template>
