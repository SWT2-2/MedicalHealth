<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { CreditCard, DataAnalysis, FirstAidKit, OfficeBuilding, Operation, Service } from '@element-plus/icons-vue'
import { roleLanding, roleLabels, useAuthStore } from '../stores/auth'
import type { Role } from '../types'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const icons: Record<Role, unknown> = {
  PATIENT: FirstAidKit,
  DOCTOR: Service,
  MEDICAL_TECH: DataAnalysis,
  EXAM_DOCTOR: DataAnalysis,
  LAB_DOCTOR: DataAnalysis,
  TREATMENT: Operation,
  PHARMACY: FirstAidKit,
  CASHIER: CreditCard,
  ADMIN: OfficeBuilding,
}

async function choose(role: Role) {
  try {
    await auth.selectRole(role)
    const redirect = typeof route.query.redirect === 'string' && route.query.redirect !== '/identity'
      ? route.query.redirect
      : roleLanding[role]
    router.push(redirect)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '身份切换失败')
  }
}
</script>

<template>
  <main class="identity-page">
    <section class="identity-panel">
      <p class="eyebrow">工作身份</p>
      <h1>选择本次工作身份</h1>
      <p>系统会按所选身份加载菜单、接口权限和岗位工作台。</p>
      <div class="identity-grid">
        <button v-for="role in auth.roles" :key="role" class="identity-card" @click="choose(role)">
          <el-icon><component :is="icons[role]" /></el-icon>
          <strong>{{ roleLabels[role] }}</strong>
          <span>{{ auth.user?.name }} / {{ auth.session?.department?.name || '未分配科室' }}</span>
        </button>
      </div>
    </section>
  </main>
</template>
