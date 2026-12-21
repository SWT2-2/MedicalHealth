<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { Location, Lock, Phone, Refresh, UserFilled } from "@element-plus/icons-vue";
import { authApi, patientApi } from "../api/services";
import { roleOptions } from "../config/menu";
import { useAuthStore } from "../stores/auth";
import { useWorkflowStore } from "../stores/workflow";
import type { CaptchaChallenge, PatientDraft, RoleCode } from "../types";
import { demoResidentIdCard, isValidResidentIdCard, normalizeResidentIdCard } from "../utils/idCard";

const router = useRouter();
const route = useRoute();
const auth = useAuthStore();
const workflow = useWorkflowStore();

const remembered = (() => {
  try {
    return JSON.parse(localStorage.getItem("cloudclinic.rememberedLogin") || "{}") as Partial<{
      account: string;
      loginScope: "PATIENT" | "STAFF";
      staffRole: RoleCode;
      tenantId: string;
    }>;
  } catch {
    return {};
  }
})();

const loginScope = ref<"PATIENT" | "STAFF">(remembered.loginScope || "PATIENT");
const staffRole = ref<RoleCode>(remembered.staffRole || "DOCTOR");
const patientMode = ref<"register" | "login">("register");
const programmaticModeSwitch = ref(false);
const loading = ref(false);
const captchaLoading = ref(false);
const captcha = reactive<CaptchaChallenge>({ captchaId: "", imageDataUri: "", expiresInSeconds: 0 });
const loginForm = reactive({
  account: remembered.account || "",
  password: "",
  tenantId: remembered.tenantId || "default",
  remember: true,
  captcha: ""
});
const registerPassword = ref("");
const legacyDemoIdCard = "110101199001010007";
const initialRegisterIdCard = workflow.patient.idDocumentNo && workflow.patient.idDocumentNo !== legacyDemoIdCard && isValidResidentIdCard(workflow.patient.idDocumentNo)
  ? workflow.patient.idDocumentNo
  : demoResidentIdCard(workflow.patient.phone);
const registerForm = reactive<PatientDraft>({
  ...workflow.patient,
  realName: "",
  phone: "",
  idDocumentNo: "",
  address: "",
  idDocumentType: workflow.patient.idDocumentType || "ID_CARD"
});

const staffRoleOptions = computed(() => roleOptions.filter((item) => item.code !== "PATIENT"));
const currentStaffRole = computed(() => staffRoleOptions.value.find((item) => item.code === staffRole.value) || staffRoleOptions.value[0]);
const currentAuthStage = computed(() => {
  if (loginScope.value === "PATIENT") return patientMode.value === "register" ? "patient-register" : "patient-login";
  return "staff-login";
});
const currentSubmitText = computed(() => {
  if (loginScope.value === "PATIENT") return patientMode.value === "register" ? "提交注册" : "登录并进入患者端";
  return "登录并进入控制台";
});
const MOBILE_PHONE_PATTERN = /^1[3-9]\d{9}$/;

function defaultStaffAccount(role: RoleCode) {
  return roleOptions.find((item) => item.code === role)?.username || "";
}

function applyStaffRoleAccount() {
  if (loginScope.value !== "STAFF") return;
  loginForm.account = defaultStaffAccount(staffRole.value);
  loginForm.password = "";
  loginForm.captcha = "";
}

async function refreshCaptcha() {
  captchaLoading.value = true;
  try {
    const result = await authApi.captcha();
    captcha.captchaId = result.captchaId;
    captcha.imageDataUri = result.imageDataUri;
    captcha.expiresInSeconds = result.expiresInSeconds;
    loginForm.captcha = "";
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : "验证码加载失败");
  } finally {
    captchaLoading.value = false;
  }
}

function syncRegisterDraft() {
  workflow.patient = { ...workflow.patient, ...registerForm, phone: registerForm.phone || workflow.patient.phone, idDocumentType: registerForm.idDocumentType, idDocumentNo: registerForm.idDocumentNo };
}

function validateResidentIdCard() {
  if (registerForm.idDocumentType !== "ID_CARD") throw new Error("当前阶段仅支持居民身份证注册");
  if (!isValidResidentIdCard(registerForm.idDocumentNo)) throw new Error("请输入有效的居民身份证号");
  registerForm.idDocumentNo = normalizeResidentIdCard(registerForm.idDocumentNo);
}

function validatePatientPhone(phone: string) {
  if (!MOBILE_PHONE_PATTERN.test(phone.trim())) throw new Error("请输入有效的患者手机号");
}

function fillDemoResidentIdCard() {
  registerForm.idDocumentNo = demoResidentIdCard(`${registerForm.phone || ""}-${Date.now()}-${Math.random()}`);
}


function persistRememberedLogin() {
  if (!loginForm.remember) {
    localStorage.removeItem("cloudclinic.rememberedLogin");
    return;
  }
  localStorage.setItem("cloudclinic.rememberedLogin", JSON.stringify({ account: loginForm.account, loginScope: loginScope.value, staffRole: staffRole.value, tenantId: loginForm.tenantId }));
}

async function submitPatientLogin() {
  if (!loginForm.account.trim()) throw new Error("请输入患者手机号");
  validatePatientPhone(loginForm.account);
  if (!loginForm.password.trim()) throw new Error("请输入密码");
  if (!captcha.captchaId || !loginForm.captcha.trim()) throw new Error("请填写验证码");
  await auth.login("PATIENT", loginForm.account.trim(), loginForm.password, captcha.captchaId, loginForm.captcha);
}

