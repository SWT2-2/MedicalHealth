<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { Check, CircleClose, Connection, Document, EditPen, Files, Key, OfficeBuilding, Operation, Refresh, Search, Tickets, View } from '@element-plus/icons-vue'
import NotificationCenter from '@/components/NotificationCenter.vue'
import { useAuthStore } from '@/stores/auth'
import { useAdminStore } from '@/stores/admin'

const auth = useAuthStore()
const admin = useAdminStore()
const router = useRouter()

const flowSteps = computed(() => [
  { label: '主数据', value: admin.departmentId ? `departmentId ${admin.departmentId}` : '待维护', icon: OfficeBuilding },
  { label: '权限', value: `${admin.permissions.length} scopes`, icon: Key },
  { label: '知识库', value: admin.knowledgeDocumentId ? `documentId ${admin.knowledgeDocumentId}` : '待导入', icon: Files },
  { label: 'Prompt', value: admin.promptTemplateId ? `templateId ${admin.promptTemplateId}` : '待维护', icon: Document },
  { label: 'AI 排班', value: admin.scheduleDraftId ? `draftId ${admin.scheduleDraftId}` : '待生成', icon: Tickets },
  { label: '运维事件', value: `${admin.opsTargets.length} targets`, icon: Connection },
])

onMounted(() => {
  if (!admin.roleDefinitions.length) {
    void admin.loadPermissionMaintenance()
  }
})

async function logout() {
  await auth.logout()
  await router.push('/login')
}
</script>

