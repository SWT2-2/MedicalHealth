<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowLeft, ArrowRight, FirstAidKit, User } from '@element-plus/icons-vue'
import { patientJourneyApi } from '@/api/modules'
import type { PatientRegisterResponse } from '@/api/types'

const router = useRouter()
const loading = ref(false)
const registerResult = ref<PatientRegisterResponse>()
const form = reactive({
  realName: '陈晓',
  phone: '13800000000',
  gender: 'UNKNOWN',
  birthDate: '1990-01-01',
  idDocumentType: 'ID_CARD',
  idDocumentNo: `ID${Date.now()}`,
  address: '智慧门诊演示地址',
  emergencyContactName: '陈家属',
  emergencyContactPhone: '13900000000',
})

async function submit() {
  loading.value = true
  try {
    registerResult.value = await patientJourneyApi.register(form)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <main class="login-shell">
    <section class="register-panel">
      <div class="brand-block">
        <el-icon><FirstAidKit /></el-icon>
        <div>
          <h1>患者注册</h1>
          <p>填写基础信息后进入 AI 预问诊和挂号流程</p>
        </div>
      </div>

      <el-form label-position="top" class="login-form" @submit.prevent="submit">
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="姓名">
              <el-input v-model="form.realName" :prefix-icon="User" data-testid="register-real-name" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="手机号">
              <el-input v-model="form.phone" data-testid="register-phone" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="性别">
              <el-select v-model="form.gender">
                <el-option label="未知" value="UNKNOWN" />
                <el-option label="男" value="MALE" />
                <el-option label="女" value="FEMALE" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="出生日期">
              <el-date-picker v-model="form.birthDate" value-format="YYYY-MM-DD" type="date" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="证件号">
          <el-input v-model="form.idDocumentNo" data-testid="register-id-document-no" />
        </el-form-item>
        <el-form-item label="地址">
          <el-input v-model="form.address" />
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="紧急联系人">
              <el-input v-model="form.emergencyContactName" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="联系人电话">
              <el-input v-model="form.emergencyContactPhone" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-alert
          v-if="registerResult"
          class="mb-12"
          type="success"
          :closable="false"
          :title="`patientId ${registerResult.patientId || '-'}`"
          description="注册已提交。账号绑定完成后可使用患者登录进入患者端。"
        />
        <div class="form-actions">
          <el-button :icon="ArrowLeft" @click="router.push('/login')">返回登录</el-button>
          <el-button
            v-if="registerResult"
            :icon="ArrowRight"
            type="primary"
            @click="router.push('/login')"
          >
            去登录
          </el-button>
          <el-button v-else :icon="ArrowRight" type="primary" native-type="submit" :loading="loading">提交注册</el-button>
        </div>
      </el-form>
    </section>
  </main>
</template>