async function submitPatientRegister() {
  if (!registerForm.realName.trim()) throw new Error("请输入患者姓名");
  if (!registerForm.phone.trim()) throw new Error("请输入患者手机号");
  validatePatientPhone(registerForm.phone);
  if (!registerPassword.value.trim()) throw new Error("请输入密码");
  if (!registerForm.birthDate) throw new Error("请选择出生日期");
  if (!captcha.captchaId || !loginForm.captcha.trim()) throw new Error("请填写验证码");
  validateResidentIdCard();
  syncRegisterDraft();
  await patientApi.register(workflow.patient, registerPassword.value, captcha.captchaId, loginForm.captcha.trim());
  loginForm.account = registerForm.phone.trim();
  loginForm.password = registerPassword.value;
  loginForm.captcha = "";
  programmaticModeSwitch.value = true;
  patientMode.value = "login";
  await refreshCaptcha();
  ElMessage.success("注册成功，请输入验证码完成登录");
  return;
}

async function submitStaffLogin() {
  if (!loginForm.account.trim()) throw new Error("请输入账号");
  if (!loginForm.password.trim()) throw new Error("请输入密码");
  if (!captcha.captchaId || !loginForm.captcha.trim()) throw new Error("请填写验证码");
  await auth.login(staffRole.value, loginForm.account.trim(), loginForm.password, captcha.captchaId, loginForm.captcha);
}

async function submitLogin() {
  loading.value = true;
  try {
    if (loginScope.value === "PATIENT") {
      if (patientMode.value === "register") {
        await submitPatientRegister();
        return;
      }
      await submitPatientLogin();
      persistRememberedLogin();
      workflow.syncPatientSession(auth.token);
      await workflow.loadPatientProfile(auth.token).catch(() => { workflow.patientToken = auth.token; });
      await workflow.refreshPatientDashboard();
      await router.push("/app/patient-portal");
      return;
    }

    await submitStaffLogin();
    persistRememberedLogin();
    workflow.resetPatient();
    const redirect = typeof route.query.redirect === "string" && auth.canAccessPath(route.query.redirect)
      ? route.query.redirect
      : auth.nextLanding();
    await router.push(redirect);
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || "登录失败，请检查账号、密码和验证码");
    await refreshCaptcha();
  } finally {
    loading.value = false;
  }
}

watch(staffRole, () => {
  applyStaffRoleAccount();
});

watch(loginScope, (scope) => {
  if (scope === "STAFF") {
    applyStaffRoleAccount();
  } else {
    loginForm.account = remembered.loginScope === "PATIENT" && remembered.account ? remembered.account : "";
    loginForm.password = "";
    loginForm.captcha = "";
  }
});

watch(patientMode, (mode) => {
  if (programmaticModeSwitch.value) {
    programmaticModeSwitch.value = false;
    return;
  }
  if (loginScope.value !== "PATIENT" || mode !== "login") return;
  if (remembered.loginScope === "PATIENT" && remembered.account) {
    loginForm.account = remembered.account;
  } else if (!MOBILE_PHONE_PATTERN.test(loginForm.account.trim())) {
    loginForm.account = "";
  }
  loginForm.password = "";
  loginForm.captcha = "";
});

onMounted(() => {
  if (loginScope.value === "STAFF" && !loginForm.account) applyStaffRoleAccount();
  refreshCaptcha();
});
</script>

