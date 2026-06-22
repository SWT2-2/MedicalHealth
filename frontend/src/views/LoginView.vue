<script setup lang="ts">
import { reactive } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Lock, OfficeBuilding, Phone, UserFilled } from '@element-plus/icons-vue'
import { useAuthStore } from '../stores/auth'
import type { LoginCredentials } from '../types'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()

const loginForm = reactive<LoginCredentials>({
  loginType: 'STAFF',
  account: '',
  password: '',
  captcha: '',
  remember: true,
  tenantId: 'MAIN',
})

const tenants = [
  { id: 'MAIN', name: '云诊疗总院' },
  { id: 'EAST', name: '东院区' },
  { id: 'WEST', name: '西院区' },
]

async function submitLogin() {
  if (!loginForm.account || !loginForm.password || !loginForm.captcha) {
    ElMessage.warning('请填写账号、密码和验证码')
    return
  }
  try {
    await auth.login(loginForm)
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : auth.nextLanding()
    router.push(redirect)
  } catch {
    ElMessage.error(auth.error || '登录失败，请核对账号信息')
  }
}
</script>

<template>
  <main class="login-page">
    <section class="login-visual">
      <div class="scan-board">
        <div class="scan-header">
          <span>统一身份认证</span>
          <strong>SSO</strong>
        </div>
        <div class="scan-lines">
          <i v-for="item in 18" :key="item" :style="{ width: `${42 + (item % 6) * 8}%` }" />
        </div>
        <div class="scan-report">
          <span>访问网关</span>
          <strong>JWT、租户、权限与岗位身份统一校验</strong>
          <small>所有业务工作台均由后端账号上下文授权进入。</small>
        </div>
      </div>
    </section>
    <section class="login-panel">
      <p class="eyebrow">智慧云脑诊疗平台</p>
      <h1>智慧云脑诊疗平台</h1>
      <p class="login-copy">统一身份入口连接患者门户与院内工作台，登录后按账号角色和权限进入对应业务范围。</p>
      <el-alert v-if="route.query.reason === 'expired'" class="login-alert" title="登录已失效，请重新登录" type="warning" :closable="false" />
      <el-form class="login-form" :model="loginForm" label-position="top" @submit.prevent>
        <el-form-item label="登录类型">
          <el-segmented v-model="loginForm.loginType" :options="[{ label: '院内账号', value: 'STAFF' }, { label: '患者账号', value: 'PATIENT' }]" />
        </el-form-item>
        <el-form-item label="院区 / 机构">
          <el-select v-model="loginForm.tenantId" class="full-select">
            <el-option v-for="item in tenants" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item :label="loginForm.loginType === 'PATIENT' ? '手机号' : '账号'">
          <el-input
            v-model="loginForm.account"
            :prefix-icon="loginForm.loginType === 'PATIENT' ? Phone : UserFilled"
            :placeholder="loginForm.loginType === 'PATIENT' ? '请输入手机号' : '请输入账号'"
            autocomplete="username"
          />
        </el-form-item>
        <el-form-item label="密码">
          <el-input v-model="loginForm.password" :prefix-icon="Lock" type="password" show-password placeholder="请输入密码" autocomplete="current-password" />
        </el-form-item>
        <el-form-item label="验证码">
          <div class="captcha-row">
            <el-input v-model="loginForm.captcha" placeholder="请输入验证码" />
            <button type="button" class="captcha-box">7K4D</button>
          </div>
        </el-form-item>
        <div class="login-options">
          <el-checkbox v-model="loginForm.remember">记住登录</el-checkbox>
          <span><el-icon><OfficeBuilding /></el-icon> {{ tenants.find((item) => item.id === loginForm.tenantId)?.name }}</span>
        </div>
        <el-alert v-if="auth.error" class="login-alert" :title="auth.error" type="error" :closable="false" />
        <el-button type="primary" size="large" class="login-submit" :loading="auth.loginSubmitting" :disabled="auth.loginSubmitting" @click="submitLogin">
          登录
        </el-button>
      </el-form>
    </section>
  </main>
</template>