<template>
  <main class="role-page admin-page">
    <header class="role-topbar">
      <div class="role-title">
        <span class="role-icon"><el-icon><Operation /></el-icon></span>
        <div>
          <h1>管理端</h1>
          <p>基础资料、知识库/RAG、AI 排班、权限和运维事件聚合</p>
        </div>
      </div>
      <div class="topbar-actions">
        <NotificationCenter />
        <el-button :icon="Refresh" @click="admin.runOpsSummary()">刷新运维</el-button>
        <el-button @click="router.push('/workspace')">工作台</el-button>
        <el-button @click="logout">退出</el-button>
      </div>
    </header>

    <section class="journey-strip" aria-label="管理业务流程">
      <div v-for="step in flowSteps" :key="step.label" class="journey-step">
        <el-icon><component :is="step.icon" /></el-icon>
        <span>{{ step.label }}</span>
        <strong>{{ step.value }}</strong>
      </div>
    </section>

    <section class="role-layout">
      <div class="role-column">
        <section class="workflow-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Catalog</span>
              <h2>科室、员工、医生和目录资料</h2>
            </div>
            <el-button
              :icon="Search"
              :loading="admin.loading"
              @click="admin.loadCatalogFoundation()"
            >
              加载基础资料
            </el-button>
            <el-button
              data-testid="admin-catalog-flow"
              type="primary"
              :icon="Refresh"
              :loading="admin.loading"
              @click="admin.runCatalogManagement()"
            >
              维护主数据
            </el-button>
          </div>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="departmentId"><span data-testid="admin-department-id">{{ admin.departmentId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="staffId"><span data-testid="admin-staff-id">{{ admin.staffId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="doctorProfileId"><span data-testid="admin-doctor-profile-id">{{ admin.doctorProfileId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="staffStatus">{{ admin.staff?.status || '-' }}</el-descriptions-item>
            <el-descriptions-item label="doctorStatus">{{ admin.doctor?.status || '-' }}</el-descriptions-item>
            <el-descriptions-item label="doctorRegisterable">{{ admin.doctor?.canRegister ?? '-' }}</el-descriptions-item>
            <el-descriptions-item label="medicines">{{ admin.catalogCounts.medicines }}</el-descriptions-item>
            <el-descriptions-item label="medicalItems">{{ admin.catalogCounts.medicalItems }}</el-descriptions-item>
            <el-descriptions-item label="medicineId">{{ admin.medicine?.id || '-' }}</el-descriptions-item>
            <el-descriptions-item label="medicalItemId">{{ admin.medicalItem?.id || '-' }}</el-descriptions-item>
          </el-descriptions>
          <el-form label-position="top" class="review-form">
            <el-row :gutter="12">
              <el-col :span="12">
                <el-form-item label="科室名称">
                  <el-input v-model="admin.catalogForm.departmentName" placeholder="录入科室名称" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="分诊关键词">
                  <el-input v-model="admin.catalogForm.triageKeywords" placeholder="录入 AI 分诊关键词" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="员工姓名">
                  <el-input v-model="admin.catalogForm.staffName" placeholder="录入员工姓名" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="医生专长">
                  <el-input v-model="admin.catalogForm.doctorSpecialty" placeholder="录入医生专长" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="药品通用名">
                  <el-input v-model="admin.catalogForm.medicineName" placeholder="录入药品通用名" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="药品商品名">
                  <el-input v-model="admin.catalogForm.medicineTradeName" placeholder="录入药品商品名" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="项目名称">
                  <el-input v-model="admin.catalogForm.medicalItemName" placeholder="录入检查、检验或处置项目" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="项目类型">
                  <el-select v-model="admin.catalogForm.medicalItemType">
                    <el-option label="检查" value="EXAMINATION" />
                    <el-option label="检验" value="LAB_TEST" />
                    <el-option label="处置" value="TREATMENT" />
                  </el-select>
                </el-form-item>
              </el-col>
            </el-row>
          </el-form>
          <el-tabs class="admin-tabs">
            <el-tab-pane label="科室">
              <el-form label-position="top" class="review-form">
                <el-row :gutter="12">
                  <el-col :span="12">
                    <el-form-item label="科室名称">
                      <el-input v-model="admin.departmentForm.name" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="分诊关键词">
                      <el-input v-model="admin.departmentForm.triageKeywords" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="8">
                    <el-form-item label="类型">
                      <el-select v-model="admin.departmentForm.departmentType">
                        <el-option label="临床" value="CLINICAL" />
                        <el-option label="医技" value="MEDICAL_TECH" />
                        <el-option label="行政" value="ADMIN" />
                      </el-select>
                    </el-form-item>
                  </el-col>
                  <el-col :span="8">
                    <el-form-item label="位置">
                      <el-input v-model="admin.departmentForm.location" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="8">
                    <el-form-item label="状态">
                      <el-select v-model="admin.departmentForm.status">
                        <el-option label="启用" value="ENABLED" />
                        <el-option label="停用" value="DISABLED" />
                      </el-select>
                    </el-form-item>
                  </el-col>
                  <el-col :span="24">
                    <el-form-item label="说明">
                      <el-input v-model="admin.departmentForm.description" />
                    </el-form-item>
                  </el-col>
                </el-row>
                <div class="form-actions">
                  <el-button type="primary" :icon="Check" :loading="admin.loading" @click="admin.saveDepartment()">保存科室</el-button>
                </div>
              </el-form>
              <el-table :data="admin.departments" empty-text="暂无科室数据">
                <el-table-column prop="id" label="id" width="90" />
                <el-table-column prop="name" label="名称" min-width="150" />
                <el-table-column prop="triageKeywords" label="分诊关键词" min-width="160" show-overflow-tooltip />
                <el-table-column prop="status" label="状态" width="110" />
                <el-table-column label="操作" width="176">
                  <template #default="{ row }">
                    <el-button size="small" :icon="EditPen" @click="admin.editDepartment(row)">编辑</el-button>
                    <el-button size="small" :icon="CircleClose" @click="admin.disableDepartment(row.id)">停用</el-button>
                  </template>
                </el-table-column>
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="员工">
              <el-form label-position="top" class="review-form">
                <el-row :gutter="12">
                  <el-col :span="12">
                    <el-form-item label="姓名">
                      <el-input v-model="admin.staffForm.name" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="科室">
                      <el-select v-model="admin.staffForm.departmentId" filterable placeholder="选择科室">
                        <el-option
                          v-for="department in admin.departments"
                          :key="String(department.id)"
                          :label="`${department.name || department.id}`"
                          :value="department.id"
                        />
                      </el-select>
                    </el-form-item>
                  </el-col>
                  <el-col :span="8">
                    <el-form-item label="角色">
                      <el-select v-model="admin.staffForm.staffRole">
                        <el-option label="护士" value="NURSE" />
                        <el-option label="医技" value="MEDICAL_TECH" />
                        <el-option label="药房" value="PHARMACY" />
                        <el-option label="收费员" value="CASHIER" />
                        <el-option label="管理员" value="ADMIN" />
                      </el-select>
                    </el-form-item>
                  </el-col>
                  <el-col :span="8">
                    <el-form-item label="职称">
                      <el-input v-model="admin.staffForm.title" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="8">
                    <el-form-item label="状态">
                      <el-select v-model="admin.staffForm.status">
                        <el-option label="在岗" value="ACTIVE" />
                        <el-option label="停用" value="DISABLED" />
                      </el-select>
                    </el-form-item>
                  </el-col>
                  <el-col :span="24">
                    <el-form-item label="电话">
                      <el-input v-model="admin.staffForm.phone" />
                    </el-form-item>
                  </el-col>
                </el-row>
                <div class="form-actions">
                  <el-button type="primary" :icon="Check" :loading="admin.loading" @click="admin.saveStaff()">保存员工</el-button>
                </div>
              </el-form>
              <el-table :data="admin.staffList" empty-text="暂无员工数据">
                <el-table-column prop="id" label="id" width="90" />
                <el-table-column prop="name" label="姓名" min-width="130" />
                <el-table-column label="角色" width="120">
                  <template #default="{ row }">{{ row.staffRole || row.staffType || '-' }}</template>
                </el-table-column>
                <el-table-column label="科室" min-width="140">
                  <template #default="{ row }">{{ row.departmentName || row.departmentId || '-' }}</template>
                </el-table-column>
                <el-table-column prop="status" label="状态" width="110" />
                <el-table-column label="操作" width="176">
                  <template #default="{ row }">
                    <el-button size="small" :icon="EditPen" @click="admin.editStaff(row)">编辑</el-button>
                    <el-button size="small" :icon="CircleClose" @click="admin.disableStaff(row.id)">停用</el-button>
                  </template>
                </el-table-column>
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="医生">
              <el-form label-position="top" class="review-form">
                <el-row :gutter="12">
                  <el-col :span="12">
                    <el-form-item label="姓名">
                      <el-input v-model="admin.doctorForm.name" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="科室">
                      <el-select v-model="admin.doctorForm.departmentId" filterable placeholder="选择科室">
                        <el-option
                          v-for="department in admin.departments"
                          :key="String(department.id)"
                          :label="`${department.name || department.id}`"
                          :value="department.id"
                        />
                      </el-select>
                    </el-form-item>
                  </el-col>
                  <el-col :span="8">
                    <el-form-item label="职称">
                      <el-input v-model="admin.doctorForm.title" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="8">
                    <el-form-item label="挂号费">
                      <el-input-number v-model="admin.doctorForm.registrationFee" :min="0" :max="1000" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="8">
                    <el-form-item label="接诊量">
                      <el-input-number v-model="admin.doctorForm.consultationCapacity" :min="1" :max="200" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="专长">
                      <el-input v-model="admin.doctorForm.specialty" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="电话">
                      <el-input v-model="admin.doctorForm.phone" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="状态">
                      <el-select v-model="admin.doctorForm.status">
                        <el-option label="在岗" value="ACTIVE" />
                        <el-option label="停用" value="DISABLED" />
                      </el-select>
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="可挂号">
                      <el-switch v-model="admin.doctorForm.canRegister" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="24">
                    <el-form-item label="简介">
                      <el-input v-model="admin.doctorForm.introduction" />
                    </el-form-item>
                  </el-col>
                </el-row>
                <div class="form-actions">
                  <el-button :icon="Search" :loading="admin.loading" @click="admin.loadDoctors()">查询医生</el-button>
                  <el-button type="primary" :icon="Check" :loading="admin.loading" @click="admin.saveDoctor()">保存医生</el-button>
                </div>
              </el-form>
              <el-table :data="admin.doctors" empty-text="暂无医生数据">
                <el-table-column label="doctorProfileId" min-width="132">
                  <template #default="{ row }">{{ row.doctorProfileId || row.id }}</template>
                </el-table-column>
                <el-table-column label="姓名" min-width="120">
                  <template #default="{ row }">{{ row.name || row.doctorName || '-' }}</template>
                </el-table-column>
                <el-table-column label="科室" min-width="130">
                  <template #default="{ row }">{{ row.departmentName || row.departmentId || '-' }}</template>
                </el-table-column>
                <el-table-column prop="specialty" label="专长" min-width="150" show-overflow-tooltip />
                <el-table-column label="可挂号" width="100">
                  <template #default="{ row }">
                    <el-tag :type="row.canRegister === false ? 'info' : 'success'" effect="plain">
                      {{ row.canRegister === false ? '否' : '是' }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column prop="status" label="状态" width="110" />
                <el-table-column label="操作" min-width="300">
                  <template #default="{ row }">
                    <el-button size="small" :icon="EditPen" @click="admin.editDoctor(row)">编辑</el-button>
                    <el-button size="small" :icon="View" @click="admin.viewDoctorDetail(row.doctorProfileId || row.id)">详情</el-button>
                    <el-button size="small" :icon="CircleClose" @click="admin.toggleDoctorRegisterable(row.doctorProfileId || row.id, false)">禁用挂号</el-button>
                    <el-button size="small" type="warning" :icon="CircleClose" @click="admin.disableDoctor(row.doctorProfileId || row.id)">停用</el-button>
                  </template>
                </el-table-column>
              </el-table>
              <el-descriptions v-if="admin.selectedDoctorDetail" class="mt-8" :column="2" border>
                <el-descriptions-item label="doctorProfileId">{{ admin.selectedDoctorDetail.doctorProfileId || admin.selectedDoctorDetail.id }}</el-descriptions-item>
                <el-descriptions-item label="姓名">{{ admin.selectedDoctorDetail.name || admin.selectedDoctorDetail.doctorName || '-' }}</el-descriptions-item>
                <el-descriptions-item label="科室">{{ admin.selectedDoctorDetail.departmentName || admin.selectedDoctorDetail.departmentId || '-' }}</el-descriptions-item>
                <el-descriptions-item label="专长">{{ admin.selectedDoctorDetail.specialty || '-' }}</el-descriptions-item>
                <el-descriptions-item label="可挂号">{{ admin.selectedDoctorDetail.canRegister ?? '-' }}</el-descriptions-item>
                <el-descriptions-item label="状态">{{ admin.selectedDoctorDetail.status || '-' }}</el-descriptions-item>
              </el-descriptions>
            </el-tab-pane>
            <el-tab-pane label="药品">
              <el-table :data="admin.medicines" empty-text="暂无药品数据">
                <el-table-column prop="id" label="id" width="90" />
                <el-table-column label="药品" min-width="180">
                  <template #default="{ row }">
                    {{ row.genericName || row.drugName || row.tradeName || '-' }}
                  </template>
                </el-table-column>
                <el-table-column prop="medicineCode" label="编码" min-width="130" />
                <el-table-column prop="status" label="状态" width="110" />
                <el-table-column label="操作" width="86">
                  <template #default="{ row }">
                    <el-button size="small" @click="admin.disableMedicine(row.id)">停用</el-button>
                  </template>
                </el-table-column>
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="检查/检验/处置">
              <el-table :data="admin.medicalItems" empty-text="暂无项目数据">
                <el-table-column prop="id" label="id" width="90" />
                <el-table-column label="项目" min-width="180">
                  <template #default="{ row }">
                    {{ row.name || row.itemName || '-' }}
                  </template>
                </el-table-column>
                <el-table-column prop="itemCode" label="编码" min-width="130" />
                <el-table-column prop="itemType" label="类型" width="130" />
                <el-table-column prop="status" label="状态" width="110" />
                <el-table-column label="操作" width="86">
                  <template #default="{ row }">
                    <el-button size="small" @click="admin.disableMedicalItem(row.id)">停用</el-button>
                  </template>
                </el-table-column>
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="处方模板">
              <el-table :data="admin.prescriptionTemplates" empty-text="暂无模板数据">
                <el-table-column prop="id" label="id" width="90" />
                <el-table-column prop="name" label="模板" min-width="160" />
                <el-table-column prop="scope" label="范围" width="100" />
                <el-table-column prop="status" label="状态" width="110" />
                <el-table-column label="操作" width="86">
                  <template #default="{ row }">
                    <el-button size="small" @click="admin.disablePrescriptionTemplate(row.id)">停用</el-button>
                  </template>
                </el-table-column>
              </el-table>
            </el-tab-pane>
          </el-tabs>
        </section>

        <section class="workflow-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Knowledge / RAG</span>
              <h2>知识库导入、Embedding、向量索引与 RAG</h2>
            </div>
            <el-button
              data-testid="admin-knowledge-flow"
              type="success"
              :loading="admin.loading"
              @click="admin.runKnowledgeRag()"
            >
              导入并查询
            </el-button>
          </div>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="documentId"><span data-testid="admin-knowledge-document-id">{{ admin.knowledgeDocumentId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="embeddingJobNo"><span data-testid="admin-embedding-job-no">{{ admin.embeddingJobNo || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="indexVersion"><span data-testid="admin-index-version">{{ admin.indexVersion || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="ragHit"><span data-testid="admin-rag-hit">{{ admin.ragHit ?? '-' }}</span></el-descriptions-item>
          </el-descriptions>
          <el-form label-position="top" class="review-form">
            <el-form-item label="知识标题">
              <el-input v-model="admin.knowledgeForm.title" placeholder="录入知识库标题" />
            </el-form-item>
            <el-form-item label="关键词">
              <el-input v-model="admin.knowledgeForm.keywords" placeholder="录入关键词，逗号分隔" />
            </el-form-item>
            <el-form-item label="知识内容">
              <el-input
                v-model="admin.knowledgeForm.content"
                type="textarea"
                :autosize="{ minRows: 3, maxRows: 6 }"
                placeholder="录入用于 RAG 的知识内容"
              />
            </el-form-item>
          </el-form>
          <el-table :data="admin.knowledgeDocuments" empty-text="暂无知识库文档">
            <el-table-column prop="id" label="id" width="90" />
            <el-table-column prop="title" label="标题" min-width="180" />
            <el-table-column prop="scenario" label="场景" width="130" />
            <el-table-column label="启用" width="112">
              <template #default="{ row }">
                <el-switch
                  :model-value="Boolean(row.enabled)"
                  @change="(value: string | number | boolean) => admin.toggleKnowledgeDocument(row.id, Boolean(value))"
                />
              </template>
            </el-table-column>
          </el-table>
        </section>
      </div>

      <aside class="role-column">
        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Prompt</span>
              <h2>Prompt 模板维护</h2>
            </div>
            <el-button
              data-testid="admin-prompt-flow"
              type="primary"
              :loading="admin.loading"
              @click="admin.runPromptTemplateManagement()"
            >
              创建发布
            </el-button>
          </div>
          <el-form label-position="top" class="review-form">
            <el-form-item label="模板名称">
              <el-input v-model="admin.promptForm.name" placeholder="录入模板名称" />
            </el-form-item>
            <el-form-item label="变量">
              <el-input v-model="admin.promptForm.variables" placeholder="逗号分隔变量" />
            </el-form-item>
            <el-form-item label="安全规则">
              <el-input v-model="admin.promptForm.safetyRules" placeholder="逗号分隔安全规则" />
            </el-form-item>
            <el-form-item label="模板内容">
              <el-input
                v-model="admin.promptForm.content"
                type="textarea"
                :autosize="{ minRows: 3, maxRows: 5 }"
                placeholder="录入 Prompt 模板内容"
              />
            </el-form-item>
            <el-form-item label="编辑说明">
              <el-input v-model="admin.promptForm.editNote" placeholder="录入本次编辑说明" />
            </el-form-item>
            <el-form-item label="回滚原因">
              <el-input v-model="admin.promptForm.rollbackReason" placeholder="录入回滚原因" />
            </el-form-item>
          </el-form>
          <el-table :data="admin.promptTemplates" empty-text="暂无 Prompt 模板">
            <el-table-column prop="id" label="id" width="82" />
            <el-table-column prop="title" label="模板" min-width="140" />
            <el-table-column prop="status" label="状态" width="116" />
            <el-table-column label="操作" width="176">
              <template #default="{ row }">
                <el-button size="small" @click="admin.selectPromptTemplate(row)">版本</el-button>
                <el-button size="small" @click="admin.disablePromptTemplate(row.id)">停用</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div class="panel-subhead">
            <strong>版本编辑与回滚</strong>
            <div class="inline-actions">
              <el-button size="small" :disabled="!admin.promptTemplateId" @click="admin.patchPromptTemplate()">保存新版本</el-button>
              <el-button size="small" type="warning" :disabled="!admin.promptTemplateId" @click="admin.rollbackPromptTemplate()">回滚</el-button>
            </div>
          </div>
          <el-select v-model="admin.selectedPromptVersion" class="wide-action" placeholder="选择版本">
            <el-option
              v-for="version in admin.promptVersions"
              :key="String(version.version || version.id)"
              :label="`${version.version || version.id} / ${version.status || '-'}`"
              :value="String(version.version || version.id)"
            />
          </el-select>
          <el-table class="mt-8" :data="admin.promptVersions" empty-text="暂无版本记录">
            <el-table-column prop="version" label="版本" width="80" />
            <el-table-column prop="status" label="状态" width="104" />
            <el-table-column prop="title" label="标题" min-width="130" show-overflow-tooltip />
            <el-table-column prop="versionNote" label="说明" min-width="150" show-overflow-tooltip />
          </el-table>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Schedule AI</span>
              <h2>AI 排班建议、冲突检查与应用</h2>
            </div>
            <el-button
              data-testid="admin-schedule-flow"
              type="warning"
              :loading="admin.loading"
              @click="admin.runScheduleAi()"
            >
              生成排班
            </el-button>
          </div>
          <dl class="id-list">
            <div><dt>draftId</dt><dd data-testid="admin-schedule-draft-id">{{ admin.scheduleDraftId || '-' }}</dd></div>
            <div><dt>itemId</dt><dd>{{ admin.scheduleItemId || '-' }}</dd></div>
            <div><dt>status</dt><dd data-testid="admin-schedule-status">{{ admin.scheduleSuggestion?.status || '-' }}</dd></div>
            <div><dt>conflictCount</dt><dd>{{ admin.scheduleConflict?.conflictCount ?? '-' }}</dd></div>
            <div><dt>aiRecordId</dt><dd>{{ admin.scheduleSuggestion?.aiRecordId || '-' }}</dd></div>
          </dl>
          <el-form label-position="top" class="review-form">
            <el-row :gutter="10">
              <el-col :span="12">
                <el-form-item label="号源数">
                  <el-input-number v-model="admin.scheduleForm.totalQuota" :min="1" :max="80" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="挂号费">
                  <el-input-number v-model="admin.scheduleForm.registrationFee" :min="0" :max="500" />
                </el-form-item>
              </el-col>
            </el-row>
            <el-form-item label="排班理由">
              <el-input v-model="admin.scheduleForm.aiReason" placeholder="录入管理员确认理由" />
            </el-form-item>
            <el-checkbox v-model="admin.scheduleForm.excluded">排除该草稿项</el-checkbox>
          </el-form>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Permissions / Ops</span>
              <h2>角色权限维护</h2>
            </div>
            <el-button
              data-testid="admin-permission-flow"
              type="primary"
              :loading="admin.loading"
              @click="admin.runPermissionMaintenance()"
            >
              保存权限
            </el-button>
          </div>
          <el-form label-position="top" class="review-form">
            <el-form-item label="账号角色绑定">
              <el-input v-model="admin.permissionForm.accountId" placeholder="accountId" />
            </el-form-item>
            <el-row :gutter="10">
              <el-col :span="12">
                <el-form-item label="账号角色">
                  <el-select v-model="admin.permissionForm.accountRoles" multiple>
                    <el-option
                      v-for="role in admin.roleDefinitions"
                      :key="String(role.roleCode)"
                      :label="`${role.roleName || role.roleCode}`"
                      :value="String(role.roleCode)"
                    />
                  </el-select>
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="默认角色">
                  <el-select v-model="admin.permissionForm.defaultRole">
                    <el-option
                      v-for="role in admin.roleDefinitions"
                      :key="String(role.roleCode)"
                      :label="`${role.roleName || role.roleCode}`"
                      :value="String(role.roleCode)"
                    />
                  </el-select>
                </el-form-item>
              </el-col>
            </el-row>
            <el-form-item label="维护角色权限">
              <el-select
                v-model="admin.permissionForm.roleCode"
                @change="(value: string | number | boolean) => admin.syncPermissionFormFromRole(String(value))"
              >
                <el-option
                  v-for="role in admin.roleDefinitions"
                  :key="String(role.roleCode)"
                  :label="`${role.roleName || role.roleCode}`"
                  :value="String(role.roleCode)"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="权限点">
              <el-select v-model="admin.permissionForm.permissionCodes" multiple collapse-tags>
                <el-option
                  v-for="permission in admin.permissionDefinitions"
                  :key="String(permission.permissionCode)"
                  :label="`${permission.permissionName || permission.permissionCode}`"
                  :value="String(permission.permissionCode)"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="变更原因">
              <el-input v-model="admin.permissionForm.reason" />
            </el-form-item>
          </el-form>
          <div class="status-list">
            <div><span>permissionCount</span><strong data-testid="admin-permission-count">{{ admin.permissions.length }}</strong></div>
            <div><span>roleDefinitions</span><strong data-testid="admin-role-count">{{ admin.roleDefinitions.length }}</strong></div>
            <div><span>affectedAccounts</span><strong data-testid="admin-permission-affected-count">{{ admin.permissionAffectedCount ?? '-' }}</strong></div>
          </div>
          <el-table :data="admin.roleDefinitions" empty-text="暂无角色权限数据">
            <el-table-column prop="roleCode" label="角色" width="132" />
            <el-table-column prop="roleName" label="名称" width="120" />
            <el-table-column label="权限" min-width="180">
              <template #default="{ row }">
                <el-tag
                  v-for="permission in row.permissions || []"
                  :key="permission"
                  size="small"
                  effect="plain"
                >
                  {{ permission }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Ops</span>
              <h2>运维事件聚合</h2>
            </div>
            <el-button
              data-testid="admin-ops-flow"
              type="info"
              :loading="admin.loading"
              @click="admin.runOpsSummary()"
            >
              聚合事件
            </el-button>
          </div>
          <div class="status-list">
            <div><span>targetCount</span><strong data-testid="admin-ops-target-count">{{ admin.opsTargets.length }}</strong></div>
            <div><span>outbox</span><strong>{{ admin.opsOutbox?.stream || '-' }}</strong></div>
            <div><span>inbox</span><strong>{{ admin.opsInbox?.stream || '-' }}</strong></div>
            <div><span>deadLetters</span><strong>{{ admin.opsDeadLetters?.stream || '-' }}</strong></div>
          </div>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Quality</span>
              <h2>诊疗质量反馈</h2>
            </div>
            <el-button
              data-testid="admin-quality-feedback-load"
              type="primary"
              :loading="admin.loading"
              @click="admin.loadQualityFeedbacks()"
            >
              查询反馈
            </el-button>
          </div>
          <div class="status-list">
            <div><span>反馈总数</span><strong data-testid="admin-quality-feedback-count">{{ admin.qualityFeedbacks.length }}</strong></div>
            <div><span>待处理</span><strong data-testid="admin-quality-feedback-pending">{{ admin.pendingQualityFeedbackCount }}</strong></div>
            <div><span>平均评分</span><strong>{{ admin.averageQualityFeedbackRating || '-' }}</strong></div>
          </div>
          <el-table
            :data="admin.qualityFeedbacks"
            empty-text="暂无诊疗质量反馈"
            class="mt-8"
            @row-click="admin.selectQualityFeedback"
          >
            <el-table-column prop="feedbackNo" label="反馈编号" width="132" />
            <el-table-column prop="patientName" label="患者" width="96" />
            <el-table-column prop="doctorName" label="医生" width="96" />
            <el-table-column prop="rating" label="评分" width="72" />
            <el-table-column prop="category" label="类型" width="96" />
            <el-table-column prop="status" label="状态" width="104" />
            <el-table-column prop="content" label="反馈内容" min-width="180" show-overflow-tooltip />
            <el-table-column label="操作" width="96">
              <template #default="{ row }">
                <el-button text type="primary" @click.stop="admin.selectQualityFeedback(row)">处理</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-descriptions
            v-if="admin.selectedQualityFeedback"
            class="mt-8"
            :column="1"
            border
            size="small"
          >
            <el-descriptions-item label="就诊">
              registrationId {{ admin.selectedQualityFeedback.registrationId || '-' }} / visitCaseId {{ admin.selectedQualityFeedback.visitCaseId || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="科室医生">
              {{ admin.selectedQualityFeedback.departmentName || '-' }} / {{ admin.selectedQualityFeedback.doctorName || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="分项评分">
              服务 {{ admin.selectedQualityFeedback.serviceRating }} / 诊疗 {{ admin.selectedQualityFeedback.diagnosisRating }} / 用药 {{ admin.selectedQualityFeedback.medicationRating }} / 候诊 {{ admin.selectedQualityFeedback.waitingRating }}
            </el-descriptions-item>
            <el-descriptions-item label="反馈内容">
              {{ admin.selectedQualityFeedback.content }}
            </el-descriptions-item>
          </el-descriptions>
          <el-form label-position="top" class="review-form mt-8">
            <el-form-item label="处理意见">
              <el-input
                v-model="admin.qualityFeedbackResponse"
                data-testid="admin-quality-feedback-response"
                type="textarea"
                :rows="3"
              />
            </el-form-item>
            <el-button
              data-testid="admin-quality-feedback-handle"
              type="success"
              :disabled="!admin.selectedQualityFeedback"
              :loading="admin.loading"
              @click="admin.handleQualityFeedback()"
            >
              标记已处理
            </el-button>
          </el-form>
        </section>
      </aside>
    </section>
  </main>
</template>