<template>
  <main class="login-shell">
    <div class="floating-role-switcher" aria-label="入口类型">
      <span class="role-switcher-label">入口类型</span>
      <el-radio-group v-model="loginScope" class="segmented-control role-segmented">
        <el-radio-button value="PATIENT">患者</el-radio-button>
        <el-radio-button value="STAFF">工作人员</el-radio-button>
      </el-radio-group>
    </div>

    <section class="morph-container" :class="{ 'is-mobile-mockup': loginScope === 'PATIENT', 'is-pc-terminal': loginScope === 'STAFF' }">
      <!-- iPhone 硬件外壳 -->
      <div class="phone-frame">
        <div class="phone-screen">
          <div class="dynamic-island" aria-hidden="true"></div>
          <!-- 屏幕内容（滚动区） -->
          <div class="phone-scroll">
            <div class="phone-content">
              <div class="pc-brand-panel">
                <div class="brand-kicker">CloudClinic OS</div>
                <h1>门诊全流程工作台</h1>
                <p class="brand-copy">以身份安全为入口，串联挂号、问诊、医技、开方与结算，让每一次诊疗都有迹可循。</p>
                <div class="flow-diagram" aria-hidden="true">
                  <div class="flow-track"></div>
                  <ol class="flow-steps">
                    <li><span class="flow-node"></span><span class="flow-label">挂号</span></li>
                    <li><span class="flow-node"></span><span class="flow-label">问诊</span></li>
                    <li><span class="flow-node is-active"></span><span class="flow-label">医技</span></li>
                    <li><span class="flow-node"></span><span class="flow-label">开方</span></li>
                    <li><span class="flow-node"></span><span class="flow-label">结算</span></li>
                  </ol>
                </div>
                <div class="brand-signature">
                  <span class="signature-rule"></span>
                  <span class="signature-text">以身份为入口 · 以流程为骨架</span>
                </div>
                <div class="staff-status-strip">
                  <span class="secure-dot"></span>
                  <span class="status-strip-text">身份 · 权限 · 审计 · 留痕</span>
                </div>
              </div>

              <div class="form-panel">
                <header class="form-panel-head">
                  <div v-if="loginScope === 'STAFF'" class="staff-secure-mark">
                    <span class="secure-dot"></span>
                    <span>安全认证 · 权限隔离 · 审计留痕</span>
                  </div>
                  <h2>{{ loginScope === 'PATIENT' ? (patientMode === 'register' ? '创建患者账户' : '欢迎回来') : '工作人员登录' }}</h2>
                  <p class="muted">{{ loginScope === 'PATIENT' ? (patientMode === 'register' ? '居民身份证注册 · 注册后登录患者端' : '使用注册手机号与密码登录患者端') : '统一身份认证 · 进入门诊工作台' }}</p>
                </header>
                <el-alert v-if="route.query.reason === 'expired'" type="warning" :closable="false" show-icon title="登录已失效，请重新登录" />

                <el-form class="login-form" label-position="top" @submit.prevent>
                  <el-form-item v-if="loginScope === 'PATIENT'" label="患者模式" class="mode-segment-item">
                    <el-radio-group v-model="patientMode" class="segmented-control segmented-control-mode">
                      <el-radio-button value="register">快速注册</el-radio-button>
                      <el-radio-button value="login">登录</el-radio-button>
                    </el-radio-group>
                  </el-form-item>

                  <div class="login-options">
                    <div class="remember-switch">
                      <el-switch v-model="loginForm.remember" inline-prompt active-text="开" inactive-text="关" />
                      <span>记住登录</span>
                    </div>
                    <span class="login-tenant-chip"><el-icon><Refresh /></el-icon> {{ loginScope === 'PATIENT' ? '患者端' : currentStaffRole?.label }}</span>
                  </div>

                  <div class="form-stage">
                    <transition name="fade-slide" mode="out-in">
                      <section v-if="currentAuthStage === 'patient-login'" key="patient-login" class="stage-pane">
                        <div class="field-card">
                          <el-form-item label="手机号">
                            <el-input v-model="loginForm.account" :prefix-icon="Phone" placeholder="请输入患者手机号" autocomplete="username" />
                          </el-form-item>
                          <el-form-item label="密码">
                            <el-input v-model="loginForm.password" :prefix-icon="Lock" type="password" show-password placeholder="请输入密码" autocomplete="current-password" />
                          </el-form-item>
                          <el-form-item label="验证码">
                            <div class="captcha-row">
                              <el-input v-model="loginForm.captcha" placeholder="请输入验证码" />
                                <button type="button" class="captcha-box" :disabled="captchaLoading" title="点击刷新验证码" aria-label="刷新验证码" @click="refreshCaptcha">
                                  <img v-if="captcha.imageDataUri" class="captcha-image" :src="captcha.imageDataUri" alt="验证码" />
                                </button>
                            </div>
                          </el-form-item>
                        </div>
                      </section>

                      <section v-else-if="currentAuthStage === 'patient-register'" key="patient-register" class="stage-pane">
                        <div class="register-card">
                          <div class="field-group">
                            <div class="field-group-label">基本信息</div>
                            <div class="mini-form-grid">
                              <el-form-item label="姓名"><el-input v-model="registerForm.realName" placeholder="患者真实姓名" /></el-form-item>
                              <el-form-item label="手机号"><el-input v-model="registerForm.phone" placeholder="用于患者登录" /></el-form-item>
                              <el-form-item label="密码"><el-input v-model="registerPassword" type="password" show-password placeholder="用于患者登录" /></el-form-item>
                              <el-form-item label="性别">
                                <el-select v-model="registerForm.gender" class="full-width" popper-class="clinselect-popper"><el-option label="女" value="FEMALE" /><el-option label="男" value="MALE" /><el-option label="未知" value="UNKNOWN" /></el-select>
                              </el-form-item>
                              <el-form-item label="出生日期"><el-date-picker v-model="registerForm.birthDate" type="date" value-format="YYYY-MM-DD" class="full-width" /></el-form-item>
                              <el-form-item label="证件类型">
                                <el-select v-model="registerForm.idDocumentType" class="full-width" popper-class="clinselect-popper"><el-option label="居民身份证" value="ID_CARD" /><el-option label="护照（暂不开放）" value="PASSPORT" disabled /><el-option label="其他证件（暂不开放）" value="OTHER" disabled /></el-select>
                              </el-form-item>
                            </div>
                          </div>
                          <div class="field-group">
                            <div class="field-group-label">身份信息</div>
                            <el-form-item label="居民身份证号">
                              <div class="id-card-row">
                                <el-input v-model="registerForm.idDocumentNo" placeholder="18位身份证号" />
                                <el-button class="demo-button" @click="fillDemoResidentIdCard">生成合法示例</el-button>
                              </div>
                            </el-form-item>
                            <el-form-item label="地址"><el-input v-model="registerForm.address" placeholder="可选" :prefix-icon="Location" /></el-form-item>
                          </div>
                          <div class="field-group">
                            <div class="field-group-label">安全验证</div>
                            <el-form-item label="验证码">
                              <div class="captcha-row">
                                <el-input v-model="loginForm.captcha" placeholder="请输入验证码" />
                                <button type="button" class="captcha-box" :disabled="captchaLoading" aria-label="刷新验证码" @click="refreshCaptcha">
                                  <img v-if="captcha.imageDataUri" class="captcha-image" :src="captcha.imageDataUri" alt="验证码" />
                                  </button>
                              </div>
                            </el-form-item>
                          </div>
                        </div>
                      </section>

                      <section v-else key="staff-login" class="stage-pane">
                        <div class="field-card">
                          <el-form-item label="工作角色">
                            <el-select v-model="staffRole" class="full-width" popper-class="clinselect-popper">
                              <el-option v-for="item in staffRoleOptions" :key="item.code" :label="item.label" :value="item.code" />
                            </el-select>
                          </el-form-item>
                          <el-form-item label="用户名/邮箱">
                            <el-input v-model="loginForm.account" :prefix-icon="UserFilled" :placeholder="`请输入${currentStaffRole?.label || '账号'}`" autocomplete="username" />
                          </el-form-item>
                          <el-form-item label="密码">
                            <el-input v-model="loginForm.password" :prefix-icon="Lock" type="password" show-password placeholder="请输入密码" autocomplete="current-password" />
                          </el-form-item>
                          <el-form-item label="验证码">
                            <div class="captcha-row">
                              <el-input v-model="loginForm.captcha" placeholder="请输入验证码" />
                                <button type="button" class="captcha-box" :disabled="captchaLoading" title="点击刷新验证码" aria-label="刷新验证码" @click="refreshCaptcha">
                                  <img v-if="captcha.imageDataUri" class="captcha-image" :src="captcha.imageDataUri" alt="验证码" />
                                </button>
                            </div>
                          </el-form-item>
                        </div>
                      </section>
                    </transition>
                  </div>

                  <el-button type="primary" size="large" class="login-submit" :loading="loading" :disabled="loading" @click="submitLogin">
                    {{ currentSubmitText }}
                  </el-button>
                </el-form>
              </div>
            </div>
          </div>
          <div class="home-indicator" aria-hidden="true"></div>
        </div>
      </div>
    </section>

    <div class="login-version">东软云医院 · 智慧诊疗平台</div>
  </main>
