<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Lock, OfficeBuilding, Phone, UserFilled } from '@element-plus/icons-vue'
import { useAuthStore } from '../stores/auth'
import { apiPaths, apiRequest } from '../services/api'
import type { LoginCredentials } from '../types'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const remembered = (() => {
  try {
    return JSON.parse(localStorage.getItem('cloudclinic.rememberedLogin') || '{}') as Partial<LoginCredentials>
  } catch {
    return {}
  }
})()

const loginForm = reactive<LoginCredentials>({
  loginType: remembered.loginType || 'STAFF',
  account: remembered.account || '',
  password: '',
  captcha: '',
  captchaId: '',
  remember: true,
  tenantId: remembered.tenantId || 'default',
})
const captchaText = ref('')
const captchaLoading = ref(false)
const registerVisible = ref(false)
const registerSubmitting = ref(false)
const registerForm = reactive({
  realName: '',
  phone: '',
  password: '',
  gender: 'FEMALE',
  birthDate: '',
  idDocumentNo: '',
  address: '',
  emergencyContactName: '',
  emergencyContactPhone: '',
})

const tenants = [
  { id: 'default', name: '云诊疗总院' },
  { id: 'EAST', name: '东院区' },
  { id: 'WEST', name: '西院区' },
]

async function refreshCaptcha() {
  captchaLoading.value = true
  try {
    const result = await apiRequest<{ captchaId: string; imageText: string }>({
      method: 'get',
      url: apiPaths.captcha,
      skipAuth: true,
      skipAuthRefresh: true,
    })
    loginForm.captchaId = result.captchaId
    captchaText.value = result.imageText
    loginForm.captcha = ''
  } catch (error) {
    captchaText.value = '刷新'
    ElMessage.error(error instanceof Error ? error.message : '验证码加载失败')
  } finally {
    captchaLoading.value = false
  }
}

async function submitLogin() {
  if (!loginForm.account || !loginForm.password || !loginForm.captcha || !loginForm.captchaId) {
    ElMessage.warning('请填写账号、密码和验证码')
    return
  }
  try {
    await auth.login(loginForm)
    if (loginForm.remember) {
      localStorage.setItem('cloudclinic.rememberedLogin', JSON.stringify({
        loginType: loginForm.loginType,
        account: loginForm.account,
        tenantId: loginForm.tenantId,
      }))
    } else {
      localStorage.removeItem('cloudclinic.rememberedLogin')
    }
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : auth.nextLanding()
    router.push(redirect)
  } catch {
    ElMessage.error(auth.error || '登录失败，请核对账号信息')
    await refreshCaptcha()
  }
}

async function submitPatientRegister() {
  if (!registerForm.realName || !registerForm.phone || !registerForm.password) {
    ElMessage.warning('请填写姓名、手机号和密码')
    return
  }
  registerSubmitting.value = true
  try {
    const result = await apiRequest<Record<string, unknown>>({
      method: 'post',
      url: apiPaths.patientRegister,
      skipAuth: true,
      data: {
        realName: registerForm.realName,
        phone: registerForm.phone,
        password: registerForm.password,
        gender: registerForm.gender,
        birthDate: registerForm.birthDate || undefined,
        idDocumentType: registerForm.idDocumentNo ? 'ID_CARD' : undefined,
        idDocumentNo: registerForm.idDocumentNo || undefined,
        address: registerForm.address || undefined,
        emergencyContactName: registerForm.emergencyContactName || undefined,
        emergencyContactPhone: registerForm.emergencyContactPhone || undefined,
      },
    })
    loginForm.loginType = 'PATIENT'
    loginForm.account = registerForm.phone
    loginForm.password = registerForm.password
    registerVisible.value = false
    ElMessage.success(`患者建档并绑定账号完成：${String(result.patientId || result.id || registerForm.phone)}`)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '患者建档失败')
  } finally {
    registerSubmitting.value = false
  }
}

onMounted(() => {
  refreshCaptcha()
})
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
            <button type="button" class="captcha-box" :disabled="captchaLoading" aria-label="刷新验证码" @click="refreshCaptcha">
              {{ captchaLoading ? '...' : captchaText || '刷新' }}
            </button>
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
        <button type="button" class="patient-register-link" @click="registerVisible = !registerVisible">
          新患者建档
        </button>
        <Transition name="page-slide">
          <section v-if="registerVisible" class="register-mini-panel">
            <el-form label-position="top" @submit.prevent>
              <div class="mini-form-grid">
                <el-form-item label="姓名">
                  <el-input v-model="registerForm.realName" placeholder="患者真实姓名" />
                </el-form-item>
                <el-form-item label="手机号">
                  <el-input v-model="registerForm.phone" placeholder="用于患者登录" />
                </el-form-item>
                <el-form-item label="密码">
                  <el-input v-model="registerForm.password" type="password" show-password placeholder="用于患者登录" />
                </el-form-item>
                <el-form-item label="性别">
                  <el-select v-model="registerForm.gender" class="full-select">
                    <el-option label="女" value="FEMALE" />
                    <el-option label="男" value="MALE" />
                    <el-option label="未知" value="UNKNOWN" />
                  </el-select>
                </el-form-item>
                <el-form-item label="出生日期">
                  <el-date-picker v-model="registerForm.birthDate" type="date" value-format="YYYY-MM-DD" class="full-select" />
                </el-form-item>
              </div>
              <el-form-item label="证件号">
                <el-input v-model="registerForm.idDocumentNo" placeholder="可选" />
              </el-form-item>
              <el-form-item label="地址">
                <el-input v-model="registerForm.address" placeholder="可选" />
              </el-form-item>
              <div class="mini-form-grid">
                <el-form-item label="紧急联系人">
                  <el-input v-model="registerForm.emergencyContactName" placeholder="可选" />
                </el-form-item>
                <el-form-item label="联系人电话">
                  <el-input v-model="registerForm.emergencyContactPhone" placeholder="可选" />
                </el-form-item>
              </div>
              <el-button class="login-submit" :loading="registerSubmitting" :disabled="registerSubmitting" @click="submitPatientRegister">
                提交建档
              </el-button>
            </el-form>
          </section>
        </Transition>
      </el-form>
    </section>
  </main>
</template>