</template>

<style scoped>
.login-shell {
  position: relative;
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  padding: 20px 20px 40px;
  background:
    linear-gradient(rgba(20, 33, 39, 0.028) 1px, transparent 1px),
    linear-gradient(90deg, rgba(20, 33, 39, 0.028) 1px, transparent 1px),
    linear-gradient(135deg, #f8f8fa 0%, #f1f4f5 44%, #f7f7f8 100%);
  background-size: 42px 42px, 42px 42px, auto;
}

.floating-role-switcher {
  position: absolute;
  top: 24px;
  right: 28px;
  z-index: 20;
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
  gap: 12px;
  min-width: 342px;
  padding: 8px 10px 8px 18px;
  border: 1px solid rgba(255, 255, 255, 0.62);
  border-radius: 99px;
  background: rgba(255, 255, 255, 0.7);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.05);
  backdrop-filter: blur(20px);
  white-space: nowrap;
}

.floating-role-switcher > span {
  flex: 0 0 auto;
  color: #6e6e73;
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
}

.morph-container {
  position: relative;
  box-sizing: border-box;
  background: #ffffff;
  color: #1d1d1f;
  transition: all 0.7s cubic-bezier(0.25, 1, 0.3, 1);
}

.morph-container.is-pc-terminal {
  width: min(920px, calc(100vw - 48px));
  height: 560px;
  display: flex;
  border: 1px solid rgba(0, 0, 0, 0.05);
  border-radius: 28px;
  background: rgba(255, 255, 255, 0.92);
  box-shadow: 0 28px 80px rgba(12, 24, 30, 0.12), 0 2px 0 rgba(255, 255, 255, 0.82) inset;
  overflow: hidden;
}

.is-pc-terminal .phone-frame,
.is-pc-terminal .phone-screen,
.is-pc-terminal .phone-scroll,
.is-pc-terminal .phone-content {
  width: 100%;
  height: 100%;
  min-width: 0;
}

.is-pc-terminal .phone-frame,
.is-pc-terminal .phone-screen,
.is-pc-terminal .phone-scroll {
  display: block;
  border: none;
  border-radius: inherit;
  background: transparent;
  box-shadow: none;
  overflow: hidden;
}

.is-pc-terminal .phone-content {
  display: flex;
  align-items: stretch;
}

.is-pc-terminal .dynamic-island,
.is-pc-terminal .home-indicator {
  display: none;
}

.morph-container.is-mobile-mockup {
  position: relative;
  display: flex;
  flex-direction: column;
  justify-content: flex-start;
  align-items: stretch;
  width: min(430px, calc(100vw - 32px), calc((100vh - 60px) * 0.47669));
  aspect-ratio: 77.6 / 163;
  height: auto;
  border: 12px solid #1d1d1f;
  border-radius: 46px;
  overflow: hidden;
  background:
    linear-gradient(180deg, #ffffff 0%, #fbfbfc 46%, #f5f5f7 100%);
  box-shadow: 0 30px 80px rgba(0, 0, 0, 0.15), 0 10px 24px rgba(0, 0, 0, 0.08);
}

.morph-container.is-mobile-mockup::-webkit-scrollbar {
  display: none;
}

.is-mobile-mockup .phone-frame,
.is-mobile-mockup .phone-screen {
  height: 100%;
  min-height: 0;
}

.morph-container.is-mobile-mockup::before {
  content: "";
  position: absolute;
  top: 22px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 100;
  width: 96px;
  height: 28px;
  border-radius: 14px;
  background: #000000;
  pointer-events: none;
}

.morph-container.is-mobile-mockup::after {
  content: "";
  position: absolute;
  bottom: 18px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 100;
  width: 110px;
  height: 5px;
  border-radius: 100px;
  background: #1d1d1f;
  pointer-events: none;
}

.pc-brand-panel {
  flex: 0 0 40%;
  width: 40%;
  padding: 56px 42px;
  display: flex;
  flex-direction: column;
  justify-content: center;
  overflow: hidden;
  opacity: 1;
  transition: width 0.7s cubic-bezier(0.25, 1, 0.3, 1), flex-basis 0.7s cubic-bezier(0.25, 1, 0.3, 1), opacity 0.35s ease, padding 0.7s cubic-bezier(0.25, 1, 0.3, 1);
}

.is-pc-terminal .pc-brand-panel {
  position: relative;
  isolation: isolate;
  flex: 0 0 40%;
  width: 40%;
  min-height: 100%;
  border-right: 1px solid rgba(0, 0, 0, 0.05);
  background:
    linear-gradient(rgba(18, 38, 43, 0.045) 1px, transparent 1px),
    linear-gradient(90deg, rgba(18, 38, 43, 0.045) 1px, transparent 1px),
    linear-gradient(153deg, #ffffff 0%, #eef6f3 48%, #f8f8fa 100%);
  background-size: 28px 28px, 28px 28px, auto;
}

.is-pc-terminal .pc-brand-panel::before {
  content: "";
  position: absolute;
  inset: 28px;
  z-index: -1;
  border: 1px solid rgba(12, 87, 80, 0.08);
  border-radius: 24px;
  background:
    linear-gradient(120deg, transparent 0 44%, rgba(12, 87, 80, 0.045) 44% 45%, transparent 45% 100%),
    linear-gradient(180deg, rgba(255, 255, 255, 0.62), rgba(255, 255, 255, 0.18));
}

.is-pc-terminal .pc-brand-panel::after {
  content: none;
}

.is-mobile-mockup .pc-brand-panel {
  display: none;
  width: 0;
  flex-basis: 0;
  padding: 0;
  opacity: 0;
  pointer-events: none;
}

.pc-brand-panel h1 {
  margin: 0;
  max-width: 280px;
  color: #1d1d1f;
  font-size: 40px;
  line-height: 1.02;
  font-weight: 700;
  letter-spacing: -0.045em;
}

.brand-kicker {
  width: fit-content;
  margin-bottom: 18px;
  padding: 7px 11px;
  border: 1px solid rgba(12, 87, 80, 0.11);
  border-radius: 99px;
  background: rgba(255, 255, 255, 0.68);
  color: #0c5750;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  box-shadow: 0 8px 20px rgba(12, 87, 80, 0.06);
}

.brand-copy {
  max-width: 260px;
  margin: 16px 0 0;
  color: #667579;
  font-size: 13px;
  line-height: 1.75;
}

.flow-diagram {
  position: relative;
  margin-top: 34px;
  padding: 18px 6px 4px;
}

.flow-track {
  position: absolute;
  left: 16px;
  right: 16px;
  top: 30px;
  height: 1px;
  background: linear-gradient(90deg, rgba(12, 87, 80, 0.04), rgba(12, 87, 80, 0.28) 28%, rgba(12, 87, 80, 0.28) 72%, rgba(12, 87, 80, 0.04));
}

.flow-steps {
  display: flex;
  justify-content: space-between;
  gap: 4px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.flow-steps li {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.flow-node {
  width: 11px;
  height: 11px;
  border-radius: 50%;
  background: #ffffff;
  box-shadow: inset 0 0 0 1.5px rgba(12, 87, 80, 0.34), 0 0 0 5px rgba(255, 255, 255, 0.92);
  transition: box-shadow 220ms ease;
}

.flow-node.is-active {
  background: #0f766e;
  box-shadow: 0 0 0 4px rgba(15, 118, 110, 0.14), 0 0 0 8px rgba(255, 255, 255, 0.92);
}

.flow-label {
  color: #5c6b70;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.04em;
  white-space: nowrap;
}

.brand-signature {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 30px;
}

.signature-rule {
  flex: 1;
  height: 1px;
  background: linear-gradient(90deg, rgba(18, 38, 43, 0.2), rgba(18, 38, 43, 0.02));
}

.signature-text {
  color: #4f5b62;
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.06em;
  white-space: nowrap;
}

.staff-status-strip {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  margin-top: 18px;
  padding: 8px 13px;
  border: 1px solid rgba(12, 87, 80, 0.1);
  border-radius: 99px;
  background: rgba(236, 247, 244, 0.62);
  color: #0c5750;
  font-size: 11px;
  font-weight: 650;
  letter-spacing: 0.04em;
}

.status-strip-text {
  white-space: nowrap;
}

.form-panel {
  position: relative;
  flex: 1 1 60%;
  width: 60%;
  min-width: 0;
  padding: 48px 54px;
  overflow-y: auto;
  transition: width 0.7s cubic-bezier(0.25, 1, 0.3, 1), flex-basis 0.7s cubic-bezier(0.25, 1, 0.3, 1), padding 0.7s cubic-bezier(0.25, 1, 0.3, 1);
  -ms-overflow-style: none;
  scrollbar-width: none;
}

.is-pc-terminal .form-panel {
  flex: 1 1 60%;
  width: 60%;
  height: 100%;
  padding: 32px 54px 34px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.96), rgba(250, 251, 251, 0.96)),
    linear-gradient(90deg, rgba(12, 87, 80, 0.04), transparent 28%);
}

.is-pc-terminal .form-panel-head {
  margin-bottom: 16px;
}

.form-panel::-webkit-scrollbar {
  display: none;
}

.is-mobile-mockup .form-panel {
  display: flex;
  flex-direction: column;
  justify-content: flex-start;
  align-items: stretch;
  width: 100%;
  min-height: 100%;
  padding: 92px 30px 58px;
}

.is-mobile-mockup .phone-scroll {
  height: 100%;
  min-height: 0;
  overflow-x: hidden;
  overflow-y: auto;
  -ms-overflow-style: none;
  scrollbar-width: none;
}

.is-mobile-mockup .phone-scroll::-webkit-scrollbar {
  display: none;
}

.is-mobile-mockup .phone-content {
  display: block;
  min-height: 100%;
}

.phone-sensor {
  display: none;
}

.is-mobile-mockup .phone-sensor {
  display: none;
}

.form-panel h2 {
  margin: 0 0 6px;
  color: #1d1d1f;
  font-size: 24px;
  font-weight: 700;
  letter-spacing: -0.02em;
}

.staff-secure-mark {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
  padding: 7px 10px;
  border: 1px solid rgba(12, 87, 80, 0.1);
  border-radius: 99px;
  background: rgba(236, 247, 244, 0.78);
  color: #0c5750;
  font-size: 12px;
  font-weight: 650;
}

.secure-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #0f766e;
  box-shadow: 0 0 0 4px rgba(15, 118, 110, 0.12);
}

.is-mobile-mockup .form-panel h2 {
  margin: 0 0 10px;
  color: #000000;
  font-size: 26px;
  font-weight: 700;
  letter-spacing: 0.01em;
  line-height: 1.12;
  text-align: left;
}

.form-panel > .muted {
  margin: 0 0 20px;
  color: #86868b;
  font-size: 14px;
  line-height: 1.55;
}

.is-mobile-mockup .form-panel > .muted {
  margin-bottom: 18px;
  color: #77777c;
  font-size: 13px;
  line-height: 1.55;
}

.login-form,
.stage-pane {
  display: grid;
  gap: 20px;
}

.is-pc-terminal .login-form {
  gap: 13px;
}

.is-pc-terminal .stage-pane {
  gap: 12px;
}

.is-mobile-mockup .login-form {
  gap: 14px;
}

.is-mobile-mockup .stage-pane {
  gap: 14px;
}

.form-stage {
  min-height: 0;
}

.is-pc-terminal .form-stage {
  min-height: 0;
}

.captcha-row,
.id-card-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 132px;
  gap: 12px;
  align-items: center;
}

.is-mobile-mockup .captcha-row {
  grid-template-columns: minmax(0, 1fr) 118px;
  width: 100%;
}

.is-mobile-mockup .id-card-row {
  grid-template-columns: 1fr;
  width: 100%;
}

.is-mobile-mockup .id-card-row :deep(.el-input),
.is-mobile-mockup .id-card-row :deep(.el-input__wrapper),
.is-mobile-mockup .id-card-row .demo-button {
  width: 100%;
}

.captcha-box,
.demo-button {
  height: 44px;
  border: none;
  border-radius: 12px;
  background: rgba(0, 122, 255, 0.08);
  color: #007aff;
  font-weight: 500;
  transition: background-color 160ms ease, transform 160ms ease;
}

.is-mobile-mockup .captcha-box,
.is-mobile-mockup .demo-button {
  border-radius: 18px;
  background: #f2f2f7;
  color: #0a84ff;
  box-shadow: inset 0 0 0 0.5px rgba(0, 0, 0, 0.04);
}

.is-mobile-mockup .captcha-box:hover,
.is-mobile-mockup .demo-button:hover {
  background: #ececf1;
  transform: none;
}

.captcha-box {
  position: relative;
  padding: 0;
  overflow: hidden;
  cursor: pointer;
}

.captcha-box:hover,
.demo-button:hover {
  background: rgba(0, 122, 255, 0.15);
  transform: translateY(-1px);
}

.captcha-image {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: contain;
  opacity: 1;
}



.login-options {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 14px;
  padding: 2px 0 4px;
  color: #60707c;
}

.is-pc-terminal .login-options {
  padding: 0;
  margin-bottom: 0;
}

.is-pc-terminal .login-tenant-chip {
  padding: 8px 11px;
  border: 1px solid rgba(0, 0, 0, 0.035);
  border-radius: 99px;
  background: rgba(245, 245, 247, 0.9);
  color: #4f5b62;
  font-size: 13px;
  line-height: 1;
  box-shadow: 0 1px 0 rgba(255, 255, 255, 0.85) inset;
}

.is-mobile-mockup .login-options {
  margin: 0;
  padding: 0;
  color: #707078;
  font-size: 13px;
}

.login-tenant-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: #6e6e73;
}

.remember-switch {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  color: inherit;
  font-size: 13px;
  line-height: 1;
}

.login-submit {
  width: 100%;
  min-height: 48px;
  border: none;
  border-radius: 99px;
  background: #1d1d1f;
  color: #ffffff;
  font-weight: 500;
  box-shadow: 0 16px 32px rgba(0, 0, 0, 0.16);
  transition: transform 140ms ease, box-shadow 160ms ease, background-color 160ms ease;
}

.is-pc-terminal .login-submit {
  min-height: 50px;
  background: linear-gradient(180deg, #1e2425 0%, #0f1112 100%);
  box-shadow: 0 18px 32px rgba(15, 17, 18, 0.2), 0 1px 0 rgba(255, 255, 255, 0.15) inset;
}

.is-mobile-mockup .login-submit {
  min-height: 50px;
  margin-top: 2px;
  border-radius: 26px;
  background: #111111;
  font-size: 15px;
  font-weight: 700;
  box-shadow: 0 12px 26px rgba(0, 0, 0, 0.18);
}

.login-submit:hover,
.login-submit:focus-visible {
  background: #111113;
}

.login-submit:active {
  transform: scale(0.98);
  box-shadow: 0 8px 18px rgba(0, 0, 0, 0.14);
}

.floating-role-switcher :deep(.el-radio-group.segmented-control),
.form-panel :deep(.el-radio-group.segmented-control) {
  display: flex;
  gap: 4px;
  width: 100%;
  padding: 4px;
  border-radius: 99px;
  background: #f1f1f3;
}

.floating-role-switcher :deep(.role-segmented) {
  width: 232px;
  flex: 0 0 232px;
}

.floating-role-switcher :deep(.segmented-control .el-radio-button),
.form-panel :deep(.segmented-control .el-radio-button) {
  flex: 1 1 0;
}

.floating-role-switcher :deep(.segmented-control .el-radio-button__inner),
.form-panel :deep(.segmented-control .el-radio-button__inner) {
  width: 100%;
  border: none;
  border-radius: 99px;
  background: transparent;
  color: #86868b;
  box-shadow: none;
  font-weight: 500;
  transition: transform 200ms cubic-bezier(0.25, 0.8, 0.25, 1), background-color 200ms cubic-bezier(0.25, 0.8, 0.25, 1), color 200ms cubic-bezier(0.25, 0.8, 0.25, 1), box-shadow 200ms cubic-bezier(0.25, 0.8, 0.25, 1);
}

.floating-role-switcher :deep(.segmented-control .el-radio-button__original-radio:checked + .el-radio-button__inner),
.form-panel :deep(.segmented-control .el-radio-button__original-radio:checked + .el-radio-button__inner) {
  background: #ffffff;
  color: #1d1d1f;
  font-weight: 600;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.06);
}

.form-panel :deep(.el-form-item) {
  margin-bottom: 20px;
}

.form-panel :deep(.el-form-item__label) {
  margin-bottom: 6px;
  padding-bottom: 0;
  color: #6e6e73;
  font-size: 13px;
  font-weight: 500;
  line-height: 1.35;
}

.form-panel :deep(.el-input__wrapper),
.form-panel :deep(.el-select__wrapper),
.form-panel :deep(.el-textarea__inner),
.form-panel :deep(.el-date-editor.el-input__wrapper) {
  height: 44px;
  min-height: 44px;
  padding: 0 12px;
  border: none;
  border-radius: 12px;
  background: #f5f5f7;
  box-shadow: inset 0 1px 2px rgba(0, 0, 0, 0.035), inset 0 0 0 1px rgba(0, 0, 0, 0.025) !important;
  transition: all 0.2s cubic-bezier(0.25, 0.8, 0.25, 1);
}

.form-panel :deep(.el-date-editor.el-input),
.form-panel :deep(.el-date-editor.el-input__inner) {
  width: 100%;
}

.is-mobile-mockup .form-panel :deep(.el-radio-group.segmented-control) {
  height: 32px;
  padding: 2px;
  border-radius: 9px;
  background: #e3e3e8;
}

.is-mobile-mockup .form-panel :deep(.segmented-control .el-radio-button__inner) {
  min-height: 26px;
  padding: 4px 10px;
  border-radius: 7px;
  color: #3a3a3c;
  font-size: 12px;
  line-height: 18px;
}

.is-mobile-mockup .form-panel :deep(.segmented-control .el-radio-button__original-radio:checked + .el-radio-button__inner) {
  background: #ffffff;
  box-shadow: 0 3px 8px rgba(0, 0, 0, 0.12) !important;
}

.is-mobile-mockup .form-panel :deep(.el-input__wrapper),
.is-mobile-mockup .form-panel :deep(.el-select__wrapper),
.is-mobile-mockup .form-panel :deep(.el-textarea__inner),
.is-mobile-mockup .form-panel :deep(.el-date-editor.el-input__wrapper) {
  height: 48px;
  min-height: 48px;
  padding: 0 16px;
  border: none;
  border-radius: 14px;
  background: #f2f2f7;
  box-shadow: inset 0 1px 1px rgba(0, 0, 0, 0.025), inset 0 0 0 0.5px rgba(0, 0, 0, 0.035) !important;
}

.is-mobile-mockup .form-panel :deep(.el-input__inner),
.is-mobile-mockup .form-panel :deep(.el-select__selected-item),
.is-mobile-mockup .form-panel :deep(.el-range-input) {
  font-size: 15px;
  font-weight: 450;
}

.is-mobile-mockup .form-panel :deep(.el-input__wrapper:hover),
.is-mobile-mockup .form-panel :deep(.el-select__wrapper:hover),
.is-mobile-mockup .form-panel :deep(.el-textarea__inner:hover),
.is-mobile-mockup .form-panel :deep(.el-date-editor.el-input__wrapper:hover),
.is-mobile-mockup .form-panel :deep(.el-form-item:focus-within .el-input__wrapper),
.is-mobile-mockup .form-panel :deep(.el-form-item:focus-within .el-select__wrapper),
.is-mobile-mockup .form-panel :deep(.el-form-item:focus-within .el-range-editor.el-input__wrapper),
.is-mobile-mockup .form-panel :deep(.el-form-item:focus-within .el-textarea__inner) {
  background: #eeeef3;
  box-shadow: none !important;
}

.is-mobile-mockup .form-panel :deep(.el-form-item) {
  margin-bottom: 12px;
}

.is-mobile-mockup .form-panel :deep(.el-form-item__label) {
  margin-bottom: 6px;
  color: #6f6f76;
  font-size: 12px;
  font-weight: 600;
}

.form-panel :deep(.el-input__wrapper:hover),
.form-panel :deep(.el-select__wrapper:hover),
.form-panel :deep(.el-textarea__inner:hover),
.form-panel :deep(.el-date-editor.el-input__wrapper:hover) {
  background: #f1f1f4;
}

.form-panel :deep(.el-form-item:focus-within .el-input__wrapper),
.form-panel :deep(.el-form-item:focus-within .el-select__wrapper),
.form-panel :deep(.el-form-item:focus-within .el-range-editor.el-input__wrapper),
.form-panel :deep(.el-form-item:focus-within .el-textarea__inner) {
  background: #ffffff;
  box-shadow: 0 0 0 2px #1d1d1f inset, 0 4px 12px rgba(0, 0, 0, 0.05) !important;
}

.is-mobile-mockup .form-panel :deep(.el-input__wrapper:hover),
.is-mobile-mockup .form-panel :deep(.el-select__wrapper:hover),
.is-mobile-mockup .form-panel :deep(.el-textarea__inner:hover),
.is-mobile-mockup .form-panel :deep(.el-date-editor.el-input__wrapper:hover),
.is-mobile-mockup .form-panel :deep(.el-form-item:focus-within .el-input__wrapper),
.is-mobile-mockup .form-panel :deep(.el-form-item:focus-within .el-select__wrapper),
.is-mobile-mockup .form-panel :deep(.el-form-item:focus-within .el-range-editor.el-input__wrapper),
.is-mobile-mockup .form-panel :deep(.el-form-item:focus-within .el-textarea__inner) {
  background: #eeeef3;
  box-shadow: none !important;
}

.form-panel :deep(.el-input__inner),
.form-panel :deep(.el-select__selected-item),
.form-panel :deep(.el-range-input) {
  color: #1d1d1f;
}

.form-panel :deep(.el-select__caret) {
  color: #0c5750;
  font-size: 15px;
}

.register-mini-panel {
  display: grid;
  gap: 14px;
  padding: 18px;
  border: 1px solid rgba(0, 0, 0, 0.04);
  border-radius: 18px;
  background: linear-gradient(180deg, #fcfcfd 0%, #f7f8fa 100%);
}

.is-pc-terminal .field-card {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 13px 14px;
  padding: 17px 18px;
  border: 1px solid rgba(12, 87, 80, 0.06);
  border-radius: 24px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.78), rgba(247, 249, 249, 0.88)),
    #f7f7f9;
  box-shadow: 0 20px 38px rgba(20, 33, 39, 0.065), inset 0 1px 0 rgba(255, 255, 255, 0.9);
}

.is-pc-terminal .field-card :deep(.el-form-item:first-child),
.is-pc-terminal .field-card :deep(.el-form-item:last-child) {
  grid-column: 1 / -1;
}

.is-pc-terminal .field-card :deep(.el-form-item) {
  margin-bottom: 0;
}

.is-pc-terminal .captcha-row {
  grid-template-columns: minmax(0, 1fr) 126px;
  gap: 10px;
}

.is-mobile-mockup .register-mini-panel {
  padding: 14px;
  border: none;
  border-radius: 24px;
  background: rgba(255, 255, 255, 0.82);
  box-shadow: 0 22px 54px rgba(0, 0, 0, 0.09), inset 0 0 0 0.5px rgba(255, 255, 255, 0.76);
}

.is-mobile-mockup .field-card,
.is-mobile-mockup .register-card {
  display: grid;
  gap: 14px;
}

.is-mobile-mockup .field-group {
  display: grid;
  gap: 10px;
  padding: 14px;
  border-radius: 24px;
  background: rgba(255, 255, 255, 0.82);
  box-shadow: 0 16px 40px rgba(0, 0, 0, 0.07), inset 0 0 0 0.5px rgba(255, 255, 255, 0.78);
}

.is-mobile-mockup .field-group-label {
  color: #8e8e93;
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

.mini-form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.is-mobile-mockup .mini-form-grid {
  grid-template-columns: 1fr;
}

.login-version {
  position: absolute;
  left: 50%;
  bottom: 24px;
  transform: translateX(-50%);
  color: #86868b;
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0;
  pointer-events: none;
}

.fade-slide-enter-active,
.fade-slide-leave-active {
  transition: opacity 180ms ease, transform 180ms ease;
}

.fade-slide-enter-from,
.fade-slide-leave-to {
  opacity: 0;
  transform: translateY(8px);
}

@media (max-width: 940px) {
  .morph-container.is-pc-terminal {
    width: min(720px, calc(100vw - 32px));
  }

  .pc-brand-panel {
    padding: 42px 30px;
  }

  .form-panel {
    padding: 42px 36px;
  }
}

@media (max-height: 780px) {
  .login-shell {
    padding: 8px 16px 14px;
    gap: 8px;
  }

  .morph-container.is-mobile-mockup {
    width: min(390px, calc(100vw - 32px));
    height: auto !important;
    aspect-ratio: auto !important;
  }

  .is-mobile-mockup .phone-frame {
    height: auto !important;
    aspect-ratio: auto !important;
    border-width: 8px;
    border-radius: 32px;
  }

  .is-mobile-mockup .phone-screen {
    height: auto !important;
  }

  .is-mobile-mockup .dynamic-island,
  .is-mobile-mockup .home-indicator {
    display: none !important;
  }

  .is-mobile-mockup .phone-content {
    padding: 18px 18px 20px !important;
  }

  .is-mobile-mockup .form-panel-head {
    margin-bottom: 10px !important;
  }

  .is-mobile-mockup .form-panel-head h2 {
    font-size: 24px !important;
  }

  .is-mobile-mockup :deep(.el-form-item) {
    margin-bottom: 10px !important;
  }

  .login-version {
    position: static !important;
    margin-top: 8px;
  }
}

@media (max-width: 768px) {
  .login-shell {
    padding: 12px 12px 24px;
    justify-content: flex-start;
    gap: 10px;
  }

  .floating-role-switcher {
    position: static;
    width: 100%;
    max-width: 440px;
    min-width: 0;
    justify-content: space-between;
    flex-direction: row;
    gap: 8px;
    padding: 8px 12px;
    border-radius: 16px;
  }

  .floating-role-switcher :deep(.role-segmented) {
    width: auto;
    min-width: 170px;
  }

  .morph-container.is-pc-terminal,
  .morph-container.is-mobile-mockup {
    display: block;
    width: 100% !important;
    max-width: 440px;
    height: auto !important;
    aspect-ratio: auto !important;
  }

  .is-mobile-mockup .phone-frame {
    border: 1px solid rgba(15, 23, 42, 0.08) !important;
    border-radius: 20px !important;
    box-shadow: 0 10px 28px rgba(15, 23, 42, 0.08) !important;
    height: auto !important;
    aspect-ratio: auto !important;
  }

  .is-mobile-mockup .phone-screen {
    height: auto !important;
  }

  .is-mobile-mockup .dynamic-island,
  .is-mobile-mockup .home-indicator {
    display: none !important;
  }

  .is-mobile-mockup .phone-scroll {
    overflow: visible;
  }

  .is-mobile-mockup .phone-content {
    padding: 20px 16px 22px;
  }

  .pc-brand-panel {
    width: 100%;
    padding: 24px 20px 0;
  }

  .pc-brand-panel h1 {
    font-size: 28px;
  }

  .is-pc-terminal .form-panel {
    width: 100%;
    padding: 24px 20px;
  }

  .mini-form-grid,
  .id-card-row {
    grid-template-columns: 1fr;
  }

  .captcha-row {
    grid-template-columns: minmax(0, 1fr) 114px;
  }

  .login-options {
    flex-direction: row;
    align-items: center;
    gap: 8px;
  }
}
</style>

<style>
.clinselect-popper.el-select__popper {
  border-radius: 16px !important;
  border: 1px solid rgba(12, 87, 80, 0.1);
  box-shadow: 0 24px 60px rgba(12, 24, 30, 0.14), 0 2px 8px rgba(12, 24, 30, 0.06) !important;
  padding: 6px !important;
  background: #ffffff !important;
}

.clinselect-popper .el-select-dropdown__item {
  border-radius: 10px;
  margin: 2px 0;
  color: #2a3a40;
  font-weight: 500;
  transition: background-color 140ms ease, color 140ms ease;
}

.clinselect-popper .el-select-dropdown__item.hover,
.clinselect-popper .el-select-dropdown__item:hover {
  background: rgba(12, 87, 80, 0.06);
  color: #0c5750;
}

.clinselect-popper .el-select-dropdown__item.selected {
  color: #0c5750;
  font-weight: 700;
  background: rgba(12, 87, 80, 0.08);
}

.clinselect-popper .el-select-dropdown__item.selected.hover,
.clinselect-popper .el-select-dropdown__item.selected:hover {
  background: rgba(12, 87, 80, 0.12);
}

.clinselect-popper .el-select-dropdown__item.is-disabled {
  color: #b7b7bd;
}

.clinselect-popper .el-popper__arrow::before {
  display: none;
}

.clinselect-popper .el-select-dropdown__empty {
  padding: 14px;
  color: #86868b;
  font-size: 13px;
}
</style>
